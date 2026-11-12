package com.lowdragmc.entitystudio.core.movement.settings;

import com.lowdragmc.entitystudio.core.movement.MovementSettings;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsType;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsTypes;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * <b>How a body moves in fluid</b> — the numbers the swimming mode and the transition into it share.
 *
 * <h2>⭐ Why these are settings and not fields on the mode</h2>
 *
 * <p>They were fields on {@code SwimmingMode}, kept off the shared struct by a rule I invented ("at
 * least two modes have to read it"). The cost was a real, silent defect: a slow or haste effect
 * works by <b>deriving this tick's settings</b>, so a speed that lived on a mode was out of its
 * reach — <b>every movement debuff in the game stopped applying the moment the body stepped into
 * water</b>, and went back to applying when it climbed out.
 *
 * <p>Unreal does not have that rule: {@code UCommonLegacyMovementSettings} holds
 * {@code SwimmingStartImmersionDepth} and its two siblings, which only the swimming mode ever
 * reads. A settings <i>class</i> is what a feature brings with it; how many modes happen to read it
 * is not the question.
 *
 * <p>⚠️ Ours is a class of its own rather than more fields on {@link CharacterMovementSettings} — which
 * is where Unreal puts the immersion depths — because a mover with no swim mode should not carry
 * swimming numbers in its Inspector or on disk. That is the one thing the collection buys that
 * Unreal's arrangement does not.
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
     * <p><b>Proportional to speed, which is the whole point of a fluid.</b> Swimming used to move
     * the velocity toward its target at a fixed number of blocks per second squared, so the water
     * took just as long to shed thirty-five blocks a second as to shed two: an entity that fell
     * twenty blocks into an ocean carried its fall for a full 1.8 seconds and thirty-one blocks of
     * descent, straight through the water column. Every test entered the water at rest, so nothing
     * caught it.
     *
     * <p>4 per second is vanilla's water: a factor of 0.8 retained per tick. It is applied as
     * {@code v * (1 - k·dt) + target * k·dt}, whose steady state is exactly the target — so the
     * numbers above still mean the speeds they say, and nothing oscillates around them.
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
     * How deep the fluid has to be before the body swims in it, blocks — Unreal's
     * {@code SwimmingStartImmersionDepth}.
     *
     * <p>Here rather than on the transition that reads it, because it is the same quantity the mode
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
     * <b>How fast a swimmer climbs out onto a bank</b>, blocks per second up — vanilla's 0.3 a tick
     * ({@code LivingEntity.travel}), Unreal's character's {@code OutofWaterZ}; zero, it never does.
     *
     * <p>A swimmer pushed against something, with room for it 0.6 higher and out of the water there, is given
     * this upward speed — every tick it is still pushed against it, so it climbs the bank's face while in the water
     * and then carries on up out of it, onto a bank level with the water (its top the water block's top). Not one a
     * block higher, which vanilla's swimmer cannot climb either. Unreal's Mover has no such thing; neither did this
     * mover, and a body that went into a pond could not get out (doc 50 §4.10 ②). The number is vanilla's; the climb
     * comes out a little lower than vanilla's (see {@code SwimmingMode.climbOut}).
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
        outOfWaterSpeed = from.outOfWaterSpeed;
    }
}
