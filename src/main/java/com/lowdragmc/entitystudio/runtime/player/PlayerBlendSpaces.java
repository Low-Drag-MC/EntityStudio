package com.lowdragmc.entitystudio.runtime.player;

import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.jetbrains.annotations.Nullable;

/**
 * The built-in player's blend spaces: speed in blocks per second against the direction of travel, in degrees from the
 * way the body faces, positive to its right (Unreal's {@code CalculateDirection}).
 *
 * <p>Speeds are vanilla's: walking 4.317, sprinting 5.612, sneaking 1.295, creative flight 10.92. The model generator
 * paces each moving clip so a planted foot covers its row's speed at rate 1, and between rows the rate stays 1 (doc 71
 * §15).
 *
 * <p>But for the walk: a player's legs, 0.6 blocks to the ankle, cannot walk 4.3 blocks a second without sliding, and a
 * run's legs that could hop (doc 71 §26). The walk's clips are paced to {@value #WALK_CLIP_SPEED}, a stride every 0.7
 * seconds, and play at every walking speed: slowed under that one, so a player slowed by an item in use or soul sand
 * keeps its feet to the ground, and at rate 1 over it, the feet sliding.
 *
 * <p>The walk and the sneak have no standing in them: standing is its own state
 * ({@link VanillaPlayerAnimUpdate.BaseState#STAND}), and the space starts its phase again each time the body sets off.
 * Inside the space, standing would start the stride wherever the shared phase stood and stretch the phase to the
 * standing clip's length (doc 71 §15.2, §16). Their speed axis starts at the slowest row, which takes any slower speed, and
 * the rate slows the clips to it. The crawl's and the flight's keep standing in.
 *
 * <p>Every moving clip starts its loop in the middle of the left foot's stance, so the clips a blend passes between
 * are at the same point of the stride.
 */
public final class PlayerBlendSpaces {

    public static final String LOCOMOTION = "locomotion";
    public static final String SNEAK = "sneak";
    public static final String CRAWL = "crawl";
    public static final String FLY = "fly";
    /**
     * Drawing a bow, over the view's pitch (degrees, down positive, as vanilla's): one per hand holding it. The bow, the
     * shot after it and the shouldered crossbow are each posed on the item where the game draws it at five pitches
     * ({@link #AIM_PITCHES}); a blend of two holds the other hand on the string or the stock within a pixel.
     */
    public static final String BOW_RIGHT = "bow_aim_right";

    public static final String BOW_LEFT = "bow_aim_left";
    /** The bow let go, the string hand springing back, at the pitch it was drawn at. */
    public static final String BOW_SHOT_RIGHT = "bow_shoot_right";

    public static final String BOW_SHOT_LEFT = "bow_shoot_left";
    /** A charged crossbow shouldered, over the view's pitch. */
    public static final String CROSSBOW_RIGHT = "crossbow_hold_right";

    public static final String CROSSBOW_LEFT = "crossbow_hold_left";
    /**
     * A step on the spot, standing or sneaking, over how far it turns (degrees, right positive as vanilla counts yaw):
     * each side's step at its clip's own angle and standing between, so a smaller turn is a step blended with standing.
     */
    public static final String TURN = "turn";

    public static final String SNEAK_TURN = "sneak_turn";

    /** Every one, by the name its reference ends in ({@link #ref}). */
    public static final List<String> NAMES = List.of(
            LOCOMOTION,
            SNEAK,
            CRAWL,
            FLY,
            BOW_RIGHT,
            BOW_LEFT,
            BOW_SHOT_RIGHT,
            BOW_SHOT_LEFT,
            CROSSBOW_RIGHT,
            CROSSBOW_LEFT,
            TURN,
            SNEAK_TURN);

    /** The view's pitches an aim is posed at, and the part each one's clip has in its name (the model generator's). */
    private static final float[] AIM_PITCHES = {-60f, -30f, 0f, 30f, 60f};

    private static final String[] AIM_PARTS = {"up_", "up30_", "", "down30_", "down_"};

    /** How fast the walk's planted foot goes back at rate 1 (the model generator's {@code WALK_CLIP_SPEED}). */
    public static final float WALK_CLIP_SPEED = 1.9f;

    public static final float WALK = 4.317f;
    public static final float SPRINT = 5.612f;
    public static final float SNEAK_SPEED = 1.295f;
    public static final float CRAWL_SPEED = 1.295f;
    public static final float FLY_SPEED = 10.92f;

    /**
     * Short enough to follow a change of key within a stride, long enough that the near-stop of turning round or a
     * set-off's first tick does not swing the blend across its rows in a frame (0.2 s did, doc 71 §16).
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
            case BOW_RIGHT -> aim(BOW_RIGHT, "bow_aim_", "right");
            case BOW_LEFT -> aim(BOW_LEFT, "bow_aim_", "left");
            case BOW_SHOT_RIGHT -> aim(BOW_SHOT_RIGHT, "bow_shoot_", "right");
            case BOW_SHOT_LEFT -> aim(BOW_SHOT_LEFT, "bow_shoot_", "left");
            case CROSSBOW_RIGHT -> aim(CROSSBOW_RIGHT, "crossbow_hold_", "right");
            case CROSSBOW_LEFT -> aim(CROSSBOW_LEFT, "crossbow_hold_", "left");
            default -> null;
        };
    }

    public static String ref(String name) {
        return PlayerModelAssets.blendSpaceRef(name);
    }

    private static BlendSpace aim(String name, String prefix, String hand) {
        List<BlendSpace.Sample> samples = new ArrayList<>();
        for (int i = 0; i < AIM_PITCHES.length; i++) {
            samples.add(sample(prefix + AIM_PARTS[i] + hand, AIM_PITCHES[i], 0f));
        }
        return new BlendSpace(name, new BlendSpace.Axis("Pitch", -60f, 60f), null, samples);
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
            samples.add(sample("walk_" + EIGHT[i], WALK, EIGHT_ANGLES[i]));
            // vanilla sprints only with forward held; off the forward line a sprint is a run
            String sprint = EIGHT[i].equals("forward") ? "sprint_forward" : "run_" + EIGHT[i];
            samples.add(sample(sprint, SPRINT, EIGHT_ANGLES[i]));
        }
        return new BlendSpace(LOCOMOTION, speed(WALK, SPRINT), direction(), samples);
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
