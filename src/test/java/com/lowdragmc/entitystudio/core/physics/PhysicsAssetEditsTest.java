package com.lowdragmc.entitystudio.core.physics;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.physics.gen.GeneratorSettings;
import com.lowdragmc.entitystudio.core.physics.gen.PhysicsAssetGenerator;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.test.gametest.PhysicsTestModels;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** <b>The editor's whole-object edits</b>: shapes added, copied and taken out, bodies deleted with their joints mended. */
class PhysicsAssetEditsTest {

    private static PhysicsAsset braidAsset(PhysicsTestModels.Model model) {
        GeneratorSettings settings = new GeneratorSettings();
        settings.minBoneSize = 0.01f;
        return PhysicsAssetGenerator.generate(model.skeleton(), model.meshes(), settings);
    }

    @Test
    void aShapeAddedToABareBoneMakesItsBodyInUesSizeAndNameOutOfCollisionWithTheRest() {
        PhysicsAsset asset = new PhysicsAsset();
        int index = PhysicsAssetEdits.addShape(asset, "head", PhysicsShape.Kind.CAPSULE, true);
        PhysicsBody body = asset.body("head");
        assertNotNull(body);
        assertEquals(0, index);
        PhysicsShape capsule = body.shapes.getFirst();
        assertEquals("head_capsule", capsule.name);
        assertEquals(0.15f, capsule.radius, 1e-6f);
        assertEquals(0.075f, capsule.halfHeight, 1e-6f, "UE's 15 cm straight part, of which this is half");
        assertEquals(new Vector3f(), capsule.center, "at the bone's origin");
        assertEquals(
                PhysicsAssetGenerator.GROUP, asset.groupOf("head").name, "the generator's no-self-collision group");

        assertEquals(1, PhysicsAssetEdits.addShape(asset, "head", PhysicsShape.Kind.BOX, true));
        assertEquals(
                0.0375f, body.shapes.get(1).halfExtents.x, 1e-6f, "UE's box: half of DefaultPrimSize as a full side");
        assertEquals(1, asset.bodies.size(), "a second shape goes on the same body");
        assertThrows(
                IllegalArgumentException.class,
                () -> PhysicsAssetEdits.addShape(asset, "head", PhysicsShape.Kind.CONVEX, true));
    }

    @Test
    void aDuplicateSitsBesideTheOriginalAndTheGeneratorKeepsOffEditedShapes() {
        PhysicsTestModels.Model model = PhysicsTestModels.braid();
        PhysicsAsset asset = braidAsset(model);
        PhysicsBody head = asset.body("head");
        assertNotNull(head);
        assertTrue(head.provenance.isGenerated() && !head.provenance.isOverridden(Provenance.SHAPES));
        PhysicsShape original = head.shapes.getFirst().copy();

        int copy = PhysicsAssetEdits.duplicateShape(asset, "head", 0);
        assertEquals(1, copy);
        PhysicsShape duplicate = head.shapes.get(copy);
        assertEquals(original.center.x + 0.1f, duplicate.center.x, 1e-6f);
        assertEquals(original.center.y, duplicate.center.y, 1e-6f);
        assertEquals(original.kind, duplicate.kind);
        assertTrue(head.provenance.isOverridden(Provenance.SHAPES), "an edit by hand the generator then leaves alone");
        assertEquals(-1, PhysicsAssetEdits.duplicateShape(asset, "head", 7));
    }

    @Test
    void shapesTakenOutTogetherAreTheOnesNamedAndTheLastTakesItsBody() {
        PhysicsAsset asset = new PhysicsAsset();
        for (PhysicsShape.Kind kind :
                List.of(PhysicsShape.Kind.SPHERE, PhysicsShape.Kind.CAPSULE, PhysicsShape.Kind.BOX)) {
            PhysicsAssetEdits.addShape(asset, "hand", kind, false);
        }
        PhysicsAssetEdits.deleteShapes(asset, null, "hand", List.of(0, 2));
        PhysicsBody hand = asset.body("hand");
        assertNotNull(hand);
        assertEquals(1, hand.shapes.size());
        assertEquals(
                PhysicsShape.Kind.CAPSULE,
                hand.shapes.getFirst().kind,
                "the middle one stays, whatever order they went in");
        PhysicsAssetEdits.deleteShapes(asset, null, "hand", List.of(0));
        assertNull(asset.body("hand"), "no shapes, no body (UE)");
    }

    @Test
    void aBodyDeletedFromAChainHandsItsChildToTheBodyAboveAtTheSameJoint() {
        PhysicsTestModels.Model model = PhysicsTestModels.braid();
        Skeleton skeleton = model.skeleton();
        PhysicsAsset asset = braidAsset(model);
        PhysicsConstraint below = asset.constraintBetween("braid_4", "braid_3");
        assertNotNull(below, "the generated chain joins braid_4 to braid_3");
        Vector3f jointBefore = jointOnChild(skeleton, below);
        asset.setPairRule("braid_3", "head", true);

        PhysicsAssetEdits.deleteBody(asset, skeleton, "braid_3");

        assertNull(asset.body("braid_3"));
        assertNull(asset.constraintBetween("braid_3", "braid_2"));
        assertNull(asset.constraintBetween("braid_4", "braid_3"));
        assertNull(asset.pairRule("braid_3", "head"));
        assertTrue(asset.collisionGroups.stream().noneMatch(group -> group.bones.contains("braid_3")));
        PhysicsConstraint mended = asset.constraintBetween("braid_4", "braid_2");
        assertNotNull(mended, "braid_4 now hangs from braid_2");
        assertEquals("braid_4", mended.childBone);
        assertEquals(below.profile, mended.profile, "with the old joint's settings");
        assertEquals(below.name, mended.name, "and its name and origin: generating again finds it to put back");
        assertEquals(below.provenance.source, mended.provenance.source);
        assertTrue(jointOnChild(skeleton, mended).distance(jointBefore) < 1e-5f, "the joint where it was on the child");
        assertTrue(
                jointOnParent(skeleton, mended).distance(jointBefore) < 1e-5f,
                "and the parent's frame at the same place");
        assertFramesAgree(skeleton, mended);
    }

    @Test
    void aBodyDeletedHandsItsChildToWhatItHungFromEvenWhenThatIsNoBoneAboveIt() {
        // a block model's arm hangs from the torso, its sibling under a bare root; the forearm hangs from the arm
        String[] names = {"root", "torso", "upperArm", "lowerArm"};
        int[] parents = {-1, 0, 0, 2};
        Joint[] joints = new Joint[names.length];
        LocalPose bind = new LocalPose(names.length);
        bind.identity();
        for (int i = 0; i < names.length; i++) {
            joints[i] = new Joint(names[i], parents[i]);
        }
        bind.setTranslation(1, 0, 0.75f, 0);
        bind.setTranslation(2, 0.3f, 1.4f, 0);
        Quaternionf down = new Quaternionf().rotateZ((float) Math.toRadians(-70));
        bind.setRotation(2, down.x, down.y, down.z, down.w);
        bind.setTranslation(3, 0, -0.35f, 0);
        Skeleton skeleton = new Skeleton(joints, bind);

        PhysicsAsset asset = new PhysicsAsset();
        for (String bone : List.of("torso", "upperArm", "lowerArm")) {
            PhysicsAssetEdits.addShape(asset, bone, PhysicsShape.Kind.BOX, false);
        }
        asset.constraints.add(joint(skeleton, "upperArm", "torso", new Quaternionf()));
        PhysicsConstraint elbow = joint(
                skeleton,
                "lowerArm",
                "upperArm",
                new Quaternionf().rotateY(0.4f).rotateX(0.3f));
        asset.constraints.add(elbow);
        Vector3f jointBefore = jointOnChild(skeleton, elbow);

        PhysicsAssetEdits.deleteBody(asset, skeleton, "upperArm");

        PhysicsConstraint mended = asset.constraintBetween("lowerArm", "torso");
        assertNotNull(mended, "the forearm hangs from the torso, what its arm hung from, not from nothing");
        assertTrue(jointOnParent(skeleton, mended).distance(jointBefore) < 1e-5f);
        assertFramesAgree(skeleton, mended);
        assertEquals(1, asset.constraints.size());
    }

    @Test
    void aBodyMadeWhereGeneratedBodiesStartNotCollidingCollidesWithNoneThere() {
        PhysicsAsset asset = new PhysicsAsset();
        PhysicsAssetEdits.addShape(asset, "prop", PhysicsShape.Kind.BOX, false);
        CollisionGroup legs = new CollisionGroup();
        legs.name = "Legs";
        legs.bones.add("leg");
        asset.collisionGroups.add(legs);
        PhysicsAssetEdits.addShape(asset, "leg", PhysicsShape.Kind.BOX, false);
        PhysicsAssetEdits.addShape(asset, "neck", PhysicsShape.Kind.CAPSULE, true);

        PhysicsAssetEdits.addShape(asset, "head", PhysicsShape.Kind.CAPSULE, true);

        assertFalse(asset.collides("head", "prop", null), "a body in no group");
        assertFalse(asset.collides("head", "leg", null), "a body in another group");
        assertFalse(asset.collides("head", "neck", null), "a body in the generator's group");
        assertNull(asset.pairRule("head", "neck"), "that one by the group, no rule of its own");
        assertTrue(asset.collides("prop", "leg", null), "the rest as they were");
    }

    /** A joint whose frames meet at the child bone's origin, turned by {@code turn} there. */
    private static PhysicsConstraint joint(Skeleton skeleton, String child, String parent, Quaternionf turn) {
        PhysicsConstraint constraint = new PhysicsConstraint(child, parent);
        Matrix4f childBind = skeleton.bindComponentTransform(skeleton.indexOf(child), new Matrix4f(), new Matrix4f());
        Matrix4f parentBind = skeleton.bindComponentTransform(skeleton.indexOf(parent), new Matrix4f(), new Matrix4f());
        Quaternionf frame = childBind.getNormalizedRotation(new Quaternionf()).mul(turn);
        childBind
                .getNormalizedRotation(constraint.childRotation)
                .conjugate()
                .mul(frame)
                .normalize();
        parentBind
                .getNormalizedRotation(constraint.parentRotation)
                .conjugate()
                .mul(frame)
                .normalize();
        parentBind
                .invertAffine(new Matrix4f())
                .transformPosition(childBind.getTranslation(new Vector3f()), constraint.parentPosition);
        return constraint;
    }

    /** At the bind pose the joint's two frames are one: both turned the same in the model. */
    private static void assertFramesAgree(Skeleton skeleton, PhysicsConstraint constraint) {
        Matrix4f child =
                skeleton.bindComponentTransform(skeleton.indexOf(constraint.childBone), new Matrix4f(), new Matrix4f());
        Matrix4f parent = skeleton.bindComponentTransform(
                skeleton.indexOf(constraint.parentBone), new Matrix4f(), new Matrix4f());
        Quaternionf a = parent.getNormalizedRotation(new Quaternionf()).mul(constraint.parentRotation);
        Quaternionf b = child.getNormalizedRotation(new Quaternionf()).mul(constraint.childRotation);
        assertTrue(Math.abs(a.dot(b)) > 1 - 1e-6f, constraint.name + "'s frames turned apart: " + a + " against " + b);
    }

    @Test
    void bodiesBelowABoneAreItsWholeSubtreesBodies() {
        PhysicsTestModels.Model model = PhysicsTestModels.braid();
        PhysicsAsset asset = braidAsset(model);
        List<String> below = PhysicsAssetEdits.bodies(asset, List.of("braid_3"), model.skeleton(), true).stream()
                .map(body -> body.bone)
                .toList();
        assertEquals(List.of("braid_3", "braid_4", "braid_5"), below);
        assertEquals(
                List.of("braid_3"),
                PhysicsAssetEdits.bodies(asset, List.of("braid_3"), model.skeleton(), false).stream()
                        .map(body -> body.bone)
                        .toList());
        assertEquals("braid_2", PhysicsAssetEdits.bodyAbove(asset, model.skeleton(), "braid_3"));
    }

    @Test
    void addBodiesHangsABodysOwnJointFromTheNewBodyAndLeavesAJointMadeByHand() {
        PhysicsTestModels.Model model = PhysicsTestModels.braid();
        Skeleton skeleton = model.skeleton();
        PhysicsAsset asset = braidAsset(model);
        PhysicsAssetEdits.deleteBody(asset, skeleton, "braid_3");
        assertEquals("braid_2", asset.constraint("braid_4").parentBone, "mended past the gap");
        PhysicsConstraint byHand = ConstraintEdits.make(asset, skeleton, "braid_5", "braid_2");
        assertNotNull(byHand);

        GeneratorSettings settings = new GeneratorSettings();
        settings.minBoneSize = 0.01f;
        PhysicsAsset added =
                PhysicsAssetGenerator.generateBones(asset, skeleton, model.meshes(), settings, List.of("braid_3"));
        assertEquals(
                "braid_3", added.constraint("braid_4").parentBone, "UE's MakeNewBody: the body's own joint ends on it");
        assertEquals("braid_2", added.constraint(byHand.name).parentBone, "the hand-made joint as it was made");
        assertNull(added.constraint(byHand.name).provenance.source);
    }

    @Test
    void collisionTurnedOnOrOffSaysItPairByPairOverGroupsButNotOverAJoint() {
        PhysicsAsset asset = braidAsset(PhysicsTestModels.braid());
        assertFalse(
                asset.collides("braid_1", "braid_3", null),
                "generated bodies start apart: one group, no self collision");

        PhysicsAssetEdits.setCollision(asset, List.of("braid_1", "braid_3", "head"), true, false);
        assertTrue(asset.collides("braid_1", "braid_3", null), "[ : the pair collides over its group");
        assertTrue(asset.collides("braid_3", "head", null));
        assertFalse(asset.collides("braid_1", "head", null), "a joint keeps its two apart whatever the pair says (UE)");
        assertFalse(asset.collides("braid_1", "braid_4", null), "a pair not both selected is as it was");

        PhysicsAssetEdits.setCollision(asset, List.of("braid_3"), true, true);
        for (PhysicsBody body : asset.bodies) {
            boolean joined = asset.constraintBetween("braid_3", body.bone) != null;
            assertEquals(
                    !body.bone.equals("braid_3") && !joined,
                    asset.collides("braid_3", body.bone, null),
                    "Ctrl+[ : braid_3 with " + body.bone);
        }
        PhysicsAssetEdits.setCollision(asset, List.of("braid_3", "head"), false, false);
        assertFalse(asset.collides("braid_3", "head", null), "] : the pair apart again");
        assertEquals(
                1,
                asset.pairRules.stream()
                        .filter(rule -> rule.is("braid_3", "head"))
                        .count(),
                "one rule a pair, the last said");
    }

    @Test
    void aBodyIsInOneCollisionGroupAtMostAndGroupsMergeAndGo() {
        PhysicsAsset asset = new PhysicsAsset();
        for (String bone : List.of("a", "b", "c", "d")) {
            PhysicsAssetEdits.addShape(asset, bone, PhysicsShape.Kind.SPHERE, false);
        }
        CollisionGroup skirt = PhysicsAssetEdits.newGroup(asset, List.of("a", "b"));
        CollisionGroup legs = PhysicsAssetEdits.newGroup(asset, List.of("b", "c", "nobody"));
        assertEquals("Group", skirt.name);
        assertEquals("Group_1", legs.name);
        assertNotEquals(skirt.color, legs.color, "colours taken in turn");
        assertEquals(List.of("a"), skirt.bones, "b moved out: one group at most");
        assertEquals(List.of("b", "c"), legs.bones, "a bone with no body is not taken in");
        assertFalse(asset.collides("b", "c", null), "a new group's members miss each other");
        assertTrue(asset.collides("a", "b", null), "bodies of different groups collide");
        assertTrue(asset.collides("c", "d", null), "and a body in none");

        legs.selfCollide = true;
        assertTrue(asset.collides("b", "c", null));
        PhysicsAssetEdits.moveToGroup(asset, List.of("c"), null);
        assertNull(asset.groupOf("c"), "none takes it out");
        PhysicsAssetEdits.moveToGroup(asset, List.of("d"), skirt.name);
        assertEquals(List.of("a", "d"), skirt.bones);

        PhysicsAssetEdits.mergeGroup(asset, skirt.name, legs.name);
        assertEquals(List.of("b", "a", "d"), legs.bones);
        assertNull(PhysicsAssetEdits.group(asset, "Group"), "the merged group is gone");
        PhysicsAssetEdits.deleteGroup(asset, legs.name);
        assertTrue(asset.collisionGroups.isEmpty());
        assertNull(asset.groupOf("a"), "its bodies in none after");
    }

    private static Vector3f jointOnChild(Skeleton skeleton, PhysicsConstraint constraint) {
        Matrix4f bind =
                skeleton.bindComponentTransform(skeleton.indexOf(constraint.childBone), new Matrix4f(), new Matrix4f());
        return bind.transformPosition(new Vector3f(constraint.childPosition));
    }

    private static Vector3f jointOnParent(Skeleton skeleton, PhysicsConstraint constraint) {
        Matrix4f bind = skeleton.bindComponentTransform(
                skeleton.indexOf(constraint.parentBone), new Matrix4f(), new Matrix4f());
        return bind.transformPosition(new Vector3f(constraint.parentPosition));
    }
}
