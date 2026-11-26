package com.lowdragmc.entitystudio.core.movement.transitions;

import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MoveTransition;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsType;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * Out of the glide before it glides, when the wing is not open: {@code CharacterMoveBlock.gliding}, which the legs
 * close on the ground, in flight, under levitation and without a wing that can fly.
 *
 * <p>Brought by {@link com.lowdragmc.entitystudio.core.movement.modes.GlidingMode} itself, first among its rules, for
 * the reason {@link LeaveFlightTransition} gives: a suggested mode is obeyed, and a mode that finds out it should not
 * be running only after its move has already moved the body. It also makes the tick the flag goes the ground's or the
 * air's from its start, which is vanilla's order: {@code travel} picks its branch from the flag before it moves.
 *
 * <p>Stricter than Unreal, whose suggestions are obeyed.
 */
public class LeaveGlideTransition extends MoveTransition {

    public static final String ID = "es:leave_glide";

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
        if (legs != null && legs.gliding) {
            return null;
        }
        return settings.groundOrAirMode(legs != null && legs.grounded);
    }
}
