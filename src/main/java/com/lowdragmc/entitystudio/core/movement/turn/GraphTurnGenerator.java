package com.lowdragmc.entitystudio.core.movement.turn;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveSettings;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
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

    /** Which graph, by the reference its side's library resolves. */
    @Configurable(name = "es.movement.turn.graph", tips = "es.movement.turn.graph.tip")
    public String graphRef = "";

    private static final float[] EMPTY = new float[0];

    // the asset, re-resolved whenever the reference or the library changes; never authored
    @Nullable
    private transient CompiledMoveGraph bound;
    @Nullable
    private transient MoveGraphAssets boundTo;
    private transient String boundRef = "";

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
    public Vector3f getTurn(float targetYaw, float targetPitch, float targetRoll,
                            MoveState state, MoveInput input, MoveEnv env, MoveSettings settings,
                            float dt, ProposedMove proposed, Vector3f out) {
        out.zero();
        CompiledMoveGraph graph = bind(env);
        if (graph == null || dt <= 0f) {
            // ⚠️ Zero rather than the default rule. A mode that has been given a generator has said
            // what it wants to turn by; quietly turning at MoveSettings.turnRate instead, because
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

    @Nullable
    private CompiledMoveGraph bind(MoveEnv env) {
        MoveGraphAssets assets = env.moveGraphs;
        if (assets == null || graphRef.isEmpty()) {
            return null;
        }
        if (assets == boundTo && graphRef.equals(boundRef) && bound != null) {
            return bound;
        }
        boundTo = assets;
        boundRef = graphRef;
        bound = assets.graph(graphRef);
        if (bound != null) {
            ctx = MoveGraphContext.newBlock();
            regs = new float[bound.registerCount()];
            parameters = bound.newParameters();
            carried = bound.newState();
            results = new float[MoveGraphResult.SIZE + carried.length];
        }
        return bound;
    }

    /**
     * ⚠️ The reference is the only field, and it is written last and read whole, because an asset
     * reference is an arbitrary string — {@code file(./ldlib2/.../Turn.es_move_graph.nbt)} — and
     * splitting it on spaces would cut a path that happened to contain one.
     */
    @Override
    protected String writeFields() {
        return graphRef;
    }

    @Override
    protected void readFields(String[] fields) {
        graphRef = fields.length == 0 ? "" : String.join(" ", fields);
    }

    @Override
    public TurnGenerator copy() {
        GraphTurnGenerator copy = new GraphTurnGenerator();
        copy.graphRef = graphRef;
        return copy;
    }
}
