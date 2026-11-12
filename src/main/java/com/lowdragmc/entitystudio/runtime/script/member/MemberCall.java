package com.lowdragmc.entitystudio.runtime.script.member;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.script.ScriptCall;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.script.EsScriptEnv;
import com.lowdragmc.entitystudio.runtime.script.LatentHost;
import com.lowdragmc.entitystudio.runtime.script.LatentInfo;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.member.MemberFunction.MemberParam;
import com.lowdragmc.entitystudio.runtime.script.member.MemberFunction.MemberResult;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.constant.Constant;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A member node's calls</b> — one per node (per node and executor, in a graph a crowd shares:
 * {@link MemberCallScope}), bound to each call as it is made: the {@link ScriptCall} a generated
 * invoker reads its arguments from and hands its result to, what the call is made on, and the result kept for pulls
 * after the run. The shape a hand-written node has, with nothing copied in between.
 *
 * <p>⚠️ <b>Nothing is allocated per call.</b> Every call of every member node comes through here, so an argument is
 * read off its pin when the invoker asks for it — a number through the graph's unboxed lane — the result goes back
 * the same way, a component found below an object is kept while the tree does not change
 * ({@link MemberTargets.TargetCache}), and no text is built unless something is actually said. The scripts' own
 * benchmark holds this to zero bytes ({@code ScriptMembersBenchGameTest}).
 *
 * <p>⚠️ <b>Re-entrant.</b> A member may run a script that runs this same node — a switch that ends an overlap whose
 * event this graph hears — and reading an argument may pull this node again, in a pure function that calls itself.
 * Each call binds itself for as long as it runs and puts back what it found ({@link #call}), and the result is
 * read the moment the invoker hands it over, so a nested call leaves nothing the outer one still needs.
 *
 * <p>⚠️ <b>What it keeps between calls, and for how long.</b> A call's binding is put back when it returns, and a
 * pull's result once it is published — neither is anything the node remembers. What an exec call handed back is kept
 * for a pull after it, as Unreal's ubergraph frame keeps an impure node's outputs, and what the node was aimed at is
 * kept to find it again: both go with the runner, which goes with its tree — or, for a notify's, which the asset
 * holds, when the client leaves the world ({@code ScriptNotifyRunner.releaseClientSide}).
 *
 * <p>⚠️ <b>A member that throws drops that one call and says so once</b> — the node goes on. Every other node lets an
 * exception out and the runner switches the whole script off for its host; a script author cannot fix a Java
 * method's exception, and one bad call silencing everything else the script does is the harder failure to find.
 */
final class MemberCall implements ScriptCall {

    private static final byte NO_RESULT = 0;
    private static final byte BOOLEAN = 1;
    private static final byte INT = 2;
    private static final byte LONG = 3;
    private static final byte FLOAT = 4;
    private static final byte DOUBLE = 5;
    private static final byte OBJECT = 6;

    private final MemberTargets.TargetCache cache = new MemberTargets.TargetCache();

    // the call being made
    @Nullable
    private ExecContext exec;

    @Nullable
    private EvalContext eval;

    @Nullable
    private ScriptContext context;

    @Nullable
    private Member member;

    private List<MemberParam> args = List.of();

    // what the last call handed back: its lane, and the value in it
    private byte lane;
    private long bits;

    @Nullable
    private Object value;

    // the member's target rule, and what the node's target pin is — asked once, see #rule
    @Nullable
    private MemberTargets.Rule rule;

    private byte targetPin;
    private static final byte NO_PIN = 1;
    private static final byte UNWIRED = 2;
    private static final byte WIRED = 3;
    /** Which argument pins have a wire, a bit each — asked once, as the target pin is; see {@link #argWired}. */
    private long wiredArgs;
    /**
     * Which argument pins hold a value the save could not be read back into — a name the enum no longer has — a bit
     * each, found with {@link #wiredArgs}. LDLib2 puts the pin's default in its place and flags it.
     */
    private long unreadArgs;
    /** Which arguments are put together from their node's choice and pins ({@link PinExpansion}), a bit each. */
    private long expandingArgs;
    /** Each expanding argument's, by index — null where none expands. */
    private Expanded @Nullable [] expanded;

    private boolean wiredArgsKnown;

    /** Forgets what the node was defined for: its member's rule, and which of its pins are wired. */
    void forget() {
        rule = null;
        targetPin = 0;
        wiredArgsKnown = false;
        releaseResult();
        releaseTask();
        splitWhole = null;
        splitStruct = null;
    }

    /** Which definition of its node this call's remembered answers are for — see {@link #follow}. */
    private int definedAs = -1;

    /**
     * Forgets what it knew if the node it serves was defined again since — its member re-pointed in an editor. A
     * node's own call is told as the node is ({@code MemberNode.resolve}); one kept per executor
     * ({@link MemberCallScope}) finds out here, on its next call.
     */
    void follow(MemberNodes.MemberNode<?> node) {
        int now = node.definitions;
        if (definedAs != now) {
            definedAs = now;
            forget();
        }
    }

    /** Lets go of the last call's result. */
    private void releaseResult() {
        lane = NO_RESULT;
        value = null;
    }

    /** Lets go of the task a task node started and what it handed over — the node's call is being forgotten. */
    private void releaseTask() {
        task = null;
        payload = null;
    }

    /**
     * The target rule of the member's class, and — once — whether the node has a target pin and a wire into it.
     * ⚠️ Once is enough: a graph that runs is never rewired, because an edit is a new asset and a new runner.
     */
    private MemberTargets.Rule rule(Class<?> owner, @Nullable ExecContext exec, @Nullable EvalContext eval) {
        MemberTargets.Rule known = rule;
        if (known == null) {
            known = MemberTargets.ruleFor(
                    owner, MemberNodes.graphTypeOf(node(exec, eval).getGraphModel()));
            targetPin = known.pin(owner) == null
                    ? NO_PIN
                    : ScriptTargets.wired(node(exec, eval), ScriptTargets.PORT) ? WIRED : UNWIRED;
            rule = known;
        }
        return known;
    }

    private static NodeModel node(@Nullable ExecContext exec, @Nullable EvalContext eval) {
        return exec != null ? exec.getNode() : eval.getNode();
    }

    /** Whether argument {@code index}'s pin has a wire into it — found for every argument at once, the first time. */
    private boolean argWired(int index) {
        knowArgs();
        return (wiredArgs & 1L << index) != 0L;
    }

    /** Whether argument {@code index}'s saved value could not be read back, and holds the pin's default instead. */
    private boolean argUnread(int index) {
        knowArgs();
        return (unreadArgs & 1L << index) != 0L;
    }

    private void knowArgs() {
        if (wiredArgsKnown) {
            return;
        }
        NodeModel node = node(exec, eval);
        long wired = 0L;
        long unread = 0L;
        long expanding = 0L;
        Expanded[] made = null;
        for (int i = 0; i < args.size() && i < Long.SIZE; i++) {
            MemberParam param = args.get(i);
            String name = param.name();
            if (ScriptTargets.wired(node, name)) {
                wired |= 1L << i;
            }
            PortModel port = node == null ? null : node.getInputsById().get(name);
            if (port != null
                    && port.getEmbeddedValue() instanceof Constant constant
                    && constant.isDeserializeFailed()) {
                unread |= 1L << i;
            }
            // a function's parameters alone: a property's value is one pin, whatever its type
            PinExpansion<?> expansion =
                    member instanceof MemberFunction && !param.runContext() ? PinExpansions.of(param.type()) : null;
            if (expansion != null) {
                expanding |= 1L << i;
                if (made == null) {
                    made = new Expanded[args.size()];
                }
                made[i] = new Expanded(expansion, name);
            }
        }
        wiredArgs = wired;
        unreadArgs = unread;
        expandingArgs = expanding;
        expanded = made;
        wiredArgsKnown = true;
    }

    /**
     * One expanding argument: what its expansion makes of the node's choice and the pins it expanded into, each read
     * off the call bound now. The choice is read once — it decides the node's pins, so a new one is a new definition,
     * and this goes with the old one ({@link #forget}).
     */
    private final class Expanded implements PinExpansion.Values {
        private final PinExpansion<?> expansion;
        private final String param;
        /** Each pin's id by its own name, made once rather than on every read. */
        private final Map<String, String> ids = new HashMap<>();

        @Nullable
        private Object choice;

        private boolean choiceKnown;

        @Nullable
        private Object memo;

        Expanded(PinExpansion<?> expansion, String param) {
            this.expansion = expansion;
            this.param = param;
        }

        @Nullable
        Object assemble() {
            if (!choiceKnown) {
                choice = exec != null
                        ? exec.getOption(param, Object.class, null)
                        : eval.getOption(param, Object.class, null);
                choiceKnown = true;
            }
            return expansion.assemble(choice, this);
        }

        @Override
        public boolean has(String name) {
            NodeModel node = node(exec, eval);
            return node != null && node.getInputsById().containsKey(id(name));
        }

        @Override
        @Nullable
        public Object get(String name) {
            return raw(id(name));
        }

        @Override
        public float getFloat(String name) {
            return exec != null ? exec.getFloat(id(name), 0f) : eval.getFloat(id(name), 0f);
        }

        @Override
        public double getDouble(String name) {
            return exec != null ? exec.getDouble(id(name), 0d) : eval.getDouble(id(name), 0d);
        }

        @Override
        public int getInt(String name) {
            return exec != null ? exec.getInt(id(name), 0) : eval.getInt(id(name), 0);
        }

        @Override
        public long getLong(String name) {
            return exec != null ? exec.getLong(id(name), 0L) : eval.getLong(id(name), 0L);
        }

        @Override
        public boolean getBoolean(String name) {
            return exec != null ? exec.getBool(id(name), false) : eval.getBool(id(name), false);
        }

        @Override
        public boolean isWired(String name) {
            return ScriptTargets.wired(node(exec, eval), id(name));
        }

        @Override
        @Nullable
        public Object memo() {
            return memo;
        }

        @Override
        public void memo(@Nullable Object memo) {
            this.memo = memo;
        }

        @Override
        @Nullable
        public ScriptContext run() {
            return context;
        }

        private String id(String name) {
            String id = ids.get(name);
            if (id == null) {
                id = PinExpansions.pinId(param, name);
                ids.put(name, id);
            }
            return id;
        }
    }

    // ---- a function ----

    /** Calls {@code function} for an exec node, and publishes what it handed back. */
    void execute(MemberFunction function, ExecContext ctx) {
        ScriptContext run = EsScriptEnv.contextOf(ctx);
        lane = NO_RESULT;
        value = null;
        if (sideAllows(function.side(), run)) {
            call(function, ctx, null, run);
        }
        MemberResult result = function.result();
        if (result == null) {
            return;
        }
        MemberStruct split = splitOf(result);
        if (split != null) {
            // kept for a pull after the run, as a whole result is ({@link #republish})
            splitWhole = lane == OBJECT ? value : null;
            publishFields(split, splitWhole, ctx, null);
        } else {
            publish(ctx, MemberNodes.RESULT, result.pin(), result.type());
        }
    }

    /** The last exec call's split result, for a pull after the run — null for none. */
    @Nullable
    private Object splitWhole;
    /** The struct a split result is drawn as, once found — the node serves one function until it is forgotten. */
    @Nullable
    private MemberStruct splitStruct;

    /** The struct {@code result} is split into, or null when it is handed over whole. */
    @Nullable
    private MemberStruct splitOf(MemberResult result) {
        if (!result.split()) {
            return null;
        }
        MemberStruct known = splitStruct;
        if (known == null || known.owner() != result.type()) {
            known = ScriptMembers.of(result.type()).struct();
            splitStruct = known;
        }
        return known;
    }

    /** Calls a pure {@code function} for a pull, and publishes what it handed back — then holds none of it. */
    void evaluate(MemberFunction function, EvalContext ctx) {
        ScriptContext run = EsScriptEnv.contextOf(ctx);
        lane = NO_RESULT;
        value = null;
        if (sideAllows(function.side(), run)) {
            call(function, null, ctx, run);
        }
        MemberResult result = function.result();
        MemberStruct split = splitOf(result);
        if (split != null) {
            publishFields(split, lane == OBJECT ? value : null, null, ctx);
        } else {
            publish(ctx, MemberNodes.RESULT, result.pin(), result.type());
        }
        releaseResult();
    }

    /** What the last exec call handed back, for a pull after the run — KilaGraph's {@code CONVENTIONS} §10. */
    void republish(EvalContext ctx, String port, PinType pin, Class<?> type) {
        publish(ctx, port, pin, type);
    }

    /** A function's last exec result, whole or split, for a pull after the run — as {@link #republish}. */
    void republishResult(EvalContext ctx, MemberResult result) {
        MemberStruct split = splitOf(result);
        if (split != null) {
            publishFields(split, splitWhole, null, ctx);
        } else {
            publish(ctx, MemberNodes.RESULT, result.pin(), result.type());
        }
    }

    /** {@link #callBound}, putting back the binding of a call on this node it was made inside — or none. */
    private void call(
            MemberFunction function,
            @Nullable ExecContext exec,
            @Nullable EvalContext eval,
            @Nullable ScriptContext run) {
        ExecContext outerExec = this.exec;
        EvalContext outerEval = this.eval;
        ScriptContext outerContext = this.context;
        Member outerMember = this.member;
        List<MemberParam> outerArgs = this.args;
        try {
            callBound(function, exec, eval, run);
        } finally {
            bind(outerExec, outerEval, outerContext, outerMember, outerArgs);
        }
    }

    private void callBound(
            MemberFunction function,
            @Nullable ExecContext exec,
            @Nullable EvalContext eval,
            @Nullable ScriptContext run) {
        if (function.isStatic()) {
            bind(exec, eval, run, function, function.params());
            invoke(function, null);
            return;
        }
        MemberTargets.Rule rule = rule(function.owner(), exec, eval);
        Object wiredTarget = wiredTarget(function, rule, exec, eval, run);
        if (wiredTarget == MISSING) {
            return;
        }
        if (function.each()) {
            Object[] targets = rule.targets(wiredTarget, run, function.owner(), cache);
            if (targets.length == 0) {
                warnNotFound(rule, function, wiredTarget, run);
            }
            for (Object target : targets) {
                bind(exec, eval, run, function, function.params());
                invoke(function, target);
            }
            return;
        }
        Object target = rule.target(wiredTarget, run, function.owner(), cache);
        if (target == null) {
            warnNotFound(rule, function, wiredTarget, run);
            return;
        }
        bind(exec, eval, run, function, function.params());
        invoke(function, target);
    }

    private void invoke(MemberFunction function, @Nullable Object target) {
        try {
            function.invoker().invoke(target, this);
        } catch (Exception | LinkageError e) {
            warnThrew(function, e);
            lane = NO_RESULT;
            value = null;
        }
    }

    // ---- a property ----

    /** Reads {@code property} for a pull, and publishes it. */
    void get(MemberProperty property, EvalContext ctx) {
        ScriptContext run = EsScriptEnv.contextOf(ctx);
        lane = NO_RESULT;
        value = null;
        Object target = propertyTarget(property, null, ctx, run);
        if (target != null) {
            read(property, target);
        }
        publish(ctx, MemberNodes.VALUE, property.pin(), property.type());
        releaseResult();
    }

    /**
     * Writes {@code property} from the node's Value pin and publishes what it holds afterwards — Unreal's Set node,
     * whose output is the property read back, so a setter's clamp shows.
     */
    void set(MemberProperty property, ExecContext ctx) {
        ScriptContext run = EsScriptEnv.contextOf(ctx);
        lane = NO_RESULT;
        value = null;
        Object target = property.setter() == null ? null : propertyTarget(property, ctx, null, run);
        if (target != null) {
            ExecContext outerExec = this.exec;
            EvalContext outerEval = this.eval;
            ScriptContext outerContext = this.context;
            Member outerMember = this.member;
            List<MemberParam> outerArgs = this.args;
            bind(ctx, null, run, property, property.argument());
            try {
                property.setter().set(target, this);
                // Unreal's compiler marks a replicated property it sets from a Blueprint (VariableSetHandler.cpp:
                // 235-256); a setter method is responsible for its own
                if (property.directWrite() && target instanceof ESComponent component) {
                    component.markStateDirty();
                }
            } catch (Exception | LinkageError e) {
                warnThrew(property, e);
            } finally {
                bind(outerExec, outerEval, outerContext, outerMember, outerArgs);
            }
            read(property, target);
        }
        publish(ctx, MemberNodes.OUTPUT, property.pin(), property.type());
    }

    @Nullable
    private Object propertyTarget(
            MemberProperty property,
            @Nullable ExecContext exec,
            @Nullable EvalContext eval,
            @Nullable ScriptContext run) {
        MemberTargets.Rule rule = rule(property.owner(), exec, eval);
        Object wiredTarget = wiredTarget(property, rule, exec, eval, run);
        if (wiredTarget == MISSING) {
            return null;
        }
        Object target = rule.target(wiredTarget, run, property.owner(), cache);
        if (target == null) {
            warnNotFound(rule, property, wiredTarget, run);
        }
        return target;
    }

    private void read(MemberProperty property, Object target) {
        try {
            property.getter().get(target, this);
        } catch (Exception | LinkageError e) {
            warnThrew(property, e);
            lane = NO_RESULT;
            value = null;
        }
    }

    // ---- a struct ----

    /**
     * Takes the value on a Break node's input apart: each property onto the pin of its name. Nothing wired, or
     * nothing arrived, is every property's zero — Unreal's Break of a default struct.
     */
    void split(MemberStruct struct, EvalContext ctx) {
        Object raw = ctx.getInputRaw(MemberNodes.STRUCT);
        Object whole = raw == null || struct.owner().isInstance(raw)
                ? raw
                : struct.pin().java(raw);
        for (MemberProperty field : struct.fields()) {
            lane = NO_RESULT;
            value = null;
            if (whole != null) {
                read(field, whole);
            }
            publish(ctx, field.name(), field.pin(), field.type());
        }
        releaseResult();
    }

    // ---- a task ----

    /** The task a task node's call handed back, kept for pulls after the run, as its result is — null for none. */
    @Nullable
    private Object task;
    /** And what its delegate last handed over, for the same pulls. */
    @Nullable
    private Object payload;

    /**
     * Calls a task node's {@code function} — the factory — and publishes the task it made on {@code returnValue}.
     *
     * @return the task, or null when the call made none
     */
    @Nullable
    Object startTask(MemberFunction function, ExecContext ctx) {
        execute(function, ctx);
        task = lane == OBJECT ? value : null;
        return task;
    }

    /**
     * Puts what a task's delegate handed over onto the node's outputs, each property of {@code struct} — the pins its
     * firing gives, as Unreal's async node assigns the delegate's parameters to them.
     */
    void handOver(MemberStruct struct, @Nullable Object handed, ExecContext ctx) {
        payload = handed;
        publishPayload(struct, ctx, null);
    }

    /** What the node handed over last, for a pull after the run — the task, and the delegate's payload. */
    void republishTask(MemberFunction function, @Nullable MemberStruct struct, EvalContext ctx) {
        MemberResult result = function.result();
        ctx.setOutput(MemberNodes.RESULT, result.pin().pin(task));
        if (struct != null) {
            publishPayload(struct, null, ctx);
        }
    }

    private void publishPayload(MemberStruct struct, @Nullable ExecContext exec, @Nullable EvalContext eval) {
        publishFields(struct, payload, exec, eval);
    }

    /**
     * Each property of {@code struct} read off {@code whole} onto the output of its name — a task's payload, a split
     * result; every property's zero for nothing. Then holds none of what it read.
     */
    private void publishFields(
            MemberStruct struct, @Nullable Object handed, @Nullable ExecContext exec, @Nullable EvalContext eval) {
        Object whole = handed == null || struct.owner().isInstance(handed) ? handed : null;
        for (MemberProperty field : struct.fields()) {
            lane = NO_RESULT;
            value = null;
            if (whole != null) {
                read(field, whole);
            }
            if (exec != null) {
                publish(exec, field.name(), field.pin(), field.type());
            } else {
                publish(eval, field.name(), field.pin(), field.type());
            }
        }
        releaseResult();
    }

    // ---- the target pin ----

    /** Marks a wired target pin that brought nothing: the call is dropped. */
    private static final Object MISSING = new Object();

    /**
     * What arrived on the node's target pin: null when it has none or it is unwired — the run's own — and
     * {@link #MISSING} when it is wired and nothing came, which is said once and drops the call.
     */
    @Nullable
    private Object wiredTarget(
            Member member,
            MemberTargets.Rule rule,
            @Nullable ExecContext exec,
            @Nullable EvalContext eval,
            @Nullable ScriptContext run) {
        if (targetPin != WIRED) {
            return null;
        }
        Object value = exec != null ? exec.getInputRaw(ScriptTargets.PORT) : eval.getInputRaw(ScriptTargets.PORT);
        if (value == null) {
            if (!rule.quiet() && run != null) {
                ScriptTargets.warnNothingArrived(member.displayName(), run);
            }
            return MISSING;
        }
        return value;
    }

    // ---- the arguments ----

    /** Binds a call for as long as it runs. ⚠️ A binding is put back, never left: see {@link #call}. */
    private void bind(
            @Nullable ExecContext exec,
            @Nullable EvalContext eval,
            @Nullable ScriptContext run,
            @Nullable Member member,
            List<MemberParam> args) {
        this.exec = exec;
        this.eval = eval;
        this.context = run;
        this.member = member;
        this.args = args;
    }

    /** The latent call's node on the run's host — made once per host, a node's executor keeping to one. */
    @Nullable
    private LatentInfo latent;

    /** Which node a latent function was called from, on which host; null where the run has none to wait under. */
    @Nullable
    private LatentInfo latentInfo() {
        LatentHost host = context == null ? null : context.latent();
        if (host == null) {
            return null;
        }
        NodeModel node = node(exec, eval);
        LatentInfo made = latent;
        if (made == null || made.host() != host || made.node() != node) {
            made = new LatentInfo(node, host);
            latent = made;
        }
        return made;
    }

    @Nullable
    private Object raw(String pin) {
        return exec != null ? exec.getInputRaw(pin) : eval.getInputRaw(pin);
    }

    /**
     * Argument {@code index} as the member takes it. Its pin's value, converted; the script's self for a
     * {@code DefaultToSelf} parameter whose pin is <b>unwired</b> — wired, what arrived is what is passed, null
     * included, as Unreal fills in self only for a pin with no link; and its type's zero for nothing at all — but
     * null for an enum, whose first constant would pass for a choice.
     */
    @Override
    @Nullable
    public Object get(int index) {
        MemberParam param = args.get(index);
        if (param.runContext()) {
            if (param.type() == ScriptContext.class) {
                return context != null ? context : ScriptContext.STANDALONE;
            }
            if (param.type() == LatentInfo.class) {
                return latentInfo();
            }
            // a hidden parameter is what its class's own-target rule gives from the run, as this kind of graph aims it
            // —
            // the activation, in an ability's; ScriptMembers.problemOf refuses one whose rule would want a pin
            return MemberTargets.ownRuleFor(param.type())
                    .inGraph(MemberNodes.graphTypeOf(node(exec, eval).getGraphModel()))
                    .target(null, context, param.type(), cache);
        }
        knowArgs();
        if ((expandingArgs & 1L << index) != 0L) {
            return expanded[index].assemble();
        }
        if (param.type().isEnum() && argUnread(index) && !argWired(index)) {
            // saved as a name the enum no longer has: LDLib2 put the pin's first constant in its place, which the
            // member could not tell from a choice — it gets nothing instead
            return null;
        }
        Object raw = raw(param.name());
        if (raw == null && param.defaultToSelf()) {
            if (argWired(index)) {
                // wired, and nothing came: passed as it is, as Unreal passes None — and said, as a target is
                warnNothingArrived(param);
            } else {
                raw = MemberTargets.selfFor(param.type(), context);
            }
        }
        Object converted = param.pin().java(raw);
        if (converted == null && raw != null) {
            warnUnreadable(param, raw);
        }
        if (converted == null && param.type().isEnum()) {
            // an enum that cannot be read — a saved name no constant has any more reads as nothing — is nothing, not
            // its first constant: the member can tell, and a first constant it cannot tell from a choice would lie
            return null;
        }
        return converted != null ? converted : PinTypes.zero(param.type());
    }

    @Override
    public boolean getBoolean(int index) {
        MemberParam param = args.get(index);
        if (param.pin().unboxed()) {
            return exec != null ? exec.getBool(param.name(), false) : eval.getBool(param.name(), false);
        }
        return get(index) instanceof Boolean flag && flag;
    }

    @Override
    public byte getByte(int index) {
        return get(index) instanceof Number number ? number.byteValue() : 0;
    }

    @Override
    public short getShort(int index) {
        return get(index) instanceof Number number ? number.shortValue() : 0;
    }

    @Override
    public char getChar(int index) {
        return get(index) instanceof Character character ? character : '\0';
    }

    @Override
    public int getInt(int index) {
        MemberParam param = args.get(index);
        if (param.pin().unboxed()) {
            return exec != null ? exec.getInt(param.name(), 0) : eval.getInt(param.name(), 0);
        }
        return get(index) instanceof Number number ? number.intValue() : 0;
    }

    @Override
    public long getLong(int index) {
        MemberParam param = args.get(index);
        if (param.pin().unboxed()) {
            return exec != null ? exec.getLong(param.name(), 0L) : eval.getLong(param.name(), 0L);
        }
        return get(index) instanceof Number number ? number.longValue() : 0L;
    }

    @Override
    public float getFloat(int index) {
        MemberParam param = args.get(index);
        if (param.pin().unboxed()) {
            return exec != null ? exec.getFloat(param.name(), 0f) : eval.getFloat(param.name(), 0f);
        }
        return get(index) instanceof Number number ? number.floatValue() : 0f;
    }

    @Override
    public double getDouble(int index) {
        MemberParam param = args.get(index);
        if (param.pin().unboxed()) {
            return exec != null ? exec.getDouble(param.name(), 0d) : eval.getDouble(param.name(), 0d);
        }
        return get(index) instanceof Number number ? number.doubleValue() : 0d;
    }

    // ---- the result ----

    @Override
    public void returnValue(@Nullable Object value) {
        this.lane = OBJECT;
        this.value = value;
    }

    @Override
    public void returnBoolean(boolean value) {
        this.lane = BOOLEAN;
        this.bits = value ? 1L : 0L;
    }

    @Override
    public void returnInt(int value) {
        this.lane = INT;
        this.bits = value;
    }

    @Override
    public void returnLong(long value) {
        this.lane = LONG;
        this.bits = value;
    }

    @Override
    public void returnFloat(float value) {
        this.lane = FLOAT;
        this.bits = Float.floatToRawIntBits(value);
    }

    @Override
    public void returnDouble(double value) {
        this.lane = DOUBLE;
        this.bits = Double.doubleToRawLongBits(value);
    }

    /**
     * The result onto {@code port}: a plain number through the unboxed lane, anything else converted for its pin. A
     * call that was not made — no target, the wrong side, a throw — hands over its type's zero, as Unreal's outputs
     * are when a call on None is skipped: false, not nothing, for a boolean.
     */
    private void publish(ExecContext ctx, String port, PinType pin, Class<?> type) {
        if (pin.unboxed()) {
            switch (lane == NO_RESULT ? zeroLane(type) : lane) {
                case BOOLEAN -> ctx.setOutput(port, bits != 0L);
                case INT -> ctx.setOutput(port, (int) bits);
                case LONG -> ctx.setOutput(port, bits);
                case FLOAT -> ctx.setOutput(port, Float.intBitsToFloat((int) bits));
                case DOUBLE -> ctx.setOutput(port, Double.longBitsToDouble(bits));
                // a char, the one primitive with no lane: its zero is '\0', not nothing
                default -> ctx.setOutput(port, lane == NO_RESULT ? PinTypes.zero(type) : value);
            }
        } else {
            ctx.setOutput(port, pin.pin(boxed(type)));
        }
    }

    /** {@link #publish(ExecContext, String, PinType, Class)} for a pull. */
    private void publish(EvalContext ctx, String port, PinType pin, Class<?> type) {
        if (pin.unboxed()) {
            switch (lane == NO_RESULT ? zeroLane(type) : lane) {
                case BOOLEAN -> ctx.setOutput(port, bits != 0L);
                case INT -> ctx.setOutput(port, (int) bits);
                case LONG -> ctx.setOutput(port, bits);
                case FLOAT -> ctx.setOutput(port, Float.intBitsToFloat((int) bits));
                case DOUBLE -> ctx.setOutput(port, Double.longBitsToDouble(bits));
                // a char, the one primitive with no lane: its zero is '\0', not nothing
                default -> ctx.setOutput(port, lane == NO_RESULT ? PinTypes.zero(type) : value);
            }
        } else {
            ctx.setOutput(port, pin.pin(boxed(type)));
        }
    }

    /** The lane a zero of {@code type} goes out on, with {@link #bits} cleared to zero. */
    private byte zeroLane(Class<?> type) {
        bits = 0L;
        if (type == boolean.class) {
            return BOOLEAN;
        }
        if (type == long.class) {
            return LONG;
        }
        if (type == float.class) {
            return FLOAT;
        }
        if (type == double.class) {
            return DOUBLE;
        }
        return type == int.class || type == short.class || type == byte.class ? INT : OBJECT;
    }

    /** The result as an object — for a pin that converts it, which a plain number's never does. */
    @Nullable
    private Object boxed(Class<?> type) {
        return switch (lane) {
            case BOOLEAN -> bits != 0L;
            case INT -> (int) bits;
            case LONG -> bits;
            case FLOAT -> Float.intBitsToFloat((int) bits);
            case DOUBLE -> Double.longBitsToDouble(bits);
            case OBJECT -> value;
            default -> PinTypes.zero(type);
        };
    }

    // ---- saying what went wrong, once ----

    /** Where a call runs at all — Unreal absorbs the others silently ({@code Actor.cpp:5486-5487, :5533-5538}). */
    static boolean sideAllows(ScriptSide side, @Nullable ScriptContext context) {
        if (context == null) {
            return side == ScriptSide.BOTH;
        }
        return switch (side) {
            case BOTH -> true;
            case AUTHORITY_ONLY -> context.isServer();
            case COSMETIC -> !context.isDedicatedServer();
        };
    }

    /** No target found: unwired with no self, or an object without the component — said as the rule says it. */
    private static void warnNotFound(
            MemberTargets.Rule rule, Member member, @Nullable Object wired, @Nullable ScriptContext context) {
        if (!rule.quiet() && context != null) {
            rule.warnNone(wired, context, member.owner(), member.displayName());
        }
    }

    /**
     * Something arrived that the parameter cannot take — an object with none of the component below it, a text that
     * is no tag — and the call gets nothing for it, as a target that finds nothing is said.
     */
    private void warnUnreadable(MemberParam param, Object raw) {
        if (context == null || member == null) {
            return;
        }
        String where = ScriptTargets.ownerName(context);
        WarnOnce.warn(
                "member-arg:" + member.ref() + ":" + param.name() + ":" + where,
                "{}'s {} on '{}' got a {} it " + "cannot use as a {} — the call was made with nothing for it",
                member.displayName(),
                MemberDocs.words(param.name()),
                where,
                raw.getClass().getSimpleName(),
                param.type().getSimpleName());
    }

    /** A self pin — one that is the script's own when unwired — was wired, and nothing arrived on it. */
    private void warnNothingArrived(MemberParam param) {
        if (context == null || member == null) {
            return;
        }
        String where = ScriptTargets.ownerName(context);
        WarnOnce.warn(
                "member-arg-null:" + member.ref() + ":" + param.name() + ":" + where,
                "{}'s {} on '{}' is wired " + "but nothing arrived on it — the call was made with nothing for it",
                member.displayName(),
                MemberDocs.words(param.name()),
                where);
    }

    private static void warnThrew(Member member, Throwable e) {
        String key = "member-threw:" + member.ref() + ":" + e.getClass().getName();
        boolean first = !WarnOnce.said(key);
        WarnOnce.warn(
                key,
                "{} ({}) threw {} — this call was dropped, the script goes on",
                member.displayName(),
                member.ref(),
                e.toString());
        if (first) {
            // the one place the stack is worth having: the member's author reads it, not the script's
            EntityStudio.LOGGER.warn("[es] where {} threw", member.ref(), e);
        }
    }
}
