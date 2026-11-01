package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4d;

import java.util.HashMap;
import java.util.Map;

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
public abstract class PoseSourceComponent extends ESComponent implements IPoseSource, PoseSourcePhysics.Host {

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

    /** UE's skeletal mesh component's physics, a part of this source as it is of UE's component (doc 56 §7.1, §12.1) */
    private final transient PoseSourcePhysics physics = new PoseSourcePhysics(this);

    // ⚠️ There was a registry of "pose post passes" here — a list a component could add itself to in
    // order to edit this source's pose after it was composed, which is how the physics chain used to
    // reach it. It is gone, and so is the component: a chain that swings is a NODE in an animation
    // blueprint (`AnimDynamicsNode`), the way Unreal's AnimDynamics is, so the graph orders it, blends
    // it and can switch it off per state. Nothing outside a graph edits a pose any more, and the same
    // will be true of IK and foot placement — in Unreal those are graph nodes too. The one step after
    // the graph is this source's own physics (`PoseSourcePhysics`), as Unreal's skeletal mesh
    // component blends its bodies in itself: a fixed part of the source, not a hook (doc 56 §12.1).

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
        bindBones();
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

    // ---- physics ----

    /** The physics half: its bodies, which of them simulate, how much of them the pose takes (UE's names). */
    public PoseSourcePhysics physics() {
        return physics;
    }

    /** The animation's pose before physics is blended in, local to each joint's parent; null when there is none. */
    @Nullable
    @Override
    public LocalPose animationPose() {
        return null;
    }

    @Override
    public void modelToWorld(Matrix4d dest) {
        ESObject root = poseRoot();
        if (root == null) {
            dest.identity();
        } else {
            dest.set(root.transform().localToWorld());
        }
    }

    /**
     * Blends the physics into the pose again from the animation's — after a scene stepped and before the frame is drawn,
     * as UE blends at the end of its physics tick. What the frame's evaluation does on its own; this is for an owner that
     * steps its scene after it (the editor's preview).
     */
    public void refreshPhysicsPose() {
        if (physics.isBlending()) {
            physics.blend();
            onPhysicsPose();
        }
    }

    /** The pose drawn replaced whole by one kept from before — what an editor's replay of its simulation shows. */
    public void showPose(ModelPose pose) {
        ModelPose drawn = modelPose();
        if (drawn != null && drawn.size() == pose.size()) {
            for (int i = 0; i < pose.size(); i++) {
                drawn.matrix(i).set(pose.matrix(i));
            }
            onPhysicsPose();
        }
    }

    /** The pose drawn was just changed by the physics: a source counting its poses counts it. */
    protected void onPhysicsPose() {
    }

    /** Points every bound object at this component's pose. Called when the pose is (re)built. */
    protected void bindBones() {
        releaseBones();
        if (owner == null) {
            return;
        }
        // ⚠️⚠️ Not on the tree somebody is EDITING. A bound joint reads its matrix out of the live
        // pose and ignores its own TRS, so binding here makes every transform under the rig
        // read-only: the Inspector's fields do nothing and the gizmo drags nothing, and the only way
        // to move a bone is to switch the animation component off. An asset being edited shows the
        // transforms it was authored with. See {@code PrefabInstance.beingEdited}.
        var tree = owner.tree();
        if (tree != null && tree.beingEdited()) {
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

    /**
     * How many of its bones are bound to objects right now — what a debugger compares with the skeleton's
     * joint count: a bone that found no object is a part of the body that will not move, and nothing else
     * says so.
     */
    public int boundBoneCount() {
        int bound = 0;
        for (ESObject bone : driven) {
            if (bone != null) {
                bound++;
            }
        }
        return bound;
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
     * <b>Started running means the rig is mine</b> — whether or not anything is posing it yet.
     *
     * <p>⚠️⚠️ Binding is <i>not</i> posing, and the difference is what a collider on a bone depends
     * on. A bound joint with no live pose falls back to its own TRS exactly as an unbound object
     * does, so nothing that draws or moves can tell them apart — but {@link ESTransform#isBoundToJoint()}
     * can, and {@code ColliderComponent} takes such a volume <b>out of the world</b> rather than
     * leave it at the reference pose (doc 28 §5.4).
     *
     * <p>Without this, that protection did not exist where it matters most. {@link #bindBones()}
     * used to run only when a pose was built, so on a server with {@code ServerPoseEvaluation.NEVER}
     * — the default — the bones of every imported rig stayed unbound for ever, and a sword's hurt
     * box sat at the body's origin looking like an ordinary object that happened to be there. Found
     * by doc 32's attack window: the swing hit whatever was standing next to the attacker's feet.
     *
     * <p>Fires on every activation, so a component switched off and on again takes its rig back.
     */
    @Override
    public void onEnable() {
        bindBones();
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
        // its bodies go with it, as UE's component's physics state is destroyed with it
        physics.term();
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
        physics.term();
    }

    /** The rig references were just replaced, so whatever they were driving is no longer ours. */
    @Override
    public void afterDeserialize() {
        releaseBones();
    }
}
