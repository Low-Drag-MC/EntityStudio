package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.SlotNodeTest.attach;
import static com.lowdragmc.entitystudio.core.animgraph.SlotNodeTest.montage;
import static com.lowdragmc.entitystudio.core.animgraph.SlotNodeTest.spineX;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.GB;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.compileOk;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.constX;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.opts;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.resolver;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.skeleton3;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import org.junit.jupiter.api.Test;

/**
 * A Slot set to show the main blueprint's montages (doc 76 §10.4): a weapon's own blueprint showing the body's attack.
 * The main's player is handed over by the component each frame; the slot reads its snapshot, by the main's root motion
 * mode, and leaves the main's slot relevance alone.
 */
class SlotFromMainTest {

    private static final float EPS = 1e-4f;
    private static final MontageBlend INSTANT = new MontageBlend(0f, AlphaBlendOption.LINEAR, "");

    /** {@code SequencePlayer(idle) → Slot(slot, from main) → Output}. */
    private static AnimGraphInstance fromMain(String slot) {
        Clip idle = constX("idle", "spine", 1f, 1f, true);
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode slotNode = g.add(NodeTypeIds.SLOT, opts("slotName", slot, "montagesFromMain", true));
        IRNode seq = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", idle.name()));
        g.wire(seq, "pose", slotNode, "source");
        g.wire(slotNode, "pose", out, "result");
        return AnimGraphBinding.bind(compileOk(g.build()), skeleton3(), resolver(idle))
                .newInstance();
    }

    /** The main's player, advanced and snapshot as its own frame does before the weapon's graph runs. */
    private static void frame(MontagePlayer main, MontagePlayer own, AnimGraphInstance weapon, float dt) {
        main.advance(dt);
        main.snapshotForEvaluation();
        own.advance(dt);
        own.snapshotForEvaluation();
        weapon.update(dt);
    }

    @Test
    void theSlotShowsTheMainsMontageAndNotItsOwn() {
        Clip attack = constX("attack", "spine", 10f, 1f, false);
        Clip ownClip = constX("own", "spine", -5f, 1f, false);
        AnimGraphInstance weapon = fromMain("DefaultSlot");
        MontagePlayer own = attach(weapon, ownClip);
        MontagePlayer main = new MontagePlayer(resolver(attack));
        weapon.setMainMontages(main, RootMotionMode.DEFAULT);
        main.play(montage("DefaultSlot", attack, INSTANT, INSTANT));
        own.play(montage("DefaultSlot", ownClip, INSTANT, INSTANT));

        frame(main, own, weapon, 0.25f);

        assertEquals(10f, spineX(weapon), EPS, "the body's attack on the weapon's bones");
    }

    @Test
    void withNoMainItShowsItsOwn() {
        Clip ownClip = constX("own", "spine", -5f, 1f, false);
        AnimGraphInstance weapon = fromMain("DefaultSlot");
        MontagePlayer own = attach(weapon, ownClip);
        MontagePlayer main = new MontagePlayer(resolver());
        weapon.setMainMontages(null, RootMotionMode.DEFAULT);
        own.play(montage("DefaultSlot", ownClip, INSTANT, INSTANT));

        frame(main, own, weapon, 0.25f);

        assertEquals(-5f, spineX(weapon), EPS, "a blueprint on no entity, or the main itself: its own montages");
    }

    /**
     * The main's notifies are gated by whether its own slots are showing a montage; a weapon's slot reading the main's
     * montages must not vote. Noted, an idle slot of another name would make every one of the main's slots irrelevant.
     */
    @Test
    void itLeavesTheMainsSlotRelevanceAlone() {
        AnimGraphInstance weapon = fromMain("Weapon");
        MontagePlayer own = attach(weapon);
        MontagePlayer main = new MontagePlayer(resolver());
        weapon.setMainMontages(main, RootMotionMode.DEFAULT);

        frame(main, own, weapon, 0.25f);

        assertTrue(main.isSlotRelevant("DefaultSlot"), "nothing noted on the main's player");
    }

    /** The main's mode decides whether its travel is out of the pose: the travel it takes, it takes off the weapon too. */
    @Test
    void theTravelGoesByTheMainsRootMotionMode() {
        Track travel =
                new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    0f, 0f, 0f, 4f, 0f, 0f
                });
        Clip offered = new Clip("offered", 1f, false, new Track[0], Clip.NO_NOTIFIES, new RootMotionTrack(travel, 1f))
                .withRootMotionEnabled(true);
        LocalPose pose = new LocalPose(3);

        AnimGraphInstance taken = fromMain("DefaultSlot");
        MontagePlayer own = attach(taken);
        MontagePlayer main = new MontagePlayer(resolver(offered));
        taken.setMainMontages(main, RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY);
        main.play(montage("DefaultSlot", offered, INSTANT, INSTANT));
        frame(main, own, taken, 0.5f);
        taken.evaluate(pose);
        assertEquals(0f, pose.tx(0), EPS, "the main takes it as movement: out of the weapon's pose");

        AnimGraphInstance kept = fromMain("DefaultSlot");
        MontagePlayer keptOwn = attach(kept);
        MontagePlayer keptMain = new MontagePlayer(resolver(offered));
        kept.setMainMontages(keptMain, RootMotionMode.NO_ROOT_MOTION_EXTRACTION);
        keptMain.play(montage("DefaultSlot", offered, INSTANT, INSTANT));
        frame(keptMain, keptOwn, kept, 0.5f);
        kept.evaluate(pose);
        assertEquals(2f, pose.tx(0), EPS, "the main leaves it in its pose, so does the weapon, whatever its own mode");
    }
}
