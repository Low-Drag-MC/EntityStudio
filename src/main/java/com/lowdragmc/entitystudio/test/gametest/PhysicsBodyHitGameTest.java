package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.gui.editor.example.PhysicsAssetExample;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataTypes;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.Collision;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.collision.LineOfSight;
import com.lowdragmc.entitystudio.runtime.collision.OverlapResult;
import com.lowdragmc.entitystudio.runtime.combat.AttackWindow;
import com.lowdragmc.entitystudio.runtime.combat.Attacks;
import com.lowdragmc.entitystudio.runtime.combat.Hit;
import com.lowdragmc.entitystudio.runtime.combat.LevelSweepQuery;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsBody;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.minebox3d.mc.LevelBodies;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.ShapeDef;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * The level's rigid bodies in our queries (doc 56 §19): a crate is met as {@code es:physics_body} on
 * {@code es:physics_actor}'s table — a swing stops at it and counts it a hit, sight stops at it, Minecraft's aim does not
 * meet it — and a script pushes it where it was struck.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PhysicsBodyHitGameTest {

    private PhysicsBodyHitGameTest() {}

    private static final String BATCH = "physics_body_hits";

    /**
     * A crate a block across where it is put: simulated and floating, nothing but a push moving it — or a kinematic body,
     * a deck, which is no crate.
     */
    private static Body crate(GameTestHelper helper, Vec3 at, BodyType type) {
        LevelPhysics physics = LevelPhysics.of(helper.getLevel());
        Body body = physics.createBody(new BodyDef()
                .type(type)
                .position(at.x, at.y, at.z)
                .gravityScale(0f)
                .name("es_test:crate"));
        body.createShape(new ShapeDef().density(200), Geometry.Box.of(0.5f, 0.5f, 0.5f));
        LevelBodies.setPushedByEntities(body, false);
        return body;
    }

    /** A ball a fifth of a block across, swung from wherever the window says. */
    private static AttackWindow.Source ball(Vec3 at) {
        return new AttackWindow.Source() {
            @Override
            public boolean sample(AttackWindow.Sample dest) {
                dest.x = at.x;
                dest.y = at.y;
                dest.z = at.z;
                dest.rotation.identity();
                EsShape.sphere(0.2f).scaled(1f, dest.shape);
                return true;
            }

            @Nullable
            @Override
            public ColliderComponent collider() {
                return null;
            }

            @Override
            public String bone() {
                return "";
            }
        };
    }

    private static List<Hit> swing(Pig attacker, Vec3 from, Vec3 to) {
        return Attacks.by(attacker)
                .named("Shove")
                .source(ball(from))
                .sink(hit -> {})
                .sweep(from, to);
    }

    /**
     * A crate that is a rigid body component (doc 56 §21.7): struck through its collider, its entity is the
     * target and the hit's body is the crate's own, the one a handler pushes; not simulating, it is no crate to push.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 60)
    @PrefixGameTestTemplate(false)
    public static void aRigidBodyCratesHitIsItsEntityAndItsBody(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        CollisionProfiles.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Pig attacker = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 3));
        var crate = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 2, 3));
        MoverPrefabs.giveBody(crate, () -> PhysicsAssetExample.crate("Crate"));
        helper.runAfterDelay(4, () -> {
            var body = ESEntityRuntime.find(crate, RigidBodyComponent.class);
            Vec3 from = attacker.position().add(0, 0.5, 0);
            Vec3 to = from.add(4, 0, 0);
            Hit hit = swing(attacker, from, to).stream()
                    .filter(each -> each.target() == crate)
                    .findFirst()
                    .orElse(null);
            assertTrue(helper, "the crate's entity is struck", hit != null);
            assertTrue(
                    helper,
                    "and the hit's body is its rigid body's",
                    hit.physicsBody() != null && hit.physicsBody() == body.getPhysicsBody());
            body.setSimulatePhysics(false);
            Hit again = swing(attacker, from, to).stream()
                    .filter(each -> each.target() == crate)
                    .findFirst()
                    .orElse(null);
            assertTrue(
                    helper,
                    "not simulating, struck still but no crate to push",
                    again != null && again.physicsBody() == null);
            helper.succeed();
        });
    }

    /**
     * A swing stops at a crate and counts it as the hit: the pig behind is not cut, the crate is named on the
     * hit with nobody as its target, and blocked (doc 56 §19.4 #1, #2). Gone, the pig is cut.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aSwingStopsAtACrateAndCountsItAsTheHit(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        CollisionProfiles.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Pig attacker = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 3));
        Pig behind = ESGameTestHelpers.pig(helper, new BlockPos(6, 2, 3));
        Vec3 from = attacker.position().add(0, 0.5, 0);
        Vec3 to = behind.position().add(0, 0.5, 0);
        Body crate = crate(helper, from.add(to).scale(0.5), BodyType.DYNAMIC);
        try {
            List<Hit> hits = swing(attacker, from, to);
            assertEq(helper, "the crate alone: " + hits, 1, hits.size());
            Hit hit = hits.get(0);
            assertTrue(
                    helper,
                    "it is the crate",
                    hit.physicsBody() != null && hit.physicsBody().body() == crate);
            assertTrue(helper, "nobody is its target", hit.target() == null && hit.targetPart() == null);
            // a crate is no shield: read as one, the window's actions — its Event To Instigator — never ran for it
            assertTrue(
                    helper,
                    "but blocked nothing, and the window's actions run for it",
                    !hit.blocked() && hit.actions().runFor(hit));
            assertEq(
                    helper,
                    "met as a rigid body",
                    CollisionChannels.PHYSICS_BODY_ID,
                    hit.result().objectType());
            assertTrue(
                    helper,
                    "on its near face: " + hit.point(),
                    Math.abs(hit.point().x - (crate.position(new Vector3d()).x - 0.5)) < 0.05);
            assertTrue(helper, "the same crate, the same object", hit.physicsBody() == PhysicsBody.of(crate, null));

            assertTrue(
                    helper,
                    "asked without rigid bodies, the swing goes through to the pig",
                    Collision.sweep(helper.getLevel(), EsShape.sphere(0.2f), Collision.NO_TURN, from, to)
                            .byChannel(CollisionChannels.ATTACK_ID)
                            .world(false)
                            .physicsBodies(false)
                            .ignore(attacker)
                            .multi()
                            .stream()
                            .anyMatch(each -> each.entity() == behind));
        } finally {
            crate.destroy();
        }
        List<Hit> after = swing(attacker, from, to);
        assertTrue(
                helper,
                "with the crate gone the pig is cut: " + after,
                after.size() == 1 && after.get(0).target() == behind);
        helper.succeed();
    }

    /**
     * A crate hides what is behind it — from sight, perception's and the windows' alike (doc 56 §19.4 #4) — but
     * not from Minecraft's aim, which meets crates as MineBox3D has it (§19.4 #3), nor itself when it is what is looked at.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aCrateHidesWhatIsBehindItButNotFromMinecraftsAim(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        CollisionProfiles.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Pig looker = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 3));
        Pig behind = ESGameTestHelpers.pig(helper, new BlockPos(6, 2, 3));
        Vec3 eye = looker.getEyePosition();
        Vec3 there = behind.getBoundingBox().getCenter();
        assertTrue(helper, "in plain sight with nothing between", LineOfSight.clear(helper.getLevel(), eye, there));
        Vec3 middle = eye.add(there).scale(0.5);
        Body crate = crate(helper, middle, BodyType.DYNAMIC);
        try {
            assertTrue(helper, "a crate between hides it", !LineOfSight.clear(helper.getLevel(), eye, there));
            assertTrue(helper, "from Minecraft's line of sight too", !looker.hasLineOfSight(behind));
            PhysicsBody looked = PhysicsBody.of(crate, helper.getLevel());
            assertTrue(
                    helper,
                    "but not itself, looked at through its middle",
                    LineOfSight.clear(helper.getLevel(), eye, middle, null, null, looked));
            LevelBodies.ignoreEntity(crate, behind, true);
            assertTrue(
                    helper,
                    "one that only lets the pig through, a car's body to a rider, still hides it",
                    !LineOfSight.clear(helper.getLevel(), eye, there, looker, behind, null));
            LevelBodies.setIgnoredEntity(crate, behind);
            assertTrue(
                    helper,
                    "one that is part of the pig does not",
                    LineOfSight.clear(helper.getLevel(), eye, there, looker, behind, null)
                            && looker.hasLineOfSight(behind));
            LevelBodies.setIgnoredEntity(crate, looker);
            assertTrue(
                    helper,
                    "nor one that is part of the looker",
                    LineOfSight.clear(helper.getLevel(), eye, there, looker, behind, null));
            LevelBodies.setIgnoredEntity(crate, null);
            List<HitResult> aim = Collision.trace(helper.getLevel(), eye, there)
                    .byChannel(CollisionChannels.VANILLA_AIM_ID)
                    .world(false)
                    .multi();
            assertTrue(
                    helper,
                    "Minecraft's aim does not meet it: " + aim,
                    aim.stream().noneMatch(HitResult::isPhysicsBody));
            List<OverlapResult> found = Collision.overlap(
                            helper.getLevel(), EsShape.sphere(0.6f), Collision.NO_TURN, middle)
                    .byChannel(CollisionChannels.ATTACK_ID)
                    .multi();
            assertTrue(
                    helper,
                    "an overlap finds it: " + found,
                    found.stream().anyMatch(each -> each.physicsBody() == looked));
        } finally {
            crate.destroy();
        }
        helper.succeed();
    }

    /**
     * Add Impulse At Location pushes a crate where it is struck: off its middle it turns as well; with Vel
     * Change its weight is left out — Unreal's {@code AddImpulseAtLocation} and {@code AddImpulse}.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 60)
    @PrefixGameTestTemplate(false)
    public static void anImpulseAtAPointPushesACrateAndTurnsIt(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Vec3 at = helper.absoluteVec(new Vec3(3.5, 6, 3.5));
        Body body = crate(helper, at, BodyType.DYNAMIC);
        PhysicsBody crate = PhysicsBody.of(body, helper.getLevel());
        assertTrue(helper, "it simulates", crate.isSimulatingPhysics());
        float mass = crate.getMass();
        assertEq(helper, "a block of 200 a cube: 200", 200f, mass, 0.5f);
        // on its back face, high up: pushed along +x, turned about z
        crate.addImpulseAtLocation(new Vector3f(mass * 3f, 0f, 0f), new Vector3d(at.x - 0.5, at.y + 0.4, at.z));
        crate.addImpulse(new Vector3f(0f, 0f, 2f), true);
        assertEq(helper, "three blocks a second along x at once", 3f, crate.getPhysicsLinearVelocity().x, 0.01f);
        assertEq(helper, "and two along z, whatever it weighs", 2f, crate.getPhysicsLinearVelocity().z, 0.01f);
        assertTrue(
                helper,
                "turning about z: " + crate.getPhysicsAngularVelocityInRadians(),
                crate.getPhysicsAngularVelocityInRadians().z < -0.5f);
        helper.runAfterDelay(5, () -> {
            try {
                Vec3 now = crate.position();
                assertTrue(helper, "it moved along x: " + (now.x - at.x), now.x - at.x > 0.4);
                assertTrue(helper, "and along z: " + (now.z - at.z), now.z - at.z > 0.25);
            } finally {
                body.destroy();
            }
            helper.succeed();
        });
    }

    /**
     * A crate the blade only grazes is struck and stops nothing: as a wall, a crate stops a swing along its
     * middle line alone (doc 56 §19.8) — a crate at the feet does not end every low swing — and is still a hit.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aCrateTheBladeGrazesIsStruckAndStopsNothing(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        CollisionProfiles.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Pig attacker = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 3));
        Pig behind = ESGameTestHelpers.pig(helper, new BlockPos(6, 2, 3));
        Vec3 from = attacker.position().add(0, 0.5, 0);
        Vec3 to = behind.position().add(0, 0.5, 0);
        // its near face a tenth of a block off the middle line, inside the blade's fifth
        Body crate = crate(helper, from.add(to).scale(0.5).add(0, 0, 0.6), BodyType.DYNAMIC);
        try {
            List<Hit> hits = swing(attacker, from, to);
            assertTrue(
                    helper,
                    "the crate is struck: " + hits,
                    hits.stream()
                            .anyMatch(each -> each.physicsBody() != null
                                    && each.physicsBody().body() == crate));
            assertTrue(
                    helper,
                    "and the pig beyond is cut too: " + hits,
                    hits.stream().anyMatch(each -> each.target() == behind));
        } finally {
            crate.destroy();
        }
        helper.succeed();
    }

    /**
     * A deck is no crate: a kinematic body — a moving platform, a ship's deck — is Unreal's WorldDynamic, not
     * its PhysicsBody, and a swing through it cuts the pig beyond as if it were not there. Met as a crate, a low swing by
     * somebody standing on a deck was cut where it started.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aDeckIsNoCrate(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        CollisionProfiles.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Pig attacker = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 3));
        Pig behind = ESGameTestHelpers.pig(helper, new BlockPos(6, 2, 3));
        Vec3 from = attacker.position().add(0, 0.5, 0);
        Vec3 to = behind.position().add(0, 0.5, 0);
        Body deck = crate(helper, from.add(to).scale(0.5), BodyType.KINEMATIC);
        try {
            List<Hit> hits = swing(attacker, from, to);
            assertTrue(
                    helper,
                    "the pig is cut through it: " + hits,
                    hits.size() == 1
                            && hits.get(0).target() == behind
                            && hits.get(0).physicsBody() == null);
            assertTrue(
                    helper,
                    "and sight goes through it",
                    LineOfSight.clear(
                            helper.getLevel(),
                            attacker.getEyePosition(),
                            behind.getBoundingBox().getCenter()));
        } finally {
            deck.destroy();
        }
        helper.succeed();
    }

    /**
     * A blade that starts inside a crate pushes it away from itself: an overlap's normal faces back at the blade,
     * as a sweep's does — from the target to it, it pulled the crate in.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBladeStartingInsideACrateFacesItAway(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        CollisionProfiles.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Pig attacker = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 3));
        Vec3 middle = attacker.position().add(3, 1, 0);
        Body crate = crate(helper, middle, BodyType.DYNAMIC);
        try {
            // the blade inside the crate's near half, toward the attacker
            Vec3 blade = middle.add(-0.3, 0, 0);
            List<Hit> hits = Attacks.by(attacker)
                    .named("Shove")
                    .source(ball(blade))
                    .sink(hit -> {})
                    .overlap();
            assertEq(helper, "the crate: " + hits, 1, hits.size());
            Vector3f normal = hits.get(0).normal();
            assertTrue(helper, "facing back at the blade, toward the attacker: " + normal, normal.x < -0.9f);
        } finally {
            crate.destroy();
        }
        helper.succeed();
    }

    /**
     * Pushes leave a kinematic body be — Unreal's {@code IsBodyDynamic} — while a velocity may be set on it,
     * Unreal's {@code IsRigidBody}: pushed by a velocity change, a kinematic deck drifted at it for good.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void pushesLeaveAKinematicBodyBeButItsVelocityMayBeSet(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Vec3 at = helper.absoluteVec(new Vec3(3.5, 6, 3.5));
        Body body = crate(helper, at, BodyType.KINEMATIC);
        try {
            PhysicsBody deck = PhysicsBody.of(body, helper.getLevel());
            assertTrue(helper, "it does not simulate", !deck.isSimulatingPhysics());
            deck.addImpulse(new Vector3f(3f, 0f, 0f), true);
            deck.addImpulseAtLocation(new Vector3f(600f, 0f, 0f), new Vector3d(at.x, at.y, at.z));
            deck.addAngularImpulseInRadians(new Vector3f(0f, 2f, 0f), true);
            assertEq(
                    helper,
                    "no push moved it",
                    0f,
                    deck.getPhysicsLinearVelocity().length(),
                    1e-6f);
            assertEq(
                    helper,
                    "nor turned it",
                    0f,
                    deck.getPhysicsAngularVelocityInRadians().length(),
                    1e-6f);
            deck.setPhysicsLinearVelocity(new Vector3f(0f, 0f, 1.5f), false);
            assertEq(helper, "a velocity set is set", 1.5f, deck.getPhysicsLinearVelocity().z, 1e-5f);
        } finally {
            body.destroy();
        }
        helper.succeed();
    }

    /**
     * A crate between the blade and a reported point is found — what refuses a client's report through a crate
     * the client never had ({@code AttackWindow.admit}): an unsynced crate is the server's alone.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aCrateBetweenTheBladeAndAReportedPointIsFound(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        CollisionProfiles.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Pig attacker = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 3));
        Vec3 blade = attacker.position().add(0.5, 0.6, 0);
        Vec3 point = attacker.position().add(4.5, 0.6, 0);
        var query = new LevelSweepQuery(helper.getLevel(), CollisionChannels.ATTACK_ID, List.of(), null);
        assertTrue(helper, "nothing between", !query.rigidBodyBetween(blade, point));
        Body deck = crate(helper, attacker.position().add(2.5, 0.6, 0), BodyType.KINEMATIC);
        assertTrue(helper, "a deck between does not count", !query.rigidBodyBetween(blade, point));
        deck.destroy();
        Body crate = crate(helper, attacker.position().add(2.5, 0.6, 0), BodyType.DYNAMIC);
        try {
            assertTrue(helper, "a crate between is found", query.rigidBodyBetween(blade, point));
            assertTrue(
                    helper,
                    "one past the point is not",
                    !query.rigidBodyBetween(blade, attacker.position().add(1.5, 0.6, 0)));
        } finally {
            crate.destroy();
        }
        helper.succeed();
    }

    /**
     * A hit on a synced crate goes over the network as the crate, by MineBox3D's number for it, as Unreal sends a
     * physics actor; one nobody else has goes as only where it was met.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 40)
    @PrefixGameTestTemplate(false)
    public static void aHitOnASyncedCrateIsReadBackAsTheCrate(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Vec3 at = helper.absoluteVec(new Vec3(3.5, 6, 3.5));
        Body synced = crate(helper, at, BodyType.KINEMATIC);
        LevelBodies.setSynced(synced, true);
        Body alone = crate(helper, at.add(0, 2, 0), BodyType.KINEMATIC);
        helper.runAfterDelay(3, () -> {
            try {
                for (Body body : List.of(synced, alone)) {
                    PhysicsBody crate = PhysicsBody.of(body, helper.getLevel());
                    HitResult hit = HitResult.found(crate, at.add(-3, 0, 0), true);
                    CompoundTag wire = new CompoundTag();
                    TargetDataTypes.writeHit(hit, wire);
                    HitResult back = TargetDataTypes.readHit(wire, helper.getLevel());
                    if (body == synced) {
                        assertTrue(helper, "a synced crate has a number: " + crate.networkId(), crate.networkId() >= 0);
                        assertTrue(helper, "and is read back as itself", back.physicsBody() == crate);
                    } else {
                        assertTrue(helper, "one nobody else has is read back as none", back.physicsBody() == null);
                    }
                    assertEq(helper, "where it was met either way", hit.impactPoint(), back.impactPoint());
                }
            } finally {
                synced.destroy();
                alone.destroy();
            }
            helper.succeed();
        });
    }
}
