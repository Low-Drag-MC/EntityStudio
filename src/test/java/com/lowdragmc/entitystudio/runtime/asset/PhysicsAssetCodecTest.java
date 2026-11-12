package com.lowdragmc.entitystudio.runtime.asset;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.physics.AngularDriveMode;
import com.lowdragmc.entitystudio.core.physics.ChainPresets;
import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.DriveSettings;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.core.physics.LimitSettings;
import com.lowdragmc.entitystudio.core.physics.PhysicalAnimationSettings;
import com.lowdragmc.entitystudio.core.physics.PhysicalMaterial;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsChain;
import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.core.physics.PhysicsType;
import com.lowdragmc.entitystudio.core.physics.Provenance;
import com.lowdragmc.entitystudio.core.physics.SpringSetting;
import com.lowdragmc.entitystudio.core.physics.SwingShape;
import com.lowdragmc.entitystudio.core.physics.gen.ChainGenerator;
import com.lowdragmc.entitystudio.core.physics.gen.GeneratorSettings;
import com.lowdragmc.entitystudio.core.physics.gen.PhysicsAssetGenerator;
import com.lowdragmc.entitystudio.test.gametest.PhysicsTestModels;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.joml.Quaternionf;
import org.junit.jupiter.api.Test;

/** <b>The two physics assets on disk</b>: every field back as it went, through the bytes; a missing one its default. */
class PhysicsAssetCodecTest {

    @Test
    void anAssetWithEveryFieldSetComesBackEqual() throws IOException {
        PhysicsTestModels.Model model = PhysicsTestModels.blockHumanoid();
        GeneratorSettings settings = new GeneratorSettings();
        settings.shapeType = GeneratorSettings.ShapeType.BLOCK_PARTS;
        PhysicsAsset asset = PhysicsAssetGenerator.generate(model.skeleton(), model.meshes(), settings);

        PhysicsBody body = asset.bodies.get(0);
        body.physicsType = PhysicsType.KINEMATIC;
        body.collisionEnabled = false;
        body.considerForBounds = false;
        body.physicalMaterial = "physics/ice";
        body.overrideMass = true;
        body.massKg = 12.5f;
        body.massScale = 1.5f;
        body.centerOfMassNudge.set(0.1f, -0.2f, 0.3f);
        body.inertiaScale.set(1, 2, 3);
        body.linearDamping = 0.2f;
        body.angularDamping = 0.4f;
        body.enableGravity = false;
        body.gravityScale = 0.5f;
        body.gravityFalloff = 0.7f;
        body.useCcd = true;
        body.collideBlocks = false;
        body.collideRigidBodies = false;
        body.collideEntities = false;
        body.sleepFamily = PhysicsBody.SleepFamily.CUSTOM;
        body.sleepThresholdMultiplier = 3;
        body.skipScaleFromAnimation = true;
        PhysicalAnimationSettings pull = new PhysicalAnimationSettings();
        pull.local = false;
        pull.orientation.set(new SpringSetting(3, 0.5f));
        pull.position.set(SpringSetting.physical(500, 20));
        pull.maxLinearForce = 100;
        pull.maxAngularForce = 50;
        body.physicalAnimation.put("hit", pull);
        body.provenance.override(Provenance.SHAPES);
        PhysicsShape hull = PhysicsShape.convex(
                        new float[] {0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0, 1},
                        new int[] {0, 2, 1, 0, 1, 3, 0, 3, 2, 1, 2, 3})
                .at(0.1f, 0.2f, 0.3f)
                .turned(new Quaternionf().rotateX(0.3f));
        hull.name = "hull";
        hull.contributeToMass = false;
        hull.collisionEnabled = false;
        body.shapes.add(hull);
        body.shapes.add(PhysicsShape.capsule(0.2f, 0.4f).at(0, 1, 0));
        body.shapes.add(PhysicsShape.sphere(0.3f));

        PhysicsConstraint constraint = asset.constraints.get(0);
        constraint.scaleLinearLimits = false;
        every(constraint.profile);
        ConstraintProfile ragdoll = constraint.profile.copy();
        ragdoll.twistMotion = JointMotion.FREE;
        constraint.profiles.put("ragdoll", ragdoll);
        constraint.provenance.override(Provenance.FRAMES);
        asset.constraintProfiles.add("ragdoll");
        asset.physicalAnimationProfiles.add("hit");
        asset.setPairRule("head", "leftArm", true);
        asset.collisionGroups.get(0).selfCollide = true;
        asset.collisionGroups.get(0).color = 0x123456;
        asset.notForDedicatedServer = true;

        PhysicsAsset back = PhysicsAssetCodec.read(throughBytes(PhysicsAssetCodec.write(asset)));
        assertEquals(asset.bodies, back.bodies);
        assertEquals(asset.constraints, back.constraints);
        assertEquals(asset, back);
    }

    @Test
    void generatedRotationsComeBackBitForBit() throws IOException {
        // capsules turned a quarter and humanoid joint frames: unit to a float's last bit or not, read back the same
        PhysicsTestModels.Model model = PhysicsTestModels.blockHumanoid();
        PhysicsAsset asset = PhysicsAssetGenerator.generate(model.skeleton(), model.meshes(), new GeneratorSettings());
        assertEquals(asset, PhysicsAssetCodec.read(throughBytes(PhysicsAssetCodec.write(asset))));
        PhysicsTestModels.Model braid = PhysicsTestModels.braid();
        PhysicsAsset links = PhysicsAssetGenerator.generate(braid.skeleton(), braid.meshes(), new GeneratorSettings());
        assertEquals(links, PhysicsAssetCodec.read(throughBytes(PhysicsAssetCodec.write(links))));
    }

    @Test
    void everyBuiltInChainPresetComesBackAsSaved() throws IOException {
        for (ChainPresets.Preset preset : ChainPresets.ALL) {
            PhysicsChain settings = preset.settings().get();
            PhysicsChain back = new PhysicsChain();
            PhysicsAssetCodec.readChainSettings(throughBytes(PhysicsAssetCodec.writeChainSettings(settings)), back);
            assertTrue(back.settingsEqual(settings), preset.id());
        }
    }

    @Test
    void aChainComesBackWithEverySettingItsCurvesAndWhatItMade() throws IOException {
        PhysicsTestModels.Model braid = PhysicsTestModels.braid();
        // the head for it to keep apart from
        GeneratorSettings headOnly = new GeneratorSettings();
        headOnly.includeChildBones = false;
        PhysicsAsset asset = PhysicsAssetGenerator.generateBones(
                new PhysicsAsset(), braid.skeleton(), braid.meshes(), headOnly, List.of("head"));
        PhysicsChain chain = new PhysicsChain();
        chain.id = "c1";
        chain.name = "Ponytail";
        chain.roots.add("braid_1");
        chain.excluded.add("braid_5");
        chain.preset = "Ponytail";
        chain.shapeType = GeneratorSettings.ShapeType.BOX;
        chain.thickness = 0.8f;
        chain.thicknessAlong.addKey(0.5f, 0.3f);
        chain.mass = 0.2f;
        chain.limitShape = PhysicsChain.LimitShape.ELLIPSE;
        chain.swing = 25;
        chain.swing2 = 60;
        chain.swingAlong.updateOrAddKey(0, 0.4f);
        chain.twist = 7;
        chain.stiffness = 3;
        chain.stiffnessDamping = 0.9f;
        chain.gravityScale = 0.25f;
        chain.linearDamping = 0.3f;
        chain.angularDamping = 2;
        chain.collidesWithOthers = false;
        chain.group = "Hair";
        asset.chains.add(chain);
        ChainGenerator.make(asset, chain, new ChainGenerator.Fits(braid.skeleton(), braid.meshes()));
        assertFalse(chain.rules.isEmpty(), "it wrote rules, and remembers them");

        PhysicsAsset read = PhysicsAssetCodec.read(throughBytes(PhysicsAssetCodec.write(asset)));
        assertEquals(asset, read);
        assertTrue(read.chains.getFirst().settingsEqual(chain));
        PhysicsChain empty = new PhysicsChain();
        PhysicsAssetCodec.readChainSettings(new CompoundTag(), empty);
        assertTrue(empty.settingsEqual(new PhysicsChain()), "a preset of nothing reads as the defaults");
    }

    private static void every(ConstraintProfile p) {
        p.linearMotion(JointMotion.LIMITED);
        p.linearYMotion = JointMotion.FREE;
        p.linearLimit = 0.3f;
        limit(p.linearLimitSettings, 1);
        p.angularMotion(JointMotion.LIMITED, JointMotion.LOCKED, JointMotion.FREE);
        p.lowerTwistLimit = -30;
        p.upperTwistLimit = 80;
        p.swing1Limit = 20;
        p.swing2Limit = 60;
        p.swingShape = SwingShape.PYRAMID;
        limit(p.twistLimitSettings, 2);
        limit(p.swingLimitSettings, 3);
        drive(p.linearDriveX, 1);
        drive(p.linearDriveY, 2);
        drive(p.linearDriveZ, 3);
        p.linearPositionTarget.set(0.1f, 0.2f, 0.3f);
        p.linearVelocityTarget.set(1, 2, 3);
        p.angularDriveMode = AngularDriveMode.TWIST_AND_SWING;
        drive(p.slerpDrive, 4);
        drive(p.twistDrive, 5);
        drive(p.swingDrive, 6);
        p.orientationTarget.set(new Quaternionf().rotateY(0.4f));
        p.angularVelocityTarget.set(10, 20, 30);
        p.disableCollision = false;
        p.parentDominates = true;
        p.massConditioning = false;
        p.projection = false;
        p.projectionLinearTolerance = 0.1f;
        p.projectionAngularTolerance = 30;
        p.projectionLinearAlpha = 0.6f;
        p.projectionAngularAlpha = 0.3f;
        p.linearPlasticity = true;
        p.linearPlasticityThreshold = 0.4f;
        p.linearPlasticityType = ConstraintProfile.PlasticityType.SHRINK;
        p.angularPlasticity = true;
        p.angularPlasticityThreshold = 25;
        p.linearBreakable = true;
        p.linearBreakThreshold = 50;
        p.angularBreakable = true;
        p.angularBreakThreshold = 5;
    }

    private static void limit(LimitSettings limit, int n) {
        limit.soft = true;
        limit.spring.set(SpringSetting.physical(100 * n, 10 * n));
        limit.restitution = 0.1f * n;
    }

    private static void drive(DriveSettings drive, int n) {
        drive.positionDrive = true;
        drive.velocityDrive = n % 2 == 0;
        drive.spring.set(new SpringSetting(n, 0.2f * n));
        drive.maxForce = 7 * n;
    }

    private static CompoundTag throughBytes(CompoundTag tag) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        NbtIo.write(tag, new DataOutputStream(bytes));
        return NbtIo.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
    }

    @Test
    void aMaterialComesBackAndAnEmptyTagReadsAsUesDefaults() throws IOException {
        PhysicalMaterial ice = new PhysicalMaterial();
        ice.friction = 0.02f;
        ice.frictionCombine = PhysicalMaterial.CombineMode.MIN;
        ice.restitution = 0.1f;
        ice.restitutionCombine = PhysicalMaterial.CombineMode.MAX;
        ice.density = 0.9f;
        ice.raiseMassToPower = 0.8f;
        ice.sleepLinearVelocity = 0.05f;
        assertEquals(ice, PhysicalMaterialCodec.read(throughBytes(PhysicalMaterialCodec.write(ice))));
        assertEquals(new PhysicalMaterial(), PhysicalMaterialCodec.read(new CompoundTag()));
        assertEquals(new PhysicsAsset(), PhysicsAssetCodec.read(new CompoundTag()));
    }
}
