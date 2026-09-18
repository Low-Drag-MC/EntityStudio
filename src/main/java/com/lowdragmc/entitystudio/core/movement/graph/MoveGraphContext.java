package com.lowdragmc.entitystudio.core.movement.graph;

import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveSettings;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import org.joml.Vector3f;

/**
 * <b>The movement frame, as a block of floats</b> — everything an authored movement graph may read,
 * and the only thing it may read.
 *
 * <p>An {@code ExprProgram} reads its world through {@code OP_LOAD_CTX}, which is an index into one
 * float array. This class is that array's layout: what is at each index, filled from the same four
 * arguments the solver hands a {@code MovementMode} and a {@code LayeredMove}.
 *
 * <h2>⚠️⚠️⚠️ This is the purity boundary, spelled as data</h2>
 *
 * <p>{@code MoveSolver.step} is a pure function — no clock, no world, no RNG — because client
 * prediction is "restore a snapshot and replay the inputs since", and each of those is a way a
 * replay could reach a different answer. An authored graph running inside it inherits that
 * obligation, and the way it is <b>enforced</b> rather than merely documented is that a graph has no
 * way to ask a question except by reading one of these slots. There is no block lookup, no entity,
 * no level, no {@code System.currentTimeMillis}: the world arrives already sampled in
 * {@link MoveEnv}, which is exactly the rule the hand-written modes already follow.
 *
 * <h2>Filled once per round, patched per move</h2>
 *
 * <p>Everything from {@link #DT} down describes the <b>tick</b> and is the same for every source
 * that generates in it, so {@link #fillFrame} runs once and the several layered moves a mover is
 * under share the answer — which is what keeps the two trigonometry calls behind {@link #FORWARD_X}
 * from being paid per move. The three slots above it belong to one move and are written by
 * {@link #patchMove} just before that move runs.
 *
 * <h2>⚠️ Appending is free; renumbering is not</h2>
 *
 * <p>These indices are baked into compiled programs. A compiled graph is an in-memory artifact
 * rebuilt from the IR on load, so the numbers do not reach a save file — but two programs compiled
 * by different builds must never meet, and the cheapest way to guarantee that is to only ever add at
 * the end.
 */
public final class MoveGraphContext {

    // ---- the move's own clock: written per move, see patchMove ----

    /** Seconds this source has been running. A mode's is its time in the mode. */
    public static final int ELAPSED = 0;
    /** Seconds it lasts; 0 means one tick and negative means until cancelled. Zero for a mode. */
    public static final int DURATION = 1;
    /** How much of this tick is left before it expires — {@code LayeredMove.remaining}. */
    public static final int REMAINING = 2;

    // ---- the tick ----

    /** Seconds this slice covers. ⚠️ A slice, not a tick: a mode change splits one. */
    public static final int DT = 3;

    // ---- the body ----

    public static final int VELOCITY_X = 4;
    public static final int VELOCITY_Y = 5;
    public static final int VELOCITY_Z = 6;
    /** Derived, because nearly every move compares against it and the graph would recompute it. */
    public static final int HORIZONTAL_SPEED = 7;
    public static final int YAW = 8;
    public static final int PITCH = 9;
    public static final int ROLL = 10;
    /**
     * Which way the body points, horizontally — {@link Orientation#forward} with the pitch zeroed.
     *
     * <p>Derived here rather than left to the graph: it is two trigonometry calls and it is what
     * every "go forwards" move needs, so deriving it in the graph would pay for them per move and
     * invite each author to get {@code Orientation}'s sign convention wrong separately.
     */
    public static final int FORWARD_X = 11;
    public static final int FORWARD_Y = 12;
    public static final int FORWARD_Z = 13;

    // ---- what was asked for ----

    public static final int INTENT_X = 14;
    public static final int INTENT_Y = 15;
    public static final int INTENT_Z = 16;
    /**
     * {@code MoveInput.flags} as a float — a bit set, tested by a native function rather than by an
     * instruction.
     *
     * <p>Whole rather than one slot per flag because the set is <b>open</b>: {@code MoveFlags} lets
     * a name claim a bit, so a layout with a slot per flag would be a layout that changes when a
     * mod adds one. Exact to 2^24, which is far past the bit budget.
     */
    public static final int FLAGS = 17;

    // ---- the world, already sampled: the only way it gets in ----

    public static final int GRAVITY = 18;
    public static final int GROUND_FRICTION = 19;
    /** 1 when the body is in water or lava, else 0. */
    public static final int IN_FLUID = 20;
    public static final int FLUID_HEIGHT = 21;
    public static final int STEP_HEIGHT = 22;
    public static final int SPEED_FACTOR = 23;

    // ---- the legs, when this mover has any ----

    /**
     * 1 when the body is standing on something.
     *
     * <p>⚠️ All six of these read <b>0</b> on a mover with no {@link CharacterMoveBlock} — a flying
     * sword has no legs, no jump count and no crouch. Answering zero rather than failing is what
     * lets one graph be queued onto any mover: a knockback does not care, and a graph that does care
     * is a graph an author wrote for a character.
     */
    public static final int GROUNDED = 24;
    public static final int GROUND_NORMAL_X = 25;
    public static final int GROUND_NORMAL_Y = 26;
    public static final int GROUND_NORMAL_Z = 27;
    public static final int JUMP_COUNT = 28;
    public static final int AIR_TICKS = 29;

    // ---- the profile the mover was authored with ----

    public static final int MAX_WALK_SPEED = 30;
    public static final int ACCELERATION = 31;
    public static final int BRAKING = 32;
    public static final int JUMP_VELOCITY = 33;
    public static final int MAX_JUMPS = 34;
    public static final int TURN_RATE = 35;

    /** How many floats a context block is. */
    public static final int SIZE = 36;

    private MoveGraphContext() {
    }

    // ---- what a compiled graph names these by ----

    /**
     * <b>The readings, by name</b> — {@code {slot, width}} for each.
     *
     * <p>⚠️⚠️ A graph's IR stores the <b>name</b>, never the index. The IR is the persisted form and
     * the indices above are not: they are a layout this build chose, and a saved graph holding one
     * would be a saved graph that reads a different quantity the day a slot is inserted. The class
     * note says appending is free and renumbering is not — this is what makes that true for files
     * rather than only for compiled programs.
     *
     * <p>A width of three is a reading that is a vector, which works only because those slots are
     * laid out consecutively: {@code ExprCompiler} hands out a three-wide value and every vector
     * operation it has lowers to scalars over consecutive registers.
     */
    private static final java.util.Map<String, int[]> READINGS = java.util.Map.ofEntries(
            java.util.Map.entry("elapsed", new int[]{ELAPSED, 1}),
            java.util.Map.entry("duration", new int[]{DURATION, 1}),
            java.util.Map.entry("remaining", new int[]{REMAINING, 1}),
            java.util.Map.entry("delta_seconds", new int[]{DT, 1}),
            java.util.Map.entry("velocity", new int[]{VELOCITY_X, 3}),
            java.util.Map.entry("horizontal_speed", new int[]{HORIZONTAL_SPEED, 1}),
            java.util.Map.entry("yaw", new int[]{YAW, 1}),
            java.util.Map.entry("pitch", new int[]{PITCH, 1}),
            java.util.Map.entry("roll", new int[]{ROLL, 1}),
            java.util.Map.entry("forward", new int[]{FORWARD_X, 3}),
            java.util.Map.entry("intent", new int[]{INTENT_X, 3}),
            java.util.Map.entry("flags", new int[]{FLAGS, 1}),
            java.util.Map.entry("gravity", new int[]{GRAVITY, 1}),
            java.util.Map.entry("ground_friction", new int[]{GROUND_FRICTION, 1}),
            java.util.Map.entry("in_fluid", new int[]{IN_FLUID, 1}),
            java.util.Map.entry("fluid_height", new int[]{FLUID_HEIGHT, 1}),
            java.util.Map.entry("step_height", new int[]{STEP_HEIGHT, 1}),
            java.util.Map.entry("speed_factor", new int[]{SPEED_FACTOR, 1}),
            java.util.Map.entry("grounded", new int[]{GROUNDED, 1}),
            java.util.Map.entry("ground_normal", new int[]{GROUND_NORMAL_X, 3}),
            java.util.Map.entry("jump_count", new int[]{JUMP_COUNT, 1}),
            java.util.Map.entry("air_ticks", new int[]{AIR_TICKS, 1}),
            java.util.Map.entry("max_walk_speed", new int[]{MAX_WALK_SPEED, 1}),
            java.util.Map.entry("acceleration", new int[]{ACCELERATION, 1}),
            java.util.Map.entry("braking", new int[]{BRAKING, 1}),
            java.util.Map.entry("jump_velocity", new int[]{JUMP_VELOCITY, 1}),
            java.util.Map.entry("max_jumps", new int[]{MAX_JUMPS, 1}),
            java.util.Map.entry("turn_rate", new int[]{TURN_RATE, 1}));

    /** The slot a named reading starts at, or −1 when nothing is called that. */
    public static int slotOf(String reading) {
        int[] found = READINGS.get(reading);
        return found == null ? -1 : found[0];
    }

    /** 1 for a number, 3 for a vector; 0 when nothing is called that. */
    public static int widthOf(String reading) {
        int[] found = READINGS.get(reading);
        return found == null ? 0 : found[1];
    }

    /** Every name a graph may read, for the editor's palette and for an error that lists them. */
    public static java.util.Set<String> readings() {
        return READINGS.keySet();
    }

    public static float[] newBlock() {
        return new float[SIZE];
    }

    /**
     * Fills everything that describes the tick rather than one source.
     *
     * <p>Called once per generate round and shared by every source in it — see the class note.
     */
    public static void fillFrame(float[] ctx, MoveState state, MoveInput input, MoveEnv env,
                                 MoveSettings settings, Vector3f scratch) {
        ctx[DT] = input.dt;

        ctx[VELOCITY_X] = state.velocity.x;
        ctx[VELOCITY_Y] = state.velocity.y;
        ctx[VELOCITY_Z] = state.velocity.z;
        ctx[HORIZONTAL_SPEED] = state.horizontalSpeed();
        ctx[YAW] = state.yaw;
        ctx[PITCH] = state.pitch;
        ctx[ROLL] = state.roll;
        // pitch zeroed: an arc along the facing runs along the ground, not along the nose
        Orientation.forward(state.yaw, 0f, scratch);
        ctx[FORWARD_X] = scratch.x;
        ctx[FORWARD_Y] = scratch.y;
        ctx[FORWARD_Z] = scratch.z;

        ctx[INTENT_X] = input.intent.x;
        ctx[INTENT_Y] = input.intent.y;
        ctx[INTENT_Z] = input.intent.z;
        ctx[FLAGS] = input.flags;

        ctx[GRAVITY] = env.gravityFor(state.velocity.y);
        ctx[GROUND_FRICTION] = env.groundFriction;
        ctx[IN_FLUID] = env.inFluid() ? 1f : 0f;
        ctx[FLUID_HEIGHT] = env.fluidHeight;
        ctx[STEP_HEIGHT] = env.stepHeight;
        ctx[SPEED_FACTOR] = env.speedFactor;

        // ⚠️ peek, not block: asking for the block would CREATE one on a mover that declared none,
        // which is a mover paying for legs it does not have — and doing it from inside a generate
        // round would change the shape of the replicated state mid-tick.
        CharacterMoveBlock legs = state.peek(CharacterMoveBlock.TYPE);
        ctx[GROUNDED] = legs != null && legs.grounded ? 1f : 0f;
        ctx[GROUND_NORMAL_X] = legs == null ? 0f : legs.groundNormal.x;
        ctx[GROUND_NORMAL_Y] = legs == null ? 0f : legs.groundNormal.y;
        ctx[GROUND_NORMAL_Z] = legs == null ? 0f : legs.groundNormal.z;
        ctx[JUMP_COUNT] = legs == null ? 0f : legs.jumpCount;
        ctx[AIR_TICKS] = legs == null ? 0f : legs.airTicks;

        ctx[MAX_WALK_SPEED] = settings.maxWalkSpeed;
        ctx[ACCELERATION] = settings.acceleration;
        ctx[BRAKING] = settings.braking;
        ctx[JUMP_VELOCITY] = settings.jumpVelocity;
        ctx[MAX_JUMPS] = settings.maxJumps;
        ctx[TURN_RATE] = settings.turnRate;
    }

    /** The three slots that belong to one source, written just before it runs. */
    public static void patchMove(float[] ctx, float elapsed, float duration, float remaining) {
        ctx[ELAPSED] = elapsed;
        ctx[DURATION] = duration;
        ctx[REMAINING] = remaining;
    }
}
