package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.collision.CollisionBackend;
import com.lowdragmc.entitystudio.runtime.collision.MineBox3DBackend;
import com.lowdragmc.minebox3d.physics.PhysicsWorld;
import com.lowdragmc.minebox3d.physics.WorldDef;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3d;

/**
 * <b>The native query layer, end to end</b> — doc 28 §6, on MineBox3D since doc 56 §19.
 *
 * <p>A GameTest rather than a unit test, and deliberately: what is being proved is that the natives
 * <i>load in a real Minecraft process</i> and answer, which is exactly the thing a JUnit run on a
 * bare classpath cannot tell us — and the wiring: the channel bits reaching the native filter, the
 * turn of a query shape, the pose-validity switch. Each world here is a physics world of the test's
 * own ({@link MineBox3DBackend#over}), with nothing else in it; a level's own is
 * {@link MineBox3DGameTest}'s.
 *
 * <p>⚠️ Every one of these <b>skips rather than fails</b> when the natives are absent: "no backend"
 * is a supported state of this project, and a test suite that went red on it would be reporting the
 * platform, not a defect.
 */
@GameTestHolder(EntityStudio.MODID)
public final class CollisionBackendGameTest {

    private CollisionBackendGameTest() {}

    private static final Quaternionf UPRIGHT = new Quaternionf();

    /**
     * A query that is nothing in particular.
     *
     * <p>The first half of the filter — "does the volume respond to this kind of query" — turned
     * off, so these tests are about the half they name. The other half is asserted on its own in
     * {@link #channelsFilterTheQuery}.
     */
    private static final long ANY = ~0L;

    private static long hurt() {
        CollisionChannels.bootstrap();
        return CollisionChannels.bit(CollisionChannels.HURT_ID);
    }

    /** One volume a cast met. */
    private record Met(Object owner, Vector3d point, float fraction) {}

    /** The nearest volume a ray meets, or null. */
    @Nullable
    private static Met ray(
            CollisionBackend.World world,
            double ox,
            double oy,
            double oz,
            float tx,
            float ty,
            float tz,
            long channel,
            long target) {
        Met[] found = {null};
        world.castAll(null, ox, oy, oz, UPRIGHT, tx, ty, tz, channel, target, (owner, point, normal, fraction) -> {
            found[0] = new Met(owner, new Vector3d(point), fraction);
            return true;
        });
        return found[0];
    }

    /** A ray straight down the +X axis from well outside whatever is being tested. */
    @Nullable
    private static Met alongX(CollisionBackend.World world, double y, double z, long target) {
        return ray(world, -5, y, z, 10, 0, 0, ANY, target);
    }

    /** {@code test} on a query world over a physics world of its own; skipped where the natives are absent. */
    private static void inWorld(GameTestHelper helper, Consumer<CollisionBackend.World> test) {
        if (!new MineBox3DBackend().isAvailable()) {
            helper.succeed(); // see the class note: no natives is a supported state
            return;
        }
        try (PhysicsWorld physics = PhysicsWorld.create(new WorldDef());
                CollisionBackend.World world = MineBox3DBackend.over(physics)) {
            test.accept(world);
        }
        helper.succeed();
    }

    /**
     * The natives load inside a running server, and a ray finds a sphere sitting on the axis.
     *
     * <p>The smallest thing that proves the whole chain: loader, body creation, transform write,
     * broad phase, narrow phase, and the shape id coming back as <i>our</i> owner object rather than
     * a native handle.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRayFindsAVolumeThroughTheNativeBackend(GameTestHelper helper) {
        inWorld(helper, world -> {
            Object owner = "the-tail";
            CollisionBackend.Body body = world.add(EsShape.sphere(0.5f), hurt(), hurt(), owner);
            body.setTransform(0, 0, 0, UPRIGHT);

            Met hit = alongX(world, 0, 0, hurt());
            assertTrue(helper, "the ray should have found the sphere", hit != null);
            assertEq(helper, "and it is ours, not a native handle", owner, hit.owner());
            // -5 → +5 across a sphere of radius 0.5 at the origin: the surface is at x = -0.5,
            // which is 4.5 of the 10 travelled
            assertEq(helper, "at the sphere's surface", 0.45f, hit.fraction(), 0.02f);
            assertTrue(helper, "and a ray four blocks above it finds nothing", alongX(world, 4, 0, hurt()) == null);
            body.close();
        });
    }

    /**
     * <b>A disabled body is not in the world.</b> The pose-validity rule, at the level that
     * implements it.
     *
     * <p>This is the switch {@code CollisionWorld} flips when a bone-driven collider has no pose to
     * be at — on a server that is most of the time. Without it a hurt box sits at the bind pose and
     * an arrow hits a sword that is not there.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDisabledVolumeIsNotHit(GameTestHelper helper) {
        inWorld(helper, world -> {
            CollisionBackend.Body body = world.add(EsShape.sphere(0.5f), hurt(), hurt(), "x");
            body.setTransform(0, 0, 0, UPRIGHT);
            assertTrue(helper, "hit while enabled", alongX(world, 0, 0, hurt()) != null);

            body.setEnabled(false);
            assertTrue(helper, "and it says so", !body.isEnabled());
            assertTrue(helper, "no hit while disabled", alongX(world, 0, 0, hurt()) == null);

            body.setEnabled(true);
            assertTrue(helper, "and it comes back", alongX(world, 0, 0, hurt()) != null);
            body.close();
        });
    }

    /**
     * <b>The channel bits reach the native filter.</b> A volume on one channel is invisible to a
     * query that is not looking for it.
     *
     * <p>Asserted both ways round, because a filter that admitted everything and a filter that
     * admitted nothing are equally green against one direction alone.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void channelsFilterTheQuery(GameTestHelper helper) {
        inWorld(helper, world -> {
            long hurt = hurt();
            long trigger = CollisionChannels.bit(CollisionChannels.TRIGGER_ID);
            assertTrue(helper, "the two channels must be different bits", hurt != trigger && hurt != 0);

            CollisionBackend.Body body = world.add(EsShape.sphere(0.5f), hurt, ~0L, "hurt-volume");
            body.setTransform(0, 0, 0, UPRIGHT);
            assertTrue(helper, "a query for its own channel finds it", alongX(world, 0, 0, hurt) != null);
            assertTrue(helper, "a query for another channel does not", alongX(world, 0, 0, trigger) == null);

            // ...and the other direction of the same filter: the volume's own mask decides which
            // kinds of query may find it, which is what a collider's response table writes
            CollisionBackend.Body picky = world.add(EsShape.sphere(0.5f), hurt, trigger, "answers-triggers-only");
            picky.setTransform(0, 3, 0, UPRIGHT);
            assertTrue(
                    helper,
                    "a trigger-flavoured query finds a volume that answers triggers",
                    ray(world, -5, 3, 0, 10, 0, 0, trigger, hurt) != null);
            assertTrue(
                    helper,
                    "and an attack-flavoured one does not",
                    ray(world, -5, 3, 0, 10, 0, 0, CollisionChannels.bit(CollisionChannels.ATTACK_ID), hurt) == null);
            picky.close();
            body.close();
        });
    }

    /**
     * A box and a capsule have an orientation — the two shapes Minecraft cannot express, tested
     * where their orientation matters.
     *
     * <p>The capsule is laid along its own local Y and then <b>turned on its side</b>: a ray that
     * would miss the upright one hits the turned one. That is the whole point of the query layer
     * (doc 28 §2.2), so it is worth one assertion that could not pass by accident.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void shapesHaveAnOrientation(GameTestHelper helper) {
        inWorld(helper, world -> {
            // a capsule 2 blocks long and thin, upright at the origin
            CollisionBackend.Body body = world.add(EsShape.capsule(0.15f, 1f), hurt(), hurt(), "tail");
            body.setTransform(0, 0, 0, UPRIGHT);

            assertTrue(helper, "upright, the ray at y=0.9 hits it", alongX(world, 0.9, 0, hurt()) != null);
            // ...and one at x = 0.9 along +Z misses, because the capsule is thin across
            assertTrue(
                    helper,
                    "upright, a ray 0.9 to the side misses",
                    ray(world, 0.9, 0, -5, 0, 0, 10, ANY, hurt()) == null);

            // now lie it down about Z: its length runs along X
            body.setTransform(0, 0, 0, new Quaternionf().rotateZ((float) Math.toRadians(90)));
            assertTrue(
                    helper,
                    "on its side, the ray 0.9 to the side now hits",
                    ray(world, 0.9, 0, -5, 0, 0, 10, ANY, hurt()) != null);
            body.close();
        });
    }

    /**
     * <b>The shape a query is made <i>with</i> has an orientation too</b> — not just the volumes it
     * is testing against.
     *
     * <p>⚠️ The native cast and overlap calls take a <b>position and nothing else</b>, so a rotation
     * has to be baked into the query shape's points before the call; built from a hull, as the first
     * backend's was, the rotation argument was taken and thrown away and every swept query answered
     * axis-aligned — green against a test that only ever asked upright. So it is asserted both ways
     * with the same stick and the same target: upright it cannot reach, turned it can.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTurnedQueryShapeReachesWhereAnUprightOneCannot(GameTestHelper helper) {
        inWorld(helper, world -> {
            CollisionBackend.Body target = world.add(EsShape.sphere(0.2f), hurt(), hurt(), "head");
            target.setTransform(1.2, 0, 0, UPRIGHT);

            // a thin stick 3 blocks long down its own local Y, overlapped at the origin
            EsShape stick = EsShape.box(0.05f, 1.5f, 0.05f);
            assertTrue(
                    helper,
                    "upright, the stick does not reach 1.2 blocks to the side",
                    world.overlap(stick, 0, 0, 0, UPRIGHT, ANY, hurt()).isEmpty());
            Quaternionf onItsSide = new Quaternionf().rotateZ((float) Math.toRadians(90));
            assertEq(
                    helper,
                    "turned flat, its length now lies across the target",
                    List.of("head"),
                    world.overlap(stick, 0, 0, 0, onItsSide, ANY, hurt()));

            // the swept form of the same question: the sweep starts clear and moves onto the target
            Object[] swept = {null};
            world.castAll(
                    EsShape.sphere(0.1f), -1, 0, 0, UPRIGHT, 4, 0, 0, ANY, hurt(), (owner, point, normal, fraction) -> {
                        swept[0] = owner;
                        return true;
                    });
            assertEq(helper, "a sphere swept along +X finds it", "head", swept[0]);
            target.close();
        });
    }

    /**
     * <b>Every volume in the way, nearest first, until the sink says stop</b> — what {@code BLOCK} is built
     * on: the overlaps in front of a blocker are met, nothing behind it is.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCastReportsEveryVolumeNearestFirstTillOneStopsIt(GameTestHelper helper) {
        inWorld(helper, world -> {
            // made farthest first, so an order that is the making order is not the answer
            for (int i = 2; i >= 0; i--) {
                world.add(EsShape.sphere(0.3f), hurt(), hurt(), "v" + i).setTransform(1 + 2 * i, 0, 0, UPRIGHT);
            }
            for (EsShape shape : new EsShape[] {null, EsShape.box(0.1f, 0.1f, 0.1f)}) {
                List<Object> all = new ArrayList<>();
                world.castAll(shape, -1, 0, 0, UPRIGHT, 10, 0, 0, ANY, hurt(), (owner, point, normal, fraction) -> {
                    all.add(owner);
                    return false;
                });
                assertEq(
                        helper,
                        "all three, nearest first, " + (shape == null ? "a ray" : "a box"),
                        List.of("v0", "v1", "v2"),
                        all);
                List<Object> stopped = new ArrayList<>();
                world.castAll(shape, -1, 0, 0, UPRIGHT, 10, 0, 0, ANY, hurt(), (owner, point, normal, fraction) -> {
                    stopped.add(owner);
                    return "v1".equals(owner);
                });
                assertEq(helper, "and none past the one that stopped it", List.of("v0", "v1"), stopped);
            }
        });
    }

    /**
     * ⭐ <b>A volume twenty million blocks out is where it is put</b>, to the millimetre — what the first
     * backend's float world needed an origin for, and lost a block to when two groups of bodies were far apart.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void farOutAVolumeIsExactlyWhereItIsPut(GameTestHelper helper) {
        inWorld(helper, world -> {
            double x = 20_000_000.37;
            double z = -19_999_999.81;
            world.add(EsShape.sphere(0.05f), hurt(), hurt(), "pin").setTransform(x, 64, z, UPRIGHT);
            Met hit = ray(world, x, 70, z, 0, -10, 0, ANY, hurt());
            assertTrue(helper, "a ray straight down onto it finds it", hit != null);
            assertEq(helper, "on its top", 64.05, hit.point().y, 1.0E-3);
            assertEq(helper, "where it is across", x, hit.point().x, 1.0E-3);
            assertTrue(
                    helper,
                    "and one a tenth of a block aside misses",
                    ray(world, x + 0.1, 70, z, 0, -10, 0, ANY, hurt()) == null);
        });
    }

    /**
     * <b>Closing a world that still holds bodies, and then closing the bodies</b> — and the level's physics
     * closing first, as it may when a level unloads: the two unload handlers run in either order.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWorldMayBeClosedWithBodiesStillOpen(GameTestHelper helper) {
        if (!new MineBox3DBackend().isAvailable()) {
            helper.succeed();
            return;
        }
        try (PhysicsWorld physics = PhysicsWorld.create(new WorldDef())) {
            CollisionBackend.World world = MineBox3DBackend.over(physics);
            CollisionBackend.Body sphere = world.add(EsShape.sphere(0.5f), hurt(), hurt(), "a");
            CollisionBackend.Body box = world.add(EsShape.box(0.5f, 0.5f, 0.5f), hurt(), hurt(), "b");
            sphere.setTransform(0, 0, 0, UPRIGHT);
            box.setTransform(3, 0, 0, UPRIGHT);
            world.close();
            // the owner is gone; these are what a component's own onDestroy does afterwards
            sphere.close();
            box.close();
            sphere.close();
            assertTrue(helper, "a closed world answers nothing", alongX(world, 0, 0, hurt()) == null);
            world.close();
        }
        try (PhysicsWorld physics = PhysicsWorld.create(new WorldDef())) {
            CollisionBackend.World world = MineBox3DBackend.over(physics);
            CollisionBackend.Body sphere = world.add(EsShape.sphere(0.5f), hurt(), hurt(), "a");
            sphere.setTransform(0, 0, 0, UPRIGHT);
            physics.close();
            sphere.setTransform(1, 0, 0, UPRIGHT);
            sphere.setEnabled(false);
            assertTrue(
                    helper,
                    "with the physics gone first, the world answers nothing",
                    alongX(world, 0, 0, hurt()) == null);
            assertTrue(
                    helper,
                    "and holds nothing new",
                    !world.add(EsShape.sphere(0.5f), hurt(), hurt(), "c").isEnabled());
            sphere.close();
            world.close();
        }
        helper.succeed();
    }
}
