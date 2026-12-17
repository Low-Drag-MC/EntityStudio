package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.instant.InstantEffectQueue;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * What a controller asked for in one tick: the only thing that crosses from intent to simulation. Unreal's
 * {@code ControlInputVector} plus its compressed flags, in one mutable value. Everything the solver may react to is
 * here; it never reads the entity, the world or the clock, which is what makes {@link MoveSolver#step} replayable,
 * and replay is the whole of client prediction.
 *
 * <p>{@link #tick} is the frame: what a correction refers to, what the rollback blackboard stamps, what a scheduled
 * effect waits for. {@code ReplayBackend} numbers a predicting owner's frames with its requests and a server running
 * those requests numbers them the same, so "frame N" is the same move on both ends; everything else counts game
 * ticks ({@code StandaloneBackend}).
 *
 * <p>Mutable and reused: consumed once per entity per tick, and one allocated per entity per tick is garbage that
 * shows up at a thousand entities.
 */
public final class MoveInput {

    /** The frame — see the class note for what counts it. */
    public int tick;

    /**
     * Seconds this input covers, never a frame time: the tick length (a fixed 1/20) as consumed; a slice carries what is
     * left of its tick, a prediction its own step. A field rather than assumed so sub-stepping and replay can state
     * what they integrated, and a test can prove displacement scales with it.
     */
    public float dt = 1f / 20f;

    /**
     * The move input, world space, read according to {@link #moveInputType} — Unreal's {@code MoveInput}.
     *
     * <ul>
     *   <li>{@link MoveInputType#DIRECTIONAL_INTENT}: desired direction and magnitude, not normalised. Accumulated
     *       rather than assigned, as Unreal's is, so several systems can push in one tick (a controller, a wind volume,
     *       a knockback) without knowing about each other. The solver clamps magnitudes over 1, so a stick at half
     *       deflection means half speed.</li>
     *   <li>{@link MoveInputType#VELOCITY}: the velocity asked for, blocks per second. A mode reads its direction
     *       through {@code MovementUtils.directionIntent} and caps it at its own maximum.</li>
     * </ul>
     *
     * <p>Always world space by the time the solver sees it. A request may carry it relative to a movement base
     * (Unreal's {@code bUsingMovementBase}); that is undone when the request is applied, against where the base is when
     * the tick is simulated — see {@code MoveIntent.applyTo}.
     */
    public final Vector3f intent = new Vector3f();

    /** How {@link #intent} is to be read. Unreal's {@code MoveInputType}. */
    public MoveInputType moveInputType = MoveInputType.DIRECTIONAL_INTENT;

    /**
     * A movement mode the producer asks the body to be put into, or empty — Unreal's {@code SuggestedMovementMode}.
     * Applied before the tick is simulated, as Unreal's {@code OnPreSimulationAdvance} queues it: a request, not a
     * lock (the transition rules still run and may disagree), ignored when this body has no mode of that name, as
     * Unreal's {@code QueueNextMode} ignores an unregistered one.
     *
     * <p>Stricter than Unreal, on purpose. A client fills this in and the server simulates from it, so it is a client
     * choosing a mode, which Unreal obeys unchecked. Here the mode's rules are asked first
     * ({@link MoveSolver#wouldLeave}) and a suggestion they would send straight back is not taken: every shipped mode
     * brings a rule for whether the body may be in it — walking needs a floor, flying the game's leave, gliding a wing,
     * climbing a ladder, swimming fluid ({@code LeaveGroundTransition} and its siblings).
     */
    public String suggestedMovementMode = "";

    /**
     * Where the controller is looking, deliberately separate from the body's facing. Only meaningful when
     * {@link MoveFlags#LOOK} is set; without it this holds the body's own facing, so an aim offset comes out at zero
     * rather than at whatever a mover was spawned pointing at — see {@link #hasLook()}.
     */
    public float controlYaw;

    public float controlPitch;

    /**
     * Which way the producer wants the body to face: a world-space unit direction, or zero for "no intent to change
     * facing". Unreal's {@code FCharacterDefaultInputs::OrientationIntent}, type and zero included.
     *
     * <p>In the input for the reason Epic put it there: whether a character faces its movement or its camera is the
     * producer's decision ({@code AMoverExamplesCharacter::ProduceInput}), and a producer may remember things across
     * ticks — {@code bMaintainLastInputOrientation} (do not spring back when the stick is released mid-turn) cannot be
     * a pure function of this tick's intent. Recording the answer rather than the memory keeps replay honest: a
     * rollback replays the saved {@code MoveIntent}s and never re-runs the producer, so the producer may keep any
     * state as long as what it emits is self-contained.
     *
     * <p>Zero means the body keeps the facing it has, as Unreal's walking mode does. There is no fallback working a
     * direction out of {@link #intent} (there was; it was ours, not Unreal's): a mover pushed by hand, by a script or
     * by a test is told where to face by whatever pushes it, or does not turn.
     *
     * <p>A direction and not a yaw, so it can carry a pitch: a body allowed to leave the vertical
     * ({@code CharacterMovementSettings.shouldRemainVertical} off) turns its nose to it.
     */
    public final Vector3f orientationIntent = new Vector3f();

    /**
     * Below this squared length the orientation intent counts as zero — Unreal's
     * {@code IsNearlyZero()} is a per-component 1e-4, and this is the same order of magnitude.
     */
    public static final float NO_ORIENTATION_SQUARED = 1e-8f;

    /** {@link MoveFlags}. */
    public int flags;

    /**
     * Jump went down this tick — Unreal's {@code FCharacterDefaultInputs::bIsJumpJustPressed}, which the jump handler
     * and {@code MultiJumpMove} read.
     *
     * <p>Worked out rather than sent. Unreal's producer takes it from the key and puts it on the wire; here a jump is a
     * held {@link MoveFlags#JUMP} whoever set it (a key, a command, a script), so the edge is taken in the simulation
     * against {@code CharacterMoveBlock.jumpWasHeld}, which rolls back with the state. The mover sets it once a tick
     * before anything reads it, so a replay works it out again from the state it restored.
     */
    public boolean jumpJustPressed;

    /**
     * The instant effects this copy queued for this frame itself (a predicting owner's own
     * {@code queueInstantEffect}), applied before the frame is simulated.
     *
     * <p>Never part of a request: {@link MoveIntent} carries no effect, so a server running this frame's request runs
     * only the effects its own code queued. Each end queues its own, as in Unreal, where
     * {@code QueueInstantMovementEffect} reaches that endpoint's simulation and nowhere else. Kept here because this is
     * what {@code ReplayBackend} records a frame with, so a replay applies the owner's effect again on the frame it
     * first ran on.
     */
    public final InstantEffectQueue localEffects = new InstantEffectQueue();

    /**
     * What each feature asked for this tick, indexed by {@link MoveIntentBlockType#index()}: how a mode reads input
     * nobody anticipated. The fields above are the universal ones; everything narrower arrives here, put in by
     * {@link MoveIntent#applyTo} from the request that was recorded and sent. A mode declares a block, a producer fills
     * it in, and the same values reach the solver on both ends and on every replayed tick, with nothing in this class
     * knowing what they are.
     *
     * <p>Sparse: a slot is null until a request carried that block, so a walking character never allocates a flying
     * sword's.
     */
    private MoveIntentBlock[] blocks = new MoveIntentBlock[0];

    /** The blocks' way on and off the wire ({@link #write}, {@link #read}): made once, its blocks copied into. */
    @Nullable
    private MoveIntent wire;

    /**
     * What the named feature asked for, or its defaults when this tick's request carried none.
     *
     * <p>Never null and never allocates, since {@code generateMove} calls it on every mover every tick: a mode reads
     * its block unconditionally and gets zeros when nobody asked for anything. Deliberately unlike
     * {@link MoveIntent#block}, which creates: that one is for whoever writes a request. Writing to what this returns
     * may write to the shared {@link MoveIntentBlockType#defaults()}; a mode has no business doing so anyway, the
     * request being a statement about the past.
     */
    public <T extends MoveIntentBlock> T intentBlock(MoveIntentBlockType<T> type) {
        T block = peekIntentBlock(type);
        return block == null ? type.defaults() : block;
    }

    /** The block, or null when this tick's request carried none. */
    @Nullable
    @SuppressWarnings("unchecked")
    public <T extends MoveIntentBlock> T peekIntentBlock(MoveIntentBlockType<T> type) {
        int index = type.index();
        return index < blocks.length ? (T) blocks[index] : null;
    }

    /**
     * Takes over the blocks a request carried. Owns the whole block array: every slot is copied into or emptied, so
     * what this leaves depends on nothing that came before.
     *
     * <p>A block the request does not carry is cleared, not kept. A request is the complete statement of what was
     * asked for that tick; last tick's block left standing would make a released button look held for ever, only on
     * the machine that saw the press — a desync that reads as a network fault.
     *
     * <p>Copied field by field into blocks this already has, so the steady state allocates nothing — which is why
     * {@link #clear} must not empty the slots first.
     */
    public void copyIntentBlocksFrom(MoveIntent intent) {
        blocks = MoveIntentBlocks.mirror(blocks, intent.blocks());
    }

    /**
     * Whether the producer asked for a facing at all — see {@link #orientationIntent}. Also false for a direction that
     * is not a number, so whatever put it here (a request is sanitised, a hand-set one is not), a NaN never becomes a
     * body angle: a NaN angle is permanent, failing every comparison that would correct it.
     */
    public boolean hasOrientationIntent() {
        float lengthSquared = orientationIntent.lengthSquared();
        return lengthSquared >= NO_ORIENTATION_SQUARED && lengthSquared < Float.POSITIVE_INFINITY;
    }

    /**
     * Whether {@link #controlYaw} is somebody's look direction rather than the body's own facing —
     * see {@link MoveFlags#LOOK}.
     */
    public boolean hasLook() {
        return has(MoveFlags.LOOK);
    }

    public boolean has(int flag) {
        return MoveFlags.has(flags, flag);
    }

    public MoveInput set(int flag, boolean on) {
        flags = MoveFlags.with(flags, flag, on);
        return this;
    }

    /**
     * Back to asking for nothing — the universal fields only.
     *
     * <p>The block slots are deliberately left alone: this pairs with {@link #copyIntentBlocksFrom}, which the sole
     * caller ({@code MovementComponent.consumeInput}) calls afterwards and which assigns every slot. Emptying them here
     * too cost a block allocation per driven mover per tick (nulled, then rebuilt a few lines later). So between the
     * two calls the array holds last tick's objects, and nothing may read it: this is not a public two-step.
     */
    public void clear() {
        tick = 0;
        dt = 1f / 20f;
        intent.zero();
        moveInputType = MoveInputType.DIRECTIONAL_INTENT;
        suggestedMovementMode = "";
        controlYaw = 0;
        controlPitch = 0;
        orientationIntent.zero();
        flags = 0;
        jumpJustPressed = false;
        baseYawApplied = Float.NaN;
        localEffects.clear();
    }

    /**
     * How far the movement base was turned when a base-relative request was turned into {@link #intent} and
     * {@link #orientationIntent}; {@code NaN} when the request was not relative to one. A tick simulated against the
     * base turned otherwise (a replay: bases are not rewound) re-reads the request against the base as it is then, as
     * Unreal converts at simulation time ({@code GetMoveInput_WorldSpace}).
     */
    public float baseYawApplied = Float.NaN;

    /**
     * Everything, blocks included. {@code ReplayBackend} saves one of these per predicted frame so a rollback can
     * re-run it: a block left behind here is a button held in the original run and released in every replay, and the
     * only symptom is a client corrected whenever that button is used.
     */
    public void copyFrom(MoveInput other) {
        tick = other.tick;
        dt = other.dt;
        intent.set(other.intent);
        moveInputType = other.moveInputType;
        suggestedMovementMode = other.suggestedMovementMode;
        controlYaw = other.controlYaw;
        controlPitch = other.controlPitch;
        orientationIntent.set(other.orientationIntent);
        flags = other.flags;
        jumpJustPressed = other.jumpJustPressed;
        baseYawApplied = other.baseYawApplied;
        blocks = MoveIntentBlocks.mirror(blocks, other.blocks);
        localEffects.copyFrom(other.localEffects);
    }

    /**
     * Drops what was asked once ({@link MoveIntentBlock#once}), as {@link MoveIntent#heldOnly} does: this frame's input
     * taken again for a frame not heard of yet.
     */
    public void forgetAskedOnce() {
        for (int i = 0; i < blocks.length; i++) {
            if (blocks[i] != null && blocks[i].once()) {
                blocks[i] = null;
            }
        }
    }

    /**
     * Positional bytes of what a frame ran on, for another machine to run it on: the server's frame of another's physics
     * mover, sent to the clients that run it (doc 61 §3.16). The blocks against {@link MoveIntent#schema()}, whose shape
     * the message carries once. Not {@link #tick} or {@link #dt} (the runner numbers its own frames, of one fixed step),
     * {@link #jumpJustPressed} (the simulation works it out) or {@link #localEffects} (never in a request).
     */
    public void write(ESStateOut out) {
        out.f32(intent.x);
        out.f32(intent.y);
        out.f32(intent.z);
        out.varInt(moveInputType.ordinal());
        out.utf(suggestedMovementMode);
        out.f32(controlYaw);
        out.f32(controlPitch);
        out.f32(orientationIntent.x);
        out.f32(orientationIntent.y);
        out.f32(orientationIntent.z);
        out.i32(flags);
        out.f32(baseYawApplied);
        MoveIntent carrier = wire();
        carrier.mirrorBlocks(blocks);
        ESStateSchema<MoveIntent> schema = MoveIntent.schema();
        schema.write(carrier, schema.allMask(), out);
    }

    private MoveIntent wire() {
        if (wire == null) {
            wire = new MoveIntent(0);
        }
        return wire;
    }

    /** What {@link #write} wrote, over everything {@link #write} writes; the rest as {@link #clear} leaves it. */
    public void read(ESStateIn in) {
        clear();
        intent.set(in.f32(), in.f32(), in.f32());
        MoveInputType[] types = MoveInputType.values();
        int type = in.varInt();
        if (type < 0 || type >= types.length) {
            throw new IllegalStateException(
                    "a move input of type " + type + ", of which this side knows " + types.length);
        }
        moveInputType = types[type];
        suggestedMovementMode = in.utf();
        controlYaw = in.f32();
        controlPitch = in.f32();
        orientationIntent.set(in.f32(), in.f32(), in.f32());
        flags = in.i32();
        baseYawApplied = in.f32();
        MoveIntent carrier = wire();
        ESStateSchema<MoveIntent> schema = MoveIntent.schema();
        schema.read(carrier, schema.allMask(), in);
        copyIntentBlocksFrom(carrier);
    }
}
