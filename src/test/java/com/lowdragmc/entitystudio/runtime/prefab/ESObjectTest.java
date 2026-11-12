package com.lowdragmc.entitystudio.runtime.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabUtility;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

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
        Matrix4f identity = new Matrix4f(child.transform().localToWorld())
                .mul(child.transform().worldToLocal());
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
        root.addChild(child); // keepWorldTransform = false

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
        assertTrue(
                before.equals(sword.transform().worldPosition(), 1e-4f),
                before + " != " + sword.transform().worldPosition());
        // and from now on it rides the hand
        pose.moveJoint(1, 0f, 9f, 0f);
        assertEquals(5f, sword.transform().worldPosition().y, 1e-4f);
    }

    // ---- a nested prefab is no wall (doc 42 §7.1) ----

    private static final ResourceLocation NESTED =
            ResourceLocation.fromNamespaceAndPath("estest", "object_search_nested");

    /**
     * Places {@code template} under {@code parent} the way reading a prefab does, every object of it
     * linked to the occurrence — so a search that singled nested content out would have something to
     * single it out by. Building the same shape by hand would prove nothing about nesting.
     */
    private static ESObject place(ESObject parent, ESObject template) {
        ESComponents.register(Marker.TYPE, Marker::new);
        ESComponents.register("fake_pose", () -> new FakePose(twoJointSkeleton()));
        ESObject placed = PrefabUtility.instantiatePrefab(parent, NESTED, id -> template);
        assertNotNull(placed);
        assertTrue(PrefabUtility.isPartOfPrefabInstance(placed), "linked, as a read prefab's would be");
        return placed;
    }

    /**
     * <b>A nested prefab is posed by the nearest pose source</b>: its own if it carries one,
     * otherwise whatever poses the object it hangs from — how far a Unity Animator reaches.
     *
     * <p>This used to stop at the nested prefab, for a reason that no longer holds: a mesh found the
     * pose it skinned to by this search, and a model with no animation of its own would have skinned
     * to the host's joints. A rig is stated now, not searched for (see {@link PoseSourceComponent}).
     */
    @Test
    void aNestedPrefabIsPosedByTheNearestPoseSource() {
        ESObject host = new ESObject("host");
        FakePose hostPose = host.addComponent(new FakePose(twoJointSkeleton()));
        ESObject mount = new ESObject("mount");
        host.addChild(mount);

        ESObject bare = new ESObject("bare");
        bare.addChild(new ESObject("mesh"));
        ESObject placedBare = place(mount, bare);
        assertSame(
                hostPose,
                placedBare.findByName("mesh").findPoseSource(),
                "with no pose of its own, it follows the host's");

        ESObject animated = new ESObject("animated");
        animated.addComponent(new FakePose(twoJointSkeleton()));
        animated.addChild(new ESObject("mesh"));
        ESObject placedAnimated = place(mount, animated);
        IPoseSource its = placedAnimated.getComponent(IPoseSource.class);
        assertNotNull(its);
        assertSame(its, placedAnimated.findByName("mesh").findPoseSource(), "with its own, its own");
    }

    /**
     * <b>A search down goes straight through a nested prefab.</b>
     *
     * <p>It used to stop at the top of one, which is the rule the user overturned for Unity's (doc 42
     * §7.1): the use that matters most is a character that carries the blueprint, the mover and the
     * colliders with its model nested inside, and every one of those finds what it works on by
     * searching down into the model. The price is knowingly paid — a sword hung off a hand is part of
     * the character's tree, and what the character finds in its tree includes the sword's.
     */
    @Test
    void aSearchDownGoesThroughANestedPrefab() {
        ESObject character = new ESObject("character");
        ESObject hand = new ESObject("hand.R");
        character.addChild(hand);
        ESObject sword = new ESObject("sword");
        sword.addComponent(new Marker());
        ESObject gem = new ESObject("gem");
        gem.addComponent(new Marker());
        sword.addChild(gem);
        ESObject placed = place(hand, sword);

        assertSame(
                placed.getComponent(Marker.class),
                character.getComponentInChildren(Marker.class),
                "the character finds the sword's, the first one in document order");
        assertSame(
                placed.findByName("gem").getComponent(Marker.class),
                character.getComponentInChildren(Marker.class, marker -> marker.owner() != placed),
                "and the one deeper inside it");
    }

    /** The plural obeys the same rule, or the two would disagree about the same tree. */
    @Test
    void thePluralSearchGoesThroughToo() {
        ESObject character = new ESObject("character");
        Marker mine = character.addComponent(new Marker());
        ESObject sword = new ESObject("sword");
        sword.addComponent(new Marker());
        ESObject gem = new ESObject("gem");
        gem.addComponent(new Marker());
        sword.addChild(gem);
        ESObject placed = place(character, sword);

        var found = character.getComponentsInChildren(Marker.class, new ArrayList<Marker>());

        assertEquals(
                List.of(
                        mine,
                        placed.getComponent(Marker.class),
                        placed.findByName("gem").getComponent(Marker.class)),
                found,
                "all three, in document order");
    }

    /**
     * <b>And up</b>: something inside a nested prefab finds what the prefab around it carries — the
     * blueprint inside a nested model finding the character's mover. The nearest one still wins, so
     * a nested prefab that carries its own is answered by its own.
     */
    @Test
    void aSearchUpGoesPastANestedPrefabsTop() {
        ESObject character = new ESObject("character");
        Marker theCharacters = character.addComponent(new Marker());
        ESObject hand = new ESObject("hand.R");
        character.addChild(hand);

        ESObject bare = new ESObject("sword");
        bare.addChild(new ESObject("gem"));
        ESObject placedBare = place(hand, bare);
        assertSame(
                theCharacters,
                placedBare.findByName("gem").getComponentInParent(Marker.class),
                "a sword that carries none finds the character's");

        ESObject carrying = new ESObject("sword");
        carrying.addComponent(new Marker());
        carrying.addChild(new ESObject("gem"));
        ESObject placedCarrying = place(hand, carrying);
        assertSame(
                placedCarrying.getComponent(Marker.class),
                placedCarrying.findByName("gem").getComponentInParent(Marker.class),
                "a sword that carries one is answered by its own");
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

        assertSame(first, root.getComponentInChildren(Marker.class), "unfiltered, document order still wins");
        assertSame(
                second,
                root.getComponentInChildren(Marker.class, ESComponent::isEnabled),
                "filtered, it keeps looking rather than reporting none");
    }

    /** A component to look for, carrying nothing. */
    static final class Marker extends ESComponent {
        static final String TYPE = "estest_object_marker";

        @Override
        public String type() {
            return TYPE;
        }

        // ⚠️ Written by hand. Placing a nested prefab copies every component through its data, and
        // the inherited writer is LDLib2's, which needs an accessor registry this class does not
        // install — green in the full suite, because some other class had installed it first, and
        // red run on its own.
        @Override
        public CompoundTag serialize() {
            return new CompoundTag();
        }

        @Override
        public void deserialize(CompoundTag tag) {}
    }

    /**
     * A copy is a separate tree that answers to the same ids — every instance of a prefab calls its
     * hand by the hand's id, which is what lets a reference sent from one copy name something in
     * another (doc 42 §2.5).
     */
    @Test
    void aCopyIsIndependentAndKeepsItsIdentity() {
        ESComponents.register("fake_pose", () -> new FakePose(twoJointSkeleton()));
        ESObject root = new ESObject("root");
        root.setUnitHeight(2.5f);
        root.addComponent(new FakePose(twoJointSkeleton()));
        ESObject child = new ESObject("child");
        child.transform().localPosition(1, 2, 3);
        root.addChild(child);

        ESObject copy = root.copy();
        assertNotSame(root, copy);
        assertEquals(root.uuid(), copy.uuid(), "the same object, in another tree");
        assertEquals(child.uuid(), copy.childObjects().getFirst().uuid());
        assertEquals(2.5f, copy.unitHeight(), 1e-6f);
        assertEquals(1, copy.childObjects().size());
        assertNotSame(root.childObjects().getFirst(), copy.childObjects().getFirst());

        copy.childObjects().getFirst().transform().localPosition(9, 9, 9);
        assertEquals(
                1f,
                root.childObjects().getFirst().transform().localPosition().x,
                1e-6f,
                "mutating the copy must not touch the original");
    }

    /** The copy that goes beside its original in one tree: every object answers to a new id. */
    @Test
    void aCopyWithNewIdsIsReIdentifiedThroughout() {
        ESObject root = new ESObject("root");
        ESObject child = new ESObject("child");
        root.addChild(child);

        ESObject copy = root.copyWithNewIds();

        assertNotEquals(root.uuid(), copy.uuid());
        assertNotEquals(child.uuid(), copy.childObjects().getFirst().uuid(), "all the way down");
        assertNotEquals(copy.uuid(), copy.childObjects().getFirst().uuid(), "and each its own");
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
     * <p>{@link ESObject#findPoseSource()} returns <i>the</i> nearest source, so a second one on the same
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

    // ---- fixtures ----

    private static Skeleton twoJointSkeleton() {
        LocalPose bind = new LocalPose(2);
        return new Skeleton(new Joint[] {new Joint("root", -1), new Joint("hand", 0)}, bind);
    }

    /** A pose source under test control — no graph, no assets. */
    private static class FakePose extends PoseSourceComponent {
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
        public void deserialize(CompoundTag tag) {}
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
