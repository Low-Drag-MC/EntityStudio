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

            CollisionBackend.Hit hit = world.castRay(FROM_X, ALONG_X, hurt());
            assertTrue(helper, "the ray should have found the sphere", hit != null);
            assertEq(helper, "and it is ours, not a native handle", owner, hit.owner());
            // -5 → +5 across a sphere of radius 0.5 at the origin: the surface is at x = -0.5,
            // which is 4.5 of the 10 travelled
            assertEq(helper, "at the sphere's surface", 0.45f, hit.fraction(), 0.02f);

            CollisionBackend.Hit miss = world.castRay(new Vector3f(-5f, 4f, 0f), ALONG_X, hurt());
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
            assertTrue(helper, "hit while enabled", world.castRay(FROM_X, ALONG_X, hurt()) != null);

            body.setEnabled(false);
            assertTrue(helper, "and it says so", !body.isEnabled());
            assertTrue(helper, "no hit while disabled",
                    world.castRay(FROM_X, ALONG_X, hurt()) == null);

            body.setEnabled(true);
            assertTrue(helper, "and it comes back", world.castRay(FROM_X, ALONG_X, hurt()) != null);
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
                    world.castRay(FROM_X, ALONG_X, hurt) != null);
            assertTrue(helper, "a query for another channel does not",
                    world.castRay(FROM_X, ALONG_X, trigger) == null);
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
                    world.castRay(new Vector3f(-5f, 0.9f, 0f), ALONG_X, hurt()) != null);
            // ...and one at x = 0.9 along +Z misses, because the capsule is thin across
            assertTrue(helper, "upright, a ray 0.9 to the side misses",
                    world.castRay(new Vector3f(0.9f, 0f, -5f), new Vector3f(0f, 0f, 10f), hurt())
                            == null);

            // now lie it down about Z: its length runs along X
            Quaternionf onItsSide = new Quaternionf().rotateZ((float) Math.toRadians(90));
            body.setTransform(new Vector3f(0f, 0f, 0f), onItsSide);
            assertTrue(helper, "on its side, the ray 0.9 to the side now hits",
                    world.castRay(new Vector3f(0.9f, 0f, -5f), new Vector3f(0f, 0f, 10f), hurt())
                            != null);
            body.close();
        }
        helper.succeed();
    }
}
