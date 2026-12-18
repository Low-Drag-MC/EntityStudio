package com.lowdragmc.entitystudio.core.movement.instant;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3dc;
import org.joml.Vector3fc;

/**
 * Something done to a body's movement once, on one tick, and then gone — Unreal's {@code FInstantMovementEffect}.
 *
 * <p>A channel of its own, not a very short layered move. A {@code LayeredMove} is a function of time: asked every
 * tick it lives, mixed with whatever else is running, its answer integrated by the solver. These (a teleport, a jump's
 * kick, a forced mode) do not propose, mix or integrate; they write the state and stop existing. As a layered move one
 * would be a one-tick move whose proposal is a lie, which a knock-up written as a single frame of
 * {@code OVERRIDE_VELOCITY} was. Unreal splits them the same way: {@code ApplyMovementEffect} returns "did anything
 * change", which decides whether to re-read the mode, because an effect may change which mode runs and a proposal
 * never may.
 *
 * <p>Runs before the solver, on the next frame of the copy it was queued on, and only that copy. Each end queues its
 * own, as Unreal's do ({@code QueueInstantMovementEffect} is that endpoint's and not networked): a server runs the
 * effects its own code queued and never one a client asked for, and a predicting owner's own effect is its
 * prediction, run again when a replay goes back over that frame ({@code MoveInput.localEffects}). An effect the server
 * decides on and the client has to run on the same frame goes through {@code scheduleInstantEffectAsAuthority}.
 */
public abstract class InstantMoveEffect {

    /** Which kind this is — the wire form, and what a save is read back with. */
    public abstract InstantMoveEffectType<?> type();

    /**
     * Does it, by writing {@code state} rather than proposing: what it writes is what the mode about to run starts
     * from. An effect that only proposed would be overwritten by the first mode with an opinion.
     *
     * @return whether anything changed, especially {@link MoveState#modeId}. As Unreal's: a changed mode has to be
     *         noticed before the tick proceeds, and an effect that did nothing must not cost a mode re-read.
     */
    public abstract boolean apply(MoveState state, Context context);

    public abstract void write(ESStateOut out);

    public abstract void read(ESStateIn in);

    /** A fresh copy with the same settings — what a queue hands to a second body. */
    public abstract InstantMoveEffect copy();

    /** {@link Context#fitAfterTurn}, for an effect applied with no context: a state with no world to fit it in. */
    protected static void fitAfterTurn(@Nullable Context context, Vector3fc was) {
        if (context != null) {
            context.fitAfterTurn(was);
        }
    }

    /**
     * What an effect may reach outside the state. Narrow on purpose: handed the whole mover, an effect somebody writes
     * later would reach into it and the replay would stop matching (the argument {@code MoveEnv} makes). Everything
     * here is read-only or a single explicit act on the body that a replay performs identically.
     */
    public interface Context {

        /**
         * Puts the body somewhere, lifting it clear if that exact spot is solid.
         *
         * <p>Not a sweep: nothing traces the path, so it passes straight through a wall to get there. It will not end
         * inside one: a body placed in a block suffocates and is pushed out by vanilla, a displacement that bypasses
         * the mover and that nothing predicted. Unreal's {@code TeleportTo} resolves the same way and can refuse for
         * the same reason.
         *
         * @return whether a spot was found and the body moved
         */
        boolean teleportTo(double x, double y, double z);

        /**
         * Puts the body where its box, stood along its up now, fits, the nearest place between where it stands on the
         * same feet and where the box stood along {@code was}, which was free: vanilla's push out of blocks when a
         * pose changes a body's size ({@code Entity.fudgePositionAfterSizeChange}). For an effect that turned the up
         * ({@link MoveState#turningWithUp}). Left where it is when it fits, or when nothing near does, as vanilla
         * leaves it.
         */
        default void fitAfterTurn(Vector3fc was) {}

        /**
         * A teleport effect tried to put the body somewhere, and whether it did — what Unreal's
         * {@code FTeleportEffect} emits as {@code FTeleportSucceededEventData} / {@code FTeleportFailedEventData}.
         * {@code to} is where it was asked to go, not the spot found clear of blocks.
         */
        default void teleported(boolean succeeded, Vector3dc from, float fromYaw, Vector3dc to, float toYaw) {}

        /**
         * Asks for the movement mode's {@code onExit}/{@code onEnter} to run even though the id did not change —
         * Unreal's {@code bShouldReenter}. A channel because an effect changes the mode by writing the id, and whoever
         * drives the tick fires the hooks afterwards from a before/after comparison, to which a re-entry is invisible.
         */
        void reenterMode();

        /**
         * Whether this body has a movement mode of that id, which Unreal's {@code QueueNextMode} checks before it
         * queues anything. A body put into a mode it does not have is in no mode, and the solver skips every tick of
         * it.
         */
        boolean hasMode(String modeId);

        MoveEnv env();

        /**
         * The shared settings as the modifiers already running leave them — what Unreal's effects read off the
         * component, where its modifiers write theirs. One that starts this tick is not in them yet: a tick's settings
         * are worked out after its effects.
         */
        SharedSettings settings();
    }
}
