package com.lowdragmc.entitystudio.core.warp;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static com.lowdragmc.entitystudio.core.warp.WarpFixtures.EPS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link SkewWarpModifier}: the skew arithmetic on its own, then the whole modifier driving a body
 * through a lunge, tick by tick, and where the body ends up.
 */
class SkewWarpModifierTest {

    // ---- the arithmetic (RootMotionModifier_SkewWarp.cpp:31-135) ----

    @Test
    void theWholeRemainingTravelWarpsExactlyOntoTheTarget() {
        Vector3f total = new Vector3f(4f, 0f, 0f);
        for (Vector3f target : new Vector3f[]{
                new Vector3f(8f, 0f, 0f),      // twice as far
                new Vector3f(2f, 0f, 0f),      // half as far
                new Vector3f(4f, 0f, 3f),      // beside
                new Vector3f(4f, 2f, -1f),     // above and beside
                new Vector3f(-3f, 0f, 1f)}) {  // behind
            Vector3f warped = SkewWarpModifier.warpTranslation(total, total, target, new Vector3f());
            assertEquals(target.x, warped.x, EPS, target.toString());
            assertEquals(target.y, warped.y, EPS, target.toString());
            assertEquals(target.z, warped.z, EPS, target.toString());
        }
        // and for a total that is not along an axis
        Vector3f diagonal = new Vector3f(1f, 1f, 1f);
        Vector3f target = new Vector3f(-2f, 0.5f, 3f);
        Vector3f warped = SkewWarpModifier.warpTranslation(diagonal, diagonal, target, new Vector3f());
        assertEquals(target.x, warped.x, EPS);
        assertEquals(target.y, warped.y, EPS);
        assertEquals(target.z, warped.z, EPS);
    }

    @Test
    void tickByTickAStraightLineLandsOnTheTargetToo() {
        // twenty ticks of a straight lunge, re-solved from where the body is each time
        Vector3f target = new Vector3f(6f, 0f, 4f);
        Vector3f total = new Vector3f(4f, 0f, 0f);
        Vector3f position = new Vector3f();
        Vector3f travelled = new Vector3f();
        for (int i = 0; i < 20; i++) {
            Vector3f remaining = new Vector3f(total).sub(travelled);
            Vector3f delta = new Vector3f(total).div(20f);
            Vector3f toTarget = new Vector3f(target).sub(position);
            Vector3f warped = SkewWarpModifier.warpTranslation(delta, remaining, toTarget, new Vector3f());
            position.add(warped);
            travelled.add(delta);
        }
        assertEquals(target.x, position.x, EPS);
        assertEquals(target.y, position.y, EPS);
        assertEquals(target.z, position.z, EPS);
    }

    @Test
    void aTargetBesideTheLineIsSteppedToward() {
        // the animation goes +x, the target is straight to the side: nothing along the line to
        // scale, so the step is pointed at the target and scaled by the ratio of the distances
        Vector3f delta = new Vector3f(1f, 0f, 0f);
        Vector3f total = new Vector3f(4f, 0f, 0f);
        Vector3f target = new Vector3f(0f, 0f, 8f);
        Vector3f warped = SkewWarpModifier.warpTranslation(delta, total, target, new Vector3f());
        assertEquals(0f, warped.x, EPS);
        assertEquals(2f, warped.z, EPS, "|delta| × |target| / |total| toward the target");
    }

    @Test
    void theDegenerateInputs() {
        Vector3f zero = SkewWarpModifier.warpTranslation(new Vector3f(), new Vector3f(4f, 0f, 0f),
                new Vector3f(8f, 0f, 0f), new Vector3f());
        assertEquals(0f, zero.length(), "no travel this tick: nothing to warp");
        Vector3f through = SkewWarpModifier.warpTranslation(new Vector3f(1f, 0f, 0f), new Vector3f(),
                new Vector3f(8f, 0f, 0f), new Vector3f());
        assertEquals(1f, through.x, EPS, "nothing left in the window: the tick's own travel");
        Vector3f nowhere = SkewWarpModifier.warpTranslation(new Vector3f(1f, 0f, 0f), new Vector3f(0f, 0f, 4f),
                new Vector3f(), new Vector3f());
        assertEquals(0f, nowhere.length(), "a target at the body: stand still");
    }

    // ---- the modifier on a body (RootMotionModifier_SkewWarp.cpp:137-274) ----

    /** A 1 s lunge of 4 model units along +x, one warp window over the whole of it. */
    private static WarpFixtures.Body lunge(RootMotionModifier modifier, float windowStart, float windowLength) {
        Clip clip = WarpFixtures.travel("lunge", 1f, 4f, 0f, 0f);
        Montage montage = WarpFixtures.montage(
                new NotifyEvent[]{WarpFixtures.window(1, windowStart, windowLength, modifier)}, clip);
        WarpFixtures.Body body = new WarpFixtures.Body(montage, clip);
        body.yaw = 180f;   // facing −z: the model's +x is the world's +x
        return body;
    }

    private static SkewWarpModifier.Builder skew() {
        return SkewWarpModifier.builder().warpTargetName("target").warpRotation(false);
    }

    @Test
    void aLungeArrivesAtItsTargetWhenTheWindowEnds() {
        WarpFixtures.Body body = lunge(skew().build(), 0f, 1f);
        body.targets.addOrUpdate(WarpTarget.at("target", 8f, 0f, 2f));
        body.run(1f, 0.05f);
        assertEquals(8f, body.position.x, EPS, "twice as far as the animation");
        assertEquals(2f, body.position.z, EPS, "and off to the side of it");
        assertEquals(0f, body.position.y, EPS);
    }

    @Test
    void withoutATargetTheAnimationPlaysAsAuthored() {
        WarpFixtures.Body body = lunge(skew().build(), 0f, 1f);
        body.run(1f, 0.05f);
        assertEquals(4f, body.position.x, EPS);
        assertEquals(0f, body.position.z, EPS);
        assertEquals(RootMotionModifier.Phase.DISABLED, body.warping.stateOf(0).phase);
        // a target added afterwards does not revive the window — Unreal's rule — but a playhead
        // moved back to the start is a new pass, and a new pass is a new activation
        body.trackPosition = 0.5f;
        body.position.zero();
        body.tick(0.05f);
        assertEquals(RootMotionModifier.Phase.DISABLED, body.warping.stateOf(0).phase, "a jump back inside: a new pass, still no target");
        body.targets.addOrUpdate(WarpTarget.at("target", 8f, 0f, 0f));
        body.tick(0.05f);
        assertEquals(RootMotionModifier.Phase.DISABLED, body.warping.stateOf(0).phase, "still quiet");
        body.trackPosition = 0f;
        body.position.zero();
        body.run(0.5f, 0.05f);
        assertEquals(RootMotionModifier.Phase.ACTIVE, body.warping.stateOf(0).phase,
                "a new pass through the window is a new activation");
        assertEquals(4f, body.position.x, EPS, "and it warps: half the window, half the way to 8");
    }

    @Test
    void ignoreVerticalKeepsTheAnimationsHeight() {
        WarpFixtures.Body body = lunge(skew().build(), 0f, 1f);
        body.targets.addOrUpdate(WarpTarget.at("target", 8f, 3f, 0f));
        body.run(1f, 0.05f);
        assertEquals(8f, body.position.x, EPS);
        assertEquals(0f, body.position.y, EPS, "the target's height is not the animation's business");

        WarpFixtures.Body climbing = lunge(skew().ignoreVertical(false).build(), 0f, 1f);
        climbing.targets.addOrUpdate(WarpTarget.at("target", 8f, 3f, 0f));
        climbing.run(1f, 0.05f);
        assertEquals(3f, climbing.position.y, EPS, "unless asked");

        // ⚠️ And the height the animation still has to climb AFTER the window, which
        // subtractRemainingRootMotion takes off the target: with the vertical ignored that is not
        // a height to aim UNDER either. Unreal's bIgnoreZAxis puts the target at the body's own
        // height every tick, so the window's climb is warped away along with everything else
        // vertical — the body arrives at its own height, not a block under it
        Clip climb = WarpFixtures.travel("climb", 1f, 4f, 2f, 0f);
        Montage montage = WarpFixtures.montage(new NotifyEvent[]{WarpFixtures.window(1, 0f, 0.5f,
                skew().subtractRemainingRootMotion(true).build())}, climb);
        WarpFixtures.Body stairs = new WarpFixtures.Body(montage, climb);
        stairs.yaw = 180f;
        stairs.targets.addOrUpdate(WarpTarget.at("target", 4f, 0f, 0f));
        stairs.run(0.5f, 0.05f);
        assertEquals(2f, stairs.position.x, EPS, "the window aims short by the two blocks still to come");
        assertEquals(0f, stairs.position.y, EPS, "at its own height, not a block under it");
    }

    @Test
    void theClampBoundsHowMuchFasterThanTheAnimationTheBodyMoves() {
        WarpFixtures.Body body = lunge(skew().maxSpeedClampRatio(2f).build(), 0f, 1f);
        body.targets.addOrUpdate(WarpTarget.at("target", 40f, 0f, 0f));
        float animationStep = 4f * 0.05f;
        body.run(1f, 0.05f);
        assertEquals(8f, body.position.x, 1e-2f, "at most twice the animation's speed, so twice its distance");
        assertTrue(body.lastStep.length() <= animationStep * 2f + EPS);
    }

    @Test
    void subtractRemainingRootMotionArrivesAtTheAnimationsEndInstead() {
        // the window covers the first half; the animation keeps going for the second
        WarpFixtures.Body body = lunge(skew().build(), 0f, 0.5f);
        body.targets.addOrUpdate(WarpTarget.at("target", 6f, 0f, 0f));
        body.run(0.5f, 0.05f);
        assertEquals(6f, body.position.x, EPS, "the window lands on the target");
        body.run(1f, 0.05f);
        assertEquals(8f, body.position.x, EPS, "and the rest of the animation carries on past it");

        WarpFixtures.Body subtracting = lunge(skew().subtractRemainingRootMotion(true).build(), 0f, 0.5f);
        subtracting.targets.addOrUpdate(WarpTarget.at("target", 6f, 0f, 0f));
        subtracting.run(0.5f, 0.05f);
        assertEquals(4f, subtracting.position.x, EPS, "the window aims short by what is still to come");
        subtracting.run(1f, 0.05f);
        assertEquals(6f, subtracting.position.x, EPS, "so the animation's end is on the target");
    }

    @Test
    void aWindowWithNoTravelAddsAnEasedTranslation() {
        Clip still = WarpFixtures.travel("still", 1f, 0f, 0f, 0f);
        Montage montage = WarpFixtures.montage(new NotifyEvent[]{WarpFixtures.window(1, 0f, 1f,
                skew().addTranslationEasing(AlphaBlendOption.LINEAR, null).build())}, still);
        WarpFixtures.Body body = new WarpFixtures.Body(montage, still);
        body.yaw = 180f;
        body.targets.addOrUpdate(WarpTarget.at("target", 2f, 0f, 1f));
        body.run(0.5f, 0.05f);
        assertEquals(1f, body.position.x, EPS, "linear: halfway at half time");
        assertEquals(0.5f, body.position.z, EPS);
        body.run(1f, 0.05f);
        assertEquals(2f, body.position.x, EPS);
        assertEquals(1f, body.position.z, EPS);

        // the default easing is Unreal's hermite: past halfway at half time is false, but it arrives
        WarpFixtures.Body eased = new WarpFixtures.Body(WarpFixtures.montage(new NotifyEvent[]{
                WarpFixtures.window(1, 0f, 1f, skew().build())}, still), still);
        eased.yaw = 180f;
        eased.targets.addOrUpdate(WarpTarget.at("target", 2f, 0f, 0f));
        eased.run(0.25f, 0.05f);
        // ⚠️ Well under the linear 0.5, not just under it: linear lands at 0.4999 in floats and
        // "under 0.5" was true of an easing that did nothing
        assertTrue(eased.position.x < 0.4f, "slow start: " + eased.position.x);
        eased.run(1f, 0.05f);
        assertEquals(2f, eased.position.x, EPS);
    }

    @Test
    void theTravelPastTheWindowsEndPassesThroughUnwarped() {
        // the window ends inside a tick (0.525 with 0.05 ticks): what lies past it is the animation's own
        WarpFixtures.Body body = lunge(skew().build(), 0f, 0.525f);
        body.targets.addOrUpdate(WarpTarget.at("target", 2f, 0f, 0f));
        body.run(1f, 0.05f);
        float unwarpedRest = 4f * (1f - 0.525f);
        assertEquals(2f + unwarpedRest, body.position.x, EPS);
    }

    @Test
    void theTwoPausesFreezeOrLetTheAnimationThrough() {
        WarpFixtures.Body body = lunge(skew().build(), 0f, 1f);
        body.targets.addOrUpdate(WarpTarget.at("target", 8f, 0f, 0f).withPaused(false, true));
        body.run(0.5f, 0.05f);
        assertEquals(0f, body.position.x, EPS, "root motion paused: in place");
        body.targets.addOrUpdate(body.targets.find("target").withPaused(true, false));
        body.run(1f, 0.05f);
        assertEquals(2f, body.position.x, EPS, "warping paused: the animation's own half a lunge");
    }

    @Test
    void aTargetThatMovesIsFollowedAndReAnchorsTheAddedTranslation() {
        WarpFixtures.Body body = lunge(skew().build(), 0f, 1f);
        body.targets.addOrUpdate(WarpTarget.at("target", 8f, 0f, 0f));
        body.run(0.5f, 0.05f);
        float actualStart = body.warping.stateOf(0).actualStartTime;
        assertEquals(0f, actualStart, EPS);
        body.targets.addOrUpdate(WarpTarget.at("target", 8f, 0f, 4f));
        body.tick(0.05f);
        assertEquals(0.5f, body.warping.stateOf(0).actualStartTime, EPS, "re-anchored when the target moved");
        assertEquals(body.warping.stateOf(0).start.x, body.position.x - body.lastStep.x, EPS,
                "from where the body was when it noticed");
        body.run(1f, 0.05f);
        assertEquals(8f, body.position.x, EPS);
        assertEquals(4f, body.position.z, EPS, "the rest of the lunge bends to the new target");
    }

    @Test
    void theModifierOwnsTheTurnWhenItWarpsRotationAndOtherwiseLeavesItToTheSetting() {
        WarpFixtures.Body warping = lunge(SkewWarpModifier.builder().warpTargetName("target").build(), 0f, 1f);
        warping.targets.addOrUpdate(WarpTarget.at("target", 8f, 0f, 0f));
        warping.ctx.turningAllowed = true;
        warping.tick(0.05f);
        assertTrue(warping.ctx.rotationWarped);
        assertTrue(warping.ctx.turns, "a rotation warp owns the turn even when turning is allowed");

        WarpFixtures.Body translating = lunge(skew().build(), 0f, 1f);
        translating.targets.addOrUpdate(WarpTarget.at("target", 8f, 0f, 0f));
        translating.ctx.turningAllowed = true;
        translating.tick(0.05f);
        assertFalse(translating.ctx.rotationWarped);
        assertFalse(translating.ctx.turns, "allowed to turn, and nothing warps the rotation: the mode's turn");
        translating.ctx.turningAllowed = false;
        translating.tick(0.05f);
        assertTrue(translating.ctx.turns, "Unreal's default: the animation owns the turn while it plays");
    }
}
