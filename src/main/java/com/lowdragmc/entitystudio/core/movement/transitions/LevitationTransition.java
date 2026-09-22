package com.lowdragmc.entitystudio.core.movement.transitions;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MoveTransition;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import org.jetbrains.annotations.Nullable;

/**
 * Being levitated means being <b>airborne</b>, whatever the floor says.
 *
 * <p><b>Levitation is not a mode, and this rule is why it does not need to be.</b> The lift itself
 * is four lines in {@link com.lowdragmc.entitystudio.core.movement.modes.FallingMode} — vanilla's
 * own {@code d2 += (0.05 × (amplifier + 1) − y) × 0.2} — and everything else about being levitated is
 * already what falling means: no ground, air control, terminal velocity. What was missing is that a
 * body standing on a floor is <i>walking</i>, and walking has never heard of the effect, so a
 * levitating body simply stayed where it was. The potion worked in mid-air and did nothing to
 * anybody standing up.
 *
 * <p>Ordered <b>below</b> water and an open elytra and <b>above</b> a ladder, which is where vanilla
 * puts it: the levitation branch is inside {@code travel}'s "everything else", after the fluid and
 * fall-flying branches, and {@code handleOnClimbable}'s clamp runs earlier in that same branch and
 * is then overwritten by it. Creative flight is above all of them and overwrites the result outright.
 *
 * <p>Getting out needs nothing: the rule stops holding, and whatever mode is running notices for
 * itself — a levitating body that comes back down lands and walks, exactly as one that jumped does.
 */
public class LevitationTransition implements MoveTransition {

    public static final String ID = "es:levitation";

    @Override
    public String id() {
        return ID;
    }

    @Nullable
    @Override
    public String evaluate(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings) {
        return env.levitating ? settings.airMode() : null;
    }
}
