package com.lowdragmc.entitystudio.runtime.player;

import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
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
 * <p>The walk and the sneak have no standing in them: standing is a state of its own
 * ({@link VanillaPlayerAnimUpdate.BaseState#STAND}), faded to and from, and the space starts its phase again each time
 * the body sets off. The clips play at one shared phase; standing in the blend, setting off took the walk at whatever
 * point of the stride the phase stood, a leg jumping there in a frame, and the phase ran at the standing clip's length,
 * three times a step's, so a walk blended with standing covered half the ground. Their speed axis starts at the slowest
 * row, which takes any slower speed; the rate then slows the clips to it. The crawl's and the flight's keep standing in.
 *
 * <p>Every moving clip starts its loop in the middle of the left foot's stance, so the clips a blend passes between (a
 * walk to a trot setting off, the diagonals turning from one side to the other) are at the same point of the stride.
 */
public final class PlayerBlendSpaces {

    public static final String LOCOMOTION = "locomotion";
    public static final String SNEAK = "sneak";
    public static final String CRAWL = "crawl";
    public static final String FLY = "fly";
    /** Drawing a bow, over the view's pitch (degrees, down positive, as vanilla's): one per hand holding it. */
    public static final String BOW_RIGHT = "bow_aim_right";

    public static final String BOW_LEFT = "bow_aim_left";
    /** A shield raised, over the view's pitch as the bow is: one per arm holding it. */
    public static final String SHIELD_RIGHT = "shield_block_right";

    public static final String SHIELD_LEFT = "shield_block_left";
    /**
     * A turn on the spot, over how far it turns (degrees, to the right positive, as vanilla counts yaw): the turn to
     * each side at as far as its clip turns, and standing between them, so a smaller turn is a turn blended with
     * standing. Standing, and sneaking.
     */
    public static final String TURN = "turn";

    public static final String SNEAK_TURN = "sneak_turn";

    /** Every one, by the name its reference ends in ({@link #ref}). */
    public static final List<String> NAMES =
            List.of(LOCOMOTION, SNEAK, CRAWL, FLY, BOW_RIGHT, BOW_LEFT, SHIELD_RIGHT, SHIELD_LEFT, TURN, SNEAK_TURN);

    /** Vanilla lowers a raised shield with the view no further than this ({@code poseBlockingArm}), degrees down. */
    private static final float SHIELD_DOWN = 25f;

    public static final float STROLL = 1.6f;
    public static final float WALK = 4.317f;
    public static final float SPRINT = 5.612f;
    public static final float SNEAK_SPEED = 1.295f;
    public static final float CRAWL_SPEED = 1.295f;
    public static final float FLY_SPEED = 10.92f;

    /**
     * Short enough to follow a change of key within a stride, long enough that the tick of next to no speed in turning
     * round, or a set-off's first tick, does not swing the blend across its rows in a frame. (At 0.2 s the turn from D
     * to A took the legs from a trot to a stroll and back, and from one diagonal to the other, in two frames.)
     */
    private static final BlendSpace.Smoothing SPEED_SMOOTHING =
            BlendSpace.Smoothing.of(0.3f, BlendSpace.SmoothingType.EXPONENTIAL);

    private static final BlendSpace.Smoothing DIRECTION_SMOOTHING =
            BlendSpace.Smoothing.of(0.4f, BlendSpace.SmoothingType.EXPONENTIAL);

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

    /** {@code clips} finds one of the player's clips by name: a turn's space reads how far its clips turn. */
    @Nullable
    static BlendSpace create(String name, Function<String, Clip> clips) {
        return switch (name) {
            case TURN -> turn(TURN, "", clips);
            case SNEAK_TURN -> turn(SNEAK_TURN, "sneak_", clips);
            case LOCOMOTION -> locomotion();
            case SNEAK -> eightWay(SNEAK, "sneak_", SNEAK_SPEED);
            case CRAWL -> fourWay(CRAWL, "crawl_idle", "crawl_", CRAWL_SPEED);
            case FLY -> fourWay(FLY, "fly_hover", "fly_", FLY_SPEED);
            case BOW_RIGHT -> aim(BOW_RIGHT, "right");
            case BOW_LEFT -> aim(BOW_LEFT, "left");
            case SHIELD_RIGHT -> shield(SHIELD_RIGHT, "right");
            case SHIELD_LEFT -> shield(SHIELD_LEFT, "left");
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

    /**
     * The arm follows the view as vanilla's blocking arm does: all the way up, {@value #SHIELD_DOWN} degrees down and
     * no lower.
     */
    private static BlendSpace shield(String name, String hand) {
        return new BlendSpace(
                name,
                new BlendSpace.Axis("Pitch", -60f, 60f),
                null,
                List.of(
                        sample("shield_block_up_" + hand, -60f, 0f),
                        sample("shield_block_" + hand, 0f, 0f),
                        sample("shield_block_down_" + hand, SHIELD_DOWN, 0f),
                        sample("shield_block_down_" + hand, 60f, 0f)));
    }

    /**
     * Each turn clip stands at the angle it turns by, which the clip says itself: how far it has turned by its end
     * ({@link VanillaPlayerAnimUpdate#TURN_YAW_CURVE}, under zero to the left). The clips are one length, so the blend
     * plays a turn at its own pace however little of it is blended in.
     */
    private static BlendSpace turn(String name, String prefix, Function<String, Clip> clips) {
        float left = turnOf(clips.apply(prefix + "turn_left"));
        float right = turnOf(clips.apply(prefix + "turn_right"));
        return new BlendSpace(
                name,
                new BlendSpace.Axis("Turn", left, right),
                null,
                List.of(
                        sample(prefix + "turn_left", left, 0f),
                        sample(prefix + "turn_none", 0f, 0f),
                        sample(prefix + "turn_right", right, 0f)));
    }

    private static float turnOf(@Nullable Clip clip) {
        int curve = clip == null ? -1 : clip.curveIndexOf(VanillaPlayerAnimUpdate.TURN_YAW_CURVE);
        if (curve < 0) {
            throw new IllegalStateException("a turn clip without " + VanillaPlayerAnimUpdate.TURN_YAW_CURVE);
        }
        return clip.curve(curve).valueAt(clip.duration());
    }

    private static BlendSpace locomotion() {
        List<BlendSpace.Sample> samples = new ArrayList<>();
        for (int i = 0; i < EIGHT.length; i++) {
            samples.add(sample("walk_" + EIGHT[i], STROLL, EIGHT_ANGLES[i]));
            samples.add(sample("trot_" + EIGHT[i], WALK, EIGHT_ANGLES[i]));
            // vanilla sprints only with forward held; off the forward line a sprint is a run
            String sprint = EIGHT[i].equals("forward") ? "sprint_forward" : "run_" + EIGHT[i];
            samples.add(sample(sprint, SPRINT, EIGHT_ANGLES[i]));
        }
        return new BlendSpace(LOCOMOTION, speed(STROLL, SPRINT), direction(), samples);
    }

    /** One row of clips, twice: a space needs two rows to stand on, and anything slower is held at the lower. */
    private static BlendSpace eightWay(String name, String prefix, float speed) {
        List<BlendSpace.Sample> samples = new ArrayList<>();
        for (int i = 0; i < EIGHT.length; i++) {
            samples.add(sample(prefix + EIGHT[i], speed / 2f, EIGHT_ANGLES[i]));
            samples.add(sample(prefix + EIGHT[i], speed, EIGHT_ANGLES[i]));
        }
        return new BlendSpace(name, speed(speed / 2f, speed), direction(), samples);
    }

    private static BlendSpace fourWay(String name, String idle, String prefix, float speed) {
        List<BlendSpace.Sample> samples = new ArrayList<>();
        standing(samples, idle);
        samples.add(sample(prefix + "backward", speed, -180f));
        samples.add(sample(prefix + "left", speed, -90f));
        samples.add(sample(prefix + "forward", speed, 0f));
        samples.add(sample(prefix + "right", speed, 90f));
        samples.add(sample(prefix + "backward", speed, 180f));
        return new BlendSpace(name, speed(0f, speed), direction(), samples);
    }

    private static void standing(List<BlendSpace.Sample> samples, String idle) {
        for (float angle : EIGHT_ANGLES) {
            samples.add(sample(idle, 0f, angle));
        }
    }

    private static BlendSpace.Sample sample(String clip, float speed, float direction) {
        return new BlendSpace.Sample(PlayerModelAssets.clipRef(clip), speed, direction);
    }

    private static BlendSpace.Axis speed(float min, float max) {
        return new BlendSpace.Axis("Speed", min, max, SPEED_SMOOTHING);
    }

    private static BlendSpace.Axis direction() {
        return new BlendSpace.Axis("Direction", -180f, 180f, DIRECTION_SMOOTHING).withWrapInput(true);
    }
}
