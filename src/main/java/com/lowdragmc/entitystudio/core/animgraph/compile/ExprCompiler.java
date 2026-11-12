package com.lowdragmc.entitystudio.core.animgraph.compile;

import com.lowdragmc.entitystudio.core.animgraph.ParameterTable;
import com.lowdragmc.entitystudio.core.animgraph.expr.ExprProgram;
import com.lowdragmc.entitystudio.core.animgraph.expr.NativeFunction;
import com.lowdragmc.entitystudio.core.animgraph.expr.NativeFunctions;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRWire;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;

/**
 * Compiles one expression island (the nodes feeding a value pin, or a transition-rule graph) into
 * an {@link ExprProgram}.
 *
 * <p>The Event Graph used to be a third caller; it is a KilaGraph blueprint now (doc 18 §14) and
 * carries its own arithmetic, so what is left here is exactly the pose graph's side.
 *
 * <p><b>A vector is three consecutive registers</b>, which is why the instruction set has no vector
 * instructions at all: add, subtract and scale lower to three scalar ones here, dot to five, length
 * to a dot plus a square root. Nothing is boxed and nothing is allocated at run time — a vector
 * costs exactly the three floats it is.
 *
 * <p>Every value therefore carries a width. Wiring a vector into a pin that wants a number is a
 * compile error rather than a silently truncated value, and a single component is selected by which
 * output port the wire leaves from ({@code x}/{@code y}/{@code z}).
 */
final class ExprCompiler {

    /** A compiled value: where it starts, and how many registers it occupies. */
    private record Val(int reg, int width) {
        static Val scalar(int reg) {
            return new Val(reg, 1);
        }

        /** A value of any width above one — three for a Vector3, four for a registered vec4. */
        static Val wide(int base, int width) {
            return new Val(base, width);
        }
    }

    private final GraphIndex graph;
    private final ParameterTable params;
    private final CompileReport report;
    private final boolean ruleContextAllowed;
    private final boolean moveContextAllowed;
    private final Set<UUID> visitedSink; // outer graph's visited set, for island warnings

    private final List<Short> ops = new ArrayList<>();
    private final List<Float> constants = new ArrayList<>();
    private final List<NativeFunction> functions = new ArrayList<>();
    private final Map<Float, Integer> constantIndex = new HashMap<>();
    private final Map<UUID, Val> nodeResult = new HashMap<>();
    private final Set<UUID> visiting = new LinkedHashSet<>();
    private int nextReg;
    private boolean failed;

    record Result(ExprProgram program) {}

    ExprCompiler(
            GraphIndex graph,
            ParameterTable params,
            CompileReport report,
            boolean ruleContextAllowed,
            Set<UUID> visitedSink) {
        this(graph, params, report, ruleContextAllowed, false, visitedSink);
    }

    ExprCompiler(
            GraphIndex graph,
            ParameterTable params,
            CompileReport report,
            boolean ruleContextAllowed,
            boolean moveContextAllowed,
            Set<UUID> visitedSink) {
        this.graph = graph;
        this.params = params;
        this.report = report;
        this.ruleContextAllowed = ruleContextAllowed;
        this.moveContextAllowed = moveContextAllowed;
        this.visitedSink = visitedSink;
    }

    /** @return the compiled program, or {@code null} when errors were reported. */
    Result compile(IRNode source) {
        return compile(source, null);
    }

    /**
     * @param fromPort the output port the consumer wired from, so one component of a vector can be
     *                 taken; {@code null} takes the node's whole value
     */
    Result compile(IRNode source, @Nullable String fromPort) {
        Val result = select(compileNode(source), fromPort);
        if (failed) {
            return null;
        }
        return finish(result.reg(), result.width());
    }

    /** Packs what has been emitted into a program answering {@code width} floats from {@code reg}. */
    private Result finish(int reg, int width) {
        short[] opArray = new short[ops.size()];
        for (int i = 0; i < opArray.length; i++) {
            opArray[i] = ops.get(i);
        }
        float[] constArray = new float[constants.size()];
        for (int i = 0; i < constArray.length; i++) {
            constArray[i] = constants.get(i);
        }
        return new Result(new ExprProgram(
                opArray, constArray, Math.max(1, nextReg), reg, width, functions.toArray(new NativeFunction[0])));
    }

    /**
     * One slot of a block result: where it goes, how wide it is, and what fills it.
     *
     * <h2>⚠️⚠️⚠️ {@code fallback} is ONE number and a vector needs three</h2>
     *
     * <p>A wide root whose fallback is a single float has that float <b>broadcast</b> into every
     * component ({@link #constFill}), so a vector declared {@code (1, 2, 3)} arrives as
     * {@code (1, 1, 1)}. That is right for an unwired pin — a pin carries one editable number and
     * broadcasting it is what "scale by 2" means — and wrong for a declared default, which really
     * does have a value per component.
     *
     * <p>{@code fallbacks} is that per-component form, and when it is present it wins. It was
     * missing, and the way that showed is worth keeping: a movement graph with no
     * {@code Initial State} node at all was correct, because a null start program falls back to
     * {@code CompiledMoveGraph.defaultState}, which is built per slot. Adding an
     * {@code Initial State} node <b>for an unrelated variable</b> switched every other vector
     * variable onto this path and silently changed its starting value.
     *
     * @param source    the node feeding it, or null for a slot nothing is wired to
     * @param fromPort  which of that node's outputs, so a vector's component can be taken
     * @param fallback  what an unwired slot reads as, broadcast across its width
     * @param fallbacks per-component fallbacks, or null to broadcast {@code fallback}
     */
    record BlockRoot(
            int slot,
            int width,
            @Nullable IRNode source,
            @Nullable String fromPort,
            float fallback,
            float @Nullable [] fallbacks) {

        /** A root whose unwired value is one number, broadcast — pins, and every scalar. */
        BlockRoot(int slot, int width, @Nullable IRNode source, @Nullable String fromPort, float fallback) {
            this(slot, width, source, fromPort, fallback, null);
        }
    }

    /**
     * <b>Compiles several values into one program whose answer is a contiguous block.</b>
     *
     * <p>{@link #compile} answers one value, which is what a transition rule and a value pin are. A
     * movement graph's answer is a {@code MoveGraphResult} — a velocity, three turn rates, a
     * contribution flag, a mode, and the graph's own state after this tick — and compiling those as
     * separate programs would evaluate every shared subexpression once per slot. Here they share
     * one {@code nodeResult} memo, so a graph that derives a direction and uses it three times
     * derives it once.
     *
     * <p>The block is allocated <b>last</b> and filled by moves: a root's value lands wherever the
     * allocator put it, and the alternative — forcing each root to compute into its final slot —
     * would mean a value that two slots share could not be shared.
     */
    Result compileBlock(List<BlockRoot> roots, int width) {
        List<Val> values = new ArrayList<>(roots.size());
        for (BlockRoot root : roots) {
            if (root.source() == null) {
                values.add(
                        root.fallbacks() == null
                                ? constFill(root.fallback(), root.width())
                                : constBlock(root.fallbacks(), root.width()));
                continue;
            }
            Val value = select(compileNode(root.source()), root.fromPort());
            if (value.width() != root.width()) {
                report.error(
                        root.source().id(),
                        "this slot wants " + describe(root.width()) + " and the wire carries "
                                + describe(value.width()));
                failed = true;
                value = constReg(root.fallback());
            }
            values.add(value);
        }
        if (failed) {
            return null;
        }
        int base = allocBlock(width);
        for (int i = 0; i < roots.size(); i++) {
            BlockRoot root = roots.get(i);
            Val value = values.get(i);
            for (int component = 0; component < root.width(); component++) {
                emitRaw(ExprProgram.OP_MOV, value.reg() + component, 0, base + root.slot() + component);
            }
        }
        return finish(base, width);
    }

    private Val compileNode(IRNode node) {
        Val cached = nodeResult.get(node.id());
        if (cached != null) {
            return cached;
        }
        if (!visiting.add(node.id())) {
            report.error(node.id(), "expression cycle");
            failed = true;
            return constReg(0f);
        }
        visitedSink.add(node.id());
        Val value =
                switch (node.typeId()) {
                    case NodeTypeIds.VAR_GET -> compileVarGet(node);
                    case NodeTypeIds.STATE_TIME -> compileContext(node, 0);
                    case NodeTypeIds.PLAYBACK_RATIO -> compileContext(node, 1);
                    case NodeTypeIds.MOVE_CONTEXT -> compileMoveContext(node);
                    case NodeTypeIds.EXPR_ADD -> binary(node, ExprProgram.OP_ADD);
                    case NodeTypeIds.EXPR_SUB -> binary(node, ExprProgram.OP_SUB);
                    case NodeTypeIds.EXPR_MUL -> binary(node, ExprProgram.OP_MUL);
                    case NodeTypeIds.EXPR_DIV -> binary(node, ExprProgram.OP_DIV);
                    case NodeTypeIds.EXPR_GT -> binary(node, ExprProgram.OP_GT);
                    case NodeTypeIds.EXPR_LT -> binary(node, ExprProgram.OP_LT);
                    case NodeTypeIds.EXPR_GE -> binary(node, ExprProgram.OP_GE);
                    case NodeTypeIds.EXPR_LE -> binary(node, ExprProgram.OP_LE);
                    case NodeTypeIds.EXPR_EQ -> binary(node, ExprProgram.OP_EQ);
                    case NodeTypeIds.EXPR_NE -> binary(node, ExprProgram.OP_NE);
                    case NodeTypeIds.EXPR_AND -> binary(node, ExprProgram.OP_AND);
                    case NodeTypeIds.EXPR_OR -> binary(node, ExprProgram.OP_OR);
                    case NodeTypeIds.EXPR_ATAN2 -> binary(node, ExprProgram.OP_ATAN2);
                    case NodeTypeIds.EXPR_NOT -> unary(node, "in", 0f, ExprProgram.OP_NOT);
                    case NodeTypeIds.EXPR_SQRT -> unary(node, "in", 0f, ExprProgram.OP_SQRT);
                    case NodeTypeIds.EXPR_ABS -> unary(node, "in", 0f, ExprProgram.OP_ABS);
                    case NodeTypeIds.EXPR_SIN -> unary(node, "in", 0f, ExprProgram.OP_SIN);
                    case NodeTypeIds.EXPR_COS -> unary(node, "in", 0f, ExprProgram.OP_COS);
                    case NodeTypeIds.EXPR_WRAP_DEGREES -> unary(node, "in", 0f, ExprProgram.OP_WRAP_DEGREES);
                    case NodeTypeIds.EXPR_CLAMP -> {
                        int input = scalarInput(node, "value", 0f);
                        int lo = scalarInput(node, "min", 0f);
                        int hi = scalarInput(node, "max", 1f);
                        int t = emit(ExprProgram.OP_MAX, input, lo);
                        yield Val.scalar(emit(ExprProgram.OP_MIN, t, hi));
                    }
                    case NodeTypeIds.EXPR_SELECT -> {
                        int cond = scalarInput(node, "cond", 0f);
                        int tv = scalarInput(node, "true", 0f);
                        int fv = scalarInput(node, "false", 0f);
                        // ⚠️ A conditional move, not `cond*true + !cond*false`. That form was four
                        // instructions instead of two, and — the reason it was worth changing — it is not
                        // safe against a discarded branch: `0 * NaN` is NaN, so a side that was not chosen
                        // could still poison the answer. A native function is free to return one.
                        int result = emit(ExprProgram.OP_MOV, fv, 0);
                        emitRaw(ExprProgram.OP_SELECT, cond, tv, result);
                        yield Val.scalar(result);
                    }
                    // ---- vectors ----
                    case NodeTypeIds.EXPR_MAKE_VECTOR -> compileMakeVector(node);
                    // Break's value IS the vector; the reader's port decides the component (see select)
                    case NodeTypeIds.EXPR_BREAK_VECTOR -> vectorInput(node, "in");
                    case NodeTypeIds.EXPR_VEC_ADD -> componentWise(node, ExprProgram.OP_ADD);
                    case NodeTypeIds.EXPR_VEC_SUB -> componentWise(node, ExprProgram.OP_SUB);
                    case NodeTypeIds.EXPR_VEC_SCALE -> compileScale(node);
                    case NodeTypeIds.EXPR_DOT -> compileDot(node);
                    case NodeTypeIds.EXPR_LENGTH -> Val.scalar(length(vectorInput(node, "in")));
                    case NodeTypeIds.EXPR_NORMALIZE -> compileNormalize(node);
                    case NodeTypeIds.EXPR_CALL -> compileCall(node);
                    default -> {
                        report.error(node.id(), "not an expression node: " + node.typeId());
                        failed = true;
                        yield constReg(0f);
                    }
                };
        visiting.remove(node.id());
        nodeResult.put(node.id(), value);
        return value;
    }

    // ---- vector lowerings ----

    private Val compileMakeVector(IRNode node) {
        int x = scalarInput(node, "x", 0f);
        int y = scalarInput(node, "y", 0f);
        int z = scalarInput(node, "z", 0f);
        int base = allocBlock(3);
        emitRaw(ExprProgram.OP_MOV, x, 0, base);
        emitRaw(ExprProgram.OP_MOV, y, 0, base + 1);
        emitRaw(ExprProgram.OP_MOV, z, 0, base + 2);
        return Val.wide(base, 3);
    }

    /** Vector op vector, one component at a time — three scalar instructions, no vector opcode. */
    private Val componentWise(IRNode node, int op) {
        Val a = vectorInput(node, "a");
        Val b = vectorInput(node, "b");
        if (!widthsAgree(node, a, b)) {
            return Val.wide(allocBlock(a.width()), a.width());
        }
        int base = allocBlock(a.width());
        for (int c = 0; c < a.width(); c++) {
            emitRaw(op, a.reg() + c, b.reg() + c, base + c);
        }
        return Val.wide(base, a.width());
    }

    private Val compileScale(IRNode node) {
        Val v = vectorInput(node, "vector");
        int s = scalarInput(node, "scale", 1f);
        int base = allocBlock(v.width());
        for (int c = 0; c < v.width(); c++) {
            emitRaw(ExprProgram.OP_MUL, v.reg() + c, s, base + c);
        }
        return Val.wide(base, v.width());
    }

    private Val compileDot(IRNode node) {
        Val a = vectorInput(node, "a");
        Val b = vectorInput(node, "b");
        if (!widthsAgree(node, a, b)) {
            return constReg(0f);
        }
        return Val.scalar(dot(a.reg(), b.reg(), a.width()));
    }

    /** Widths are named in the message, because "a vector" stopped being one shape. */
    static String describe(int width) {
        return switch (width) {
            case 1 -> "a number";
            case 3 -> "a vector";
            default -> "a value of width " + width;
        };
    }

    /** Sum of products over however many components there are — 2, 3, 4 or 16. */
    private int dot(int a, int b, int width) {
        int sum = emit(ExprProgram.OP_MUL, a, b);
        for (int c = 1; c < width; c++) {
            sum = emit(ExprProgram.OP_ADD, sum, emit(ExprProgram.OP_MUL, a + c, b + c));
        }
        return sum;
    }

    private int length(Val vector) {
        return emit(ExprProgram.OP_SQRT, dot(vector.reg(), vector.reg(), vector.width()), 0);
    }

    /** A zero-length vector normalizes to zero, because {@code OP_DIV} refuses to produce NaN. */
    private Val compileNormalize(IRNode node) {
        Val v = vectorInput(node, "in");
        int len = length(v);
        int base = allocBlock(v.width());
        for (int c = 0; c < v.width(); c++) {
            emitRaw(ExprProgram.OP_DIV, v.reg() + c, len, base + c);
        }
        return Val.wide(base, v.width());
    }

    /**
     * Lowers a function node to one {@link ExprProgram#OP_CALL}.
     *
     * <p>Arguments are gathered into a consecutive block first, because the instruction carries
     * only where they start — which is what keeps a call the same size whether it takes one float
     * or three vectors.
     */
    private Val compileCall(IRNode node) {
        String name = node.stringOption("fn", "");
        NativeFunction function = NativeFunctions.get(name);
        if (function == null) {
            report.error(
                    node.id(),
                    "unknown function: '" + name + "'. Registered: "
                            + NativeFunctions.all().stream()
                                    .map(NativeFunction::name)
                                    .sorted()
                                    .toList());
            failed = true;
            return constReg(0f);
        }
        if (!function.pure()) {
            // no caller can allow one yet; the flag exists so the day gameplay calls arrive, the
            // rule about where they may appear is already written down rather than invented then
            report.error(node.id(), "'" + name + "' has side effects, which no graph may call");
            failed = true;
            return constReg(0f);
        }

        // gather the arguments into consecutive registers
        int[] widths = function.argWidths();
        int argsBase = allocBlock(Math.max(1, function.argWidth()));
        int written = 0;
        for (int i = 0; i < widths.length; i++) {
            Val arg = input(node, "arg" + i, 0f);
            if (arg.width() != widths[i]) {
                report.error(
                        node.id(),
                        "'" + name + "' argument " + i + " takes " + describe(widths[i]) + " but "
                                + describe(arg.width()) + " is wired into it");
                failed = true;
                return constReg(0f);
            }
            for (int c = 0; c < arg.width(); c++) {
                emitRaw(ExprProgram.OP_MOV, arg.reg() + c, 0, argsBase + written + c);
            }
            written += arg.width();
        }

        int index = functions.indexOf(function);
        if (index < 0) {
            index = functions.size();
            functions.add(function);
        }
        int dst = allocBlock(Math.max(1, function.resultWidth()));
        emitRaw(ExprProgram.OP_CALL, index, argsBase, dst);
        return new Val(dst, function.resultWidth());
    }

    // ---- leaves ----

    private Val compileVarGet(IRNode node) {
        String name = node.stringOption("var", "");
        int variable = params.indexOf(name);
        // A reference has no slot, so this has to be asked BEFORE the slot lookup — otherwise the
        // message would say the variable does not exist, which is both wrong and unhelpful to the
        // one person who needs it. See design doc 14 §7.4: this machine runs on floats, and it is
        // the reason a reference cannot appear here at all rather than merely being awkward.
        if (variable >= 0 && params.type(variable).isReference()) {
            report.error(
                    node.id(),
                    "'" + name + "' is a " + params.type(variable).displayName()
                            + " reference, and a pose graph expression or transition rule can only read numbers."
                            + " Read it in the Event Graph and write what you derive into a numeric variable.");
            failed = true;
            return constReg(0f);
        }
        int slot = params.slotOf(name);
        if (slot < 0) {
            report.error(node.id(), "unknown variable: '" + name + "'");
            failed = true;
            return constReg(0f);
        }
        // the variable's OWN width, not a hardcoded three: this is what lets a registered type
        // of any width be read whole instead of silently losing every component past the first
        int width = params.widthOf(name);
        if (width > 1) {
            int base = allocBlock(width);
            for (int c = 0; c < width; c++) {
                emitRaw(ExprProgram.OP_LOAD_PARAM, slot + c, 0, base + c);
            }
            return Val.wide(base, width);
        }
        int reg = alloc();
        emitRaw(ExprProgram.OP_LOAD_PARAM, slot, 0, reg);
        return Val.scalar(reg);
    }

    /**
     * One reading off the movement frame — {@code MoveGraphContext}, by name.
     *
     * <p>By name because the IR is what is saved and the layout is not: a graph holding a raw slot
     * index would read a different quantity the day a slot is inserted above it. A reading three
     * wide comes back as a vector, which works because those slots are consecutive.
     */
    private Val compileMoveContext(IRNode node) {
        if (!moveContextAllowed) {
            report.error(node.id(), "a movement reading is only available inside a movement graph");
            failed = true;
            return constReg(0f);
        }
        String reading = node.stringOption("reading", "");
        int slot = com.lowdragmc.entitystudio.core.movement.graph.MoveGraphContext.slotOf(reading);
        if (slot < 0) {
            report.error(
                    node.id(),
                    "nothing about a moving body is called '" + reading
                            + "'. It reads: "
                            + String.join(
                                    ", ",
                                    new java.util.TreeSet<>(
                                            com.lowdragmc.entitystudio.core.movement.graph.MoveGraphContext
                                                    .readings())));
            failed = true;
            return constReg(0f);
        }
        int width = com.lowdragmc.entitystudio.core.movement.graph.MoveGraphContext.widthOf(reading);
        int base = allocBlock(width);
        for (int i = 0; i < width; i++) {
            emitRaw(ExprProgram.OP_LOAD_CTX, slot + i, 0, base + i);
        }
        return width == 1 ? Val.scalar(base) : Val.wide(base, width);
    }

    private Val compileContext(IRNode node, int ctxIndex) {
        if (!ruleContextAllowed) {
            report.error(node.id(), node.typeId() + " is only available inside transition rule graphs");
            failed = true;
            return constReg(0f);
        }
        int reg = alloc();
        emitRaw(ExprProgram.OP_LOAD_CTX, ctxIndex, 0, reg);
        return Val.scalar(reg);
    }

    // ---- operands ----

    private Val binary(IRNode node, int op) {
        int a = scalarInput(node, "a", 0f);
        int b = scalarInput(node, "b", 0f);
        return Val.scalar(emit(op, a, b));
    }

    private Val unary(IRNode node, String port, float fallback, int op) {
        return Val.scalar(emit(op, scalarInput(node, port, fallback), 0));
    }

    /** @return the register of a one-wide operand; a vector wired here is a compile error */
    private int scalarInput(IRNode node, String port, float fallback) {
        Val value = input(node, port, fallback);
        if (value.width() != 1) {
            report.error(
                    node.id(),
                    "'" + port + "' takes a number but a vector is wired into it — " + "use Break Vector, or Length");
            failed = true;
            return constReg(0f).reg();
        }
        return value.reg();
    }

    /** @return a three-wide operand; a number wired here is a compile error */
    /**
     * A pin that needs more than one component.
     *
     * <p>Width is not pinned to three: the vector nodes work on whatever width reaches them, so a
     * type a mod registers with four components adds, scales and normalises without a single new
     * node or instruction. Only the mismatch is an error.
     */
    private Val vectorInput(IRNode node, String port) {
        Val value = input(node, port, 0f);
        if (value.width() < 2) {
            report.error(
                    node.id(), "'" + port + "' takes a vector but a number is wired into it — " + "use Make Vector");
            failed = true;
            return Val.wide(allocBlock(3), 3);
        }
        return value;
    }

    /** Both pins of a component-wise op must be the same width — (x,y,z) + (x,y,z,w) is nothing. */
    private boolean widthsAgree(IRNode node, Val a, Val b) {
        if (a.width() == b.width()) {
            return true;
        }
        report.error(node.id(), "both sides must be the same width, but they are " + a.width() + " and " + b.width());
        failed = true;
        return false;
    }

    private Val input(IRNode node, String port, float fallback) {
        IRWire wire = graph.singleIncoming(node.id(), port, report);
        if (wire == null) {
            return constReg(node.floatOption("pin." + port, fallback));
        }
        IRNode source = graph.byId.get(wire.fromNode());
        if (source == null) {
            report.error(node.id(), "wire into '" + port + "' comes from a missing node");
            failed = true;
            return constReg(fallback);
        }
        return select(compileNode(source), wire.fromPort());
    }

    /**
     * Narrows a vector to the component the consumer wired from.
     *
     * <p>This is how Break Vector works without producing three separate values: the node's result
     * is the vector, and {@code x}/{@code y}/{@code z} are offsets into it.
     */
    private Val select(Val value, @Nullable String fromPort) {
        if (value.width() < 2 || fromPort == null) {
            return value;
        }
        int component = COMPONENT_ORDER.indexOf(fromPort);
        // out of range means the wire reads a component this value does not have; leaving it whole
        // lets the width check downstream report it, which is a far clearer message
        if (component < 0 || component >= value.width()) {
            return value;
        }
        return Val.scalar(value.reg() + component);
    }

    /**
     * Narrowing a wide value to one component costs no instruction at all — the component already
     * <i>is</i> a register. This is why Break Vector compiles to nothing.
     */
    private static final java.util.List<String> COMPONENT_ORDER = java.util.List.of("x", "y", "z", "w");

    private Val constReg(float value) {
        Integer pooled = constantIndex.get(value);
        int constIdx;
        if (pooled != null) {
            constIdx = pooled;
        } else {
            constIdx = constants.size();
            constants.add(value);
            constantIndex.put(value, constIdx);
        }
        int reg = alloc();
        emitRaw(ExprProgram.OP_LOAD_CONST, constIdx, 0, reg);
        return Val.scalar(reg);
    }

    /**
     * A value of {@code width} registers all holding {@code value}.
     *
     * <p>⚠️ Not {@link #constReg} for a wide slot, which is the bug this replaced: a three-wide slot
     * filled from a one-wide constant copied the two registers <b>after</b> the constant's, and
     * those belong to whatever the allocator handed out next. An unwired velocity pin therefore
     * proposed the constant, then two unrelated numbers — a body drifting sideways for no visible
     * reason, and only on graphs that left the pin alone.
     */
    private Val constFill(float value, int width) {
        Val scalar = constReg(value);
        if (width == 1) {
            return scalar;
        }
        int base = allocBlock(width);
        for (int i = 0; i < width; i++) {
            emitRaw(ExprProgram.OP_MOV, scalar.reg(), 0, base + i);
        }
        return Val.wide(base, width);
    }

    /**
     * A value of {@code width} registers holding one constant each — a declared vector default.
     *
     * <p>⚠️ Allocates the block <b>after</b> every constant, for the reason {@link #constFill}
     * gives: a wide value has to own consecutive registers, and a constant emitted into the middle
     * of a block it is being copied into would be read back as whatever was allocated next.
     */
    private Val constBlock(float[] values, int width) {
        int[] scalars = new int[width];
        for (int i = 0; i < width; i++) {
            scalars[i] = constReg(i < values.length ? values[i] : 0f).reg();
        }
        if (width == 1) {
            return Val.scalar(scalars[0]);
        }
        int base = allocBlock(width);
        for (int i = 0; i < width; i++) {
            emitRaw(ExprProgram.OP_MOV, scalars[i], 0, base + i);
        }
        return Val.wide(base, width);
    }

    private int emit(int op, int a, int b) {
        int reg = alloc();
        emitRaw(op, a, b, reg);
        return reg;
    }

    private void emitRaw(int op, int a, int b, int dst) {
        ops.add((short) op);
        ops.add((short) a);
        ops.add((short) b);
        ops.add((short) dst);
    }

    private int alloc() {
        return nextReg++;
    }

    /** Consecutive registers — what makes a vector a vector in this machine. */
    private int allocBlock(int width) {
        int base = nextReg;
        nextReg += width;
        return base;
    }
}
