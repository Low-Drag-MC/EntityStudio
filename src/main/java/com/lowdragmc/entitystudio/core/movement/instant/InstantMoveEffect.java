package com.lowdragmc.entitystudio.core.movement.instant;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;

/**
 * <b>Something done to a body's movement once, on one tick, and then gone</b> — Unreal's
 * {@code FInstantMovementEffect}.
 *
 * <h2>Why this is a channel of its own and not a very short layered move</h2>
 *
 * <p>A {@code LayeredMove} answers "what should be added to the body's motion, this tick" — it is
 * asked every tick it lives, it is mixed with whatever else is running, and the solver integrates
 * its answer. Everything about it assumes it is a <i>function of time</i>.
 *
 * <p>These are the other thing: a teleport, a jump's kick, a mode being forced. They do not
 * propose, they do not mix, and they are not integrated — they <b>write the state</b> and stop
 * existing. Expressing one as a layered move means a move whose duration is one tick and whose
 * proposal is a lie, which is what a knock-up written as {@code OVERRIDE_VELOCITY} for a single
 * frame already was.
 *
 * <p>⭐ Unreal keeps them apart for the same reason and the split is the same shape:
 * {@code ApplyMovementEffect} returns "did anything change", and the answer feeds the decision to
 * re-read the mode — because an effect is allowed to change which mode is running, and a proposal
 * never is.
 *
 * <h2>⚠️ When it runs</h2>
 *
 * <p>Before the solver, on the next frame of the copy it was queued on — <b>and only that copy</b>.
 * Each end queues its own, as Unreal's do ({@code QueueInstantMovementEffect} is that endpoint's
 * and is not networked): a server runs the effects its own code queued and never one a client
 * asked for, and a predicting owner's own effect is its prediction, run again when a replay goes
 * back over that frame ({@code MoveInput.localEffects}). An effect the server decides on and the
 * client has to run on the same frame is {@code scheduleInstantEffectAsAuthority}.
 */
public abstract class InstantMoveEffect {

    /** Which kind this is — the wire form, and what a save is read back with. */
    public abstract InstantMoveEffectType<?> type();

    /**
     * Does it.
     *
     * <p>⚠️ Writes {@code state} rather than proposing anything. What it writes is what the mode
     * about to run <b>starts from</b>, which is the whole point: an effect that only produced a
     * proposal would be overwritten by the first mode that had an opinion.
     *
     * @return whether anything changed — <b>especially {@link MoveState#modeId}</b>. Unreal's
     *         return value means the same and is used the same way: a caller that changed the mode
     *         has to be noticed before the tick proceeds, and one that did nothing must not cost a
     *         mode re-read.
     */
    public abstract boolean apply(MoveState state, Context context);

    public abstract void write(ESStateOut out);

    public abstract void read(ESStateIn in);

    /** A fresh copy with the same settings — what a queue hands to a second body. */
    public abstract InstantMoveEffect copy();

    /**
     * What an effect is allowed to reach outside the state.
     *
     * <p>Narrow on purpose. An effect could be handed the whole mover, and then an effect somebody
     * writes later would reach into it and the replay would stop matching — the same argument
     * {@code MoveEnv} makes. Everything here is either read-only or a single, explicit act on the
     * body that a replay performs identically.
     */
    public interface Context {

        /**
         * Puts the body somewhere, <b>lifting it clear if that exact spot is solid</b>.
         *
         * <p>⚠️ Not a sweep — nothing traces the path, so it will pass straight through a wall to
         * get there. What it will not do is <b>end</b> inside one: a body placed in a block
         * suffocates and is then pushed out by vanilla, and that push does not go through the
         * mover, so it is a displacement nothing predicted. Unreal's {@code TeleportTo} resolves
         * the same way and can refuse for the same reason.
         *
         * @return whether a spot was found and the body moved
         */
        boolean teleportTo(double x, double y, double z);

        /**
         * Asks for the movement mode's {@code onExit}/{@code onEnter} to run even though the id
         * did not change — Unreal's {@code bShouldReenter}.
         *
         * <p>⚠️ A channel rather than something the effect can do itself, because an effect
         * changes the mode by <b>writing the id</b> and the hooks are fired afterwards by whoever
         * is driving the tick, from a comparison of before and after. A re-entry is by definition
         * invisible to that comparison, so it has to be said out loud.
         */
        void reenterMode();

        /**
         * Whether this body has a movement mode of that id — what Unreal's {@code QueueNextMode}
         * checks before it queues anything ({@code MovementModeStateMachine.cpp:166-173}). A body
         * put into a mode it does not have is not in a strange mode; it is in <b>no</b> mode, and
         * the solver skips every tick of it.
         */
        boolean hasMode(String modeId);

        MoveEnv env();

        /**
         * The shared settings as the modifiers already running leave them — what Unreal's effects
         * read off the component, where its modifiers write theirs. One that starts this tick is not
         * in them yet: a tick's settings are worked out after its effects.
         */
        SharedSettings settings();
    }
}
