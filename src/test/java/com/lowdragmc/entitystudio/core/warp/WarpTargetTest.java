package com.lowdragmc.entitystudio.core.warp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import java.util.UUID;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** {@link WarpTarget}: the three offset directions, the cached lateral offset, and the wire. */
class WarpTargetTest {

    private static final float EPS = 1e-4f;

    @Test
    void aFixedTargetIsWhereItSays() {
        WarpTarget target = WarpTarget.at("t", 1f, 2f, 3f, 45f);
        assertEquals(1f, target.x());
        assertEquals(45f, target.yaw());
        assertFalse(target.isFollowing());
        assertEquals(0f, WarpTarget.at("t", 1f, 2f, 3f).yaw());
        assertThrows(IllegalArgumentException.class, () -> WarpTarget.at("", 0f, 0f, 0f));
        assertThrows(
                IllegalArgumentException.class,
                () -> WarpTarget.following("t", 0, "", true, OffsetDirection.WORLD, new Vector3f(), 0f));
    }

    @Test
    void theForwardOffsetIsInTheTargetsOwnFrame() {
        // the target faces −x (yaw 90); one block forward of it is one block toward −x, and one to
        // its right is toward −z (facing west, the right hand points north)
        WarpTarget target =
                WarpTarget.following("t", 7, "", true, OffsetDirection.TARGET_FORWARD, new Vector3f(1f, 0.5f, 1f), 0f);
        WarpTarget resolved = target.resolvedFrom(10f, 0f, 10f, 90f, 0f, 0f, 0f);
        assertEquals(9f, resolved.x(), EPS);
        assertEquals(0.5f, resolved.y(), EPS);
        assertEquals(9f, resolved.z(), EPS);
        assertEquals(90f, resolved.yaw(), EPS);
        assertNull(resolved.cachedOffset(), "nothing to cache for this direction");
    }

    @Test
    void theTargetToOwnerOffsetStopsShortOnTheOwnersSide() {
        // the target is at (10, 0, 0) and the body approaches from the origin: "one block forward"
        // is one block toward the body, whichever way the target faces
        WarpTarget target =
                WarpTarget.following("t", 7, "", true, OffsetDirection.TARGET_TO_OWNER, new Vector3f(1f, 0f, 0f), 0f);
        WarpTarget resolved = target.resolvedFrom(10f, 0f, 0f, 123f, 0f, 0f, 0f);
        assertEquals(9f, resolved.x(), EPS);
        assertEquals(0f, resolved.z(), EPS);
        // and from the other side it stops short on that side
        resolved = target.resolvedFrom(10f, 0f, 0f, 123f, 20f, 0f, 0f);
        assertEquals(11f, resolved.x(), EPS);
        assertNotNull(resolved.cachedOffset());
        assertNull(resolved.cachedOffset().forward(), "a lone forward offset keeps following the body");
    }

    @Test
    void aSideOffsetTowardTheOwnerIsFrozenWhereItWasFirstSeen() {
        // Unreal's CacheOffset: the line from the target to the body swings as the body closes in, and a side offset
        // that swung with it would slide the target around the enemy.
        WarpTarget target =
                WarpTarget.following("t", 7, "", true, OffsetDirection.TARGET_TO_OWNER, new Vector3f(1f, 0f, 2f), 0f);
        // body due −z of the target: the target-to-owner line points −z (yaw 180), right is +x
        WarpTarget first = target.resolvedFrom(0f, 0f, 10f, 0f, 0f, 0f, 0f);
        assertEquals(2f, first.x(), EPS, "the side offset went to the body's right of the line");
        assertEquals(9f, first.z(), EPS);
        assertNotNull(first.cachedOffset().forward(), "with a side offset the forward one is cached too");
        // the body moves around to the +x side; the side offset stays where it was
        WarpTarget later = first.resolvedFrom(0f, 0f, 10f, 0f, 30f, 0f, 10f);
        assertEquals(2f, later.x(), EPS);
        assertEquals(9f, later.z(), EPS, "frozen: the whole offset, forward included");
    }

    @Test
    void theWorldOffsetIsPlainAddition() {
        WarpTarget target =
                WarpTarget.following("t", 7, "", true, OffsetDirection.WORLD, new Vector3f(1f, 2f, 3f), 30f);
        WarpTarget resolved = target.resolvedFrom(10f, 10f, 10f, 100f, 0f, 0f, 0f);
        assertEquals(11f, resolved.x(), EPS);
        assertEquals(12f, resolved.y(), EPS);
        assertEquals(13f, resolved.z(), EPS);
        assertEquals(130f, resolved.yaw(), EPS, "the rotation offset is added to the facing");
    }

    @Test
    void withersAndComparisons() {
        WarpTarget target = WarpTarget.following("t", 7, "hand", true, OffsetDirection.WORLD, new Vector3f(), 0f)
                .resolvedFrom(1f, 2f, 3f, 4f, 0f, 0f, 0f);
        assertTrue(target.isFollowing());
        WarpTarget frozen = target.withFollow(false);
        assertFalse(frozen.isFollowing());
        assertEquals(1f, frozen.x(), "where it was");
        assertSame(target, target.withPaused(false, false), "no change, same object");
        WarpTarget paused = target.withPaused(true, false);
        assertTrue(paused.warpingPaused());
        assertTrue(target.sameTransform(paused));
        assertFalse(target.sameTransform(target.withTransform(1f, 2f, 3.01f, 4f)));
        assertTrue(target.sameTransform(target.withTransform(1f, 2f, 3f, 364f)), "yaw compared as an angle");
        assertTrue(target.toString().contains("hand"));
    }

    @Test
    void itRoundTripsThroughTheWireWithItsCache() {
        WarpTarget target = WarpTarget.following(
                        "ledge", 42, "hand.R", true, OffsetDirection.TARGET_TO_OWNER, new Vector3f(1f, 0.5f, 2f), -15f)
                .resolvedFrom(0f, 0f, 10f, 0f, 0f, 0f, 0f)
                .withPaused(true, true);
        ESStateBytes bytes = new ESStateBytes();
        target.write(bytes);
        WarpTarget back = WarpTarget.read(ESStateBytes.reading(bytes.toByteArray()));
        assertEquals(target, back);
        assertEquals(target.hashCode(), back.hashCode());
        assertNotNull(back.cachedOffset());
        assertEquals(target.cachedOffset().forward(), back.cachedOffset().forward());
        // a fixed one too, with nothing cached
        WarpTarget fixed = WarpTarget.at("t", 1f, 2f, 3f, 4f);
        bytes = new ESStateBytes();
        fixed.write(bytes);
        assertEquals(fixed, WarpTarget.read(ESStateBytes.reading(bytes.toByteArray())));
    }

    @Test
    void anObjectFollowedIsPartOfTheTargetAndGoesOverTheWire() {
        UUID seat = UUID.fromString("0b6f1f3e-6b8e-4b7a-9a43-2f0b3c1d5e77");
        WarpTarget target = seat("left", seat);
        assertEquals(seat, target.object());
        assertEquals("left", target.mount());
        assertNotEquals(target, seat("", null), "the object tells two targets on one entity apart");
        assertNotEquals(target, seat("right", seat), "and so does the mount: one prefab on two has the same uuids");
        assertTrue(target.toString().contains("left:" + seat));
        ESStateBytes bytes = new ESStateBytes();
        target.write(bytes);
        WarpTarget back = WarpTarget.read(ESStateBytes.reading(bytes.toByteArray()));
        assertEquals(target, back);
        assertEquals(target.hashCode(), back.hashCode());
        assertEquals(seat, back.object());
        assertEquals("left", back.mount());
        ESStateBytes none = new ESStateBytes();
        seat("", null).write(none);
        assertNull(WarpTarget.read(ESStateBytes.reading(none.toByteArray())).object());
    }

    private static WarpTarget seat(String mount, UUID object) {
        return WarpTarget.following(
                        "seat",
                        42,
                        "",
                        mount,
                        object,
                        true,
                        OffsetDirection.TARGET_FORWARD,
                        new Vector3f(0f, -0.5f, 0f),
                        0f)
                .resolvedFrom(3f, 1f, 2f, 90f, 0f, 0f, 0f);
    }
}
