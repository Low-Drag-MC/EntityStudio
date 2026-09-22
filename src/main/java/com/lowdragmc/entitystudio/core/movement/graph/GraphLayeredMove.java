package com.lowdragmc.entitystudio.core.movement.graph;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMove;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMoveType;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMoves;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>A layered move somebody authored as a graph</b> — the runtime side of
 * {@link CompiledMoveGraph}.
 *
 * <p>Unreal's pairing, transcribed: the graph is the shared logic
 * ({@code ULayeredMoveLogic}) and this is one activation of it
 * ({@code FLayeredMoveInstancedData}) — a reference, a parameter block and a state block. Everything
 * else about it is an ordinary {@link LayeredMove}: it lives in {@code MoveState.layered}, so it is
 * snapshotted, replicated, rolled back, saved, and mixed against the mode exactly as a hand-written
 * one is. Nothing downstream knows the difference.
 *
 * <h2>⚠️⚠️⚠️ One registered kind for all of them</h2>
 *
 * <p>{@link #TYPE} is registered once and every authored graph travels inside it, distinguished by
 * {@link #graphRef} in the payload. Registering a kind per asset would fold the asset library into
 * the wire index — and the two ends deliberately hold different libraries, so the indices would
 * disagree and a move would decode as a different move. See {@code CompiledMoveGraph.ref}.
 *
 * <h2>⚠️ A graph this side does not have is inert, not fatal</h2>
 *
 * <p>{@link #bind} answers null when the reference resolves to nothing, and then this contributes
 * nothing and reports itself finished. That is the same call {@code MontageRootMotionMove} makes,
 * and it is the only safe one: this is decoded inside a packet handler and run inside a solver
 * halfway through a tick, neither of which is a place to throw over an asset a server happens not
 * to ship.
 */
public final class GraphLayeredMove extends LayeredMove {

    public static final LayeredMoveType<GraphLayeredMove> TYPE =
            LayeredMoves.register("es:graph", GraphLayeredMove::new);

    /** Which graph, by the reference its side's library resolves. */
    public String graphRef = "";

    /** What the caller filled in when it queued this — the graph's exposed variables. */
    private float[] parameters = EMPTY;

    /** What the graph keeps between ticks. Part of the state, so it rolls back and replicates. */
    private float[] carried = EMPTY;

    private static final float[] EMPTY = new float[0];

    public GraphLayeredMove() {
    }

    /**
     * An activation of {@code graph}, with its authored defaults applied.
     *
     * <p>⚠️ The settings are <b>copied onto the instance</b> rather than read through the graph
     * every tick. They are ordinary {@link LayeredMove} fields, which means a caller may override
     * one for a particular activation — a heavier knockback that overrides where the light one adds
     * — and it means the wire form is unchanged. Unreal does the same: the logic class carries
     * defaults and the activation carries the values.
     */
    public static GraphLayeredMove of(CompiledMoveGraph graph) {
        GraphLayeredMove move = new GraphLayeredMove();
        move.graphRef = graph.ref();
        move.parameters = graph.newParameters();
        move.carried = graph.newState();
        move.mixMode = graph.mixMode();
        move.priority = graph.priority();
        move.duration = graph.defaultDuration();
        graph.copyFinishInto(move.finish);
        move.bound = graph;
        move.allocate(graph);
        return move;
    }

    /** Fills in one of the graph's exposed parameters, by index. */
    public void setParameter(int index, float value) {
        if (index >= 0 && index < parameters.length) {
            parameters[index] = value;
        }
    }

    /**
     * Fills in one of the graph's exposed parameters <b>by name</b> — what a caller who queued the
     * move by reference has.
     *
     * @return whether the graph declares one by that name
     */
    public boolean setParameter(String name, float... values) {
        return bound != null && bound.setParameter(parameters, name, values);
    }

    @Override
    public LayeredMoveType<?> type() {
        return TYPE;
    }

    @Override
    public boolean generateMove(MoveState state, MoveInput input, MoveEnv env,
                                SharedSettings settings, ProposedMove out) {
        CompiledMoveGraph graph = bind(env);
        if (graph == null || !(input.dt > 0f)) {
            return false;
        }
        // ⚠️ Filled here rather than once per mover and shared. It is two trigonometry calls, and a
        // mover under several graph moves at once pays them per move — which is the cost of the
        // group's `generateMove` contract not carrying a scratch. Worth revisiting only if a profile
        // says so: the ordinary body is under nought or one of these.
        MoveGraphContext.fillFrame(ctx, state, input, env, settings, forward);
        MoveGraphContext.patchMove(ctx, elapsed, duration, remaining(input.dt));

        // ⚠️⚠️ OnStart runs on the first tick rather than when the move was queued, so that it sees a
        // real frame — Unreal hands its own a time step for the same reason. The gate is `elapsed`,
        // which needs no extra field and is exactly right under replay: the group advances it after
        // generating, so a replay resuming from a snapshot taken mid-move arrives here with elapsed
        // already past zero and does not start the move over.
        if (elapsed == 0f && graph.hasStartRule()) {
            graph.runStart(withState(), ctx, regs, carried);
        }

        graph.runGenerate(withState(), ctx, regs, results);
        boolean contributed = MoveGraphResult.applyTo(results, 0, out, graph.modes());
        // the new state, which is the second half of the answer — see MoveGraphResult
        System.arraycopy(results, MoveGraphResult.SIZE, carried, 0, carried.length);
        return contributed;
    }

    /**
     * The block the program reads as parameters: what was queued, then what the move is carrying.
     *
     * <p>One block rather than two because {@code ExprProgram} has one {@code OP_LOAD_PARAM} space —
     * and because the distinction is the author's, not the machine's: a parameter is a slot nothing
     * writes and a state variable is one {@code GenerateMove} answers with. The compiler knows which
     * is which and emits the right index; at run time they are the same array.
     */
    private float[] withState() {
        if (combined.length != parameters.length + carried.length) {
            combined = new float[parameters.length + carried.length];
        }
        System.arraycopy(parameters, 0, combined, 0, parameters.length);
        System.arraycopy(carried, 0, combined, parameters.length, carried.length);
        return combined;
    }

    /**
     * ⚠️ Three ways to be done, and the order matters.
     *
     * <p>A move whose graph this side does not have goes first: it can never contribute, so leaving
     * it in the group would be a slot of {@code MAX_MOVES} held for ever by something inert. A move
     * that has not been asked to run yet falls through to the ordinary duration rule rather than
     * being dropped — it has not failed, it simply has not started.
     */
    @Override
    public boolean isFinished(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings) {
        CompiledMoveGraph graph = bind(env);
        if (failedToBind) {
            return true;
        }
        if (graph != null && graph.hasFinishedRule()) {
            // ⚠️ The frame is filled HERE rather than reused from the last generate: the group asks
            // this before anything has run this tick, so the cached one would be a tick old — and
            // the clock it is nearly always about (`elapsed`) would answer one tick short, which is
            // an off-by-one in when a move ends.
            MoveGraphContext.fillFrame(ctx, state, input, env, settings, forward);
            MoveGraphContext.patchMove(ctx, elapsed, duration, remaining(input.dt));
            if (graph.runFinished(withState(), ctx, regs)) {
                return true;
            }
        }
        return super.isFinished();
    }

    // ---- binding ----

    @Nullable
    private CompiledMoveGraph bind(MoveEnv env) {
        MoveGraphAssets assets = env.moveGraphs;
        if (assets == null || graphRef.isEmpty()) {
            failedToBind = true;
            return null;
        }
        if (assets == boundTo && bound != null) {
            return bound;
        }
        boundTo = assets;
        bound = assets.graph(graphRef);
        failedToBind = bound == null;
        if (bound != null) {
            if (parameters.length != bound.parameterCount()) {
                parameters = java.util.Arrays.copyOf(parameters, bound.parameterCount());
            }
            if (carried.length != bound.stateCount()) {
                carried = java.util.Arrays.copyOf(carried, bound.stateCount());
            }
            allocate(bound);
        }
        return bound;
    }

    /** Sizes the scratch this activation runs in. Not state: filled before it is read, every tick. */
    private void allocate(CompiledMoveGraph graph) {
        ctx = MoveGraphContext.newBlock();
        regs = new float[graph.registerCount()];
        results = new float[MoveGraphResult.SIZE + graph.stateCount()];
        combined = new float[parameters.length + carried.length];
    }

    @Nullable
    private transient CompiledMoveGraph bound;
    @Nullable
    private transient MoveGraphAssets boundTo;
    private transient boolean failedToBind;
    private transient float[] ctx = EMPTY;
    private transient float[] regs = EMPTY;
    private transient float[] results = EMPTY;
    private transient float[] combined = EMPTY;
    private final transient Vector3f forward = new Vector3f();

    // ---- state ----

    @Override
    public void write(ESStateOut out) {
        writeBase(out);
        out.utf(graphRef);
        out.varInt(parameters.length);
        for (float parameter : parameters) {
            out.f32(parameter);
        }
        out.varInt(carried.length);
        for (float value : carried) {
            out.f32(value);
        }
    }

    @Override
    public void read(ESStateIn in) {
        readBase(in);
        graphRef = in.utf();
        parameters = new float[Math.max(0, in.varInt())];
        for (int i = 0; i < parameters.length; i++) {
            parameters[i] = in.f32();
        }
        carried = new float[Math.max(0, in.varInt())];
        for (int i = 0; i < carried.length; i++) {
            carried[i] = in.f32();
        }
        // re-resolved on the next tick against whatever library this side has
        bound = null;
        boundTo = null;
        failedToBind = false;
        combined = new float[parameters.length + carried.length];
    }

    @Override
    public LayeredMove copy() {
        GraphLayeredMove copy = copyBase(new GraphLayeredMove());
        copy.graphRef = graphRef;
        copy.parameters = parameters.clone();
        copy.carried = carried.clone();
        copy.combined = combined.clone();
        // ⚠️ The binding is carried but the scratch is not shared: a snapshot and the live move must
        // not write into each other's registers, which is the same rule LayeredMove.copy states
        // about elapsed.
        copy.bound = bound;
        copy.boundTo = boundTo;
        copy.failedToBind = failedToBind;
        if (bound != null) {
            copy.allocate(bound);
        }
        return copy;
    }
}
