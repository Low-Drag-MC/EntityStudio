package com.lowdragmc.entitystudio.core.controlrig.units;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.ik.pbik.PbikBoneSettings;
import com.lowdragmc.entitystudio.core.rigvm.RigAxis;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.RigValueText;
import java.util.Map;
import org.joml.Vector3f;

/**
 * How one bone behaves in a Full Body IK solve: how stiff it is, how far it may turn about each of its own axes, and
 * which way it prefers to bend.
 *
 * <p>Angles are in degrees, each the right-hand turn about one of the bone's own axes as they are in the rig's
 * initial pose, measured from how the joint is there: {@code LIMITED} from 0 to 150 about x lets the joint bend
 * between straight as it was made and 150 degrees about the bone's x, whatever the animation coming in does.
 *
 * <p>Written as text by its parts that are not the defaults,
 * {@code bone=Bone(calf_l); x=LIMITED; maxX=150; y=LOCKED; z=LOCKED}.
 *
 * @implNote Unreal's {@code FPBIKBoneSetting} (PBIK_Shared.h:18). The preferred angles are this project's Euler
 *     angles (x, y, z, composed {@code Rx · Ry · Rz}) where Unreal's vector is a rotator's roll, pitch and yaw.
 */
public final class FullBodyIkBoneSetting {

    /** A bone's settings as a value of rig graphs. Declared here, by the class itself, so that it is registered. */
    public static final RigType<FullBodyIkBoneSetting> TYPE = RigType.object(
                    "full_body_ik_bone_setting",
                    FullBodyIkBoneSetting.class,
                    FullBodyIkBoneSetting::new,
                    FullBodyIkBoneSetting::set,
                    FullBodyIkBoneSetting::parse,
                    FullBodyIkBoneSetting::text)
            .comparedBy(FullBodyIkBoneSetting::sameAs);

    /** The bone these settings are for. */
    public RigElementKey bone = RigElementKey.NONE;
    /** 0 to 1: at higher values the bone resists turning, and others turn for it. */
    public float rotationStiffness;
    /** 0 to 1: at higher values the bone resists being moved. */
    public float positionStiffness;

    public FullBodyIkLimitType x = FullBodyIkLimitType.FREE;
    /** The least angle about x, -180 to 0, with x limited. */
    public float minX;
    /** The most angle about x, 0 to 180, with x limited. */
    public float maxX;

    public FullBodyIkLimitType y = FullBodyIkLimitType.FREE;
    public float minY;
    public float maxY;
    public FullBodyIkLimitType z = FullBodyIkLimitType.FREE;
    public float minZ;
    public float maxZ;
    /**
     * Whether the bone turns towards {@link #preferredAngles} when its chain is squashed: the first thing to try for a
     * knee or an elbow that bends the wrong way.
     */
    public boolean usePreferredAngles;
    /** The turn, as Euler angles in degrees, the bone prefers when its chain is squashed. */
    public final Vector3f preferredAngles = new Vector3f();

    public FullBodyIkBoneSetting bone(RigElementKey bone) {
        this.bone = bone;
        return this;
    }

    public FullBodyIkBoneSetting rotationStiffness(float stiffness) {
        rotationStiffness = stiffness;
        return this;
    }

    public FullBodyIkBoneSetting positionStiffness(float stiffness) {
        positionStiffness = stiffness;
        return this;
    }

    /** Lets the bone turn about {@code axis} only between {@code min} and {@code max} degrees. */
    public FullBodyIkBoneSetting limit(RigAxis axis, float min, float max) {
        switch (axis) {
            case X -> {
                x = FullBodyIkLimitType.LIMITED;
                minX = min;
                maxX = max;
            }
            case Y -> {
                y = FullBodyIkLimitType.LIMITED;
                minY = min;
                maxY = max;
            }
            case Z -> {
                z = FullBodyIkLimitType.LIMITED;
                minZ = min;
                maxZ = max;
            }
        }
        return this;
    }

    /** Keeps the bone at its initial angle about {@code axis}. */
    public FullBodyIkBoneSetting lock(RigAxis axis) {
        return type(axis, FullBodyIkLimitType.LOCKED);
    }

    /** Lets the bone turn freely about {@code axis}. */
    public FullBodyIkBoneSetting free(RigAxis axis) {
        return type(axis, FullBodyIkLimitType.FREE);
    }

    private FullBodyIkBoneSetting type(RigAxis axis, FullBodyIkLimitType type) {
        switch (axis) {
            case X -> x = type;
            case Y -> y = type;
            case Z -> z = type;
        }
        return this;
    }

    /** Has the bone prefer these angles, in degrees, when its chain is squashed. */
    public FullBodyIkBoneSetting preferredAngles(float x, float y, float z) {
        usePreferredAngles = true;
        preferredAngles.set(x, y, z);
        return this;
    }

    public FullBodyIkBoneSetting usePreferredAngles(boolean use) {
        usePreferredAngles = use;
        return this;
    }

    public FullBodyIkBoneSetting set(FullBodyIkBoneSetting other) {
        bone = other.bone;
        rotationStiffness = other.rotationStiffness;
        positionStiffness = other.positionStiffness;
        x = other.x;
        minX = other.minX;
        maxX = other.maxX;
        y = other.y;
        minY = other.minY;
        maxY = other.maxY;
        z = other.z;
        minZ = other.minZ;
        maxZ = other.maxZ;
        usePreferredAngles = other.usePreferredAngles;
        preferredAngles.set(other.preferredAngles);
        return this;
    }

    /** Every part the same, a number the same as another when they are equal, nothing and minus nothing included. */
    public boolean sameAs(FullBodyIkBoneSetting other) {
        return bone.equals(other.bone)
                && rotationStiffness == other.rotationStiffness
                && positionStiffness == other.positionStiffness
                && x == other.x
                && minX == other.minX
                && maxX == other.maxX
                && y == other.y
                && minY == other.minY
                && maxY == other.maxY
                && z == other.z
                && minZ == other.minZ
                && maxZ == other.maxZ
                && usePreferredAngles == other.usePreferredAngles
                && RigType.VECTOR3.same(preferredAngles, other.preferredAngles);
    }

    void copyTo(PbikBoneSettings settings) {
        settings.rotationStiffness = rotationStiffness;
        settings.positionStiffness = positionStiffness;
        settings.x = x.solverType();
        settings.minX = minX;
        settings.maxX = maxX;
        settings.y = y.solverType();
        settings.minY = minY;
        settings.maxY = maxY;
        settings.z = z.solverType();
        settings.minZ = minZ;
        settings.maxZ = maxZ;
        settings.usePreferredAngles = usePreferredAngles;
        settings.preferredX = preferredAngles.x;
        settings.preferredY = preferredAngles.y;
        settings.preferredZ = preferredAngles.z;
    }

    static String text(FullBodyIkBoneSetting s) {
        RigValueText.Fields out = new RigValueText.Fields();
        if (!s.bone.equals(RigElementKey.NONE)) {
            out.add("bone", s.bone.toString());
        }
        FullBodyIkEffector.number(out, "rotationStiffness", s.rotationStiffness, 0f);
        FullBodyIkEffector.number(out, "positionStiffness", s.positionStiffness, 0f);
        axis(out, "x", "minX", "maxX", s.x, s.minX, s.maxX);
        axis(out, "y", "minY", "maxY", s.y, s.minY, s.maxY);
        axis(out, "z", "minZ", "maxZ", s.z, s.minZ, s.maxZ);
        if (s.usePreferredAngles) {
            out.add("usePreferredAngles", "true");
        }
        if (s.preferredAngles.x != 0f || s.preferredAngles.y != 0f || s.preferredAngles.z != 0f) {
            out.add("preferredAngles", RigType.VECTOR3.format(s.preferredAngles));
        }
        return out.toString();
    }

    private static void axis(
            RigValueText.Fields out,
            String name,
            String minName,
            String maxName,
            FullBodyIkLimitType type,
            float min,
            float max) {
        if (type != FullBodyIkLimitType.FREE) {
            out.add(name, type.name());
        }
        FullBodyIkEffector.number(out, minName, min, 0f);
        FullBodyIkEffector.number(out, maxName, max, 0f);
    }

    static FullBodyIkBoneSetting parse(String text) {
        FullBodyIkBoneSetting s = new FullBodyIkBoneSetting();
        for (Map.Entry<String, String> field : RigValueText.readFields(text).entrySet()) {
            String value = field.getValue();
            switch (field.getKey()) {
                case "bone" -> s.bone = RigElementKey.TYPE.parse(value);
                case "rotationStiffness" -> s.rotationStiffness = RigType.FLOAT.parse(value);
                case "positionStiffness" -> s.positionStiffness = RigType.FLOAT.parse(value);
                case "x" -> s.x = FullBodyIkLimitType.valueOf(value.trim());
                case "minX" -> s.minX = RigType.FLOAT.parse(value);
                case "maxX" -> s.maxX = RigType.FLOAT.parse(value);
                case "y" -> s.y = FullBodyIkLimitType.valueOf(value.trim());
                case "minY" -> s.minY = RigType.FLOAT.parse(value);
                case "maxY" -> s.maxY = RigType.FLOAT.parse(value);
                case "z" -> s.z = FullBodyIkLimitType.valueOf(value.trim());
                case "minZ" -> s.minZ = RigType.FLOAT.parse(value);
                case "maxZ" -> s.maxZ = RigType.FLOAT.parse(value);
                case "usePreferredAngles" -> s.usePreferredAngles = RigType.BOOL.parse(value);
                case "preferredAngles" -> s.preferredAngles.set(RigType.VECTOR3.parse(value));
                default -> throw new IllegalArgumentException("a bone setting has no " + field.getKey());
            }
        }
        return s;
    }

    @Override
    public String toString() {
        return text(this);
    }
}
