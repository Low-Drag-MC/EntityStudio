package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.instant.InstantEffectQueue;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * What a controller asked for in one tick — <b>the only thing that crosses from intent to
 * simulation</b>.
 *
 * <p>Unreal's {@code ControlInputVector} plus its compressed flags, in one mutable value. Everything
 * the solver is allowed to react to is in here; it never reads the entity, the world or the clock.
 * That is what makes {@link MoveSolver#step} replayable, and replay is the whole of client
 * prediction — so this shape is fixed now even though nothing predicts yet.
 *
 * <p><b>{@link #tick} is the frame</b> — what a correction refers to, what the rollback blackboard
 * stamps, what a scheduled effect waits for. {@code ReplayBackend} numbers a predicting owner's
 * frames with its requests; a server running that owner's requests numbers them the same, so "frame
 * N" is the same move on both ends; everything else counts game ticks ({@code StandaloneBackend}).
 *
 * <p>Mutable and reused: this is consumed once per entity per tick, and allocating one per entity
 * per tick is the kind of garbage that only shows up at a thousand entities.
 */
public final class MoveInput {

    /** The frame — see the class note for what counts it. */
    public int tick;

    /**
     * Seconds this input covers. Always the tick length — a fixed 1/20 — never a frame time.
     *
     * <p>Kept as a field rather than assumed so sub-stepping and replay can both state what they
     * integrated, and so a test can prove displacement scales with it.
     */
    public float dt = 1f / 20f;

    /**
     * The move input, world space, read according to {@link #moveInputType} — Unreal's
     * {@code MoveInput} ({@code MoverDataModelTypes.h:48}).
     *
     * <ul>
     *   <li>{@link MoveInputType#DIRECTIONAL_INTENT}: desired direction and magnitude, <b>not
     *       normalised</b>. Accumulated rather than assigned, so several systems can push in one
     *       tick (a controller, a wind volume, a knockback) without any of them needing to know
     *       about the others — the same reason Unreal's is an accumulator. Magnitudes over 1 are
     *       clamped by the solver, so an analogue stick at half deflection genuinely means half
     *       speed.</li>
     *   <li>{@link MoveInputType#VELOCITY}: the velocity asked for, blocks per second. A mode
     *       reads it through {@code MovementUtils.directionIntent} for its direction and caps it at
     *       its own maximum.</li>
     * </ul>
     *
     * <p>Always world space by the time the solver sees it. A request may carry it relative to a
     * movement base (Unreal's {@code bUsingMovementBase}); that is undone when the request is
     * applied, against where the base is at the moment the tick is simulated — see
     * {@code MoveIntent.applyTo}.
     */
    public final Vector3f intent = new Vector3f();

    /** How {@link #intent} is to be read. Unreal's {@code MoveInputType}. */
    public MoveInputType moveInputType = MoveInputType.DIRECTIONAL_INTENT;

    /**
     * A movement mode the producer asks the body to be put into, or empty — Unreal's
     * {@code SuggestedMovementMode} ({@code MoverDataModelTypes.h:64-66}).
     *
     * <p>Applied before the tick is simulated, as Unreal's {@code OnPreSimulationAdvance} queues it
     * ({@code KinematicActorSimulation.cpp:370-377}): a request, not a lock — the transition rules
     * still run and may disagree — and ignored when this body has no mode of that name, as
     * Unreal's {@code QueueNextMode} ignores an unregistered one.
     *
     * <p>⚠️ A client fills this in and the server simulates from it, so it is a client choosing a
     * mode. Unreal obeys it unchecked. Here the mode's rules are asked first
     * ({@link MoveSolver#wouldLeave}) and a suggestion they would send straight back is not taken at
     * all — every shipped mode brings a rule for whether the body may be in it: walking needs a
     * floor, flying the game's leave, gliding a wing, climbing a ladder, swimming fluid
     * ({@code LeaveGroundTransition} and its siblings). Stricter than Unreal, on purpose.
     */
    public String suggestedMovementMode = "";

    /**
     * Where the controller is looking. Deliberately separate from the body's facing.
     *
     * <p>Only meaningful when {@link MoveFlags#LOOK} is set. Without it this holds the body's own
     * facing, so that an aim offset comes out at zero rather than at whatever a mover was spawned
     * pointing at — see {@link #hasLook()}.
     */
    public float controlYaw;

    public float controlPitch;

    /**
     * Which way the producer wants the <b>body</b> to face: a world-space unit direction, or
     * <b>zero for "no intent to change facing"</b>.
     *
     * <p>Unreal's {@code FCharacterDefaultInputs::OrientationIntent} ({@code MoverDataModelTypes.h:57}),
     * type and zero included, and it is in the input for the reason Epic put it there: whether a
     * character faces its movement or its camera is a decision the <i>producer</i> makes
     * ({@code AMoverExamplesCharacter::ProduceInput}, {@code .cpp:224-246}), and a producer is allowed
     * to remember things across ticks. {@code bMaintainLastInputOrientation} — do not spring back when
     * the stick is released mid-turn — is exactly such a memory, and it cannot be expressed by a
     * pure function of this tick's intent.
     *
     * <p>Recording the <b>answer</b> rather than the memory is what keeps replay honest: a rollback
     * replays the {@code MoveIntent}s it saved, never re-runs the producer, so the producer may hold
     * whatever state it likes as long as what it emits is self-contained.
     *
     * <p>⚠️⚠️ <b>Zero means the body keeps the facing it has</b> — {@code WalkingMode.cpp:64-67},
     * "if there's no intent from input to change orientation, use the current orientation". There
     * used to be a fallback here that worked a direction out of {@link #intent} for a mover nobody
     * had told where to face, and that was ours, not Unreal's: a mover pushed by hand, by a script
     * or by a test is now told where to face by whatever pushes it, or does not turn.
     *
     * <p>A direction and not a yaw, so it can carry a pitch: a body that is allowed to leave the
     * vertical ({@code CharacterMovementSettings.shouldRemainVertical} off) turns its nose to it.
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
     * <b>Jump went down this tick</b> — Unreal's {@code FCharacterDefaultInputs::bIsJumpJustPressed},
     * which the jump handler and {@code MultiJumpMove} read.
     *
     * <p>⚠️ Worked out rather than sent. Unreal's producer takes it from the key and puts it on the
     * wire; here a jump is a held {@link MoveFlags#JUMP} whoever set it — a key, a command, a script —
     * so the edge is taken in the simulation against {@code CharacterMoveBlock.jumpWasHeld}, which
     * rolls back with the state. The mover sets it once a tick before anything reads it, so a replay
     * works it out again from the state it restored.
     */
    public boolean jumpJustPressed;

    /**
     * <b>The instant effects this copy queued for this frame itself</b> — a predicting owner's own
     * {@code queueInstantEffect}, applied before the frame is simulated.
     *
     * <p>⚠️⚠️ <b>Never part of a request.</b> {@link MoveIntent} has nothing that carries an effect,
     * so a server running this frame's request runs only the effects its own code queued: each end
     * queues its own, as Unreal's do ({@code QueueInstantMovementEffect} puts it in that endpoint's
     * own simulation and nowhere else). Kept here, beside the request, because this is what
     * {@code ReplayBackend} records a frame with — a replay of the frame applies the owner's effect
     * again on the frame it first ran on.
     */
    public final InstantEffectQueue localEffects = new InstantEffectQueue();

    /**
     * What each feature asked for this tick, indexed by {@link MoveIntentBlockType#index()}.
     *
     * <p><b>How a mode reads input nobody anticipated.</b> The fields above are the universal ones —
     * every mover has a direction and a look — and everything narrower arrives here, put in by
     * {@link MoveIntent#applyTo} from the request that was recorded and sent. A mode declares a
     * block, a producer fills it in, and the same values reach the solver on both ends of the
     * connection and again on every replayed tick, with nothing in this class knowing what they are.
     *
     * <p>Sparse: a slot is null until a request carried that block, so a walking character never
     * allocates a flying sword's.
     */
    private MoveIntentBlock[] blocks = new MoveIntentBlock[0];

    /**
     * What the named feature asked for, or its defaults when this tick's request carried none.
     *
     * <p><b>Never null and never allocates</b>, because this is called from {@code generateMove} on
     * every mover every tick: a mode reads its own block unconditionally and gets zeros when nobody
     * asked for anything, which is the truth. Note the deliberate difference from
     * {@link MoveIntent#block}, which creates — that one is for whoever is <i>writing</i> a request.
     * Writing to what this returns may be writing to the shared
     * {@link MoveIntentBlockType#defaults()}; a mode has no business doing so anyway, since the
     * request is a statement about the past.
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
     * Takes over the blocks a request carried. <b>Owns the whole block array</b> — every slot is
     * either copied into or emptied, so what this leaves behind depends on nothing that came before.
     *
     * <p><b>A block the request does not carry is cleared, not kept.</b> A request is the complete
     * statement of what was asked for that tick, so leaving last tick's block standing would make a
     * released button look held for ever — and it would do so only on the machine that happened to
     * have seen the press, which is the shape of a desync that reads as a network fault.
     *
     * <p>Copied field by field into blocks this already has, so the steady state allocates nothing.
     * ⚠️ <b>That sentence was false for as long as it had been written down.</b> {@link #clear} used
     * to null the array immediately before this ran, so every carried block was thrown away and
     * rebuilt through {@code create()} — an allocation per block per driven mover per tick, on the
     * path that exists to be cheap. Nulling there also made the branch below unreachable, so the
     * mutation that deletes it stayed green: the guard against a held-over button was being enforced
     * one layer up, by {@link MoveIntent#copyFrom}, and nothing said so.
     */
    public void copyIntentBlocksFrom(MoveIntent intent) {
        blocks = MoveIntentBlocks.mirror(blocks, intent.blocks());
    }

    /**
     * Whether the producer asked for a facing at all — see {@link #orientationIntent}.
     *
     * <p>⚠️ Also false for a direction that is not a number, so that whatever put it here — a
     * request is sanitised, a hand-set one is not — a NaN never becomes a body angle. A NaN angle
     * is not a tick of nonsense, it is permanent: it fails every comparison that would correct it.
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
     * Back to asking for nothing — <b>the universal fields only</b>.
     *
     * <p>⚠️ <b>The block slots are deliberately left alone</b>, and this pairs with
     * {@link #copyIntentBlocksFrom}: the sole caller ({@code MovementComponent.consumeInput}) calls
     * that immediately afterwards, and it assigns every slot unconditionally. Emptying them here as
     * well would be the same decision made twice, and the second copy cost a block allocation per
     * driven mover per tick — the objects were nulled and then rebuilt a few lines later.
     *
     * <p>So between these two calls the block array holds last tick's objects. Nothing reads it in
     * between, and nothing may: this is not a public two-step.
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
     * {@link #orientationIntent} — {@code NaN} when the request was not relative to one. A tick simulated against
     * the base turned otherwise (a replay: bases are not rewound) re-reads the request against the base as it is
     * then — Unreal converts at simulation time ({@code GetMoveInput_WorldSpace}).
     */
    public float baseYawApplied = Float.NaN;

    /**
     * <b>Everything, blocks included.</b> The caller that matters is {@code ReplayBackend}, which
     * saves one of these per predicted frame so a rollback can re-run it: a block left behind here
     * is a button that was held during the original run and released during every replay of it, and
     * the only symptom is a client that gets corrected whenever that button is used.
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
}
