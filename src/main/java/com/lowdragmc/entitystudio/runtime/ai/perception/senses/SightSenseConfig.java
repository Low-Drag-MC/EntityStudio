package com.lowdragmc.entitystudio.runtime.ai.perception.senses;

import com.lowdragmc.entitystudio.runtime.ai.perception.AISenseConfig;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * <b>How a listener sees</b> — Unreal's {@code UAISenseConfig_Sight} ({@code AISenseConfig_Sight.h:17-64}), its defaults
 * in blocks ({@code BaseGame.ini:219-225}: 3000 / 3500 cm, 90°, enemies only).
 */
public class SightSenseConfig extends AISenseConfig {

    /** How far a body not seen yet is seen from, blocks — Unreal's {@code SightRadius}, 3000 cm. */
    @Configurable(name = "es.perception.sight.radius", tips = "es.perception.sight.radius.tips")
    @ConfigNumber(
            range = {0f, 256f},
            wheel = 1f)
    public float sightRadius = 30f;

    /** How far a body seen stays seen, blocks — Unreal's {@code LoseSightRadius}, 3500 cm; no less than the sight radius. */
    @Configurable(name = "es.perception.sight.lose_radius", tips = "es.perception.sight.lose_radius.tips")
    @ConfigNumber(
            range = {0f, 256f},
            wheel = 1f)
    public float loseSightRadius = 35f;

    /** Half the angle of the cone it sees in, degrees — Unreal's {@code PeripheralVisionAngleDegrees}, 90: half the world. */
    @Configurable(name = "es.perception.sight.peripheral_angle", tips = "es.perception.sight.peripheral_angle.tips")
    @ConfigNumber(
            range = {0f, 180f},
            wheel = 5f)
    public float peripheralVisionAngleDegrees = 90f;

    /** Whether it sees bodies hostile to it — Unreal's {@code DetectionByAffiliation.bDetectEnemies}. */
    @Configurable(name = "es.perception.detect_enemies", tips = "es.perception.detect_enemies.tips")
    public boolean detectEnemies = true;

    /** Whether it sees neutral ones — a body on no team is neutral to everybody. */
    @Configurable(name = "es.perception.detect_neutrals", tips = "es.perception.detect_neutrals.tips")
    public boolean detectNeutrals = false;

    /** Whether it sees friendly ones. */
    @Configurable(name = "es.perception.detect_friendlies", tips = "es.perception.detect_friendlies.tips")
    public boolean detectFriendlies = false;

    /**
     * A body seen, still within this many blocks of where it was last seen, is seen again without looking — Unreal's
     * {@code AutoSuccessRangeFromLastSeenLocation}; −1 never.
     */
    @Configurable(name = "es.perception.sight.auto_success_range", tips = "es.perception.sight.auto_success_range.tips")
    @ConfigNumber(
            range = {-1f, 64f},
            wheel = 0.5f)
    public float autoSuccessRangeFromLastSeenLocation = -1f;

    /** How far behind the eyes the cone starts, blocks — Unreal's {@code PointOfViewBackwardOffset}; the radii grow by it. */
    @Configurable(name = "es.perception.sight.backward_offset", tips = "es.perception.sight.backward_offset.tips")
    @ConfigNumber(
            range = {0f, 16f},
            wheel = 0.25f)
    public float pointOfViewBackwardOffset = 0f;

    /** Nearer than this to the cone's start nothing is seen, blocks — Unreal's {@code NearClippingRadius}. */
    @Configurable(name = "es.perception.sight.near_clipping", tips = "es.perception.sight.near_clipping.tips")
    @ConfigNumber(
            range = {0f, 16f},
            wheel = 0.25f)
    public float nearClippingRadius = 0f;

    @Override
    public String senseId() {
        return SightSense.ID;
    }

    @Override
    public int debugColor() {
        return 0xFF00FF00;
    }
}
