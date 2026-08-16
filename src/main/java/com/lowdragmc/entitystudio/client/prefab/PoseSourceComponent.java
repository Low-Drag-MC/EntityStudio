package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef;
import com.lowdragmc.entitystudio.runtime.prefab.IPoseSource;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorRefresh;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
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

    private ESObjectRef rootBone = new ESObjectRef();
    /** Joint index -> the object driven by that joint. Unset entries are simply not driven. */
    private ESObjectRef[] bones = new ESObjectRef[0];

    private ESObject[] driven = new ESObject[0];

    public ESObjectRef rootBone() {
        return rootBone;
    }

    public void setRootBone(@Nullable ESObject root) {
        rootBone.set(root);
        rebindByName();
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

    /** Wires the array directly — what the importer does, since it created the bones itself. */
    public void setBones(ESObject[] boneObjects) {
        releaseBones();
        bones = new ESObjectRef[boneObjects.length];
        for (int i = 0; i < boneObjects.length; i++) {
            bones[i] = new ESObjectRef(boneObjects[i]);
        }
    }

    /**
     * Fills {@link #bones} by matching the skeleton's joint names against the objects under
     * {@link #rootBone} — an authoring action for hand-built trees, never a per-frame lookup.
     */
    public void rebindByName() {
        Skeleton skeleton = poseSkeleton();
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
                bone.bindToJoint(this, i);
                driven[i] = bone;
            }
        }
    }

    /** Hands the bones back their own transforms — what "nothing is animating this" looks like. */
    protected void releaseBones() {
        for (ESObject bone : driven) {
            if (bone != null) {
                bone.bindToJoint(null, -1);
            }
        }
        driven = new ESObject[0];
    }

    @Override
    public void onDetach() {
        releaseBones();
    }

    protected void buildRootBoneRow(ConfiguratorGroup father) {
        father.addConfigurators(InspectorFields.objectRef("entitystudio.animation.root_bone",
                () -> rootBone,
                object -> {
                    setRootBone(object);
                    bindBones();
                    InspectorRefresh.request();
                },
                () -> owner == null ? null : owner.root()));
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

    protected void writeRig(CompoundTag tag) {
        tag.put("rootBone", rootBone.serialize());
        ListTag list = new ListTag();
        for (ESObjectRef bone : bones) {
            list.add(bone == null ? StringTag.valueOf("") : bone.serialize());
        }
        tag.put("bones", list);
    }

    protected void readRig(CompoundTag tag) {
        releaseBones();
        rootBone = ESObjectRef.deserialize(tag.getString("rootBone"));
        ListTag list = tag.getList("bones", Tag.TAG_STRING);
        bones = new ESObjectRef[list.size()];
        for (int i = 0; i < bones.length; i++) {
            bones[i] = ESObjectRef.deserialize(list.getString(i));
        }
    }
}
