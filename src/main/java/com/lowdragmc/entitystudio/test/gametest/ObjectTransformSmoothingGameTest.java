package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * An object's transform set tick after tick is drawn between the ticks ({@code ESTransform.localMatrix}): which sets
 * move and from where, position, rotation and scale each on their own, what a child of a moving object is drawn at,
 * that a tick sees where it put things, and what stops a move. The ticks and where a frame is between them are driven
 * here as the client's driver drives them; the client's own, and the pixels they draw, are the uitest's
 * ({@code es_shader_graph}).
 */
@GameTestHolder(EntityStudio.MODID)
public final class ObjectTransformSmoothingGameTest {

    private static final String BATCH = "transform_smoothing";
    private static final float EPS = 1e-5f;

    /** How far into the tick the frame being drawn is, as the client's timer says. */
    private static float along = 1f;

    private ObjectTransformSmoothingGameTest() {}

    /**
     * Set in a tick and the tick before it, a position is drawn between the two by how far into the tick the frame is,
     * from what the earlier tick left to the latest the later one set; set alone, after a tick that left it, or during a
     * frame, it is there at once. A tick reading it, and its own fields, say where it was set.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aPositionSetTickAfterTickIsDrawnBetweenThem(GameTestHelper helper) {
        ESObject object = new ESObject("mover");
        object.transform().localPosition(5f, 5f, 5f);
        FrameTime.install(() -> along);
        try {
            assertX(helper, "placed outside any tick, where it was put", 5f, object, 0.5f);
            tick(() -> object.transform().localPosition(1f, 0f, 0f));
            assertX(helper, "the first set in a tick is there at once", 1f, object, 0f);
            tick(() -> {
                object.transform().localPosition(2f, 0f, 0f);
                object.transform().localPosition(3f, 0f, 0f);
            });
            assertX(helper, "set again a tick later, at the tick's start", 1f, object, 0f);
            assertX(helper, "a quarter of the way", 1.5f, object, 0.25f);
            assertX(helper, "half way, to the later of two set in the one tick", 2f, object, 0.5f);
            assertX(helper, "the whole tick in, what it set", 3f, object, 1f);
            along = 0.5f;
            assertEq(
                    helper,
                    "its own position is what was set",
                    3f,
                    object.transform().localPosition().x,
                    0f);
            assertEq(
                    helper,
                    "a tree-space read during the frame is where it is drawn",
                    2f,
                    object.transform().worldPosition().x,
                    EPS);
            tick(() -> {
                object.transform().localPosition(4f, 0f, 0f);
                assertEq(
                        helper,
                        "inside the tick, where the tick put it, whatever the frame",
                        4f,
                        object.transform().localToWorld().m30(),
                        0f);
            });
            assertX(helper, "and the frames after it move from the tick before", 3.5f, object, 0.5f);
            tick(() -> {});
            assertX(helper, "the tick after, which sets nothing, holds it", 4f, object, 0.5f);
            tick(() -> object.transform().localPosition(10f, 0f, 0f));
            assertX(helper, "set after a tick that left it alone, there at once", 10f, object, 0f);
            tick(() -> object.transform().setWorldPosition(0f, 0f, 0f));
            assertX(helper, "placed in the tree's space moves as well", 5f, object, 0.5f);
            // between ticks: what an animation's notify, or the Inspector, sets during a frame
            object.transform().localPosition(8f, 0f, 0f);
            assertX(helper, "set during a frame, that frame draws it", 8f, object, 0.5f);
            tick(() -> object.transform().localPosition(4f, 0f, 0f));
            assertX(helper, "and the tick after a frame set it does not move from there", 4f, object, 0f);
        } finally {
            FrameTime.install(null);
            FrameTime.endTick();
            along = 1f;
        }
        helper.succeed();
    }

    /**
     * Rotation and scale move as the position does, each on its own: a rotation turns the short way round, and one set
     * once while the position moves every tick turns at once. A child of a moving object is drawn where its parent is
     * drawn.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void rotationScaleAndChildrenFollow(GameTestHelper helper) {
        ESObject parent = new ESObject("parent");
        ESObject child = new ESObject("child");
        child.transform().localPosition(0f, 1f, 0f);
        parent.addChild(child);
        FrameTime.install(() -> along);
        try {
            tick(() -> {
                parent.transform().setLocalRotationDegrees(new Vector3f(0f, 0f, 0f));
                parent.transform().localScale(1f, 1f, 1f);
                parent.transform().localPosition(0f, 0f, 0f);
            });
            tick(() -> {
                parent.transform().setLocalRotationDegrees(new Vector3f(0f, 90f, 0f));
                parent.transform().localScale(3f, 3f, 3f);
                parent.transform().localPosition(2f, 0f, 0f);
            });
            along = 0.5f;
            assertEq(helper, "half way round", 45f, yaw(parent.transform().localMatrix()), 1e-3f);
            assertEq(
                    helper,
                    "half way grown",
                    2f,
                    parent.transform().localMatrix().getScale(new Vector3f()).x,
                    EPS);
            Vector3f at = child.transform().localToWorld().getTranslation(new Vector3f());
            assertTrue(
                    helper,
                    "a child is drawn off its parent where the parent is drawn: expected (1, 2, 0), got " + at,
                    at.distance(1f, 2f, 0f) < EPS);

            tick(() -> parent.transform().setLocalRotationDegrees(new Vector3f(0f, 170f, 0f)));
            tick(() -> parent.transform().setLocalRotationDegrees(new Vector3f(0f, -170f, 0f)));
            along = 0.5f;
            assertEq(
                    helper,
                    "from 170 to -170 degrees, the short way: through 180",
                    180f,
                    Math.abs(yaw(parent.transform().localMatrix())),
                    1e-3f);

            tick(() -> parent.transform().localPosition(0f, 0f, 0f));
            tick(() -> {
                parent.transform().localPosition(4f, 0f, 0f);
                parent.transform().setLocalRotationDegrees(new Vector3f(0f, 30f, 0f));
            });
            along = 0.5f;
            assertEq(
                    helper,
                    "the position moves",
                    2f,
                    parent.transform().localMatrix().m30(),
                    EPS);
            assertEq(
                    helper,
                    "while a rotation set after a tick that left it turns at once",
                    30f,
                    yaw(parent.transform().localMatrix()),
                    1e-3f);
        } finally {
            FrameTime.install(null);
            FrameTime.endTick();
            along = 1f;
        }
        helper.succeed();
    }

    /**
     * Set with Teleport, a part moving tick after tick is drawn where it was put at once, on its own: a rotation moving
     * beside it still turns. A set after it in the same tick moves from where the teleport put it, and the tick after
     * moves on from there as after any other. The rotation and the level writes the same.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aTeleportIsDrawnWhereItWasPut(GameTestHelper helper) {
        ESObject object = new ESObject("mover");
        FrameTime.install(() -> along);
        try {
            tick(() -> {
                object.transform().localPosition(0f, 0f, 0f);
                object.transform().setLocalRotationDegrees(new Vector3f(0f, 0f, 0f));
            });
            tick(() -> {
                object.transform().localPosition(1f, 0f, 0f);
                object.transform().setLocalRotationDegrees(new Vector3f(0f, 40f, 0f));
            });
            assertX(helper, "on its way", 0.5f, object, 0.5f);
            tick(() -> {
                object.transform().setLocalPosition(new Vector3f(10f, 0f, 0f), true);
                object.transform().setLocalRotationDegrees(new Vector3f(0f, 80f, 0f));
            });
            assertX(helper, "teleported, there at the tick's start", 10f, object, 0f);
            assertX(helper, "and all through it", 10f, object, 0.5f);
            assertEq(
                    helper,
                    "the rotation beside it still turns",
                    60f,
                    yaw(object.transform().localMatrix()),
                    1e-3f);
            tick(() -> object.transform().localPosition(12f, 0f, 0f));
            assertX(helper, "the tick after moves on from where it was put", 11f, object, 0.5f);
            tick(() -> {
                object.transform().setLocalPosition(new Vector3f(20f, 0f, 0f), true);
                object.transform().localPosition(22f, 0f, 0f);
            });
            assertX(
                    helper,
                    "set again after the teleport in its tick, it moves from where that put it",
                    21f,
                    object,
                    0.5f);

            tick(() -> object.transform().setLocalRotationDegrees(new Vector3f(0f, 10f, 0f)));
            tick(() -> object.transform().setLocalRotationDegrees(new Vector3f(0f, -100f, 0f), true));
            along = 0.5f;
            assertEq(
                    helper,
                    "a rotation teleported is turned at once",
                    -100f,
                    yaw(object.transform().localMatrix()),
                    1e-3f);

            tick(() -> object.transform().localPosition(0f, 0f, 0f));
            tick(() -> object.transform().setLevelPosition(new Vector3d(30, 0, 0), true));
            assertX(helper, "placed in the level as a teleport, there at once", 30f, object, 0.5f);
            tick(() -> object.transform().setLevelRotationDegrees(new Vector3f(0f, 50f, 0f), false));
            tick(() -> object.transform().setLevelRotationDegrees(new Vector3f(0f, 90f, 0f), true));
            along = 0.5f;
            assertEq(
                    helper,
                    "and turned in the level the same",
                    90f,
                    yaw(object.transform().localMatrix()),
                    1e-3f);
        } finally {
            FrameTime.install(null);
            FrameTime.endTick();
            along = 1f;
        }
        helper.succeed();
    }

    /**
     * What is not a move stops one: a new parent, a load, a copy. What another thread sets never moves (a server's,
     * beside the client's tick). An object only ever set during frames, an editor's, is never drawn anywhere else.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void whatIsNotAMoveStopsOne(GameTestHelper helper) {
        ESObject object = new ESObject("mover");
        ESObject elsewhere = new ESObject("elsewhere");
        FrameTime.install(() -> along);
        try {
            tick(() -> object.transform().localPosition(0f, 0f, 0f));
            tick(() -> object.transform().localPosition(2f, 0f, 0f));
            assertX(helper, "on its way", 1f, object, 0.5f);
            elsewhere.addChild(object);
            assertX(helper, "given a new parent, drawn where it was set", 2f, object, 0.5f);

            ESObject loaded = new ESObject("loaded");
            tick(() -> loaded.transform().localPosition(0f, 0f, 0f));
            tick(() -> loaded.transform().localPosition(2f, 0f, 0f));
            ESObject copy = loaded.copy();
            assertX(helper, "a copy is drawn where the original was set", 2f, copy, 0.5f);
            loaded.applyOwnProperties(loaded.ownProperties());
            assertX(helper, "its properties applied over it, drawn where it was set", 2f, loaded, 0.5f);

            ESObject served = new ESObject("served");
            Runnable fromAnotherThread = () -> {
                Thread other = new Thread(
                        () -> served.transform()
                                .localPosition(served.transform().localPosition().x + 2f, 0f, 0f),
                        "estest-server-thread");
                other.start();
                try {
                    other.join(5_000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            };
            tick(fromAnotherThread);
            tick(fromAnotherThread);
            assertX(helper, "what another thread set during the tick is there at once", 4f, served, 0.5f);

            ESObject edited = new ESObject("edited");
            for (int frame = 0; frame < 4; frame++) {
                edited.transform().localPosition(frame, 0f, 0f);
                tick(() -> {});
            }
            assertX(helper, "set only between ticks, never drawn between them", 3f, edited, 0.5f);
        } finally {
            FrameTime.install(null);
            FrameTime.endTick();
            along = 1f;
        }
        helper.succeed();
    }

    /**
     * What a frame does that is not drawing works as of the tick: a level place asked as of the tick, a place set in
     * the tree, an object given a new parent keeping where it is — all against where the tick put the moving parent,
     * not where the frame draws it.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void whatAFrameAsksAsOfTheTickIsAtTheTick(GameTestHelper helper) {
        ESObject parent = new ESObject("parent");
        ESObject child = new ESObject("child");
        child.transform().localPosition(0f, 1f, 0f);
        parent.addChild(child);
        ESObject kept = new ESObject("kept");
        kept.transform().localPosition(0f, 1f, 0f);
        parent.addChild(kept);
        ESObject elsewhere = new ESObject("elsewhere");
        FrameTime.install(() -> along);
        try {
            tick(() -> parent.transform().localPosition(0f, 0f, 0f));
            tick(() -> parent.transform().localPosition(2f, 0f, 0f));
            along = 0.5f;
            assertEq(
                    helper,
                    "drawn between",
                    1f,
                    child.levelMatrix(new Matrix4f(), 0.5f).m30(),
                    EPS);
            assertEq(
                    helper,
                    "asked as of the tick, at the tick",
                    2f,
                    child.levelMatrix(new Matrix4f(), 1f).m30(),
                    EPS);
            assertEq(helper, "its level position too", 2.0, child.levelPosition().x, EPS);
            assertEq(
                    helper,
                    "and the drawing after it still between",
                    1f,
                    child.transform().localToWorld().m30(),
                    EPS);

            child.transform().setWorldPosition(5f, 1f, 0f);
            assertEq(
                    helper,
                    "placed during a frame, against where the tick has its parent",
                    3f,
                    child.transform().localPosition().x,
                    EPS);

            kept.setParent(elsewhere, true);
            assertEq(
                    helper,
                    "given a new parent during a frame, kept where the tick had it",
                    2f,
                    kept.transform().localPosition().x,
                    EPS);
        } finally {
            FrameTime.install(null);
            FrameTime.endTick();
            along = 1f;
        }
        helper.succeed();
    }

    /**
     * A lenient ceiling, not a benchmark: what an object nothing moves costs per frame must stay what it was (one
     * comparison more), and a moving one microseconds. The figures go to the log.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aStillObjectCostsWhatItDid(GameTestHelper helper) {
        ESObject still = chain("still");
        ESObject moving = chain("moving");
        FrameTime.install(() -> along);
        try {
            ESObject movingRoot = root(moving);
            tick(() -> movingRoot.transform().localPosition(0f, 0f, 0f));
            tick(() -> movingRoot.transform().localPosition(1f, 0f, 0f));
            int frames = 200_000;
            float sink = 0f;
            for (int warm = 0; warm < 2; warm++) {
                for (int frame = 0; frame < frames; frame++) {
                    along = (frame % 997) / 997f;
                    sink += still.transform().localToWorld().m30()
                            + moving.transform().localToWorld().m30();
                }
            }
            long started = System.nanoTime();
            for (int frame = 0; frame < frames; frame++) {
                along = (frame % 997) / 997f;
                sink += still.transform().localToWorld().m30();
            }
            long stillNanos = System.nanoTime() - started;
            started = System.nanoTime();
            for (int frame = 0; frame < frames; frame++) {
                along = (frame % 997) / 997f;
                sink += moving.transform().localToWorld().m30();
            }
            long movingNanos = System.nanoTime() - started;
            EntityStudio.LOGGER.info(
                    "a leaf four objects deep, world matrix per call: still {} ns, root moving {} ns ({})",
                    stillNanos / (double) frames,
                    movingNanos / (double) frames,
                    sink);
            assertTrue(
                    helper,
                    "a leaf under a moving root costs microseconds a call, not milliseconds",
                    movingNanos / frames < 20_000);
        } finally {
            FrameTime.install(null);
            FrameTime.endTick();
            along = 1f;
        }
        helper.succeed();
    }

    /** Four objects deep, each a step from its parent; answers the leaf. */
    private static ESObject chain(String name) {
        ESObject at = new ESObject(name);
        for (int depth = 1; depth < 4; depth++) {
            ESObject next = new ESObject(name + depth);
            next.transform().localPosition(0f, 1f, 0f);
            at.addChild(next);
            at = next;
        }
        return at;
    }

    private static ESObject root(ESObject object) {
        ESObject at = object;
        while (at.parent() != null) {
            at = at.parent();
        }
        return at;
    }

    /** One client tick, as the client's driver brackets it. */
    private static void tick(Runnable sets) {
        FrameTime.beginTick();
        try {
            sets.run();
        } finally {
            FrameTime.endTick();
        }
    }

    /** Where a frame {@code at} into the tick draws the object along x, in its tree. */
    private static void assertX(GameTestHelper helper, String label, float expected, ESObject object, float at) {
        along = at;
        Matrix4f world = object.transform().localToWorld();
        assertEq(helper, label, expected, world.m30(), EPS);
    }

    /** The turn about y a matrix makes, in degrees. */
    private static float yaw(Matrix4f matrix) {
        Vector3f forward = new Quaternionf()
                .setFromNormalized(matrix.normalize3x3(new Matrix4f()))
                .transform(new Vector3f(0f, 0f, 1f));
        return (float) Math.toDegrees(Math.atan2(forward.x, forward.z));
    }
}
