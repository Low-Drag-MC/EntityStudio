package com.lowdragmc.entitystudio.core.movement.instant;

import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.util.WarnOnce;

/**
 * Puts a body into a movement mode — Unreal's {@code QueueNextMode}, on the channel Unreal says this belongs on:
 * {@code FInstantMovementEffect}'s summary lists "Teleporting, Changing Movement Modes directly, one time force
 * application". Not a fourth channel.
 *
 * <p>A request, not a lock. It sets the mode for the tick it lands on, and the transition rules run afterwards and may
 * disagree: a body sent to {@code falling} while standing on the ground is put back into {@code walking} by the rule
 * that notices the floor, which is the rules working, not this failing.
 *
 * <p>Unlike a mode remap ("stay there regardless"), which was built and removed: it fought the transition rules every
 * tick with no principled answer to which should win. What keeps a body somewhere is a rule or a layered move, not a
 * mode assignment repeated forever. To send a body somewhere it would not otherwise go and have it stay, pair this with
 * the reason to stay — the velocity that makes the rules agree, which {@link ApplyVelocityEffect}'s {@code forceMode}
 * gives in one step.
 */
public final class ChangeModeEffect extends InstantMoveEffect {

    public static final InstantMoveEffectType<ChangeModeEffect> TYPE =
            InstantMoveEffects.register("es:change_mode", ChangeModeEffect::new);

    /** The {@link WarnOnce} key for a mode a body was asked into and does not have — this effect's and {@link ApplyVelocityEffect}'s. */
    public static final String UNREGISTERED_MODE = "movement-mode-unregistered";

    /**
     * The mode to enter. Blank does nothing, and so does a mode the body does not have. A request, not a lock: the
     * transition rules still run afterwards and may move the body on, so a body sent to falling while it stands on
     * the ground goes back to walking.
     */
    @ScriptProperty(name = "desiredModeName", kind = "movement_mode")
    public String modeId = "";

    /**
     * Enter it again even when the body is in it, running its enter again — how a mode that remembers something about
     * the world is told to look again.
     *
     * @implNote Unreal's {@code bShouldReenter}. Not cosmetic: re-entering is how a mode is made to run its
     * {@code onEnter} again. Off by default, because the ordinary meaning of "put me in walking" is "if I am not
     * already".
     */
    @ScriptProperty(name = "shouldReenter")
    public boolean reenter;

    public ChangeModeEffect() {}

    public static ChangeModeEffect to(String modeId) {
        ChangeModeEffect effect = new ChangeModeEffect();
        effect.modeId = modeId == null ? "" : modeId;
        return effect;
    }

    public ChangeModeEffect reentering(boolean reenter) {
        this.reenter = reenter;
        return this;
    }

    @Override
    public InstantMoveEffectType<?> type() {
        return TYPE;
    }

    @Override
    public boolean apply(MoveState state, Context context) {
        if (modeId.isEmpty()) {
            return false;
        }
        if (!context.hasMode(modeId)) {
            // Unreal ignores an unregistered mode here and says so. Written, the body froze: the solver finds no mode
            // of that name and returns from every tick. A request can suggest a mode, so this is reachable from the
            // wire as a way for a client to stop its own body being simulated — hence one warning key, not one per id
            // a client could make up.
            WarnOnce.warn(
                    UNREGISTERED_MODE,
                    "a body was asked into the movement mode '{}', which it does not "
                            + "have — ignored. Only the first such mode is reported.",
                    modeId);
            return false;
        }
        // asked for rather than arrived at (see MoveState.modeRequested), even where the body already is: flight a
        // rule let it into is flight the game now means it to keep. A client's suggestion rides this effect too, and
        // its caller (MovementComponent) takes this back
        state.modeRequested = true;
        boolean same = modeId.equals(state.modeId);
        if (same && !reenter) {
            return false; // nothing changed, and saying so spares the caller a mode re-read
        }
        if (same) {
            // the hooks fire from a before/after comparison of the id, to which a re-entry is invisible — see
            // InstantMoveEffect.Context.reenterMode
            context.reenterMode();
        }
        state.modeId = modeId;
        return true;
    }

    @Override
    public void write(ESStateOut out) {
        out.utf(modeId);
        out.bool(reenter);
    }

    @Override
    public void read(ESStateIn in) {
        modeId = in.utf();
        reenter = in.bool();
    }

    @Override
    public InstantMoveEffect copy() {
        return to(modeId).reentering(reenter);
    }
}
