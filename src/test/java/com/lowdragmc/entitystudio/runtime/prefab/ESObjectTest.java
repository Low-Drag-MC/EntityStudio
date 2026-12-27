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
     * Two objects that look alike are two objects. The Hierarchy's tree nodes are value-equal over their key, and the
     * TreeList keys its expansion and selection sets on them, so value equality here would silently collapse two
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
     * The accessors hand out the live vectors, and the matrix follows a later in-place write, which lets a per-frame
     * pose flush cost no allocation. A cached matrix invalidated only inside the setters would go stale here, and a
     * stale bone matrix looks like an animation bug rather than a caching one.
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
     * A nested prefab is posed by the nearest pose source: its own if it carries one, otherwise whatever poses the
     * object it hangs from, as far as a Unity Animator reaches. It once stopped at the nested prefab because a mesh
     * found the pose it skinned to by this search; a rig is stated now, not searched for (see
     * {@link PoseSourceComponent}).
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
     * A search down goes straight through a nested prefab. It once stopped at the top of one; the user overturned
     * that for Unity's rule (doc 42 §7.1): a character carries the blueprint, the mover and the colliders with its
     * model nested inside, and each finds what it works on by searching down into the model. The price is knowingly
     * paid: what the character finds in its tree includes a sword hung off its hand.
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
     * And up: something inside a nested prefab finds what the prefab around it carries — the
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
     * A rejected match must not end the search. Asking whether the singular search's first hit is any good (switched
     * on, in charge) after the walk throws away the rest of the tree: a disabled component earlier in document order
     * made the whole prefab look as if it carried none, and a caller hands "none" back to vanilla. The predicate has
     * to be inside the walk.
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

    /**
     * A root keeps what its search found between changes of shape (doc 79 §6.12). Every change that decides which match
     * comes first has to be seen: a component added, removed or moved, an object moved among its siblings, put under
     * another or taken out. Checked against a walk made afresh each time, for two kinds asked in turn, filtered and not.
     */
    @Test
    void aRootsKeptSearchFollowsEveryChangeOfShape() {
        ESObject root = new ESObject("root");
        ESObject a = new ESObject("a");
        ESObject b = new ESObject("b");
        ESObject c = new ESObject("c");
        root.addChild(a);
        root.addChild(b);
        b.addChild(c);
        Marker onB = b.addComponent(new Marker());
        Other otherOnC = c.addComponent(new Other());
        assertSearchesAsAWalk(root, "to start with");

        Marker onA = a.addComponent(new Marker());
        assertSame(onA, root.getComponentInChildren(Marker.class), "a component added earlier in document order");
        assertSearchesAsAWalk(root, "after adding one");

        int order = root.orderEpoch();
        b.setSiblingIndex(0);
        assertNotEquals(order, root.orderEpoch(), "moving an object among its siblings tells its root");
        assertSame(onB, root.getComponentInChildren(Marker.class), "an object moved before its sibling");
        assertSearchesAsAWalk(root, "after moving an object among its siblings");

        Marker second = b.addComponent(new Marker());
        b.setComponentIndex(second, 0);
        assertSame(second, root.getComponentInChildren(Marker.class), "a component moved up on its object");
        assertSearchesAsAWalk(root, "after moving a component");

        b.removeComponent(second);
        b.removeComponent(onB);
        assertSame(onA, root.getComponentInChildren(Marker.class), "both removed");
        assertSearchesAsAWalk(root, "after removing components");

        Other otherOnA = a.addComponent(new Other());
        assertSame(otherOnC, root.getComponentInChildren(Other.class), "c comes before a, under b");
        c.setParent(a, false);
        assertSame(otherOnA, root.getComponentInChildren(Other.class), "c put under a, after a's own");
        assertSearchesAsAWalk(root, "after putting an object under another");

        a.setParent(null, false);
        assertNull(root.getComponentInChildren(Marker.class), "a taken out of the tree, with all it carried");
        assertSearchesAsAWalk(root, "after taking an object out");
        assertSearchesAsAWalk(a, "and the object taken out, a root now");

        Marker later = a.addComponent(new Marker());
        onA.setEnabled(false);
        assertSame(onA, a.getComponentInChildren(Marker.class), "switches are not shape: unfiltered, still first");
        assertSame(
                later,
                a.getComponentInChildren(Marker.class, ESComponent::isEnabled),
                "and filtered, the next one, asked every time");
    }

    private static void assertSearchesAsAWalk(ESObject root, String when) {
        for (Class<? extends ESComponent> type : List.of(Marker.class, Other.class, Marker.class)) {
            assertSame(
                    walk(root, type, ESComponent::isEnabled),
                    root.getComponentInChildren(type, ESComponent::isEnabled),
                    type.getSimpleName() + ", " + when);
            assertSame(
                    walk(root, type, x -> true),
                    root.getComponentInChildren(type),
                    type.getSimpleName() + ", unfiltered, " + when);
        }
    }

    @Nullable
    private static ESComponent walk(
            ESObject object, Class<? extends ESComponent> type, java.util.function.Predicate<ESComponent> accept) {
        for (ESComponent component : object.components()) {
            if (type.isInstance(component) && accept.test(component)) {
                return component;
            }
        }
        for (ESObject child : object.childObjects()) {
            ESComponent found = walk(child, type, accept);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** Another kind to look for, so a root's answers for two kinds are kept apart. */
    static final class Other extends ESComponent {
        @Override
        public String type() {
            return "estest_object_other";
        }

        @Override
        public CompoundTag serialize() {
            return new CompoundTag();
        }

        @Override
        public void deserialize(CompoundTag tag) {}
    }

    /** A component to look for, carrying nothing. */
    static final class Marker extends ESComponent {
        static final String TYPE = "estest_object_marker";

        @Override
        public String type() {
            return TYPE;
        }

        // Written by hand: placing a nested prefab copies every component through its data, and the inherited
        // writer is LDLib2's, which needs an accessor registry this class does not install (green in the full suite
        // because another class installed it first, red run on its own).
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
    void aVisibleDistanceIsBetweenNoneAndTheMost() {
        ESObject object = new ESObject("o");
        assertEquals(0f, object.visibleDistance(), "none of its own unless said");
        object.setVisibleDistance(48f);
        assertEquals(48f, object.visibleDistance());
        object.setVisibleDistance(1.0e9f);
        assertEquals(ESObject.MAX_VISIBLE_DISTANCE, object.visibleDistance());
        for (float none : new float[] {-3f, Float.NaN, Float.NEGATIVE_INFINITY}) {
            object.setVisibleDistance(48f);
            object.setVisibleDistance(none);
            assertEquals(0f, object.visibleDistance(), () -> none + " is none");
        }
    }

    /** What is found is kept until a distance is set or an object moved: asked again after each. */
    @Test
    void anObjectIsSeenWithinTheLeastDistanceAboveItButTheRoots() {
        ESObject root = new ESObject("root");
        ESObject hall = new ESObject("hall");
        ESObject table = new ESObject("table");
        ESObject cup = new ESObject("cup");
        root.addChild(hall);
        hall.addChild(table);
        table.addChild(cup);
        assertEquals(0f, cup.visibleWithin());

        root.setVisibleDistance(16f);
        assertEquals(0f, cup.visibleWithin(), "the root's is the whole entity's");
        assertEquals(0f, root.visibleWithin());
        hall.setVisibleDistance(64f);
        assertEquals(64f, cup.visibleWithin());
        table.setVisibleDistance(32f);
        assertEquals(32f, cup.visibleWithin());
        cup.setVisibleDistance(100f);
        assertEquals(32f, cup.visibleWithin(), "never from further than what it is under");
        assertEquals(64f, hall.visibleWithin(), "what is under it does not count");

        table.setVisibleDistance(0f);
        assertEquals(64f, cup.visibleWithin());
        table.setParent(root, false);
        assertEquals(100f, cup.visibleWithin(), "out of the hall");

        ESObject other = new ESObject("other");
        other.addChild(table);
        assertEquals(100f, cup.visibleWithin(), "under another root");
        cup.setVisibleDistance(8f);
        assertEquals(8f, cup.visibleWithin());
        cup.setParent(null, false);
        assertEquals(0f, cup.visibleWithin(), "a root itself");
    }

    @Test
    void aCopyIsSeenFromAsFar() {
        ESObject root = new ESObject("root");
        ESObject child = new ESObject("child");
        root.addChild(child);
        root.setVisibleDistance(512f);
        child.setVisibleDistance(24f);
        ESObject copy = ESObject.deserialize(root.serialize());
        assertEquals(512f, copy.visibleDistance());
        assertEquals(24f, copy.childObjects().getFirst().visibleWithin());

        child.setVisibleDistance(0f);
        copy.childObjects().getFirst().applyOwnProperties(child.ownProperties());
        assertEquals(0f, copy.childObjects().getFirst().visibleWithin(), "a value left out is none");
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
     * One pose source per object, refused at the tree rather than at each call site. {@link ESObject#findPoseSource()}
     * returns the nearest source, so a second one on the same object never blends: it hides the first, and the loser
     * keeps evaluating with nothing reading it. Code that swaps a source strips the old one first (the examples remove
     * the imported clip component before adding a blueprint); this is the half that holds when nothing strips it (a
     * hand-edited or older save deserializing both).
     *
     * <p>The second source is deliberately of a different class and type, so nothing but the pose-source rule can be
     * what refuses it.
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

    /** A second pose source of a different class and type. */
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
        // copy() round-trips components through the registry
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
