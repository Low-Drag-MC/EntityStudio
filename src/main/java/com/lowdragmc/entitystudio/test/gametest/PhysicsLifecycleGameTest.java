package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.SpringSetting;
import com.lowdragmc.entitystudio.gui.editor.example.PhysicsAssetExample;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.physics.LevelPhysicsScene;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsConstraintComponent;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.ConstraintJoint;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * What rigid bodies and constraints leave behind, and what they keep (doc 56 §21.11.4): removed, their native
 * bodies and joints go; saved, a constraint comes back as it ran; and on a living host a root body follows.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PhysicsLifecycleGameTest {

    private static final String BATCH = "es_physics_lifecycle";

    private PhysicsLifecycleGameTest() {}

    private static boolean available(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable() || LevelPhysicsScene.of(helper.getLevel()) == null) {
            helper.fail("no level physics: MineBox3D did not load");
            return false;
        }
        return true;
    }

    private static <T extends Entity> T carrying(GameTestHelper helper, T entity, Supplier<ESObject> prefab) {
        PrefabInstance tree = MoverPrefabs.giveBody(entity, prefab);
        assertTrue(helper, "the tree built", tree != null);
        return entity;
    }

    private static <T> T component(Entity entity, String object, Class<T> type) {
        ESObject root = ESEntityRuntime.instance(entity, MoverPrefabs.MOUNT).root();
        return (object == null ? root : root.findAllByName(object).getFirst()).getComponent(type);
    }

    /**
     * Removed, an entity's rigid bodies, its constraints' joints and the static body a joint to the world holds go with
     * it.
     */
    @GameTest(template = "empty", batch = BATCH + "_removed", timeoutTicks = 60)
    @PrefixGameTestTemplate(false)
    public static void removedItsBodiesAndJointsGo(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity crate = carrying(
                helper,
                helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 3)),
                () -> PhysicsAssetExample.lidCrate("LidCrate"));
        StudioEntity post = carrying(
                helper,
                helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(5, 2, 3)),
                () -> PhysicsAssetExample.bentPost("Post", true));
        List<Body> bodies = new ArrayList<>();
        List<ConstraintJoint> joints = new ArrayList<>();
        helper.runAfterDelay(5, () -> {
            bodies.add(component(crate, null, RigidBodyComponent.class).currentBody());
            bodies.add(component(crate, "Lid", RigidBodyComponent.class).currentBody());
            bodies.add(component(post, null, RigidBodyComponent.class).currentBody());
            joints.add(
                    component(crate, "Hinge", PhysicsConstraintComponent.class).joint());
            ConstraintJoint foot =
                    component(post, "Foot", PhysicsConstraintComponent.class).joint();
            joints.add(foot);
            // the world's end: a static body made where the joint is
            bodies.add(foot == null ? null : foot.bodyA());
            assertTrue(
                    helper,
                    "all made: " + bodies + " " + joints,
                    !bodies.contains(null)
                            && !joints.contains(null)
                            && bodies.get(3).type() == BodyType.STATIC);
            crate.discard();
            post.discard();
        });
        helper.runAfterDelay(8, () -> {
            for (Body body : bodies) {
                assertTrue(helper, "body " + body.name() + " went with its entity", !body.isValid());
            }
            for (ConstraintJoint joint : joints) {
                assertTrue(helper, "and so did its joint", !joint.isValid());
            }
            helper.succeed();
        });
    }

    /**
     * Saved and read back, a constraint is as it ran — what a script set of its drives, targets, plasticity and
     * projection, the profile not the prefab's — and still broken. (A prefab's is read on every load: only the entity's save
     * knows what changed.)
     */
    @GameTest(template = "empty", batch = BATCH + "_saved", timeoutTicks = 60)
    @PrefixGameTestTemplate(false)
    public static void aSavedConstraintComesBackAsItRan(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity crate = carrying(
                helper,
                helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 2, 3)),
                () -> PhysicsAssetExample.lidCrate("LidCrate"));
        ConstraintProfile[] ran = new ConstraintProfile[1];
        StudioEntity[] loaded = new StudioEntity[1];
        helper.runAfterDelay(5, () -> {
            PhysicsConstraintComponent hinge = component(crate, "Hinge", PhysicsConstraintComponent.class);
            assertTrue(helper, "made", hinge.joint() != null);
            hinge.setAngularDriveParams(SpringSetting.physical(500, 20), 100);
            hinge.setAngularOrientationTarget(new Vector3f(30, 0, 0));
            hinge.setLinearPlasticity(true, 0.3f, ConstraintProfile.PlasticityType.GROW);
            hinge.setProjectionParams(0.5f, 0.25f, 0.1f, 90);
            hinge.breakConstraint();
            ran[0] = hinge.profile().copy();
            CompoundTag saved = crate.saveWithoutId(new CompoundTag());
            crate.discard();
            StudioEntity copy = ESEntities.STUDIO_ENTITY.get().create(helper.getLevel());
            copy.load(saved);
            helper.getLevel().addFreshEntity(copy);
            loaded[0] = copy;
        });
        helper.runAfterDelay(12, () -> {
            PhysicsConstraintComponent hinge = component(loaded[0], "Hinge", PhysicsConstraintComponent.class);
            assertTrue(helper, "its profile as it ran", hinge.profile().equals(ran[0]));
            assertTrue(helper, "and still broken, no joint made", hinge.isBroken() && hinge.joint() == null);
            helper.succeed();
        });
    }

    /**
     * On a living host a root body does not move the entity: it is kinematic and follows the entity where vanilla puts
     * it (doc 56 §21.7; a knocked-down body taking the entity over was dropped, doc 56 §22 — as in Unreal, that is the
     * game's own script).
     */
    @GameTest(template = "empty", batch = BATCH + "_living", timeoutTicks = 60)
    @PrefixGameTestTemplate(false)
    public static void aRigidBodyOnALivingHostFollowsIt(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = carrying(
                helper, ESGameTestHelpers.pig(helper, new BlockPos(3, 2, 3)), () -> PhysicsAssetExample.crate("Crate"));
        pig.setNoAi(true);
        helper.runAfterDelay(4, () -> {
            RigidBodyComponent body = component(pig, null, RigidBodyComponent.class);
            assertTrue(
                    helper,
                    "kinematic on a pig, not moving it",
                    body.currentBody() != null
                            && body.currentBody().type() == BodyType.KINEMATIC
                            && !body.drivesEntity());
            pig.setPos(pig.getX() + 2, pig.getY(), pig.getZ());
        });
        helper.runAfterDelay(8, () -> {
            Vector3d at =
                    component(pig, null, RigidBodyComponent.class).currentBody().position(new Vector3d());
            assertTrue(
                    helper,
                    "it went where the pig was put: " + at + " / " + pig.position(),
                    pig.position().distanceToSqr(at.x, at.y, at.z) < 0.01);
            helper.succeed();
        });
    }
}
