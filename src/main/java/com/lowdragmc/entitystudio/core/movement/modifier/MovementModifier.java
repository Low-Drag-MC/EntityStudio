package com.lowdragmc.entitystudio.core.movement.modifier;

import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * <b>Something that changes how a body moves without moving it</b> — Unreal's
 * {@code FMovementModifierBase}.
 *
 * <h2>The third channel, and what makes it different from the other two</h2>
 *
 * <p>A {@code LayeredMove} <b>proposes motion</b>: it answers "what should be added to this body's
 * movement this tick" and the solver integrates the answer. An {@code InstantMoveEffect}
 * <b>writes state once</b> and is gone. A modifier does neither — it <b>changes the terms</b> the
 * mode is working under, for as long as it lasts. Unreal's own summary: "apply changes that
 * indirectly influence the movement simulation, without proposing or executing any movement".
 *
 * <p>The three are not interchangeable and the failure of using the wrong one is quiet. A slow
 * effect written as a layered move has to propose a velocity, which means it has to know what the
 * body was going to do — so it fights the mode instead of scaling it, and the body stutters when
 * both have an opinion. A slow effect written as an instant effect lasts one tick.
 *
 * <h2>⭐ Settings are DERIVED, not overwritten — a deviation from Unreal, and on purpose</h2>
 *
 * <p>Unreal's modifiers write the mover's shared settings in {@code OnStart} and put them back in
 * {@code OnEnd}, reading the class default object to know what "back" was
 * ({@code StanceModifier.cpp:241-274}). The settings are not part of the synced state, so a
 * rollback has to pair those writes up again by hand: its state machine fires {@code OnEnd} for a
 * modifier the rollback removed and {@code OnStart} for one it brought in
 * ({@code RollbackModifiers}, {@code MovementModeStateMachine.cpp:981-1030}) — which this group does
 * too, see {@link MovementModifierGroup#rolledBack}.
 *
 * <p>But nothing here depends on that pairing. {@link #applyTo} is called <b>every tick, on a
 * fresh copy of the authored settings</b>,
 * and nothing is ever put back because nothing was ever written. A modifier that stops existing
 * stops being applied, which is the whole of its cleanup. This is the same reason a movement graph
 * answers its state rather than writing it.
 *
 * <h2>The four hooks are Unreal's, and run inside the simulation</h2>
 *
 * <p>{@link #onStart} and {@link #onEnd} when it becomes active and stops being;
 * {@link #onPreMovement} and {@link #onPostMovement} around every slice of every tick it is active
 * for — {@code FMovementModifierBase}'s {@code OnStart}/{@code OnEnd}/{@code OnPreMovement}/
 * {@code OnPostMovement} ({@code MovementModifier.h:119-130}).
 *
 * <p>⚠️ <b>Inside</b> the simulation means a correction runs them again, from the snapshot it
 * rewound to. That decides what they may touch:
 * <ul>
 *   <li><b>The {@link MoveState}</b> — yes, as a mode does. A write here is replayed with everything
 *       else, so it comes out the same on every run of the tick.</li>
 *   <li><b>The settings</b> — no. They are not state; see above. That is {@link #applyTo}.</li>
 *   <li><b>Anything outside</b> — a sound, a particle, an animation flag — only when
 *       {@link Context#resimulating()} is false, or it happens again on every replayed tick.
 *       Unreal's {@code FMoverEventContext::bIsDuringResimulation} is the same question.</li>
 * </ul>
 */
public abstract class MovementModifier {

    /** A handle nothing holds. Unreal's {@code MODIFIER_INVALID_HANDLE}. */
    public static final int NO_HANDLE = 0;

    /**
     * How long it lasts, in seconds. Unreal's {@code DurationMs} and the same three cases:
     * <ul>
     *   <li>{@code > 0} — expires after that long</li>
     *   <li>{@code 0} — applies for exactly one tick</li>
     *   <li>{@code < 0} — lasts until something cancels it</li>
     * </ul>
     */
    public float duration;

    /** How long it has been running, in seconds. State: it replicates and it rolls back. */
    public float elapsed;

    /**
     * <b>The tags this modifier gives a body while it runs</b> — what
     * {@code MovementComponent.cancelFeaturesWithTag} matches, what a reader asking the body for a tag
     * finds, and what tells two of a kind apart. Empty to be cancellable only by handle.
     *
     * <p>⚠️ Authored on each modifier, where Unreal's come from the kind: its
     * {@code FMovementModifierBase::HasGameplayTag} answers false unless a C++ subclass overrides it
     * ({@code MovementModifier.h:195-201}), so a modifier a designer queues can never be cancelled by
     * a tag. A kind that always means something may still add its own ({@link #kindGameplayTags}).
     *
     * <p>⭐ It also decides {@link #matches}, so "two different slows from two different sources both
     * apply, but two copies of the same slow do not stack" is the behaviour a kind gets for free. It
     * travels in the group's header rather than in each kind's payload, so a kind cannot forget to
     * write it.
     */
    @Configurable(name = "es.movement.modifier.gameplay_tags", tips = "es.movement.modifier.gameplay_tags.tips")
    public GameplayTagContainer gameplayTags = new GameplayTagContainer();

    /**
     * ⚠️⚠️ <b>Local to one machine.</b> A handle is minted by whoever queued the modifier and is
     * used to cancel it later; it is <b>not</b> replicated, because a client and a server minting
     * handles independently would collide. Unreal says the same thing in
     * {@code LocalModifierHandle} and has {@code OverwriteHandleIfInvalid} for the rollback case,
     * which is {@link #adoptHandleIfUnset}.
     */
    private int handle = NO_HANDLE;

    public abstract MovementModifierType<?> type();

    /**
     * <b>Changes the terms this tick runs under.</b> Called every tick this modifier is active, on
     * a copy of the authored settings that is thrown away afterwards.
     *
     * <p>⚠️ Must be a pure function of this modifier and {@code settings}. Anything it remembers is
     * state that does not replicate, which presents as a client and a server disagreeing about how
     * fast a body is — a correction every tick, with nothing in any log.
     */
    public abstract void applyTo(SharedSettings settings, MoveState state);

    /**
     * Once, when it becomes active — Unreal's {@code OnStart}. Inside the simulation: see the class
     * note for what that allows.
     */
    public void onStart(Context context) {
    }

    /** Once, when it stops being active, however it stopped — Unreal's {@code OnEnd}. */
    public void onEnd(Context context) {
    }

    /**
     * <b>Just before each slice of a tick it is active for</b> — Unreal's {@code OnPreMovement},
     * "fired just before a movement Substep".
     *
     * <p>After the tick's request has been folded into the state ({@code MoveState.observeInput})
     * and before the transition rules, the layered moves and the mode — so a stance forced here is
     * the stance the mode moves in. A tick the mode hands on part-way through has more than one
     * slice, and this runs for each.
     *
     * @param slice the part of the tick about to run; {@code slice.dt} is how long it is
     */
    public void onPreMovement(Context context, com.lowdragmc.entitystudio.core.movement.MoveInput slice) {
    }

    /**
     * <b>Just after each slice</b> — Unreal's {@code OnPostMovement}. The body has moved and turned
     * by then, and a mode it asked for <b>has</b> been entered — Unreal advances to the next mode and
     * then fires this ({@code MovementModeStateMachine.cpp:516-523}).
     *
     * <p>Also after a slice a transition rule took before the mode ran: Unreal fires both hooks for
     * every sub-step whatever happened in it, and a modifier that pairs them — counting, say — is
     * entitled to have them pair.
     */
    public void onPostMovement(Context context, com.lowdragmc.entitystudio.core.movement.MoveInput slice) {
    }

    /**
     * Whether it is done. The default is Unreal's: a duration decides, and a negative one never
     * expires.
     */
    public boolean isFinished() {
        if (duration < 0f) {
            return false;
        }
        // ⚠️ `>=` rather than `>`, and it matters at zero: Unreal's "0 means tick exactly once"
        // falls out of this only if a modifier that has run for no time at all is already finished
        // once it HAS ticked. `elapsed` is advanced after the tick, so the first tick sees 0.
        return elapsed >= duration && elapsed > 0f;
    }

    /**
     * Whether {@code other} is the same modifier for the purpose of "do not stack two of these".
     *
     * <p>Unreal's default compares the type and nothing else, and its own note admits the
     * limitation: "Mover expects to only have one type of modifier active at a time". Ours narrows
     * it by {@link #gameplayTags}, so two slows from two different sources both apply while two
     * copies of the same one do not stack — an untagged pair falls back to Unreal's rule exactly.
     */
    public boolean matches(MovementModifier other) {
        return other != null && other.type() == type() && other.gameplayTags.equals(gameplayTags);
    }

    /**
     * The tags every modifier of this kind carries, whatever it was given — one list both questions
     * below read, so a kind cannot answer one and not the other (see
     * {@code LayeredMove.kindGameplayTags}, where Unreal's montage move does exactly that).
     */
    protected GameplayTagContainer kindGameplayTags() {
        return GameplayTagContainer.EMPTY;
    }

    /**
     * Whether it carries {@code tag} — Unreal's {@code FMovementModifierBase::HasGameplayTag};
     * {@code exact} wants that very tag rather than it or a child of it.
     *
     * <p>⚠️ Asked the right way round. Unreal's stance modifier has it backwards
     * ({@code T.MatchesTag(Crouch)} where the rest ask {@code Own.MatchesTag(T)},
     * {@code StanceModifier.cpp:23-38}), so asking it for {@code Mover.Stance} finds nothing and
     * cancelling {@code Mover.Stance} leaves the crouch standing.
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

    /** Tags it, so {@code cancelFeaturesWithTag} can reach it and two of a kind can tell each other apart. */
    public MovementModifier tagged(GameplayTag... tags) {
        for (GameplayTag tag : tags) {
            gameplayTags.add(tag);
        }
        return this;
    }

    public int handle() {
        return handle;
    }

    void assignHandle(int handle) {
        this.handle = handle;
    }

    /**
     * ⚠️ Gives a handle to a modifier that came back from a rollback without one.
     *
     * <p>Unreal's {@code OverwriteHandleIfInvalid}, and its reason is worth copying out: a
     * replayed tick restores a modifier from a snapshot, and the snapshot did not carry the local
     * handle. Without this, the client cannot recognise the modifier it already queued and queues
     * a second one.
     */
    public void adoptHandleIfUnset(int candidate) {
        if (handle == NO_HANDLE) {
            handle = candidate;
        }
    }

    /**
     * ⚠️ <b>Only this kind's own fields.</b> Duration, clock and tags travel in the group's header;
     * writing them again here would decode as somebody else's field.
     */
    public abstract void write(ESStateOut out);

    public abstract void read(ESStateIn in);

    public abstract MovementModifier copy();

    /**
     * Carries duration, clock, tags and handle onto a fresh modifier, so a kind's own {@link #copy}
     * only has to say what is its own.
     *
     * <p>⚠️ It exists because the field-by-field alternative has already cost a bug: the layered
     * move group's copy dropped a field added after it was written, and nothing failed until a
     * rollback produced a body that turned when the original had not.
     */
    protected final <T extends MovementModifier> T copyBaseTo(T copy) {
        copy.duration = duration;
        copy.elapsed = elapsed;
        copy.gameplayTags.set(gameplayTags);
        copy.assignHandle(handle);
        return copy;
    }

    /** What the hooks may reach. Narrow, for the reason {@code InstantMoveEffect} gives. */
    public interface Context {
        MoveState state();

        /**
         * Whether this tick is being run again rather than lived for the first time — a
         * correction's replay, or a trajectory being predicted. Unreal's
         * {@code bIsDuringResimulation}: the thing a hook asks before doing anything the world would
         * notice twice.
         */
        default boolean resimulating() {
            return false;
        }
    }
}
