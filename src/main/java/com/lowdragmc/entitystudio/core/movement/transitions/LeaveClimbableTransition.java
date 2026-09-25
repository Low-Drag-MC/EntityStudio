package com.lowdragmc.entitystudio.core.movement.transitions;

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
 * <b>Off the ladder before the climb</b>, when the body is not in a climbable block.
 *
 * <p>Brought by {@link com.lowdragmc.entitystudio.core.movement.modes.ClimbingMode} itself, first
 * among its rules, for the reason {@link LeaveFlightTransition} gives: a client that suggested
 * climbing every tick in the open air was hauled up at the ladder's speed every tick. Asked before
 * the mode moves, the tick is the air mode's — which is vanilla's order too, where
 * {@code handleOnClimbable} applies only while {@code onClimbable()} holds at the start of
 * {@code travel}.
 *
 * <p>⚠️ Stricter than Unreal, whose suggestions are obeyed.
 */
public class LeaveClimbableTransition extends MoveTransition {

    public static final String ID = "es:leave_climbable";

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
        return env.climbable ? null : settings.airMode();
    }
}
