package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.TagWire;

/**
 * A temporary contribution to movement that is not a movement mode — a knockback, an explosion, a dash, a montage's
 * root motion. Unreal's {@code FLayeredMoveBase}.
 *
 * <p>Not a shove added to the velocity, which is what this replaced and which could not survive client prediction. A
 * replayed tick is reproduced from the snapshot it started from, the {@link MoveInput} it was given and the world it
 * sampled; an impulse written into the velocity is in none of them, so the first correction after a shove replays
 * the tick without it. A layered move lives in {@link MoveState} (snapshotted, rolled back, saved, replicated) and
 * generates a move every tick rather than depositing a velocity once, so a replay re-runs it and arrives at the same
 * answer. That is why Mover has no {@code AddImpulse} while {@code UCharacterMovementComponent} does.
 *
 * <p>{@link #duration} is in seconds, with Unreal's two boundary values: 0 is ticked exactly once whatever the
 * tick's length (a knockback); negative never expires on its own and must be cancelled (a held effect).
 *
 * <p>To write one: subclass, register a {@link LayeredMoveType}, implement {@link #generateMove}. Ordering, expiry,
 * mixing, serialisation framing and rollback belong to the group. {@link #write} and {@link #read} must be exact
 * inverses including {@link #elapsed}: a move that forgets its progress restarts on every correction.
 */
public abstract class LayeredMove {

    /** How this move's contribution combines with the mode's. */
    public MoveMixMode mixMode = MoveMixMode.ADDITIVE_VELOCITY;

    /**
     * Which of two overriding moves wins; higher takes it, 0 is the default. Unreal's
     * {@code FLayeredMoveBase::Priority}. Only overrides consult it: an additive move is skipped under a full velocity
     * override ({@code OVERRIDE_VELOCITY}, {@code OVERRIDE_ALL}) whatever its priority, because "add to the answer"
     * and "be the answer" are not on the same scale.
     *
     * <p>Ties go to the move that has been running longer, not the newest — Unreal's rule
     * ({@code UMovementMixer::CheckPriority} takes the smaller {@code StartSimTimeMs}), and the opposite of what a
     * running total does by accident. For the reason {@link LayeredMoveGroup#add} refuses rather than evicts: a running
     * move's effect is already on somebody's screen, and interrupting it should be asked for with a priority, not won
     * by arriving second.
     */
    public int priority;

    /** Seconds this move lasts; {@code 0} = one tick, negative = until cancelled. */
    public float duration;

    /** Seconds of simulation this move has been ticked for. Part of the state, so it rolls back. */
    public float elapsed;

    /**
     * Somebody has asked for this move to end — Unreal's {@code CancelMovesByTag}, "schedule matching layered moves to
     * be cancelled ASAP". A mark rather than a removal, so a running move only leaves the group through
     * {@code LayeredMoveGroup.flush} (see {@code LayeredMoveGroup.queued} for what two ways out cost).
     *
     * <p>Not on the wire: a cancel reaches the other end as the request that caused it, on the tick it names, and that
     * request is replayed. But carried by a local snapshot's copy, as Unreal's group copies its pending cancellations:
     * a move cancelled between two ticks has not left until the next flush, and a snapshot that dropped it would lose
     * the finish velocity that flush hands on. See {@code LayeredMoveGroup.copyFrom}.
     */
    public transient boolean cancelRequested;

    /**
     * The velocity this move leaves behind on the tick it ends ({@link FinishVelocity}). Default {@code MAINTAIN}, as
     * Unreal's: the body keeps what the move was producing, which suits a shove; a montage's root motion usually wants
     * {@code finish.stop()}.
     */
    public final FinishVelocity finish = new FinishVelocity();

    /**
     * The tags this move gives a body while it runs: what {@code MovementComponent.cancelFeaturesWithTag} matches and
     * what a reader asking the body for a tag finds.
     *
     * <p>Set on each move, where Unreal's come from the kind alone ({@code FLayeredMoveBase::HasGameplayTag} is false
     * unless a C++ subclass overrides it, and Blueprint moves have none), so there a move a script queued could never
     * be cancelled by tag. A kind that always means something adds its own ({@link #kindGameplayTags}), as a montage's
     * root motion does.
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
     * The tags every move of this kind carries, whatever it was given. Both queries below read it, so a kind cannot
     * answer one and not the other: Unreal's are two virtuals that must agree, and its montage move overrides only
     * {@code HasGameplayTag} — found by asking, missing from every event.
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
        return exact
                ? gameplayTags.hasTagExact(tag) || kind.hasTagExact(tag)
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
     * This move's contribution for one slice of a tick. {@code out} arrives {@linkplain ProposedMove#reset() blank};
     * the group mixes it with the others and with the mode's own proposal.
     *
     * @return false to contribute nothing this slice, which is not the same as finishing
     */
    public abstract boolean generateMove(
            MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out);

    /**
     * Once, on the tick this move becomes active — Unreal's {@code OnStart}.
     *
     * <p>For sampling, not presentation. A move that means "push me the way I am facing now" must read the facing when
     * it starts, which is not when it was queued: a queued move becomes active on the next tick, and a body can turn
     * in between. Unreal's {@code FLayeredMove_LinearVelocity} with {@code VelocityStartRelative} does exactly this;
     * without the hook the caller would resolve the direction at queue time, which is the same bug one layer up.
     *
     * <p>Whatever it writes must go into this move's own fields, which travel ({@link #write}/{@link #read}): a
     * rollback restores the move from a snapshot and does not call this again.
     */
    public void onStart(Context context) {}

    /**
     * Once, when the move stops being active, by expiry or cancellation. Presentation and bookkeeping only: anything
     * the simulation reads belongs in {@link FinishVelocity}, the replicated way a move says what it leaves behind; a
     * velocity written from here would not survive a replay.
     */
    public void onEnd(Context context) {}

    /**
     * Whether this move, ending on the flush {@code next} starts on, hands the body over to it rather than ends: its
     * {@link #finish} is not applied, {@code next} carrying the body on. None by default.
     */
    public boolean handsOverTo(LayeredMove next) {
        return false;
    }

    /**
     * What a move is handed when it starts or ends. Narrow, and read-only apart from the move's own fields, for the
     * reason {@code InstantMoveEffect.Context} gives: a hook that could reach the whole mover is one through which a
     * replay stops matching.
     */
    public interface Context {
        MoveState state();

        MoveEnv env();

        SharedSettings settings();
    }

    /**
     * Whether this move is done and may be dropped. By {@link #duration} by default; override for a move that ends on
     * a condition (landing, a montage section finishing).
     */
    public boolean isFinished() {
        if (duration < 0f) {
            return false;
        }
        // elapsed > 0: a zero-duration move must still get its one tick, and it is at elapsed 0 when first asked.
        // >= duration: a 0.2s move at 0.05s ticks runs four times, not five; after the fourth, elapsed is the duration.
        // The epsilon because elapsed is a sum of dt and four 1/20ths do not land exactly on 0.2f: without it a move
        // overruns by a tick on some durations and not others.
        return elapsed > 0f && elapsed + FINISH_EPSILON >= duration;
    }

    /** Far smaller than any real duration, larger than the rounding drift of summed {@code dt}. */
    private static final float FINISH_EPSILON = 1e-4f;

    /**
     * The same question with this tick's frame — Unreal's {@code IsFinished(TimeStep, Blackboard)}. The group asks
     * before anything generates, so a move ending on anything but its own clock would otherwise see only what it cached
     * last tick. Most moves end on their duration and ignore the arguments; an authored graph does not, because its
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
     * An independent copy. Rollback restores a whole {@link MoveState} into a live one, and copied references would
     * leave snapshot and live state sharing moves, so a replay would advance the {@code elapsed} of the snapshot it may
     * have to restore from again. Unreal's {@code FLayeredMoveBase::Clone} likewise "Must be overridden by child
     * classes".
     */
    public abstract LayeredMove copy();

    /** Copies the shared fields, for a subclass's {@link #copy}. */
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
     * Writes the shared fields; a subclass's {@link #write} calls it first. {@link #finish} is behind a presence bit:
     * the common move is a knockback, which has none, and this goes out on a channel that resends whenever any byte
     * changes.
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
        TagWire.write(out, gameplayTags); // one byte when there are none
    }

    protected final void readBase(ESStateIn in) {
        int ordinal = in.varInt();
        MoveMixMode[] values = MoveMixMode.values();
        // clamped, not trusted: off a wire or a disk, an ordinal from a build with more mix modes degrades to
        // additive rather than throwing mid-decode
        mixMode = ordinal >= 0 && ordinal < values.length ? values[ordinal] : MoveMixMode.ADDITIVE_VELOCITY;
        priority = in.varInt();
        duration = in.f32();
        elapsed = in.f32();
        // reset first: the object may already carry settings, and "the sender had none" must clear them
        finish.maintain();
        if (in.bool()) {
            finish.read(in);
        }
        TagWire.read(in, gameplayTags);
    }
}
