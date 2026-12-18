package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.TransformChain;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;

/**
 * Builds {@link ESObject#levelChain} and {@link PoseBoneLocator#boneChain}: where the tree is, each object down to
 * the anchor (through the target of an attachment across mounts), and above a bone an animation drives, each joint of
 * its skeleton. Measured from where the anchor's tree stands, so every link keeps its precision however far out the
 * tree is.
 *
 * <p>Where a tree is — its host's position, body orientation and scale — is worked out once for each tree the chain
 * passes through, not once a link: an object's level matrix is that times its tree-space matrix, exactly as
 * {@link ESObject#levelMatrix} composes it. Nothing is allocated; the scratch is one set per thread, since chains are
 * built where poses are read.
 */
final class LevelChains {

    private static final ThreadLocal<LevelChains> SCRATCH = ThreadLocal.withInitial(LevelChains::new);

    private final Vector3d origin = new Vector3d();
    private final Quaternionf turn = new Quaternionf();
    private final Matrix4f host = new Matrix4f();
    private final Matrix4f level = new Matrix4f();
    private final Matrix4f rig = new Matrix4f();
    private final Matrix4f joint = new Matrix4f();

    @Nullable
    private PrefabInstance hostOf;

    private float partialTicks;

    private LevelChains() {}

    static TransformChain of(ESObject object, TransformChain dest, float partialTicks) {
        LevelChains chains = SCRATCH.get();
        chains.begin(object, dest, partialTicks);
        chains.append(object, dest, 0);
        chains.hostOf = null;
        return dest;
    }

    /** The rig's chain, then each joint of its skeleton from the root down to {@code joint}, that one included. */
    static TransformChain ofJoint(
            ESObject rig, Skeleton skeleton, ModelPose pose, int joint, TransformChain dest, float partialTicks) {
        LevelChains chains = SCRATCH.get();
        chains.begin(rig, dest, partialTicks);
        chains.append(rig, dest, 0);
        chains.joints(dest, skeleton, pose, joint, true);
        chains.hostOf = null;
        return dest;
    }

    private void begin(ESObject anchor, TransformChain dest, float partialTicks) {
        PrefabInstance tree = anchor.tree();
        if (tree == null) {
            origin.zero();
        } else {
            tree.levelOrigin(partialTicks, origin);
        }
        dest.clear(origin.x, origin.y, origin.z);
        this.partialTicks = partialTicks;
        hostOf = null;
    }

    private void append(ESObject object, TransformChain dest, int depth) {
        ESTransform transform = object.transform();
        IPoseSource source = transform.isDrivenByPose() ? transform.jointSource() : null;
        ESObject rigRoot = source == null ? null : source.poseRoot();
        ESObject above = rigRoot != null ? rigRoot : object.attachTarget();
        if (above == null) {
            above = object.parent();
        }
        PrefabInstance tree = object.tree();
        // the depth only stops a cycle of attachments; a real tree ends long before it
        if (above != null && above != object && depth < TransformChain.MAX_LINKS) {
            append(above, dest, depth + 1);
            Skeleton skeleton = rigRoot == null ? null : source.poseSkeleton();
            ModelPose pose = rigRoot == null ? null : source.modelPose();
            if (skeleton != null && pose != null) {
                joints(dest, skeleton, pose, transform.jointIndex(), false);
            }
        } else if (tree != null) {
            dest.push(host(tree), System.identityHashCode(tree));
        }
        dest.push(level(object), System.identityHashCode(object));
    }

    /** After the rig's own link: the joints above {@code joint}, root first, and with {@code andJoint} that one. */
    private void joints(TransformChain dest, Skeleton skeleton, ModelPose pose, int joint, boolean andJoint) {
        dest.matrix(rig);
        ancestors(dest, skeleton, pose, joint);
        if (andJoint) {
            dest.push(rig.mul(pose.matrix(joint), this.joint), key(skeleton, joint));
        }
    }

    private void ancestors(TransformChain dest, Skeleton skeleton, ModelPose pose, int joint) {
        if (joint < 0 || joint >= skeleton.jointCount()) {
            return;
        }
        int parent = skeleton.joint(joint).parent();
        if (parent < 0 || parent >= pose.size()) {
            return;
        }
        ancestors(dest, skeleton, pose, parent);
        dest.push(rig.mul(pose.matrix(parent), this.joint), key(skeleton, parent));
    }

    private Matrix4f host(PrefabInstance tree) {
        if (tree != hostOf) {
            tree.hostToWorld(host, partialTicks, origin.x, origin.y, origin.z, turn);
            hostOf = tree;
        }
        return host;
    }

    private Matrix4f level(ESObject object) {
        PrefabInstance tree = object.tree();
        Matrix4f local = object.treeMatrix(partialTicks);
        return tree == null ? level.set(local) : host(tree).mul(local, level);
    }

    private static long key(Skeleton skeleton, int joint) {
        return System.identityHashCode(skeleton) * 31L + joint;
    }
}
