package com.lowdragmc.entitystudio.core.movement.transitions;

import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MoveTransition;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsType;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * <b>Out of flight before it flies</b>, when the game does not allow it or the body never switched
 * it on — the two things {@link EnterFlightTransition} asks for, asked again every slice.
 *
 * <p>{@link com.lowdragmc.entitystudio.core.movement.modes.FlyingMode} brings it itself, first among
 * its rules, so it holds wherever the mode is put. That is what it is for: a request may
 * <i>suggest</i> a mode (Unreal's {@code SuggestedMovementMode}), the server simulates from the
 * request, and Unreal queues the suggestion unchecked — so a client that named flying every tick
 * got a tick of flight every tick, found wrong only after it had moved. Asked before the mode
 * moves, the tick is the ground's or the air's from its first slice.
 *
 * <p>⚠️ Stricter than Unreal, whose modes have no leave to fly and whose suggestions are obeyed.
 */
public class LeaveFlightTransition extends MoveTransition {

    public static final String ID = "es:leave_flight";

    @Override
    public String id() {
        return ID;
    }

    @Override
    public List<MovementSettingsType<?>> sharedSettingsClasses() {
        return List.of(CharacterMovementSettings.TYPE);
    }

    @Nullable
    @Override
    public String evaluate(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings) {
        CharacterMoveBlock legs = state.peek(CharacterMoveBlock.TYPE);
        if (env.mayFly && legs != null && legs.flying) {
            return null;
        }
        return settings.groundOrAirMode(legs != null && legs.grounded);
    }

    /** The toggle goes with the leave, as vanilla takes {@code abilities.flying} with {@code mayfly}. */
    @Override
    public void onTrigger(MoveState state, String from, String to) {
        CharacterMoveBlock legs = state.peek(CharacterMoveBlock.TYPE);
        if (legs != null) {
            legs.flying = false;
        }
    }
}
