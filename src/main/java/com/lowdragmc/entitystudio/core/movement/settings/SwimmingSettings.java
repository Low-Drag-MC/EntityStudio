package com.lowdragmc.entitystudio.core.movement.settings;

import com.lowdragmc.entitystudio.core.movement.MovementSettings;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsType;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsTypes;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * How a body moves in fluid: the numbers the swimming mode and the transition into it share.
 *
 * <p>A bundle rather than fields on {@code SwimmingMode}, by the rule {@link CharacterMovementSettings} states: a slow
 * or haste is a modifier, which changes settings only, so a swim speed on the mode would be one no debuff reaches.
 * Unreal agrees here: {@code UCommonLegacyMovementSettings} holds {@code SwimmingStartImmersionDepth} and its two
 * siblings, which only the swimming mode reads.
 *
 * <p>A class of its own rather than more fields on {@link CharacterMovementSettings}, where Unreal puts the immersion
 * depths, because a mover with no swim mode should not carry swimming numbers in its Inspector or on disk: the one
 * thing the collection buys that Unreal's arrangement does not.
 */
@ScriptClass(category = "es.movement.settings.swimming")
public class SwimmingSettings implements MovementSettings {

    public static final MovementSettingsType<SwimmingSettings> TYPE =
            MovementSettingsTypes.register("es:swimming", SwimmingSettings.class, SwimmingSettings::new);

    /** Horizontal speed under full intent, blocks/s. Vanilla's swim is around 2.2. */
    @Configurable(name = "es.movement.swim_speed", tips = "es.movement.swim_speed.tips")
    @ConfigNumber(
            range = {0, 20},
            wheel = 0.1)
    @ScriptProperty
    public float swimSpeed = 2.2f;

    /** Vertical speed while asking to rise or dive, blocks/s. */
    @Configurable(name = "es.movement.vertical_swim_speed", tips = "es.movement.vertical_swim_speed.tips")
    @ConfigNumber(
            range = {0, 20},
            wheel = 0.1)
    @ScriptProperty
    public float verticalSwimSpeed = 2.0f;

    /** Downward drift with nothing asked for, blocks/s. Zero floats, negative would rise. */
    @Configurable(name = "es.movement.sink_speed", tips = "es.movement.sink_speed.tips")
    @ConfigNumber(
            range = {0, 10},
            wheel = 0.05)
    @ScriptProperty
    public float sinkSpeed = 0.6f;

    /**
     * How hard the fluid resists motion, per second.
     *
     * <p>Proportional to speed, as a fluid's is: a body that hits the water fast is slowed hard, one
     * that enters slowly hardly at all. 4 per second is vanilla's water, a factor of 0.8 retained per
     * tick. The speeds above are what a swimmer settles at, so they still mean the speeds they say.
     *
     * @implNote Applied as {@code v * (1 - k·dt) + target * k·dt}, whose steady state is exactly the target,
     * so nothing oscillates around it. A fixed approach in blocks per second squared would take as long to
     * shed thirty-five blocks a second as two: a body that fell twenty blocks into an ocean would carry its
     * fall thirty-one blocks down through the water.
     */
    @Configurable(name = "es.movement.water_drag", tips = "es.movement.water_drag.tips")
    @ConfigNumber(
            range = {0, 40},
            wheel = 0.5)
    @ScriptProperty
    public float waterDrag = 4f;

    /** Everything above, multiplied by this while the fluid is lava rather than water. */
    @Configurable(name = "es.movement.lava_factor", tips = "es.movement.lava_factor.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.05)
    @ScriptProperty
    public float lavaFactor = 0.35f;

    /**
     * How deep the fluid has to be before the body swims in it, blocks.
     *
     * @implNote Unreal's {@code SwimmingStartImmersionDepth}. Here rather than on the transition that reads it,
     * because it is the same quantity the mode
     * is about: "deep enough to swim" and "how I swim" are one feature, and an author who raises one
     * expects to find the other beside it.
     */
    @Configurable(name = "es.movement.swim_depth", tips = "es.movement.swim_depth.tips")
    @ConfigNumber(
            range = {0, 3},
            wheel = 0.05)
    @ScriptProperty
    public float startImmersionDepth = 0.6f;

    /**
     * How deep in the fluid a swimming body has to stay to go on swimming, blocks; below zero, how far its feet may come
     * up out of it. Kept under the start depth, and the gap between the two is what stops a body at the surface
     * flipping between swimming and falling: held at Jump it bobs out of the water and back, and below zero it stays a
     * swimmer through each bob (falling meanwhile, as it would in the air), so an animation that follows "is swimming"
     * does not flicker. A body standing on something out of the fluid stops swimming at once.
     *
     * @implNote Unreal's {@code SwimmingStopImmersionDepth} (declared in its {@code UCommonLegacyMovementSettings};
     * Chaos Mover's {@code UChaosCharacterWaterCheck} leaves the swim below its stop depth). Unreal's is positive, a
     * body leaving while still in the water; its bobbing keeps a swimmer under the surface, ours does not.
     */
    @Configurable(name = "es.movement.swim_stop_depth", tips = "es.movement.swim_stop_depth.tips")
    @ConfigNumber(
            range = {-1, 3},
            wheel = 0.05)
    @ScriptProperty
    public float stopImmersionDepth = -0.5f;

    /**
     * How fast a swimmer climbs out onto a bank, blocks per second up — vanilla's 0.3 a tick; zero, it never does.
     *
     * <p>A swimmer pushed against something, with room for it 0.6 higher and out of the water there, is given
     * this upward speed — every tick it is still pushed against it, so it climbs the bank's face while in the water
     * and then carries on up out of it, onto a bank level with the water (its top the water block's top). Not one a
     * block higher, which vanilla's swimmer cannot climb either. The number is vanilla's; the climb comes out a
     * little lower than vanilla's.
     *
     * @implNote Vanilla's is in {@code LivingEntity.travel}; ours is {@code SwimmingMode.climbOut}, which says why
     * the climb is lower. Unreal's character has it as {@code OutofWaterZ}; Unreal's Mover has no such thing, and
     * without it a body that went into a pond could not get out.
     */
    @Configurable(name = "es.movement.out_of_water_speed", tips = "es.movement.out_of_water_speed.tips")
    @ConfigNumber(
            range = {0, 20},
            wheel = 0.5)
    @ScriptProperty
    public float outOfWaterSpeed = 6f;

    @Override
    public MovementSettingsType<?> type() {
        return TYPE;
    }

    @Override
    public String displayName() {
        return "es.movement.settings.swimming";
    }

    @Override
    public void copyFrom(MovementSettings other) {
        SwimmingSettings from = (SwimmingSettings) other;
        swimSpeed = from.swimSpeed;
        verticalSwimSpeed = from.verticalSwimSpeed;
        sinkSpeed = from.sinkSpeed;
        waterDrag = from.waterDrag;
        lavaFactor = from.lavaFactor;
        startImmersionDepth = from.startImmersionDepth;
        stopImmersionDepth = from.stopImmersionDepth;
        outOfWaterSpeed = from.outOfWaterSpeed;
    }
}
