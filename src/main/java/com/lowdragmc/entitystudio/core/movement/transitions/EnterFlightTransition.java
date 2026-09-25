package com.lowdragmc.entitystudio.core.movement.transitions;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MoveTransition;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import org.jetbrains.annotations.Nullable;

/**
 * The world says this body is flying — <b>whatever it was doing.</b>
 *
 * <p>Creative flight beats everything: water, ladders, an open elytra, a fall. Vanilla says the same
 * thing in three separate places rather than one — {@code Player.isAffectedByFluids()} returns false
 * while flying, {@code Player.updateSwimming()} refuses to set swimming, and {@code Player.travel}
 * clears the fall-flying flag on its way past — which is what a rule looks like when there is
 * nowhere to write it down. Here there is: it goes <b>first on every mode</b> it may pull a body out
 * of, and being first <i>is</i> the statement. Not a global rule — Unreal asks those after the
 * running mode's own, so a global rule outranks nothing a mode carries; see
 * {@code MovementModes.character}.
 *
 * <p>Leaving is {@link com.lowdragmc.entitystudio.core.movement.modes.FlyingMode}'s own rule,
 * {@link LeaveFlightTransition} — the same two questions, asked while flying.
 *
 * <p>⚠️ <b>Two things have to be true, and they have different owners.</b> {@code MoveEnv.mayFly} is
 * vanilla's permission (the game mode); {@code CharacterMoveBlock.flying} is this mover's own answer,
 * flipped by the {@code TOGGLE_FLY} request an author bound an action to. A prefab that binds
 * nothing has the second one permanently false and therefore no creative flight — which is the whole
 * point of moving the toggle here (doc 28 §4).
 *
 * <p>⚠️ One deliberate divergence: in vanilla a creative player inside a ladder block is still
 * clamped to the ladder's 0.15 blocks per tick, because {@code handleOnClimbable} sits in the branch
 * flight also runs through. Here flight wins outright. That is a wart of vanilla's control flow
 * rather than a rule anybody wants, and reproducing it would mean the flight rule asking about
 * ladders.
 */
public class EnterFlightTransition extends MoveTransition {

    public static final String ID = "es:enter_flight";

    @Override
    public String id() {
        return ID;
    }

    @Nullable
    @Override
    public String evaluate(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings) {
        if (!env.mayFly) {
            return null;
        }
        var legs = state.peek(
                com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock.TYPE);
        return legs != null && legs.flying ? MovementModes.FLYING : null;
    }
}
