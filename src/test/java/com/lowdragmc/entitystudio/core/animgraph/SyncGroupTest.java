package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.animgraph.nodes.PhasedPlayer;
import com.lowdragmc.entitystudio.core.clip.Clip;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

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
        IRNode walk = g.add(NodeTypeIds.SEQUENCE_PLAYER,
                opts("clip", "walk", "syncGroup", "locomotion", "syncRole", "CAN_BE_LEADER"));
        IRNode run = g.add(NodeTypeIds.SEQUENCE_PLAYER,
                opts("clip", "run", "syncGroup", "locomotion", "syncRole", runRole));
        IRNode alpha = g.add(NodeTypeIds.VAR_GET, opts("var", "Alpha"));
        g.wire(walk, "pose", blend, "a");
        g.wire(run, "pose", blend, "b");
        g.wire(alpha, "out", blend, "alpha");
        g.wire(blend, "pose", out, "result");
        return g.build();
    }

    private static AnimGraphInstance instance(IRGraph ir) {
        return AnimGraphBinding.bind(compileOk(ir), skeleton3(),
                        resolver(constX("walk", "spine", 1f, 1f, true),
                                constX("run", "spine", 2f, 0.5f, true)))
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

        instance.update(0f);        // first frame establishes the leader
        for (int i = 0; i < 20; i++) {
            instance.update(0.05f);
            assertEquals(players.get(0).playbackRatio(instance), players.get(1).playbackRatio(instance), EPS,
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
        assertNotEquals(players.get(0).playbackRatio(instance), players.get(1).playbackRatio(instance), 0.05f,
                "unsynced players run on their own clocks");
    }

    /** The heaviest candidate sets the rate: at full run weight the group runs the 0.5s cycle. */
    @Test
    void theHeaviestCandidateSetsTheRate() {
        AnimGraphInstance instance = instance(twoPlayers("CAN_BE_LEADER"));
        List<PhasedPlayer> players = players(instance);

        setAlpha(instance, 1f);       // all run
        instance.update(0f);          // frame 1 picks the leader
        instance.update(0.25f);       // half of a 0.5s cycle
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

        setAlpha(instance, 0f);       // walk leads
        instance.update(0f);
        for (int i = 0; i < 6; i++) {
            instance.update(0.05f);
        }
        float before = players.get(0).playbackRatio(instance);

        setAlpha(instance, 1f);       // hand the lead to run
        instance.update(0.001f);
        float after = players.get(0).playbackRatio(instance);
        assertEquals(before, after, 0.02f, "the phase must stay continuous across a leader change");
    }

    /** A player whose branch is pruned contributes no candidacy, so the rate survives. */
    @Test
    void prunedMembersDoNotHijackTheRate() {
        AnimGraphInstance instance = instance(twoPlayers("CAN_BE_LEADER"));
        List<PhasedPlayer> players = players(instance);

        setAlpha(instance, 0f);       // run is fully faded out and never updated
        instance.update(0f);
        instance.update(0.5f);
        assertEquals(0.5f, players.get(0).playbackRatio(instance), 0.02f,
                "walk's own 1s cycle sets the rate");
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
