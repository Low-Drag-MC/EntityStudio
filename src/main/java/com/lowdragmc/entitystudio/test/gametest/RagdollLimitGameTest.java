package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.physics.LevelPhysicsScene;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsAssetInstance;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsScene;
import com.lowdragmc.minebox3d.physics.BodyType;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * <b>A level's limit on moving ragdolls</b> (doc 56 §20.13): past it, the slowest of those down a while is held where it
 * lies, and of those all just down the first to fall — static, still, still drawn where they lie, weighing what they did —
 * a body with only an arm simulating is no ragdoll and never held, a push lets a held one go, down again as the newest, so
 * the next oldest is held instead, and room again lets the held one go. ⚠️ A batch each: the limit is the level's, and
 * the ragdolls of tests running beside it in the same level would be counted and held too.
 */
@GameTestHolder(EntityStudio.MODID)
public final class RagdollLimitGameTest {

    private static final String BATCH = "es_ragdoll_limit";
    private static final double FLOOR = 2;

    private RagdollLimitGameTest() {}

    private static PoseSourcePhysicsGameTest.Rig ragdoll(GameTestHelper helper, LevelPhysicsScene scene, double x) {
        PhysicsTestModels.Model model = PhysicsTestModels.blockHumanoid();
        Vec3 at = helper.absoluteVec(new Vec3(x, FLOOR + 3, 3.5));
        PoseSourcePhysicsGameTest.Rig rig = new PoseSourcePhysicsGameTest.Rig(model, at.x, at.y, at.z);
        rig.place.rotateZ((float) Math.toRadians(60));
        rig.physics.setScene(scene);
        rig.physics.setPhysicsAsset(PoseSourcePhysicsGameTest.assetOf(model));
        return rig;
    }

    /**
     * ⭐ Two may move; three fall one after another, beside a fourth with only an arm let go. The first is held — its root
     * body static, its pose still — the arm never; pushed, the first moves again and the second is held instead.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void pastTheLimitTheFirstToFallIsHeldUntilItIsPushed(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        LevelPhysicsScene scene = LevelPhysicsScene.of(helper.getLevel());
        if (scene == null) {
            helper.fail("no level physics: MineBox3D did not load");
            return;
        }
        PoseSourcePhysicsGameTest.Rig first = ragdoll(helper, scene, 0.5);
        PoseSourcePhysicsGameTest.Rig second = ragdoll(helper, scene, 2.5);
        PoseSourcePhysicsGameTest.Rig third = ragdoll(helper, scene, 4.5);
        PoseSourcePhysicsGameTest.Rig arm = ragdoll(helper, scene, 6.5);
        List<PoseSourcePhysicsGameTest.Rig> rigs = List.of(first, second, third, arm);
        Runnable end = () -> {
            scene.setMovingRagdollLimit(-1);
            rigs.forEach(rig -> rig.physics.term());
        };
        scene.setMovingRagdollLimit(2);
        helper.onEachTick(() -> checked(helper, end, () -> rigs.forEach(PoseSourcePhysicsGameTest.Rig::evaluate)));
        arm.physics.setBodySimulatePhysics("leftArm", true);
        first.physics.setSimulatePhysics(true);
        float[] mass = {first.physics.mass()};
        helper.runAfterDelay(2, () -> second.physics.setSimulatePhysics(true));
        helper.runAfterDelay(4, () -> third.physics.setSimulatePhysics(true));
        Vector3d[] heldHead = new Vector3d[1];
        helper.runAfterDelay(
                7,
                () -> checked(helper, end, () -> {
                    assertTrue(
                            helper,
                            "the first to fall is held, the other two move: " + states(rigs),
                            first.physics.isHeld() && !second.physics.isHeld() && !third.physics.isHeld());
                    assertTrue(
                            helper,
                            "an arm let go is no ragdoll, and is not held: " + states(rigs),
                            arm.physics.ragdoll() == PhysicsScene.Ragdoll.NONE && !arm.physics.isHeld());
                    PhysicsAssetInstance bodies = first.physics.instance();
                    assertTrue(
                            helper,
                            "a held body is static, and still simulating as the pose and the API see it",
                            bodies.body(bodies.indexOf("body")).type() == BodyType.STATIC
                                    && first.physics.isSimulatingPhysics(null)
                                    && first.physics.isBlending());
                    // ⚠️ static, Box3D weighs it nothing: what a script reads of it is its rest mass
                    assertTrue(
                            helper,
                            "held, it weighs what it did: " + mass[0] + " kg, now " + first.physics.mass(),
                            mass[0] > 0 && Math.abs(first.physics.mass() - mass[0]) < mass[0] * 1e-3f);
                    heldHead[0] = first.boneInWorld("head");
                }));
        helper.runAfterDelay(
                10,
                () -> checked(helper, end, () -> {
                    Vector3d head = first.boneInWorld("head");
                    assertTrue(
                            helper,
                            "held, its pose stays where it lies: " + heldHead[0] + " → " + head,
                            head.distance(heldHead[0]) < 1e-6);
                    assertTrue(
                            helper,
                            "and the two moving are falling",
                            second.physics.ragdoll() == PhysicsScene.Ragdoll.MOVING
                                    && third.physics.ragdoll() == PhysicsScene.Ragdoll.MOVING);
                    first.physics.addImpulse(new Vector3f(0, 0, 3), null, true);
                    assertTrue(
                            helper,
                            "a push lets it go at once",
                            !first.physics.isHeld()
                                    && first.physics
                                                    .instance()
                                                    .body(first.physics
                                                            .instance()
                                                            .indexOf("body"))
                                                    .type()
                                            == BodyType.DYNAMIC);
                }));
        helper.runAfterDelay(
                13,
                () -> checked(helper, end, () -> {
                    assertTrue(
                            helper,
                            "pushed, it is the newest down: the second is held instead: " + states(rigs),
                            !first.physics.isHeld() && second.physics.isHeld() && !third.physics.isHeld());
                    Vector3d head = first.boneInWorld("head");
                    assertTrue(
                            helper,
                            "and the first moves again: " + heldHead[0] + " → " + head,
                            head.distance(heldHead[0]) > 0.02);
                    // room again: the one held is let go, or one held in mid-air would hang there after the rest came
                    // to rest
                    scene.setMovingRagdollLimit(3);
                }));
        helper.runAfterDelay(
                15,
                () -> checked(helper, end, () -> {
                    assertTrue(
                            helper,
                            "with room again none is held: " + states(rigs),
                            !first.physics.isHeld() && !second.physics.isHeld() && !third.physics.isHeld());
                    end.run();
                    helper.succeed();
                }));
    }

    /**
     * ⭐ Down over a second, the slowest is held, not the first added: three drift without gravity at 6, 3 and 1 a
     * second; with room for three, a fourth falls — slower still in its first tick, but new, so it falls on.
     */
    @GameTest(template = "empty", batch = BATCH + "_speed", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void pastTheLimitTheSlowestIsHeldButNotOneJustDown(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        LevelPhysicsScene scene = LevelPhysicsScene.of(helper.getLevel());
        if (scene == null) {
            helper.fail("no level physics: MineBox3D did not load");
            return;
        }
        PoseSourcePhysicsGameTest.Rig fast = ragdoll(helper, scene, 0.5);
        PoseSourcePhysicsGameTest.Rig middle = ragdoll(helper, scene, 2.5);
        PoseSourcePhysicsGameTest.Rig slow = ragdoll(helper, scene, 4.5);
        PoseSourcePhysicsGameTest.Rig fresh = ragdoll(helper, scene, 6.5);
        List<PoseSourcePhysicsGameTest.Rig> rigs = List.of(fast, middle, slow, fresh);
        Runnable end = () -> {
            scene.setMovingRagdollLimit(-1);
            rigs.forEach(rig -> rig.physics.term());
        };
        scene.setMovingRagdollLimit(0);
        helper.onEachTick(() -> checked(helper, end, () -> rigs.forEach(PoseSourcePhysicsGameTest.Rig::evaluate)));
        float[] speeds = {6, 3, 1};
        for (int i = 0; i < speeds.length; i++) {
            PoseSourcePhysicsGameTest.Rig rig = rigs.get(i);
            rig.physics.setSimulatePhysics(true);
            rig.physics.setEnableGravity(false);
            rig.physics.setAllPhysicsLinearVelocity(new Vector3f(0, 0, speeds[i]), false);
        }
        helper.runAfterDelay(
                24,
                () -> checked(helper, end, () -> {
                    assertTrue(
                            helper,
                            "the three drift, none held: " + states(rigs),
                            !fast.physics.isHeld()
                                    && !middle.physics.isHeld()
                                    && !slow.physics.isHeld()
                                    && slow.physics.ragdoll() == PhysicsScene.Ragdoll.MOVING);
                    assertTrue(
                            helper,
                            "the slow one still drifts at about 1: " + slow.physics.ragdollSpeed(),
                            slow.physics.ragdollSpeed() > 0.5f
                                    && slow.physics.ragdollSpeed() < fast.physics.ragdollSpeed());
                    scene.setMovingRagdollLimit(3);
                    fresh.physics.setSimulatePhysics(true);
                }));
        helper.runAfterDelay(
                27,
                () -> checked(helper, end, () -> {
                    assertTrue(
                            helper,
                            "the slowest of those down a while is held — not the first added, nor the one just down: "
                                    + states(rigs),
                            slow.physics.isHeld()
                                    && !fast.physics.isHeld()
                                    && !middle.physics.isHeld()
                                    && !fresh.physics.isHeld());
                    assertTrue(
                            helper,
                            "and the one just down falls",
                            fresh.physics.ragdoll() == PhysicsScene.Ragdoll.MOVING);
                    end.run();
                    helper.succeed();
                }));
    }

    /**
     * ⭐ A held ragdoll that stops being one by a path that does not let it go first — Update Joints From Animation on, its
     * joints driven to an angle: an active ragdoll, one getting up — is let go, not left static for good.
     */
    @GameTest(template = "empty", batch = BATCH + "_none", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aHeldRagdollThatStopsBeingOneIsLetGo(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        LevelPhysicsScene scene = LevelPhysicsScene.of(helper.getLevel());
        if (scene == null) {
            helper.fail("no level physics: MineBox3D did not load");
            return;
        }
        PoseSourcePhysicsGameTest.Rig first = ragdoll(helper, scene, 1.5);
        PoseSourcePhysicsGameTest.Rig second = ragdoll(helper, scene, 4.5);
        List<PoseSourcePhysicsGameTest.Rig> rigs = List.of(first, second);
        Runnable end = () -> {
            scene.setMovingRagdollLimit(-1);
            rigs.forEach(rig -> rig.physics.term());
        };
        scene.setMovingRagdollLimit(1);
        helper.onEachTick(() -> checked(helper, end, () -> rigs.forEach(PoseSourcePhysicsGameTest.Rig::evaluate)));
        first.physics.setSimulatePhysics(true);
        // driven to an angle already: Update Joints From Animation alone is what makes it no ragdoll
        first.physics.setAllMotorsAngularPositionDrive(true, true, false);
        helper.runAfterDelay(2, () -> second.physics.setSimulatePhysics(true));
        helper.runAfterDelay(
                5,
                () -> checked(helper, end, () -> {
                    assertTrue(helper, "the first is held: " + states(rigs), first.physics.isHeld());
                    first.physics.setUpdateJointsFromAnimation(true);
                }));
        helper.runAfterDelay(
                8,
                () -> checked(helper, end, () -> {
                    PhysicsAssetInstance bodies = first.physics.instance();
                    assertTrue(
                            helper,
                            "no ragdoll now, and let go: " + states(rigs),
                            first.physics.ragdoll() == PhysicsScene.Ragdoll.NONE
                                    && !first.physics.isHeld()
                                    && bodies.body(bodies.indexOf("body")).type() == BodyType.DYNAMIC);
                    end.run();
                    helper.succeed();
                }));
    }

    private static String states(List<PoseSourcePhysicsGameTest.Rig> rigs) {
        StringBuilder text = new StringBuilder();
        for (PoseSourcePhysicsGameTest.Rig rig : rigs) {
            text.append(rig.physics.ragdoll()).append(rig.physics.isHeld() ? "/held " : " ");
        }
        return text.toString().trim();
    }

    /** A check that fails ends the rigs and puts the limit back first: the level outlives the test. */
    private static void checked(GameTestHelper helper, Runnable end, Runnable check) {
        try {
            check.run();
        } catch (RuntimeException | AssertionError e) {
            end.run();
            throw e;
        }
    }
}
