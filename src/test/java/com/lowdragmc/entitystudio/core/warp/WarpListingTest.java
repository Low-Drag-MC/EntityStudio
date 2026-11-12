package com.lowdragmc.entitystudio.core.warp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import java.util.List;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

/**
 * <b>How a warp is written</b> — {@link WarpListing}, which {@code /es warp} prints and the debugger's Motion
 * Warping section reads its text from; and the verdicts {@link SwitchOffConditions} keeps for it.
 */
class WarpListingTest {

    private static final Vector3d ORIGIN = new Vector3d();

    /**
     * ⭐ {@code /es warp} still prints what it printed before the listing moved here: the targets as a list,
     * the conditions when there are any, then each montage move's warping with the windows open on it.
     */
    @Test
    void theCommandsLineIsWhatItAlwaysWas() {
        NotifyEvent window = WarpFixtures.window(0, 0f, 1f, new ScaleModifier(2f, 1f, 1f));
        Clip clip = WarpFixtures.travel("c", 1f, 4f, 0f, 0f);
        Montage montage = WarpFixtures.montage(new NotifyEvent[] {window}, clip);
        WarpFixtures.Body body = new WarpFixtures.Body(montage, clip);
        body.tick(0.1f);
        assertEquals(1, body.warping.activeCount(), "the playhead is inside the window");

        List<WarpTarget> targets = List.of(WarpTarget.at("a", 1, 2, 3), WarpTarget.at("b", 4, 5, 6, 90f));
        SwitchOffConditions conditions = new SwitchOffConditions();
        String bare = WarpListing.line(targets, conditions, List.of(body.warping));
        assertEquals("targets " + targets + " " + body.warping, bare, "no conditions, no conditions part");

        conditions.add(
                "a",
                new DistanceCondition(
                        SwitchOffEffect.CANCEL_WARPING,
                        DistanceCondition.Op.LESS_THAN,
                        DistanceCondition.Axes.ALL,
                        2f));
        String line = WarpListing.line(targets, conditions, List.of(body.warping, new MotionWarping()));
        assertEquals(
                "targets " + targets + " conditions " + conditions + " " + body.warping + " " + new MotionWarping(),
                line);
        assertTrue(line.contains("conditions {a=[distance < 2.0 -> CANCEL_WARPING]}"), line);
        assertTrue(line.contains("MotionWarping[1 window(s); #0 scale [0.00, 1.00) ACTIVE"), line);
        assertTrue(line.endsWith("MotionWarping[0 window(s)]"), "a move with no windows says so:\n" + line);
        assertEquals("targets []", WarpListing.line(List.of(), new SwitchOffConditions(), List.of()));
    }

    @Test
    void aWindowIsItsIndexKindAndSpan() {
        WarpWindow scale = new WarpWindow(3, 0.25f, 0.5f, new ScaleModifier(1f, 1f, 2f), "clip");
        assertEquals("#3 scale [0.25, 0.50)", WarpListing.window(scale));
        assertEquals("", WarpListing.aim(scale.modifier()), "a scale lands on no target");
        RootMotionModifier skew =
                SkewWarpModifier.builder().warpTargetName("ledge").build();
        assertEquals("ledge", WarpListing.aim(skew));
        assertEquals("#0 skew warp [0.00, 1.00)", WarpListing.window(new WarpWindow(0, 0f, 1f, skew, "m")));
    }

    @Test
    void theMoveSaysWhereItsPlayheadWas() {
        NotifyEvent window = WarpFixtures.window(0, 0.5f, 0.25f, new ScaleModifier(2f, 1f, 1f));
        Clip clip = WarpFixtures.travel("c", 1f, 4f, 0f, 0f);
        Montage montage = WarpFixtures.montage(new NotifyEvent[] {window}, clip);
        WarpFixtures.Body body = new WarpFixtures.Body(montage, clip);
        assertTrue(Float.isNaN(body.warping.lastPosition()), "nowhere before its first tick");
        body.tick(0.1f);
        body.tick(0.1f);
        assertEquals(0.2f, body.warping.lastPosition(), WarpFixtures.EPS);
        body.warping.reset();
        assertTrue(Float.isNaN(body.warping.lastPosition()), "and nowhere once it is over");
    }

    /**
     * A following target's place is re-read on each side every tick, so two copies are compared on what it
     * follows; a fixed one on all of it.
     */
    @Test
    void twoCopiesOfAFollowingTargetAgreeWhereverItHasGot() {
        WarpTarget server = WarpTarget.following("t", 7, "head", true, OffsetDirection.WORLD, null, 0f)
                .withTransform(1, 2, 3, 0f);
        WarpTarget client = server.withTransform(1.5, 2, 3, 10f);
        assertNotEquals(WarpListing.target(server), WarpListing.target(client), "the text says where each is");
        assertEquals(WarpListing.agreement(server), WarpListing.agreement(client), "but they agree");
        assertEquals("t following #7/head", WarpListing.agreement(server));
        assertNotEquals(
                WarpListing.agreement(server),
                WarpListing.agreement(server.withPaused(true, false)),
                "a pause is something to agree on");
        assertNotEquals(
                WarpListing.agreement(server),
                WarpListing.agreement(WarpTarget.following("t", 8, "head", true, OffsetDirection.WORLD, null, 0f)),
                "and so is what it follows");

        WarpTarget fixed = WarpTarget.at("f", 1, 2, 3);
        assertEquals(WarpListing.target(fixed), WarpListing.agreement(fixed), "a fixed target agrees on all of it");
        assertNotEquals(WarpListing.agreement(fixed), WarpListing.agreement(WarpTarget.at("f", 1, 2, 4)));
        // a target that stopped following (Cancel Follow) is fixed where it was: its place is agreed on again
        assertEquals(WarpListing.target(server.withFollow(false)), WarpListing.agreement(server.withFollow(false)));
    }

    /**
     * ⭐ What the last pass made of each condition — Unreal's {@code TRUE}/{@code FALSE} beside it — and the two
     * ways one is passed over without an answer, which are not "false".
     */
    @Test
    void eachConditionKeepsWhatTheLastPassMadeOfIt() {
        WarpTargetSet targets = new WarpTargetSet();
        targets.addOrUpdate(WarpTarget.at("near", 1f, 0f, 0f));
        targets.addOrUpdate(WarpTarget.at("far", 50f, 0f, 0f));
        SwitchOffConditions conditions = new SwitchOffConditions();
        SwitchOffCondition close = new DistanceCondition(
                SwitchOffEffect.PAUSE_WARPING, DistanceCondition.Op.LESS_THAN, DistanceCondition.Axes.ALL, 2f);
        conditions.add("near", close);
        conditions.add(
                "near",
                new DistanceCondition(
                        SwitchOffEffect.PAUSE_WARPING,
                        DistanceCondition.Op.LESS_THAN,
                        DistanceCondition.Axes.ALL,
                        2f,
                        false,
                        0)); // measures nothing
        conditions.add(
                "near",
                new DistanceCondition(
                        SwitchOffEffect.PAUSE_WARPING,
                        DistanceCondition.Op.LESS_THAN,
                        DistanceCondition.Axes.ALL,
                        2f,
                        false,
                        9)); // an entity nobody can find
        conditions.add("far", close);
        conditions.add("later", close);

        assertEquals(
                List.of(
                        SwitchOffConditions.Verdict.NOT_JUDGED,
                        SwitchOffConditions.Verdict.NOT_JUDGED,
                        SwitchOffConditions.Verdict.NOT_JUDGED,
                        SwitchOffConditions.Verdict.NOT_JUDGED,
                        SwitchOffConditions.Verdict.NOT_JUDGED),
                verdicts(conditions),
                "nothing has judged them yet");

        conditions.evaluate(targets, ORIGIN, 0f, EntityLocator.NONE, null);
        List<SwitchOffConditions.Judged> judged = conditions.judged();
        assertEquals("near", judged.get(0).target());
        assertEquals(close, judged.get(0).condition());
        assertEquals(
                List.of(
                        SwitchOffConditions.Verdict.TRUE,
                        SwitchOffConditions.Verdict.INVALID,
                        SwitchOffConditions.Verdict.NO_ANSWER,
                        SwitchOffConditions.Verdict.FALSE,
                        SwitchOffConditions.Verdict.NOT_JUDGED),
                verdicts(conditions),
                "a block away holds, fifty does not, and a name no target has is not reached");

        // a condition added after the pass has not been judged by it
        conditions.add("near", close);
        assertEquals(
                SwitchOffConditions.Verdict.NOT_JUDGED,
                conditions.judged().get(3).verdict());
        assertEquals(
                SwitchOffConditions.Verdict.TRUE, conditions.judged().get(0).verdict(), "the others keep theirs");

        // the target goes: its conditions are not reached by the next pass, and say so rather than what they said
        targets.remove("far");
        conditions.evaluate(targets, ORIGIN, 0f, EntityLocator.NONE, null);
        assertEquals(
                SwitchOffConditions.Verdict.NOT_JUDGED,
                conditions.judged().get(4).verdict());
        assertEquals(
                SwitchOffConditions.Verdict.TRUE,
                conditions.judged().get(3).verdict(),
                "and the one added late is judged now");
        assertTrue(
                conditions.toString().contains("near=[distance < 2.0 -> PAUSE_WARPING"),
                "the listing is the list it always was: " + conditions);
    }

    private static List<SwitchOffConditions.Verdict> verdicts(SwitchOffConditions conditions) {
        return conditions.judged().stream()
                .map(SwitchOffConditions.Judged::verdict)
                .toList();
    }
}
