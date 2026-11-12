package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.gui.editor.example.PhysicsAssetExample;
import com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent;
import com.lowdragmc.entitystudio.runtime.collision.CanBeCharacterBase;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.RigidBodyInteraction;
import com.lowdragmc.entitystudio.runtime.movement.base.MineBox3DBodyKind;
import com.lowdragmc.entitystudio.runtime.physics.LevelPhysicsScene;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.minebox3d.mc.LevelBodies;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.mc.entity.EntityCollisions;
import com.lowdragmc.minebox3d.mc.entity.StepUpOn;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.Shape;
import com.lowdragmc.minebox3d.physics.ShapeDef;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;
import org.joml.Vector3d;

/**
 * <b>Can Character Step Up On</b> (MineBox3D doc 04 §11.2 #1, as Unreal's Mover): a vanilla mob and a body set to push walk
 * up the seesaw from its grounded end; a low crate whose collider says no is pushed along and one that says yes is stepped
 * onto; an owner answers as Unreal's pawn, asked of every part that does not say no itself.
 *
 * <p>The floor's top is at y = 2. Armor stands given a player's step (theirs is 0), walked by their motion set each tick.
 */
@GameTestHolder(EntityStudio.MODID)
public final class StepUpOnGameTest {

    private static final String BATCH = "es_step_up_on";
    private static final double FLOOR = 2;
    private static final double WALK = 0.15;

    private StepUpOnGameTest() {}

    private static boolean available(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable() || LevelPhysicsScene.of(helper.getLevel()) == null) {
            helper.fail("no level physics: MineBox3D did not load");
            return false;
        }
        return true;
    }

    private static StudioEntity carrying(GameTestHelper helper, BlockPos at, Supplier<ESObject> prefab) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), at);
        assertTrue(helper, "the tree built", MoverPrefabs.giveBody(entity, prefab) != null);
        return entity;
    }

    private static RigidBodyComponent rigidBody(StudioEntity entity) {
        return ESEntityRuntime.instance(entity, MoverPrefabs.MOUNT)
                .root()
                .getComponentInChildren(RigidBodyComponent.class);
    }

    private static ArmorStand stand(GameTestHelper helper, double x, double z) {
        ArmorStand stand = helper.spawn(EntityType.ARMOR_STAND, new Vec3(x, FLOOR, z));
        stand.getAttribute(Attributes.STEP_HEIGHT).setBaseValue(0.6);
        return stand;
    }

    private static double feet(GameTestHelper helper, Entity entity) {
        return entity.getY() - helper.absoluteVec(Vec3.ZERO).y - FLOOR;
    }

    /** A crate 0.4 high and 3 kg, a rigid body of one collider that says {@code stepUpOn}. */
    private static ESObject lowCrate(CanBeCharacterBase stepUpOn) {
        ESObject root = new ESObject("LowCrate");
        ColliderComponent box = new ColliderComponent();
        box.shape().kind = EsShape.Kind.BOX;
        box.shape().halfExtents.set(0.3f, 0.2f, 0.3f);
        box.offset().set(0f, 0.2f, 0f);
        box.setProfile(CollisionProfiles.PHYSICS_ACTOR);
        box.setCanCharacterStepUpOn(stepUpOn);
        root.addComponent(box);
        RigidBodyComponent body = new RigidBodyComponent();
        body.setMassOverrideInKg(3, true);
        root.addComponent(body);
        return root;
    }

    /**
     * The seesaw's board tipped about its hinge (across it: z) till its west end is a few millimetres off the floor — turned
     * from how it lies, which the hinge holds it to (its entity may face either way).
     */
    private static void tipWest(StudioEntity seesaw) {
        Body board = rigidBody(seesaw).currentBody();
        // about the hinge, which is the board's middle, SEESAW_HEIGHT above the body's origin (its entity, at the foot)
        org.joml.Vector3f up = new org.joml.Vector3f(0, PhysicsAssetExample.SEESAW_HEIGHT, 0);
        Quaternionf was = board.rotation(new Quaternionf());
        Vector3d hinge = board.position(new Vector3d()).add(was.transform(new org.joml.Vector3f(up)));
        Quaternionf turned = new Quaternionf().rotationAxis(0.2f, 0, 0, 1).mul(was);
        org.joml.Vector3f toHinge = turned.transform(new org.joml.Vector3f(up));
        board.setTransform(hinge.x - toHinge.x, hinge.y - toHinge.y, hinge.z - toHinge.z, turned, true);
        board.setLinearVelocity(0, 0, 0);
        board.setAngularVelocity(0, 0, 0);
    }

    /** How far up the board's east end points: the sine of its tip, whichever way its entity faces. */
    private static float eastEndUp(StudioEntity seesaw) {
        org.joml.Vector3f along =
                rigidBody(seesaw).currentBody().rotation(new Quaternionf()).transform(new org.joml.Vector3f(1, 0, 0));
        return along.x >= 0 ? along.y : -along.y;
    }

    /**
     * ⭐ The user's seesaw: from its grounded end a vanilla mob walks up the board, and so does a body whose mover pushes
     * with its body shape — both through Minecraft's move, whose step-up used to give way to a push for any moving body.
     */
    @GameTest(template = "empty", batch = BATCH + "_seesaw", timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void aVanillaMobAndABodySetToPushWalkUpTheSeesaw(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity forStand = carrying(helper, new BlockPos(4, 2, 2), () -> PhysicsAssetExample.seesaw("Seesaw"));
        StudioEntity forBody = carrying(helper, new BlockPos(4, 2, 6), () -> PhysicsAssetExample.seesaw("Seesaw"));
        ArmorStand stand = stand(helper, 0.8, 2.5);
        StudioEntity walker = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(0, 2, 6));
        walker.setPos(helper.absoluteVec(new Vec3(0.8, FLOOR, 6.5)));
        CharacterMovementComponent mover =
                MoverPrefabs.give(walker, m -> m.setRigidBodies(RigidBodyInteraction.PUSHES));
        boolean[] walking = {false};
        double[] highest = new double[2];
        helper.onEachTick(() -> {
            if (!walking[0]) {
                return;
            }
            stand.setDeltaMovement(WALK, stand.getDeltaMovement().y, 0);
            mover.addInputVector(1f, 0f, 0f);
            highest[0] = Math.max(highest[0], feet(helper, stand));
            highest[1] = Math.max(highest[1], feet(helper, walker));
        });
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(
                        helper, "standing", stand.tickCount > 2 && walker.tickCount > 2 && mover.isGrounded()))
                .thenExecute(() -> {
                    tipWest(forStand);
                    tipWest(forBody);
                })
                .thenExecuteAfter(5, () -> {
                    assertTrue(
                            helper,
                            "the boards lie tipped, west end down: " + eastEndUp(forStand) + ", " + eastEndUp(forBody),
                            eastEndUp(forStand) > 0.15f && eastEndUp(forBody) > 0.15f);
                    walking[0] = true;
                })
                .thenExecuteAfter(40, () -> {
                    walking[0] = false;
                    assertTrue(
                            helper,
                            "the vanilla mob walked up the board: highest feet " + highest[0],
                            highest[0] > 0.45);
                    assertTrue(
                            helper, "and so did the body set to push: highest feet " + highest[1], highest[1] > 0.45);
                    stand.discard();
                    walker.discard();
                    helper.succeed();
                });
    }

    /** A low light crate: stepped onto by a vanilla mob when its collider says yes, pushed along when it says no. */
    @GameTest(template = "empty", batch = BATCH + "_crate", timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void aLowCrateThatSaysNoIsPushedAndOneThatSaysYesIsSteppedOnto(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        // x from 4.2 to 4.8
        StudioEntity onto = carrying(helper, new BlockPos(4, 2, 2), () -> lowCrate(CanBeCharacterBase.YES));
        StudioEntity pushed = carrying(helper, new BlockPos(4, 2, 6), () -> lowCrate(CanBeCharacterBase.NO));
        ArmorStand stepper = stand(helper, 2.6, 2.5);
        ArmorStand pusher = stand(helper, 2.6, 6.5);
        boolean[] walking = {false};
        double[] highest = new double[2];
        double[] start = new double[2];
        double[] ontoWhenOn = {Double.NaN};
        helper.onEachTick(() -> {
            if (!walking[0]) {
                return;
            }
            stepper.setDeltaMovement(WALK, stepper.getDeltaMovement().y, 0);
            pusher.setDeltaMovement(WALK, pusher.getDeltaMovement().y, 0);
            highest[0] = Math.max(highest[0], feet(helper, stepper));
            highest[1] = Math.max(highest[1], feet(helper, pusher));
            if (Double.isNaN(ontoWhenOn[0]) && highest[0] > 0.35) {
                ontoWhenOn[0] = rigidBody(onto).currentBody().position(new Vector3d()).x - start[0];
            }
        });
        helper.startSequence()
                .thenWaitUntil(() ->
                        assertTrue(helper, "standing, the crates down", stepper.tickCount > 2 && pusher.tickCount > 20))
                .thenExecute(() -> {
                    start[0] = rigidBody(onto).currentBody().position(new Vector3d()).x;
                    start[1] = rigidBody(pushed).currentBody().position(new Vector3d()).x;
                    walking[0] = true;
                })
                .thenExecuteAfter(25, () -> {
                    walking[0] = false;
                    double went = rigidBody(pushed).currentBody().position(new Vector3d()).x - start[1];
                    assertTrue(
                            helper,
                            "stepped onto the crate that says yes: highest feet " + highest[0],
                            highest[0] > 0.35);
                    assertTrue(
                            helper,
                            "without pushing it first: it had gone " + ontoWhenOn[0],
                            Math.abs(ontoWhenOn[0]) < 0.1);
                    assertTrue(helper, "not onto the one that says no: highest feet " + highest[1], highest[1] < 0.05);
                    assertTrue(helper, "it pushed that one along: " + went, went > 0.3);
                    stepper.discard();
                    pusher.discard();
                    helper.succeed();
                });
    }

    /**
     * An owner answers as Unreal's pawn ({@code APawn::CanBeBaseForCharacter}): a living entity's own box no, an entity
     * without a body shape yes, one with as its body shape says. Through MineBox3D it is asked of every part that does not
     * say no itself, as Unreal asks the actor after the component: a part set to yes of a character is not stepped onto.
     */
    @GameTest(template = "empty", batch = BATCH + "_owner", timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void anOwnerAnswersAsUnrealsPawn(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        ArmorStand mob = stand(helper, 1.5, 1.5);
        StudioEntity prop = carrying(helper, new BlockPos(3, 2, 1), () -> new ESObject("Prop"));
        StudioEntity character = carrying(helper, new BlockPos(5, 2, 1), () -> {
            ESObject root = new ESObject("Character");
            root.addComponent(new CharacterMovementComponent());
            root.addComponent(new BodyShapeComponent());
            return root;
        });
        BodyShapeComponent shape = ESEntityRuntime.instance(character, MoverPrefabs.MOUNT)
                .root()
                .getComponentInChildren(BodyShapeComponent.class);
        assertTrue(
                helper,
                "a living entity's own box says no, a character's capsule",
                !MineBox3DBodyKind.canBeBaseForCharacter(mob));
        assertTrue(
                helper,
                "an entity without a body shape says yes, an actor",
                MineBox3DBodyKind.canBeBaseForCharacter(prop));
        assertTrue(helper, "a body shape says no by default", !MineBox3DBodyKind.canBeBaseForCharacter(character));
        // through MineBox3D: a shape of a body that is a part of the character (the entity its body never meets)
        Vec3 at = helper.absoluteVec(new Vec3(6.5, 4, 3.5));
        Body part = LevelPhysics.of(helper.getLevel()).createBody(new BodyDef().position(at.x, at.y, at.z));
        Shape owned = part.createShape(new ShapeDef(), Geometry.Box.of(0.25f, 0.25f, 0.25f));
        LevelBodies.setIgnoredEntity(part, character);
        for (StepUpOn says : new StepUpOn[] {StepUpOn.YES, StepUpOn.OWNER}) {
            EntityCollisions.setStepUpOn(owned, says);
            assertTrue(
                    helper,
                    "a part of a character that says " + says + ": no, as its owner says",
                    !EntityCollisions.canStepUpOnto(owned, mob));
        }
        shape.setCanCharacterStepUpOn(CanBeCharacterBase.YES);
        assertTrue(helper, "its body shape set to yes: yes", EntityCollisions.canStepUpOnto(owned, mob));
        shape.setCanCharacterStepUpOn(CanBeCharacterBase.OWNER);
        assertTrue(
                helper, "set to its owner's own answer: yes, an actor's", EntityCollisions.canStepUpOnto(owned, mob));
        EntityCollisions.setStepUpOn(owned, StepUpOn.NO);
        assertTrue(helper, "but a part that says no: no", !EntityCollisions.canStepUpOnto(owned, mob));
        EntityCollisions.setStepUpOn(owned, StepUpOn.YES);
        shape.setCanCharacterStepUpOn(CanBeCharacterBase.NO);
        LevelBodies.setIgnoredEntity(part, prop);
        assertTrue(helper, "a part of a prop: yes", EntityCollisions.canStepUpOnto(owned, mob));
        LevelBodies.setIgnoredEntity(part, mob);
        assertTrue(
                helper,
                "a part of an entity this mod does not carry: no say, so yes",
                EntityCollisions.canStepUpOnto(owned, prop));
        part.destroy();
        mob.discard();
        helper.succeed();
    }
}
