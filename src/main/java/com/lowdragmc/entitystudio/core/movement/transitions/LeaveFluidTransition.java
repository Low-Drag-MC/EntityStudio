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
 * <b>Out of the swim before it swims</b>, when there is no fluid around the body at all.
 *
 * <p>Brought by {@link com.lowdragmc.entitystudio.core.movement.modes.SwimmingMode} itself, first
 * among its rules, for the reason {@link LeaveFlightTransition} gives: a client that suggested
 * swimming every tick in the open air swam upward through it. Asked before the mode moves, the tick
 * is the air mode's — vanilla's order, where {@code travel} picks the fluid branch from
 * {@code isInWater()} before it moves.
 *
 * <p>Any fluid at all keeps the body swimming, as the mode's own check always has; getting in takes
 * {@link EnterFluidTransition}'s depth. The two thresholds differing is what stops a body at the
 * surface flipping between the two every tick.
 *
 * <p>⚠️ Stricter than Unreal, whose suggestions are obeyed.
 */
public class LeaveFluidTransition extends MoveTransition {

    public static final String ID = "es:leave_fluid";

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
        return env.inFluid() ? null : settings.airMode();
    }
}
