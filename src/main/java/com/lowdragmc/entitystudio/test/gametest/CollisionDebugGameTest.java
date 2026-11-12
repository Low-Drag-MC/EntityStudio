package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.Collision;
import com.lowdragmc.entitystudio.runtime.collision.CollisionDebug;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.debug.DebugDraw;
import com.lowdragmc.entitystudio.runtime.debug.DrawDebugTrace;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;

/**
 * <b>A query drawing itself</b> (doc 41 §13.3): what a trace and an overlap put into the level's debug
 * lines when asked to, in Unreal's colours and for Unreal's lifetimes, and what a trace tag does.
 *
 * <p>The lines are read back from {@link DebugDraw} — what the client draws is the same list, and
 * whether it is drawn is {@code es_collision_debug_draw}'s.
 *
 * <p>⚠️ Scenes share one level, and so one list of lines: every assertion here reads only the lines
 * in this test's own colours, and — where a colour is shared, as the trace-tag colours are — only
 * those in this test's own column. Every ray is vertical, over this scene's own floor.
 */
@GameTestHolder(EntityStudio.MODID)
public final class CollisionDebugGameTest {

    private CollisionDebugGameTest() {}

    private static final String BATCH = "collision_debug";
    /** Each test its own pair, so another test's lines are never counted. */
    private static final int WAY = 0xFF112233;

    private static final int WAY_ON = 0xFF445566;

    private static List<DebugDraw.Mark> marks(Level level, Predicate<DebugDraw.Mark> which) {
        List<DebugDraw.Mark> out = new ArrayList<>();
        for (DebugDraw.Mark mark : DebugDraw.marks(level)) {
            if (which.test(mark)) {
                out.add(mark);
            }
        }
        return out;
    }

    private static boolean near(double a, double b) {
        return Math.abs(a - b) < 1.0E-3;
    }

    private static boolean segment(DebugDraw.Mark mark, Vec3 from, Vec3 to) {
        return !mark.isPoint()
                && near(mark.ax(), from.x)
                && near(mark.ay(), from.y)
                && near(mark.az(), from.z)
                && near(mark.bx(), to.x)
                && near(mark.by(), to.y)
                && near(mark.bz(), to.z);
    }

    /**
     * ⭐ <b>A single trace that is blocked</b>: the way up to the block in the trace colour, on from it
     * in the hit colour, and a point where it was blocked — {@code DrawDebugLineTraceSingle}.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBlockedTraceIsDrawnInTwoColoursWithAPointWhereItStopped(GameTestHelper helper) {
        CollisionProfiles.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Vec3 above = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(3, 5, 3)));
        Vec3 below = above.add(0, -6, 0);

        HitResult hit = Collision.trace(helper.getLevel(), above, below)
                .byChannel(CollisionChannels.VISIBILITY_ID)
                .debug(DrawDebugTrace.FOR_DURATION, 2f, WAY, WAY_ON)
                .single();

        assertTrue(helper, "the floor stopped it", hit != null && hit.isBlock());
        Vec3 stop = hit.impactPoint();
        List<DebugDraw.Mark> mine = marks(helper.getLevel(), m -> m.argb() == WAY || m.argb() == WAY_ON);
        assertTrue(
                helper,
                "the way in, in the trace colour: " + mine,
                mine.stream().anyMatch(m -> m.argb() == WAY && segment(m, above, stop)));
        assertTrue(
                helper,
                "the rest, in the hit colour",
                mine.stream().anyMatch(m -> m.argb() == WAY_ON && segment(m, stop, below)));
        assertTrue(
                helper,
                "and a point where it stopped, in the trace colour",
                mine.stream()
                        .anyMatch(m -> m.isPoint()
                                && m.argb() == WAY
                                && near(m.ay(), stop.y)
                                && m.pointSize() == DebugDraw.IMPACT_POINT_SIZE));
        assertEq(helper, "nothing else", 3, mine.size());
        helper.succeed();
    }

    /** And one that met nothing is the trace colour end to end, with no point. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aClearTraceIsOneLineInTheTraceColour(GameTestHelper helper) {
        int way = 0xFF123123;
        Vec3 high = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(3, 30, 3)));
        Vec3 higher = high.add(0, 5, 0);

        boolean blocked = Collision.trace(helper.getLevel(), high, higher)
                .byChannel(CollisionChannels.VISIBILITY_ID)
                .debug(DrawDebugTrace.FOR_DURATION, 2f, way, 0xFF321321)
                .test();

        assertTrue(helper, "nothing is up there", !blocked);
        List<DebugDraw.Mark> mine = marks(helper.getLevel(), m -> m.argb() == way || m.argb() == 0xFF321321);
        assertEq(helper, "one line", 1, mine.size());
        assertTrue(helper, "end to end, in the trace colour", segment(mine.get(0), high, higher));
        helper.succeed();
    }

    /**
     * <b>A multi trace marks every hit</b> — an overlap in the hit colour, the blocker in the trace
     * colour — {@code DrawDebugLineTraceMulti}.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aMultiTraceMarksEveryHitAnOverlapInTheHitColour(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        int way = 0xFF101010;
        int wayOn = 0xFF202020;
        CollisionProfiles.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Pig body = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        MoverPrefabs.giveBody(body, () -> {
            ESObject root = new ESObject("body");
            ESObject carrier = new ESObject("Chest");
            ColliderComponent hurt = ColliderComponent.hurtBox(EsShape.sphere(0.4f));
            hurt.offset().set(0f, 1f, 0f);
            carrier.addComponent(hurt);
            root.addChild(carrier);
            return root;
        });
        ESGameTestHelpers.tick(body);
        ESGameTestHelpers.tick(body);
        Vec3 above = new Vec3(body.getX(), body.getY() + 4, body.getZ());
        Vec3 below = new Vec3(body.getX(), body.getY() - 2, body.getZ());

        // the attack channel: a hurt box overlaps it, the floor blocks it
        List<HitResult> hits = Collision.trace(helper.getLevel(), above, below)
                .byChannel(CollisionChannels.ATTACK_ID)
                .debug(DrawDebugTrace.FOR_DURATION, 2f, way, wayOn)
                .multi();

        assertTrue(
                helper,
                "the hurt box, then the floor: " + hits,
                hits.size() == 2
                        && !hits.get(0).blocking()
                        && hits.get(1).blocking()
                        && hits.get(1).isBlock());
        List<DebugDraw.Mark> points =
                marks(helper.getLevel(), m -> m.isPoint() && (m.argb() == way || m.argb() == wayOn));
        assertEq(helper, "a point at each", 2, points.size());
        assertTrue(
                helper,
                "the overlap's in the hit colour, the blocker's in the trace colour",
                points.stream()
                                .anyMatch(m -> m.argb() == wayOn
                                        && near(m.ay(), hits.get(0).impactPoint().y))
                        && points.stream()
                                .anyMatch(m -> m.argb() == way
                                        && near(m.ay(), hits.get(1).impactPoint().y)));
        assertTrue(
                helper,
                "and the way is split at the blocker, not at the overlap",
                marks(
                                        helper.getLevel(),
                                        m -> m.argb() == way
                                                && segment(m, above, hits.get(1).impactPoint()))
                                .size()
                        == 1);
        helper.succeed();
    }

    /**
     * ⭐ <b>How long a line lasts</b> — Unreal's three: one frame (a tick here), the draw time, until
     * flushed.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 120)
    @PrefixGameTestTemplate(false)
    public static void aLineLastsAFrameItsDrawTimeOrUntilFlushed(GameTestHelper helper) {
        int frame = 0xFF303030;
        int timed = 0xFF404040;
        int kept = 0xFF505050;
        Level level = helper.getLevel();
        Vec3 high = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(2, 30, 2)));
        Collision.trace(level, high, high.add(0, 2, 0))
                .debug(DrawDebugTrace.FOR_ONE_FRAME, 5f, frame, frame)
                .test();
        Collision.trace(level, high, high.add(0, 2, 0))
                .debug(DrawDebugTrace.FOR_DURATION, 0.5f, timed, timed)
                .test();
        Collision.trace(level, high, high.add(0, 2, 0))
                .debug(DrawDebugTrace.PERSISTENT, 0.1f, kept, kept)
                .test();
        assertTrue(
                helper,
                "all three are drawn at once",
                !marks(level, m -> m.argb() == frame).isEmpty()
                        && !marks(level, m -> m.argb() == timed).isEmpty()
                        && !marks(level, m -> m.argb() == kept).isEmpty());

        helper.runAfterDelay(3, () -> {
            assertTrue(
                    helper,
                    "a frame's is gone a couple of ticks on",
                    marks(level, m -> m.argb() == frame).isEmpty());
            assertTrue(
                    helper,
                    "half a second's is not",
                    !marks(level, m -> m.argb() == timed).isEmpty());
        });
        helper.runAfterDelay(20, () -> {
            assertTrue(
                    helper,
                    "half a second's is gone after a second",
                    marks(level, m -> m.argb() == timed).isEmpty());
            assertTrue(
                    helper,
                    "the persistent one stays, whatever its draw time said",
                    !marks(level, m -> m.argb() == kept).isEmpty());
            DebugDraw.flushPersistent(level);
            assertTrue(
                    helper,
                    "until it is flushed",
                    marks(level, m -> m.argb() == kept).isEmpty());
            helper.succeed();
        });
    }

    /**
     * <b>An overlap asked to draw</b> (ours — Unreal's overlap nodes have no debug pins): the shape in
     * the hit colour because it found something, and a line to the body it found — the trace colour,
     * since a body blocks its own channel.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anOverlapDrawsItsShapeAndALineToWhatItFound(GameTestHelper helper) {
        int found = 0xFF606060;
        int foundOn = 0xFF707070;
        CollisionProfiles.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        Vec3 at = pig.getBoundingBox().getCenter();

        var results = Collision.overlap(helper.getLevel(), EsShape.sphere(0.3f), new Quaternionf(), at)
                .byChannel(CollisionChannels.BODY_ID)
                .world(false)
                .filter(e -> e == pig)
                .debug(DrawDebugTrace.FOR_DURATION, 2f, found, foundOn)
                .multi();

        assertTrue(
                helper,
                "it found the pig",
                results.size() == 1
                        && results.get(0).entity() == pig
                        && results.get(0).blocking());
        assertTrue(
                helper,
                "the sphere, in the hit colour",
                marks(helper.getLevel(), m -> m.argb() == foundOn).size() > 20);
        assertTrue(
                helper,
                "and a line to the pig, in the trace colour",
                marks(helper.getLevel(), m -> m.argb() == found && segment(m, at, at))
                                .size()
                        == 1);
        helper.succeed();
    }

    /**
     * <b>A trace tag</b> — Unreal's {@code TraceTag}: a query tagged with the tag that is switched on
     * draws itself in the scene-query colours, with no debug of its own; switched off, it does not.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aTaggedQueryDrawsItselfOnlyWhileItsTagIsOn(GameTestHelper helper) {
        Level level = helper.getLevel();
        Vec3 on = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 30, 1)));
        Vec3 off = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 40, 1)));
        try {
            CollisionDebug.setTraceTag("estest_debug_tag");
            Collision.trace(level, on, on.add(0, 3, 0)).tag("estest_debug_tag").test();
            Collision.trace(level, on.add(0, 5, 0), on.add(0, 8, 0))
                    .tag("estest_other_tag")
                    .test();
            CollisionDebug.setTraceTag("");
            Collision.trace(level, off, off.add(0, 3, 0))
                    .tag("estest_debug_tag")
                    .test();
        } finally {
            CollisionDebug.setTraceTag("");
        }
        assertEq(
                helper,
                "the tagged one drew one white line",
                1,
                marks(level, m -> m.argb() == 0xFFFFFFFF && segment(m, on, on.add(0, 3, 0)))
                        .size());
        assertTrue(
                helper,
                "another tag drew nothing",
                marks(level, m -> segment(m, on.add(0, 5, 0), on.add(0, 8, 0))).isEmpty());
        assertTrue(
                helper,
                "and with the tag off, nothing",
                marks(level, m -> segment(m, off, off.add(0, 3, 0))).isEmpty());
        helper.succeed();
    }
}
