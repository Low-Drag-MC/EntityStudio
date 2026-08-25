package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The contract of a self-contained {@link ESObject} (design doc 17 D7): identity, transform
 * composition, mount resolution, copying.
 */
class ESObjectTest {

    /**
     * Two objects that look alike are two objects.
     *
     * <p>The Hierarchy's tree nodes are value-equal over their key, and the TreeList keys its
     * expansion and selection sets on them — so value equality here would silently collapse two
     * same-named siblings into one row.
     */
    @Test
    void identityNotValueEquality() {
        ESObject a = new ESObject("A");
        ESObject b = new ESObject("A");
        assertNotEquals(a, b);
        assertEquals(2, Set.of(a, b).size());
        assertNotEquals(a.uuid(), b.uuid());
    }

    @Test
    void worldMatrixComposesThroughParents() {
        ESObject root = new ESObject("root");
        root.transform().localPosition(1, 0, 0);
        ESObject child = new ESObject("child");
        child.transform().localPosition(0, 2, 0);
        root.addChild(child);

        Vector3f world = child.transform().worldPosition();
        assertEquals(1f, world.x, 1e-5f);
        assertEquals(2f, world.y, 1e-5f);
    }

    /** Parent scale multiplies through, and the inverse actually inverts. */
    @Test
    void worldMatrixHonoursScaleAndInverts() {
        ESObject root = new ESObject("root");
        root.transform().localScale(2, 2, 2);
        ESObject child = new ESObject("child");
        child.transform().localPosition(0, 3, 0);
        root.addChild(child);

        assertEquals(6f, child.transform().worldPosition().y, 1e-5f);
        Matrix4f identity = new Matrix4f(child.transform().localToWorld()).mul(child.transform().worldToLocal());
        assertTrue(identity.equals(new Matrix4f(), 1e-4f), "world x inverse should be identity");
    }

    /**
     * The accessors hand out the live vectors, and the matrix follows a later in-place write.
     *
     * <p>That is what lets a per-frame pose flush cost no allocation. A cached matrix invalidated
     * only inside the setters would go stale here, and a stale bone matrix looks exactly like an
     * animation bug rather than a caching one.
     */
    @Test
    void transformAccessorsAreLiveAndMatricesFollow() {
        ESObject object = new ESObject("o");
        object.transform().localPosition().set(5, 6, 7);
        assertEquals(5f, object.transform().localToWorld().m30(), 1e-5f);
        object.transform().localPosition(1, 1, 1);
        assertEquals(1f, object.transform().localToWorld().m30(), 1e-5f);
    }

    @Test
    void reparentKeepingWorldTransformDoesNotMoveTheObject() {
        ESObject root = new ESObject("root");
        root.transform().localPosition(10, 0, 0);
        ESObject child = new ESObject("child");
        child.transform().localPosition(1, 0, 0);

        Vector3f before = child.transform().worldPosition();
        child.setParent(root, true);
        Vector3f after = child.transform().worldPosition();
        assertTrue(before.equals(after, 1e-4f), before + " != " + after);
        assertEquals(-9f, child.transform().localPosition().x, 1e-4f);
    }

    @Test
    void reparentWithoutKeepingWorldLeavesTheLocalTrsAlone() {
        ESObject root = new ESObject("root");
        root.transform().localPosition(10, 0, 0);
        ESObject child = new ESObject("child");
        child.transform().localPosition(1, 0, 0);
        root.addChild(child);   // keepWorldTransform = false

        assertEquals(1f, child.transform().localPosition().x, 1e-5f);
        assertEquals(11f, child.transform().worldPosition().x, 1e-5f);
    }

    @Test
    void cyclesAreRejected() {
        ESObject root = new ESObject("root");
        ESObject child = new ESObject("child");
        root.addChild(child);
        assertThrows(IllegalArgumentException.class, () -> root.setParent(child, false));
        assertThrows(IllegalArgumentException.class, () -> root.setParent(root, false));
    }

    /**
     * Doc 17 §4: a driven bone's matrix is {@code rigRootWorld × modelPose.matrix(joint)}.
     *
     * <p>Not a hole in the hierarchy — {@code ModelPose.computeFrom} already composed the joint
     * hierarchy in topological order, so this is the same product, precomputed.
     */
    @Test
    void aDrivenBoneTakesItsMatrixFromThePose() {
        ESObject root = new ESObject("root");
        // the rig root's OWN transform is the first factor, so it must not be identity here or two
        // thirds of the expression go unverified
        root.transform().localPosition(10, 0, 0);
        root.transform().localScale(2, 2, 2);
        Skeleton skeleton = twoJointSkeleton();
        FakePose pose = root.addComponent(new FakePose(skeleton));
        ESObject hand = new ESObject("hand");
        root.addChild(hand);
        hand.transform().bindToJoint(pose, 1);
        pose.moveJoint(1, 0f, 4f, 0f);

        assertEquals(10f, hand.transform().worldPosition().x, 1e-5f, "the rig root's own translation");
        assertEquals(8f, hand.transform().worldPosition().y, 1e-5f, "its scale applies to the joint's height");
        pose.moveJoint(1, 0f, 9f, 0f);
        assertEquals(18f, hand.transform().worldPosition().y, 1e-5f, "and it tracks the joint");
    }

    /**
     * Anything parented under a bone composes off it normally — that is the whole reason bones are
     * objects. Hanging a sword on a hand is parenting, not a second mechanism.
     */
    @Test
    void childrenOfADrivenBoneFollowIt() {
        ESObject root = new ESObject("root");
        Skeleton skeleton = twoJointSkeleton();
        FakePose pose = root.addComponent(new FakePose(skeleton));
        ESObject hand = new ESObject("hand");
        root.addChild(hand);
        hand.transform().bindToJoint(pose, 1);
        ESObject sword = new ESObject("sword");
        sword.transform().localPosition(0, 0, 1);
        hand.addChild(sword);

        pose.moveJoint(1, 0f, 4f, 0f);
        Vector3f world = sword.transform().worldPosition();
        assertEquals(4f, world.y, 1e-5f, "the hand's height");
        assertEquals(1f, world.z, 1e-5f, "plus the sword's own offset");

        pose.moveJoint(1, 0f, 9f, 0f);
        assertEquals(9f, sword.transform().worldPosition().y, 1e-5f);
    }

    /**
     * With nothing driving it, a bone is an ordinary object again: its own TRS is its transform,
     * and that is the reference pose the author edits.
     */
    @Test
    void anUnboundBoneUsesItsOwnTransform() {
        ESObject root = new ESObject("root");
        Skeleton skeleton = twoJointSkeleton();
        FakePose pose = root.addComponent(new FakePose(skeleton));
        pose.moveJoint(1, 0f, 4f, 0f);
        ESObject hand = new ESObject("hand");
        hand.transform().localPosition(0, 1, 0);
        root.addChild(hand);

        assertFalse(hand.transform().isDrivenByPose());
        assertEquals(1f, hand.transform().worldPosition().y, 1e-5f, "its own TRS, not the pose");

        hand.transform().bindToJoint(pose, 1);
        assertTrue(hand.transform().isDrivenByPose());
        assertEquals(4f, hand.transform().worldPosition().y, 1e-5f);

        hand.transform().bindToJoint(null, -1);
        assertEquals(1f, hand.transform().worldPosition().y, 1e-5f, "released, it is its own object again");
    }

    /**
     * One animation source per object.
     *
     * <p>A second one would not blend with the first — consumers take the nearest, so it would
     * simply hide it, and the losing component would keep evaluating with nothing reading it. That
     * is exactly the shape that made a blend space preview play one fixed clip forever.
     */
    @Test
    void aSecondPoseSourceOnOneObjectIsRejected() {
        ESObject object = new ESObject("rig");
        FakePose first = object.addComponent(new FakePose(twoJointSkeleton()));
        SecondFakePose second = object.addComponent(new SecondFakePose(twoJointSkeleton()));

        assertEquals(1, object.components().size(), "the second source must not attach");
        assertSame(first, object.findPoseSource());
        assertNull(second.owner());
    }

    /** Dragging a sword from the root onto a driven bone must not move it in the world. */
    @Test
    void reparentingOntoADrivenBoneKeepsTheWorldTransform() {
        ESObject root = new ESObject("root");
        Skeleton skeleton = twoJointSkeleton();
        FakePose pose = root.addComponent(new FakePose(skeleton));
        ESObject hand = new ESObject("hand");
        root.addChild(hand);
        hand.transform().bindToJoint(pose, 1);
        pose.moveJoint(1, 0f, 4f, 0f);

        ESObject sword = new ESObject("sword");
        sword.transform().localPosition(0, 0, 1);
        root.addChild(sword);

        Vector3f before = sword.transform().worldPosition();
        sword.setParent(hand, true);
        assertTrue(before.equals(sword.transform().worldPosition(), 1e-4f),
                before + " != " + sword.transform().worldPosition());
        // and from now on it rides the hand
        pose.moveJoint(1, 0f, 9f, 0f);
        assertEquals(5f, sword.transform().worldPosition().y, 1e-4f);
    }

    /**
     * The pose search stops at another prefab's content.
     *
     * <p>A mounted prefab with no animation of its own must not adopt the host's skeleton: its
     * meshes skin to joint names the host does not have, so the palette would be all identity and
     * the model would draw collapsed at the host's origin.
     */
    @Test
    void poseSearchStopsAtAPrefabBoundary() {
        ESObject host = new ESObject("host");
        FakePose hostPose = host.addComponent(new FakePose(twoJointSkeleton()));

        ESObject mount = new ESObject("mount");
        host.addChild(mount);
        ESObject nested = new ESObject("nested").setPrefabBoundary(true);
        mount.addChild(nested);
        ESObject nestedMesh = new ESObject("nestedMesh");
        nested.addChild(nestedMesh);

        assertSame(hostPose, mount.findPoseSource(), "the mount itself rides the host's rig");
        assertNull(nestedMesh.findPoseSource(), "but its content does not");
        assertNull(nested.findPoseSource());
    }

    /**
     * <b>A nested prefab's content is a different asset, in both directions.</b>
     *
     * <p>The rule used to be decided per call site: the pose search honoured boundaries, a mover's
     * producer walk honoured them, {@code getComponentInChildren} did not. So whether the sword you
     * are holding could steer you depended on which method the caller reached for — four call sites,
     * three answers, and no decision anywhere.
     *
     * <p>The example is the one that makes it concrete. Hang a sword prefab off {@code hand.R}; the
     * sword carries a mover of its own, because it is a prefab and prefabs may. Ask the character
     * what moves it and the honest answer is "nothing here" — <b>not</b> the sword's.
     */
    @Test
    void aSearchDownStopsAtANestedPrefab() {
        ESObject character = new ESObject("character");
        ESObject hand = new ESObject("hand.R");
        character.addChild(hand);
        ESObject sword = new ESObject("sword").setPrefabBoundary(true);
        hand.addChild(sword);
        Marker inTheSword = sword.addComponent(new Marker());
        ESObject gem = new ESObject("gem");
        sword.addChild(gem);
        Marker deeperStill = gem.addComponent(new Marker());

        assertNull(character.getComponentInChildren(Marker.class),
                "the character carries none of its own, and the sword's are the sword's");
        assertSame(inTheSword, sword.getComponentInChildren(Marker.class),
                "asked from inside, the nested root is its own");
        assertSame(deeperStill, gem.getComponentInChildren(Marker.class));
    }

    /** The plural obeys the same rule, or the two would disagree about the same tree. */
    @Test
    void thePluralSearchStopsThereToo() {
        ESObject character = new ESObject("character");
        Marker mine = character.addComponent(new Marker());
        ESObject sword = new ESObject("sword").setPrefabBoundary(true);
        character.addChild(sword);
        sword.addComponent(new Marker());

        var found = character.getComponentsInChildren(Marker.class, new java.util.ArrayList<Marker>());

        assertEquals(1, found.size(), "one, and it is this asset's");
        assertSame(mine, found.getFirst());
    }

    /**
     * <b>And up.</b> A component inside a nested prefab is about that prefab, so it must not reach
     * past its own root and find the host's — which is the same statement as the one above, seen
     * from the object that would have been wrong.
     */
    @Test
    void aSearchUpStopsAtItsOwnPrefabRoot() {
        ESObject character = new ESObject("character");
        Marker theHosts = character.addComponent(new Marker());
        ESObject hand = new ESObject("hand.R");
        character.addChild(hand);
        ESObject sword = new ESObject("sword").setPrefabBoundary(true);
        hand.addChild(sword);
        ESObject gem = new ESObject("gem");
        sword.addChild(gem);

        assertNull(gem.getComponentInParent(Marker.class),
                "it is inside the sword, and the sword has none");
        assertSame(theHosts, hand.getComponentInParent(Marker.class),
                "the mount point itself is the character's, so it does find one");

        Marker theSwords = sword.addComponent(new Marker());
        assertSame(theSwords, gem.getComponentInParent(Marker.class),
                "and when the sword does carry one, that is the one it gets");
    }

    /**
     * <b>A rejected match must not end the search.</b>
     *
     * <p>The singular search returns the first hit, and its callers then ask whether that hit is any
     * good — is it switched on, is it the one in charge. Asking afterwards throws away the rest of
     * the tree: a disabled component sitting earlier in document order made the whole prefab look as
     * if it carried none, and what a caller does with "none" is hand the entity back to vanilla. The
     * predicate has to be inside the walk, not after it.
     */
    @Test
    void aRejectedMatchDoesNotEndTheSearch() {
        ESObject root = new ESObject("root");
        Marker first = root.addComponent(new Marker());
        ESObject later = new ESObject("later");
        root.addChild(later);
        Marker second = later.addComponent(new Marker());
        first.setEnabled(false);

        assertSame(first, root.getComponentInChildren(Marker.class),
                "unfiltered, document order still wins");
        assertSame(second, root.getComponentInChildren(Marker.class, ESComponent::isEnabled),
                "filtered, it keeps looking rather than reporting none");
    }

    /** A component to look for, carrying nothing. */
    static final class Marker extends ESComponent {
        @Override
        public String type() {
            return "marker";
        }
    }

    @Test
    void deepCopyIsIndependentAndReIdentified() {
        ESComponents.register("fake_pose", () -> new FakePose(twoJointSkeleton()));
        ESObject root = new ESObject("root");
        root.setUnitHeight(2.5f);
        root.addComponent(new FakePose(twoJointSkeleton()));
        ESObject child = new ESObject("child");
        child.transform().localPosition(1, 2, 3);
        root.addChild(child);

        ESObject copy = root.deepCopy();
        assertNotSame(root, copy);
        assertNotEquals(root.uuid(), copy.uuid(), "instances are distinct objects");
        assertEquals(2.5f, copy.unitHeight(), 1e-6f);
        assertEquals(1, copy.childObjects().size());
        assertNotSame(root.childObjects().getFirst(), copy.childObjects().getFirst());

        copy.childObjects().getFirst().transform().localPosition(9, 9, 9);
        assertEquals(1f, root.childObjects().getFirst().transform().localPosition().x, 1e-6f,
                "mutating the copy must not touch the original");
    }

    /** Derived objects are a view (bone mirrors, nested prefab content), never asset content. */
    @Test
    void derivedChildrenAreNotSerialized() {
        ESObject root = new ESObject("root");
        root.addChild(new ESObject("real"));
        root.addChild(new ESObject("bone").setDerived(true));

        ESObject reloaded = ESObject.deserialize(root.serialize());
        assertEquals(1, reloaded.childObjects().size());
        assertEquals("real", reloaded.childObjects().getFirst().name());
    }

    @Test
    void visibilityIsInherited() {
        ESObject root = new ESObject("root");
        ESObject child = new ESObject("child");
        root.addChild(child);
        root.setVisible(false);
        assertFalse(child.isVisibleInTree());
        assertTrue(child.isVisible(), "its own flag is untouched");
    }

    @Test
    void componentLookupWalksUpTheTree() {
        ESObject root = new ESObject("root");
        FakePose pose = root.addComponent(new FakePose(twoJointSkeleton()));
        ESObject child = new ESObject("child");
        ESObject grandChild = new ESObject("grandchild");
        root.addChild(child);
        child.addChild(grandChild);

        assertSame(pose, grandChild.findPoseSource());
        assertSame(pose, grandChild.getComponentInParent(IPoseSource.class));
    }

    /**
     * One pose source per object, refused at the tree rather than at each call site.
     *
     * <p>{@link #findPoseSource()} returns <i>the</i> nearest source, so a second one on the same
     * object never blends — it hides the first, and the loser keeps evaluating with nothing reading
     * it. The ABP preview strips the imported clip component before adding its blueprint for exactly
     * this reason; this is the half that holds when the strip is not there (a hand-edited or older
     * save deserializing both).
     *
     * <p>The second source is deliberately a <b>different class</b>: a second {@code FakePose} would
     * be turned away by the one-component-per-class rule first and prove nothing about this one.
     */
    @Test
    void aSecondPoseSourceOnOneObjectIsRefused() {
        ESObject root = new ESObject("root");
        FakePose first = root.addComponent(new FakePose(twoJointSkeleton()));
        OtherPose second = root.addComponent(new OtherPose(twoJointSkeleton()));

        assertEquals(1, root.components().size());
        assertSame(first, root.findPoseSource());
        assertNull(second.owner(), "the refused component is handed back unattached");
    }

    /**
     * The per-frame walk skips branches with no components — and the cache behind that has to be
     * forgotten on every path that can change the answer, or a component silently never ticks.
     */
    @Test
    void theComponentSkipSurvivesEveryStructuralChange() {
        ESObject root = new ESObject("root");
        ESObject boneA = new ESObject("a");
        ESObject boneB = new ESObject("b");
        root.addChild(boneA);
        boneA.addChild(boneB);

        // a bone chain holds nothing: the walk must reach nobody, and must not have cached "yes"
        root.tickSubtree();

        // a component added at the far end has to reach the walk
        Ticker deep = boneB.addComponent(new Ticker());
        root.tickSubtree();
        assertEquals(1, deep.frames, "a component added below a skipped branch must still tick");

        // moving a component-carrying subtree onto a previously empty one, both ends invalidated
        ESObject spare = new ESObject("spare");
        root.addChild(spare);
        root.tickSubtree();
        assertEquals(2, deep.frames);
        boneB.setParent(spare, false);
        root.tickSubtree();
        assertEquals(3, deep.frames, "the new branch must stop being skipped");

        // and removing it puts the skip back without stopping anything else
        boneB.removeComponent(deep);
        Ticker other = root.addComponent(new Ticker());
        root.tickSubtree();
        assertEquals(3, deep.frames, "a removed component stops ticking");
        assertEquals(1, other.frames);
    }

    /** Counts the ticks it was updated on. */
    private static final class Ticker extends ESComponent {
        int frames;

        @Override
        public String type() {
            return "ticker";
        }

        @Override
        public void updateTick() {
            frames++;
        }

        @Override
        public CompoundTag serialize() {
            return new CompoundTag();
        }

        @Override
        public void deserialize(CompoundTag tag) {
        }
    }

    // ---- fixtures ----

    private static Skeleton twoJointSkeleton() {
        LocalPose bind = new LocalPose(2);
        return new Skeleton(new Joint[]{new Joint("root", -1), new Joint("hand", 0)}, bind);
    }

    /** A pose source under test control — no graph, no assets. */
    private static class FakePose extends ESComponent implements IPoseSource {
        private final Skeleton skeleton;
        private final LocalPose local;
        private final ModelPose model;
        private int version;

        FakePose(Skeleton skeleton) {
            this.skeleton = skeleton;
            this.local = new LocalPose(skeleton.jointCount());
            this.model = new ModelPose(skeleton.jointCount());
            model.computeFrom(skeleton, local);
        }

        void moveJoint(int joint, float x, float y, float z) {
            local.setTranslation(joint, x, y, z);
            model.computeFrom(skeleton, local);
            version++;
        }

        @Override
        public String type() {
            return "fake_pose";
        }

        @Nullable
        @Override
        public Skeleton poseSkeleton() {
            return skeleton;
        }

        @Nullable
        @Override
        public ModelPose modelPose() {
            return model;
        }

        @Override
        public int poseVersion() {
            return version;
        }

        @Override
        public CompoundTag serialize() {
            return new CompoundTag();
        }

        @Override
        public void deserialize(CompoundTag tag) {
        }
    }

    /** A second pose source of a different class — what the one-per-class rule does not catch. */
    private static final class OtherPose extends FakePose {
        private OtherPose(Skeleton skeleton) {
            super(skeleton);
        }

        @Override
        public String type() {
            return "other_pose";
        }
    }

    /** A second pose-source CLASS, so the rejection under test is not the one-per-class rule. */
    private static final class SecondFakePose extends FakePose {
        private SecondFakePose(Skeleton skeleton) {
            super(skeleton);
        }

        @Override
        public String type() {
            return "second_fake_pose";
        }
    }

    static {
        // deepCopy round-trips components through the registry
        ESComponents.register("fake_pose", () -> new FakePose(twoJointSkeleton()));
    }

    /** A rotated parent still composes correctly (regression guard for quaternion conventions). */
    @Test
    void rotationComposes() {
        ESObject root = new ESObject("root");
        root.transform().localRotation(new Quaternionf().rotateY((float) Math.PI / 2f));
        ESObject child = new ESObject("child");
        child.transform().localPosition(0, 0, 1);
        root.addChild(child);

        Vector3f world = child.transform().worldPosition();
        assertEquals(1f, world.x, 1e-4f);
        assertEquals(0f, world.z, 1e-4f);
    }
}
