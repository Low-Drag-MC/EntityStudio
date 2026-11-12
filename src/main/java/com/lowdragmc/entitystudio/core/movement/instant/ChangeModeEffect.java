package com.lowdragmc.entitystudio.core.movement.instant;

import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.util.WarnOnce;

/**
 * <b>Puts a body into a movement mode</b> — Unreal's {@code QueueNextMode}, on the channel Unreal
 * itself says this belongs on.
 *
 * <p>{@code FInstantMovementEffect}'s own summary lists the uses: "Teleporting, <b>Changing
 * Movement Modes directly</b>, one time force application". So this is not a fourth channel; it is
 * the third one doing what it was built for.
 *
 * <h2>⚠️ It is a request, not a lock</h2>
 *
 * <p>It sets the mode for the tick it lands on. The transition rules still run afterwards and are
 * still entitled to disagree — a body sent to {@code falling} while standing on the ground will be
 * put back into {@code walking} by the rule that notices the floor, and that is the rules working,
 * not this failing.
 *
 * <p>⭐ That is the difference from a mode <b>remap</b>, which would mean "stay there regardless".
 * A remap was built and removed: it fights the transition rules every tick and there is no
 * principled answer to which should win. If a body is meant to stay somewhere, the thing that
 * keeps it there is a rule or a layered move, not a mode assignment repeated forever.
 *
 * <p>To send a body somewhere it would not otherwise go and have it <i>stay</i>, pair this with
 * the reason it should stay — {@link ApplyVelocityEffect} giving it the velocity that makes the
 * rules agree, which is exactly what that effect's own {@code forceMode} does in one step.
 */
public final class ChangeModeEffect extends InstantMoveEffect {

    public static final InstantMoveEffectType<ChangeModeEffect> TYPE =
            InstantMoveEffects.register("es:change_mode", ChangeModeEffect::new);

    /** The {@link WarnOnce} key for a mode a body was asked into and does not have — this effect's and {@link ApplyVelocityEffect}'s. */
    public static final String UNREGISTERED_MODE = "movement-mode-unregistered";

    /** The mode to enter. Blank does nothing. */
    @ScriptProperty(name = "desiredModeName", kind = "movement_mode")
    public String modeId = "";

    /**
     * Enter it again even when the body is in it, running its enter again — how a mode that remembers something about
     * the world is told to look again. Unreal's {@code bShouldReenter}.
     *
     * @implNote ⚠️ Not cosmetic: re-entering is how a mode is made to run its {@code onEnter} again. Off by default,
     * because the ordinary meaning of "put me in walking" is "if I am not already".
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
            // ⚠️⚠️ Unreal ignores an unregistered mode here and says so (MovementModeStateMachine.cpp:172);
            // this used to write it, and the body froze — the solver finds no mode of that name and returns
            // from every tick. Reachable from the wire now that a request can suggest a mode, which makes it a
            // way for a client to stop its own body being simulated at all — and why the warning is one key,
            // not one per id a client could make up.
            WarnOnce.warn(
                    UNREGISTERED_MODE,
                    "a body was asked into the movement mode '{}', which it does not "
                            + "have — ignored. Only the first such mode is reported.",
                    modeId);
            return false;
        }
        // asked for rather than arrived at — see MoveState.modeRequested — and so even where the
        // body already is: flight a rule let it into is flight the game now means it to keep. A
        // client's suggestion rides this effect too, and its caller takes this back
        // (MovementComponent)
        state.modeRequested = true;
        boolean same = modeId.equals(state.modeId);
        if (same && !reenter) {
            return false; // nothing changed, and saying so spares the caller a mode re-read
        }
        if (same) {
            // ⚠️ The hooks are fired from a before/after comparison of the id, and a re-entry is
            // invisible to that by definition — so it is said out loud instead. See
            // InstantMoveEffect.Context.reenterMode.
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
