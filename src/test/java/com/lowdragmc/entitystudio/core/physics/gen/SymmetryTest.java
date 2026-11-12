package com.lowdragmc.entitystudio.core.physics.gen;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.physics.Mirror;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsAssetEdits;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsChain;
import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.core.physics.Provenance;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.test.gametest.PhysicsTestModels;
import java.util.List;
import java.util.Set;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

/**
 * <b>Symmetry</b> (doc 56 §17.14, 2e-3): a change on one side made on the other in the same step, part by part; what both
 * sides had changed left as it is; a drag's frames never taken back; chains made over as chains; UE's Mirror.
 */
class SymmetryTest {

    private final PhysicsTestModels.Model model = PhysicsTestModels.blockHumanoid();
    private final Skeleton skeleton = model.skeleton();
    private final Mirror.Opposites opposites = Mirror.Opposites.of(skeleton);
    private final ChainGenerator.Fits fits = new ChainGenerator.Fits(skeleton, model.meshes());

    private PhysicsAsset generated() {
        return PhysicsAssetGenerator.generate(skeleton, model.meshes(), new GeneratorSettings());
    }

    /** The change, and the other side following it in the same step, as the editor does with symmetry on. */
    private void edit(PhysicsAsset asset, Runnable change) {
        PhysicsAsset before = asset.copy();
        change.run();
        Symmetry.follow(before, asset, opposites, new Symmetry.Written(), fits);
    }

    private Matrix4f modelFrom(String bone) {
        return skeleton.bindComponentTransform(skeleton.indexOf(bone), new Matrix4f(), new Matrix4f());
    }

    @Test
    void aMassTypedOnOneSideIsTheOthersAndItsShapesStayItsOwn() {
        PhysicsAsset asset = generated();
        asset.body("rightArm").shapes.getFirst().center.y += 0.01f;
        PhysicsShape own = asset.body("rightArm").shapes.getFirst().copy();
        edit(asset, () -> asset.body("leftArm").massKg = 7);
        assertEquals(7, asset.body("rightArm").massKg);
        assertEquals(own, asset.body("rightArm").shapes.getFirst(), "only the mass changed: its shapes are its own");
    }

    @Test
    void aShapeResizedOnOneSideIsMadeOverOnTheOther() {
        PhysicsAsset asset = generated();
        edit(asset, () -> {
            PhysicsShape shape = asset.body("leftArm").shapes.getFirst();
            shape.halfExtents.mul(1.5f);
            shape.radius *= 1.5f;
            shape.center.x += 0.02f;
            // as the editor's every shape edit marks it: the author's, not the generator's
            PhysicsAssetEdits.shapesEdited(asset.body("leftArm"));
        });
        PhysicsShape left = asset.body("leftArm").shapes.getFirst();
        assertEquals(
                Mirror.across(left, modelFrom("leftArm"), modelFrom("rightArm")),
                asset.body("rightArm").shapes.getFirst());
    }

    @Test
    void aChangeMadeOnBothSidesIsEachSidesOwn() {
        PhysicsAsset asset = generated();
        edit(asset, () -> {
            asset.body("leftArm").massKg = 2;
            asset.body("rightArm").massKg = 3;
        });
        assertEquals(2, asset.body("leftArm").massKg);
        assertEquals(3, asset.body("rightArm").massKg);
    }

    @Test
    void aDragFollowedEveryFrameNeverTakesBackWhatItWrote() {
        PhysicsAsset asset = generated();
        PhysicsAsset start = asset.copy();
        Symmetry.Written written = new Symmetry.Written();
        asset.body("leftArm").massKg = 2;
        Symmetry.follow(start, asset, opposites, written, fits);
        asset.body("leftArm").massKg = 4;
        Symmetry.follow(start, asset, opposites, written, fits);
        assertEquals(4, asset.body("rightArm").massKg);
        assertEquals(4, asset.body("leftArm").massKg, "the right's 2 of the last frame not taken for the author's");
    }

    @Test
    void aBodyTakenOutOnOneSideGoesOnTheOtherAndOneMadeIsMadeThereWithItsJoint() {
        PhysicsAsset asset = generated();
        edit(asset, () -> PhysicsAssetEdits.deleteBody(asset, skeleton, "leftArm"));
        assertNull(asset.body("rightArm"));
        assertNull(Mirror.jointOf(asset, "rightArm"));

        // made by hand: a shape on the bare bone, a joint to the torso (what the generator makes is its own)
        edit(asset, () -> {
            PhysicsAssetEdits.addShape(asset, "leftArm", PhysicsShape.Kind.CAPSULE, false);
            PhysicsConstraint joint = new PhysicsConstraint("leftArm", "body");
            joint.name = "leftArm";
            asset.constraints.add(joint);
        });
        assertNotNull(asset.body("rightArm"));
        PhysicsConstraint left = Mirror.jointOf(asset, "leftArm"), right = Mirror.jointOf(asset, "rightArm");
        assertNotNull(left);
        assertNotNull(right, "its joint made too");
        assertEquals(opposites.of(left.parentBone), right.parentBone);
    }

    @Test
    void aJointsLimitTypedOnOneSideIsTheOthers() {
        PhysicsAsset asset = generated();
        edit(asset, () -> Mirror.jointOf(asset, "leftArm").profile.swing1Limit = 20);
        assertEquals(20, Mirror.jointOf(asset, "rightArm").profile.swing1Limit);
    }

    @Test
    void aPairRuleOnOneSideIsTheOthers() {
        PhysicsAsset asset = generated();
        boolean generated = asset.collides("rightArm", "head", null);
        edit(asset, () -> asset.setPairRule("leftArm", "head", true));
        assertTrue(asset.collides("rightArm", "head", null));
        edit(asset, () -> asset.setPairRule("leftArm", "head", false));
        assertFalse(asset.collides("rightArm", "head", null));
        edit(asset, () -> asset.pairRules.removeIf(rule -> rule.is("leftArm", "head")));
        assertEquals(generated, asset.collides("rightArm", "head", null), "taken back on both");
    }

    @Test
    void aChainOnOneSideIsMadeOnTheOtherSetTheSameAndGoesWithIt() {
        PhysicsAsset asset = generated();
        // bare arms: what each chain makes is its own, not a hand edit made over from the other
        PhysicsAssetEdits.deleteBody(asset, skeleton, "leftArm");
        PhysicsAssetEdits.deleteBody(asset, skeleton, "rightArm");
        PhysicsChain left = new PhysicsChain();
        left.id = ChainGenerator.newId(asset);
        left.name = "leftArm";
        left.roots.add("leftArm");
        edit(asset, () -> {
            asset.chains.add(left);
            ChainGenerator.makeAll(asset, fits);
        });
        PhysicsChain right = asset.chains.stream()
                .filter(chain -> chain.roots.equals(List.of("rightArm")))
                .findFirst()
                .orElse(null);
        assertNotNull(right, "made across: " + asset.chains);
        assertEquals("rightArm", right.name, "named the other side's");
        assertEquals(Provenance.chain(right.id), asset.body("rightArm").provenance.source);
        assertTrue(asset.body("rightArm").provenance.overrides().isEmpty(), "the chain's own making, nothing by hand");

        // a block model's arm hangs off a root with no body: the chain makes no joint for it, only the body (§17.14.1
        // ②)
        edit(asset, () -> {
            left.swing = 12;
            left.mass = 0.3f;
            ChainGenerator.make(asset, left, fits);
        });
        assertEquals(12, right.swing);
        assertEquals(0.3f, asset.body("rightArm").massKg, 1e-6f, "made into its body");

        // started elsewhere: the chain across moves with it, no second one
        edit(asset, () -> {
            left.roots.clear();
            left.roots.add("leftLeg");
            ChainGenerator.makeAll(asset, fits);
        });
        assertEquals(2, asset.chains.size());
        assertEquals(List.of("rightLeg"), right.roots);

        edit(asset, () -> ChainGenerator.remove(asset, left, skeleton));
        assertTrue(asset.chains.isEmpty(), "taken out with it");
    }

    @Test
    void aChainsGravityScaleIsEachSidesOwnMakingButOneSetByHandIsMadeOver() {
        PhysicsAsset asset = generated();
        PhysicsAssetEdits.deleteBody(asset, skeleton, "leftArm");
        PhysicsAssetEdits.deleteBody(asset, skeleton, "rightArm");
        PhysicsChain left = new PhysicsChain();
        left.id = ChainGenerator.newId(asset);
        left.name = "leftArm";
        left.roots.add("leftArm");
        edit(asset, () -> {
            asset.chains.add(left);
            ChainGenerator.makeAll(asset, fits);
        });
        edit(asset, () -> {
            left.gravityScale = 0.5f;
            ChainGenerator.make(asset, left, fits);
        });
        assertEquals(0.5f, asset.body("rightArm").gravityScale, 1e-6f);
        assertTrue(
                asset.body("rightArm").provenance.overrides().isEmpty(),
                "its own chain's making, not a hand edit across");

        edit(asset, () -> {
            PhysicsBody arm = asset.body("leftArm");
            PhysicsBody before = arm.copy();
            arm.gravityScale = 0.2f;
            PhysicsAssetEdits.bodyEdited(arm, before);
        });
        assertEquals(0.2f, asset.body("rightArm").gravityScale, 1e-6f, "made over");
        assertTrue(asset.body("rightArm").provenance.isOverridden(Provenance.GRAVITY), "and the hand's there too");
    }

    @Test
    void mirrorMakesTheSelectedOverWholeWithItsPairsAndSaysWhatHasNoneAcross() {
        PhysicsAsset asset = generated();
        asset.body("leftArm").massKg = 9;
        asset.body("leftArm").linearDamping = 0.7f;
        asset.setPairRule("leftArm", "head", false);
        Symmetry.Report report = Symmetry.mirror(asset, opposites, List.of("leftArm", "body"), List.of(), fits);
        assertEquals(9, asset.body("rightArm").massKg);
        assertEquals(0.7f, asset.body("rightArm").linearDamping);
        assertFalse(asset.collides("rightArm", "head", null), "its pair rules too");
        assertEquals(Set.of("body"), report.alone(), "the torso is on the middle");
        assertTrue(report.made().contains("rightArm"));
    }

    @Test
    void aChainOnBothSidesIsItsOwnMirror() {
        PhysicsAsset asset = generated();
        PhysicsChain arms = new PhysicsChain();
        arms.id = ChainGenerator.newId(asset);
        arms.name = "Arms";
        arms.roots.addAll(List.of("leftArm", "rightArm"));
        asset.chains.add(arms);
        ChainGenerator.makeAll(asset, fits);
        Symmetry.Report report = Symmetry.mirror(asset, opposites, List.of("leftArm"), List.of(), fits);
        assertEquals(Set.of("Arms"), report.both());
        assertEquals(1, asset.chains.size(), "no second chain over the same bones");
        edit(asset, () -> {
            arms.swing = 9;
            ChainGenerator.make(asset, arms, fits);
        });
        edit(asset, () -> ChainGenerator.remove(asset, arms, skeleton));
        assertTrue(asset.chains.isEmpty());
        assertNotNull(asset.body("body"), "nothing else taken with it");
    }

    @Test
    void mirrorMakesAChainOverAsAChain() {
        PhysicsAsset asset = generated();
        PhysicsChain left = new PhysicsChain();
        left.id = ChainGenerator.newId(asset);
        left.roots.add("leftArm");
        left.mass = 0.4f;
        left.gravityScale = 0.3f;
        asset.chains.add(left);
        ChainGenerator.makeAll(asset, fits);
        Symmetry.mirror(asset, opposites, List.of("leftArm"), List.of(), fits);
        assertEquals(2, asset.chains.size());
        PhysicsChain right = asset.chains.get(1);
        assertEquals(List.of("rightArm"), right.roots);
        assertTrue(right.settingsEqual(left));
        assertEquals(Provenance.chain(right.id), asset.body("rightArm").provenance.source);
        assertEquals(0.4f, asset.body("rightArm").massKg, 1e-6f);
        assertEquals(0.3f, asset.body("rightArm").gravityScale, 1e-6f);
    }
}
