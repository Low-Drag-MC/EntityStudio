package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneModificationMode;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneReference;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneSpaces;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneTransforms;
import com.lowdragmc.entitystudio.core.animgraph.control.ModifyBoneSettings;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>Modify Bone</b> — Unreal's {@code FAnimNode_ModifyBone} ({@code AnimNode_ModifyBone.cpp}):
 * sets or adds to one bone's translation, rotation and scale, each in a space of its own choosing.
 * The tool that puts an IK goal bone where the ground is, and the simplest way to see a bone move.
 *
 * <p>Applied in Unreal's fixed order — <b>scale, then rotation, then translation</b> — "the same as
 * FMatrix or FTransform"; its comment says to translate first you need two nodes, and so it is
 * here. Each channel is converted into its space, changed and converted back before the next, so
 * a translation in bone space happens along the axes the rotation just turned.
 *
 * <p>The three pins are vectors; the rotation is Euler degrees about X, then Y, then Z — the same
 * reading Observe Bone shows, so what one node prints the other can be handed.
 */
public final class ModifyBoneNode extends SkeletalControlNode<ModifyBoneNode.Bound> {

    private final String bone;
    private final ModifyBoneSettings settings;
    private final VectorPin translation;
    private final VectorPin rotation;
    private final VectorPin scale;

    public ModifyBoneNode(
            Links links,
            String bone,
            ModifyBoneSettings settings,
            VectorPin translation,
            VectorPin rotation,
            VectorPin scale,
            int stateSlot) {
        super(links, stateSlot);
        this.bone = bone;
        this.settings = settings;
        this.translation = translation;
        this.rotation = rotation;
        this.scale = scale;
    }

    public static final class Bound extends State {
        final BoneReference bone = new BoneReference();
        final Vector3f translation = new Vector3f();
        final Vector3f rotationDegrees = new Vector3f();
        final Vector3f scale = new Vector3f(1f);
        final Matrix4f work = new Matrix4f();
        final Quaternionf q = new Quaternionf();
        final Quaternionf turn = new Quaternionf();
        final Vector3f t = new Vector3f();
        final Vector3f s = new Vector3f();

        Bound(int jointCount) {
            super(jointCount);
        }
    }

    @Override
    protected Bound newState(AnimGraphBinding binding) {
        return new Bound(binding.skeleton().jointCount());
    }

    @Override
    protected void initializeBoneReferences(Skeleton skeleton, Bound state) {
        state.bone.initialize(skeleton, bone);
    }

    @Override
    protected boolean isValidToEvaluate(Skeleton skeleton, Bound state) {
        return state.bone.isValid();
    }

    /** The pins, read where Unreal reads its exposed inputs — in the update, inside the gate. */
    @Override
    protected void updateInternal(AnimGraphInstance instance, Bound state, float dt) {
        translation.eval(instance, state.translation);
        rotation.eval(instance, state.rotationDegrees);
        scale.eval(instance, state.scale);
    }

    @Override
    protected void evaluateSkeletalControl(
            AnimGraphInstance instance,
            Skeleton skeleton,
            Bound state,
            ModelPose model,
            LocalPose local,
            BoneTransforms out) {
        int joint = state.bone.index();
        Matrix4f work = state.work.set(model.matrix(joint));
        Matrix4f rigToWorld = instance.rigToWorld();

        if (settings.scaleMode != BoneModificationMode.Ignore) {
            BoneSpaces.toBoneSpace(rigToWorld, skeleton, model, work, joint, settings.scaleSpace, state.scratch);
            decompose(work, state);
            if (settings.scaleMode == BoneModificationMode.Additive) {
                state.s.mul(state.scale);
            } else {
                state.s.set(state.scale);
            }
            work.translationRotateScale(state.t, state.q, state.s);
            BoneSpaces.toComponentSpace(rigToWorld, skeleton, model, work, joint, settings.scaleSpace, state.scratch);
        }

        if (settings.rotationMode != BoneModificationMode.Ignore) {
            BoneSpaces.toBoneSpace(rigToWorld, skeleton, model, work, joint, settings.rotationSpace, state.scratch);
            decompose(work, state);
            Quaternionf turn = state.turn.rotationXYZ(
                    (float) Math.toRadians(state.rotationDegrees.x),
                    (float) Math.toRadians(state.rotationDegrees.y),
                    (float) Math.toRadians(state.rotationDegrees.z));
            if (settings.rotationMode == BoneModificationMode.Additive) {
                // BoneQuat * Rotation — the pin's turn applied after the bone's own
                turn.mul(state.q, state.q);
            } else {
                state.q.set(turn);
            }
            work.translationRotateScale(state.t, state.q, state.s);
            BoneSpaces.toComponentSpace(
                    rigToWorld, skeleton, model, work, joint, settings.rotationSpace, state.scratch);
        }

        if (settings.translationMode != BoneModificationMode.Ignore) {
            BoneSpaces.toBoneSpace(rigToWorld, skeleton, model, work, joint, settings.translationSpace, state.scratch);
            if (settings.translationMode == BoneModificationMode.Additive) {
                work.m30(work.m30() + state.translation.x);
                work.m31(work.m31() + state.translation.y);
                work.m32(work.m32() + state.translation.z);
            } else {
                work.setTranslation(state.translation);
            }
            BoneSpaces.toComponentSpace(
                    rigToWorld, skeleton, model, work, joint, settings.translationSpace, state.scratch);
        }

        out.add(joint).set(work);
    }

    private static void decompose(Matrix4f m, Bound state) {
        m.getTranslation(state.t);
        m.getUnnormalizedRotation(state.q).normalize();
        m.getScale(state.s);
    }

    public String bone() {
        return bone;
    }

    public ModifyBoneSettings settings() {
        return settings;
    }

    /** The values the last update read off the pins, for tests. */
    public Vector3f lastTranslation(AnimGraphInstance instance, Vector3f dest) {
        return dest.set(state(instance).translation);
    }
}
