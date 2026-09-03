package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.montage.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyTickType;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SlotEditorNode;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

import java.util.List;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

/**
 * A montage on a real entity, driven the way the world drives it (doc 24 §4.9.2): the component
 * advances its montages on the frame before the graph runs, the Slot node poses the entity from
 * the snapshot, the frame's join delivers what the montage queued, and the owner moves by the
 * montage's root motion. Every {@code MontagePlayer} test in JUnit holds the player by hand; these
 * are the only ones that go through {@code AnimationBlueprintComponent}.
 */
@GameTestHolder(EntityStudio.MODID)
public final class MontageGameTest {

    private static final float EPS = 1e-3f;

    private MontageGameTest() {
    }

    /** {@code SequencePlayer(idle) → Slot(DefaultSlot) → Output}, with a {@code Speed} variable. */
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

        AnimationBlueprint blueprint = new AnimationBlueprint(main);
        blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), "Speed");
        return blueprint;
    }

    /** {@code On Anim Notify(notify) → Set Speed = value} in the Event Graph. */
    private static void onNotifySetSpeed(AnimationBlueprint blueprint, String notify, float value) {
        var event = blueprint.eventGraph().graphModel;
        NodeModel handler = addNode(event, EsEventNodes.OnAnimNotify.class, new Vector2f(-900, 200 + (int) value * 40));
        setOption(handler, "notify", notify);
        NodeModel set = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(-500, 200 + (int) value * 40));
        setOption(set, "var", "Speed");
        setInputConstant(set, "value", value);
        wire(event, handler, "next", set, "trigger");
    }

    /** Spine x runs 0 → 10 over one second. */
    private static Clip swing(NotifyEvent... notifies) {
        Track track = new Track("spine", TrackPath.TRANSLATION, Interpolation.LINEAR,
                new float[]{0, 1f}, new float[]{0, 0, 0, 10f, 0, 0});
        return new Clip("swing", 1f, false, new Track[]{track}, notifies, null);
    }

    /** The root travels four blocks along +x in one second, and offers that as root motion. */
    private static Clip lunge() {
        Track travel = new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR,
                new float[]{0, 1f}, new float[]{0, 0, 0, 4f, 0, 0});
        return new Clip("lunge", 1f, false, new Track[0], Clip.NO_NOTIFIES, new RootMotionTrack(travel, 1f))
                .withRootMotionEnabled(true);
    }

    private static Montage montageOf(Clip clip, NotifyEvent... notifies) {
        return new Montage(clip.name() + "_montage", Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT,
                        List.of(new MontageSegment(clip.name(), 0f, clip.duration())))),
                Montage.defaultSections(),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""), new MontageBlend(0f, AlphaBlendOption.LINEAR, ""),
                -1f, false, "", 0, notifies);
    }

    private static float spineX(AnimGraphInstance instance) {
        LocalPose pose = new LocalPose(3);
        instance.evaluate(pose);
        return pose.tx(1);
    }

    private static AnimationBlueprintComponent onAPig(GameTestHelper helper, AnimationBlueprint blueprint, Clip... clips) {
        buildFloor(helper);
        var pig = pig(helper, new net.minecraft.core.BlockPos(1, 2, 1));
        var component = giveBlueprint(pig, blueprint, clipLibrary(ref -> {
            if ("idle".equals(ref)) {
                return constX("idle", "spine", 1f, 1f, true);
            }
            for (Clip clip : clips) {
                if (clip.name().equals(ref)) {
                    return clip;
                }
            }
            return null;
        }));
        // every frame is an update: the rate optimisation would otherwise decide, from how far
        // the pig is from a viewer this test does not have, which frames count
        component.setUpdateRateOptimization(false);
        assertTrue(helper, "the blueprint resolved on the entity", component.instance() != null);
        helper.getLevel().getServer();   // keep the entity in scope of the helper
        pigOf = pig;
        return component;
    }

    private static net.minecraft.world.entity.Entity pigOf;

    /**
     * The whole client-side chain, on one entity: play → the frame advances the montage before
     * the graph → the Slot node poses from the snapshot → the join delivers the montage's own
     * queued notify and its branching point into the Event Graph.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMontagePlayedOnAnEntityPosesItThroughTheSlotAndItsNotifiesArriveOnTheJoin(GameTestHelper helper) {
        AnimationBlueprint blueprint = slotBlueprint();
        onNotifySetSpeed(blueprint, "queued_hit", 42f);
        onNotifySetSpeed(blueprint, "branch_hit", 7f);
        Clip swing = swing();
        var component = onAPig(helper, blueprint, swing);
        AnimGraphInstance instance = component.instance();
        MontagePlayer montages = component.montages();

        frameThenTick(pigOf);
        assertEq(helper, "before the montage the slot shows the source", 1f, spineX(instance), EPS);

        Montage montage = montageOf(swing,
                NotifyEvent.point(0.15f, "branch_hit").withTickType(NotifyTickType.BRANCHING_POINT),
                NotifyEvent.point(0.3f, "queued_hit"));
        int id = montages.play(montage);
        assertTrue(helper, "the montage started", id > 0 && montages.isPlaying(montage));

        // ⚠️ This pig is a SERVER entity, so its montages advance by the tick (doc 24 §4.5) — a
        // twentieth of a second per call here, whatever the frame the driver also runs says.
        // The frame is what poses the slot from where the tick left the montage.
        int frames = 0;
        while (instance.getParam(instance.paramIndex("Speed")) != 7f && frames < 20) {
            frameThenTick(pigOf);
            frames++;
        }
        // the third tick crosses 0.15 s; a branching point is synchronous, so the Event Graph ran
        // it inside that very tick
        assertTrue(helper, "the branching point fired on the tick that crossed 0.15 s (" + frames + " calls)",
                frames == 3);
        // ⚠️ An exact value, not a band. The pose follows on the NEXT frame, which snapshots the
        // montage where the tick left it: three ticks = 0.15 s, and the clip is 10 units per
        // second, so 1.5. A band wide enough to hold 2.0 as well would accept a snapshot taken
        // after the tick instead of before it, which is the ordering this is here to pin.
        frameThenTick(pigOf);
        frames++;
        float atBranch = spineX(instance);
        assertEq(helper, "and the pose is the montage at the position the previous tick left it",
                1.5f, atBranch, 1e-3f);

        while (instance.getParam(instance.paramIndex("Speed")) != 42f && frames < 40) {
            frameThenTick(pigOf);
            frames++;
        }
        // the sixth tick crosses 0.3 s and the tick's own dispatch delivers what it queued —
        // nothing the test called, and no frame join
        assertTrue(helper, "the queued notify was delivered on the tick that crossed 0.3 s (" + frames + " calls)",
                frames == 6);
        assertEq(helper, "the montage's position is the ticks it was given", frames / 20f,
                montages.position(montage), 0.001f);
        assertTrue(helper, "nothing is left in either queue",
                montages.notifyQueue().isEmpty() && instance.notifyQueue().isEmpty());
        helper.succeed();
    }

    /** Root motion the montage extracts moves the owner object — the graph's default mode includes montages. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMontagesRootMotionMovesTheOwner(GameTestHelper helper) {
        Clip lunge = lunge();
        var component = onAPig(helper, slotBlueprint(), lunge);
        var owner = component.owner();
        float before = owner.transform().localPosition().x;

        component.montages().play(montageOf(lunge));
        for (int i = 0; i < 10; i++) {
            frameThenTick(pigOf);   // ten ticks: half a second of montage on a server entity
        }
        float travelled = owner.transform().localPosition().x - before;
        assertEq(helper, "half a second of a four-block-per-second lunge", 2f, travelled, 0.15f);

        LocalPose pose = new LocalPose(3);
        component.instance().evaluate(pose);
        assertEq(helper, "and the travel is not also left in the pose", 0f, pose.tx(0), EPS);
        helper.succeed();
    }

    /** Disabling the component ends its montages, the way UninitializeAnimation stops them. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void disablingTheComponentEndsItsMontages(GameTestHelper helper) {
        Clip swing = swing();
        var component = onAPig(helper, slotBlueprint(), swing);
        Montage montage = montageOf(swing);
        component.montages().play(montage);
        for (int i = 0; i < 6; i++) {
            frameThenTick(pigOf);
        }
        assertTrue(helper, "playing", component.montages().isActive(montage));

        component.setEnabled(false);
        assertTrue(helper, "gone with the component", component.montages().instances().isEmpty()
                && !component.montages().isActive(montage));
        helper.succeed();
    }
}
