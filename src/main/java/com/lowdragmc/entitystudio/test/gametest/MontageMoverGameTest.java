package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.montage.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.movement.layered.MontageRootMotionMove;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SlotEditorNode;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

import java.util.List;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.constX;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.addNode;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.frameThenTick;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.giveBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.setOption;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.wire;

/**
 * A montage's root motion on an entity that has a mover (doc 24 §4.4): the travel becomes a
 * {@link MontageRootMotionMove} in the mover's state and carries the <b>entity</b>, and the mesh
 * does not also walk off inside its prefab. Where the P4 test ({@code MontageGameTest}) moved the
 * tree's transform, this moves the body.
 */
@GameTestHolder(EntityStudio.MODID)
public class MontageMoverGameTest {

    private static final String MONTAGE_REF = "lunge_m";

    private static AnimationBlueprint slotBlueprint() {
        AnimGraph main = new AnimGraph(true);
        var model = main.graphModel;
        NodeModel output = null;
        for (var node : model.getNodeModels()) {
            if (node instanceof NodeModel nodeModel && node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof OutputPoseEditorNode) {
                output = nodeModel;
            }
        }
        NodeModel player = addNode(model, SequencePlayerEditorNode.class, new Vector2f(-600, 0));
        setOption(player, "clip", "idle");
        NodeModel slot = addNode(model, SlotEditorNode.class, new Vector2f(-300, 0));
        setOption(slot, "slotName", MontageSlotTrack.DEFAULT_SLOT);
        wire(model, player, "pose", slot, "source");
        wire(model, slot, "pose", output, "result");
        return new AnimationBlueprint(main);
    }

    /** A 1 s clip whose root travels four blocks along the model's +x. */
    private static Clip lunge() {
        Track travel = new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR,
                new float[]{0, 1f}, new float[]{0, 0, 0, 4f, 0, 0});
        return new Clip("lunge", 1f, false, new Track[0], Clip.NO_NOTIFIES, new RootMotionTrack(travel, 1f))
                .withRootMotionEnabled(true);
    }

    private static Montage montageOf(Clip clip) {
        return new Montage("lunge_montage", Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT,
                        List.of(new MontageSegment(clip.name(), 0f, clip.duration())))),
                Montage.defaultSections(),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""), new MontageBlend(0f, AlphaBlendOption.LINEAR, ""),
                -1f, false, "", 0, Clip.NO_NOTIFIES);
    }

    private static net.minecraft.world.entity.Entity pigOf;

    /** A pig whose body carries both a mover and the slot blueprint, on one tree. */
    private static AnimationBlueprintComponent onAMovingPig(GameTestHelper helper, Clip lunge, Montage montage) {
        buildFloor(helper);
        var pig = pig(helper, new net.minecraft.core.BlockPos(3, 2, 3));
        // face +z, so "the model's +x" has one unambiguous world direction to check against
        pig.setYRot(0f);
        if (pig instanceof net.minecraft.world.entity.LivingEntity living) {
            living.yBodyRot = 0f;
            living.yBodyRotO = 0f;
        }
        var component = giveBlueprint(pig, slotBlueprint(),
                clipLibrary(ref -> "idle".equals(ref) ? constX("idle", "spine", 1f, 1f, true)
                                : lunge.name().equals(ref) ? lunge : null,
                        ref -> null,
                        ref -> MONTAGE_REF.equals(ref) ? montage : null),
                root -> root.addComponent(new CharacterMovementComponent()));
        component.setUpdateRateOptimization(false);
        assertTrue(helper, "the blueprint resolved on the entity", component.instance() != null);
        assertTrue(helper, "the entity's mover is on the same tree", ESEntityRuntime.mover(pig) != null);
        pigOf = pig;
        return component;
    }

    /**
     * The whole lunge, carried by the mover: four blocks in the direction the body faces, the
     * transform untouched, and the move gone once the montage has nothing left to give.
     *
     * <p>The test driver runs a 1/60 s frame and a 1/20 s tick per call, so the move (ticks)
     * outpaces the montage (frames) — which is fine: the move is a function of its own elapsed
     * time by design, and what is asserted is the travel it produced.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMontagesRootMotionCarriesTheBodyThroughItsMover(GameTestHelper helper) {
        Clip lunge = lunge();
        Montage montage = montageOf(lunge);
        var component = onAMovingPig(helper, lunge, montage);
        MovementComponent mover = ESEntityRuntime.mover(pigOf);
        var owner = component.owner();
        float localBefore = owner.transform().localPosition().x;
        double x0 = pigOf.getX();
        double z0 = pigOf.getZ();

        int id = component.montages().play(montage, MONTAGE_REF, 1f, 0f, true);
        assertTrue(helper, "the montage started", id > 0);
        assertEq(helper, "a root-motion move was queued on the mover", 1, mover.state().layered.size());
        assertTrue(helper, "and it is the montage's", mover.state().layered.moves().getFirst() instanceof MontageRootMotionMove);

        for (int i = 0; i < 10; i++) {
            frameThenTick(pigOf);
        }
        // ten ticks = half a second of a four-block-per-second lunge, pointing where the body faces
        double dx = pigOf.getX() - x0;
        double dz = pigOf.getZ() - z0;
        // ⚠️ Where it went, not just how far. A magnitude is the one thing this test could measure
        // that MontageRootMotionMoveTest cannot — whether the yaw the move is handed is the BODY's
        // — and it is exactly what a magnitude throws away: a lunge in any direction is 2 blocks.
        // Facing +z (yaw 0), the model's +x points along the world's −x.
        assertEq(helper, "half a second of a four-block-per-second lunge, along −x because the body faces +z",
                -2f, (float) dx, 0.25f);
        assertEq(helper, "and nothing sideways", 0f, (float) dz, 0.2f);
        assertEq(helper, "the mesh did not also walk off inside its prefab", localBefore,
                owner.transform().localPosition().x, 1e-4f);

        for (int i = 0; i < 12; i++) {
            frameThenTick(pigOf);
        }
        assertEq(helper, "the whole lunge, and no more", -4f, (float) (pigOf.getX() - x0), 0.3f);
        // ⚠️ This montage has auto blend-out off, so it PARKS at its end rather than ending — the
        // bridge's cancel never runs here. What empties the group is the move's own duration, and
        // that is what this line proves. The bridge's cancel has its own test below.
        assertTrue(helper, "the montage is parked at its end, not ended",
                !component.montages().instances().isEmpty());
        assertTrue(helper, "and the move expired on its own duration", mover.state().layered.isEmpty());
        assertTrue(helper, "and the body stopped rather than sliding on: " + mover.state().horizontalSpeed(),
                mover.state().horizontalSpeed() < 0.5f);
        helper.succeed();
    }

    /** Stopping the montage early takes the move with it — the body does not keep lunging. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void stoppingTheMontageEndsItsMove(GameTestHelper helper) {
        Clip lunge = lunge();
        Montage montage = montageOf(lunge);
        var component = onAMovingPig(helper, lunge, montage);
        MovementComponent mover = ESEntityRuntime.mover(pigOf);
        component.montages().play(montage, MONTAGE_REF, 1f, 0f, true);
        for (int i = 0; i < 4; i++) {
            frameThenTick(pigOf);
        }
        assertEq(helper, "the move is running", 1, mover.state().layered.size());
        component.montages().stop(0f, montage);
        frameThenTick(pigOf);   // the stop terminates on the next advance, whose join fires Ended
        assertTrue(helper, "the montage is gone", component.montages().instances().isEmpty());
        assertTrue(helper, "and so is its move", mover.state().layered.isEmpty());
        helper.succeed();
    }
}
