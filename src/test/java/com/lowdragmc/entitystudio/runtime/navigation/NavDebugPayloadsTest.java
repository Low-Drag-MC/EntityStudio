package com.lowdragmc.entitystudio.runtime.navigation;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.navigation.NavPath;
import com.lowdragmc.entitystudio.core.navigation.NavPathfinder;
import com.lowdragmc.entitystudio.core.navigation.NavSearchTrace;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingResult;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingStatus;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

/**
 * <b>F3+R's messages</b> (doc 50 §5.6): what the server writes is what the client reads — a message read wrong drops
 * the connection, so the largest the server makes are read back too — and the lines the debug view prints over a body
 * read as Unreal's.
 */
class NavDebugPayloadsTest {

    private static FriendlyByteBuf buffer() {
        return new FriendlyByteBuf(Unpooled.buffer());
    }

    private static NavDebugPayloads.BodyPath body(
            int id,
            int status,
            long request,
            boolean own,
            boolean partial,
            boolean direct,
            int size,
            int points,
            int segmentEnd,
            int lastCode,
            int lastFlags,
            long lastTick) {
        double[] xyz = new double[points * 3];
        byte[] kinds = new byte[points];
        for (int i = 0; i < points; i++) {
            xyz[i * 3] = -30_000_000 + i + 0.5;
            xyz[i * 3 + 1] = -64.0 + i / 16.0;
            xyz[i * 3 + 2] = 29_999_999.5 - i;
            kinds[i] = i == 0 ? NavPath.START : (byte) (1 + i % 6);
        }
        return new NavDebugPayloads.BodyPath(
                id,
                status,
                request,
                own,
                partial,
                direct,
                own,
                size,
                xyz,
                kinds,
                segmentEnd,
                points == 0 ? new double[0] : new double[] {1.5, 64.0, 2.5},
                points == 0 ? new double[0] : new double[] {3.5, 65.0, 4.5},
                0.48f,
                lastCode,
                lastFlags,
                lastTick);
    }

    private static NavDebugPayloads.BodyPath moving() {
        return body(
                42,
                PathFollowingStatus.MOVING.ordinal(),
                12L,
                true,
                false,
                false,
                3,
                3,
                1,
                PathFollowingResult.Code.ABORTED.ordinal(),
                PathFollowingResult.USER_ABORT | PathFollowingResult.NEW_REQUEST,
                1000L);
    }

    private static void assertSame(NavDebugPayloads.BodyPath sent, NavDebugPayloads.BodyPath got) {
        assertEquals(sent.entityId(), got.entityId());
        assertEquals(sent.status(), got.status());
        assertEquals(sent.requestId(), got.requestId());
        assertEquals(sent.ownPath(), got.ownPath());
        assertEquals(sent.partial(), got.partial());
        assertEquals(sent.direct(), got.direct());
        assertEquals(sent.onSearchedPath(), got.onSearchedPath());
        assertEquals(sent.pathSize(), got.pathSize());
        assertArrayEquals(sent.points(), got.points());
        assertArrayEquals(sent.kinds(), got.kinds());
        assertEquals(sent.segmentEnd(), got.segmentEnd());
        assertArrayEquals(sent.aim(), got.aim());
        assertArrayEquals(sent.goal(), got.goal());
        assertEquals(sent.reach(), got.reach());
        assertEquals(sent.lastCode(), got.lastCode(), "−1, before any move ended, too");
        assertEquals(sent.lastFlags(), got.lastFlags());
        assertEquals(sent.lastTick(), got.lastTick());
    }

    @Test
    void thePathsArriveAsTheyWereSent() {
        NavDebugPayloads.BodyPath idle =
                body(-7, PathFollowingStatus.IDLE.ordinal(), -1L, false, false, false, 0, 0, 0, -1, 0, 0L);
        FriendlyByteBuf buf = buffer();
        NavDebugPayloads.Paths.STREAM_CODEC.encode(buf, new NavDebugPayloads.Paths(List.of(moving(), idle)));
        List<NavDebugPayloads.BodyPath> read =
                NavDebugPayloads.Paths.STREAM_CODEC.decode(buf).bodies();
        assertEquals(0, buf.readableBytes(), "every byte read");
        assertEquals(2, read.size());
        assertSame(moving(), read.get(0));
        assertSame(idle, read.get(1));
    }

    @Test
    void theMostPathsTheServerSendsAreReadAndTheFarthestGoWithoutTheirPoints() {
        // a crowd: 300 bodies of 100 points each, the nearest first
        List<NavDebugPayloads.BodyPath> crowd = new ArrayList<>();
        for (int i = 0; i < 300; i++) {
            crowd.add(body(i, PathFollowingStatus.MOVING.ordinal(), i, true, false, false, 100, 100, 1, -1, 0, 0L));
        }
        List<NavDebugPayloads.BodyPath> sent = NavDebug.budgeted(crowd);
        assertEquals(NavDebugPayloads.MAX_BODIES, sent.size(), "as many bodies as a message carries");
        int points = 0;
        for (int i = 0; i < sent.size(); i++) {
            points += sent.get(i).points().length / 3;
            assertEquals(i, sent.get(i).entityId(), "the nearest kept, in order");
            assertEquals(100, sent.get(i).pathSize(), "and how long its path is, said even without it");
        }
        assertEquals(NavDebug.POINTS_PER_MESSAGE / 100 * 100, points, "points up to the budget, whole paths");
        assertEquals(0, sent.getLast().points().length, "the farthest without");
        FriendlyByteBuf buf = buffer();
        NavDebugPayloads.Paths.STREAM_CODEC.encode(buf, new NavDebugPayloads.Paths(sent));
        List<NavDebugPayloads.BodyPath> read =
                NavDebugPayloads.Paths.STREAM_CODEC.decode(buf).bodies();
        assertEquals(sent.size(), read.size());
        assertSame(sent.getFirst(), read.getFirst());

        // one path as long as one message carries
        FriendlyByteBuf longest = buffer();
        NavDebugPayloads.BodyPath whole = body(
                1,
                PathFollowingStatus.MOVING.ordinal(),
                1,
                true,
                false,
                false,
                9000,
                NavDebugPayloads.MAX_POINTS,
                1,
                -1,
                0,
                0L);
        NavDebugPayloads.Paths.STREAM_CODEC.encode(longest, new NavDebugPayloads.Paths(List.of(whole)));
        assertSame(
                whole,
                NavDebugPayloads.Paths.STREAM_CODEC.decode(longest).bodies().getFirst());
    }

    @Test
    void aSearchArrivesAsItWasSentAndNoneForgetsIt() {
        BitSet closed = new BitSet();
        closed.set(0);
        closed.set(2);
        NavDebugPayloads.Trace sent = new NavDebugPayloads.Trace(
                9,
                NavPathfinder.Status.PARTIAL.ordinal(),
                2,
                7,
                5,
                new int[] {-30_000_000, 5, 6},
                new int[] {-2, 29_999_999, 7},
                new int[] {-1024, 1024, 1040},
                new float[] {0f, 4.6f, 9.25f},
                closed,
                new double[] {-30_000_000 + 0.5, -64.0, -1.5, 5.5, 64.0, 7.5},
                new double[] {-30_000_000 + 0.5, -64.0, -1.5, 8.0, 70.0, 9.0});
        FriendlyByteBuf buf = buffer();
        NavDebugPayloads.Trace.STREAM_CODEC.encode(buf, sent);
        NavDebugPayloads.Trace got = NavDebugPayloads.Trace.STREAM_CODEC.decode(buf);
        assertEquals(0, buf.readableBytes(), "every byte read");
        assertEquals(sent.entityId(), got.entityId());
        assertEquals(sent.status(), got.status());
        assertEquals(sent.footprint(), got.footprint());
        assertEquals(sent.reached(), got.reached());
        assertEquals(sent.expanded(), got.expanded());
        assertArrayEquals(sent.x(), got.x(), "a column at the world's edge, below zero, as well");
        assertArrayEquals(sent.z(), got.z());
        assertArrayEquals(sent.stand16(), got.stand16(), "and below the world's floor of 0");
        assertArrayEquals(sent.cost(), got.cost());
        assertEquals(sent.closed(), got.closed());
        assertArrayEquals(sent.path(), got.path());
        assertArrayEquals(sent.ends(), got.ends());

        FriendlyByteBuf none = buffer();
        NavDebugPayloads.Trace.STREAM_CODEC.encode(none, NavDebugPayloads.Trace.none());
        assertEquals(-1, NavDebugPayloads.Trace.STREAM_CODEC.decode(none).entityId(), "none says to forget it");
    }

    @Test
    void theLargestSearchTheServerSendsIsRead() {
        int count = NavSearchTrace.MAX_NODES;
        int[] x = new int[count];
        int[] z = new int[count];
        int[] stand = new int[count];
        float[] cost = new float[count];
        BitSet closed = new BitSet(count);
        for (int i = 0; i < count; i++) {
            x[i] = -30_000_000 + i;
            z[i] = -30_000_000 - i;
            stand[i] = -1024 - i;
            cost[i] = i * 0.25f;
            closed.set(i, i % 3 != 0);
        }
        double[] points = new double[NavDebugPayloads.MAX_POINTS * 3];
        byte[] kinds = new byte[NavDebugPayloads.MAX_POINTS];
        float[] costs = new float[NavDebugPayloads.MAX_POINTS];
        NavPath path = new NavPath(points, kinds, costs, true, count, new long[0], new long[0]);
        PathFollowingComponent.SearchRecord search = new PathFollowingComponent.SearchRecord(
                new NavSearchTrace(x, z, stand, cost, closed, count, 3, 40_000, 30_000),
                NavPathfinder.Status.PARTIAL,
                path,
                new Vec3(1, 2, 3),
                new Vec3(4, 5, 6));
        NavDebugPayloads.Trace sent = NavDebug.trace(5, search);
        FriendlyByteBuf buf = buffer();
        NavDebugPayloads.Trace.STREAM_CODEC.encode(buf, sent);
        assertTrue(buf.readableBytes() < 1 << 20, "under a megabyte: " + buf.readableBytes());
        NavDebugPayloads.Trace got = NavDebugPayloads.Trace.STREAM_CODEC.decode(buf);
        assertArrayEquals(x, got.x());
        assertArrayEquals(stand, got.stand16());
        assertEquals(closed, got.closed());
        assertEquals(NavDebugPayloads.MAX_POINTS * 3, got.path().length);
        assertEquals("search Partial: 40000 nodes, 30000 expanded, 16384 kept", got.summary());
    }

    @Test
    void aSearchWhoseNodesDoNotLineUpIsRefused() {
        NavDebugPayloads.Trace crooked = new NavDebugPayloads.Trace(
                9,
                0,
                1,
                2,
                0,
                new int[] {1, 2},
                new int[] {1},
                new int[] {16, 16},
                new float[] {0f, 1f},
                new BitSet(),
                new double[0],
                new double[0]);
        FriendlyByteBuf buf = buffer();
        NavDebugPayloads.Trace.STREAM_CODEC.encode(buf, crooked);
        assertThrows(DecoderException.class, () -> NavDebugPayloads.Trace.STREAM_CODEC.decode(buf));
    }

    @Test
    void aBodyReadsAsUnrealsPathFollowingDoes() {
        assertEquals("Moving (1..2/3) #12", moving().statusLine(), "Unreal's segment start + 1 .. end + 1 / points");
        assertEquals("last Aborted[UserAbort NewRequest] 0.4 s ago", moving().lastLine(1008L));
        NavDebugPayloads.BodyPath one =
                body(1, PathFollowingStatus.MOVING.ordinal(), 2L, true, false, false, 1, 1, 0, -1, 0, 0L);
        assertEquals("Moving (1..1/1) #2", one.statusLine(), "a path of one point, as Unreal counts it");
        NavDebugPayloads.BodyPath direct =
                body(1, PathFollowingStatus.MOVING.ordinal(), 3L, true, false, true, 2, 2, 1, -1, 0, 0L);
        assertEquals("Moving (direct) #3", direct.statusLine(), "no path found: Unreal's direct");
        NavDebugPayloads.BodyPath bridging =
                body(1, PathFollowingStatus.WAITING.ordinal(), 13L, false, false, false, 3, 3, 2, -1, 0, 0L);
        assertEquals("Waiting (old path 2..3/3) #13", bridging.statusLine());
        assertEquals("", bridging.lastLine(5L), "no move ended yet");
        NavDebugPayloads.BodyPath unsent =
                body(1, PathFollowingStatus.PAUSED.ordinal(), 14L, true, true, false, 40, 0, 1, -1, 0, 0L);
        assertEquals("Paused (1..2/40) #14 partial", unsent.statusLine(), "the path's length, its points sent or not");
        NavDebugPayloads.BodyPath idle = body(
                1,
                PathFollowingStatus.IDLE.ordinal(),
                -1L,
                false,
                false,
                false,
                0,
                0,
                0,
                PathFollowingResult.Code.SUCCESS.ordinal(),
                PathFollowingResult.SUCCESS,
                100L);
        assertEquals("Idle", idle.statusLine());
        assertEquals("last Success[Success] 2.0 s ago", idle.lastLine(140L));
    }

    @Test
    void aSearchSaysHowItEndedAndHowFarItWent() {
        BitSet closed = new BitSet();
        closed.set(0);
        closed.set(1);
        NavDebugPayloads.Trace trace = new NavDebugPayloads.Trace(
                1,
                NavPathfinder.Status.SUCCESS.ordinal(),
                1,
                3,
                2,
                new int[3],
                new int[3],
                new int[3],
                new float[3],
                closed,
                new double[0],
                new double[0]);
        assertEquals("search Success: 3 nodes, 2 expanded", trace.summary());
        NavDebugPayloads.Trace never = new NavDebugPayloads.Trace(
                1,
                NavPathfinder.Status.START_UNKNOWN.ordinal(),
                1,
                0,
                0,
                new int[0],
                new int[0],
                new int[0],
                new float[0],
                new BitSet(),
                new double[0],
                new double[0]);
        assertEquals("search Start unknown: 0 nodes, 0 expanded", never.summary());
    }
}
