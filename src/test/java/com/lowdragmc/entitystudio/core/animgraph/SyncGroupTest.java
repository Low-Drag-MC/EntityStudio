package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.animgraph.nodes.PhasedPlayer;
import com.lowdragmc.entitystudio.core.animgraph.nodes.SequencePlayerNode;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.SyncMarker;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.TestNotifies;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Sync groups (design doc 06 §7). Two clips of different lengths blended together drift apart on
 * their own clocks — feet sliding is exactly that drift. In a group the highest-weighted leader
 * runs on its own clock and the rest follow it, at its rate or by its markers.
 */
public class SyncGroupTest {

    private static final float EPS = 1e-3f;

    /**
     * Two players blended by Alpha, both in group "locomotion". Walk is 1s, run 0.5s.
     *
     * @param runRole the run player's role, so a test can force who may lead
     */
    private static IRGraph twoPlayers(String runRole) {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("Alpha", VarType.FLOAT, 0f);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend = g.add(NodeTypeIds.BLEND);
        IRNode walk = g.add(
                NodeTypeIds.SEQUENCE_PLAYER,
                opts("clip", "walk", "syncGroup", "locomotion", "syncRole", "CAN_BE_LEADER"));
        IRNode run =
                g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "run", "syncGroup", "locomotion", "syncRole", runRole));
        IRNode alpha = g.add(NodeTypeIds.VAR_GET, opts("var", "Alpha"));
        g.wire(walk, "pose", blend, "a");
        g.wire(run, "pose", blend, "b");
        g.wire(alpha, "out", blend, "alpha");
        g.wire(blend, "pose", out, "result");
        return g.build();
    }

    private static AnimGraphInstance instance(IRGraph ir) {
        return AnimGraphBinding.bind(
                        compileOk(ir),
                        skeleton3(),
                        resolver(constX("walk", "spine", 1f, 1f, true), constX("run", "spine", 2f, 0.5f, true)))
                .newInstance();
    }

    /** The players in graph order: walk first, run second. */
    private static List<PhasedPlayer> players(AnimGraphInstance instance) {
        List<PhasedPlayer> found = new ArrayList<>();
        instance.binding().graph().mainRoot().visitSubtree(node -> {
            if (node instanceof PhasedPlayer player) {
                found.add(player);
            }
        });
        assertEquals(2, found.size());
        return found;
    }

    private static void setAlpha(AnimGraphInstance instance, float alpha) {
        instance.setFloat(instance.paramIndex("Alpha"), alpha);
    }

    @Test
    void groupedPlayersStayOnOnePhase() {
        AnimGraphInstance instance = instance(twoPlayers("CAN_BE_LEADER"));
        List<PhasedPlayer> players = players(instance);
        setAlpha(instance, 0.5f);

        instance.update(0f); // first frame establishes the leader
        for (int i = 0; i < 20; i++) {
            instance.update(0.05f);
            assertEquals(
                    players.get(0).playbackRatio(instance),
                    players.get(1).playbackRatio(instance),
                    EPS,
                    "a 1s and a 0.5s clip must sit at the same fraction of their cycles");
        }
    }

    /** Without a group the same two clips drift apart — the property the group exists to prevent. */
    @Test
    void ungroupedPlayersDrift() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("Alpha", VarType.FLOAT, 0.5f);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend = g.add(NodeTypeIds.BLEND);
        IRNode walk = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "walk"));
        IRNode run = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "run"));
        IRNode alpha = g.add(NodeTypeIds.VAR_GET, opts("var", "Alpha"));
        g.wire(walk, "pose", blend, "a");
        g.wire(run, "pose", blend, "b");
        g.wire(alpha, "out", blend, "alpha");
        g.wire(blend, "pose", out, "result");

        AnimGraphInstance instance = instance(g.build());
        List<PhasedPlayer> players = players(instance);
        instance.update(0f);
        instance.update(0.25f);
        assertNotEquals(
                players.get(0).playbackRatio(instance),
                players.get(1).playbackRatio(instance),
                0.05f,
                "unsynced players run on their own clocks");
    }

    /** The heaviest candidate sets the rate: at full run weight the group runs the 0.5s cycle. */
    @Test
    void theHeaviestCandidateSetsTheRate() {
        AnimGraphInstance instance = instance(twoPlayers("CAN_BE_LEADER"));
        List<PhasedPlayer> players = players(instance);

        setAlpha(instance, 1f); // all run
        instance.update(0f); // frame 1 picks the leader
        instance.update(0.25f); // half of a 0.5s cycle
        assertEquals(0.5f, players.get(1).playbackRatio(instance), 0.02f);
    }

    @Test
    void alwaysFollowerNeverLeads() {
        AnimGraphInstance instance = instance(twoPlayers("ALWAYS_FOLLOWER"));
        List<PhasedPlayer> players = players(instance);

        // run dominates the blend but may not lead; walk keeps enough weight to still be updated
        // (a fully faded-out player is pruned, so it could not be a candidate either way)
        setAlpha(instance, 0.9f);
        instance.update(0f);
        instance.update(0.25f);
        // walk (1s) leads, so a quarter second is a quarter of a cycle, not a half
        assertEquals(0.25f, players.get(0).playbackRatio(instance), 0.02f);
        assertEquals(0.25f, players.get(1).playbackRatio(instance), 0.02f);
    }

    /**
     * When the weights shift the lead from walk to run, the walk it leaves behind must not jump: a
     * phase jump here is a visible foot pop. It takes its own step the frame the lead changes and
     * the run's rate after, phase-synced and marker-synced alike. Both stay updated (Alpha strictly
     * between 0 and 1): a pruned side cannot jump, so it proves nothing. The new leader's side is
     * {@link #aNewLeaderKeepsItsPlaceAndDoesNotReplayAPassedNotify}.
     */
    @Test
    void changingLeaderDoesNotJumpThePhase() {
        assertTheOldLeaderCarriesOn(instance(twoPlayers("CAN_BE_LEADER")), "unmarked: ");
        assertTheOldLeaderCarriesOn(markedInstance("CAN_BE_LEADER"), "marked: ");
    }

    private static void assertTheOldLeaderCarriesOn(AnimGraphInstance instance, String fixture) {
        PhasedPlayer walk = players(instance).get(0);
        setAlpha(instance, 0.4f); // walk leads
        instance.update(0f);
        for (int i = 0; i < 6; i++) {
            instance.update(0.05f);
        }

        setAlpha(instance, 0.6f); // the run takes the lead at the end of the next update
        float before = walk.playbackRatio(instance);
        instance.update(0.05f);
        assertEquals(
                0.05f,
                forwardStep(before, walk.playbackRatio(instance)),
                1e-4f,
                fixture + "still leading that frame: its own 0.05 s of a 1 s cycle");
        // the two clips' marker stretches are both half a cycle, so by marker too the walk moves as the run does
        for (int i = 0; i < 3; i++) {
            before = walk.playbackRatio(instance);
            instance.update(0.05f);
            assertEquals(
                    0.1f,
                    forwardStep(before, walk.playbackRatio(instance)),
                    1e-4f,
                    fixture + "frame " + i + " after: at the 0.5 s run's rate, a tenth of a cycle");
        }
    }

    /** A player whose branch is pruned contributes no candidacy, so the rate survives. */
    @Test
    void prunedMembersDoNotHijackTheRate() {
        AnimGraphInstance instance = instance(twoPlayers("CAN_BE_LEADER"));
        List<PhasedPlayer> players = players(instance);

        setAlpha(instance, 0f); // run is fully faded out and never updated
        instance.update(0f);
        instance.update(0.5f);
        assertEquals(0.5f, players.get(0).playbackRatio(instance), 0.02f, "walk's own 1s cycle sets the rate");
    }

    // ---- marker sync (Unreal's FAnimSyncMarker), layered on top of the phase sync above

    /**
     * The markers are at different fractions of the two cycles, and that is the whole
     * point of the fixture: walk steps at 10% and 60% of its second, run at 30% and 80% of its half
     * second. Put them at the same fractions and phase sync and marker sync agree everywhere, so a
     * completely absent implementation passes.
     */
    private static AnimGraphInstance markedInstance(String runRole) {
        Clip walk = marked("walk", 1f, 0.1f, 0.6f);
        Clip run = marked("run", 0.5f, 0.15f, 0.4f);
        return AnimGraphBinding.bind(compileOk(twoPlayers(runRole)), skeleton3(), resolver(walk, run))
                .newInstance();
    }

    private static Clip marked(String name, float duration, float left, float right) {
        return marked(name, duration, left, right, false);
    }

    /** The same, carrying notifies, and when {@code travels} one unit of root motion along +Z a cycle. */
    private static Clip marked(
            String name, float duration, float left, float right, boolean travels, NotifyEvent... notifies) {
        RootMotionTrack motion = null;
        if (travels) {
            Track travel = new Track(
                    "root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0, duration}, new float[] {
                        0, 0, 0, 0, 0, 1
                    });
            motion = new RootMotionTrack(travel, duration);
        }
        Clip clip = new Clip(
                name,
                duration,
                true,
                new Track[] {linearXTrack("spine", 0f, 1f, duration)},
                notifies,
                new ClipCurve[0],
                new SyncMarker[] {new SyncMarker(left, "LeftFoot"), new SyncMarker(right, "RightFoot")},
                motion);
        // offered, or the travel moves nothing under any mode
        return travels ? clip.withRootMotionEnabled(true) : clip;
    }

    /**
     * The payoff. With markers, the two players sit at different fractions of their own
     * cycles — because that is what it takes for their feet to be in the same place.
     *
     * <p>Phase sync's guarantee is exactly that the two ratios are equal, which
     * {@link #groupedPlayersStayOnOnePhase} asserts. So this asserting they are unequal is
     * not a weaker statement of the same thing: the two tests cannot both pass by accident, and if
     * marker sync silently stopped engaging this one fails immediately.
     */
    @Test
    void markersPutTheFeetTogetherRatherThanThePhases() {
        // alpha 0.5, not 0: a fully faded-out player is pruned and never updated at all, so its
        // playhead sits at 0 and every assertion about where it is passes or fails for that reason
        // instead. ALWAYS_FOLLOWER is what pins the walk as leader while both still carry weight.
        AnimGraphInstance instance = markedInstance("ALWAYS_FOLLOWER");
        List<PhasedPlayer> players = players(instance);
        setAlpha(instance, 0.5f);

        instance.update(0f);
        for (int i = 0; i < 12; i++) {
            instance.update(0.03f);
        }

        float walkRatio = players.get(0).playbackRatio(instance);
        float runRatio = players.get(1).playbackRatio(instance);
        // Asserted as the invariant rather than by recomputing the follower's time from the
        // leader's: timeFor() takes the follower's current playhead to break ties, so feeding it
        // back in would be checking the implementation against itself.
        MarkerSync.Position walkAt = MarkerSync.positionAt(marked("walk", 1f, 0.1f, 0.6f), walkRatio);
        MarkerSync.Position runAt = MarkerSync.positionAt(marked("run", 0.5f, 0.15f, 0.4f), runRatio * 0.5f);

        assertEquals(walkAt.previousName(), runAt.previousName(), "both are past the same foot");
        assertEquals(walkAt.nextName(), runAt.nextName(), "and heading for the same one");
        assertEquals(
                walkAt.alpha(),
                runAt.alpha(),
                0.02f,
                "and the same fraction of the way between them — which is where the feet are");

        assertNotEquals(
                walkRatio,
                runRatio,
                0.05f,
                "and that is emphatically NOT the same fraction of the two cycles, which is all "
                        + "phase sync can offer and the whole reason markers exist");
    }

    /**
     * A group whose clips carry no markers keeps doing exactly what it did before — the feature is
     * opt-in by data, so every blueprint written before markers existed is untouched.
     */
    @Test
    void withoutMarkersTheGroupIsStillPhaseSynced() {
        AnimGraphInstance instance = instance(twoPlayers("CAN_BE_LEADER"));
        List<PhasedPlayer> players = players(instance);
        setAlpha(instance, 0.5f);

        instance.update(0f);
        for (int i = 0; i < 12; i++) {
            instance.update(0.03f);
        }

        assertEquals(
                players.get(0).playbackRatio(instance),
                players.get(1).playbackRatio(instance),
                EPS,
                "no markers anywhere, so the phase is still the whole contract");
    }

    /**
     * One clip marked up and the other not is the state a project passes through while an author
     * is doing the work, and it must not be worse than neither being marked.
     *
     * <p>The unmarked follower cannot honour a position it has no names for, so it stays on phase
     * sync rather than being handed a guess.
     */
    @Test
    void aFollowerWithNoMarkersFallsBackToPhaseRatherThanGuessing() {
        Clip walk = marked("walk", 1f, 0.1f, 0.6f);
        Clip run = constX("run", "spine", 2f, 0.5f, true); // no markers at all
        AnimGraphInstance instance = AnimGraphBinding.bind(
                        compileOk(twoPlayers("ALWAYS_FOLLOWER")), skeleton3(), resolver(walk, run))
                .newInstance();
        List<PhasedPlayer> players = players(instance);
        setAlpha(instance, 0.5f);

        instance.update(0f);
        for (int i = 0; i < 12; i++) {
            instance.update(0.03f);
        }

        assertEquals(
                players.get(0).playbackRatio(instance),
                players.get(1).playbackRatio(instance),
                EPS,
                "the unmarked run stayed on the group phase");
    }

    @Test
    void resetClearsTheGroupPhase() {
        AnimGraphInstance instance = instance(twoPlayers("CAN_BE_LEADER"));
        List<PhasedPlayer> players = players(instance);
        setAlpha(instance, 0.5f);
        instance.update(0f);
        instance.update(0.4f);
        assertTrue(players.get(0).playbackRatio(instance) > 0.1f);

        instance.resetToInitial();
        instance.update(0f);
        assertEquals(0f, players.get(0).playbackRatio(instance), EPS);
    }

    // ---- the leader runs on its own clock, the group follows it, and nobody steps back (Unreal's TickAssetPlayer)

    /** {@link #twoPlayers} with the run always following and the walk's play rate on a variable. */
    private static IRGraph walkRateGraph() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("Alpha", VarType.FLOAT, 0.5f);
        g.var("WalkRate", VarType.FLOAT, 1f);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend = g.add(NodeTypeIds.BLEND);
        IRNode walk = g.add(
                NodeTypeIds.SEQUENCE_PLAYER,
                opts("clip", "walk", "syncGroup", "locomotion", "syncRole", "CAN_BE_LEADER"));
        IRNode run = g.add(
                NodeTypeIds.SEQUENCE_PLAYER,
                opts("clip", "run", "syncGroup", "locomotion", "syncRole", "ALWAYS_FOLLOWER"));
        IRNode alpha = g.add(NodeTypeIds.VAR_GET, opts("var", "Alpha"));
        IRNode rate = g.add(NodeTypeIds.VAR_GET, opts("var", "WalkRate"));
        g.wire(walk, "pose", blend, "a");
        g.wire(run, "pose", blend, "b");
        g.wire(alpha, "out", blend, "alpha");
        g.wire(rate, "out", walk, "playRate");
        g.wire(blend, "pose", out, "result");
        return g.build();
    }

    /** How far a playhead moved between two ratios, forward across the loop seam; negative when it went back. */
    private static float forwardStep(float before, float after) {
        float step = after - before;
        return step < -0.5f ? step + 1f : step;
    }

    /** Whether a forward step of {@code step} from {@code from} passed {@code at}, all as fractions of a cycle. */
    private static boolean crosses(float from, float step, float at) {
        float ahead = at - from;
        if (ahead <= 0f) {
            ahead += 1f;
        }
        return ahead <= step;
    }

    /**
     * Whether {@link #walkRateGraph}'s two players are together: at the same marker position when marked, else at the
     * same fraction of their cycles (they start together, and phase sync keeps the offset).
     */
    private static void assertInStep(
            AnimGraphInstance instance, Clip walkClip, Clip runClip, boolean marked, String message) {
        List<PhasedPlayer> players = players(instance);
        float walk = players.get(0).playbackRatio(instance);
        float run = players.get(1).playbackRatio(instance);
        if (marked) {
            MarkerSync.Position walkAt = MarkerSync.positionAt(walkClip, walk * walkClip.duration());
            MarkerSync.Position runAt = MarkerSync.positionAt(runClip, run * runClip.duration());
            assertEquals(walkAt.nextName(), runAt.nextName(), message);
            assertEquals(walkAt.alpha(), runAt.alpha(), 1e-3f, message);
        } else {
            assertEquals(walk, run, 1e-4f, message);
        }
    }

    /** How far a playhead moved between two ratios the short way round the loop seam, signed. */
    private static float signedStep(float before, float after) {
        float step = after - before;
        return step > 0.5f ? step - 1f : step < -0.5f ? step + 1f : step;
    }

    /** How many notifies the last update queued from {@code clip}. */
    private static long fired(AnimGraphInstance instance, String clip) {
        return instance.notifyQueue().refs().stream()
                .filter(ref -> ref.sourceName().equals(clip))
                .count();
    }

    /**
     * The leader plays as it would ungrouped: its own time step × its own play rate, the frame its
     * rate changes included, with markers and without. The group takes its place from the leader
     * rather than putting the leader where it expected it, and the follower is back in step the
     * frame after.
     */
    @Test
    void theLeaderAdvancesOnItsOwnClock() {
        assertLeaderRunsOnItsOwnClock(marked("walk", 1f, 0.1f, 0.6f), marked("run", 0.5f, 0.15f, 0.4f), true);
        assertLeaderRunsOnItsOwnClock(
                constX("walk", "spine", 1f, 1f, true), constX("run", "spine", 2f, 0.5f, true), false);
    }

    private static void assertLeaderRunsOnItsOwnClock(Clip walkClip, Clip runClip, boolean marked) {
        AnimGraphInstance instance = AnimGraphBinding.bind(
                        compileOk(walkRateGraph()), skeleton3(), resolver(walkClip, runClip))
                .newInstance();
        List<PhasedPlayer> players = players(instance);
        PhasedPlayer walk = players.get(0);
        PhasedPlayer run = players.get(1);
        String fixture = marked ? "marked: " : "unmarked: ";

        instance.update(0f);
        for (int i = 0; i < 3; i++) {
            instance.update(0.1f);
        }
        assertEquals(0.3f, walk.playbackRatio(instance), 1e-4f, fixture + "three tenths at rate 1");

        instance.setFloat(instance.paramIndex("WalkRate"), 2f);
        instance.update(0.1f);
        assertEquals(
                0.5f,
                walk.playbackRatio(instance),
                1e-4f,
                fixture + "0.1s at rate 2 is two tenths, the frame the rate changed too");
        instance.update(0.1f);
        assertEquals(0.7f, walk.playbackRatio(instance), 1e-4f, fixture + "and the frame after");

        assertInStep(
                instance, walkClip, runClip, marked, fixture + "the follower made up the step it was a frame late");

        // stopped: the follower the group sent on at the old rate for one frame waits rather than coming back
        instance.setFloat(instance.paramIndex("WalkRate"), 0f);
        instance.update(0.1f);
        assertEquals(0.7f, walk.playbackRatio(instance), 1e-4f, fixture + "rate 0 stands still");
        float ahead = run.playbackRatio(instance);
        instance.update(0.1f);
        instance.update(0.1f);
        assertEquals(
                ahead, run.playbackRatio(instance), 1e-4f, fixture + "the follower holds instead of stepping back");
    }

    /**
     * When the lead passes from walk to run, the run keeps its place and the group follows it.
     *
     * <p>The two clips' markers sit at different fractions of their cycles (the run is 0.2 of a
     * cycle further on than the walk at the same footfall), so a group that carried the walk's
     * phase over and put the run at that fraction of its own cycle pulls it a tenth of a second
     * back, over a footstep it had already played: once going back, once coming forward again.
     */
    @Test
    void aNewLeaderKeepsItsPlaceAndDoesNotReplayAPassedNotify() {
        Clip walk = marked("walk", 1f, 0.1f, 0.6f);
        Clip run = marked(
                "run",
                0.5f,
                0.15f,
                0.4f,
                false,
                TestNotifies.point(0.26f, "step").withTriggerOnFollower(true));
        AnimGraphInstance instance = AnimGraphBinding.bind(
                        compileOk(twoPlayers("CAN_BE_LEADER")), skeleton3(), resolver(walk, run))
                .newInstance();
        PhasedPlayer runPlayer = players(instance).get(1);

        setAlpha(instance, 0.4f); // the walk leads and the run follows it by marker
        instance.update(0f);
        long fires = 0;
        for (int i = 0; i < 7; i++) {
            instance.update(0.05f);
            fires += fired(instance, "run");
        }
        assertEquals(1, fires, "following, the run passed its footstep at 0.26s once (it is at 0.275s)");

        setAlpha(instance, 0.6f); // the run takes the lead at the end of the next update
        for (int i = 0; i < 6; i++) {
            float before = runPlayer.playbackRatio(instance);
            instance.update(0.05f);
            float step = forwardStep(before, runPlayer.playbackRatio(instance));
            assertTrue(step >= -1e-5f && step < 0.5f, "frame " + i + ": the run moved " + step + " of its cycle");
            fires += fired(instance, "run");
        }
        assertEquals(1, fires, "nothing the run had passed fired again");
        // one following step to 0.3s, then five at its own 0.05s a frame
        assertEquals(0.1f, runPlayer.playbackRatio(instance), 1e-3f, "the new leader kept its own clock");
    }

    /**
     * A follower only ever moves forward, and a notify that fires from followers too fires once
     * each time it is passed, while the lead changes hands every eight frames between two clips
     * whose markers sit at different fractions of their cycles.
     *
     * <p>The walk also carries root motion: a follower stepping back would hand the owner travel
     * backwards.
     */
    @Test
    void aFollowerNeverStepsBackAndFiresOncePerPass() {
        Clip walk = marked(
                "walk", 1f, 0.1f, 0.6f, true, TestNotifies.point(0.38f, "step").withTriggerOnFollower(true));
        Clip run = marked("run", 0.5f, 0.15f, 0.4f);
        IRGraph graph = twoPlayers("CAN_BE_LEADER").withRootMotionMode(RootMotionMode.ROOT_MOTION_FROM_EVERYTHING);
        AnimGraphInstance instance = AnimGraphBinding.bind(compileOk(graph), skeleton3(), resolver(walk, run))
                .newInstance();
        List<PhasedPlayer> players = players(instance);
        PhasedPlayer walkPlayer = players.get(0);
        PhasedPlayer runPlayer = players.get(1);
        float[] motion = new float[4];

        setAlpha(instance, 0.4f);
        instance.update(0f);
        instance.consumeRootMotion(motion);
        int passes = 0;
        float moved = 0f;
        for (int i = 0; i < 80; i++) {
            setAlpha(instance, (i / 8) % 2 == 0 ? 0.4f : 0.6f); // the walk leads, then the run, then the walk...
            float walkBefore = walkPlayer.playbackRatio(instance);
            float runBefore = runPlayer.playbackRatio(instance);
            instance.update(0.05f);
            float walkStep = forwardStep(walkBefore, walkPlayer.playbackRatio(instance));
            float runStep = forwardStep(runBefore, runPlayer.playbackRatio(instance));
            assertTrue(walkStep >= -1e-5f && walkStep < 0.5f, "frame " + i + ": the walk moved " + walkStep);
            assertTrue(runStep >= -1e-5f && runStep < 0.5f, "frame " + i + ": the run moved " + runStep);

            boolean crossed = crosses(walkBefore, walkStep, 0.38f);
            assertEquals(crossed ? 1 : 0, fired(instance, "walk"), "frame " + i + ": the walk's footstep");
            passes += crossed ? 1 : 0;

            instance.consumeRootMotion(motion);
            assertTrue(motion[2] >= -1e-6f, "frame " + i + ": the owner was moved back by " + motion[2]);
            moved += motion[2];
        }
        assertTrue(passes >= 4, "the walk went round " + passes + " times, leading and following");
        assertTrue(moved > 0.5f, "and the owner was moved forward by it: " + moved);
    }

    /**
     * A leader playing backwards takes its followers with it at its rate, and forwards again the frame after it turns
     * round, as Unreal's followers take the leader's position. Held to their own direction instead, a marked follower
     * waits until the leader is half a cycle off and then jumps, and an unmarked one stays frozen after the leader
     * turns forward for as long as it went back.
     */
    @Test
    void aLeaderPlayingBackwardsTakesItsFollowersWithIt() {
        assertFollowersReverseWithTheLeader(marked("walk", 1f, 0.1f, 0.6f), marked("run", 0.5f, 0.15f, 0.4f), true);
        assertFollowersReverseWithTheLeader(
                constX("walk", "spine", 1f, 1f, true), constX("run", "spine", 2f, 0.5f, true), false);
    }

    private static void assertFollowersReverseWithTheLeader(Clip walkClip, Clip runClip, boolean marked) {
        AnimGraphInstance instance = AnimGraphBinding.bind(
                        compileOk(walkRateGraph()), skeleton3(), resolver(walkClip, runClip))
                .newInstance();
        PhasedPlayer run = players(instance).get(1);
        String fixture = marked ? "marked: " : "unmarked: ";
        int rate = instance.paramIndex("WalkRate");

        instance.update(0f);
        for (int i = 0; i < 3; i++) {
            instance.update(0.1f);
        }
        // the frame it turns round the follower is sent on the old way, and the frame after brings it back
        instance.setFloat(rate, -1f);
        instance.update(0.1f);
        instance.update(0.1f);
        assertInStep(instance, walkClip, runClip, marked, fixture + "back in step after turning round");
        // two whole cycles backwards, across the loop seam twice
        for (int i = 0; i < 20; i++) {
            float before = run.playbackRatio(instance);
            instance.update(0.1f);
            // both clips' marker stretches are half a cycle, so by marker too the run moves as the walk does
            assertEquals(
                    -0.1f,
                    signedStep(before, run.playbackRatio(instance)),
                    1e-4f,
                    fixture + "frame " + i + ": back with the leader, a tenth of a cycle");
            assertInStep(instance, walkClip, runClip, marked, fixture + "frame " + i + ": in step going back");
        }

        instance.setFloat(rate, 1f);
        instance.update(0.1f);
        instance.update(0.1f);
        assertInStep(instance, walkClip, runClip, marked, fixture + "back in step after turning forward");
        float before = run.playbackRatio(instance);
        instance.update(0.1f);
        assertEquals(
                0.1f,
                signedStep(before, run.playbackRatio(instance)),
                1e-4f,
                fixture + "forwards with it at once, not frozen for as long as it went back");
    }

    /**
     * A state machine that cuts (no crossfade) between B, playing the walk, and X, playing the run, both able to lead
     * the same group: to X while {@code ToX} is above a half, back to B while {@code ToB} is.
     */
    private static IRGraph cuttingMachine() {
        GB sm = new GB(IRGraph.STATE_MACHINE);
        IRNode entry = sm.add(NodeTypeIds.ENTRY);
        IRNode b = sm.add(NodeTypeIds.STATE, opts("name", "B"));
        IRNode x = sm.add(NodeTypeIds.STATE, opts("name", "X"));
        sm.nest(b.id().toString(), groupedBody("walk"));
        sm.nest(x.id().toString(), groupedBody("run"));
        sm.wire(entry, "out", b, "in");
        sm.wire(b, "out", x, "in", opts("duration", 0f), "toX");
        sm.nest("toX", above("ToX"));
        sm.wire(x, "out", b, "in", opts("duration", 0f), "toB");
        sm.nest("toB", above("ToB"));
        GB root = new GB(IRGraph.ANIMGRAPH);
        IRNode out = root.add(NodeTypeIds.OUTPUT_POSE);
        IRNode machine = root.add(NodeTypeIds.STATE_MACHINE);
        root.wire(machine, "pose", out, "result");
        root.nest(machine.id().toString(), sm.build());
        root.var("ToX", VarType.FLOAT, 0f);
        root.var("ToB", VarType.FLOAT, 0f);
        return root.build();
    }

    private static IRGraph groupedBody(String clip) {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode player = g.add(
                NodeTypeIds.SEQUENCE_PLAYER,
                opts("clip", clip, "syncGroup", "locomotion", "syncRole", "CAN_BE_LEADER"));
        g.wire(player, "pose", out, "result");
        return g.build();
    }

    /** Rule graph: {@code var > 0.5}. */
    private static IRGraph above(String var) {
        GB rule = new GB(IRGraph.TRANSITION_RULE);
        IRNode result = rule.add(NodeTypeIds.RESULT);
        IRNode get = rule.add(NodeTypeIds.VAR_GET, opts("var", var));
        IRNode gt = rule.add(NodeTypeIds.EXPR_GT, opts("pin.b", 0.5f));
        rule.wire(get, "out", gt, "a");
        rule.wire(gt, "out", result, "in");
        return rule.build();
    }

    /**
     * Cut from B to X and straight back. B's walk restarts from its start and still leads that frame, but it ties the
     * run, which reported first, and the group re-anchors to the run. The frame after, the walk follows by marker from
     * its start, a long way from the group: it is placed there. Stepped instead, it would hold at its start while the
     * group was behind it, or carry everything in between with it while it was ahead.
     */
    @Test
    void aLeaderResetAsItLosesTheLeadIsPlacedNotStepped() {
        Clip walk = marked("walk", 1f, 0.1f, 0.6f);
        Clip run = marked("run", 0.5f, 0.15f, 0.4f);
        AnimGraphInstance instance = AnimGraphBinding.bind(
                        compileOk(cuttingMachine()), skeleton3(), resolver(walk, run))
                .newInstance();
        int toX = instance.paramIndex("ToX");
        int toB = instance.paramIndex("ToB");

        instance.update(0f);
        for (int i = 0; i < 7; i++) {
            instance.update(0.1f);
        }
        PhasedPlayer walkPlayer = null;
        for (SequencePlayerNode player : instance.nodesOf(SequencePlayerNode.class)) {
            if (Math.abs(player.playbackRatio(instance) - 0.7f) < 1e-4f) {
                walkPlayer = player;
            }
        }
        assertNotNull(walkPlayer, "B's walk played on its own to 0.7");

        instance.setFloat(toX, 1f);
        instance.update(0.05f);
        instance.setFloat(toX, 0f);
        instance.setFloat(toB, 1f);
        instance.update(0.05f);
        instance.setFloat(toB, 0f);
        instance.update(0.05f);
        // in the walk's terms: the run joined at 0.75 and took the group to 0.8, and one frame at the run's rate is a
        // tenth of the walk's cycle (both clips' marker stretches are half a cycle). Stepped, it holds at 0
        assertEquals(0.9f, walkPlayer.playbackRatio(instance), 1e-3f, "the walk is placed where the group is");
    }
}
