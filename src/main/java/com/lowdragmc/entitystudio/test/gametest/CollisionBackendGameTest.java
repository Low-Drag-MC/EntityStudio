package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.collision.Box3DBackend;
import com.lowdragmc.entitystudio.runtime.collision.CollisionBackend;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

/**
 * <b>The native query layer, end to end</b> — doc 28 §6.
 *
 * <p>A GameTest rather than a unit test, and deliberately: what is being proved is that the natives
 * <i>load in a real Minecraft process</i> and answer, which is exactly the thing a JUnit run on a
 * bare classpath cannot tell us. The maths itself was cross-checked against a hand-written Java
 * implementation in the spike (1000/1000 rays agreed, {@code tools/spike/box3d}); what these add is
 * the wiring: the world's settings, the channel bits reaching the native filter, and the
 * pose-validity switch.
 *
 * <p>⚠️ Every one of these <b>skips rather than fails</b> when the natives are absent. There is no
 * linux-arm64 build upstream, so "no backend" is a supported state of this project and a test suite
 * that went red on it would be reporting the platform, not a defect.
 */
@GameTestHolder(EntityStudio.MODID)
public final class CollisionBackendGameTest {

    private CollisionBackendGameTest() {
    }

    /**
     * ⚠️ <b>A probe, not an assertion.</b> The natives are on the dev-run classpath and jParser's
     * loader still cannot read {@code runtime64.dll} out of them — its loader class lives in a
     * different layer from the jars. This logs which class loader <i>can</i> see the file, which is
     * what decides whether we extract the natives ourselves or have to repackage them.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whichLoaderCanSeeTheNatives(GameTestHelper helper) {
        report("ours(class)", CollisionBackendGameTest.class.getResourceAsStream("/runtime64.dll"));
        report("ours(loader)", CollisionBackendGameTest.class.getClassLoader()
                .getResourceAsStream("runtime64.dll"));
        report("system", ClassLoader.getSystemResourceAsStream("runtime64.dll"));
        report("thread", Thread.currentThread().getContextClassLoader()
                .getResourceAsStream("runtime64.dll"));
        report("box3d-class", com.github.xpenatan.box3d.B3.class
                .getResourceAsStream("/runtime64.dll"));
        report("box3d-loader", com.github.xpenatan.box3d.B3.class.getClassLoader()
                .getResourceAsStream("runtime64.dll"));
        report("jparser-loader", com.github.xpenatan.jParser.loader.JParserLibraryLoader.class
                .getClassLoader().getResourceAsStream("runtime64.dll"));
        report("box3d64", CollisionBackendGameTest.class.getClassLoader()
                .getResourceAsStream("box3d64.dll"));
        helper.succeed();
    }

    private static void report(String who, @org.jetbrains.annotations.Nullable java.io.InputStream in) {
        EntityStudio.LOGGER.info("[es][native-probe] {} -> {}", who, in == null ? "NOT VISIBLE" : "ok");
        if (in != null) {
            try {
                in.close();
            } catch (java.io.IOException ignored) {
            }
        }
    }

    private static final Quaternionf UPRIGHT = new Quaternionf();

    /**
     * A query that is nothing in particular.
     *
     * <p>The first half of the filter — "does the volume respond to this kind of query" — turned
     * off, so these tests are about the half they name. The other half is asserted on its own in
     * {@link #channelsFilterTheQuery}.
     */
    private static final long ANY = ~0L;

    /** A ray straight down the +X axis from well outside whatever is being tested. */
    private static final Vector3f FROM_X = new Vector3f(-5f, 0f, 0f);
    private static final Vector3f ALONG_X = new Vector3f(10f, 0f, 0f);

    private static long hurt() {
        CollisionChannels.bootstrap();
        return CollisionChannels.bit(CollisionChannels.HURT_ID);
    }

    /**
     * The natives load inside a running server, and a ray finds a sphere sitting on the axis.
     *
     * <p>The smallest thing that proves the whole chain: loader, world settings, body creation,
     * transform write, broad phase, narrow phase, and the shape id coming back as <i>our</i> owner
     * object rather than a native handle.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRayFindsAVolumeThroughTheNativeBackend(GameTestHelper helper) {
        CollisionBackend backend = new Box3DBackend();
        if (!backend.isAvailable()) {
            helper.succeed();   // see the class note: no natives is a supported state
            return;
        }
        try (CollisionBackend.World world = backend.createWorld()) {
            assertTrue(helper, "a backend that reports available must give a world", world != null);
            Object owner = "the-tail";
            CollisionBackend.Body body = world.add(EsShape.sphere(0.5f), hurt(), hurt(), owner);
            body.setTransform(new Vector3f(0f, 0f, 0f), UPRIGHT);

            CollisionBackend.Hit hit = world.castRay(FROM_X, ALONG_X, ANY, hurt());
            assertTrue(helper, "the ray should have found the sphere", hit != null);
            assertEq(helper, "and it is ours, not a native handle", owner, hit.owner());
            // -5 → +5 across a sphere of radius 0.5 at the origin: the surface is at x = -0.5,
            // which is 4.5 of the 10 travelled
            assertEq(helper, "at the sphere's surface", 0.45f, hit.fraction(), 0.02f);

            CollisionBackend.Hit miss = world.castRay(new Vector3f(-5f, 4f, 0f), ALONG_X, ANY, hurt());
            assertTrue(helper, "and a ray four blocks above it finds nothing", miss == null);
            body.close();
        }
        helper.succeed();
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
        CollisionBackend backend = new Box3DBackend();
        if (!backend.isAvailable()) {
            helper.succeed();
            return;
        }
        try (CollisionBackend.World world = backend.createWorld()) {
            CollisionBackend.Body body = world.add(EsShape.sphere(0.5f), hurt(), hurt(), "x");
            body.setTransform(new Vector3f(0f, 0f, 0f), UPRIGHT);
            assertTrue(helper, "hit while enabled", world.castRay(FROM_X, ALONG_X, ANY, hurt()) != null);

            body.setEnabled(false);
            assertTrue(helper, "and it says so", !body.isEnabled());
            assertTrue(helper, "no hit while disabled",
                    world.castRay(FROM_X, ALONG_X, ANY, hurt()) == null);

            body.setEnabled(true);
            assertTrue(helper, "and it comes back", world.castRay(FROM_X, ALONG_X, ANY, hurt()) != null);
            body.close();
        }
        helper.succeed();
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
        CollisionBackend backend = new Box3DBackend();
        if (!backend.isAvailable()) {
            helper.succeed();
            return;
        }
        CollisionChannels.bootstrap();
        long hurt = CollisionChannels.bit(CollisionChannels.HURT_ID);
        long trigger = CollisionChannels.bit(CollisionChannels.TRIGGER_ID);
        assertTrue(helper, "the two channels must be different bits", hurt != trigger && hurt != 0);

        try (CollisionBackend.World world = backend.createWorld()) {
            CollisionBackend.Body body = world.add(EsShape.sphere(0.5f), hurt, ~0L, "hurt-volume");
            body.setTransform(new Vector3f(0f, 0f, 0f), UPRIGHT);

            assertTrue(helper, "a query for its own channel finds it",
                    world.castRay(FROM_X, ALONG_X, ANY, hurt) != null);
            assertTrue(helper, "a query for another channel does not",
                    world.castRay(FROM_X, ALONG_X, ANY, trigger) == null);

            // ...and the other direction of the same filter: the volume's own mask decides which
            // kinds of query may find it, which is what a collider's response table writes
            CollisionBackend.Body picky =
                    world.add(EsShape.sphere(0.5f), hurt, trigger, "answers-triggers-only");
            picky.setTransform(new Vector3f(0f, 3f, 0f), UPRIGHT);
            Vector3f abovePicky = new Vector3f(-5f, 3f, 0f);
            assertTrue(helper, "a trigger-flavoured query finds a volume that answers triggers",
                    world.castRay(abovePicky, ALONG_X, trigger, hurt) != null);
            assertTrue(helper, "and an attack-flavoured one does not",
                    world.castRay(abovePicky, ALONG_X,
                            CollisionChannels.bit(CollisionChannels.ATTACK_ID), hurt) == null);
            picky.close();
            body.close();
        }
        helper.succeed();
    }

    /**
     * A box is a hull and a capsule has an axis — the two shapes Minecraft cannot express, tested
     * where their orientation matters.
     *
     * <p>The capsule is laid along its own local Y and then <b>turned on its side</b>: a ray that
     * would miss the upright one hits the turned one. That is the whole point of the query layer
     * (doc 28 §2.2), so it is worth one assertion that could not pass by accident.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void shapesHaveAnOrientation(GameTestHelper helper) {
        CollisionBackend backend = new Box3DBackend();
        if (!backend.isAvailable()) {
            helper.succeed();
            return;
        }
        try (CollisionBackend.World world = backend.createWorld()) {
            // a capsule 2 blocks long and thin, upright at the origin
            CollisionBackend.Body body =
                    world.add(EsShape.capsule(0.15f, 1f), hurt(), hurt(), "tail");
            body.setTransform(new Vector3f(0f, 0f, 0f), UPRIGHT);

            // a ray along +X at y = 0.9: inside the upright capsule's straight section
            assertTrue(helper, "upright, the ray at y=0.9 hits it",
                    world.castRay(new Vector3f(-5f, 0.9f, 0f), ALONG_X, ANY, hurt()) != null);
            // ...and one at x = 0.9 along +Z misses, because the capsule is thin across
            assertTrue(helper, "upright, a ray 0.9 to the side misses",
                    world.castRay(new Vector3f(0.9f, 0f, -5f), new Vector3f(0f, 0f, 10f), ANY, hurt())
                            == null);

            // now lie it down about Z: its length runs along X
            Quaternionf onItsSide = new Quaternionf().rotateZ((float) Math.toRadians(90));
            body.setTransform(new Vector3f(0f, 0f, 0f), onItsSide);
            assertTrue(helper, "on its side, the ray 0.9 to the side now hits",
                    world.castRay(new Vector3f(0.9f, 0f, -5f), new Vector3f(0f, 0f, 10f), ANY, hurt())
                            != null);
            body.close();
        }
        helper.succeed();
    }

    /**
     * <b>The shape a query is made <i>with</i> has an orientation too</b> — not just the volumes it
     * is testing against.
     *
     * <p>⚠️ The reason this test exists: the native cast and overlap calls take a <b>position and
     * nothing else</b>, so a rotation has to be baked into the proxy's points before the call. Built
     * from a hull, as this first was, the rotation argument was taken and thrown away and every
     * swept query answered axis-aligned — green against a test that only ever asked upright.
     *
     * <p>So it is asserted both ways with the same stick and the same target: upright it cannot
     * reach, turned it can. Nothing that ignores the rotation can pass both.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTurnedQueryShapeReachesWhereAnUprightOneCannot(GameTestHelper helper) {
        CollisionBackend backend = new Box3DBackend();
        if (!backend.isAvailable()) {
            helper.succeed();
            return;
        }
        try (CollisionBackend.World world = backend.createWorld()) {
            CollisionBackend.Body target = world.add(EsShape.sphere(0.2f), hurt(), hurt(), "head");
            target.setTransform(new Vector3f(1.2f, 0f, 0f), UPRIGHT);

            // a thin stick 3 blocks long down its own local Y, overlapped at the origin
            EsShape stick = EsShape.box(0.05f, 1.5f, 0.05f);
            Vector3f atOrigin = new Vector3f(0f, 0f, 0f);

            assertTrue(helper, "upright, the stick does not reach 1.2 blocks to the side",
                    world.overlap(stick, atOrigin, UPRIGHT, ANY, hurt()).isEmpty());

            Quaternionf onItsSide = new Quaternionf().rotateZ((float) Math.toRadians(90));
            assertEq(helper, "turned flat, its length now lies across the target",
                    1, world.overlap(stick, atOrigin, onItsSide, ANY, hurt()).size());
            assertEq(helper, "and it is ours",
                    "head", world.overlap(stick, atOrigin, onItsSide, ANY, hurt()).get(0));

            // the swept form of the same question: the sweep starts clear and moves onto the target
            CollisionBackend.Hit swept = world.castShape(EsShape.sphere(0.1f),
                    new Vector3f(-1f, 0f, 0f), UPRIGHT, new Vector3f(4f, 0f, 0f), ANY, hurt());
            assertTrue(helper, "a sphere swept along +X finds it", swept != null);
            assertEq(helper, "and reports the target", "head", swept.owner());
            target.close();
        }
        helper.succeed();
    }

    /**
     * <b>Several worlds at once, each answering only about its own bodies.</b>
     *
     * <p>⚠️ There is a world <b>per level</b>, so a server holding the overworld, the nether, the end
     * and whatever a mod pack adds wants one each — and in single player every one of those exists
     * twice, once per side. Whether the library has a ceiling is not knowable from it:
     * {@code B3.GetMaxWorldCount()} answers zero, which is no answer. So the ceiling is not relied on
     * — {@code createWorld} asks each new world whether it came out usable and degrades that level
     * to no colliders if it did not — and this asserts the part that matters either way: eight of
     * them coexist, and a body in one is invisible to the others.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void severalWorldsCoexistAndDoNotSeeEachOther(GameTestHelper helper) {
        CollisionBackend backend = new Box3DBackend();
        if (!backend.isAvailable()) {
            helper.succeed();
            return;
        }
        int count = 8;
        java.util.List<CollisionBackend.World> worlds = new java.util.ArrayList<>(count);
        try {
            for (int i = 0; i < count; i++) {
                CollisionBackend.World world = backend.createWorld();
                assertTrue(helper, "world " + i + " was given", world != null);
                worlds.add(world);
                CollisionBackend.Body body =
                        world.add(EsShape.sphere(0.5f), hurt(), hurt(), "in-world-" + i);
                body.setTransform(new Vector3f(0f, 0f, 0f), UPRIGHT);
            }
            // ⚠️ Every world is asked, not just one: a body leaking between them would show up as
            // the wrong owner, and asking one world would find its own and prove nothing
            for (int i = 0; i < count; i++) {
                CollisionBackend.Hit hit = worlds.get(i).castRay(FROM_X, ALONG_X, ANY, hurt());
                assertTrue(helper, "world " + i + " finds its own body", hit != null);
                assertEq(helper, "and only its own", "in-world-" + i, hit.owner());
            }
        } finally {
            for (CollisionBackend.World world : worlds) {
                world.close();
            }
        }
        helper.succeed();
    }

    /**
     * <b>Closing a world that still holds bodies, and then closing the bodies.</b>
     *
     * <p>Not a query test — a lifetime one, and the failure it guards is not a wrong answer. A
     * {@code B3Body} handle outlives the world it came from, and {@code Destroy()} on one whose
     * world is already gone is a use-after-free in native code: the process disappears with no
     * exception and no crash report. Shutdown is exactly where both orders happen, so both orders
     * are asserted here rather than left to whichever one the first caller happens to write.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWorldMayBeClosedWithBodiesStillOpen(GameTestHelper helper) {
        CollisionBackend backend = new Box3DBackend();
        if (!backend.isAvailable()) {
            helper.succeed();
            return;
        }
        CollisionBackend.World world = backend.createWorld();
        CollisionBackend.Body sphere = world.add(EsShape.sphere(0.5f), hurt(), hurt(), "a");
        CollisionBackend.Body box = world.add(EsShape.box(0.5f, 0.5f, 0.5f), hurt(), hurt(), "b");
        sphere.setTransform(new Vector3f(0f, 0f, 0f), UPRIGHT);
        box.setTransform(new Vector3f(3f, 0f, 0f), UPRIGHT);

        world.close();
        // the owner is gone; these are what a component's own onDestroy does afterwards, and both
        // have to be no-ops rather than a second Destroy on a freed body
        sphere.close();
        box.close();
        sphere.close();
        assertTrue(helper, "a closed world answers nothing rather than reading freed memory",
                world.castRay(FROM_X, ALONG_X, ANY, hurt()) == null);
        world.close();
        helper.succeed();
    }
}
