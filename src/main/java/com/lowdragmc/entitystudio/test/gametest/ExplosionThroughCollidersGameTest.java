package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.ColliderPartEntity;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.ShapeDef;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

/**
 * A vanilla blast past colliders (doc 83 §14): what blocks {@code es:visibility} stops its damage and knockback as a
 * block does, ray by ray; its own source's colliders and a collider that lets sight through stop nothing.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ExplosionThroughCollidersGameTest {

    // a batch each: a batch's tests stand a few blocks apart, and a wall of one is across another's rays
    private static final String BATCH = "es_explosion_colliders";

    /** The wall stands across x = 4, z 3 to 6, y 2 to 5 ({@link SightThroughCollidersGameTest#wall}). */
    private static final Vec3 WALL = new Vec3(4.0, 2.0, 4.5);

    /** The same wall as a car's body: a shape of a rigid body, of the physics actors' preset, hanging where it is put. */
    private static final ResourceLocation BODY_WALL =
            ResourceLocation.fromNamespaceAndPath("estest", "explosion_body_wall");

    /** Four blocks square and a fiftieth of a block thick, its top two blocks and a hundredth over where it stands. */
    private static final ResourceLocation THIN_FLOOR =
            ResourceLocation.fromNamespaceAndPath("estest", "explosion_thin_floor");

    static {
        Prefabs.register(THIN_FLOOR, () -> {
            ESObject floor = new ESObject("floor");
            ColliderComponent collider = new ColliderComponent();
            collider.shape().kind = EsShape.Kind.BOX;
            collider.shape().halfExtents.set(2f, 0.01f, 2f);
            collider.offset().set(0f, 2f, 0f);
            collider.setProfile(CollisionProfiles.BLOCK_ALL);
            floor.addComponent(collider);
            return floor;
        });
        Prefabs.register(BODY_WALL, () -> {
            ESObject root = new ESObject("body");
            RigidBodyComponent rigid = new RigidBodyComponent();
            rigid.setEnableGravity(false);
            root.addComponent(rigid);
            ESObject wall = new ESObject("wall");
            ColliderComponent collider = new ColliderComponent();
            collider.shape().kind = EsShape.Kind.BOX;
            collider.shape().halfExtents.set(0.25f, 1.5f, 1.5f);
            // a hair off the floor, which a body would rest on
            collider.offset().set(0f, 1.55f, 0f);
            collider.setProfile(CollisionProfiles.PHYSICS_ACTOR);
            wall.addComponent(collider);
            root.addChild(wall);
            return root;
        });
    }

    private ExplosionThroughCollidersGameTest() {}

    @GameTest(template = "empty", batch = BATCH + "_car", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aCarsBodyShieldsFromABlastToo(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig behind = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(6, 2, 4));
        Vec3 blast = helper.absoluteVec(new Vec3(1.5, 2.5, 4.5));
        ColliderComponent[] wall = new ColliderComponent[1];
        StudioEntity body = StudioEntities.spawn(
                helper.getLevel(),
                BODY_WALL,
                helper.absoluteVec(WALL),
                new Quaternionf(),
                StudioEntities.Options.DEFAULT,
                tree -> wall[0] = tree.root().getComponentInChildren(ColliderComponent.class));
        assertTrue(helper, "the wall is in", body != null && wall[0] != null);
        helper.startSequence()
                .thenWaitUntil(
                        () -> assertTrue(helper, "a rigid body's shape", RigidBodyComponent.holding(wall[0]) != null))
                .thenWaitUntil(() -> assertTrue(
                        helper, "none of it seen behind the body", Explosion.getSeenPercent(blast, behind) == 0f))
                .thenExecute(body::discard)
                .thenWaitUntil(
                        () -> assertTrue(helper, "gone, all of it seen", Explosion.getSeenPercent(blast, behind) == 1f))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aWallShieldsWhatIsBehindItFromABlast(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        ServerLevel level = helper.getLevel();
        Pig behind = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(6, 2, 4));
        Pig past = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(6, 2, 0));
        // from a blast at z 6.5 the wall's end at z 6 is across this one's rays: about a third pass it
        Pig edge = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(6, 2, 5));
        Vec3 blast = helper.absoluteVec(new Vec3(1.5, 2.5, 4.5));
        Vec3 offEdge = helper.absoluteVec(new Vec3(1.5, 2.5, 6.5));
        assertTrue(helper, "all of it seen with nothing between", Explosion.getSeenPercent(blast, behind) == 1f);
        ColliderComponent wall = SightThroughCollidersGameTest.wall(helper, WALL);
        Entity body = wall.host();
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(
                        helper, "none of it seen behind the wall", Explosion.getSeenPercent(blast, behind) == 0f))
                .thenExecute(() -> {
                    float part = Explosion.getSeenPercent(offEdge, edge);
                    assertTrue(helper, "ray by ray: part of one at its edge, " + part, part > 0f && part < 1f);
                    float pastSeen = Explosion.getSeenPercent(blast, past);
                    assertTrue(helper, "all of one past its end, " + pastSeen, pastSeen == 1f);
                    float before = behind.getHealth();
                    float pastBefore = past.getHealth();
                    level.explode(null, blast.x, blast.y, blast.z, 4f, Level.ExplosionInteraction.NONE);
                    // vanilla's floor: a body in reach behind a block still takes one
                    assertTrue(
                            helper,
                            "behind it only the least a blast in reach does, took " + (before - behind.getHealth()),
                            before - behind.getHealth() <= 1f);
                    assertTrue(
                            helper,
                            "nor is it pushed",
                            behind.getDeltaMovement().horizontalDistance() < 1.0E-6);
                    assertTrue(helper, "past its end hurt", pastBefore - past.getHealth() > 2f);
                    assertTrue(helper, "and pushed", past.getDeltaMovement().horizontalDistance() > 0.01);
                    wall.setResponse(CollisionChannels.VISIBILITY_ID, ChannelResponse.IGNORE);
                })
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "one that lets sight through stops nothing",
                        Explosion.getSeenPercent(blast, behind) == 1f))
                .thenExecute(body::discard)
                .thenSucceed();
    }

    /**
     * A part is its owner: a blast reaching a body's exposed part goes through the body's own colliders, the part's
     * among them, as it reaches the body. Rays from the part's far side cross its own sphere; a pig behind it is
     * shielded by the same sphere.
     */
    @GameTest(template = "empty", batch = BATCH + "_part", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aPartIsNotShieldedByItsOwnCollider(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        ColliderGameTest.mounted(helper, pig, collider -> {
            collider.setExposePartEntity(true);
            collider.setProfile(CollisionProfiles.BLOCK_ALL);
        });
        Vec3 blast = pig.position().add(-3.0, 1.0, 0.0);
        Pig behind = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(6, 2, 4));
        helper.startSequence()
                .thenWaitUntil(() -> {
                    ESGameTestHelpers.tick(pig);
                    assertTrue(helper, "the part is out", part(helper, pig) != null);
                })
                .thenExecute(() -> {
                    try {
                        float seen = Explosion.getSeenPercent(blast, part(helper, pig));
                        assertTrue(helper, "all of the part seen, " + seen, seen == 1f);
                        assertTrue(helper, "and of its owner", Explosion.getSeenPercent(blast, pig) == 1f);
                        float past = Explosion.getSeenPercent(blast, behind);
                        assertTrue(helper, "what is behind it shielded, " + past, past < 1f);
                    } finally {
                        pig.discard();
                        behind.discard();
                    }
                })
                .thenSucceed();
    }

    /** A crate of the level's physics, no entity's and nowhere near a roof, shields as the car's body does. */
    @GameTest(template = "empty", batch = BATCH + "_crate", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aCrateShieldsFromABlast(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        LevelPhysics physics = LevelPhysics.of(helper.getLevel());
        if (physics == null) {
            helper.fail("no level physics: Box3D did not start");
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig behind = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(6, 2, 4));
        Vec3 blast = helper.absoluteVec(new Vec3(1.5, 2.5, 4.5));
        Vec3 between = helper.absoluteVec(new Vec3(4.0, 2.55, 4.5));
        Body crate = physics.createBody(new BodyDef()
                .type(BodyType.DYNAMIC)
                .gravityScale(0)
                .enableSleep(false)
                .position(between.x, between.y, between.z)
                .name("es_test:crate"));
        crate.createShape(new ShapeDef().density(200), Geometry.Box.of(0.5f, 0.5f, 0.5f));
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(
                        helper, "none of it seen behind the crate", Explosion.getSeenPercent(blast, behind) == 0f))
                .thenExecute(crate::destroy)
                .thenWaitUntil(
                        () -> assertTrue(helper, "gone, all of it seen", Explosion.getSeenPercent(blast, behind) == 1f))
                .thenSucceed();
    }

    /**
     * A blast a two-hundredth of a block over a thin floor of a model: what is under the floor is behind it. Within a
     * tenth of the middle counting as reached, as sight does, it would not be.
     */
    @GameTest(template = "empty", batch = BATCH + "_floor", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aBlastJustOverAThinFloorIsShieldedByIt(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig under = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(4, 2, 4));
        ColliderComponent[] floor = new ColliderComponent[1];
        StudioEntity body = StudioEntities.spawn(
                helper.getLevel(),
                THIN_FLOOR,
                helper.absoluteVec(new Vec3(4.5, 2.0, 4.5)),
                new Quaternionf(),
                StudioEntities.Options.DEFAULT,
                tree -> floor[0] = tree.root().getComponentInChildren(ColliderComponent.class));
        assertTrue(helper, "the floor is in", body != null && floor[0] != null);
        Vec3 blast = helper.absoluteVec(new Vec3(4.5, 4.015, 4.5));
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "its volume is in the world", floor[0].isInWorld()))
                .thenIdle(1)
                .thenExecute(() -> {
                    float seen = Explosion.getSeenPercent(blast, under);
                    assertTrue(helper, "none of it seen under the floor, " + seen, seen == 0f);
                    body.discard();
                })
                .thenSucceed();
    }

    @Nullable
    private static Entity part(GameTestHelper helper, Pig pig) {
        AABB around = pig.getBoundingBox().inflate(1.0);
        return helper.getLevel().getEntities((Entity) null, around, e -> e instanceof ColliderPartEntity).stream()
                .findFirst()
                .orElse(null);
    }

    /**
     * A blast from the wall's own entity, its middle inside the wall: the wall shields nothing from it. Outside a blast,
     * asked by itself, the same rays are stopped — the source was the blast's alone.
     */
    @GameTest(template = "empty", batch = BATCH + "_source", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aBlastFromTheWallItselfIsNotShieldedByIt(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        ServerLevel level = helper.getLevel();
        Pig pig = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(6, 2, 4));
        ColliderComponent wall = SightThroughCollidersGameTest.wall(helper, WALL);
        Entity body = wall.host();
        Vec3 inside = helper.absoluteVec(new Vec3(4.0, 3.0, 4.5));
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "the wall in place: hidden from its middle",
                        Explosion.getSeenPercent(inside, pig) == 0f))
                .thenExecute(() -> {
                    float before = pig.getHealth();
                    level.explode(body, inside.x, inside.y, inside.z, 2f, Level.ExplosionInteraction.NONE);
                    assertTrue(
                            helper,
                            "hurt by its blast, took " + (before - pig.getHealth()),
                            before - pig.getHealth() > 2f);
                    assertTrue(helper, "and pushed", pig.getDeltaMovement().horizontalDistance() > 0.01);
                    assertTrue(
                            helper,
                            "the source forgotten once the blast is over",
                            Explosion.getSeenPercent(inside, pig) == 0f);
                })
                .thenExecute(body::discard)
                .thenSucceed();
    }
}
