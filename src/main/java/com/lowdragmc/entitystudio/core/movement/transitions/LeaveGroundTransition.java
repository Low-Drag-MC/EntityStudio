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
 * <b>Into the air before walking moves a body that is standing on nothing.</b>
 *
 * <p>Walking never starts a tick in that state on its own: it hands the body to the air mode the
 * tick it finds nothing underfoot. The one way in is being put there — a request's suggested mode
 * (Unreal's {@code SuggestedMovementMode}), which the server simulates from and Unreal queues
 * unchecked. Walking has no gravity, only a small downward bias, so a client that named it every
 * tick in mid-air sank at a tenth of a block per second more each tick and steered at walking speed.
 * Asked before the mode moves, the tick is the air mode's.
 *
 * <p>Brought by {@link com.lowdragmc.entitystudio.core.movement.modes.WalkingMode} itself, first
 * among its rules. {@code grounded} is the server's own answer from the tick before — state, which a
 * request cannot write and a correction restores.
 *
 * <p>⚠️ Stricter than Unreal, whose walking finds out it is over nothing only after its move.
 */
public class LeaveGroundTransition extends MoveTransition {

    public static final String ID = "es:leave_ground";

    @Override
    public String id() {
        return ID;
    }

    @Override
    public List<MovementSettingsType<?>> sharedSettingsClasses() {
        return List.of(CharacterMovementSettings.TYPE);
    }

    /**
     * ⚠️ A body with no legged block at all is left alone: it has never been simulated, so "not
     * grounded" would only mean "not yet asked", and its first walk finds out for itself.
     */
    @Nullable
    @Override
    public String evaluate(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings) {
        CharacterMoveBlock legs = state.peek(CharacterMoveBlock.TYPE);
        return legs != null && !legs.grounded ? settings.airMode() : null;
    }
}
