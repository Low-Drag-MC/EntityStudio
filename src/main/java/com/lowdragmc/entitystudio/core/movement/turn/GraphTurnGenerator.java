package com.lowdragmc.entitystudio.core.movement.turn;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.graph.CompiledMoveGraph;
import com.lowdragmc.entitystudio.core.movement.graph.MoveGraphAssets;
import com.lowdragmc.entitystudio.core.movement.graph.MoveGraphContext;
import com.lowdragmc.entitystudio.core.movement.graph.MoveGraphResult;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>A turn generator an author drew</b> — Unreal's {@code UBlueprintableTurnGenerator}
 * ({@code ModularMovement.h:88-92}), whose entire reason for existing its own comment gives: "Base
 * class for blueprint-implemented turn generators."
 *
 * <p>The Java half of this feature is {@link TurnGenerator}: subclass it, and a mode can be handed
 * one. This is the other half, and Unreal ships both for the same reason — a project that wants
 * "snap to the nearest enemy while this attack plays" should not need a compiler to say so.
 *
 * <h2>How the graph is asked</h2>
 *
 * <p>It is an ordinary move graph, run once per tick, and the arrangement is
 * {@code GraphLayeredMove}'s exactly — the same {@code CompiledMoveGraph}, the same frame, the same
 * result block. Only two things are particular to this caller:
 *
 * <ul>
 *   <li>the <b>target orientation</b> arrives in the frame, as {@code target_yaw} /
 *       {@code target_pitch} / {@code target_roll} — {@link MoveGraphContext#patchTurn}, which is
 *       the {@code TargetOrientation} argument of Unreal's {@code GetTurn};</li>
 *   <li>only the <b>angular</b> thirds of the result are read. A graph here that sets a velocity is
 *       not wrong so much as unheard: this seam answers "how fast to turn", and the linear half of
 *       a proposal belongs to the mode or to a layered move.</li>
 * </ul>
 *
 * <p>⚠️ <b>No state between ticks.</b> {@link TurnGenerator} forbids it for the reason every mode
 * does — the solver is a pure function and a field written during a tick would survive a rollback —
 * and a graph is held to the same rule here by being given a fresh state block it never reads back.
 * A rule that needs memory is a layered move, which has a replicated place to put it.
 */
public class GraphTurnGenerator extends TurnGenerator {

    public static final String ID = "es:graph";

    /**
     * Which graph, by the reference its side's library resolves.
     *
     * <p>⚠️ <b>A plain string, and the Inspector must not draw it as one.</b> An asset picker lives
     * in {@code runtime}, and {@code ArchitectureGuardTest.theReplayedSimulationIsPure} forbids
     * {@code core/movement} from naming anything outside itself — so the row is drawn on the other
     * side of that line ({@code TurnGeneratorRows}), the same split every other drawing of a
     * replayed type makes. It was a bare text box for one commit, which meant an author had to type
     * {@code file(./ldlib2/…/Turn.es_move_graph.nbt)} from memory.
     */
    @Configurable(name = "es.movement.turn.graph", tips = "es.movement.turn.graph.tip")
    public String graphRef = "";

    /**
     * <b>What the author filled in for the graph's declared variables</b>, by name.
     *
     * <p>A graph declares its parameters ({@code MoveGraphDocument.Var}) and every activation gets a
     * block of them. A layered move's come from the {@code Queue Layered Move} node's pins; a turn
     * generator has no caller to ask, so they come from here — and without them the graph runs on
     * its authored defaults forever, which makes "a leash of 50" a number only its author can
     * change.
     *
     * <p>⚠️ <b>By name, not by slot.</b> Slots move when a graph gains or loses a variable, and this
     * value is persisted in a prefab that outlives the graph's editing. A name that no longer exists
     * is dropped on bind, which is the same forgiving rule the readings follow.
     *
     * <p>⚠️⚠️ Not {@code @Configurable}: the rows are one per declared variable of whichever graph
     * is referenced, which no annotation can describe. {@code TurnGeneratorRows} builds them from
     * {@code VarTypeRows}, which is the same builder the animation blueprint's variables use.
     *
     * <p>⚠️⚠️⚠️ <b>A value is an array, not a float.</b> A graph variable is a {@code VarType} and
     * a vector one is three consecutive slots — held as a single float this was editable in its
     * first component and unreachable in the other two, which is the exact failure {@code VarTypeRows}
     * was written to stop happening a fourth time.
     */
    private final java.util.LinkedHashMap<String, float[]> values = new java.util.LinkedHashMap<>();

    /** One component of the value authored for {@code name}, or {@code fallback} when nothing was. */
    public float value(String name, int component, float fallback) {
        float[] authored = values.get(name);
        return authored == null || component < 0 || component >= authored.length ? fallback : authored[component];
    }

    /**
     * Sets one component, growing the entry to {@code width} the first time.
     *
     * <p>⚠️ There is no "clear it back to the graph's default": the rows that write this are a
     * number box and a checkbox, which always have a value to write, and an overload nothing could
     * call would be an escape hatch that only reads like one. A value equal to the graph's own
     * default has the same effect as never having set it.
     */
    public void setValue(String name, int component, int width, float authored) {
        if (component < 0 || component >= width) {
            return;
        }
        float[] held = values.computeIfAbsent(name, key -> new float[width]);
        if (held.length < width) {
            held = java.util.Arrays.copyOf(held, width);
            values.put(name, held);
        }
        held[component] = authored;
        valuesEdited = true; // so the next tick refills the parameter block
    }

    private static final float[] EMPTY = new float[0];

    // the compiled drawing this generator last saw — not a cache of it, a comparison: the blocks
    // below are sized from it, so they are rebuilt when it is a different object. See bind().
    @Nullable
    private transient CompiledMoveGraph bound;
    /** An authored value changed, so the parameter block has to be refilled once. */
    private transient boolean valuesEdited;

    private transient float[] ctx = EMPTY;
    private transient float[] regs = EMPTY;
    private transient float[] parameters = EMPTY;
    private transient float[] carried = EMPTY;
    private transient float[] results = EMPTY;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public Vector3f getTurn(
            float targetYaw,
            float targetPitch,
            float targetRoll,
            MoveState state,
            MoveInput input,
            MoveEnv env,
            SharedSettings settings,
            float dt,
            ProposedMove proposed,
            Vector3f out) {
        out.zero();
        CompiledMoveGraph graph = bind(env);
        if (graph == null || dt <= 0f) {
            // ⚠️ Zero rather than the default rule. A mode that has been given a generator has said
            // what it wants to turn by; quietly turning at the turning rate instead, because
            // the asset happened not to load, is the kind of "nearly right" that is found months
            // later by somebody wondering why one character ignores its dial.
            return out;
        }
        MoveGraphContext.fillFrame(ctx, state, input, env, settings, scratchForward);
        MoveGraphContext.patchTurn(ctx, targetYaw, targetPitch, targetRoll);

        graph.runGenerate(withState(), ctx, regs, results);
        out.x = results[MoveGraphResult.ANGULAR_PITCH];
        out.y = results[MoveGraphResult.ANGULAR_YAW];
        out.z = results[MoveGraphResult.ANGULAR_ROLL];
        return out;
    }

    /** The parameter space the program loads from: the graph's own, then a state block it may use. */
    private float[] withState() {
        if (combined.length != parameters.length + carried.length) {
            combined = new float[parameters.length + carried.length];
        }
        System.arraycopy(parameters, 0, combined, 0, parameters.length);
        // ⚠️ Deliberately NOT copied back out afterwards. See the class note: a generator that
        // remembered something would be state the rollback does not restore.
        java.util.Arrays.fill(combined, parameters.length, combined.length, 0f);
        return combined;
    }

    private transient float[] combined = EMPTY;
    private final transient Vector3f scratchForward = new Vector3f();

    /**
     * The compiled drawing, re-asked every tick.
     *
     * <p>⚠️⚠️⚠️ <b>Asked, not cached by reference.</b> This held on to whatever it first resolved,
     * keyed on the library object and the reference string — and both of those are stable for a
     * mover's whole life, so <b>editing the graph never reached a body that already existed</b>:
     * re-spawn or re-mount, or watch your change do nothing. The layer below is already the cache
     * and it follows the asset itself <i>precisely</i> to avoid that ({@code ESAssetKinds
     * .COMPILED_MOVE_GRAPH} is compiled once per saved asset, so a re-save is a new program), so a
     * second cache keyed by name on top of it put the problem straight back.
     *
     * <p>The blocks are still only rebuilt when the compiled graph actually changes — a different
     * object means a different program, different register counts and a different layout — and the
     * authored values are refilled then and whenever one of them is edited.
     */
    @Nullable
    private CompiledMoveGraph bind(MoveEnv env) {
        MoveGraphAssets assets = env.moveGraphs;
        if (assets == null || graphRef.isEmpty()) {
            return null;
        }
        CompiledMoveGraph resolved = assets.graph(graphRef);
        if (resolved != null && (resolved != bound || valuesEdited)) {
            if (resolved != bound) {
                ctx = MoveGraphContext.newBlock();
                regs = new float[resolved.registerCount()];
                carried = resolved.newState();
                results = new float[MoveGraphResult.SIZE + carried.length];
            }
            // ⚠️ Over the graph's own defaults, and only where an author actually said something —
            // so a variable added to the graph after this was authored takes the value its author
            // gave it, rather than a zero from a block nobody filled.
            parameters = resolved.newParameters();
            for (CompiledMoveGraph.Parameter parameter : resolved.parameters()) {
                float[] authored = values.get(parameter.name());
                if (authored == null) {
                    continue;
                }
                int width = Math.min(parameter.type().width(), authored.length);
                for (int c = 0; c < width && parameter.slot() + c < parameters.length; c++) {
                    parameters[parameter.slot() + c] = authored[c];
                }
            }
            valuesEdited = false;
        }
        bound = resolved;
        return bound;
    }

    /**
     * {@code <count> (<name> <width> <value>…)* <ref>}.
     *
     * <p>⚠️ <b>The reference is written LAST and read whole</b>, because an asset reference is an
     * arbitrary string — {@code file(./ldlib2/.../Turn.es_move_graph.nbt)} — and splitting it on
     * spaces would cut a path that happened to contain one. Everything of known length therefore
     * has to come before it, which is what the count and the per-entry width are for.
     *
     * <p>⚠️⚠️ And the <b>names are escaped</b>, because nothing stops an author calling a graph
     * variable {@code hang time}. One space in a name misaligns every field after it and the
     * reference silently absorbs the remainder — a generator that points at nothing, from renaming
     * a variable. {@link #escape} is total, so the question does not have to be asked.
     */
    @Override
    protected String writeFields() {
        StringBuilder out = new StringBuilder().append(values.size());
        for (java.util.Map.Entry<String, float[]> entry : values.entrySet()) {
            float[] held = entry.getValue();
            out.append(' ').append(escape(entry.getKey())).append(' ').append(held.length);
            for (float component : held) {
                out.append(' ').append(component);
            }
        }
        return out.append(' ').append(graphRef).toString();
    }

    /** Percent-escaping, over the two characters that would break the field split. */
    private static String escape(String name) {
        return name.replace("%", "%25").replace(" ", "%20");
    }

    private static String unescape(String field) {
        return field.replace("%20", " ").replace("%25", "%");
    }

    @Override
    protected void readFields(String[] fields) {
        values.clear();
        if (fields.length == 0) {
            graphRef = "";
            return;
        }
        int count;
        try {
            count = Integer.parseInt(fields[0]);
        } catch (NumberFormatException malformed) {
            // ⚠️ Written before the count existed: the whole thing was the reference. Reading it
            // that way keeps every prefab authored in that window working, and costs one branch.
            graphRef = String.join(" ", fields);
            return;
        }
        int read = 1;
        for (int i = 0; i < count && read + 1 < fields.length; i++) {
            String name = unescape(fields[read]);
            // ⚠️ A width that will not parse, or one that runs off the end, stops the loop rather
            // than reading the reference as numbers: a malformed entry loses the values, and losing
            // the reference as well would lose the graph.
            int width = (int) floatAt(fields, read + 1, -1f);
            if (width < 0 || read + 2 + width > fields.length) {
                break;
            }
            float[] held = new float[width];
            for (int c = 0; c < width; c++) {
                held[c] = floatAt(fields, read + 2 + c, 0f);
            }
            values.put(name, held);
            read += 2 + width;
        }
        graphRef = read >= fields.length
                ? ""
                : String.join(" ", java.util.Arrays.copyOfRange(fields, read, fields.length));
    }

    @Override
    public TurnGenerator copy() {
        GraphTurnGenerator copy = new GraphTurnGenerator();
        copy.graphRef = graphRef;
        values.forEach((name, held) -> copy.values.put(name, held.clone()));
        return copy;
    }
}
