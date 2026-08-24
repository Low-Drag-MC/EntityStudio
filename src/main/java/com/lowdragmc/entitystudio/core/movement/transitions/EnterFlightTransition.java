package com.lowdragmc.entitystudio.core.movement.transitions;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveSettings;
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
 * nowhere to write it down. Here there is: it goes first on the table, and being first <i>is</i>
 * the statement.
 *
 * <p>Leaving is {@link com.lowdragmc.entitystudio.core.movement.modes.FlyingMode}'s, because only
 * the mode that is flying can notice the permission went away.
 *
 * <p>⚠️ One deliberate divergence: in vanilla a creative player inside a ladder block is still
 * clamped to the ladder's 0.15 blocks per tick, because {@code handleOnClimbable} sits in the branch
 * flight also runs through. Here flight wins outright. That is a wart of vanilla's control flow
 * rather than a rule anybody wants, and reproducing it would mean the flight rule asking about
 * ladders.
 */
public class EnterFlightTransition implements MoveTransition {

    public static final String ID = "es:enter_flight";

    @Override
    public String id() {
        return ID;
    }

    @Nullable
    @Override
    public String evaluate(MoveState state, MoveInput input, MoveEnv env, MoveSettings settings) {
        return env.flying ? MovementModes.FLYING : null;
    }
}
