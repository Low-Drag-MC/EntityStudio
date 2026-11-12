package com.lowdragmc.entitystudio.core.physics.gen;

import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * A humanoid's bones recognised by name — Mixamo, Rigify, UE's mannequin, VRM, Biped and the plain names Blockbench models
 * use — and the joint a ragdoll of one starts with at each (doc 56 §17.5).
 *
 * <p>The limits are Unity's Ragdoll Builder table, the one engine that ships one, with its axes made anatomical: each joint
 * bends about {@code bone × forward}, its own range forward of it, so it holds for an arm hanging down as for one held out,
 * and for the left side mirrored — Unity gives both sides the same world axes, so one elbow of its ragdolls bends the wrong
 * way. As Unity, the bend is the twist (its range need not be symmetric), sideways swing 1, and the turn about the bone
 * itself swing 2, locked.
 */
public final class HumanoidRig {

    public enum Part {
        HIPS,
        SPINE,
        NECK,
        HEAD,
        SHOULDER,
        UPPER_ARM,
        LOWER_ARM,
        HAND,
        UPPER_LEG,
        LOWER_LEG,
        FOOT,
        /** The second segment of a limb part (Rigify's {@code upper_arm.L.001}): rigid with the first */
        SEGMENT
    }

    public enum Side {
        CENTER,
        LEFT,
        RIGHT
    }

    public record Slot(Part part, Side side) {}

    /**
     * A ragdoll joint in model space at the bind pose: the twist axis (frame x) and swing 1's (frame z); degrees, the twist's
     * range positive toward bending forward.
     */
    public record JointSpec(
            Vector3f twistAxis,
            Vector3f swing1Axis,
            JointMotion twist,
            float lowerTwist,
            float upperTwist,
            JointMotion swing1,
            float swing1Limit,
            JointMotion swing2,
            float swing2Limit) {}

    private static final Set<String> LEFT = Set.of("left", "l", "lt", "lft");
    private static final Set<String> RIGHT = Set.of("right", "r", "rt", "rgt");
    private static final Set<String> NOISE = Set.of(
            "mixamorig",
            "def",
            "org",
            "mch",
            "j",
            "jnt",
            "joint",
            "bip",
            "bip01",
            "bip001",
            "c",
            "b",
            "bone",
            "bn",
            "sk",
            "skel",
            "cc",
            "base",
            "rig");
    private static final Set<String> HELPERS = Set.of(
            "end",
            "nub",
            "tip",
            "top",
            "twist",
            "roll",
            "ik",
            "fk",
            "target",
            "pole",
            "ctrl",
            "control",
            "helper",
            "dummy",
            "aux",
            "jiggle",
            "socket",
            "prop",
            "weapon",
            "eye",
            "jaw",
            "ear",
            "hair",
            "tail",
            "breast",
            "cloth",
            "skirt",
            "cape",
            "necklace",
            "handle");

    private final Map<Integer, Slot> slots;
    /** Model space, the bind pose: hips to head */
    public final Vector3f up;
    /** The character's right */
    public final Vector3f right;
    /** {@code up × right} */
    public final Vector3f forward;

    private HumanoidRig(Map<Integer, Slot> slots, Vector3f up, Vector3f right) {
        this.slots = slots;
        this.up = up;
        this.right = right;
        this.forward = up.cross(right, new Vector3f()).normalize();
    }

    @Nullable
    public Slot slot(int joint) {
        return slots.get(joint);
    }

    /** The skeleton read as a humanoid: a head and a left and right arm or leg, or null for anything else. */
    @Nullable
    public static HumanoidRig recognise(Skeleton skeleton) {
        int count = skeleton.jointCount();
        Slot[] named = new Slot[count];
        for (int j = 0; j < count; j++) {
            named[j] = read(skeleton.joint(j).name());
        }

        // a plain "arm" or "leg" is the upper one (Mixamo's LeftArm, a block model's whole leg) unless an upper one is
        // above
        // it (Mixamo's LeftLeg); a part below itself or below what comes after it is a second segment of it (Rigify's
        // .001)
        Map<Integer, Slot> slots = new HashMap<>();
        for (int j = 0; j < count; j++) {
            Slot slot = named[j];
            if (slot == null) {
                continue;
            }
            Part part = slot.part();
            if (slot.side() != Side.CENTER) {
                Part above = limbAbove(skeleton, named, j, slot.side());
                String name = skeleton.joint(j).name();
                if (part == Part.UPPER_ARM && above == Part.UPPER_ARM && isAmbiguous(name, "arm")) {
                    part = Part.LOWER_ARM;
                } else if (part == Part.UPPER_LEG && above == Part.UPPER_LEG && isAmbiguous(name, "leg")) {
                    part = Part.LOWER_LEG;
                } else if (above != null && rank(above) >= rank(part)) {
                    part = Part.SEGMENT;
                }
            }
            slots.put(j, new Slot(part, slot.side()));
        }

        int head = find(slots, Part.HEAD, Side.CENTER);
        Vector3f[] legs = {
            origin(skeleton, find(slots, Part.UPPER_LEG, Side.LEFT)),
            origin(skeleton, find(slots, Part.UPPER_LEG, Side.RIGHT))
        };
        Vector3f[] arms = {
            origin(skeleton, find(slots, Part.UPPER_ARM, Side.LEFT)),
            origin(skeleton, find(slots, Part.UPPER_ARM, Side.RIGHT))
        };
        Vector3f[] pair = legs[0] != null && legs[1] != null ? legs : arms[0] != null && arms[1] != null ? arms : null;
        if (head < 0 || pair == null) {
            return null;
        }
        int hips = find(slots, Part.HIPS, Side.CENTER);
        Vector3f bottom = hips >= 0
                ? origin(skeleton, hips)
                : legs[0] != null && legs[1] != null
                        ? legs[0].add(legs[1], new Vector3f()).mul(0.5f)
                        : origin(skeleton, find(slots, Part.SPINE, Side.CENTER));
        if (bottom == null) {
            return null;
        }
        Vector3f up = origin(skeleton, head).sub(bottom);
        Vector3f right = pair[1].sub(pair[0], new Vector3f());
        if (up.length() < 1.0e-3f) {
            return null;
        }
        up.normalize();
        right.fma(-right.dot(up), up);
        if (right.length() < 1.0e-3f) {
            return null;
        }
        return new HumanoidRig(slots, up, right.normalize());
    }

    /**
     * The joint whose child is this bone, its bone running {@code along} (model space, the bind pose); null for a part the
     * table has nothing for — a hand, a foot. {@code spineJoints} and {@code hasNeck} share the spine's and the head's range
     * among the joints that have them, where Unity's one spine and head joint have it whole.
     */
    @Nullable
    public JointSpec joint(int childJoint, Vector3f along, int spineJoints, boolean hasNeck) {
        Slot slot = slots.get(childJoint);
        if (slot == null) {
            return null;
        }
        Vector3f d = new Vector3f(along).normalize();
        Vector3f bend = d.cross(forward, new Vector3f());
        if (bend.length() < 0.3f) {
            // the bone points forward (arms held out in front): bending it raises it
            bend = d.cross(up, new Vector3f());
        }
        bend.normalize();
        Vector3f side = new Vector3f(forward).fma(-forward.dot(bend), bend).normalize();
        float spine = 1f / Math.max(1, spineJoints);
        float neck = hasNeck ? 0.5f : 1f;
        JointMotion limited = JointMotion.LIMITED, locked = JointMotion.LOCKED;
        return switch (slot.part()) {
            case UPPER_LEG -> new JointSpec(bend, side, limited, -20, 70, limited, 30, locked, 0);
            case LOWER_LEG -> new JointSpec(bend, side, limited, -80, 0, locked, 0, locked, 0);
            case SPINE ->
                new JointSpec(
                        bend,
                        side,
                        limited,
                        -Math.max(5, 20 * spine),
                        Math.max(5, 20 * spine),
                        limited,
                        Math.max(5, 10 * spine),
                        locked,
                        0);
            case NECK, HEAD -> new JointSpec(bend, side, limited, -25 * neck, 40 * neck, limited, 25 * neck, locked, 0);
            case UPPER_ARM -> new JointSpec(bend, side, limited, -10, 70, limited, 50, locked, 0);
            case LOWER_ARM -> new JointSpec(bend, side, limited, 0, 90, locked, 0, locked, 0);
            case SHOULDER, SEGMENT -> new JointSpec(bend, side, locked, 0, 0, locked, 0, locked, 0);
            case HIPS, HAND, FOOT -> null;
        };
    }

    // ---- names -------------------------------------------------------------------------------------------------

    /** A bone name's part and side, or null for none: split into words (camel case, digits, separators). */
    @Nullable
    static Slot read(String name) {
        List<String> words = words(name);
        Side side = Side.CENTER;
        List<String> rest = new ArrayList<>();
        for (String word : words) {
            if (LEFT.contains(word)) {
                side = Side.LEFT;
            } else if (RIGHT.contains(word)) {
                side = Side.RIGHT;
            } else if (HELPERS.contains(word)) {
                return null;
            } else if (!NOISE.contains(word) && !word.chars().allMatch(Character::isDigit)) {
                rest.add(word);
            }
        }
        String joined = String.join("", rest);
        Part part = partOf(joined, side);
        if (part == null) {
            return null;
        }
        boolean sided = part != Part.HIPS && part != Part.SPINE && part != Part.NECK && part != Part.HEAD;
        if (sided == (side == Side.CENTER)) {
            return null;
        }
        return new Slot(part, side);
    }

    @Nullable
    private static Part partOf(String word, Side side) {
        if (word.isEmpty()) {
            return null;
        }
        if (has(word, "thumb", "index", "middle", "ring", "pinky", "little", "finger", "toe", "ball")) {
            return null;
        }
        if (has(word, "foot", "ankle")) {
            return Part.FOOT;
        }
        if (has(word, "hand", "wrist", "palm")) {
            return Part.HAND;
        }
        if (has(word, "forearm", "lowerarm", "elbow")) {
            return Part.LOWER_ARM;
        }
        if (has(word, "shoulder", "clavicle", "collar", "clav")) {
            return Part.SHOULDER;
        }
        if (has(word, "arm")) {
            return Part.UPPER_ARM;
        }
        if (has(word, "shin", "calf", "knee", "lowerleg", "crus")) {
            return Part.LOWER_LEG;
        }
        if (has(word, "thigh", "leg", "femur")) {
            return Part.UPPER_LEG;
        }
        if (has(word, "hip", "pelvis")) {
            return side == Side.CENTER ? Part.HIPS : Part.UPPER_LEG;
        }
        if (has(word, "neck")) {
            return Part.NECK;
        }
        if (word.equals("head")) {
            return Part.HEAD;
        }
        if (has(word, "spine", "chest", "torso", "body", "abdomen", "waist", "stomach", "ribcage", "belly", "trunk")) {
            return Part.SPINE;
        }
        return null;
    }

    private static boolean has(String word, String... parts) {
        for (String part : parts) {
            if (word.contains(part)) {
                return true;
            }
        }
        return false;
    }

    /** Whether the name says only "arm" or "leg", not which part: Mixamo's LeftArm is the upper arm, a block model's the arm. */
    private static boolean isAmbiguous(String name, String limb) {
        List<String> rest = new ArrayList<>();
        for (String word : words(name)) {
            if (!NOISE.contains(word)
                    && !LEFT.contains(word)
                    && !RIGHT.contains(word)
                    && !word.chars().allMatch(Character::isDigit)) {
                rest.add(word);
            }
        }
        return String.join("", rest).equals(limb);
    }

    static List<String> words(String name) {
        String last = name.substring(name.lastIndexOf(':') + 1);
        List<String> words = new ArrayList<>();
        StringBuilder word = new StringBuilder();
        for (int i = 0; i < last.length(); i++) {
            char c = last.charAt(i);
            if (!Character.isLetterOrDigit(c)) {
                flush(word, words);
                continue;
            }
            if (word.length() > 0) {
                char p = word.charAt(word.length() - 1);
                boolean camel = Character.isLowerCase(p) && Character.isUpperCase(c);
                boolean digits = Character.isDigit(p) != Character.isDigit(c);
                if (camel || digits) {
                    flush(word, words);
                }
            }
            word.append(c);
        }
        flush(word, words);
        // "leftarm", "armright": a side run into the word
        List<String> split = new ArrayList<>();
        for (String w : words) {
            if (w.length() > 4 && w.startsWith("left")) {
                split.add("left");
                split.add(w.substring(4));
            } else if (w.length() > 5 && w.startsWith("right")) {
                split.add("right");
                split.add(w.substring(5));
            } else if (w.length() > 4 && w.endsWith("left")) {
                split.add(w.substring(0, w.length() - 4));
                split.add("left");
            } else if (w.length() > 5 && w.endsWith("right")) {
                split.add(w.substring(0, w.length() - 5));
                split.add("right");
            } else {
                split.add(w);
            }
        }
        return split;
    }

    private static void flush(StringBuilder word, List<String> into) {
        if (word.length() > 0) {
            into.add(word.toString().toLowerCase(Locale.ROOT));
            word.setLength(0);
        }
    }

    // ---- structure -------------------------------------------------------------------------------------------

    /** The nearest ancestor's part on the same side, as named, or null. */
    @Nullable
    private static Part limbAbove(Skeleton skeleton, Slot[] named, int joint, Side side) {
        for (int at = skeleton.joint(joint).parent();
                at >= 0;
                at = skeleton.joint(at).parent()) {
            Slot slot = named[at];
            if (slot != null && slot.side() == side) {
                return slot.part();
            }
        }
        return null;
    }

    /** How far down its limb a part is. */
    private static int rank(Part part) {
        return switch (part) {
            case SHOULDER -> 0;
            case UPPER_ARM, UPPER_LEG -> 1;
            case LOWER_ARM, LOWER_LEG -> 2;
            case HAND, FOOT -> 3;
            default -> 4;
        };
    }

    private static int find(Map<Integer, Slot> slots, Part part, Side side) {
        int best = -1;
        for (Map.Entry<Integer, Slot> entry : slots.entrySet()) {
            if (entry.getValue().part() == part
                    && entry.getValue().side() == side
                    && (best < 0 || entry.getKey() < best)) {
                best = entry.getKey();
            }
        }
        return best;
    }

    @Nullable
    private static Vector3f origin(Skeleton skeleton, int joint) {
        if (joint < 0) {
            return null;
        }
        Matrix4f m = skeleton.bindComponentTransform(joint, new Matrix4f(), new Matrix4f());
        return m.getTranslation(new Vector3f());
    }
}
