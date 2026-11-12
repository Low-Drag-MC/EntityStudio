package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.gui.editor.example.PhysicsAssetExample;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.physics.LevelPhysicsScene;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsConstraintComponent;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * <b>The physics example's props</b> (doc 56 §21.11.3): what each is for happens — the lamp post stays bent where it was
 * pushed, the turnstile turns at its motor's speed.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PhysicsPropsGameTest {

    private static final String BATCH = "es_physics_props";

    private PhysicsPropsGameTest() {}

    private static boolean available(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable() || LevelPhysicsScene.of(helper.getLevel()) == null) {
            helper.fail("no level physics: MineBox3D did not load");
            return false;
        }
        return true;
    }

    private static StudioEntity carrying(GameTestHelper helper, BlockPos at, Supplier<ESObject> prefab) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), at);
        PrefabInstance tree = MoverPrefabs.giveBody(entity, prefab);
        assertTrue(helper, "the tree built", tree != null);
        return entity;
    }

    private static ESObject root(StudioEntity entity) {
        return ESEntityRuntime.instance(entity, MoverPrefabs.MOUNT).root();
    }

    private static RigidBodyComponent body(StudioEntity entity, String object) {
        ESObject root = root(entity);
        return (object == null ? root : root.findAllByName(object).getFirst()).getComponent(RigidBodyComponent.class);
    }

    private static PhysicsConstraintComponent joint(StudioEntity entity, String object) {
        return root(entity).findAllByName(object).getFirst().getComponent(PhysicsConstraintComponent.class);
    }

    /** A small block that does not simulate: it goes where its entity is put and pushes what it meets. */
    private static ESObject pusher() {
        ESObject root = new ESObject("Pusher");
        ColliderComponent box = new ColliderComponent();
        box.shape().kind = EsShape.Kind.BOX;
        box.shape().halfExtents.set(0.2f, 0.2f, 0.2f);
        box.setProfile(CollisionProfiles.PHYSICS_ACTOR);
        root.addComponent(box);
        RigidBodyComponent body = new RigidBodyComponent();
        body.setSimulatePhysics(false);
        root.addComponent(body);
        return root;
    }

    /** How far the post leans from upright, degrees. */
    private static double lean(StudioEntity post) {
        Vector3f up = body(post, null).currentBody().rotation(new Quaternionf()).transform(new Vector3f(0, 1, 0));
        return Math.toDegrees(Math.acos(Math.min(1f, up.y)));
    }

    /**
     * ⭐ The lamp post: standing, it stands; knocked over hard, the plastic one stays leaning where it came to rest — and
     * says so — while the same post without plasticity stands up again.
     */
    @GameTest(template = "empty", batch = BATCH + "_post", timeoutTicks = 140)
    @PrefixGameTestTemplate(false)
    public static void theLampPostStaysBentWhereItWasLeft(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity bends = carrying(helper, new BlockPos(2, 2, 3), () -> PhysicsAssetExample.bentPost("Post", true));
        StudioEntity springs =
                carrying(helper, new BlockPos(6, 2, 3), () -> PhysicsAssetExample.bentPost("Post", false));
        List<PhysicsConstraintComponent.PlasticDeformation> heard = new ArrayList<>();
        double[] rested = new double[1];
        helper.runAfterDelay(
                3, () -> PhysicsConstraintComponent.ON_PLASTIC_DEFORMATION.listen(joint(bends, "Foot"), heard::add));
        helper.runAfterDelay(30, () -> {
            for (StudioEntity post : List.of(bends, springs)) {
                assertTrue(helper, "it stands: " + lean(post) + "°", lean(post) < 3);
            }
            assertTrue(helper, "not bent by standing: " + heard.size(), heard.isEmpty());
        });
        // walked into, as a player's body does: a body that does not simulate, moved through where the post stands at a
        // player's chest, then taken away
        List<StudioEntity> pushers = new ArrayList<>();
        helper.runAfterDelay(30, () -> {
            for (StudioEntity post : List.of(bends, springs)) {
                StudioEntity pusher = carrying(helper, new BlockPos(0, 4, 0), PhysicsPropsGameTest::pusher);
                pusher.setPos(post.getX() - 0.6, post.getY() + 1.3, post.getZ());
                pushers.add(pusher);
            }
        });
        for (int tick = 32; tick <= 46; tick++) {
            helper.runAfterDelay(tick, () -> {
                for (StudioEntity pusher : pushers) {
                    pusher.setPos(pusher.getX() + 0.12, pusher.getY(), pusher.getZ());
                }
            });
        }
        helper.runAfterDelay(47, () -> {
            assertTrue(
                    helper,
                    "pushed over: " + lean(bends) + "°, " + lean(springs) + "°",
                    lean(bends) > 25 && lean(springs) > 25);
            pushers.forEach(StudioEntity::discard);
        });
        helper.runAfterDelay(80, () -> rested[0] = lean(bends));
        helper.runAfterDelay(110, () -> {
            assertTrue(
                    helper,
                    "the plastic post stays leaning (" + rested[0] + "° → " + lean(bends) + "°), the other "
                            + "stood up again (" + lean(springs) + "°)",
                    rested[0] > 20 && Math.abs(lean(bends) - rested[0]) < 3 && lean(springs) < 3);
            assertTrue(helper, "and said it was bent", !heard.isEmpty());
            helper.succeed();
        });
    }

    /** ⭐ The turnstile: its motor turns it about the upright at its speed, and nothing else moves it. */
    @GameTest(template = "empty", batch = BATCH + "_turnstile", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void theTurnstileTurnsAtItsMotorsSpeed(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity turnstile =
                carrying(helper, new BlockPos(4, 2, 4), () -> PhysicsAssetExample.turnstile("Turnstile"));
        Vector3d[] from = new Vector3d[1];
        helper.runAfterDelay(
                5, () -> from[0] = body(turnstile, null).currentBody().position(new Vector3d()));
        helper.runAfterDelay(45, () -> {
            RigidBodyComponent arms = body(turnstile, null);
            Vector3f spin = arms.getPhysicsAngularVelocityInDegrees();
            assertTrue(
                    helper,
                    "a quarter turn a second about the upright: " + spin,
                    Math.abs(Math.abs(spin.y) - PhysicsAssetExample.TURNSTILE_SPEED) < 9
                            && Math.abs(spin.x) < 2
                            && Math.abs(spin.z) < 2);
            double moved = arms.currentBody().position(new Vector3d()).distance(from[0]);
            assertTrue(helper, "turning where it stands: moved " + moved, moved < 0.02);
            helper.succeed();
        });
    }

    /**
     * ⭐ The turnstile held by a block in its arms' way stops against it — and asleep there, a motor does not wake a body —
     * and turns again at its speed once the block is gone (the user, 11-08: 「没东西挡的话都转」).
     */
    @GameTest(template = "empty", batch = BATCH + "_turnstile_block", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void theTurnstileHeldByABlockTurnsAgainOnceItIsGone(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        // a corner its arms sweep through a few degrees on
        BlockPos post = new BlockPos(5, 3, 5);
        helper.setBlock(post, net.minecraft.world.level.block.Blocks.STONE);
        StudioEntity turnstile =
                carrying(helper, new BlockPos(4, 2, 4), () -> PhysicsAssetExample.turnstile("Turnstile"));
        helper.runAfterDelay(40, () -> {
            float spin = body(turnstile, null).getPhysicsAngularVelocityInDegrees().y;
            helper.setBlock(post, net.minecraft.world.level.block.Blocks.AIR);
            assertTrue(helper, "held by the block: " + spin, Math.abs(spin) < 1);
        });
        helper.runAfterDelay(70, () -> {
            float spin = body(turnstile, null).getPhysicsAngularVelocityInDegrees().y;
            assertTrue(
                    helper,
                    "turning again: " + spin,
                    Math.abs(Math.abs(spin) - PhysicsAssetExample.TURNSTILE_SPEED) < 9);
            helper.succeed();
        });
    }

    /**
     * ⭐ The turnstile held by a body that does not simulate — a player's proxy is one — stops against it, and turns again
     * at its speed once the body moves off.
     */
    @GameTest(template = "empty", batch = BATCH + "_turnstile_held", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void theTurnstileHeldByABodyTurnsAgainOnceItMovesOff(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity turnstile =
                carrying(helper, new BlockPos(4, 2, 4), () -> PhysicsAssetExample.turnstile("Turnstile"));
        StudioEntity pusher = carrying(helper, new BlockPos(0, 4, 0), PhysicsPropsGameTest::pusher);
        pusher.setNoGravity(true);
        // in its arms' sweep, at their height, off both of them as they start
        Vec3 at = helper.absoluteVec(new Vec3(5.6, 3.05, 5.6));
        pusher.setPos(at.x, at.y, at.z);
        helper.runAfterDelay(40, () -> {
            float spin = body(turnstile, null).getPhysicsAngularVelocityInDegrees().y;
            pusher.setPos(pusher.getX(), pusher.getY() + 3, pusher.getZ());
            if (Math.abs(spin) >= 1) {
                pusher.discard();
            }
            assertTrue(helper, "held by the body: " + spin, Math.abs(spin) < 1);
        });
        helper.runAfterDelay(70, () -> {
            float spin = body(turnstile, null).getPhysicsAngularVelocityInDegrees().y;
            pusher.discard();
            assertTrue(
                    helper,
                    "turning again: " + spin,
                    Math.abs(Math.abs(spin) - PhysicsAssetExample.TURNSTILE_SPEED) < 9);
            helper.succeed();
        });
    }

    /**
     * ⭐ The seesaw (doc 61): standing on one end, a body the physics moves tips it down; a body the default mover moves
     * stands on it as on a wall, and it stays level.
     */
    @GameTest(template = "empty", batch = BATCH + "_seesaw", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void theSeesawTipsUnderABodyThePhysicsMoves(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity tipped = carrying(helper, new BlockPos(3, 2, 2), () -> PhysicsAssetExample.seesaw("Seesaw"));
        StudioEntity level = carrying(helper, new BlockPos(3, 2, 6), () -> PhysicsAssetExample.seesaw("Seesaw"));
        StudioEntity physical = standingOn(helper, 2.5, true);
        StudioEntity swept = standingOn(helper, 6.5, false);
        helper.runAfterDelay(60, () -> {
            float down = eastEnd(tipped);
            float still = eastEnd(level);
            assertTrue(helper, "the one under a body the physics moves tipped its way: " + down, down < -0.14f);
            assertTrue(helper, "the other stays level: " + still, Math.abs(still) < 0.035f);
            physical.discard();
            swept.discard();
            helper.succeed();
        });
    }

    /** A body with a mover over a seesaw's east end, its physics backend on or not. */
    private static StudioEntity standingOn(GameTestHelper helper, double z, boolean physicsBackend) {
        StudioEntity walker = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(5, 3, (int) z));
        walker.setPos(helper.absoluteVec(new Vec3(5.5, 3.0, z)));
        MoverPrefabs.give(
                walker,
                mover -> mover.setRigidBodies(
                        physicsBackend
                                ? com.lowdragmc.entitystudio.runtime.movement.RigidBodyInteraction.PHYSICS
                                : com.lowdragmc.entitystudio.runtime.movement.RigidBodyInteraction.WALLS));
        return walker;
    }

    /** How far up the board's east end points, in the world (its entity may face either way): the sine of its tip. */
    private static float eastEnd(StudioEntity seesaw) {
        Vector3f along =
                body(seesaw, null).currentBody().rotation(new Quaternionf()).transform(new Vector3f(1, 0, 0));
        return along.x >= 0 ? along.y : -along.y;
    }
}
