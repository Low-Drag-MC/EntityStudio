package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.animgraph.nodes.PhasedPlayer;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.SyncMarker;
import com.lowdragmc.entitystudio.core.clip.Track;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Sync groups (design doc 06 §7). Two clips of different lengths blended together drift apart on
 * their own clocks — feet sliding is exactly that drift. In a group they share one normalized
 * phase, whose RATE comes from the highest-weighted leader.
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
     * The headline reason the group owns the phase instead of copying the leader's playhead:
     * when the weights shift the lead from walk to run, only the RATE may change. A phase jump
     * here is a visible foot pop.
     */
    @Test
    void changingLeaderDoesNotJumpThePhase() {
        AnimGraphInstance instance = instance(twoPlayers("CAN_BE_LEADER"));
        List<PhasedPlayer> players = players(instance);

        setAlpha(instance, 0f); // walk leads
        instance.update(0f);
        for (int i = 0; i < 6; i++) {
            instance.update(0.05f);
        }
        float before = players.get(0).playbackRatio(instance);

        setAlpha(instance, 1f); // hand the lead to run
        instance.update(0.001f);
        float after = players.get(0).playbackRatio(instance);
        assertEquals(before, after, 0.02f, "the phase must stay continuous across a leader change");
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
     * ⚠️ The markers are at <b>different fractions</b> of the two cycles, and that is the whole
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
        return new Clip(
                name,
                duration,
                true,
                new Track[] {linearXTrack("spine", 0f, 1f, duration)},
                Clip.NO_NOTIFIES,
                new ClipCurve[0],
                new SyncMarker[] {new SyncMarker(left, "LeftFoot"), new SyncMarker(right, "RightFoot")},
                null);
    }

    /**
     * <b>The payoff.</b> With markers, the two players sit at different fractions of their own
     * cycles — because that is what it takes for their feet to be in the same place.
     *
     * <p>Phase sync's guarantee is exactly that the two ratios are equal, which
     * {@link #groupedPlayersStayOnOnePhase} asserts. So this asserting they are <i>un</i>equal is
     * not a weaker statement of the same thing: the two tests cannot both pass by accident, and if
     * marker sync silently stopped engaging this one fails immediately.
     */
    @Test
    void markersPutTheFeetTogetherRatherThanThePhases() {
        // ⚠️ alpha 0.5, not 0: a fully faded-out player is pruned and never updated at all, so its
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
     * ⚠️ One clip marked up and the other not is the state a project passes through while an author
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
}
