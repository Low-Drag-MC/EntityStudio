package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.BaseRef;
import com.lowdragmc.entitystudio.core.movement.MovementBase;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.event.ESEvents;
import com.lowdragmc.entitystudio.runtime.movement.BasedRiders;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent.BasedMovementApplied;
import com.lowdragmc.entitystudio.runtime.movement.base.BasedMovementLibrary;
import com.lowdragmc.entitystudio.runtime.movement.base.EntityBaseKind;
import com.lowdragmc.entitystudio.runtime.movement.base.MovementBaseKinds;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.test.gametest.TestPlatforms.Platform;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.AddNode;
import com.lowdragmc.kilagraph.graph.core.PortIds;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.entity.vehicle.Minecart;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector2f;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * What a script and a Java caller can ask about the base a body stands on (doc 58-4): the mover's Get Movement
 * Base and the velocities, On Based Movement Applied, Supports Based Movement, and Unreal's {@code UBasedMovementUtils}
 * as Based Movement Library.
 */
@GameTestHolder(EntityStudio.MODID)
public final class BasedMovementApiGameTest {

    private BasedMovementApiGameTest() {}

    private static final TestPlatforms PLATFORMS = TestPlatforms.KIND;

    private static void near(GameTestHelper helper, String label, Vector3fc expected, Vector3fc actual, float within) {
        assertTrue(helper, label + ": expected " + expected + ", was " + actual, expected.distance(actual) <= within);
    }

    private static void near(GameTestHelper helper, String label, Vector3dc expected, Vector3dc actual, double within) {
        assertTrue(helper, label + ": expected " + expected + ", was " + actual, expected.distance(actual) <= within);
    }

    /**
     * The mover says what it stands on, and how fast that goes under its feet — and once it has jumped off, that
     * it stands on nothing, as Unreal's does, though its state is still measured against the deck.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void theMoverSaysWhatItStandsOn(GameTestHelper helper) {
        StudioEntity body = TestPlatforms.standingBody(helper);
        CharacterMovementComponent mover = body.movement();
        try {
            assertTrue(helper, "on the floor, no base", mover.getMovementBase() == null);
            assertEq(
                    helper,
                    "and so no base speed",
                    0f,
                    mover.getMovementBaseVelocity().length(),
                    0f);
            Platform platform = PLATFORMS.standOn(body, body.getX(), body.getY(), body.getZ(), 0.0);
            float perTick = 0.1f;
            float deck = perTick * helper.getLevel().tickRateManager().tickrate();
            platform.velocity = new Vector3d(deck, 0.0, 0.0);
            ESGameTestHelpers.tick(body);
            // carried east by the platform while walking south on it
            for (int i = 0; i < 4; i++) {
                platform.x += perTick;
                mover.addInputVector(0f, 0f, 1f);
                ESGameTestHelpers.tick(body);
            }

            MovementBase base = mover.getMovementBase();
            assertTrue(helper, "on the platform", base != null && base.key() == platform.key);
            assertTrue(helper, "and it is there", base.isValidBase());
            assertEq(helper, "the whole of it", (long) BaseRef.NO_PART, (long) mover.getMovementBasePart());
            near(
                    helper,
                    "its speed under the feet",
                    new Vector3f(deck, 0f, 0f),
                    mover.getMovementBaseVelocity(),
                    1e-6f);
            Vector3f own = mover.getVelocity();
            EntityStudio.LOGGER.info("[es] walking on a platform going {} b/s east: own velocity {}", deck, own);
            assertTrue(helper, "the body walks south of its own accord: " + own, own.z > 0.5f);
            assertTrue(
                    helper,
                    "and its own velocity leaves the platform out, as Unreal's: " + own,
                    Math.abs(own.x) < 0.05f);
            near(
                    helper,
                    "the world velocity is the body's own and the platform's",
                    own.add(deck, 0f, 0f, new Vector3f()),
                    mover.getWorldVelocity(),
                    1e-6f);
            assertEq(
                    helper,
                    "what kind it is",
                    TestPlatforms.ID.toString(),
                    BasedMovementLibrary.getMovementBaseKind(base));
            assertTrue(helper, "and it is no entity", BasedMovementLibrary.getMovementBaseEntity(base) == null);

            assertTrue(helper, "it can jump", mover.jump());
            PLATFORMS.stepOff(body, platform);
            ESGameTestHelpers.tick(body);
            assertTrue(
                    helper,
                    "in the air off the deck, still measured against it",
                    mover.state().hasMovementBase() && !mover.state().isCarriedByBase());
            assertTrue(helper, "but standing on nothing, as Unreal's", mover.getMovementBase() == null);
            assertEq(helper, "and no part of anything", (long) BaseRef.NO_PART, (long) mover.getMovementBasePart());
            assertEq(
                    helper,
                    "and no base speed",
                    0f,
                    mover.getMovementBaseVelocity().length(),
                    0f);
        } finally {
            PLATFORMS.forget(body);
        }
        helper.succeed();
    }

    /**
     * On Based Movement Applied is told once a frame what the base did, both carries summed — and nothing, once,
     * when the body steps off. The carry at the start of the tick and the one after the level's both count; a pass
     * of the level with no frame of the body's own in it tells nothing and keeps what it carried for the next telling.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void theEventIsToldWhatTheBaseDidOnceAFrame(GameTestHelper helper) {
        StudioEntity body = TestPlatforms.standingBody(helper);
        MovementComponent mover = body.movement();
        List<BasedMovementApplied> told = new ArrayList<>();
        var subscription = mover.onBasedMovementApplied(told::add);
        try {
            Platform platform = PLATFORMS.standOn(body, body.getX() - 1.0, body.getY(), body.getZ(), 0.0);
            ESGameTestHelpers.tick(body);
            BasedRiders.carryRiders(helper.getLevel());
            assertEq(helper, "on the base, a still one: told nothing moved", 1, told.size());
            assertEq(helper, "nothing", 0f, told.getFirst().translation().length(), 0f);
            float tick = 1f / helper.getLevel().tickRateManager().tickrate();
            assertEq(
                    helper,
                    "after a frame of a tick's length",
                    tick,
                    told.getFirst().deltaTime(),
                    1e-6f);
            told.clear();

            // before the body's tick (the start-of-tick carry) and after the level's (the second carry)
            platform.x += 0.2;
            ESGameTestHelpers.tick(body);
            platform.x += 0.3;
            BasedRiders.carryRiders(helper.getLevel());
            assertEq(helper, "told once", 1, told.size());
            near(
                    helper,
                    "both carries",
                    new Vector3f(0.5f, 0f, 0f),
                    told.getFirst().translation(),
                    1e-5f);
            told.clear();

            // a pass of the level with no frame of its own (a server between a client's frames): carried, not told yet
            platform.x += 0.1;
            BasedRiders.carryRiders(helper.getLevel());
            assertTrue(helper, "nothing told without a frame", told.isEmpty());
            ESGameTestHelpers.tick(body);
            BasedRiders.carryRiders(helper.getLevel());
            assertEq(helper, "told at the next frame", 1, told.size());
            near(
                    helper,
                    "with what was carried in between",
                    new Vector3f(0.1f, 0f, 0f),
                    told.getFirst().translation(),
                    1e-5f);
            told.clear();

            // two frames before the level's pass (a server running two of a client's frames in a tick): told once, both
            platform.x += 0.1;
            ESGameTestHelpers.tick(body);
            platform.x += 0.1;
            ESGameTestHelpers.tick(body);
            BasedRiders.carryRiders(helper.getLevel());
            assertEq(helper, "two frames, told once", 1, told.size());
            near(
                    helper,
                    "with both frames' carries",
                    new Vector3f(0.2f, 0f, 0f),
                    told.getFirst().translation(),
                    1e-5f);
            assertEq(
                    helper, "over both frames' time", 2f * tick, told.getFirst().deltaTime(), 1e-6f);
            told.clear();

            float yaw = mover.state().yaw;
            MovementUtils.yawRotation(90f, platform.rotation);
            ESGameTestHelpers.tick(body);
            BasedRiders.carryRiders(helper.getLevel());
            assertEq(
                    helper,
                    "a turn is told as the facing's turn",
                    90f,
                    told.getFirst().turn(),
                    1e-3f);
            assertEq(
                    helper,
                    "which is the turn the body took",
                    MovementUtils.wrapDegrees(yaw + 90f),
                    mover.state().yaw,
                    1e-3f);
            told.clear();

            PLATFORMS.stepOff(body, platform);
            ESGameTestHelpers.tick(body);
            BasedRiders.carryRiders(helper.getLevel());
            assertEq(helper, "stepping off is told once", 1, told.size());
            BasedMovementApplied off = told.getFirst();
            assertTrue(helper, "with nothing in it", off.translation().lengthSquared() == 0f && off.turn() == 0f);
            told.clear();
            ESGameTestHelpers.tick(body);
            BasedRiders.carryRiders(helper.getLevel());
            assertTrue(helper, "and never again off it", told.isEmpty());
        } finally {
            subscription.close();
            PLATFORMS.forget(body);
        }
        helper.succeed();
    }

    /**
     * Supports Based Movement off — Unreal's {@code bSupportsKinematicBasedMovement}: the body is carried at the
     * start of its tick and not after the level's, and the event is never told, stepping off included. Turned on again
     * on a moving base, the first telling is that frame's carry, not everything carried while it was off.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void withoutBasedMovementTheBodyIsOnlyCarriedInItsTick(GameTestHelper helper) {
        StudioEntity body = TestPlatforms.standingBody(helper);
        MovementComponent mover = body.movement();
        mover.setSupportsBasedMovement(false);
        List<BasedMovementApplied> told = new ArrayList<>();
        var subscription = mover.onBasedMovementApplied(told::add);
        try {
            Platform platform = PLATFORMS.standOn(body, body.getX() - 1.0, body.getY(), body.getZ(), 0.0);
            ESGameTestHelpers.tick(body);
            BasedRiders.carryRiders(helper.getLevel());
            double x = body.getX();

            platform.x += 0.3;
            BasedRiders.carryRiders(helper.getLevel());
            assertEq(helper, "not carried after the level", x, body.getX(), 1e-9);
            ESGameTestHelpers.tick(body);
            assertEq(helper, "but by its own tick", x + 0.3, body.getX(), 1e-6);
            for (int i = 0; i < 3; i++) {
                platform.x += 0.1;
                ESGameTestHelpers.tick(body);
                BasedRiders.carryRiders(helper.getLevel());
            }
            assertTrue(helper, "and the event is never told", told.isEmpty());

            mover.setSupportsBasedMovement(true);
            platform.x += 0.1;
            ESGameTestHelpers.tick(body);
            BasedRiders.carryRiders(helper.getLevel());
            assertEq(helper, "on again: told", 1, told.size());
            near(
                    helper,
                    "this frame's carry, nothing from while it was off",
                    new Vector3f(0.1f, 0f, 0f),
                    told.getFirst().translation(),
                    1e-5f);
            told.clear();

            mover.setSupportsBasedMovement(false);
            ESGameTestHelpers.tick(body);
            PLATFORMS.stepOff(body, platform);
            ESGameTestHelpers.tick(body);
            BasedRiders.carryRiders(helper.getLevel());
            assertTrue(helper, "off again, stepping off is not told either", told.isEmpty());
        } finally {
            subscription.close();
            PLATFORMS.forget(body);
        }
        helper.succeed();
    }

    /**
     * Places, directions and rotations go onto a base and back — Unreal's {@code Transform*} functions, by
     * the base and by its numbers, against a base that is turned and tipped. The rotations are an object's (doc 84):
     * a base at yaw 90 faces west, its front {@code -Z}.
     */
    @GameTest(template = "empty", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void theLibraryTakesThingsOntoABaseAndBack(GameTestHelper helper) {
        StudioEntity body = TestPlatforms.standingBody(helper);
        try {
            Platform platform = PLATFORMS.standOn(body, 10.0, 64.0, 10.0, 0.0);
            platform.rotation.rotationY(Math.toRadians(90));
            MovementBase base = PLATFORMS.resolve(helper.getLevel(), platform.key, BaseRef.NO_PART);

            var transform = BasedMovementLibrary.getMovementBaseTransform(base);
            assertTrue(helper, "it is there", transform.valid());
            near(helper, "where it is", new Vector3d(10, 64, 10), transform.location(), 1e-12);
            var world = BasedMovementLibrary.transformBasedLocationToWorld(base, new Vector3d(0, 0, -1));
            assertTrue(helper, "a place on it is somewhere", world.valid());
            near(
                    helper,
                    "a block ahead of a base facing west is a block west",
                    new Vector3d(9, 64, 10),
                    world.location(),
                    1e-9);
            near(
                    helper,
                    "and so is the direction",
                    new Vector3f(-1, 0, 0),
                    BasedMovementLibrary.transformBasedDirectionToWorld(base, new Vector3f(0, 0, -1))
                            .direction(),
                    1e-6f);
            near(
                    helper,
                    "facing its front is facing west",
                    new Vector3f(0, 90, 0),
                    BasedMovementLibrary.transformBasedRotatorToWorld(base, new Vector3f())
                            .rotation(),
                    1e-3f);
            near(
                    helper,
                    "and thirty degrees further round, 120",
                    new Vector3f(0, 120, 0),
                    BasedMovementLibrary.transformBasedRotatorToWorld(base, new Vector3f(0, 30, 0))
                            .rotation(),
                    1e-3f);
            // the base's turn first, then the rotation on it: the other way round, a nose-up tilt would roll instead
            near(
                    helper,
                    "nose up on it is nose up facing west",
                    new Vector3f(30, 90, 0),
                    BasedMovementLibrary.transformBasedRotatorToWorld(base, new Vector3f(30, 0, 0))
                            .rotation(),
                    1e-3f);

            // tipped as well: every way there and back again
            platform.rotation.rotationAxis(Math.toRadians(35), 0.3, 1.0, -0.4).normalize();
            Vector3d far = new Vector3d(12.25, 70.5, -3.75);
            Vector3d onIt = BasedMovementLibrary.transformWorldLocationToBased(base, far)
                    .location();
            near(
                    helper,
                    "a place, onto it and back",
                    far,
                    BasedMovementLibrary.transformBasedLocationToWorld(base, onIt)
                            .location(),
                    1e-9);
            Vector3f direction = new Vector3f(0.2f, -0.7f, 0.4f);
            Vector3f local = BasedMovementLibrary.transformWorldDirectionToBased(base, direction)
                    .direction();
            near(
                    helper,
                    "a direction, onto it and back",
                    direction,
                    BasedMovementLibrary.transformBasedDirectionToWorld(base, local)
                            .direction(),
                    1e-5f);
            Vector3f rotator = new Vector3f(10f, 45f, 5f);
            Vector3f against = BasedMovementLibrary.transformWorldRotatorToBased(base, rotator)
                    .rotation();
            near(
                    helper,
                    "a rotation, onto it and back",
                    rotator,
                    BasedMovementLibrary.transformBasedRotatorToWorld(base, against)
                            .rotation(),
                    1e-3f);

            // by the numbers: the same answers
            var numbers = BasedMovementLibrary.getMovementBaseTransform(base);
            near(
                    helper,
                    "by its numbers, the same place",
                    onIt,
                    BasedMovementLibrary.transformLocationToLocal(numbers.location(), numbers.rotation(), far),
                    1e-5);
            near(
                    helper,
                    "the same direction",
                    local,
                    BasedMovementLibrary.transformDirectionToLocal(numbers.rotation(), direction),
                    1e-5f);
            near(
                    helper,
                    "and back",
                    direction,
                    BasedMovementLibrary.transformDirectionToWorld(numbers.rotation(), local),
                    1e-5f);
            near(
                    helper,
                    "the same rotation",
                    against,
                    BasedMovementLibrary.transformRotatorToLocal(numbers.rotation(), rotator),
                    1e-3f);
            near(
                    helper,
                    "and back",
                    far,
                    BasedMovementLibrary.transformLocationToWorld(numbers.location(), numbers.rotation(), onIt),
                    1e-5);

            platform.velocity = new Vector3d(1, 2, 3);
            var speed = BasedMovementLibrary.getMovementBaseVelocityAtPoint(base, far);
            assertTrue(helper, "its speed", speed.didGetVelocity());
            near(helper, "is what it says", new Vector3f(1, 2, 3), speed.worldVelocity(), 1e-6f);
            assertTrue(helper, "it can move", BasedMovementLibrary.isADynamicBase(base));
            assertTrue(helper, "and no physics moves it", !BasedMovementLibrary.isBaseSimulatingPhysics(base));

            platform.alive = false;
            assertTrue(
                    helper,
                    "a base gone is nothing to measure against",
                    !BasedMovementLibrary.transformBasedLocationToWorld(base, far)
                                    .valid()
                            && !BasedMovementLibrary.getMovementBaseVelocity(base)
                                    .didGetVelocity()
                            && !BasedMovementLibrary.isADynamicBase(base)
                            && BasedMovementLibrary.getMovementBaseKind(base).isEmpty());
            assertTrue(
                    helper,
                    "nor is none",
                    !BasedMovementLibrary.getMovementBaseTransform(null).valid());
        } finally {
            PLATFORMS.forget(body);
        }
        helper.succeed();
    }

    /** An entity as a base says which entity it is — a boat, by the Movement Base Entity function. */
    @GameTest(template = "empty", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void anEntityBaseSaysWhichEntity(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Boat boat = helper.spawn(EntityType.BOAT, new BlockPos(3, 2, 2));
        boat.setYRot(30f);
        int kind = MovementBaseKinds.indexOf(EntityBaseKind.INSTANCE);
        MovementBase base = MovementBaseKinds.resolve(helper.getLevel(), kind, boat.getId(), BaseRef.NO_PART);
        assertTrue(helper, "the boat is a base", base != null);
        assertTrue(helper, "that entity", BasedMovementLibrary.getMovementBaseEntity(base) == boat);
        assertEq(
                helper,
                "of the entity kind",
                EntityBaseKind.ID.toString(),
                BasedMovementLibrary.getMovementBaseKind(base));
        assertTrue(
                helper,
                "and the same base found again is the same base, as two riders' on one boat are",
                base.equals(MovementBaseKinds.resolve(helper.getLevel(), kind, boat.getId(), BaseRef.NO_PART)));
        var transform = BasedMovementLibrary.getMovementBaseTransform(base);
        near(
                helper,
                "where the boat is",
                new Vector3d(boat.getX(), boat.getY(), boat.getZ()),
                transform.location(),
                1e-12);
        Quaternionf facing = Orientation.toRotation(30f, 0f, 0f, new Quaternionf());
        assertTrue(helper, "turned as a prefab on it is", transform.rotation().equals(facing, 1e-6f));
        near(
                helper,
                "its front, -Z, thirty degrees west of south",
                new Vector3f(-0.5f, 0f, 0.8660254f),
                BasedMovementLibrary.transformBasedDirectionToWorld(base, new Vector3f(0, 0, -1))
                        .direction(),
                1e-6f);
        near(
                helper,
                "a block ahead of it is a block along its front",
                new Vector3d(boat.getX() - 0.5, boat.getY(), boat.getZ() + 0.8660254),
                BasedMovementLibrary.transformBasedLocationToWorld(base, new Vector3d(0, 0, -1))
                        .location(),
                1e-6);
        near(
                helper,
                "and its numbers say the same as the base does",
                BasedMovementLibrary.transformBasedLocationToWorld(base, new Vector3d(0.25, 1, -1))
                        .location(),
                BasedMovementLibrary.transformLocationToWorld(
                        transform.location(), transform.rotation(), new Vector3d(0.25, 1, -1)),
                1e-6);
        near(
                helper,
                "and facing its front is an object's yaw for that way, not the boat's own number",
                new Vector3f(0, 150, 0),
                BasedMovementLibrary.transformBasedRotatorToWorld(base, new Vector3f())
                        .rotation(),
                1e-3f);
        near(
                helper,
                "looking straight down, against it, keeps the heading, where yaw and roll are one turn",
                new Vector3f(-90, -150, 0),
                BasedMovementLibrary.transformWorldRotatorToBased(base, new Vector3f(-90, 0, 0))
                        .rotation(),
                0.05f);
        helper.succeed();
    }

    /**
     * A minecart's front is a quarter turn on from its {@code yRot}, which points back to where it was; as a base it
     * faces along the track, as the prefab on it is drawn.
     */
    @GameTest(template = "empty", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aMinecartBaseFacesAlongItsTrack(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Minecart cart = helper.spawn(EntityType.MINECART, new BlockPos(3, 2, 2));
        cart.setYRot(0f);
        cart.yRotO = 0f;
        MovementBase base = MovementBaseKinds.resolve(
                helper.getLevel(), MovementBaseKinds.indexOf(EntityBaseKind.INSTANCE), cart.getId(), BaseRef.NO_PART);
        assertTrue(helper, "the cart is a base", base != null);
        near(
                helper,
                "on a track along x, turned as one that rolls west, its front is west",
                new Vector3f(-1f, 0f, 0f),
                BasedMovementLibrary.transformBasedDirectionToWorld(base, new Vector3f(0, 0, -1))
                        .direction(),
                1e-5f);
        helper.succeed();
    }

    /** Whichever way a minecart is pushed along its rails, it faces the way it rolls, not the way it came from. */
    @GameTest(template = "empty", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aMinecartFacesTheWayItRolls(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Direction[] ways = {Direction.SOUTH, Direction.NORTH};
        Minecart[] carts = new Minecart[ways.length];
        for (int i = 0; i < ways.length; i++) {
            int x = 2 + 3 * i;
            for (int z = 0; z < 8; z++) {
                helper.setBlock(x, 2, z, Blocks.RAIL);
            }
            carts[i] = helper.spawn(EntityType.MINECART, new BlockPos(x, 2, 4));
            carts[i].setDeltaMovement(Vec3.atLowerCornerOf(ways[i].getNormal()).scale(0.3));
        }
        helper.runAfterDelay(5, () -> {
            for (int i = 0; i < ways.length; i++) {
                float yaw = IESEntity.of(carts[i]).esBodyYaw();
                assertTrue(
                        helper,
                        "rolling " + ways[i] + " it faces " + yaw,
                        Math.abs(Mth.wrapDegrees(yaw - ways[i].toYRot())) < 1e-3f);
                assertEq(helper, "as Minecraft has it", ways[i], carts[i].getMotionDirection());
            }
            helper.succeed();
        });
    }

    // ---- through a script ----

    private static final ResourceLocation PREFAB = ResourceLocation.fromNamespaceAndPath("estest", "based_body");
    private static final String SCRIPT_REF = "estest:based_script";

    /** On Based Movement Applied writing its translation and turn into variables and counting itself. */
    private static CompoundTag script() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel entry =
                GraphAuthoring.addEvent(model, MovementComponent.ON_BASED_MOVEMENT_APPLIED, new Vector2f(0, 0));
        NodeModel translation = setFrom(model, "translation", entry, "translation", 300, 0);
        GraphAuthoring.wire(model, entry, "next", translation, "trigger");
        NodeModel turn = setFrom(model, "turn", entry, "turn", 600, 0);
        GraphAuthoring.wire(model, translation, "next", turn, "trigger");
        var count = (VariableDeclarationModelBase) model.createVariable("count", float.class, 0f, VariableKind.LOCAL);
        var readCount = model.createVariableNode(count, new Vector2f(600, -200), null, null);
        NodeModel add = GraphAuthoring.addNode(model, AddNode.class, new Vector2f(800, -200));
        model.createWire(GraphAuthoring.port(add, PortIds.in(1), true), readCount.getOutputPort());
        GraphAuthoring.setInputConstant(add, PortIds.in(2), 1f);
        NodeModel setCount = setFrom(model, "count", add, "out", 900, 0);
        GraphAuthoring.wire(model, turn, "next", setCount, "trigger");
        return model.serializeNBT(com.lowdragmc.lowdraglib2.Platform.getFrozenRegistry());
    }

    private static NodeModel setFrom(
            CustomGraphModelImpl model, String var, NodeModel from, String port, float x, float y) {
        NodeModel set = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(x, y));
        GraphAuthoring.setOption(set, "varName", var);
        GraphAuthoring.wire(model, from, port, set, "value");
        return set;
    }

    private record Library(CompoundTag script) implements AssetSource {

        @Nullable
        @Override
        public <T> T find(ESAssetKind<T> kind, String ref) {
            if (kind == ESAssetKinds.PREFAB) {
                return kind.cast(PREFAB.toString().equals(ref) ? template() : null);
            }
            return kind == ESAssetKinds.SCRIPT && SCRIPT_REF.equals(ref) ? kind.cast(script) : null;
        }

        private ESObject template() {
            ESObject root = new ESObject("Root");
            root.addComponent(new CharacterMovementComponent());
            ScriptComponent component = new ScriptComponent();
            component.setScriptRef(SCRIPT_REF);
            root.addComponent(component);
            return root;
        }
    }

    /**
     * A script hears the base carry its body: the event can be placed, and its pins say how far and how much
     * the base turned it.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aScriptHearsItsBaseCarryIt(GameTestHelper helper) {
        assertTrue(
                helper,
                "On Based Movement Applied is an event a graph can place",
                ESEvents.byId(MovementComponent.ON_BASED_MOVEMENT_APPLIED.id())
                        == MovementComponent.ON_BASED_MOVEMENT_APPLIED);
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity body = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 2, 2));
        ESAssets.installServer(ESAssets.of(new Library(script())));
        IESEntity.of(body).addESMount(new ESMount("body", PREFAB, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(body);
        for (int i = 0; i < 10; i++) {
            ESGameTestHelpers.tick(body);
        }
        ScriptComponent script = ESEntityRuntime.find(body, ScriptComponent.class);
        assertTrue(helper, "the script runs", script != null && script.runner() != null);
        try {
            Platform platform = PLATFORMS.standOn(body, body.getX() - 1.0, body.getY(), body.getZ(), 0.0);
            ESGameTestHelpers.tick(body);
            BasedRiders.carryRiders(helper.getLevel());
            MovementUtils.yawRotation(30f, platform.rotation);
            platform.x += 0.25;
            ESGameTestHelpers.tick(body);
            BasedRiders.carryRiders(helper.getLevel());

            assertEq(helper, "told twice", 2f, ((Number) script.runner().variable("count")).floatValue(), 0f);
            assertEq(
                    helper,
                    "the turn reached the script",
                    30f,
                    ((Number) script.runner().variable("turn")).floatValue(),
                    1e-3f);
            Vector3f moved = (Vector3f) script.runner().variable("translation");
            EntityStudio.LOGGER.info(
                    "[es] based movement told a script {} and {}°",
                    moved,
                    script.runner().variable("turn"));
            // a block east of the platform's middle, swung 30° about it and moved a quarter east
            near(
                    helper,
                    "and how far it was carried",
                    new Vector3f((float) Math.cos(Math.toRadians(30)) + 0.25f - 1f, 0f, 0.5f),
                    moved,
                    1e-4f);
        } finally {
            PLATFORMS.forget(body);
        }
        helper.succeed();
    }
}
