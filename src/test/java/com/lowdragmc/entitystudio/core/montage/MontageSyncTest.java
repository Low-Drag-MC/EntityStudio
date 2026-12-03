package com.lowdragmc.entitystudio.core.montage;

import static com.lowdragmc.entitystudio.core.montage.MontagePlayerTest.clip;
import static com.lowdragmc.entitystudio.core.montage.MontagePlayerTest.simple;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.clip.Clip;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * One play following another (Unreal's {@code MontageSync_*}): a body's montage leading a weapon's, on two players
 * advanced on one frame clock. Steps are eighths of a second, so positions stay exact.
 */
class MontageSyncTest {

    private static final float STEP = 0.125f;
    private static final float EPS = 1e-4f;

    private final Clip bodyClip = clip("body", 2f);
    private final Clip weaponClip = clip("weapon", 2f);
    private final Montage body =
            simple(bodyClip, List.of(new MontageSection("A", 0f, "B"), new MontageSection("B", 1f)));
    private final Montage weapon =
            simple(weaponClip, List.of(new MontageSection("A", 0f, "B"), new MontageSection("B", 1f)));
    private final MontagePlayer leader = new MontagePlayer(new MontagePlayerTest.Library().with(bodyClip));
    private final MontagePlayer follower = new MontagePlayer(new MontagePlayerTest.Library().with(weaponClip));
    private long frame;

    private void bothPlaying() {
        leader.play(body);
        follower.play(weapon);
        assertTrue(follower.syncFollow(weapon, "", leader, body, ""));
    }

    /** One frame: the leader first, as a body ahead of the weapon attached to it. */
    private void leaderFirst(float dt) {
        frame++;
        leader.setSyncFrame(frame);
        follower.setSyncFrame(frame);
        leader.advance(dt);
        follower.advance(dt);
    }

    private void followerFirst(float dt) {
        frame++;
        leader.setSyncFrame(frame);
        follower.setSyncFrame(frame);
        follower.advance(dt);
        leader.advance(dt);
    }

    @Test
    void aFollowerAfterItsLeaderIsWhereTheLeaderIsAtItsRate() {
        bothPlaying();
        leader.setPosition(0.5f, body);
        leader.setPlayRate(2f, body);
        leaderFirst(STEP);
        assertEquals(0.75f, leader.position(body), EPS);
        assertEquals(leader.position(body), follower.position(weapon), EPS, "synced after both advanced");
        assertEquals(2f, follower.playRate(weapon), EPS, "and at the leader's rate");
        leaderFirst(STEP);
        assertEquals(1f, follower.position(weapon), EPS);
    }

    /**
     * Ahead of its leader, a follower is put where the leader was last frame and then advances by itself: Unreal's
     * frame of lag without a tick prerequisite, and no position set again after its own advance (notifies would fire
     * twice).
     */
    @Test
    void aFollowerBeforeItsLeaderTakesTheLeadersLastFrameThenAdvances() {
        bothPlaying();
        leader.setPosition(0.5f, body);
        followerFirst(STEP);
        assertEquals(0.625f, leader.position(body), EPS);
        assertEquals(0.625f, follower.position(weapon), EPS, "0.5 taken before its step, then its own step");
        leader.setPosition(1.25f, body);
        followerFirst(STEP);
        assertEquals(1.375f, follower.position(weapon), EPS);
    }

    /** Both in a section of the same name: the follower's next section is the leader's, so a loop is followed. */
    @Test
    void aSectionLinkIsFollowedWhenBothAreInASectionOfTheSameName() {
        bothPlaying();
        leader.setNextSection("A", "A", body);
        leaderFirst(STEP);
        MontageInstance mine = follower.activeInstance(weapon);
        assertEquals(
                weapon.sectionIndex("A"),
                mine.nextSectionIndex(weapon.sectionIndex("A")),
                "A loops on the follower too");
        for (int i = 0; i < 10; i++) {
            leaderFirst(STEP);
        }
        assertEquals("A", follower.currentSection(weapon), "still looping A where it would have gone on to B");
    }

    @Test
    void stoppedFollowingItGoesOnAtItsOwnPace() {
        bothPlaying();
        leaderFirst(STEP);
        follower.syncStopFollowing(weapon, "");
        assertNull(follower.activeInstance(weapon).syncLeader());
        leader.setPosition(1.5f, body);
        leaderFirst(STEP);
        assertEquals(0.25f, follower.position(weapon), EPS);
    }

    @Test
    void theLeaderEndingEndsTheFollowing() {
        bothPlaying();
        MontageInstance mine = follower.activeInstance(weapon);
        assertSame(leader.activeInstance(body), mine.syncLeader());
        leader.stop(0f, body);
        leaderFirst(STEP);
        assertNull(mine.syncLeader(), "a leader let go of lets its followers go");
    }

    @Test
    void bothMustBePlaying() {
        follower.play(weapon);
        assertFalse(follower.syncFollow(weapon, "", leader, body, ""));
        assertNull(follower.activeInstance(weapon).syncLeader());
    }
}
