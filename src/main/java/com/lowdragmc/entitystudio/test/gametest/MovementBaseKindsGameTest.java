package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.BaseRef;
import com.lowdragmc.entitystudio.core.movement.MovementBase;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.base.EntityBaseKind;
import com.lowdragmc.entitystudio.runtime.movement.base.MovementBaseKind;
import com.lowdragmc.entitystudio.runtime.movement.base.MovementBaseKinds;
import com.lowdragmc.entitystudio.test.gametest.TestPlatforms.Platform;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/**
 * <b>Kinds of movement base</b>: the registry, a kind another mod adds carrying a body with nothing in EntityStudio
 * changed for it, and the entity kind's pose and point velocity.
 */
@GameTestHolder(EntityStudio.MODID)
public final class MovementBaseKindsGameTest {

    private MovementBaseKindsGameTest() {}

    private static final TestPlatforms PLATFORMS = TestPlatforms.KIND;

    private static StudioEntity standingBody(GameTestHelper helper) {
        return TestPlatforms.standingBody(helper);
    }

    /** Ordered by id, so two installs with the same kinds number them the same whatever order the mods loaded in. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void kindsAreNumberedByTheirSortedIds(GameTestHelper helper) {
        List<MovementBaseKind> all = MovementBaseKinds.all();
        List<String> ids = all.stream().map(kind -> kind.id().toString()).toList();
        assertTrue(
                helper,
                "sorted by id as written, namespace first: " + ids,
                ids.stream().sorted(Comparator.naturalOrder()).toList().equals(ids));
        assertTrue(helper, "the test's kind last", all.getLast() == PLATFORMS);
        for (int i = 0; i < all.size(); i++) {
            assertEq(helper, "the position of " + all.get(i).id(), i, MovementBaseKinds.indexOf(all.get(i)));
            assertTrue(helper, "and back", MovementBaseKinds.byIndex(i) == all.get(i));
        }
        assertTrue(
                helper,
                "the entity kind is there",
                MovementBaseKinds.byId(EntityBaseKind.ID) == EntityBaseKind.INSTANCE);
        assertTrue(helper, "nothing below the first", MovementBaseKinds.byIndex(BaseRef.NO_KIND) == null);
        assertTrue(helper, "nothing past the last", MovementBaseKinds.byIndex(all.size()) == null);
        assertTrue(
                helper,
                "a second registration under an id answers the first",
                MovementBaseKinds.register(new TestPlatforms()) == PLATFORMS);
        assertTrue(
                helper,
                "a kind this side does not know resolves to nothing",
                MovementBaseKinds.resolve(helper.getLevel(), all.size() + 5, 1L, BaseRef.NO_PART) == null);
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>A kind another mod adds carries a body</b> — found, moved with, turned with and let go of, through the
     * same calls as an entity, with nothing in EntityStudio knowing it exists.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aKindAnotherModAddsCarriesABody(GameTestHelper helper) {
        StudioEntity body = standingBody(helper);
        MovementComponent mover = body.movement();
        try {
            // its middle a block west of the body, so a turn swings the body round it
            Platform platform = PLATFORMS.standOn(body, body.getX() - 1.0, body.getY(), body.getZ(), 0.0);
            ESGameTestHelpers.tick(body);
            assertEq(
                    helper,
                    "standing on the kind",
                    MovementBaseKinds.indexOf(PLATFORMS),
                    mover.state().movementBaseKind());
            assertEq(helper, "on that platform", platform.key, mover.state().movementBaseKey());

            double fromX = body.getX();
            double fromZ = body.getZ();
            for (int i = 0; i < 5; i++) {
                platform.x += 0.1;
                ESGameTestHelpers.tick(body);
            }
            assertEq(helper, "carried along with it", fromX + 0.5, body.getX(), 1e-4);
            assertEq(helper, "and only along", fromZ, body.getZ(), 1e-4);

            float yawBefore = mover.state().yaw;
            MovementUtils.yawRotation(90f, platform.rotation);
            ESGameTestHelpers.tick(body);
            // Minecraft's yaw: a quarter turn takes the offset +X to +Z (Orientation)
            assertEq(helper, "swung round to the platform's south", platform.x, body.getX(), 1e-3);
            assertEq(helper, "a block south", platform.z + 1.0, body.getZ(), 1e-3);
            assertEq(
                    helper, "and turned with it", MovementUtils.wrapDegrees(yawBefore + 90f), mover.state().yaw, 1e-3f);

            double atX = body.getX();
            double atZ = body.getZ();
            platform.alive = false;
            ESGameTestHelpers.tick(body);
            assertTrue(
                    helper,
                    "a platform that has gone is let go of",
                    !mover.state().hasMovementBase());
            assertEq(helper, "where the body stood", atX, body.getX(), 1e-4);
            assertEq(helper, "on both axes", atZ, body.getZ(), 1e-4);
        } finally {
            PLATFORMS.forget(body);
        }
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A deck that tips does not turn its rider; a turn on top of the tip turns it by the turn</b> — the turn
     * since the last capture is {@code now · was⁻¹}: taken the other way round, a quarter turn about the world's up
     * after a 40° tip reads as about 75°. And a platform re-made under its key (as a client re-spawns an entity
     * under its id) goes on carrying the body from where it was, rather than letting go of it and turning it back
     * by the platform's whole facing.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aTipTurnsNobodyAndATurnOnTopTurnsByTheTurn(GameTestHelper helper) {
        StudioEntity body = standingBody(helper);
        MovementComponent mover = body.movement();
        try {
            // its middle a block west, the tip about the line through both: the body stays where it is
            Platform platform = PLATFORMS.standOn(body, body.getX() - 1.0, body.getY(), body.getZ(), 0.0);
            ESGameTestHelpers.tick(body);
            float yaw = mover.state().yaw;
            double x = body.getX();
            double z = body.getZ();

            Quaterniond tip = new Quaterniond().rotationAxis(Math.toRadians(40), 1, 0, 0);
            platform.rotation.set(tip);
            ESGameTestHelpers.tick(body);
            assertEq(helper, "a tip turns nobody", yaw, mover.state().yaw, 1e-3f);
            assertEq(helper, "nor moves a body on its hinge", x, body.getX(), 1e-6);

            MovementUtils.yawRotation(90f, platform.rotation).mul(tip);
            ESGameTestHelpers.tick(body);
            assertEq(
                    helper,
                    "a quarter turn on top of it turns a quarter",
                    MovementUtils.wrapDegrees(yaw + 90f),
                    mover.state().yaw,
                    1e-3f);
            assertEq(helper, "and swings the body round", platform.x, body.getX(), 1e-3);
            assertEq(helper, "a block south", z + 1.0, body.getZ(), 1e-3);

            platform.generation++;
            ESGameTestHelpers.tick(body);
            assertEq(
                    helper,
                    "re-made, it is still the base",
                    platform.key,
                    mover.state().movementBaseKey());
            assertEq(helper, "and turned nobody back", MovementUtils.wrapDegrees(yaw + 90f), mover.state().yaw, 1e-3f);
            assertEq(helper, "nor moved anybody", platform.x, body.getX(), 1e-3);

            platform.x += 0.25;
            ESGameTestHelpers.tick(body);
            assertEq(helper, "and carries on carrying", platform.x, body.getX(), 1e-3);
        } finally {
            PLATFORMS.forget(body);
        }
        helper.succeed();
    }

    /** Of two bases under the feet the nearer wins, and a tie keeps the one the body is on rather than flickering. */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void theNearestBaseWinsAndATieKeepsTheOneAlreadyStoodOn(GameTestHelper helper) {
        StudioEntity body = standingBody(helper);
        MovementComponent mover = body.movement();
        try {
            Platform far = PLATFORMS.standOn(body, body.getX(), body.getY(), body.getZ(), 0.05);
            Platform near = PLATFORMS.standOn(body, body.getX(), body.getY(), body.getZ(), 0.01);
            ESGameTestHelpers.tick(body);
            assertEq(helper, "the nearer", near.key, mover.state().movementBaseKey());

            Platform level = PLATFORMS.standOn(body, body.getX(), body.getY(), body.getZ(), 0.01);
            for (int i = 0; i < 3; i++) {
                ESGameTestHelpers.tick(body);
                assertEq(
                        helper,
                        "a tie keeps the one stood on, tick " + i,
                        near.key,
                        mover.state().movementBaseKey());
            }
            near.alive = false;
            PLATFORMS.under.get(body).remove(near);
            ESGameTestHelpers.tick(body);
            assertEq(
                    helper,
                    "and the other once it goes",
                    level.key,
                    mover.state().movementBaseKey());
            assertTrue(helper, "never the far one", far.key != mover.state().movementBaseKey());
        } finally {
            PLATFORMS.forget(body);
        }
        helper.succeed();
    }

    /**
     * An entity's pose turns as its yaw does, and the speed of a point on it is how far that point came over the
     * entity's last tick — its travel and the swing of its turn — per second.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEntityBaseKnowsHowFastAPointOnItMoves(GameTestHelper helper) {
        Boat boat = helper.spawn(EntityType.BOAT, new BlockPos(1, 3, 1));
        boat.setNoGravity(true);
        Level level = helper.getLevel();
        MovementBase base = EntityBaseKind.INSTANCE.resolve(level, boat.getId(), BaseRef.NO_PART);
        assertTrue(helper, "the boat resolves", base != null);
        assertEq(helper, "of the entity kind", MovementBaseKinds.indexOf(EntityBaseKind.INSTANCE), base.kind());
        assertTrue(
                helper,
                "a part of an entity is nothing",
                EntityBaseKind.INSTANCE.resolve(level, boat.getId(), 0) == null);
        assertTrue(
                helper,
                "nor is an id no entity has",
                EntityBaseKind.INSTANCE.resolve(level, Integer.MAX_VALUE, BaseRef.NO_PART) == null);
        assertTrue(
                helper,
                "nor a key past an int",
                EntityBaseKind.INSTANCE.resolve(level, 1L << 40, BaseRef.NO_PART) == null);

        // one tick of the boat: from here, facing 30°, to 0.2 east, 0.05 up and turned 20° further
        double x0 = boat.getX();
        double y0 = boat.getY();
        double z0 = boat.getZ();
        boat.setYRot(30f);
        boat.setOldPosAndRot();
        boat.setPos(x0 + 0.2, y0 + 0.05, z0);
        boat.setYRot(50f);

        Vector3d position = new Vector3d();
        Quaterniond rotation = new Quaterniond();
        base.pose(position, rotation);
        assertEq(helper, "where it is", x0 + 0.2, position.x, 1e-9);
        assertEq(
                helper,
                "turned its yaw",
                50f,
                MovementUtils.twistYawDegrees(rotation.x, rotation.y, rotation.z, rotation.w, MovementUtils.WORLD_UP),
                1e-4f);
        assertTrue(helper, "and only about up", Math.abs(rotation.x) < 1e-12 && Math.abs(rotation.z) < 1e-12);

        Vector3d point = new Vector3d(position).add(1.5, 0.4, -0.5);
        Vector3d velocity = new Vector3d();
        assertTrue(helper, "it can tell", base.velocityAt(point.x, point.y, point.z, velocity));
        // where that point of the boat was: its offset turned back by the turn, from where the boat was
        Quaterniond back = MovementUtils.yawRotation(30f, new Quaterniond())
                .mul(MovementUtils.yawRotation(50f, new Quaterniond()).conjugate());
        Vector3d was = back.transform(new Vector3d(point).sub(position)).add(x0, y0, z0);
        float perSecond = level.tickRateManager().tickrate();
        assertEq(helper, "x", (point.x - was.x) * perSecond, velocity.x, 1e-6);
        assertEq(helper, "y: the rise", 0.05 * perSecond, velocity.y, 1e-6);
        assertEq(helper, "z", (point.z - was.z) * perSecond, velocity.z, 1e-6);
        assertTrue(helper, "the turn shows: not just the travel", Math.abs(velocity.z) > 0.1);

        assertTrue(
                helper,
                "named by the boat: " + EntityBaseKind.INSTANCE.describe(level, boat.getId(), BaseRef.NO_PART),
                EntityBaseKind.INSTANCE
                        .describe(level, boat.getId(), BaseRef.NO_PART)
                        .endsWith("#" + boat.getId()));
        boat.discard();
        assertTrue(helper, "a gone boat is no base", !base.isValidBase());
        helper.succeed();
    }
}
