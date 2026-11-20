package com.lowdragmc.entitystudio.core.physics.gen;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.physics.AngularDriveMode;
import com.lowdragmc.entitystudio.core.physics.CollisionGroup;
import com.lowdragmc.entitystudio.core.physics.ConstraintEdits;
import com.lowdragmc.entitystudio.core.physics.DriveSettings;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsAssetEdits;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsChain;
import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.core.physics.PhysicsType;
import com.lowdragmc.entitystudio.core.physics.Provenance;
import com.lowdragmc.entitystudio.test.gametest.PhysicsTestModels;
import java.util.BitSet;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Chains (doc 56 §17.14): a body a bone below the root, each joined to the one above; the settings shaped along it;
 * made again over hand edits; what leaves it going unless edited; its own group and pair rules; taken out whole.
 */
class ChainGeneratorTest {

    private final PhysicsTestModels.Model model = PhysicsTestModels.braid();
    private final ChainGenerator.Fits fits = new ChainGenerator.Fits(model.skeleton(), model.meshes());

    /**
     * The head with a body of its own around the head alone (fitted with the braid in, it would wrap the braid), and a chain
     * from the braid's top.
     */
    private PhysicsAsset headAndChain(PhysicsChain chain) {
        PhysicsAsset asset = head();
        listed(asset, chain, "braid_1");
        ChainGenerator.make(asset, chain, fits);
        return asset;
    }

    private PhysicsAsset head() {
        GeneratorSettings headOnly = new GeneratorSettings();
        headOnly.includeChildBones = false;
        PhysicsAsset asset = PhysicsAssetGenerator.generateBones(
                new PhysicsAsset(), model.skeleton(), model.meshes(), headOnly, List.of("head"));
        assertNotNull(asset.body("head"));
        return asset;
    }

    /** In the asset's list, from {@code root}, not made yet. */
    private static PhysicsChain listed(PhysicsAsset asset, PhysicsChain chain, String root) {
        chain.id = ChainGenerator.newId(asset);
        chain.name = "Braid";
        chain.roots.add(root);
        asset.chains.add(chain);
        return chain;
    }

    private static RichCurve line(float from, float to) {
        RichCurve curve = new RichCurve();
        curve.addKey(0, from);
        curve.addKey(1, to);
        return curve;
    }

    @Test
    void aBodyOnEveryBoneBelowTheRootSimulatedAndEachJoinedToTheOneAbove() {
        PhysicsAsset asset = headAndChain(new PhysicsChain());
        String source = Provenance.chain(asset.chains.getFirst().id);
        for (int i = 1; i <= 5; i++) {
            PhysicsBody body = asset.body("braid_" + i);
            assertNotNull(body, "braid_" + i);
            assertEquals(source, body.provenance.source);
            assertEquals(PhysicsType.SIMULATED, body.physicsType);
            assertTrue(body.overrideMass);
            assertFalse(body.shapes.isEmpty());
            PhysicsConstraint joint = asset.constraint("braid_" + i);
            assertNotNull(joint);
            assertEquals(i == 1 ? "head" : "braid_" + (i - 1), joint.parentBone, "the root hangs off the head");
            assertEquals(source, joint.provenance.source);
            assertTrue(joint.profile.disableCollision);
        }
        assertEquals(6, asset.bodies.size());
        assertEquals(PhysicsType.DEFAULT, asset.body("head").physicsType, "what it hangs off is not its");
    }

    @Test
    void eachSettingIsItsValueTimesItsCurveAtWhereTheBoneIsAlongTheChain() {
        PhysicsChain chain = new PhysicsChain();
        chain.swing = 40;
        chain.swingAlong = line(0.5f, 1);
        chain.mass = 0.1f;
        chain.massAlong = line(1, 0.2f);
        chain.limitShape = PhysicsChain.LimitShape.HINGE;
        chain.twist = 0;
        chain.stiffness = 6;
        chain.stiffnessDamping = 0.7f;
        PhysicsAsset asset = headAndChain(chain);

        assertEquals(20, asset.constraint("braid_1").profile.swing1Limit, 1e-4f, "the root: 40 × 0.5");
        assertEquals(30, asset.constraint("braid_3").profile.swing1Limit, 1e-4f, "half way down");
        assertEquals(40, asset.constraint("braid_5").profile.swing1Limit, 1e-4f, "the tip: 40 × 1");
        assertEquals(0.1f, asset.body("braid_1").massKg, 1e-5f);
        assertEquals(0.02f, asset.body("braid_5").massKg, 1e-5f);
        PhysicsConstraint middle = asset.constraint("braid_3");
        assertEquals(JointMotion.LIMITED, middle.profile.swing1Motion);
        assertEquals(JointMotion.LOCKED, middle.profile.swing2Motion, "a hinge bends one way");
        assertEquals(JointMotion.LOCKED, middle.profile.twistMotion, "no twist");
        // a SLERP drive drives nothing while an angle is locked: the stiffness goes to the twist and swing drives
        assertEquals(AngularDriveMode.TWIST_AND_SWING, middle.profile.angularDriveMode);
        assertFalse(middle.profile.slerpDrive.isOn());
        for (DriveSettings drive : List.of(middle.profile.twistDrive, middle.profile.swingDrive)) {
            assertTrue(drive.positionDrive && drive.velocityDrive);
            assertEquals(6, drive.spring.frequency, 1e-5f);
            assertEquals(0.7f, drive.spring.dampingRatio, 1e-5f);
        }
    }

    @Test
    void withNoAngleLockedItsStiffnessIsOneSlerpDrive() {
        PhysicsChain chain = new PhysicsChain();
        chain.stiffness = 3;
        PhysicsAsset asset = headAndChain(chain);

        PhysicsConstraint middle = asset.constraint("braid_3");
        assertEquals(AngularDriveMode.SLERP, middle.profile.angularDriveMode);
        assertTrue(middle.profile.slerpDrive.positionDrive && middle.profile.slerpDrive.velocityDrive);
        assertEquals(3, middle.profile.slerpDrive.spring.frequency, 1e-5f);
        assertFalse(middle.profile.twistDrive.isOn() || middle.profile.swingDrive.isOn());
    }

    @Test
    void madeAgainItKeepsAJointsProjectionAndCollisionAndABodysGroupSetByHand() {
        PhysicsChain chain = new PhysicsChain();
        PhysicsAsset asset = headAndChain(chain);
        PhysicsConstraint joint = asset.constraint("braid_2");
        assertEquals(1, joint.profile.projectionAngularAlpha, 1e-6f, "a chain's joint is put back on its limits");
        joint.profile.projectionAngularAlpha = 0.25f;
        joint.profile.disableCollision = false;
        PhysicsAssetEdits.moveToGroup(asset, List.of("braid_4"), PhysicsAssetEdits.newGroup(asset, List.of()).name);
        asset.body("braid_4").provenance.override(Provenance.GROUP);
        String own = asset.groupOf("braid_4").name;

        chain.swing = 50;
        ChainGenerator.make(asset, chain, fits);
        assertEquals(0.25f, asset.constraint("braid_2").profile.projectionAngularAlpha, 1e-6f);
        assertFalse(asset.constraint("braid_2").profile.disableCollision);
        assertEquals(own, asset.groupOf("braid_4").name, "the group it was put in by hand");
        assertEquals(chain.group, asset.groupOf("braid_3").name, "the rest stay in the chain's");
    }

    @Test
    void madeAgainItLeavesWhatWasEditedByHandAndGivesItBackWhenReverted() {
        PhysicsChain chain = new PhysicsChain();
        PhysicsAsset asset = headAndChain(chain);
        PhysicsBody third = asset.body("braid_3");
        PhysicsBody before = third.copy();
        third.massKg = 1.5f;
        PhysicsAssetEdits.bodyEdited(third, before);
        PhysicsConstraint joint = asset.constraint("braid_2");
        PhysicsConstraint jointBefore = joint.copy();
        joint.profile.swing1Limit = 5;
        ConstraintEdits.edited(joint, jointBefore);
        assertTrue(third.provenance.isOverridden(Provenance.MASS));
        assertTrue(joint.provenance.isOverridden(Provenance.SWING1));

        chain.mass = 0.3f;
        chain.swing = 50;
        ChainGenerator.make(asset, chain, fits);
        assertEquals(1.5f, asset.body("braid_3").massKg, 1e-5f, "the hand's mass stays");
        assertEquals(0.3f, asset.body("braid_4").massKg, 1e-5f, "the rest take the chain's");
        assertEquals(5, asset.constraint("braid_2").profile.swing1Limit, 1e-5f, "the hand's angle stays");
        assertEquals(50, asset.constraint("braid_3").profile.swing1Limit, 1e-5f);

        asset.body("braid_3").provenance.revert(Provenance.MASS);
        ChainGenerator.make(asset, chain, fits);
        assertEquals(0.3f, asset.body("braid_3").massKg, 1e-5f, "given back, it is the chain's again");
    }

    @Test
    void itsGravityScaleIsItsBodiesButOneSetByHandStays() {
        PhysicsChain chain = new PhysicsChain();
        chain.gravityScale = 0.25f;
        PhysicsAsset asset = headAndChain(chain);
        assertEquals(0.25f, asset.body("braid_1").gravityScale, 1e-6f);
        PhysicsBody tip = asset.body("braid_5");
        PhysicsBody before = tip.copy();
        tip.gravityScale = 2;
        PhysicsAssetEdits.bodyEdited(tip, before);
        assertTrue(tip.provenance.isOverridden(Provenance.GRAVITY));

        chain.gravityScale = 0.5f;
        ChainGenerator.make(asset, chain, fits);
        assertEquals(0.5f, asset.body("braid_3").gravityScale, 1e-6f, "the chain's again");
        assertEquals(2, asset.body("braid_5").gravityScale, 1e-6f, "the hand's stays");
        asset.body("braid_5").provenance.revert(Provenance.GRAVITY);
        ChainGenerator.make(asset, chain, fits);
        assertEquals(0.5f, asset.body("braid_5").gravityScale, 1e-6f, "given back");
    }

    @Test
    void bonesLeftOutLoseTheirBodiesButOneEditedByHandStaysAsTheAuthors() {
        PhysicsChain chain = new PhysicsChain();
        PhysicsAsset asset = headAndChain(chain);
        PhysicsBody tip = asset.body("braid_5");
        PhysicsBody before = tip.copy();
        tip.linearDamping = 3;
        PhysicsAssetEdits.bodyEdited(tip, before);

        chain.excluded.add("braid_4");
        ChainGenerator.make(asset, chain, fits);
        assertNull(asset.body("braid_4"), "left out with what is below it");
        assertNull(asset.constraint("braid_4"));
        PhysicsBody kept = asset.body("braid_5");
        assertNotNull(kept, "edited by hand: kept");
        assertNull(kept.provenance.source, "now the author's, not the chain's");
        assertEquals(3, kept.linearDamping);
        assertNotNull(asset.body("braid_3"));
    }

    @Test
    void aBodyKeptForItsHandEditsKeepsWhatHoldsItOn() {
        PhysicsChain chain = new PhysicsChain();
        PhysicsAsset asset = headAndChain(chain);
        PhysicsBody tip = asset.body("braid_5");
        PhysicsBody before = tip.copy();
        tip.linearDamping = 3;
        PhysicsAssetEdits.bodyEdited(tip, before);

        chain.excluded.add("braid_4");
        ChainGenerator.make(asset, chain, fits);
        PhysicsConstraint held = null;
        for (PhysicsConstraint constraint : asset.constraints) {
            if (constraint.childBone.equals("braid_5")) {
                held = constraint;
            }
        }
        assertNotNull(held, "still joined: the joint moved up when the link it hung from went");
        assertNotNull(asset.body(held.parentBone), "to a body there is: " + held.parentBone);
        assertNull(held.provenance.source, "the author's now, like its body");
    }

    @Test
    void aSecondChainOverTheSameBonesLeavesTheFirstOneItsBodies() {
        PhysicsChain first = new PhysicsChain();
        PhysicsAsset asset = headAndChain(first);
        PhysicsChain second = new PhysicsChain();
        second.id = ChainGenerator.newId(asset);
        second.name = "Lower";
        second.roots.add("braid_3");
        asset.chains.add(second);
        ChainGenerator.make(asset, second, fits);
        ChainGenerator.make(asset, first, fits);
        String source = Provenance.chain(first.id);
        for (int i = 1; i <= 5; i++) {
            assertEquals(source, asset.body("braid_" + i).provenance.source, "braid_" + i + " stays the first chain's");
            assertEquals(source, asset.constraint("braid_" + i).provenance.source);
        }
    }

    @Test
    void aPairTheAuthorTurnedToCollideStaysSoWhenTheChainIsMadeAgain() {
        PhysicsChain chain = new PhysicsChain();
        chain.collidesWithOthers = false;
        PhysicsAsset asset = headAndChain(chain);
        assertFalse(asset.collides("braid_5", "head", null));
        asset.setPairRule("braid_5", "head", true);
        chain.swing = 50;
        ChainGenerator.make(asset, chain, fits);
        assertTrue(asset.collides("braid_5", "head", null), "the author's rule");
        assertFalse(asset.collides("braid_4", "head", null), "the chain's own, written again");
        assertFalse(chain.rules.contains("braid_5|head"), "not the chain's to take back any more");
    }

    @Test
    void regeneratingAChainsBodyRefitsItAsTheAuthorsShapesAndKeepsItTheChains() {
        PhysicsChain chain = new PhysicsChain();
        chain.thickness = 2;
        PhysicsAsset asset = headAndChain(chain);
        PhysicsAsset regenerated = PhysicsAssetGenerator.generateBones(
                asset, model.skeleton(), model.meshes(), new GeneratorSettings(), List.of("braid_3"));
        PhysicsBody third = regenerated.body("braid_3");
        assertEquals(Provenance.chain(chain.id), third.provenance.source);
        assertTrue(third.provenance.isOverridden(Provenance.SHAPES), "the refit is the author's: the chain leaves it");
        List<PhysicsShape> refit = List.copyOf(third.shapes);
        ChainGenerator.make(regenerated, regenerated.chains.getFirst(), fits);
        assertEquals(refit, regenerated.body("braid_3").shapes);
    }

    @Test
    void itsBodiesKeepToTheGroupChainsShareAndApartFromOthersWhereTheyTouchAsModelledOrWhenItSaysSo() {
        PhysicsChain chain = new PhysicsChain();
        PhysicsAsset asset = headAndChain(chain);
        CollisionGroup group = PhysicsAssetEdits.group(asset, chain.group);
        assertNotNull(group);
        assertEquals(PhysicsChain.DEFAULT_GROUP, group.name, "the group chains share");
        assertEquals(List.of("braid_1", "braid_2", "braid_3", "braid_4", "braid_5"), group.bones);
        assertFalse(asset.collides("braid_2", "braid_4", null), "its own bodies pass through each other");
        assertFalse(asset.collides("braid_1", "head", null), "joined");
        // the braid's top touches the back of the head as modelled; the lower links hang clear of it
        assertTrue(
                asset.collides("braid_5", "head", null),
                "the tip and the head: " + asset.pairRules + " " + chain.rules);

        chain.collidesWithOthers = false;
        ChainGenerator.make(asset, chain, fits);
        assertFalse(asset.collides("braid_5", "head", null), "told to keep apart");
        chain.collidesWithOthers = true;
        ChainGenerator.make(asset, chain, fits);
        assertTrue(asset.collides("braid_5", "head", null), "its rules taken back");
    }

    @Test
    void chainsInOneGroupPassThroughEachOtherAndOneInAGroupOfItsOwnMeetsThem() {
        PhysicsChain upper = new PhysicsChain();
        PhysicsAsset asset = headAndChain(upper);
        upper.excluded.add("braid_4");
        ChainGenerator.make(asset, upper, fits);
        PhysicsChain lower = new PhysicsChain();
        lower.id = ChainGenerator.newId(asset);
        lower.name = "Tip";
        lower.roots.add("braid_4");
        asset.chains.add(lower);
        ChainGenerator.make(asset, lower, fits);
        assertFalse(asset.collides("braid_2", "braid_5", null), "both in the group chains share");

        lower.group = "Tips";
        ChainGenerator.make(asset, lower, fits);
        assertTrue(asset.collides("braid_2", "braid_5", null), "a group of its own: it meets the other chain");
        assertEquals(List.of("braid_4", "braid_5"), PhysicsAssetEdits.group(asset, "Tips").bones);
        assertFalse(
                PhysicsAssetEdits.group(asset, PhysicsChain.DEFAULT_GROUP).bones.contains("braid_5"));
    }

    @Test
    void theBodyItHangsOffIsFittedAgainWithoutIt() {
        // the head fitted around the braid too, as generating with child bones does before the braid has bodies
        PhysicsAsset asset = PhysicsAssetGenerator.generateBones(
                new PhysicsAsset(), model.skeleton(), model.meshes(), new GeneratorSettings(), List.of("head"));
        float swallowing = asset.body("head").shapes.getFirst().volume();
        listed(asset, new PhysicsChain(), "braid_1");
        ChainGenerator.makeAll(asset, fits);
        assertTrue(asset.body("head").shapes.getFirst().volume() < swallowing, "the head no longer wraps the braid");
        assertTrue(asset.collides("braid_5", "head", null), "so the braid's tip meets it");
    }

    @Test
    void madeTogetherTheirRulesAreWrittenAgainstTheBodiesTheyHangOffFittedAgain() {
        PhysicsTestModels.Model model = PhysicsTestModels.braidAndCape();
        ChainGenerator.Fits fits = new ChainGenerator.Fits(model.skeleton(), model.meshes());
        // generated before any chain: the torso fitted around the cape too
        PhysicsAsset asset = PhysicsAssetGenerator.generateBones(
                new PhysicsAsset(), model.skeleton(), model.meshes(), new GeneratorSettings(), List.of("body", "head"));
        PhysicsChain braid = listed(asset, new PhysicsChain(), "braid_1");
        ChainGenerator.makeAll(asset, fits);
        assertFalse(
                asset.collides("braid_3", "body", null),
                "the torso around the cape reaches back to the braid: " + braid.rules);

        // made first, the braid would write its rules before the cape's chain fits the torso again
        listed(asset, new PhysicsChain(), "cape_1");
        ChainGenerator.makeAll(asset, fits);
        assertTrue(
                asset.collides("braid_3", "body", null),
                "the torso around itself alone is clear of the braid: " + braid.rules);
    }

    @Test
    void aChainIsFittedAroundNoneOfAnotherChainsBonesThoughThatOneIsNotMadeYet() {
        List<PhysicsShape> inOne = headAndChain(new PhysicsChain()).body("braid_3").shapes;
        PhysicsAsset asset = head();
        listed(asset, new PhysicsChain(), "braid_4");
        PhysicsChain upper = listed(asset, new PhysicsChain(), "braid_1");
        upper.excluded.add("braid_4");
        ChainGenerator.make(asset, upper, fits);
        assertEquals(inOne, asset.body("braid_3").shapes, "its last link around its own bone, as in one chain");
    }

    @Test
    void madeTogetherEachChainIsMadeAfterTheOneItHangsInside() {
        PhysicsAsset asset = head();
        // listed first: made first, the tip would hang off the head, the body above it then
        PhysicsChain tip = listed(asset, new PhysicsChain(), "braid_4");
        PhysicsChain upper = listed(asset, new PhysicsChain(), "braid_1");
        upper.excluded.add("braid_4");
        assertEquals(List.of(upper, tip), ChainGenerator.hangingOrder(asset, model.skeleton()));

        ChainGenerator.makeAll(asset, fits);
        assertEquals(
                "braid_3", asset.constraint("braid_4").parentBone, "the tip hangs off the upper chain's last link");
        assertEquals(Provenance.chain(tip.id), asset.body("braid_5").provenance.source);
        assertEquals(Provenance.chain(upper.id), asset.body("braid_3").provenance.source);
    }

    @Test
    void renamedItKeepsItsBodiesAndItsGroup() {
        PhysicsChain chain = new PhysicsChain();
        PhysicsAsset asset = headAndChain(chain);
        chain.name = "Ponytail";
        ChainGenerator.make(asset, chain, fits);
        assertEquals(6, asset.bodies.size());
        assertNotNull(PhysicsAssetEdits.group(asset, PhysicsChain.DEFAULT_GROUP));
    }

    @Test
    void takenOutItTakesEverythingItMade() {
        PhysicsChain chain = new PhysicsChain();
        chain.collidesWithOthers = false;
        PhysicsAsset asset = headAndChain(chain);
        ChainGenerator.remove(asset, chain, model.skeleton());
        assertEquals(1, asset.bodies.size(), "the head alone");
        assertTrue(asset.constraints.isEmpty());
        assertTrue(asset.pairRules.isEmpty());
        assertNull(PhysicsAssetEdits.group(asset, PhysicsChain.DEFAULT_GROUP), "its group, empty, with it");
        assertTrue(asset.chains.isEmpty());
    }

    @Test
    void whereABoneIsAlongTheChain() {
        var skeleton = model.skeleton();
        PhysicsChain chain = new PhysicsChain();
        chain.roots.add("braid_2");
        List<Integer> joints = ChainGenerator.joints(chain, skeleton);
        assertEquals(4, joints.size(), "braid_2 to braid_5");
        BitSet links = new BitSet();
        joints.forEach(links::set);
        var along = ChainGenerator.along(skeleton, joints, links);
        assertEquals(0, along.get(skeleton.indexOf("braid_2")), 1e-6f);
        assertEquals(1 / 3f, along.get(skeleton.indexOf("braid_3")), 1e-6f);
        assertEquals(1, along.get(skeleton.indexOf("braid_5")), 1e-6f);

        // a bone with no body is no link: the last body is the tip, one past a gap counts on
        links.clear(skeleton.indexOf("braid_5"));
        links.clear(skeleton.indexOf("braid_3"));
        along = ChainGenerator.along(skeleton, joints, links);
        assertEquals(0, along.get(skeleton.indexOf("braid_2")), 1e-6f);
        assertEquals(1, along.get(skeleton.indexOf("braid_4")), 1e-6f, "braid_4 is the tip now");
    }
}
