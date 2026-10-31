package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.TagWire;

/**
 * <b>A temporary contribution to movement that is not a movement mode</b> — a knockback, an
 * explosion, a dash, a montage's root motion.
 *
 * <p>Unreal's {@code FLayeredMoveBase}, and the reason it exists rather than a method that shoves
 * the velocity is worth stating plainly, because the obvious design is the broken one.
 *
 * <h2>Why not just add to the velocity</h2>
 *
 * <p>This class replaces a two-line {@code addImpulse(x, y, z)} that did exactly that, and which
 * <b>could not survive client prediction</b>. A replayed tick is reproduced from three things —
 * the snapshot it started from, the {@link MoveInput} it was given, and the world it sampled. An
 * impulse written straight into the velocity is in <i>none</i> of them, so the first correction
 * after a shove replays the tick without it and the shove silently never happened.
 *
 * <p>A layered move is in the first of the three. It lives in {@link MoveState}, so it is captured
 * by every snapshot, restored by every rollback, saved with the entity and replicated to watchers —
 * and because it <b>generates a move every tick</b> rather than depositing a velocity once, a replay
 * re-runs it and arrives at the same answer. That is the whole of the difference, and it is why
 * Unreal's Mover 2.0 has no {@code AddImpulse} at all while the older
 * {@code UCharacterMovementComponent} it replaced does.
 *
 * <h2>Duration</h2>
 *
 * <p>{@link #duration} in seconds, with the two boundary values Unreal uses:
 * <ul>
 *   <li><b>0</b> — ticked exactly once, whatever the length of that tick. A knockback.</li>
 *   <li><b>negative</b> — never expires on its own; something has to cancel it. A held effect.</li>
 * </ul>
 *
 * <h2>Writing one</h2>
 *
 * <p>Subclass, register a {@link LayeredMoveType}, and implement {@link #generateMove}. Everything
 * else — ordering, expiry, mixing, serialisation framing, rollback — belongs to the group.
 *
 * <p>⚠️ {@link #write} and {@link #read} must be exact inverses <b>including {@link #elapsed}</b>.
 * A move that serialises its parameters and forgets its progress restarts from the beginning on
 * every correction, which is the same class of bug this whole type exists to remove, only slower to
 * notice.
 */
public abstract class LayeredMove {

    /** How this move's contribution combines with the mode's. */
    public MoveMixMode mixMode = MoveMixMode.ADDITIVE_VELOCITY;

    /**
     * Which of two <b>overriding</b> moves wins. Higher takes it; 0 is the default.
     *
     * <p>Unreal's {@code FLayeredMoveBase::Priority}, a {@code uint8} there. Only overrides consult
     * it — an additive move is skipped whenever any override is present, however important it
     * thinks it is, because "add to the answer" and "be the answer" are not on the same scale.
     *
     * <p>⚠️ <b>Ties go to the move that has been running LONGER</b>, not to the newest. That is
     * Unreal's rule ({@code UMovementMixer::CheckPriority} compares {@code StartSimTimeMs} and takes
     * the smaller) and it is the opposite of what a running-total implementation does by accident.
     * The reasoning is the same one that makes {@link LayeredMoveGroup#add} refuse rather than evict:
     * a move that is already running is one whose effect is already on somebody's screen, and
     * interrupting it needs to be asked for — with a priority — rather than won by arriving second.
     */
    public int priority;

    /** Seconds this move lasts; {@code 0} = one tick, negative = until cancelled. */
    public float duration;

    /** Seconds of simulation this move has been ticked for. Part of the state, so it rolls back. */
    public float elapsed;

    /**
     * <b>Somebody has asked for this move to end</b> — Unreal's {@code CancelMovesByTag}, whose own
     * description is "schedule matching layered moves to be cancelled ASAP".
     *
     * <p>A mark rather than a removal, so that a move only ever leaves the group through
     * {@code LayeredMoveGroup.flush} — see {@code LayeredMoveGroup.queued} for what having two ways
     * out cost.
     *
     * <p>⚠️ Not on the wire: a cancel reaches the other end as the request that caused it, on the
     * tick it names, and that request is replayed. But carried by a copy — a local snapshot — as
     * Unreal's group copies its pending cancellations ({@code LayeredMove.cpp:233}): a move cancelled
     * between two ticks has not left until the next flush, and a snapshot that dropped it lost the
     * finish velocity that flush hands on. See {@code LayeredMoveGroup.copyFrom}.
     */
    public transient boolean cancelRequested;

    /**
     * What velocity this move leaves behind on the tick it ends — see {@link FinishVelocity}.
     *
     * <p>Default {@code MAINTAIN}: the body keeps whatever the move was producing and the mode takes
     * it from there. That is Unreal's default too, and it is the right one for a shove; a montage's
     * root motion usually wants {@code finish.stop()}.
     */
    public final FinishVelocity finish = new FinishVelocity();

    /**
     * <b>The tags this move gives a body while it runs</b> — what
     * {@code MovementComponent.cancelFeaturesWithTag} matches and what a reader asking the body for a
     * tag finds.
     *
     * <p>⚠️ Set on each move, where Unreal's come from the kind alone
     * ({@code FLayeredMoveBase::HasGameplayTag} is false unless a C++ subclass overrides it,
     * {@code LayeredMove.h:112-118}, and its Blueprint move logic has no tags at all) — so a move a
     * script queues could never be cancelled by one. A kind that always means something adds its own
     * ({@link #kindGameplayTags}), as a montage's root motion does.
     */
    public final GameplayTagContainer gameplayTags = new GameplayTagContainer();

    public abstract LayeredMoveType<?> type();

    /**
     * Whether a save keeps this move. True for a move that is the whole of what it does — a dash goes on after a
     * relog — and false for one that follows something a save does not keep: it would carry the body on, after a
     * load, behind nothing.
     */
    public boolean survivesSave() {
        return true;
    }

    /**
     * The tags every move of this kind carries, whatever it was given. Both questions below read
     * it, so a kind cannot answer one and not the other: Unreal's are two virtuals that have to
     * agree, and its montage move overrides only {@code HasGameplayTag}
     * ({@code AnimRootMotionLayeredMove.cpp:126-132}) — found by asking, missing from every event.
     */
    protected GameplayTagContainer kindGameplayTags() {
        return GameplayTagContainer.EMPTY;
    }

    /**
     * Whether it carries {@code tag} — Unreal's {@code FLayeredMoveBase::HasGameplayTag};
     * {@code exact} wants that very tag rather than it or a child of it.
     */
    public final boolean hasGameplayTag(GameplayTag tag, boolean exact) {
        GameplayTagContainer kind = kindGameplayTags();
        return exact ? gameplayTags.hasTagExact(tag) || kind.hasTagExact(tag)
                : gameplayTags.hasTag(tag) || kind.hasTag(tag);
    }

    /** Adds the tags it gives a body to {@code into} — Unreal's {@code GetGameplayTags}. */
    public final void collectGameplayTags(GameplayTagContainer into) {
        into.addAll(kindGameplayTags());
        into.addAll(gameplayTags);
    }

    /** Tags it, so {@code cancelFeaturesWithTag} can reach it. */
    public LayeredMove tagged(GameplayTag... tags) {
        for (GameplayTag tag : tags) {
            gameplayTags.add(tag);
        }
        return this;
    }

    /**
     * This move's contribution for one slice of a tick.
     *
     * <p>{@code out} arrives {@linkplain ProposedMove#reset() blank}. Fill in what this move wants;
     * the group mixes it with the others and with the mode's own proposal.
     *
     * @return false to contribute nothing this slice, which is not the same as finishing
     */
    public abstract boolean generateMove(MoveState state, MoveInput input, MoveEnv env,
                                         SharedSettings settings, ProposedMove out);

    /**
     * <b>Once, on the tick this move becomes active</b> — Unreal's {@code OnStart}, called from
     * {@code StartMove} when the group flushes its queue.
     *
     * <h2>⭐ What it is really for: sampling</h2>
     *
     * <p>Not presentation. A move that means "push me the way I am facing <i>now</i>" has to read
     * the facing at the moment it starts, and the moment it starts is not the moment it was
     * queued: a queued move becomes active on the next tick, and a body can turn in between.
     * Unreal's {@code FLayeredMove_LinearVelocity} with {@code VelocityStartRelative} does exactly
     * this, and without the hook the only alternative is for the <i>caller</i> to resolve the
     * direction at queue time — which is the same bug written one layer up.
     *
     * <p>⚠️ Whatever it writes must go into this move's own fields, which travel
     * ({@link #write}/{@link #read}). Writing somewhere else makes the move un-replayable: a
     * rollback restores the move from a snapshot and does <b>not</b> call this again.
     */
    public void onStart(Context context) {
    }

    /**
     * <b>Once, when the move stops being active</b>, however it stopped — expiry or cancellation.
     *
     * <p>⚠️ Presentation and bookkeeping only. Anything the simulation reads belongs in
     * {@link FinishVelocity}, which is the declared, replicated way a move says what it leaves
     * behind; a velocity written from here would not survive a replay.
     */
    public void onEnd(Context context) {
    }

    /**
     * The frame a move is handed when it starts or ends.
     *
     * <p>Narrow, and read-only apart from the move's own fields — the same argument
     * {@code InstantMoveEffect.Context} makes. A hook that could reach the whole mover is a hook
     * through which a replay stops matching.
     */
    public interface Context {
        MoveState state();

        MoveEnv env();

        SharedSettings settings();
    }

    /**
     * Whether this move is done and may be dropped.
     *
     * <p>The default is {@link #duration}, which covers everything that is a shove for a while.
     * Override when a move ends on a condition instead — landing, a montage section finishing.
     */
    public boolean isFinished() {
        if (duration < 0f) {
            return false;
        }
        // Two conditions, and both boundaries are real:
        //   elapsed > 0    a zero-duration move must still get its ONE tick, and it is at elapsed 0
        //                  when it is first asked. Without this a knockback does nothing, silently.
        //   >= duration    a 0.2s move at 0.05s ticks must run four times, not five. `>` alone gives
        //                  it a fifth, because after the fourth elapsed IS the duration.
        // The epsilon is because elapsed is a sum of dt: four 1/20ths do not land exactly on 0.2f,
        // and a move that overruns by one tick whenever the arithmetic rounds down is a bug that
        // reproduces on some durations and not others.
        return elapsed > 0f && elapsed + FINISH_EPSILON >= duration;
    }

    /** Half a tick at twenty ticks a second — smaller than any real duration, larger than the drift. */
    private static final float FINISH_EPSILON = 1e-4f;

    /**
     * The same question, <b>with this tick's frame</b> — Unreal's
     * {@code IsFinished(TimeStep, Blackboard)}.
     *
     * <p>⚠️ The group asks before it generates, so a move that decided its own ending from anything
     * but its own clock had no way to see the present: {@link #isFinished()} takes no arguments, and
     * whatever a move had cached was last tick's. Nearly every move ends on its duration and does
     * not care, which is why the default ignores all four; an authored graph does care, because its
     * ending is a rule somebody drew.
     */
    public boolean isFinished(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings) {
        return isFinished();
    }

    /** How much of {@code dt} this move has left, for a move that wants to fade out cleanly. */
    public float remaining(float dt) {
        return duration < 0f ? dt : Math.max(0f, Math.min(dt, duration - elapsed));
    }

    /** Everything this move needs to be reconstructed, {@link #elapsed} included. */
    public abstract void write(ESStateOut out);

    public abstract void read(ESStateIn in);

    /**
     * An independent copy.
     *
     * <p>Rollback restores a whole {@link MoveState} into a live one, and a group that copied its
     * move <i>references</i> would leave the snapshot and the live state sharing objects — so
     * replaying would advance the {@code elapsed} of the very snapshot it might have to restore from
     * again. Unreal requires the same thing for the same reason and says so on
     * {@code FLayeredMoveBase::Clone}: "Must be overridden by child classes".
     */
    public abstract LayeredMove copy();

    /** Copies the shared fields — for a subclass's {@link #copy} to call. */
    protected final <T extends LayeredMove> T copyBase(T into) {
        into.mixMode = mixMode;
        into.priority = priority;
        into.duration = duration;
        into.elapsed = elapsed;
        into.finish.copyFrom(finish);
        into.gameplayTags.set(gameplayTags);
        return into;
    }

    /**
     * Writes the shared fields — for a subclass's {@link #write} to call first.
     *
     * <p>{@link #finish} is behind a presence bit rather than always written. The common move is a
     * knockback, which has none, and this goes out on a channel that resends whenever any byte
     * changes — so seventeen bytes of zeros per move per correction is a real cost for a field
     * almost nothing sets. The bit costs one.
     */
    protected final void writeBase(ESStateOut out) {
        out.varInt(mixMode.ordinal());
        out.varInt(priority);
        out.f32(duration);
        out.f32(elapsed);
        boolean hasFinish = !finish.isDefault();
        out.bool(hasFinish);
        if (hasFinish) {
            finish.write(out);
        }
        TagWire.write(out, gameplayTags);   // one byte when there are none
    }

    protected final void readBase(ESStateIn in) {
        int ordinal = in.varInt();
        MoveMixMode[] values = MoveMixMode.values();
        // clamped rather than trusted: this comes off a wire and off a disk, and an ordinal from a
        // build with more mix modes must degrade to "adds to the mode" rather than throw during a
        // packet decode
        mixMode = ordinal >= 0 && ordinal < values.length ? values[ordinal]
                : MoveMixMode.ADDITIVE_VELOCITY;
        priority = in.varInt();
        duration = in.f32();
        elapsed = in.f32();
        // reset first: read may land on an object that already carried settings, and "the sender
        // had none" has to actually clear them rather than leave the previous ones standing
        finish.maintain();
        if (in.bool()) {
            finish.read(in);
        }
        TagWire.read(in, gameplayTags);
    }
}
