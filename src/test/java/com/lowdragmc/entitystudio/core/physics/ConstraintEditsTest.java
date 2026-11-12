package com.lowdragmc.entitystudio.core.physics;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.physics.gen.GeneratorSettings;
import com.lowdragmc.entitystudio.core.physics.gen.PhysicsAssetGenerator;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.test.gametest.PhysicsTestModels;
import java.util.Set;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** <b>The editor's constraint commands</b> (doc 56 §17.12, 2c-2): UE's Ctrl+Y, Snap, Reset, Q, 1 / 2 / 3, 4 and presets. */
class ConstraintEditsTest {

    private static PhysicsTestModels.Model braid() {
        return PhysicsTestModels.braid();
    }

    private static GeneratorSettings settings() {
        GeneratorSettings settings = new GeneratorSettings();
        settings.minBoneSize = 0.01f;
        return settings;
    }

    private static PhysicsAsset braidAsset(PhysicsTestModels.Model model) {
        return PhysicsAssetGenerator.generate(model.skeleton(), model.meshes(), settings());
    }

    private static void assertAtRest(PhysicsConstraint constraint, Skeleton skeleton) {
        assertEquals(0, ConstraintEdits.restGap(constraint, skeleton), 1e-5f, constraint.name + "'s frames apart");
        Quaternionf turn = ConstraintEdits.restTurn(constraint, skeleton);
        assertTrue(Math.abs(turn.w) > 1 - 1e-5f, constraint.name + "'s frames turned apart: " + turn);
    }

    @Test
    void aJointMadeByHandIsNamedAsUeNamesThemSnappedToTheChildBoneAndKeepsThePairApart() {
        PhysicsTestModels.Model model = braid();
        Skeleton skeleton = model.skeleton();
        PhysicsAsset asset = braidAsset(model);
        // generated bodies start apart: made to collide, so the joint is what parts them
        asset.setPairRule("braid_5", "head", true);
        assertTrue(asset.collides("braid_5", "head", null), "they collide before");

        PhysicsConstraint first = ConstraintEdits.make(asset, skeleton, "braid_5", "head");
        PhysicsConstraint second = ConstraintEdits.make(asset, skeleton, "braid_4", "head");
        assertNotNull(first);
        assertNotNull(second);
        assertEquals("UserConstraint", first.name);
        assertEquals("UserConstraint_0", second.name, "UE's MakeUniqueNewConstraintName");
        assertEquals(new Vector3f(), first.childPosition, "at the child bone's origin");
        assertEquals(new Quaternionf(), first.childRotation, "the child bone's axes");
        assertAtRest(first, skeleton);
        assertFalse(
                asset.collides("braid_5", "head", null), "the joined pair collides no more (UE's InitConstraintSetup)");
        assertNull(ConstraintEdits.make(asset, skeleton, "head", "head"), "a body cannot hang from itself");
    }

    @Test
    void eachSnapPutsBackItsOwnPartAndAllOfThemPutTheJointAtRest() {
        PhysicsTestModels.Model model = braid();
        Skeleton skeleton = model.skeleton();
        PhysicsConstraint joint = braidAsset(model).constraint("braid_3");
        assertNotNull(joint);
        joint.childPosition.set(0.1f, 0.2f, 0.3f);
        joint.childRotation.rotationAxis(0.7f, 0, 0, 1);
        joint.parentPosition.add(0.05f, 0, 0);
        joint.parentRotation.rotateY(0.4f);
        Vector3f parentWas = new Vector3f(joint.parentPosition);
        Quaternionf childTurnWas = new Quaternionf(joint.childRotation);

        ConstraintEdits.snap(joint, skeleton, Set.of(ConstraintEdits.Snap.CHILD_POSITION));
        assertEquals(new Vector3f(), joint.childPosition);
        assertEquals(childTurnWas, joint.childRotation, "the other parts as they were");
        assertEquals(parentWas, joint.parentPosition);

        ConstraintEdits.snap(joint, skeleton, ConstraintEdits.SNAP_ALL);
        assertEquals(new Quaternionf(), joint.childRotation);
        assertAtRest(joint, skeleton);
    }

    @Test
    void resetPutsTheChildFrameOnTheParentFrameAndLeavesTheParentFrame() {
        PhysicsTestModels.Model model = braid();
        Skeleton skeleton = model.skeleton();
        PhysicsConstraint joint = braidAsset(model).constraint("braid_2");
        assertNotNull(joint);
        joint.childPosition.set(0, -0.1f, 0.05f);
        joint.childRotation.rotationAxis(1.1f, 1, 0, 0);
        Vector3f parentAt = new Vector3f(joint.parentPosition);
        Quaternionf parentTurn = new Quaternionf(joint.parentRotation);

        ConstraintEdits.reset(joint, skeleton);

        assertAtRest(joint, skeleton);
        assertEquals(parentAt, joint.parentPosition);
        assertEquals(parentTurn, joint.parentRotation);
    }

    @Test
    void turningTheAxesRoundKeepsTheJointsAnglesMovesXToYAndThreeTurnsComeBack() {
        PhysicsTestModels.Model model = braid();
        Skeleton skeleton = model.skeleton();
        PhysicsConstraint joint = braidAsset(model).constraint("braid_4");
        assertNotNull(joint);
        joint.childRotation.mul(new Quaternionf().rotationAxis(0.3f, 0, 1, 0));
        Quaternionf turnWas = ConstraintEdits.restTurn(joint, skeleton);
        Quaternionf parentWas = new Quaternionf(joint.parentRotation);
        Quaternionf childWas = new Quaternionf(joint.childRotation);

        ConstraintEdits.cycleOrientation(joint, skeleton);

        assertTrue(
                Math.abs(ConstraintEdits.restTurn(joint, skeleton).dot(turnWas)) > 1 - 1e-5f,
                "the angles as they were");
        Vector3f newX = joint.parentRotation.transform(new Vector3f(1, 0, 0));
        Vector3f oldY = parentWas.transform(new Vector3f(0, 1, 0));
        assertTrue(newX.distance(oldY) < 1e-5f, "x where y was: " + newX + " against " + oldY);
        ConstraintEdits.cycleOrientation(joint, skeleton);
        ConstraintEdits.cycleOrientation(joint, skeleton);
        assertTrue(Math.abs(joint.parentRotation.dot(parentWas)) > 1 - 1e-5f, "three turns: the parent frame back");
        assertTrue(Math.abs(joint.childRotation.dot(childWas)) > 1 - 1e-5f, "and the child's");
    }

    @Test
    void theLockKeysAndTheOneAtATimeKeyGoAsUesDo() {
        ConstraintProfile p = new ConstraintProfile();
        assertEquals(JointMotion.FREE, p.swing1Motion);
        ConstraintEdits.toggleLock(p, ConstraintEdits.Angle.SWING1);
        assertEquals(JointMotion.LIMITED, p.swing1Motion, "free becomes limited");
        ConstraintEdits.toggleLock(p, ConstraintEdits.Angle.SWING1);
        assertEquals(JointMotion.LOCKED, p.swing1Motion);
        ConstraintEdits.toggleLock(p, ConstraintEdits.Angle.SWING1);
        assertEquals(JointMotion.LIMITED, p.swing1Motion);

        ConstraintProfile q = new ConstraintProfile();
        JointMotion[][] expected = {
            {JointMotion.LIMITED, JointMotion.LOCKED, JointMotion.LOCKED},
            {JointMotion.LOCKED, JointMotion.LIMITED, JointMotion.LOCKED},
            {JointMotion.LOCKED, JointMotion.LOCKED, JointMotion.LIMITED},
            {JointMotion.LIMITED, JointMotion.LOCKED, JointMotion.LOCKED}
        };
        for (JointMotion[] press : expected) {
            ConstraintEdits.cycleActive(q);
            assertArrayEquals(press, new JointMotion[] {q.swing1Motion, q.swing2Motion, q.twistMotion});
        }
    }

    @Test
    void presetsSetUesMotionsAndLimitsAndReadBackAsThemselves() {
        for (ConstraintEdits.Preset preset : ConstraintEdits.Preset.values()) {
            ConstraintProfile p = new ConstraintProfile();
            ConstraintEdits.apply(p, preset);
            assertEquals(preset, ConstraintEdits.presetOf(p), preset.name());
        }
        ConstraintProfile hinge = new ConstraintProfile();
        ConstraintEdits.apply(hinge, ConstraintEdits.Preset.HINGE);
        assertEquals(JointMotion.FREE, hinge.twistMotion, "UE's hinge turns freely");
        assertEquals(45, hinge.upperTwistLimit);
        ConstraintProfile skeletal = new ConstraintProfile();
        ConstraintEdits.apply(skeletal, ConstraintEdits.Preset.SKELETAL);
        assertEquals(15, skeletal.upperTwistLimit, "UE's skeletal twist is 15, not the generator's 45");
        assertEquals(-15, skeletal.lowerTwistLimit);
        assertEquals(45, skeletal.swing2Limit);
    }

    @Test
    void pastedSettingsLeaveWhereTheJointIsWhatItJoinsAndItsOtherProfiles() {
        PhysicsTestModels.Model model = braid();
        PhysicsAsset asset = braidAsset(model);
        PhysicsConstraint from = asset.constraint("braid_2"), to = asset.constraint("braid_4");
        assertNotNull(from);
        assertNotNull(to);
        from.profile.swing1Limit = 12;
        from.profile.parentDominates = true;
        ConstraintProfile ragdoll = to.profile.copy();
        ragdoll.swing1Limit = 70;
        to.profiles.put("Ragdoll", ragdoll);
        PhysicsConstraint toWas = to.copy();

        ConstraintEdits.copySettings(from.profile, to.profile);

        assertEquals(from.profile, to.profile);
        assertEquals(toWas.profiles, to.profiles, "UE writes the slot being edited, no other");
        assertEquals(toWas.childBone, to.childBone);
        assertEquals(toWas.parentBone, to.parentBone);
        assertEquals(toWas.parentPosition, to.parentPosition, "UE keeps the target's frames");
        assertEquals(toWas.childRotation, to.childRotation);
    }

    @Test
    void whatIsEditedByHandOnAGeneratedJointIsMarkedTheAuthorsAndGeneratingAgainLeavesIt() {
        PhysicsTestModels.Model model = braid();
        PhysicsAsset asset = braidAsset(model);
        PhysicsConstraint joint = asset.constraint("braid_3");
        assertNotNull(joint);
        assertTrue(
                joint.provenance.isGenerated() && joint.provenance.overrides().isEmpty());

        PhysicsConstraint before = joint.copy();
        joint.profile.upperTwistLimit = 140;
        ConstraintEdits.edited(joint, before);
        assertEquals(Set.of(Provenance.TWIST), joint.provenance.overrides(), "only the angle that moved");
        before = joint.copy();
        ConstraintEdits.cycleOrientation(joint, model.skeleton());
        ConstraintEdits.edited(joint, before);
        assertTrue(joint.provenance.isOverridden(Provenance.FRAMES));

        PhysicsAsset again = PhysicsAssetGenerator.regenerate(asset, model.skeleton(), model.meshes(), settings());
        PhysicsConstraint kept = again.constraint("braid_3");
        assertNotNull(kept);
        assertEquals(140, kept.profile.upperTwistLimit, "the hand-set twist kept");
        assertEquals(joint.childRotation, kept.childRotation, "the hand-turned frames kept");

        PhysicsConstraint user = new PhysicsConstraint("braid_5", "head");
        before = user.copy();
        user.profile.swing1Limit = 3;
        ConstraintEdits.edited(user, before);
        assertTrue(user.provenance.overrides().isEmpty(), "a joint made by hand is the author's whole");
    }

    @Test
    void aGeneratedJointRenamedByHandIsStillTheOneGeneratingAgainMakesNotDroppedForIt() {
        PhysicsTestModels.Model model = braid();
        PhysicsAsset asset = braidAsset(model);
        PhysicsConstraint joint = asset.constraint("braid_3");
        assertNotNull(joint);
        joint.name = "Plait";

        PhysicsAsset again = PhysicsAssetGenerator.regenerate(asset, model.skeleton(), model.meshes(), settings());
        assertNotNull(again.constraint("Plait"), "kept under its new name");
        assertNull(again.constraint("braid_3"), "not made a second time beside it");
        assertNotNull(again.constraintBetween("braid_3", "braid_2"));
        assertEquals(asset.constraints.size(), again.constraints.size());
    }
}
