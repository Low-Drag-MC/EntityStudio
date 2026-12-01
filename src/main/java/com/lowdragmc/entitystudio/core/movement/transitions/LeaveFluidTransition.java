package com.lowdragmc.entitystudio.core.movement.transitions;

import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MoveTransition;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsType;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import com.lowdragmc.entitystudio.core.movement.settings.SwimmingSettings;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * Out of the swim before it swims, when the body is no longer deep enough in a fluid.
 *
 * <p>Brought by {@link com.lowdragmc.entitystudio.core.movement.modes.SwimmingMode} itself, first among its rules, for
 * the reason {@link LeaveFlightTransition} gives: a client that suggested swimming every tick in the open air swam
 * upward through it. Asked before the mode moves, the tick is the air mode's: vanilla's order, where {@code travel}
 * picks the fluid branch from {@code isInWater()} before it moves.
 *
 * <p>"Deep enough" is {@link SwimmingSettings#stopImmersionDepth}, under {@link EnterFluidTransition}'s start depth; the
 * two thresholds differing is what stops a body at the surface flipping between the two. Below zero it reaches out of
 * the fluid, so a swimmer bobbing out of the water stays one, unless it stands on something there.
 *
 * <p>Stricter than Unreal, whose suggestions are obeyed.
 */
public class LeaveFluidTransition extends MoveTransition {

    public static final String ID = "es:leave_fluid";

    @Override
    public String id() {
        return ID;
    }

    @Override
    public List<MovementSettingsType<?>> sharedSettingsClasses() {
        return List.of(CharacterMovementSettings.TYPE, SwimmingSettings.TYPE);
    }

    @Nullable
    @Override
    public String evaluate(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings) {
        return leftFluid(state, env, settings) ? settings.airMode() : null;
    }

    /**
     * Whether a swimming body has left the fluid: this rule's test, and the swimming mode's own after it moves. Read
     * from the sampled world and the replicated state only, so a replay decides it again the same way.
     *
     * <p>Without swimming numbers, the old rule: any fluid keeps it. The stop depth is held under the start depth,
     * where both rules would otherwise send the body back and forth every tick.
     */
    public static boolean leftFluid(MoveState state, MoveEnv env, SharedSettings settings) {
        SwimmingSettings water = settings.get(SwimmingSettings.TYPE);
        if (water == null) {
            return !env.inFluid();
        }
        float stop = Math.min(water.stopImmersionDepth, water.startImmersionDepth);
        if (!env.inFluid()) {
            CharacterMoveBlock legs = state.peek(CharacterMoveBlock.TYPE);
            if (legs != null && legs.grounded) {
                return true;
            }
        }
        return env.immersionDepth() < stop;
    }
}
