package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * What every pose-producing component shares: the rig it drives, stated rather than searched for.
 *
 * <p>{@link #bones} holds one object reference per joint of the skeleton, in joint order, wired at
 * import. Driving the rig then means pointing each of those objects at this component's pose
 * ({@link ESObject#bindToJoint}); the object reads its world matrix out of the {@code ModelPose}
 * from there, so nothing pushes a transform down the bone chain per frame.
 *
 * <p>{@link #rootBone} finds nothing at runtime. It exists so the inspector can show what the rig
 * is, and so {@link #rebindByName()} has somewhere to look when a tree was built by hand rather
 * than by an import.
 */
public abstract class PoseSourceComponent extends ESComponent implements IPoseSource {

    @Configurable(name = "entitystudio.animation.root_bone")
    private ESObjectRef rootBone = new ESObjectRef();
    /**
     * Joint index -> the object driven by that joint. Unset entries are simply not driven.
     *
     * <p>Persisted but not configured, same as the skinned renderer's: one row per joint would be
     * a hundred rows on a humanoid, and the array is derived from the skeleton anyway.
     */
    @Persisted
    private ESObjectRef[] bones = new ESObjectRef[0];

    private ESObject[] driven = new ESObject[0];

    /**
     * The pose modifiers this source runs after every evaluation, in {@link IPosePostPass} order.
     *
     * <p>⚠️ <b>Registered, not searched for.</b> Walking the tree every frame looking for modifiers
     * would be a tree walk per character per frame to find, almost always, nothing. A modifier adds
     * itself when it is enabled and takes itself away when it is not, so the steady state costs one
     * null check.
     *
     * <p>Null until something registers — most rigs have no modifiers at all and should not pay for a
     * list.
     */
    @Nullable
    private java.util.List<IPosePostPass> posePostPasses;

    /** Adds a modifier, keeping the list in {@link IPosePostPass#posePassOrder()} order. */
    public void addPosePostPass(IPosePostPass pass) {
        if (posePostPasses == null) {
            posePostPasses = new java.util.ArrayList<>(2);
        }
        if (!posePostPasses.contains(pass)) {
            posePostPasses.add(pass);
            posePostPasses.sort(java.util.Comparator.comparingInt(IPosePostPass::posePassOrder));
        }
    }

    public void removePosePostPass(IPosePostPass pass) {
        if (posePostPasses != null) {
            posePostPasses.remove(pass);
        }
    }

    /** Whether anything is modifying this source's pose — one null check on the common path. */
    public final boolean hasPosePostPasses() {
        return posePostPasses != null && !posePostPasses.isEmpty();
    }

    /**
     * Runs the modifiers over the pose this source just produced.
     *
     * <p>Called by each subclass at the end of its own evaluation, on whatever thread that ran on.
     *
     * <p>⚠️ <b>Only on a frame that actually re-posed.</b> When the update rate skips an evaluation
     * the model pose is left holding the <i>previous</i> frame's output — which for a chain includes
     * its own simulated result — so running again would feed the simulation back into itself and the
     * chain would wander off over a few seconds. The caller knows whether it re-posed; this does not.
     */
    protected final void runPosePostPasses(float deltaSeconds, @Nullable LocalPose local) {
        java.util.List<IPosePostPass> passes = posePostPasses;
        if (passes == null || passes.isEmpty() || local == null) {
            return;
        }
        Skeleton skeleton = poseSkeleton();
        com.lowdragmc.entitystudio.core.skeleton.ModelPose model = modelPose();
        if (skeleton == null || model == null || model.size() != skeleton.jointCount()) {
            return;
        }
        for (int i = 0; i < passes.size(); i++) {
            passes.get(i).applyToPose(deltaSeconds, skeleton, model, local);
        }
    }

    public ESObjectRef rootBone() {
        return rootBone;
    }

    public void setRootBone(@Nullable ESObject root) {
        setRootBoneRef(new ESObjectRef(root));
    }

    /**
     * Re-deriving the rig is an authoring action, so it happens on the write: fill {@link #bones}
     * from the new root's names, then point those objects at this component's pose. Both halves are
     * needed — deriving without binding leaves a rig nothing is driving, and nothing reports it.
     *
     * <p>On the deserialization path both are no-ops: {@link #poseSkeleton()} has nothing yet, so
     * the array that was just read stands. That is deliberate rather than lucky — LDLib2 writes
     * superclass fields first, so re-deriving here would run against a skeleton reference the
     * subclass has not read yet and would quietly bind the rig to the previous one.
     */
    @ConfigSetter(field = "rootBone")
    public void setRootBoneRef(ESObjectRef ref) {
        rootBone = ref == null ? new ESObjectRef() : ref;
        rebindByName();
        bindBones();
        InspectorRefresh.request();
    }

    public ESObjectRef[] bones() {
        return bones;
    }

    /** Takes over the rig another pose source was driving — swapping a clip for a graph. */
    public void copyRigFrom(PoseSourceComponent other) {
        rootBone = new ESObjectRef();
        rootBone.set(other.rootBone.resolve(other.owner == null ? null : other.owner.root()));
        bones = new ESObjectRef[other.bones.length];
        System.arraycopy(other.bones, 0, bones, 0, bones.length);
    }

    /**
     * Wires the array directly — what the importer does, since it created the bones itself.
     *
     * @param boneObjects a null entry becomes an unset reference, never a null slot: joint index is
     *                    positional, and a null would serialize as the literal string "null"
     */
    public void setBones(ESObject[] boneObjects) {
        releaseBones();
        bones = new ESObjectRef[boneObjects.length];
        for (int i = 0; i < boneObjects.length; i++) {
            bones[i] = boneObjects[i] == null ? new ESObjectRef() : new ESObjectRef(boneObjects[i]);
        }
    }

    /**
     * Fills {@link #bones} by matching the skeleton's joint names against the objects under
     * {@link #rootBone} — an authoring action for hand-built trees, never a per-frame lookup.
     */
    public void rebindByName() {
        rebindByName(poseSkeleton());
    }

    /**
     * The same, against a rig stated by the caller.
     *
     * <p>For a caller that knows which skeleton this component is about to be bound to before the
     * component does — {@link #poseSkeleton()} only answers once a graph has compiled, and a rig
     * swapped in after an import has to be re-matched before then or the first frames drive the
     * wrong objects. Null (nothing resolved) leaves the existing array alone rather than clearing it.
     */
    public void rebindByName(@Nullable Skeleton skeleton) {
        ESObject root = owner == null ? null : rootBone.resolve(owner.root());
        if (skeleton == null || root == null) {
            return;
        }
        Map<String, ESObject> byName = new HashMap<>();
        ESObject.collectByName(root, byName);
        releaseBones();
        bones = new ESObjectRef[skeleton.jointCount()];
        for (int i = 0; i < bones.length; i++) {
            bones[i] = new ESObjectRef(byName.get(skeleton.joint(i).name()));
        }
    }

    /**
     * The object carrying this component — which is the rig, because {@link #bindBones()} binds the
     * bones of the skeleton this component poses.
     */
    @Nullable
    @Override
    public ESObject poseRoot() {
        return owner;
    }

    /** Points every bound object at this component's pose. Called when the pose is (re)built. */
    protected void bindBones() {
        releaseBones();
        if (owner == null) {
            return;
        }
        ESObject root = owner.root();
        driven = new ESObject[bones.length];
        for (int i = 0; i < bones.length; i++) {
            ESObject bone = bones[i] == null ? null : bones[i].resolve(root);
            if (bone != null) {
                bone.transform().bindToJoint(this, i);
                driven[i] = bone;
            }
        }
    }

    /** Hands the bones back their own transforms — what "nothing is animating this" looks like. */
    protected void releaseBones() {
        for (ESObject bone : driven) {
            if (bone != null) {
                bone.transform().bindToJoint(null, -1);
            }
        }
        driven = new ESObject[0];
    }

    /**
     * <b>Stopped running means stopped driving.</b>
     *
     * <p>A bone bound to a pose nobody is evaluating does not fall back to its reference pose — it
     * freezes at whatever that pose last held, and nothing says why. So switching this component
     * off, switching off the object it is on or any ancestor, unmounting the prefab or despawning
     * the entity all have to hand the bones back, and all of them arrive here.
     *
     * <p>Re-enabling needs no counterpart: {@link #bindBones()} runs whenever the pose is rebuilt,
     * which is the next evaluation.
     */
    @Override
    public void onDisable() {
        releaseBones();
    }

    /**
     * Also on detach, and the two are not the same event.
     *
     * <p>{@link #onDisable()} covers a component that was running. A hand-built tree that nobody has
     * adopted never runs — {@code isActive()} needs an owner — yet {@link #bindBones()} works there
     * perfectly well, so a component removed from one would keep its rig hostage. The release is
     * idempotent, which is what makes covering both honest rather than defensive.
     */
    @Override
    public void onDetach() {
        releaseBones();
    }

    @Override
    public void remapReferences(Map<UUID, UUID> oldToNew) {
        rootBone.remap(oldToNew);
        for (ESObjectRef bone : bones) {
            if (bone != null) {
                bone.remap(oldToNew);
            }
        }
        driven = new ESObject[0];
    }

    /** The rig references were just replaced, so whatever they were driving is no longer ours. */
    @Override
    public void afterDeserialize() {
        releaseBones();
    }
}
