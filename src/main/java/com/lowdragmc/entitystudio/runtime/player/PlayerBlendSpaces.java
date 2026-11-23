package com.lowdragmc.entitystudio.runtime.player;

import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * The built-in player's blend spaces: each a speed in blocks per second against the direction of travel, in degrees
 * from the way the body faces, positive to its right (Unreal's {@code CalculateDirection}).
 *
 * <p>Speeds are vanilla's: walking 4.317, sprinting 5.612, sneaking 1.295 (three tenths of a walk), creative flight
 * 10.92; and {@value #STROLL}, a player slowed by an item in use or soul sand. Each moving clip is made, when the model is
 * generated, to cover the speed of the row it is on at rate 1: a foot on the ground goes back as fast as the ground
 * does. Between rows the blend covers about the speed between, so the rate stays 1 (doc 71 §15).
 *
 * <p>A walking player's walk is {@code trot_*}: a run's legs under a walk's upper body. A walk's legs cannot cover 4.3
 * blocks a second without sliding: a player's legs are 0.6 blocks to the ankle, which walks at most about 1.7.
 *
 * <p>The slowest moving row's clips are on a second row, at a walk's or a sneak's speed using an item ({@link #SLOWED}
 * of it). The clips play at one shared phase, and between standing and a moving row that phase runs at the standing
 * clip's length too, three times a step's, so a walk blended with standing covers half the ground. Between two rows of
 * the same clips standing is not in the blend, and the rate is the speed over the row's
 * ({@link VanillaPlayerAnimUpdate}). Standing still is on every column, so at speed 0 the direction picks nothing.
 */
public final class PlayerBlendSpaces {

    public static final String LOCOMOTION = "locomotion";
    public static final String SNEAK = "sneak";
    public static final String CRAWL = "crawl";
    public static final String FLY = "fly";
    /** Drawing a bow, over the view's pitch (degrees, down positive, as vanilla's): one per hand holding it. */
    public static final String BOW_RIGHT = "bow_aim_right";

    public static final String BOW_LEFT = "bow_aim_left";

    /** Every one, by the name its reference ends in ({@link #ref}). */
    public static final List<String> NAMES = List.of(LOCOMOTION, SNEAK, CRAWL, FLY, BOW_RIGHT, BOW_LEFT);

    /** How much of its speed a player using an item keeps (vanilla's {@code LocalPlayer.aiStep}). */
    public static final float SLOWED = 0.2f;

    public static final float STROLL = 1.6f;
    public static final float WALK = 4.317f;
    public static final float SPRINT = 5.612f;
    public static final float SNEAK_SPEED = 1.295f;
    public static final float CRAWL_SPEED = 1.295f;
    public static final float FLY_SPEED = 10.92f;

    /** Short enough to follow a change of key within a stride, long enough that one tick's jitter does not show. */
    private static final BlendSpace.Smoothing SMOOTHING =
            BlendSpace.Smoothing.of(0.2f, BlendSpace.SmoothingType.EXPONENTIAL);

    /** Directions of the eight-way clips, by their names' suffixes. */
    private static final String[] EIGHT = {
        "backward",
        "backward_left",
        "left",
        "forward_left",
        "forward",
        "forward_right",
        "right",
        "backward_right",
        "backward"
    };

    private static final float[] EIGHT_ANGLES = {-180f, -135f, -90f, -45f, 0f, 45f, 90f, 135f, 180f};

    private PlayerBlendSpaces() {}

    @Nullable
    static BlendSpace create(String name) {
        return switch (name) {
            case LOCOMOTION -> locomotion();
            case SNEAK -> eightWay(SNEAK, "sneak_idle", "sneak_", SNEAK_SPEED);
            case CRAWL -> fourWay(CRAWL, "crawl_idle", "crawl_", CRAWL_SPEED);
            case FLY -> fourWay(FLY, "fly_hover", "fly_", FLY_SPEED);
            case BOW_RIGHT -> aim(BOW_RIGHT, "right");
            case BOW_LEFT -> aim(BOW_LEFT, "left");
            default -> null;
        };
    }

    public static String ref(String name) {
        return PlayerModelAssets.blendSpaceRef(name);
    }

    private static BlendSpace aim(String name, String hand) {
        return new BlendSpace(
                name,
                new BlendSpace.Axis("Pitch", -60f, 60f),
                null,
                List.of(
                        sample("bow_aim_up_" + hand, -60f, 0f),
                        sample("bow_aim_" + hand, 0f, 0f),
                        sample("bow_aim_down_" + hand, 60f, 0f)));
    }

    private static BlendSpace locomotion() {
        List<BlendSpace.Sample> samples = new ArrayList<>();
        standing(samples, "idle");
        for (int i = 0; i < EIGHT.length; i++) {
            samples.add(sample("walk_" + EIGHT[i], WALK * SLOWED, EIGHT_ANGLES[i]));
            samples.add(sample("walk_" + EIGHT[i], STROLL, EIGHT_ANGLES[i]));
            samples.add(sample("trot_" + EIGHT[i], WALK, EIGHT_ANGLES[i]));
            // vanilla sprints only with forward held; off the forward line a sprint is a run
            String sprint = EIGHT[i].equals("forward") ? "sprint_forward" : "run_" + EIGHT[i];
            samples.add(sample(sprint, SPRINT, EIGHT_ANGLES[i]));
        }
        return new BlendSpace(LOCOMOTION, speed(SPRINT), direction(), samples);
    }

    private static BlendSpace eightWay(String name, String idle, String prefix, float speed) {
        List<BlendSpace.Sample> samples = new ArrayList<>();
        standing(samples, idle);
        for (int i = 0; i < EIGHT.length; i++) {
            samples.add(sample(prefix + EIGHT[i], speed * SLOWED, EIGHT_ANGLES[i]));
            samples.add(sample(prefix + EIGHT[i], speed, EIGHT_ANGLES[i]));
        }
        return new BlendSpace(name, speed(speed), direction(), samples);
    }

    private static BlendSpace fourWay(String name, String idle, String prefix, float speed) {
        List<BlendSpace.Sample> samples = new ArrayList<>();
        standing(samples, idle);
        samples.add(sample(prefix + "backward", speed, -180f));
        samples.add(sample(prefix + "left", speed, -90f));
        samples.add(sample(prefix + "forward", speed, 0f));
        samples.add(sample(prefix + "right", speed, 90f));
        samples.add(sample(prefix + "backward", speed, 180f));
        return new BlendSpace(name, speed(speed), direction(), samples);
    }

    private static void standing(List<BlendSpace.Sample> samples, String idle) {
        for (float angle : EIGHT_ANGLES) {
            samples.add(sample(idle, 0f, angle));
        }
    }

    private static BlendSpace.Sample sample(String clip, float speed, float direction) {
        return new BlendSpace.Sample(PlayerModelAssets.clipRef(clip), speed, direction);
    }

    private static BlendSpace.Axis speed(float max) {
        return new BlendSpace.Axis("Speed", 0f, max, SMOOTHING);
    }

    private static BlendSpace.Axis direction() {
        return new BlendSpace.Axis("Direction", -180f, 180f, SMOOTHING).withWrapInput(true);
    }
}
