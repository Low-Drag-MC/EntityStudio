package com.lowdragmc.entitystudio.core.warp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import java.util.Map;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * {@link MotionWarpingIntentBlock}: the steering client's warp targets on its request — what reaches the far end, and
 * what a server takes of them ({@link MotionWarpingIntentBlock#hold}).
 */
class MotionWarpingIntentBlockTest {

    /** A body the server has at {@code x}, which went {@code travel} in the ticks the client drew it behind. */
    private record Body(double x, double travel) {}

    /** A server with these bodies, by entity id, on the z = 0 line, whose own body lets go of nothing. */
    private static MotionWarpingIntentBlock.Judge server(Map<Integer, Body> bodies) {
        return server(bodies, Double.POSITIVE_INFINITY);
    }

    /**
     * The same, its own body standing at the origin and letting go of any target further from it than {@code letGoAt}
     * — a give-up distance, as {@code SwitchOffConditions.wouldCancel} answers one; with an infinite one it has nothing
     * to let go of anything at ({@code SwitchOffConditions.canLetGo}).
     */
    private static MotionWarpingIntentBlock.Judge server(Map<Integer, Body> bodies, double letGoAt) {
        return new MotionWarpingIntentBlock.Judge() {
            @Override
            public boolean letsGo(WarpTarget target) {
                return Math.hypot(target.x(), target.z()) > letGoAt;
            }

            @Override
            public boolean bounds(String name) {
                return Double.isFinite(letGoAt);
            }

            @Override
            public double margin(int entityId) {
                Body body = bodies.get(entityId);
                return 1.0 + (body == null ? 0.0 : body.travel());
            }

            @Override
            public boolean locate(int entityId, double[] at) {
                Body body = bodies.get(entityId);
                if (body == null) {
                    return false;
                }
                at[0] = body.x();
                at[1] = 0;
                at[2] = 0;
                return true;
            }
        };
    }

    private static WarpTarget following(String name, int entityId, double x) {
        return WarpTarget.following(
                        name, entityId, "", true, OffsetDirection.TARGET_TO_OWNER, new Vector3f(1.4f, 0, 0), 0f)
                .resolvedFrom(x, 0, 0, 90f, x - 5, 0, 0);
    }

    private static WarpTargetSet set(WarpTarget... targets) {
        WarpTargetSet set = new WarpTargetSet();
        for (WarpTarget target : targets) {
            set.addOrUpdate(target);
        }
        return set;
    }

    /**
     * <b>What the warp reads arrives</b>: name, transform, pause bits and entity, and the frame the client drew at — and
     * a present, empty set stays present and empty, which says "I have none" rather than "resolve your own".
     */
    @Test
    void whatTheWarpReadsCrossesTheWire() {
        MotionWarpingIntentBlock sent = new MotionWarpingIntentBlock();
        sent.targets.addOrUpdate(following("Target", 42, 10.25).withPaused(true, false));
        sent.targets.addOrUpdate(WarpTarget.at("Way", -3.5, 64, 7.125, 33f));
        sent.viewFrame = 123_456L;
        ESStateBytes wire = new ESStateBytes();
        MotionWarpingIntentBlock.SCHEMA.write(sent, MotionWarpingIntentBlock.SCHEMA.allMask(), wire);
        MotionWarpingIntentBlock read = new MotionWarpingIntentBlock();
        MotionWarpingIntentBlock.SCHEMA.read(
                read, MotionWarpingIntentBlock.SCHEMA.allMask(), ESStateBytes.reading(wire.toByteArray()));

        assertTrue(read.matches(sent), "the request matches its own copy off the wire");
        assertEquals(123_456L, read.viewFrame);
        WarpTarget target = read.targets.find("Target");
        assertNotNull(target);
        assertEquals(sent.targets.find("Target").x(), target.x(), 0.0);
        assertEquals(sent.targets.find("Target").yaw(), target.yaw(), 0.0);
        assertEquals(42, target.entityId());
        assertTrue(target.warpingPaused());
        assertFalse(target.rootMotionPaused());
        assertEquals(-3.5, read.targets.find("Way").x(), 0.0);

        MotionWarpingIntentBlock none = new MotionWarpingIntentBlock();
        ESStateBytes empty = new ESStateBytes();
        MotionWarpingIntentBlock.SCHEMA.write(none, MotionWarpingIntentBlock.SCHEMA.allMask(), empty);
        MotionWarpingIntentBlock readNone = new MotionWarpingIntentBlock();
        readNone.targets.addOrUpdate(WarpTarget.at("Stale", 0, 0, 0, 0f));
        MotionWarpingIntentBlock.SCHEMA.read(
                readNone, MotionWarpingIntentBlock.SCHEMA.allMask(), ESStateBytes.reading(empty.toByteArray()));
        assertTrue(readNone.targets.isEmpty(), "none said is none, not what the reader held");
        assertEquals(MotionWarpingIntentBlock.NO_FRAME, readNone.viewFrame);
    }

    /** A transform that is not a number is no target. */
    @Test
    void aTargetThatIsNotANumberIsDropped() {
        MotionWarpingIntentBlock block = new MotionWarpingIntentBlock();
        block.targets.addOrUpdate(WarpTarget.at("Bad", Double.NaN, 0, 0, 0f));
        block.targets.addOrUpdate(WarpTarget.at("Worse", 0, 0, 0, Float.POSITIVE_INFINITY));
        block.targets.addOrUpdate(WarpTarget.at("Good", 1, 2, 3, 4f));
        block.sanitise();
        assertNull(block.targets.find("Bad"));
        assertNull(block.targets.find("Worse"));
        assertNotNull(block.targets.find("Good"));
    }

    /**
     * <b>A target the server has its own of is the client's while it is no further off than the body could have
     * gone</b> — and the server's own past that.
     */
    @Test
    void aClientTargetIsTakenWithinHowFarItsBodyWent() {
        WarpTargetSet ours = set(following("Target", 7, 20.0));
        MotionWarpingIntentBlock.Judge judge = server(Map.of(7, new Body(20.0, 2.0)));
        WarpTargetSet out = new WarpTargetSet();

        // the offset is a float's: 1.4 to six places
        MotionWarpingIntentBlock.hold(set(following("Target", 7, 17.5)), ours, judge, out);
        assertEquals(17.5 - 1.4, out.find("Target").x(), 1e-6, "2.5 off, against a margin of 3: the client's");

        MotionWarpingIntentBlock.hold(set(following("Target", 7, 16.5)), ours, judge, out);
        assertEquals(20.0 - 1.4, out.find("Target").x(), 1e-6, "3.5 off: ours");
    }

    /**
     * <b>A target the server has none of is the client's only on the body it follows</b> — what the steering client
     * aimed at, which only it looks for: within the margin and an offset's worth of where the server has that body,
     * else dropped, not trusted.
     */
    @Test
    void aTargetTheServerHasNoneOfIsHeldToItsBody() {
        WarpTargetSet ours = new WarpTargetSet();
        MotionWarpingIntentBlock.Judge judge = server(Map.of(7, new Body(20.0, 0.5)));
        WarpTargetSet out = new WarpTargetSet();

        MotionWarpingIntentBlock.hold(set(following("Target", 7, 19.0)), ours, judge, out);
        assertNotNull(out.find("Target"), "beside the body it follows: taken");

        MotionWarpingIntentBlock.hold(set(following("Target", 7, 1019.0)), ours, judge, out);
        assertNull(out.find("Target"), "a thousand blocks from it: dropped");

        MotionWarpingIntentBlock.hold(set(following("Target", 8, 19.0)), ours, judge, out);
        assertNull(out.find("Target"), "a body the server does not have: dropped");
    }

    /**
     * ⭐ <b>A place the client aimed at is taken as it says, as far as the body would go for it</b> (doc 54 §10) — the
     * way a key asked for, where nothing was found to go for. It used to be dropped, there being nothing to hold it to,
     * and that put the two ends of a lunge on two headings whenever only the server found something. Where the body has
     * nothing to let go of a target of that name at, it still is: held to nothing, it would carry the body anywhere.
     */
    @Test
    void aPlaceIsTheClientsAsFarAsTheBodyWouldGoForIt() {
        WarpTargetSet ours = new WarpTargetSet();
        WarpTargetSet out = new WarpTargetSet();

        MotionWarpingIntentBlock.hold(set(WarpTarget.at("Way", 3, 0, 4, 37f)), ours, server(Map.of(), 6.0), out);
        WarpTarget way = out.find("Way");
        assertNotNull(way, "five blocks off, the body goes as far as six for it: taken");
        assertEquals(3.0, way.x(), 0.0);
        assertEquals(37f, way.yaw(), 0f);

        MotionWarpingIntentBlock.hold(set(WarpTarget.at("Way", 30, 0, 0, 0f)), ours, server(Map.of(), 6.0), out);
        assertNull(out.find("Way"), "thirty blocks off: past where the body lets go, dropped");

        MotionWarpingIntentBlock.hold(set(WarpTarget.at("Way", 3, 0, 4, 37f)), ours, server(Map.of()), out);
        assertNull(out.find("Way"), "and a place nothing here can let go of, however near: dropped");
    }

    /** <b>Whatever the client's target, it goes no further than the body would go for one</b> — ours stands, if any. */
    @Test
    void aTargetPastWhereTheBodyLetsGoIsNotTheClients() {
        MotionWarpingIntentBlock.Judge judge = server(Map.of(7, new Body(20.0, 2.0)), 10.0);
        WarpTargetSet out = new WarpTargetSet();

        MotionWarpingIntentBlock.hold(set(following("Target", 7, 19.0)), new WarpTargetSet(), judge, out);
        assertNull(out.find("Target"), "beside its body, but its body nineteen blocks out and let go at ten: dropped");

        // ours 8.1 out, theirs 10.6: within the margin of ours, but past where the body lets go
        WarpTargetSet ours = set(following("Target", 7, 9.5));
        MotionWarpingIntentBlock.hold(set(following("Target", 7, 12.0)), ours, judge, out);
        assertEquals(9.5 - 1.4, out.find("Target").x(), 1e-6, "ours");
    }

    /** <b>A target only the server has is not the tick's</b>: the client simulated without it. */
    @Test
    void aTargetOnlyTheServerHasIsDropped() {
        WarpTargetSet ours = set(following("Target", 7, 20.0), WarpTarget.at("Grab", 5, 0, 0, 0f));
        WarpTargetSet out = new WarpTargetSet();
        MotionWarpingIntentBlock.hold(
                set(following("Target", 7, 20.0)), ours, server(Map.of(7, new Body(20.0, 0.0))), out);
        assertNotNull(out.find("Target"));
        assertNull(out.find("Grab"));
        assertEquals(1, out.size());
    }
}
