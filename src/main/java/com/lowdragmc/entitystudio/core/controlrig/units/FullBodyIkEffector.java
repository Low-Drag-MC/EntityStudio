package com.lowdragmc.entitystudio.core.controlrig.units;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.ik.pbik.PbikEffectorSettings;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.RigValueText;
import java.util.Map;
import org.joml.Quaternionfc;
import org.joml.Vector3fc;

/**
 * A goal of a Full Body IK solve: a bone, where it should be and how it should be turned, and how it pulls.
 *
 * <p>Written as text by its parts that are not the defaults, {@code bone=Bone(hand_l); positionAlpha=0.5}; the goal's
 * transform as a transform is written.
 *
 * @implNote Unreal's {@code FPBIKEffector} (RigUnit_PBIK.h:47). Its pull-chain alpha says 0 where it is declared and
 *     1 in its constructor, which is what it starts as; 1 here.
 */
public final class FullBodyIkEffector {

    /** A goal as a value of rig graphs. Declared here, by the class itself, so that it is registered when used. */
    public static final RigType<FullBodyIkEffector> TYPE = RigType.object(
                    "full_body_ik_effector",
                    FullBodyIkEffector.class,
                    FullBodyIkEffector::new,
                    FullBodyIkEffector::set,
                    FullBodyIkEffector::parse,
                    FullBodyIkEffector::text)
            .comparedBy(FullBodyIkEffector::sameAs);

    /** The bone the goal pulls on. */
    public RigElementKey bone = RigElementKey.NONE;
    /** Where the bone should be and how it should be turned, in the rig's space. */
    public final Trs transform = new Trs();
    /** 0 to 1: from where the bone is in the pose coming in (0) to the goal (1). */
    public float positionAlpha = 1f;
    /** 0 to 1: from how the bone is turned in the pose coming in (0) to how the goal is (1). */
    public float rotationAlpha = 1f;
    /** 0 to 1: how hard the goal pulls; at 0 the bones up to the root only steady themselves against other goals. */
    public float strengthAlpha = 1f;
    /**
     * How many bones up from this one its chain is; 0 ends it at the nearest bone that branches or has a goal of its
     * own.
     */
    public int chainDepth;
    /** 0 to 1: how much the chain is turned and moved as a whole towards the goal before the solve. */
    public float pullChainAlpha = 1f;
    /** 0 to 1: how much the bone takes on the goal's rotation (1) rather than keeping its own (0). */
    public float pinRotation = 1f;

    public FullBodyIkEffector bone(RigElementKey bone) {
        this.bone = bone;
        return this;
    }

    public FullBodyIkEffector transform(Trs transform) {
        this.transform.set(transform);
        return this;
    }

    public FullBodyIkEffector position(Vector3fc position) {
        transform.translation.set(position);
        return this;
    }

    public FullBodyIkEffector position(float x, float y, float z) {
        transform.translation.set(x, y, z);
        return this;
    }

    public FullBodyIkEffector rotation(Quaternionfc rotation) {
        transform.rotation.set(rotation);
        return this;
    }

    public FullBodyIkEffector positionAlpha(float alpha) {
        positionAlpha = alpha;
        return this;
    }

    public FullBodyIkEffector rotationAlpha(float alpha) {
        rotationAlpha = alpha;
        return this;
    }

    public FullBodyIkEffector strengthAlpha(float alpha) {
        strengthAlpha = alpha;
        return this;
    }

    public FullBodyIkEffector chainDepth(int depth) {
        chainDepth = depth;
        return this;
    }

    public FullBodyIkEffector pullChainAlpha(float alpha) {
        pullChainAlpha = alpha;
        return this;
    }

    public FullBodyIkEffector pinRotation(float amount) {
        pinRotation = amount;
        return this;
    }

    public FullBodyIkEffector set(FullBodyIkEffector other) {
        bone = other.bone;
        transform.set(other.transform);
        positionAlpha = other.positionAlpha;
        rotationAlpha = other.rotationAlpha;
        strengthAlpha = other.strengthAlpha;
        chainDepth = other.chainDepth;
        pullChainAlpha = other.pullChainAlpha;
        pinRotation = other.pinRotation;
        return this;
    }

    /** Every part the same, a number the same as another when they are equal, nothing and minus nothing included. */
    public boolean sameAs(FullBodyIkEffector other) {
        return bone.equals(other.bone)
                && RigType.TRANSFORM.same(transform, other.transform)
                && positionAlpha == other.positionAlpha
                && rotationAlpha == other.rotationAlpha
                && strengthAlpha == other.strengthAlpha
                && chainDepth == other.chainDepth
                && pullChainAlpha == other.pullChainAlpha
                && pinRotation == other.pinRotation;
    }

    void copyTo(PbikEffectorSettings settings) {
        settings.positionAlpha = positionAlpha;
        settings.rotationAlpha = rotationAlpha;
        settings.strengthAlpha = strengthAlpha;
        settings.chainDepth = chainDepth;
        settings.pullChainAlpha = pullChainAlpha;
        settings.pinRotation = pinRotation;
    }

    private static final Trs IDENTITY = new Trs();

    static String text(FullBodyIkEffector e) {
        RigValueText.Fields out = new RigValueText.Fields();
        if (!e.bone.equals(RigElementKey.NONE)) {
            out.add("bone", e.bone.toString());
        }
        if (!RigType.TRANSFORM.same(e.transform, IDENTITY)) {
            out.add("transform", RigType.TRANSFORM.format(e.transform));
        }
        number(out, "positionAlpha", e.positionAlpha, 1f);
        number(out, "rotationAlpha", e.rotationAlpha, 1f);
        number(out, "strengthAlpha", e.strengthAlpha, 1f);
        if (e.chainDepth != 0) {
            out.add("chainDepth", Integer.toString(e.chainDepth));
        }
        number(out, "pullChainAlpha", e.pullChainAlpha, 1f);
        number(out, "pinRotation", e.pinRotation, 1f);
        return out.toString();
    }

    static void number(RigValueText.Fields out, String name, float value, float fallback) {
        if (value != fallback) {
            out.add(name, RigType.FLOAT.format(value));
        }
    }

    static FullBodyIkEffector parse(String text) {
        FullBodyIkEffector e = new FullBodyIkEffector();
        for (Map.Entry<String, String> field : RigValueText.readFields(text).entrySet()) {
            String value = field.getValue();
            switch (field.getKey()) {
                case "bone" -> e.bone = RigElementKey.TYPE.parse(value);
                case "transform" -> e.transform.set(RigType.TRANSFORM.parse(value));
                case "positionAlpha" -> e.positionAlpha = RigType.FLOAT.parse(value);
                case "rotationAlpha" -> e.rotationAlpha = RigType.FLOAT.parse(value);
                case "strengthAlpha" -> e.strengthAlpha = RigType.FLOAT.parse(value);
                case "chainDepth" -> e.chainDepth = RigType.INT.parse(value);
                case "pullChainAlpha" -> e.pullChainAlpha = RigType.FLOAT.parse(value);
                case "pinRotation" -> e.pinRotation = RigType.FLOAT.parse(value);
                default -> throw new IllegalArgumentException("a goal has no " + field.getKey());
            }
        }
        return e;
    }

    @Override
    public String toString() {
        return text(this);
    }
}
