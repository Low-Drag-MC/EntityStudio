package com.lowdragmc.entitystudio.core.movement.transitions;

import com.lowdragmc.entitystudio.core.movement.*;
import org.jetbrains.annotations.Nullable;

/**
 * The world says this body is flying, whatever it was doing.
 *
 * <p>Creative flight beats everything: water, ladders, an open elytra, a fall. Vanilla says so in three places
 * ({@code Player.isAffectedByFluids()} returns false while flying, {@code Player.updateSwimming()} refuses to set
 * swimming, {@code Player.travel} clears the fall-flying flag on its way past), which is what a rule looks like with
 * nowhere to write it down. Here it goes first on every mode it may pull a body out of, and being first is the
 * statement. Not a global rule: Unreal asks those after the running mode's own, so a global rule outranks nothing a
 * mode carries (see {@code MovementModes.character}).
 *
 * <p>Leaving is {@link com.lowdragmc.entitystudio.core.movement.modes.FlyingMode}'s own rule,
 * {@link LeaveFlightTransition}: the same two questions, asked while flying.
 *
 * <p>Two things have to be true, and they have different owners. {@code MoveEnv.mayFly} is vanilla's permission (the
 * game mode); {@code CharacterMoveBlock.flying} is this mover's own answer, flipped by the {@code TOGGLE_FLY} request
 * an author bound an action to. A prefab that binds nothing therefore has no creative flight, which is the point of
 * moving the toggle here (doc 28 §4).
 *
 * <p>One deliberate divergence from vanilla, where a creative player inside a ladder block is still clamped to the
 * ladder's 0.15 blocks per tick because {@code handleOnClimbable} sits in the branch flight also runs through. Here
 * flight wins outright: that is a wart of vanilla's control flow, and reproducing it would have the flight rule asking
 * about ladders.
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
        var legs = state.peek(CharacterMoveBlock.TYPE);
        return legs != null && legs.flying ? MovementModes.FLYING : null;
    }
}
