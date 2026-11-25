package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.core.physics.PhysicalMaterial;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.core.physics.PhysicsType;
import com.lowdragmc.entitystudio.core.physics.gen.GeneratorSettings;
import com.lowdragmc.entitystudio.core.physics.gen.PhysicsAssetGenerator;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.AffineInverse;
import com.lowdragmc.entitystudio.gui.editor.importer.GltfImporter;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportPhysics;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportResult;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportSettings;
import com.lowdragmc.entitystudio.runtime.asset.PhysicalMaterialCodec;
import com.lowdragmc.entitystudio.runtime.asset.PhysicsAssetCodec;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsAssetInstance;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.ConstraintJoint;
import com.lowdragmc.minebox3d.physics.ConstraintJointSettings;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.MassData;
import com.lowdragmc.minebox3d.physics.Overlaps;
import com.lowdragmc.minebox3d.physics.PhysicsWorld;
import com.lowdragmc.minebox3d.physics.QueryFilter;
import com.lowdragmc.minebox3d.physics.ShapeDef;
import com.lowdragmc.minebox3d.physics.WorldDef;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * Physics assets on MineBox3D (doc 56 §17.8): a generated humanoid dropped on blocks lands in one
 * piece, nothing through the floor, every joint within its limits; a generated braid dragged by its head across a block
 * rides over it. Each in a batch and a private physics of its own, stepped by the test.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PhysicsAssetGameTest {

    /** Blocks: how far a shape may sink into a block at rest (Box3D's linear slop and then some) or a joint come apart */
    private static final float SINK = 0.03f;

    private static final float STRETCH = 0.03f;
    /** Blocks: how far a joint may stretch for a moment on a hard landing, before projection puts it back */
    private static final float STRETCH_LANDING = 0.15f;
    /** Blocks: a limb dipping in on a hard landing, half the thinnest limb's thickness — beyond it, it is going through */
    private static final float THROUGH = 0.12f;
    /** Radians: how far past a limit a joint may be at rest */
    private static final float PAST_LIMIT = 0.1f;

    private PhysicsAssetGameTest() {}

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void physicsAssetsAndMaterialsAreAssetsOnBothSides(GameTestHelper helper) {
        assertTrue(
                helper,
                "the physics asset kind is registered",
                ESAssetKinds.byId(ESAssetKinds.PHYSICS_ASSET_ID) == ESAssetKinds.PHYSICS_ASSET
                        && !ESAssetKinds.PHYSICS_ASSET.isClientOnly()
                        && PhysicsAssetCodec.TYPE.equals(ESAssetKinds.PHYSICS_ASSET.fileType()));
        assertTrue(
                helper,
                "and the physical material",
                ESAssetKinds.byId(ESAssetKinds.PHYSICAL_MATERIAL_ID) == ESAssetKinds.PHYSICAL_MATERIAL
                        && !ESAssetKinds.PHYSICAL_MATERIAL.isClientOnly());
        PhysicsTestModels.Model model = PhysicsTestModels.blockHumanoid();
        PhysicsAsset asset = PhysicsAssetGenerator.generate(model.skeleton(), model.meshes(), new GeneratorSettings());
        assertTrue(
                helper,
                "an asset decodes through its kind as it was written",
                asset.equals(ESAssetKinds.PHYSICS_ASSET.decode("test", PhysicsAssetCodec.write(asset))));
        PhysicalMaterial ice = new PhysicalMaterial();
        ice.friction = 0.02f;
        assertTrue(
                helper,
                "and a material",
                ice.equals(ESAssetKinds.PHYSICAL_MATERIAL.decode("test", PhysicalMaterialCodec.write(ice))));
        helper.succeed();
    }

    /**
     * A physics asset's tapered capsules (doc 72 batch 3): written and read back as they were, and a ragdoll takes each
     * as UE 5.8's rigid bodies do, a straight capsule of the two radii's mean (ChaosInterfaceUtils.cpp:196-218) — a body
     * of only one is a body, a body with one beside its own shapes has one shape more and weighs more; and one of only a
     * tapered capsule falls onto stone and comes to rest just as one of that straight capsule does.
     */
    @GameTest(template = "empty", batch = "es_tapered_capsule", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void taperedCapsulesComeBackAsWrittenAndRagdollsTakeThemAsStraightCapsules(GameTestHelper helper) {
        PhysicsTestModels.Model model = PhysicsTestModels.blockHumanoid();
        PhysicsAsset plain = PhysicsAssetGenerator.generate(model.skeleton(), model.meshes(), new GeneratorSettings());
        PhysicsAsset asset = plain.copy();
        PhysicsBody first = asset.bodies.getFirst();
        PhysicsShape back = PhysicsShape.taperedCapsule(0.2f, 0.12f, 0.3f).at(0, 0.1f, -0.1f);
        back.oneSided = true;
        first.shapes.add(back);
        String bare = null;
        for (int j = 0; j < model.skeleton().jointCount() && bare == null; j++) {
            String name = model.skeleton().joint(j).name();
            if (asset.body(name) == null) {
                bare = name;
            }
        }
        assertTrue(helper, "the humanoid has a bone with no body", bare != null);
        PhysicsBody taperedOnly = new PhysicsBody(bare);
        taperedOnly.shapes.add(PhysicsShape.taperedCapsule(0.1f, 0.05f, 0.2f).widened(0.15f));
        asset.bodies.add(taperedOnly);

        PhysicsAsset read = ESAssetKinds.PHYSICS_ASSET.decode("test", PhysicsAssetCodec.write(asset));
        assertTrue(helper, "⭐ the asset reads back as it was written", asset.equals(read));
        PhysicsShape readBack = read.body(first.bone).shapes.getLast();
        assertTrue(
                helper,
                "with the tapered capsule's two radii, its length and its one side: " + readBack,
                readBack.kind == PhysicsShape.Kind.TAPERED_CAPSULE
                        && readBack.radius == 0.2f
                        && readBack.bottomRadius == 0.12f
                        && readBack.halfHeight == 0.3f
                        && readBack.oneSided
                        && readBack.halfWidth == 0);
        assertTrue(helper, "and the other's width", read.body(bare).shapes.getFirst().halfWidth == 0.15f);

        LevelPhysics physics = physics(helper);
        Vec3 feet = helper.absoluteVec(new Vec3(3, 4, 3));
        Matrix4d place = new Matrix4d().translation(feet.x, feet.y, feet.z);
        PhysicsAssetInstance with = PhysicsAssetInstance.create(
                physics.world(), read, model.skeleton(), bindPose(model), place, new PhysicsAssetInstance.Settings());
        PhysicsAssetInstance without = PhysicsAssetInstance.create(
                physics.world(), plain, model.skeleton(), bindPose(model), place, new PhysicsAssetInstance.Settings());
        try {
            assertTrue(
                    helper,
                    "⭐ the body of only a tapered capsule is made too: " + with.bodyCount() + " bodies, "
                            + without.bodyCount() + " without it",
                    with.bodyCount() == without.bodyCount() + 1
                            && with.bodySource(with.bodyCount() - 1).bone.equals(bare)
                            && with.body(with.bodyCount() - 1).shapes().size() == 1);
            for (int i = 0; i < without.bodyCount(); i++) {
                String bone = with.bodySource(i).bone;
                int shapes = with.body(i).shapes().size(),
                        plainShapes = without.body(i).shapes().size();
                float mass = with.body(i).massData(new MassData()).mass;
                float plainMass = without.body(i).massData(new MassData()).mass;
                assertTrue(helper, "the same bodies, in order", bone.equals(without.bodySource(i).bone));
                boolean added = bone.equals(first.bone);
                assertTrue(
                        helper,
                        "⭐ " + bone + " has " + shapes + " shapes, " + plainShapes + " without",
                        shapes == plainShapes + (added ? 1 : 0));
                assertTrue(
                        helper,
                        bone + " weighs " + mass + ", " + plainMass + " without",
                        added ? mass > plainMass * 1.01f : Math.abs(mass - plainMass) < 1e-5f * Math.max(1, plainMass));
            }
        } finally {
            with.close();
            without.close();
            physics.close();
        }
        helper.succeed();
    }

    /**
     * A body of only a tapered capsule (0.3 and 0.1) and one of the straight capsule a rigid body takes it as (0.2, the
     * same length), both lying along X, dropped side by side onto stone: they weigh the same, fall the same and come to
     * rest the same, the axis 0.2 over the stone — the mean radius, not either end's.
     */
    @GameTest(template = "empty", batch = "es_tapered_capsule_fall", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aBodyOfATaperedCapsuleFallsAndRestsAsItsStraightCapsuleDoes(GameTestHelper helper) {
        floor(helper, 6, 6);
        LevelPhysics physics = physics(helper);
        PhysicsTestModels.Model model = PhysicsTestModels.blockHumanoid();
        Quaternionf lying = new Quaternionf().rotationZ((float) (Math.PI / 2));
        Vec3 left = helper.absoluteVec(new Vec3(1.5, 2.5, 2.5));
        Vec3 right = helper.absoluteVec(new Vec3(4.5, 2.5, 2.5));
        PhysicsAssetInstance tapered = PhysicsAssetInstance.create(
                physics.world(),
                oneBody("head", PhysicsShape.taperedCapsule(0.3f, 0.1f, 0.3f).turned(lying)),
                model.skeleton(),
                bindPose(model),
                new Matrix4d().translation(left.x, left.y, left.z),
                new PhysicsAssetInstance.Settings());
        PhysicsAssetInstance straight = PhysicsAssetInstance.create(
                physics.world(),
                oneBody("head", PhysicsShape.capsule(0.2f, 0.3f).turned(lying)),
                model.skeleton(),
                bindPose(model),
                new Matrix4d().translation(right.x, right.y, right.z),
                new PhysicsAssetInstance.Settings());
        double floorTop = helper.absoluteVec(new Vec3(0, 2, 0)).y;
        double[] worstApart = new double[1];
        int[] ticks = new int[1];
        helper.onEachTick(() -> {
            if (ticks[0]++ >= 100 || tapered.bodyCount() != 1 || straight.bodyCount() != 1) {
                return;
            }
            physics.tick();
            tapered.afterStep();
            straight.afterStep();
            Vector3d a = tapered.body(0).position(new Vector3d()).sub(left.x, left.y, left.z);
            Vector3d b = straight.body(0).position(new Vector3d()).sub(right.x, right.y, right.z);
            worstApart[0] = Math.max(worstApart[0], a.distance(b));
        });
        helper.runAfterDelay(101, () -> {
            try {
                assertTrue(
                        helper,
                        "⭐ the tapered capsule is a body: " + tapered.bodyCount() + ", " + straight.bodyCount(),
                        tapered.bodyCount() == 1 && straight.bodyCount() == 1);
                Body a = tapered.body(0), b = straight.body(0);
                float massA = a.massData(new MassData()).mass, massB = b.massData(new MassData()).mass;
                assertTrue(
                        helper,
                        "⭐ it weighs what the straight capsule does: " + massA + ", " + massB,
                        Math.abs(massA - massB) < 1e-4f * massB);
                double restA = a.position(new Vector3d()).y - floorTop, restB = b.position(new Vector3d()).y - floorTop;
                assertTrue(
                        helper,
                        "⭐ it rests with its axis the mean radius over the stone: " + restA + ", the straight one "
                                + restB,
                        Math.abs(restA - 0.2) < 0.02 && Math.abs(restA - restB) < 0.005);
                assertTrue(helper, "and it went the way the straight one went: " + worstApart[0], worstApart[0] < 0.01);
                Vector3f v = new Vector3f();
                assertTrue(
                        helper,
                        "at rest: " + a.linearVelocity(v),
                        a.linearVelocity(v).length() < 0.1f);
            } finally {
                tapered.close();
                straight.close();
                physics.close();
                unforce(helper, 6, 6);
            }
            helper.succeed();
        });
    }

    private static PhysicsAsset oneBody(String bone, PhysicsShape shape) {
        PhysicsAsset asset = new PhysicsAsset();
        PhysicsBody body = new PhysicsBody(bone);
        body.physicsType = PhysicsType.SIMULATED;
        body.shapes.add(shape);
        asset.bodies.add(body);
        return asset;
    }

    /**
     * A ragdoll lands in one piece: the block humanoid, generated with its boxes and its humanoid joints, dropped
     * a block onto stone leaning over — every tick nothing of it sinks into the floor and no joint comes apart, and at rest
     * every angle is within its limit.
     */
    @GameTest(template = "empty", batch = "es_ragdoll_fall", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void aBlockHumanoidFallsOntoBlocksInOnePiece(GameTestHelper helper) {
        floor(helper, 6, 6);
        LevelPhysics physics = physics(helper);
        PhysicsTestModels.Model model = PhysicsTestModels.blockHumanoid();
        GeneratorSettings settings = new GeneratorSettings();
        settings.shapeType = GeneratorSettings.ShapeType.BLOCK_PARTS;
        PhysicsAsset asset = PhysicsAssetGenerator.generate(model.skeleton(), model.meshes(), settings);
        Vec3 feet = helper.absoluteVec(new Vec3(3, 3, 3));
        Matrix4d modelToWorld =
                new Matrix4d().translation(feet.x, feet.y, feet.z).rotateX(-0.5);
        PhysicsAssetInstance ragdoll = PhysicsAssetInstance.create(
                physics.world(),
                asset,
                model.skeleton(),
                bindPose(model),
                modelToWorld,
                new PhysicsAssetInstance.Settings());
        double floorTop = helper.absoluteVec(new Vec3(0, 2, 0)).y;
        double[] worst = new double[2];
        String[] where = {""};
        int[] ticks = new int[1];
        helper.onEachTick(() -> {
            int t = ticks[0]++;
            if (t >= 100) {
                return;
            }
            physics.tick();
            // what the solver held, before projection puts a stretched child back
            worst[1] = Math.max(worst[1], stretch(ragdoll));
            ragdoll.afterStep();
            double sunk = sunk(physics, helper, floorTop, 7);
            if (sunk > worst[0]) {
                worst[0] = sunk;
                where[0] = "tick " + t + ", " + deepest(ragdoll, floorTop);
            }
        });
        helper.runAfterDelay(101, () -> {
            try {
                assertTrue(helper, "no joint broke", ragdoll.jointCount() == 5 && allWhole(ragdoll));
                // landing at 7.6 m/s a limb dips in for a step, as in any engine without continuous collision for it;
                // it must not go through, and at rest it stands on the floor
                assertTrue(
                        helper, "nothing went through the floor: " + worst[0] + " at " + where[0], worst[0] < THROUGH);
                double resting = sunk(physics, helper, floorTop, 7);
                assertTrue(
                        helper,
                        "at rest nothing is in the floor: " + resting + ", " + deepest(ragdoll, floorTop),
                        resting < SINK);
                // contacts are found once a step: at the level's 60 Hz a hard landing presses a limb in and stretches
                // its joint for a moment (8 cm and 8.5 cm here; 4 cm and 1.8 cm at 120 Hz — doc 56 §17.10), which
                // UE's projection (on, 5 cm) puts back; they must not come apart, and at rest they hold
                assertTrue(helper, "no joint came apart, even landing: " + worst[1], worst[1] < STRETCH_LANDING);
                float holding = stretch(ragdoll);
                assertTrue(helper, "at rest every joint holds: " + holding, holding < STRETCH);
                Vector3d at = new Vector3d();
                Vector3f v = new Vector3f();
                for (int i = 0; i < ragdoll.bodyCount(); i++) {
                    Body body = ragdoll.body(i);
                    body.position(at).sub(feet.x, feet.y, feet.z);
                    assertTrue(
                            helper,
                            body.name() + " fell, near where it was dropped: " + at,
                            at.y < 2 && Math.abs(at.x) < 3 && Math.abs(at.z) < 3);
                    assertTrue(
                            helper,
                            body.name() + " at rest: " + body.linearVelocity(v),
                            body.linearVelocity(v).length() < 0.1f);
                }
                withinLimits(helper, ragdoll);
            } finally {
                ragdoll.close();
                physics.close();
                unforce(helper, 6, 6);
            }
            helper.succeed();
        });
    }

    /**
     * A ragdoll made in Blender and exported by the {@code KHR_physics_rigid_bodies} add-on (the importer's test resource
     * {@code khr_ragdoll.gltf}), imported with Create Physics Asset: its own bodies and joints, dropped on blocks, land in one
     * piece — nothing through the floor, every joint holding and within the limits Blender gave it.
     */
    @GameTest(template = "empty", batch = "es_khr_ragdoll", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void aRagdollFromBlenderFallsOntoBlocksInOnePiece(GameTestHelper helper) {
        // the run folder is runs/<name> under the project
        File file = new File("../../src/test/resources/importer/khr_ragdoll.gltf");
        assertTrue(helper, "the Blender export is there: " + file.getAbsolutePath(), file.isFile());
        ImportSettings asked = new ImportSettings(1f, false, true, false, 0f).withPhysicsAssetCreated(true);
        ImportResult imported = ImportPhysics.withPhysics(new GltfImporter().importModel(file, asked), asked);
        PhysicsAsset asset = imported.physics();
        assertTrue(
                helper,
                "its own physics was read: " + imported.issues(),
                asset != null && asset.bodies.size() == 5 && asset.constraints.size() == 4);
        floor(helper, 6, 6);
        LevelPhysics physics = physics(helper);
        Vec3 feet = helper.absoluteVec(new Vec3(3, 3, 3));
        Matrix4d modelToWorld =
                new Matrix4d().translation(feet.x, feet.y, feet.z).rotateX(-0.5);
        PhysicsAssetInstance ragdoll = PhysicsAssetInstance.create(
                physics.world(),
                asset,
                imported.skeleton(),
                bindPose(imported.skeleton()),
                modelToWorld,
                new PhysicsAssetInstance.Settings());
        double floorTop = helper.absoluteVec(new Vec3(0, 2, 0)).y;
        double[] worst = new double[2];
        String[] where = {""};
        int[] ticks = new int[1];
        helper.onEachTick(() -> {
            int t = ticks[0]++;
            if (t >= 160) {
                return;
            }
            physics.tick();
            worst[1] = Math.max(worst[1], stretch(ragdoll));
            ragdoll.afterStep();
            double sunk = sunk(physics, helper, floorTop, 7);
            if (sunk > worst[0]) {
                worst[0] = sunk;
                where[0] = "tick " + t + ", " + deepest(ragdoll, floorTop);
            }
        });
        helper.runAfterDelay(161, () -> {
            try {
                assertTrue(helper, "no joint broke", ragdoll.jointCount() == 4 && allWhole(ragdoll));
                assertTrue(
                        helper, "nothing went through the floor: " + worst[0] + " at " + where[0], worst[0] < THROUGH);
                double resting = sunk(physics, helper, floorTop, 7);
                assertTrue(
                        helper,
                        "at rest nothing is in the floor: " + resting + ", " + deepest(ragdoll, floorTop),
                        resting < SINK);
                assertTrue(helper, "no joint came apart, even landing: " + worst[1], worst[1] < STRETCH_LANDING);
                float holding = stretch(ragdoll);
                assertTrue(helper, "at rest every joint holds: " + holding, holding < STRETCH);
                Vector3d at = new Vector3d();
                Vector3f v = new Vector3f();
                for (int i = 0; i < ragdoll.bodyCount(); i++) {
                    Body body = ragdoll.body(i);
                    body.position(at).sub(feet.x, feet.y, feet.z);
                    assertTrue(
                            helper,
                            body.name() + " fell, near where it was dropped: " + at,
                            at.y < 0 && Math.abs(at.x) < 3 && Math.abs(at.z) < 3);
                    assertTrue(helper, body.name() + " at rest: " + body.linearVelocity(v), v.length() < 0.1f);
                }
                withinLimits(helper, ragdoll);
            } finally {
                ragdoll.close();
                physics.close();
                unforce(helper, 6, 6);
            }
            helper.succeed();
        });
    }

    /**
     * UE's {@code bScaleLinearLimits}, on by default: a ragdoll made at twice the size has its joints' linear limits twice
     * as far — as made, after its profile is swapped, and turned off on the asset while it runs, as far as the asset says.
     */
    @GameTest(template = "empty", batch = "es_ragdoll_scaled_limit", timeoutTicks = 20)
    @PrefixGameTestTemplate(false)
    public static void aRagdollMadeBiggerHasItsLinearLimitsBigger(GameTestHelper helper) {
        LevelPhysics physics = LevelPhysics.create(helper.getLevel(), new WorldDef().gravity(0, 0, 0));
        if (physics == null) {
            helper.fail("Box3D is not available: physics could not start");
            return;
        }
        PhysicsTestModels.Model model = PhysicsTestModels.blockHumanoid();
        GeneratorSettings settings = new GeneratorSettings();
        settings.shapeType = GeneratorSettings.ShapeType.BLOCK_PARTS;
        PhysicsAsset asset = PhysicsAssetGenerator.generate(model.skeleton(), model.meshes(), settings);
        for (var constraint : asset.constraints) {
            constraint.profile.linearMotion(JointMotion.LIMITED);
            constraint.profile.linearLimit = 0.25f;
        }
        Vec3 at = helper.absoluteVec(new Vec3(3, 3, 3));
        PhysicsAssetInstance big = PhysicsAssetInstance.create(
                physics.world(),
                asset,
                model.skeleton(),
                bindPose(model),
                new Matrix4d().translation(at.x, at.y, at.z).scale(2),
                new PhysicsAssetInstance.Settings());
        try {
            assertTrue(
                    helper, "made twice the size: twice the limit, " + linearLimit(big), near(linearLimit(big), 0.5f));
            big.setProfile(null, true);
            assertTrue(helper, "and so after a profile swap: " + linearLimit(big), near(linearLimit(big), 0.5f));
            asset.constraints.getFirst().scaleLinearLimits = false;
            assertTrue(helper, "turned off while it runs, the asset's edit taken in place", big.refresh());
            assertTrue(helper, "then as far as the asset says: " + linearLimit(big), near(linearLimit(big), 0.25f));
        } finally {
            big.close();
            physics.close();
        }
        helper.succeed();
    }

    private static float linearLimit(PhysicsAssetInstance ragdoll) {
        return ragdoll.joint(0).settings(new ConstraintJointSettings()).linearLimit;
    }

    private static boolean near(float value, float wanted) {
        return Math.abs(value - wanted) < 1e-3f;
    }

    /**
     * Plasticity on an asset's joint (doc 56 §21.11.3): a limb spun hard against its SLERP drive stays bent — the joint
     * runs on its own copy of the profile (made when the bodies are), which moved its target and said so by index; the
     * asset's profile, which every ragdoll of it shares, is untouched.
     */
    @GameTest(template = "empty", batch = "es_ragdoll_plastic", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void anAssetsJointStaysBentOnItsOwnCopy(GameTestHelper helper) {
        LevelPhysics physics = LevelPhysics.create(helper.getLevel(), new WorldDef().gravity(0, 0, 0));
        if (physics == null) {
            helper.fail("Box3D is not available: physics could not start");
            return;
        }
        PhysicsTestModels.Model model = PhysicsTestModels.blockHumanoid();
        GeneratorSettings settings = new GeneratorSettings();
        settings.shapeType = GeneratorSettings.ShapeType.BLOCK_PARTS;
        PhysicsAsset asset = PhysicsAssetGenerator.generate(model.skeleton(), model.meshes(), settings);
        // on the asset, as an author sets it, before any ragdoll of it: a running copy taken first would be what
        // plasticity moves whether or not it takes one of its own
        for (var constraint : asset.constraints) {
            ConstraintProfile p = constraint.profile;
            p.twistMotion = JointMotion.FREE;
            p.swing1Motion = JointMotion.FREE;
            p.swing2Motion = JointMotion.FREE;
            p.slerpDrive.positionDrive = true;
            p.slerpDrive.velocityDrive = true;
            p.angularPlasticity = true;
            p.angularPlasticityThreshold = 10;
        }
        Vec3 feet = helper.absoluteVec(new Vec3(3, 3, 3));
        PhysicsAssetInstance ragdoll = PhysicsAssetInstance.create(
                physics.world(),
                asset,
                model.skeleton(),
                bindPose(model),
                new Matrix4d().translation(feet.x, feet.y, feet.z),
                new PhysicsAssetInstance.Settings());
        ConstraintProfile shared = ragdoll.jointSource(0).profile;
        assertTrue(
                helper,
                "the joint runs on the asset's own profile until something changes it",
                asset.constraints.stream().anyMatch(c -> c.profile == shared));
        ConstraintJoint joint = ragdoll.joint(0);
        // the child spun about the joint's own twist axis, hard
        Vector3f twistAxis = joint.bodyA()
                .rotation(new Quaternionf())
                .mul(joint.localRotationA(new Quaternionf()))
                .transform(new Vector3f(1, 0, 0));
        joint.bodyB().setAngularVelocity(twistAxis.x * 30, twistAxis.y * 30, twistAxis.z * 30);
        // and one following its animation, none of it simulating, its limb turned half a right angle: a joint the
        // solver never runs keeps its target (Chaos moves targets from a solve's results)
        Vec3 elsewhere = helper.absoluteVec(new Vec3(3, 6, 3));
        PhysicsAssetInstance follows = PhysicsAssetInstance.create(
                physics.world(),
                asset,
                model.skeleton(),
                bindPose(model),
                new Matrix4d().translation(elsewhere.x, elsewhere.y, elsewhere.z),
                new PhysicsAssetInstance.Settings());
        for (int i = 0; i < follows.bodyCount(); i++) {
            follows.setSimulating(i, false);
        }
        Body limb = follows.joint(0).bodyB();
        Vector3d limbAt = limb.position(new Vector3d());
        limb.setTransform(
                limbAt.x,
                limbAt.y,
                limbAt.z,
                limb.rotation(new Quaternionf())
                        .premul(new Quaternionf().rotationAxis((float) Math.PI / 4, twistAxis)));
        List<Integer> deformed = new ArrayList<>();
        List<Integer> followed = new ArrayList<>();
        int[] ticks = new int[1];
        helper.onEachTick(() -> {
            if (ticks[0]++ < 60) {
                physics.tick();
                ragdoll.afterStep(null, deformed::add);
                follows.afterStep(null, followed::add);
            }
        });
        helper.runAfterDelay(62, () -> {
            try {
                assertTrue(helper, "the one following its animation kept its target: " + followed, followed.isEmpty());
                assertTrue(
                        helper,
                        "its joint said it stayed bent: " + deformed,
                        !deformed.isEmpty() && deformed.get(0) == 0);
                Quaternionf target = ragdoll.runningProfile(0).orientationTarget;
                assertTrue(helper, "its own copy's target moved: " + target, Math.abs(target.w) < 0.99f);
                assertTrue(
                        helper,
                        "the asset's profile did not: " + shared.orientationTarget,
                        shared.orientationTarget.w == 1);
            } finally {
                ragdoll.close();
                follows.close();
                physics.close();
            }
            helper.succeed();
        });
    }

    /**
     * A braid meets the world: the head kinematic, carried across a block at the braid's height — the braid is
     * pushed up over the block rather than through it, every tick, its links holding and its cones held, and at rest it lies
     * on the block's top where alone it would hang half a block lower.
     */
    @GameTest(template = "empty", batch = "es_braid", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void aBraidDraggedAcrossABlockRidesOverIt(GameTestHelper helper) {
        floor(helper, 7, 5);
        helper.setBlock(new BlockPos(4, 2, 2), Blocks.STONE);
        LevelPhysics physics = physics(helper);
        PhysicsTestModels.Model model = PhysicsTestModels.braid();
        GeneratorSettings settings = new GeneratorSettings();
        settings.minBoneSize = 0.05f;
        PhysicsAsset asset = PhysicsAssetGenerator.generate(model.skeleton(), model.meshes(), settings);
        PhysicsBody head = asset.body("head");
        assertTrue(helper, "the braid generated a body a segment", asset.bodies.size() == 6 && head != null);
        head.physicsType = PhysicsType.KINEMATIC;

        Vec3 start = helper.absoluteVec(new Vec3(2.5, 1.8, 2.5));
        ModelPose pose = bindPose(model);
        PhysicsAssetInstance braid = PhysicsAssetInstance.create(
                physics.world(),
                asset,
                model.skeleton(),
                pose,
                new Matrix4d().translation(start.x, start.y, start.z),
                new PhysicsAssetInstance.Settings());
        Vec3 block = helper.absoluteVec(new Vec3(4, 2, 2));
        double floorTop = helper.absoluteVec(new Vec3(0, 2, 0)).y;
        double[] worst = new double[3];
        int[] ticks = new int[1];
        helper.onEachTick(() -> {
            int t = ticks[0]++;
            if (t >= 120) {
                return;
            }
            // two blocks along x in the first forty ticks, then still
            double x = start.x + 2 * Math.min(t + 1, 40) / 40.0;
            braid.setKinematicTargets(pose, new Matrix4d().translation(x, start.y, start.z), 1 / 20f);
            physics.tick();
            worst[2] = Math.max(worst[2], stretch(braid));
            braid.afterStep();
            worst[0] = Math.max(worst[0], sunkInto(physics, block.x, block.y, block.z));
            worst[1] = Math.max(worst[1], sunk(physics, helper, floorTop, 8));
        });
        helper.runAfterDelay(121, () -> {
            try {
                assertTrue(helper, "no segment went into the block: " + worst[0], worst[0] < SINK);
                assertTrue(helper, "or the floor: " + worst[1], worst[1] < SINK);
                assertTrue(helper, "no link came apart: " + worst[2], worst[2] < STRETCH);
                // hanging free under the head the braid would reach half a block below the block's top; it lies on it
                Vector3d at = new Vector3d();
                StringBuilder where = new StringBuilder();
                int onTop = 0;
                for (int i = 1; i <= 5; i++) {
                    braid.body(braid.indexOf("braid_" + i)).worldCenter(at).sub(block.x, block.y, block.z);
                    where.append(String.format(" %d:(%.2f, %.2f, %.2f)", i, at.x, at.y, at.z));
                    if (at.y > 0.98 && at.x > -0.05 && at.x < 1.05 && at.z > -0.05 && at.z < 1.05) {
                        onTop++;
                    }
                }
                assertTrue(
                        helper, "the braid lies on the block, at least three segments on its top:" + where, onTop >= 3);
                withinLimits(helper, braid);
            } finally {
                braid.close();
                physics.close();
                unforce(helper, 7, 5);
            }
            helper.succeed();
        });
    }

    /**
     * Profiles swapped on a running braid (doc 56 §17.12): a joint the named profile does not
     * have keeps what it runs on — another profile's — and a pair a running joint keeps apart stays apart: UE's
     * {@code SetConstraintProfileForAll(…, bDefaultIfNotFound = false)}; with true, it goes back to its default. Read off
     * the joints MineBox3D runs (their limits and whether their two bodies collide); the instance's pair table has no reader,
     * so what it was handed is checked on the rules it is made from, not read back.
     */
    @GameTest(template = "empty", batch = "es_braid_profiles")
    @PrefixGameTestTemplate(false)
    public static void aJointNotInTheProfileSwappedToKeepsWhatItRunsOn(GameTestHelper helper) {
        LevelPhysics physics = physics(helper);
        PhysicsTestModels.Model model = PhysicsTestModels.braid();
        GeneratorSettings settings = new GeneratorSettings();
        settings.minBoneSize = 0.05f;
        PhysicsAsset asset = PhysicsAssetGenerator.generate(model.skeleton(), model.meshes(), settings);
        asset.constraintProfiles.addAll(List.of("Stiff", "Loose"));
        for (PhysicsConstraint constraint : asset.constraints) {
            ConstraintProfile stiff = constraint.profile.copy();
            stiff.swing1Limit = 5;
            // unlike the generated default, which keeps each pair apart: which of the two a joint runs on shows
            stiff.disableCollision = false;
            constraint.profiles.put("Stiff", stiff);
        }
        PhysicsConstraint first = asset.constraint("braid_1");
        assertTrue(helper, "the braid's first link has a joint", first != null);
        ConstraintProfile loose = first.profile.copy();
        loose.swing1Limit = 80;
        // the loose link no longer keeps itself off the head: what the profile runs, the pair table follows
        loose.disableCollision = false;
        first.profiles.put("Loose", loose);
        asset.setPairRule("braid_1", "head", true);

        Vec3 at = helper.absoluteVec(new Vec3(2.5, 3, 2.5));
        PhysicsAssetInstance braid = PhysicsAssetInstance.create(
                physics.world(),
                asset,
                model.skeleton(),
                bindPose(model),
                new Matrix4d().translation(at.x, at.y, at.z),
                new PhysicsAssetInstance.Settings());
        try {
            int firstJoint = -1;
            for (int i = 0; i < braid.jointCount(); i++) {
                if (braid.jointSource(i) == first) {
                    firstJoint = i;
                }
            }
            assertTrue(helper, "braid_1's joint is built", firstJoint >= 0);
            assertTrue(helper, "a generated joint keeps its pair apart", first.profile.disableCollision);
            braid.setProfile("Stiff");
            for (int i = 0; i < braid.jointCount(); i++) {
                assertRuns(helper, braid, i, 5, true);
            }
            braid.setProfile("Loose");
            for (int i = 0; i < braid.jointCount(); i++) {
                assertRuns(helper, braid, i, i == firstJoint ? 80 : 5, true);
            }
            int last = firstJoint;
            assertTrue(
                    helper,
                    "the loose link's joint lets it touch the head",
                    asset.collidesUnder("braid_1", "head", c -> braid.appliedProfile(last)));
            // UE's editor preview asks for the default where the profile has none
            braid.setProfile("Loose", true);
            for (int i = 0; i < braid.jointCount(); i++) {
                PhysicsConstraint source = braid.jointSource(i);
                assertRuns(helper, braid, i, i == firstJoint ? 80 : source.profile.swing1Limit, i == firstJoint);
            }
            braid.setProfile(null);
            for (int i = 0; i < braid.jointCount(); i++) {
                assertRuns(helper, braid, i, braid.jointSource(i).profile.swing1Limit, false);
            }
        } finally {
            braid.close();
            physics.close();
        }
        helper.succeed();
    }

    /**
     * Bodies destroyed by other code — {@link PhysicsAssetInstance#body} hands them out — are terminated, their joints
     * with them: one between the targets and the step by the step's end (which read its gone joints and threw), a
     * kinematic one by the next targets, the others still driven to their bones (a batch holding it threw).
     */
    @GameTest(template = "empty", batch = "es_kinematic_destroyed")
    @PrefixGameTestTemplate(false)
    public static void aKinematicBodyDestroyedElsewhereLeavesTheOthersDriven(GameTestHelper helper) {
        LevelPhysics physics = physics(helper);
        PhysicsTestModels.Model model = PhysicsTestModels.braid();
        GeneratorSettings settings = new GeneratorSettings();
        settings.minBoneSize = 0.05f;
        PhysicsAsset asset = PhysicsAssetGenerator.generate(model.skeleton(), model.meshes(), settings);
        for (PhysicsBody body : asset.bodies) {
            boolean driven = body.bone.equals("head") || body.bone.equals("braid_1");
            body.physicsType = driven ? PhysicsType.KINEMATIC : PhysicsType.SIMULATED;
        }
        ModelPose pose = bindPose(model);
        Vec3 at = helper.absoluteVec(new Vec3(2.5, 3, 2.5));
        PhysicsAssetInstance braid = PhysicsAssetInstance.create(
                physics.world(),
                asset,
                model.skeleton(),
                pose,
                new Matrix4d().translation(at.x, at.y, at.z),
                new PhysicsAssetInstance.Settings());
        try {
            braid.setKinematicTargets(pose, new Matrix4d().translation(at.x, at.y, at.z), 1 / 20f);
            int midway = braid.indexOf("braid_3");
            braid.body(midway).destroy();
            physics.tick();
            braid.afterStep();
            assertTerminated(helper, braid, midway, "destroyed before the step");
            Body head = braid.body(braid.indexOf("head"));
            double from = head.position(new Vector3d()).x;
            int gone = braid.indexOf("braid_1");
            braid.body(gone).destroy();
            braid.setKinematicTargets(pose, new Matrix4d().translation(at.x + 0.5, at.y, at.z), 1 / 20f);
            assertTerminated(helper, braid, gone, "destroyed before the targets");
            physics.tick();
            braid.afterStep();
            double to = head.position(new Vector3d()).x;
            assertTrue(
                    helper,
                    "the head still went to its bone, half a block on: " + from + " → " + to,
                    Math.abs(to - from - 0.5) < 1e-3);
        } finally {
            braid.close();
            physics.close();
        }
        helper.succeed();
    }

    /** Terminated, not only gone: every joint that held it let go, as {@link PhysicsAssetInstance#terminateBody} does. */
    private static void assertTerminated(GameTestHelper helper, PhysicsAssetInstance braid, int body, String what) {
        int held = 0;
        for (int j = 0; j < braid.jointCount(); j++) {
            if (braid.jointParent(j) == body || braid.jointChild(j) == body) {
                assertTrue(helper, what + ": its joint " + j + " let go", braid.joint(j) == null);
                held++;
            }
        }
        assertTrue(helper, what + ": it was held by joints", held > 0);
    }

    /**
     * Gravity Falloff in numbers, on what every simulation shares: a body where its bone is keeps none of its gravity at
     * 1 and half of it at 0.5; turned 60° away from its bone, half of it at 1; past a right angle, all of it.
     */
    @GameTest(template = "empty", batch = "es_gravity_falloff")
    @PrefixGameTestTemplate(false)
    public static void gravityFallsOffAsABodyComesToWhereItsBoneIs(GameTestHelper helper) {
        LevelPhysics physics = physics(helper);
        PhysicsTestModels.Model model = PhysicsTestModels.braid();
        GeneratorSettings settings = new GeneratorSettings();
        settings.minBoneSize = 0.05f;
        PhysicsAsset asset = PhysicsAssetGenerator.generate(model.skeleton(), model.meshes(), settings);
        for (PhysicsBody body : asset.bodies) {
            body.physicsType = body.bone.equals("head") ? PhysicsType.KINEMATIC : PhysicsType.SIMULATED;
            body.gravityFalloff = body.bone.equals("braid_4") ? 0.5f : 1;
        }
        ModelPose pose = bindPose(model);
        Vec3 at = helper.absoluteVec(new Vec3(2.5, 3, 2.5));
        Matrix4d place = new Matrix4d().translation(at.x, at.y, at.z);
        PhysicsAssetInstance braid = PhysicsAssetInstance.create(
                physics.world(), asset, model.skeleton(), pose, place, new PhysicsAssetInstance.Settings());
        try {
            braid.fadeGravity(pose, place);
            assertGravity(helper, braid, "braid_3", 0, "where its bone is, at 1");
            assertGravity(helper, braid, "braid_4", 0.5f, "where its bone is, at 0.5");
            Body body = braid.body(braid.indexOf("braid_3"));
            Vector3d centre = body.position(new Vector3d());
            Quaternionf bone = body.rotation(new Quaternionf());
            body.setTransform(
                    centre.x,
                    centre.y,
                    centre.z,
                    new Quaternionf().rotationZ((float) Math.toRadians(60)).mul(bone));
            braid.fadeGravity(pose, place);
            assertGravity(helper, braid, "braid_3", 0.5f, "turned 60° from its bone");
            body.setTransform(
                    centre.x,
                    centre.y,
                    centre.z,
                    new Quaternionf().rotationZ((float) Math.toRadians(120)).mul(bone));
            braid.fadeGravity(pose, place);
            assertGravity(helper, braid, "braid_3", 1, "turned past a right angle");
        } finally {
            braid.close();
            physics.close();
        }
        helper.succeed();
    }

    /**
     * A body put back on its joint after a step is drawn moving there over the tick, as the step's own result (doc 56
     * §33.10): drawn standing where it was put until the next tick, a stretched cloth chain — put back most ticks while a
     * ragdoll was swung — moved in jumps 20 times a second.
     */
    @GameTest(template = "empty", batch = "es_projection_drawn")
    @PrefixGameTestTemplate(false)
    public static void putBackOnItsJointABodyIsDrawnMovingThere(GameTestHelper helper) {
        PhysicsTestModels.Model model = PhysicsTestModels.braid();
        PhysicsAsset asset = limitedBraid(model, true);
        PhysicsWorld world = PhysicsWorld.create(new WorldDef().gravity(0, 0, 0));
        PhysicsAssetInstance braid = PhysicsAssetInstance.create(
                world,
                asset,
                model.skeleton(),
                bindPose(model),
                new Matrix4d().translation(0, 100, 0),
                new PhysicsAssetInstance.Settings());
        try {
            Body body = braid.body(braid.indexOf("braid_3"));
            Vector3d onJoint = body.position(new Vector3d());
            body.setTransform(onJoint.x + 0.5, onJoint.y, onJoint.z, body.rotation(new Quaternionf()));
            world.beginInterpolationFrame();
            braid.afterStep(1 / 60f);
            Vector3d from = body.renderPosition(0, new Vector3d());
            Vector3d to = body.renderPosition(1, new Vector3d());
            assertTrue(helper, "put back on its joint: " + to.distance(onJoint) + " off", to.distance(onJoint) < 0.01);
            assertTrue(
                    helper,
                    "drawn moving there from where the tick began, not standing there: " + from.distance(to),
                    from.distance(to) > 0.45);
        } finally {
            braid.close();
            world.close();
        }
        helper.succeed();
    }

    /**
     * The angle is put back only where the chain hangs off a body the animation moves (doc 56 §33.10): a braid link bent
     * 60° on its 10° limit, off a head that follows the animation, is turned back onto it; off a head that simulates too —
     * a ragdoll — it is left as the solver and what it rests on have it, where turning it back every tick made a lying
     * ragdoll's clothes twitch.
     */
    @GameTest(template = "empty", batch = "es_projection_angular_animated")
    @PrefixGameTestTemplate(false)
    public static void theAngleIsPutBackOnlyWhereTheChainHangsOffTheAnimation(GameTestHelper helper) {
        PhysicsTestModels.Model model = PhysicsTestModels.braid();
        for (boolean animated : new boolean[] {true, false}) {
            PhysicsAsset asset = limitedBraid(model, animated);
            PhysicsWorld world = PhysicsWorld.create(new WorldDef().gravity(0, 0, 0));
            PhysicsAssetInstance braid = PhysicsAssetInstance.create(
                    world,
                    asset,
                    model.skeleton(),
                    bindPose(model),
                    new Matrix4d().translation(0, 100, 0),
                    new PhysicsAssetInstance.Settings());
            try {
                Body parent = braid.body(braid.indexOf("braid_2"));
                Body child = braid.body(braid.indexOf("braid_3"));
                Quaternionf bind = relative(parent, child);
                Vector3d at = child.position(new Vector3d());
                // about its own origin, where its joint holds it: bent, not pulled off
                child.setTransform(
                        at.x,
                        at.y,
                        at.z,
                        new Quaternionf().rotationZ((float) Math.toRadians(60)).mul(child.rotation(new Quaternionf())));
                braid.afterStep(1 / 60f);
                Quaternionf bent = bind.conjugate(new Quaternionf()).mul(relative(parent, child));
                float angle = (float) Math.toDegrees(2 * Math.acos(Math.min(1, Math.abs(bent.w))));
                if (animated) {
                    assertTrue(helper, "off the animation, turned back onto its limit: " + angle + "°", angle < 20);
                } else {
                    assertTrue(helper, "in a ragdoll, left where it was bent: " + angle + "°", angle > 50);
                }
            } finally {
                braid.close();
                world.close();
            }
        }
        helper.succeed();
    }

    /**
     * The test braid on its head, which follows the animation or simulates too; every joint locked in place, 10° each way
     * and 5° of twist, projected as a generated chain's are.
     */
    private static PhysicsAsset limitedBraid(PhysicsTestModels.Model model, boolean animatedHead) {
        GeneratorSettings settings = new GeneratorSettings();
        settings.minBoneSize = 0.05f;
        PhysicsAsset asset = PhysicsAssetGenerator.generate(model.skeleton(), model.meshes(), settings);
        for (PhysicsBody body : asset.bodies) {
            body.physicsType = body.bone.equals("head") && animatedHead ? PhysicsType.KINEMATIC : PhysicsType.SIMULATED;
        }
        for (PhysicsConstraint constraint : asset.constraints) {
            ConstraintProfile p = constraint.profile;
            p.linearXMotion = p.linearYMotion = p.linearZMotion = JointMotion.LOCKED;
            p.swing1Motion = p.swing2Motion = p.twistMotion = JointMotion.LIMITED;
            p.swing1Limit = p.swing2Limit = 10;
            p.lowerTwistLimit = -5;
            p.upperTwistLimit = 5;
            p.projection = true;
            p.projectionLinearTolerance = 0.05f;
            p.projectionLinearAlpha = 0;
            p.projectionAngularAlpha = 1;
        }
        return asset;
    }

    /** {@code child}'s turn against {@code parent}'s. */
    private static Quaternionf relative(Body parent, Body child) {
        return parent.rotation(new Quaternionf()).conjugate().mul(child.rotation(new Quaternionf()));
    }

    private static void assertGravity(
            GameTestHelper helper, PhysicsAssetInstance bodies, String bone, float wanted, String when) {
        float gravity = bodies.body(bodies.indexOf(bone)).gravityScale();
        assertTrue(
                helper,
                bone + " " + when + ": gravity " + gravity + ", not " + wanted,
                Math.abs(gravity - wanted) < 1e-3f);
    }

    /**
     * Collides With Rigid Bodies off: a body passes through another character's bodies and a box of the level's, and still
     * meets its own character's other bodies — where before it met everything that shared its collision profile. On: it
     * meets them all.
     */
    @GameTest(template = "empty", batch = "es_collides_rigid_bodies")
    @PrefixGameTestTemplate(false)
    public static void meetingNoRigidBodiesABodyPassesThroughOthersAndStillMeetsItsOwn(GameTestHelper helper) {
        PhysicsTestModels.Model model = PhysicsTestModels.braid();
        ModelPose pose = bindPose(model);
        Vector3f below = pose.matrix(model.skeleton().indexOf("head"))
                .getTranslation(new Vector3f())
                .add(0, -0.2f, 0);
        // where that is on braid_1's bone, which its ball is placed on
        AffineInverse.of(pose.matrix(model.skeleton().indexOf("braid_1")), new Matrix4f())
                .transformPosition(below);
        for (boolean meets : new boolean[] {true, false}) {
            // a world of its own: a level's would bring the test area's blocks in, and they push the box too
            PhysicsWorld world = PhysicsWorld.create(new WorldDef().gravity(0, 0, 0));
            // two balls of one character, overlapping: the second's a fifth of a block below the first's
            PhysicsAsset asset = new PhysicsAsset();
            for (String bone : new String[] {"head", "braid_1"}) {
                PhysicsBody body = new PhysicsBody();
                body.bone = bone;
                body.physicsType = PhysicsType.SIMULATED;
                body.collideRigidBodies = meets;
                PhysicsShape ball = PhysicsShape.sphere(0.3f);
                if (bone.equals("braid_1")) {
                    ball.center.set(below);
                }
                body.shapes.add(ball);
                asset.bodies.add(body);
            }
            PhysicsAssetInstance mine = PhysicsAssetInstance.create(
                    world, asset, model.skeleton(), pose, new Matrix4d(), new PhysicsAssetInstance.Settings());
            PhysicsAssetInstance theirs = PhysicsAssetInstance.create(
                    world,
                    asset,
                    model.skeleton(),
                    pose,
                    new Matrix4d().translation(0.15, 0, 0),
                    new PhysicsAssetInstance.Settings());
            Body ball = mine.body(mine.indexOf("head"));
            Vector3d centre = ball.worldCenter(new Vector3d());
            // a box of the characters' own category, as a crate on their collision profile is: Box3D's default filter
            // would put it in terrain's too, which a body meeting no rigid bodies still meets
            Body box =
                    world.createBody(new BodyDef().type(BodyType.DYNAMIC).position(centre.x, centre.y, centre.z + 0.3));
            box.createShape(
                    new ShapeDef().filter(PhysicsAssetInstance.BODY_CATEGORY, ~0L, 0),
                    Geometry.Box.of(0.1f, 0.1f, 0.1f));
            double apart = centre.distance(mine.body(mine.indexOf("braid_1")).worldCenter(new Vector3d()));
            double boxZ = box.position(new Vector3d()).z;
            try {
                for (int i = 0; i < 20; i++) {
                    world.step(1 / 60f, 4);
                }
                Vector3d now = ball.worldCenter(new Vector3d());
                double siblings =
                        now.distance(mine.body(mine.indexOf("braid_1")).worldCenter(new Vector3d()));
                double pushedBox = box.position(new Vector3d()).z - boxZ;
                assertTrue(
                        helper,
                        "meets " + meets + ": its own balls push each other apart, " + apart + " → " + siblings,
                        siblings > apart + 0.05);
                assertTrue(
                        helper,
                        "meets " + meets + ": the other character's push it aside along -x by " + (centre.x - now.x),
                        meets ? centre.x - now.x > 0.05 : Math.abs(centre.x - now.x) < 0.01);
                assertTrue(
                        helper,
                        "meets " + meets + ": the box is pushed along +z by " + pushedBox,
                        meets ? pushedBox > 0.02 : Math.abs(pushedBox) < 0.005);
            } finally {
                theirs.close();
                mine.close();
                world.close();
            }
        }
        helper.succeed();
    }

    // ---- helpers ---------------------------------------------------------------------------------------------------

    /** What MineBox3D's joint {@code index} runs on: its swing 1 limit, and whether its two bodies collide. */
    private static void assertRuns(
            GameTestHelper helper, PhysicsAssetInstance braid, int index, float swing1Degrees, boolean collides) {
        ConstraintJoint joint = braid.joint(index);
        float limit = joint.settings(new ConstraintJointSettings()).swing1Limit;
        String name = braid.jointSource(index).name;
        assertTrue(
                helper,
                name + " runs swing 1 at " + Math.toDegrees(limit) + "°, not " + swing1Degrees,
                Math.abs(limit - Math.toRadians(swing1Degrees)) < 1e-4);
        assertTrue(
                helper, name + "'s bodies collide: " + joint.collideConnected(), joint.collideConnected() == collides);
    }

    private static ModelPose bindPose(PhysicsTestModels.Model model) {
        return bindPose(model.skeleton());
    }

    private static ModelPose bindPose(Skeleton skeleton) {
        LocalPose local = new LocalPose(skeleton.jointCount());
        skeleton.copyBindPoseTo(local);
        ModelPose pose = new ModelPose(skeleton.jointCount());
        pose.computeFrom(skeleton, local);
        return pose;
    }

    private static LevelPhysics physics(GameTestHelper helper) {
        LevelPhysics physics =
                LevelPhysics.create(helper.getLevel(), new WorldDef().gravity(0, LevelPhysics.GRAVITY, 0));
        if (physics == null) {
            helper.fail("Box3D is not available: physics could not start");
        }
        return physics;
    }

    /**
     * How deep the asset bodies go below the floor's top within the area, to a centimetre: the deepest a slab under the top
     * still meets one of them. 0 for less than {@link #SINK}.
     */
    private static double sunk(LevelPhysics physics, GameTestHelper helper, double floorTop, int size) {
        Vec3 corner = helper.absoluteVec(new Vec3(-1, 0, -1));
        float half = (size + 2) / 2f;
        for (double depth = 0.5; depth >= SINK - 1e-6; depth -= 0.01) {
            if (physics.world()
                            .overlapShape(
                                    Geometry.Box.of(half, 0.5f, half),
                                    corner.x + half,
                                    floorTop - depth - 0.5,
                                    corner.z + half,
                                    QueryFilter.only(PhysicsAssetInstance.BODY_CATEGORY),
                                    new Overlaps(16))
                    > 0) {
                return depth;
            }
        }
        return 0;
    }

    /** How deep the asset bodies go into the block whose corner is at (x, y, z), to a centimetre; 0 for less than {@link #SINK}. */
    private static double sunkInto(LevelPhysics physics, double x, double y, double z) {
        for (double depth = 0.45; depth >= SINK - 1e-6; depth -= 0.01) {
            float half = (float) (0.5 - depth);
            if (physics.world()
                            .overlapShape(
                                    Geometry.Box.of(half, half, half),
                                    x + 0.5,
                                    y + 0.5,
                                    z + 0.5,
                                    QueryFilter.only(PhysicsAssetInstance.BODY_CATEGORY),
                                    new Overlaps(16))
                    > 0) {
                return depth;
            }
        }
        return 0;
    }

    /** Which body reaches lowest, by its bounds, and how fast it goes. */
    private static String deepest(PhysicsAssetInstance instance, double floorTop) {
        String name = "";
        double lowest = Double.POSITIVE_INFINITY;
        float[] bounds = new float[6];
        Vector3f v = new Vector3f();
        float speed = 0;
        for (int i = 0; i < instance.bodyCount(); i++) {
            Body body = instance.body(i);
            body.bounds(bounds);
            if (bounds[1] < lowest) {
                lowest = bounds[1];
                name = body.name();
                speed = body.linearVelocity(v).length();
            }
        }
        return name + " bounds bottom " + (lowest - floorTop) + " from the top, at " + speed + " m/s";
    }

    private static float stretch(PhysicsAssetInstance instance) {
        float worst = 0;
        for (int i = 0; i < instance.jointCount(); i++) {
            ConstraintJoint joint = instance.joint(i);
            if (joint != null) {
                worst = Math.max(worst, joint.linearSeparation());
            }
        }
        return worst;
    }

    private static boolean allWhole(PhysicsAssetInstance instance) {
        for (int i = 0; i < instance.jointCount(); i++) {
            if (instance.joint(i) == null) {
                return false;
            }
        }
        return true;
    }

    /** Every joint's angles within its profile's limits, a locked one near nothing. */
    private static void withinLimits(GameTestHelper helper, PhysicsAssetInstance instance) {
        Vector3f angles = new Vector3f();
        for (int i = 0; i < instance.jointCount(); i++) {
            ConstraintJoint joint = instance.joint(i);
            if (joint == null) {
                continue;
            }
            ConstraintProfile p = instance.jointSource(i).profile;
            joint.angles(angles);
            String name = instance.jointSource(i).name;
            within(helper, name + " twist", p.twistMotion, angles.x, p.lowerTwistLimit, p.upperTwistLimit);
            within(helper, name + " swing 1", p.swing1Motion, angles.y, -p.swing1Limit, p.swing1Limit);
            within(helper, name + " swing 2", p.swing2Motion, angles.z, -p.swing2Limit, p.swing2Limit);
        }
    }

    private static void within(
            GameTestHelper helper,
            String what,
            JointMotion motion,
            float radians,
            float lowerDegrees,
            float upperDegrees) {
        if (motion == JointMotion.FREE) {
            return;
        }
        double lower = motion == JointMotion.LOCKED ? 0 : Math.toRadians(lowerDegrees);
        double upper = motion == JointMotion.LOCKED ? 0 : Math.toRadians(upperDegrees);
        assertTrue(
                helper,
                what + " within " + lowerDegrees + "°.." + upperDegrees + "° (" + motion + "): "
                        + Math.toDegrees(radians) + "°",
                radians > lower - PAST_LIMIT && radians < upper + PAST_LIMIT);
    }

    private static void floor(GameTestHelper helper, int x1, int z1) {
        for (int x = -1; x <= x1; x++) {
            for (int y = 0; y <= 7; y++) {
                for (int z = -1; z <= z1; z++) {
                    helper.setBlock(new BlockPos(x, y, z), y == 1 ? Blocks.STONE : Blocks.AIR);
                }
            }
        }
        force(helper, x1, z1, true);
    }

    private static void unforce(GameTestHelper helper, int x1, int z1) {
        force(helper, x1, z1, false);
    }

    private static void force(GameTestHelper helper, int x1, int z1, boolean forced) {
        BlockPos from = helper.absolutePos(new BlockPos(-1, 0, -1));
        BlockPos to = helper.absolutePos(new BlockPos(x1, 0, z1));
        for (int cx = Math.min(from.getX(), to.getX()) >> 4; cx <= Math.max(from.getX(), to.getX()) >> 4; cx++) {
            for (int cz = Math.min(from.getZ(), to.getZ()) >> 4; cz <= Math.max(from.getZ(), to.getZ()) >> 4; cz++) {
                helper.getLevel().setChunkForced(cx, cz, forced);
            }
        }
    }
}
