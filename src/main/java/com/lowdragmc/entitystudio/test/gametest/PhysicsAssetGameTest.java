package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.core.physics.PhysicalMaterial;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsType;
import com.lowdragmc.entitystudio.core.physics.gen.GeneratorSettings;
import com.lowdragmc.entitystudio.core.physics.gen.PhysicsAssetGenerator;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.runtime.asset.PhysicalMaterialCodec;
import com.lowdragmc.entitystudio.runtime.asset.PhysicsAssetCodec;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsAssetInstance;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.ConstraintJoint;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.Overlaps;
import com.lowdragmc.minebox3d.physics.QueryFilter;
import com.lowdragmc.minebox3d.physics.WorldDef;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Matrix4d;
import org.joml.Vector3d;
import org.joml.Vector3f;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

/**
 * <b>Physics assets on MineBox3D</b> (doc 56 §17.8, the 2a gate): a generated humanoid dropped on blocks lands in one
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

    private PhysicsAssetGameTest() {
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void physicsAssetsAndMaterialsAreAssetsOnBothSides(GameTestHelper helper) {
        assertTrue(helper, "the physics asset kind is registered", ESAssetKinds.byId(ESAssetKinds.PHYSICS_ASSET_ID)
                == ESAssetKinds.PHYSICS_ASSET && !ESAssetKinds.PHYSICS_ASSET.isClientOnly()
                && PhysicsAssetCodec.TYPE.equals(ESAssetKinds.PHYSICS_ASSET.fileType()));
        assertTrue(helper, "and the physical material", ESAssetKinds.byId(ESAssetKinds.PHYSICAL_MATERIAL_ID)
                == ESAssetKinds.PHYSICAL_MATERIAL && !ESAssetKinds.PHYSICAL_MATERIAL.isClientOnly());
        PhysicsTestModels.Model model = PhysicsTestModels.blockHumanoid();
        PhysicsAsset asset = PhysicsAssetGenerator.generate(model.skeleton(), model.meshes(), new GeneratorSettings());
        assertTrue(helper, "an asset decodes through its kind as it was written",
                asset.equals(ESAssetKinds.PHYSICS_ASSET.decode("test", PhysicsAssetCodec.write(asset))));
        PhysicalMaterial ice = new PhysicalMaterial();
        ice.friction = 0.02f;
        assertTrue(helper, "and a material", ice.equals(ESAssetKinds.PHYSICAL_MATERIAL.decode("test",
                PhysicalMaterialCodec.write(ice))));
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A ragdoll lands in one piece</b>: the block humanoid, generated with its boxes and its humanoid joints, dropped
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
        Matrix4d modelToWorld = new Matrix4d().translation(feet.x, feet.y, feet.z).rotateX(-0.5);
        PhysicsAssetInstance ragdoll = PhysicsAssetInstance.create(physics.world(), asset, model.skeleton(), bindPose(model),
                modelToWorld, new PhysicsAssetInstance.Settings());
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
                // landing at 7.6 m/s a limb dips in for a step, as in any engine without continuous collision for it; it must
                // not go through, and at rest it stands on the floor
                assertTrue(helper, "nothing went through the floor: " + worst[0] + " at " + where[0], worst[0] < THROUGH);
                double resting = sunk(physics, helper, floorTop, 7);
                assertTrue(helper, "at rest nothing is in the floor: " + resting + ", " + deepest(ragdoll, floorTop),
                        resting < SINK);
                // contacts are found once a step: at the level's 60 Hz a hard landing presses a limb in and stretches its joint
                // for a moment (8 cm and 8.5 cm here; 4 cm and 1.8 cm at 120 Hz — doc 56 §17.10), which UE's projection (on,
                // 5 cm) puts back; they must not come apart, and at rest they hold
                assertTrue(helper, "no joint came apart, even landing: " + worst[1], worst[1] < STRETCH_LANDING);
                float holding = stretch(ragdoll);
                assertTrue(helper, "at rest every joint holds: " + holding, holding < STRETCH);
                Vector3d at = new Vector3d();
                Vector3f v = new Vector3f();
                for (int i = 0; i < ragdoll.bodyCount(); i++) {
                    Body body = ragdoll.body(i);
                    body.position(at).sub(feet.x, feet.y, feet.z);
                    assertTrue(helper, body.name() + " fell, near where it was dropped: " + at,
                            at.y < 2 && Math.abs(at.x) < 3 && Math.abs(at.z) < 3);
                    assertTrue(helper, body.name() + " at rest: " + body.linearVelocity(v), body.linearVelocity(v).length() < 0.1f);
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
     * ⭐⭐ <b>A braid meets the world</b>: the head kinematic, carried across a block at the braid's height — the braid is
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
        PhysicsAssetInstance braid = PhysicsAssetInstance.create(physics.world(), asset, model.skeleton(), pose,
                new Matrix4d().translation(start.x, start.y, start.z), new PhysicsAssetInstance.Settings());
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
                assertTrue(helper, "the braid lies on the block, at least three segments on its top:" + where, onTop >= 3);
                withinLimits(helper, braid);
            } finally {
                braid.close();
                physics.close();
                unforce(helper, 7, 5);
            }
            helper.succeed();
        });
    }

    // ---- helpers ---------------------------------------------------------------------------------------------------

    private static ModelPose bindPose(PhysicsTestModels.Model model) {
        LocalPose local = new LocalPose(model.skeleton().jointCount());
        model.skeleton().copyBindPoseTo(local);
        ModelPose pose = new ModelPose(model.skeleton().jointCount());
        pose.computeFrom(model.skeleton(), local);
        return pose;
    }

    private static LevelPhysics physics(GameTestHelper helper) {
        LevelPhysics physics = LevelPhysics.create(helper.getLevel(), new WorldDef().gravity(0, LevelPhysics.GRAVITY, 0));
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
            if (physics.world().overlapShape(Geometry.Box.of(half, 0.5f, half), corner.x + half, floorTop - depth - 0.5,
                    corner.z + half, QueryFilter.only(PhysicsAssetInstance.BODY_CATEGORY), new Overlaps(16)) > 0) {
                return depth;
            }
        }
        return 0;
    }

    /** How deep the asset bodies go into the block whose corner is at (x, y, z), to a centimetre; 0 for less than {@link #SINK}. */
    private static double sunkInto(LevelPhysics physics, double x, double y, double z) {
        for (double depth = 0.45; depth >= SINK - 1e-6; depth -= 0.01) {
            float half = (float) (0.5 - depth);
            if (physics.world().overlapShape(Geometry.Box.of(half, half, half), x + 0.5, y + 0.5, z + 0.5,
                    QueryFilter.only(PhysicsAssetInstance.BODY_CATEGORY), new Overlaps(16)) > 0) {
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

    private static void within(GameTestHelper helper, String what, JointMotion motion, float radians, float lowerDegrees,
                               float upperDegrees) {
        if (motion == JointMotion.FREE) {
            return;
        }
        double lower = motion == JointMotion.LOCKED ? 0 : Math.toRadians(lowerDegrees);
        double upper = motion == JointMotion.LOCKED ? 0 : Math.toRadians(upperDegrees);
        assertTrue(helper, what + " within " + lowerDegrees + "°.." + upperDegrees + "° (" + motion + "): "
                + Math.toDegrees(radians) + "°", radians > lower - PAST_LIMIT && radians < upper + PAST_LIMIT);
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
