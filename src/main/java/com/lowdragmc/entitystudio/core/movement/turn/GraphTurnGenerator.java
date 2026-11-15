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
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * A turn generator an author drew — Unreal's {@code UBlueprintableTurnGenerator}. {@link TurnGenerator} is the Java
 * half; Unreal ships both so that a project wanting "snap to the nearest enemy while this attack plays" does not need
 * a compiler to say so.
 *
 * <p>An ordinary move graph run once per tick, arranged exactly as {@code GraphLayeredMove} (the same
 * {@code CompiledMoveGraph}, frame and result block), except:
 *
 * <ul>
 *   <li>the target orientation arrives in the frame as {@code target_yaw} / {@code target_pitch} /
 *       {@code target_roll} ({@link MoveGraphContext#patchTurn}), the {@code TargetOrientation} argument of Unreal's
 *       {@code GetTurn};
 *   <li>only the angular parts of the result are read. A velocity set here is unheard rather than wrong: this answers
 *       "how fast to turn", and the linear half belongs to the mode or a layered move.
 * </ul>
 *
 * <p>No state between ticks. {@link TurnGenerator} forbids it as every mode does (the solver is pure, and a field
 * written during a tick would survive a rollback), and a graph is held to it by getting a zeroed state block every
 * tick that is never copied back. A rule that needs memory is a layered move, which has a replicated place for it.
 */
public class GraphTurnGenerator extends TurnGenerator {

    public static final String ID = "es:graph";

    /**
     * Which graph, by the reference its side's library resolves.
     *
     * <p>A plain string, which the Inspector must not draw as a text box (an author would type
     * {@code file(./ldlib2/…/Turn.es_move_graph.nbt)} from memory). The asset picker lives in {@code runtime}, and
     * {@code ArchitectureGuardTest.theReplayedSimulationIsPure} forbids {@code core/movement} from naming anything
     * outside itself, so the row is drawn on the other side of that line ({@code TurnGeneratorRows}), as every replayed
     * type's is.
     */
    @Configurable(name = "es.movement.turn.graph", tips = "es.movement.turn.graph.tip")
    public String graphRef = "";

    /**
     * What the author filled in for the graph's declared variables ({@code MoveGraphDocument.Var}), by name. A layered
     * move's come from the {@code Queue Layered Move} node's pins; a turn generator has no caller, so they come from
     * here — without them the graph runs on its defaults forever, and "a leash of 50" is a number only its author can
     * change.
     *
     * <p>By name, not slot: slots move when a graph gains or loses a variable, and this is persisted in a prefab that
     * outlives the graph's editing. A name that no longer exists is ignored on bind, the forgiving rule the readings
     * follow.
     *
     * <p>Not {@code @Configurable}: the rows are one per declared variable of whichever graph is referenced, which no
     * annotation can describe. {@code TurnGeneratorRows} builds them with {@code VarTypeRows}, the builder the
     * animation blueprint's variables use.
     *
     * <p>A value is an array, not a float: a vector variable is three consecutive slots, and held as one float only
     * its first component was reachable.
     */
    private final LinkedHashMap<String, float[]> values = new LinkedHashMap<>();

    /** One component of the value authored for {@code name}, or {@code fallback} when nothing was. */
    public float value(String name, int component, float fallback) {
        float[] authored = values.get(name);
        return authored == null || component < 0 || component >= authored.length ? fallback : authored[component];
    }

    /**
     * Sets one component, growing the entry to {@code width} the first time.
     *
     * <p>No "clear it back to the graph's default": the rows that write this (a number box, a checkbox) always have a
     * value, and an overload nothing could call would only read like an escape hatch. A value equal to the graph's
     * default has the same effect as none.
     */
    public void setValue(String name, int component, int width, float authored) {
        if (component < 0 || component >= width) {
            return;
        }
        float[] held = values.computeIfAbsent(name, key -> new float[width]);
        if (held.length < width) {
            held = Arrays.copyOf(held, width);
            values.put(name, held);
        }
        held[component] = authored;
        valuesEdited = true; // so the next tick refills the parameter block
    }

    private static final float[] EMPTY = new float[0];

    // the compiled drawing this generator last saw: not a cache but a comparison, since the blocks below are sized
    // from it and rebuilt when it is a different object. See bind().
    @Nullable
    private transient CompiledMoveGraph bound;
    /** What {@link #bound} was compiled from, held so it stays the graph handed out ({@link MoveGraphAssets#source}). */
    @Nullable
    private transient Object boundSource;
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
            // Zero rather than the default rule: a mode given a generator has said what it turns by, and quietly
            // turning at the turning rate because the asset did not load is a "nearly right" nobody notices.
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
        // never copied back out: a generator that remembered something would be state the rollback does not restore
        Arrays.fill(combined, parameters.length, combined.length, 0f);
        return combined;
    }

    private transient float[] combined = EMPTY;
    private final transient Vector3f scratchForward = new Vector3f();

    /**
     * The compiled drawing, asked for every tick rather than cached by reference: a cache keyed on the library and the
     * reference string (both stable for a mover's life) meant an edited graph never reached an existing body. The
     * layer below is already the cache and follows the asset ({@code ESAssetKinds.COMPILED_MOVE_GRAPH} compiles once
     * per saved asset, so a re-save is a new program).
     *
     * <p>The blocks are rebuilt only when the compiled graph is a different object (a different program, register
     * count and layout); the authored values are refilled then and whenever one is edited.
     */
    @Nullable
    private CompiledMoveGraph bind(MoveEnv env) {
        MoveGraphAssets assets = env.moveGraphs;
        if (assets == null || graphRef.isEmpty()) {
            return null;
        }
        CompiledMoveGraph resolved = assets.graph(graphRef);
        if (resolved != null && resolved != bound) {
            // the saved graph held first, then the compile asked again: held, it is what that compile is of
            boundSource = assets.source(graphRef);
            CompiledMoveGraph again = assets.graph(graphRef);
            resolved = again != null ? again : resolved;
        }
        if (resolved != null && (resolved != bound || valuesEdited)) {
            if (resolved != bound) {
                ctx = MoveGraphContext.newBlock();
                regs = new float[resolved.registerCount()];
                carried = resolved.newState();
                results = new float[MoveGraphResult.SIZE + carried.length];
            }
            // over the graph's own defaults, and only where an author set something, so a variable added to the
            // graph after this was authored takes its declared default rather than a zero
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
     * <p>The reference is written last and read whole: an asset reference is an arbitrary string that may contain
     * spaces, so everything of known length comes before it, hence the count and the per-entry width. Names are
     * escaped ({@link #escape}) because nothing stops a variable called {@code hang time}: one space would misalign
     * every field after it and the reference would absorb the rest, a generator pointing at nothing.
     */
    @Override
    protected String writeFields() {
        StringBuilder out = new StringBuilder().append(values.size());
        for (Map.Entry<String, float[]> entry : values.entrySet()) {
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
            graphRef = "";
            return;
        }
        int read = 1;
        for (int i = 0; i < count && read + 1 < fields.length; i++) {
            String name = unescape(fields[read]);
            // a width that will not parse or runs off the end stops the loop rather than reading the reference as
            // numbers: a malformed entry loses the values, not the graph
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
        graphRef = read >= fields.length ? "" : String.join(" ", Arrays.copyOfRange(fields, read, fields.length));
    }

    @Override
    public TurnGenerator copy() {
        GraphTurnGenerator copy = new GraphTurnGenerator();
        copy.graphRef = graphRef;
        values.forEach((name, held) -> copy.values.put(name, held.clone()));
        return copy;
    }
}
