package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyTickType;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

/**
 * A montage on a real entity, driven the way the world drives it (doc 24 §4.9.2): the Slot node
 * poses the entity from the montage's snapshot, the dispatch delivers what the montage queued, and
 * the owner moves by the montage's root motion. Every {@code MontagePlayer} test in JUnit holds the
 * player by hand; these are the only ones that go through {@code AnimationBlueprintComponent}.
 *
 * <p>⚠️ <b>The pig here is a SERVER entity, so the tick is what advances its montages</b> (doc 24
 * §4.5) — a frame is run beside each tick only so the graph has one to pose in. What these pin is
 * therefore the <i>tick</i> half of §4.9.2. The frame half, where a client copy advances its
 * montages on the frame and the frame's join delivers the notify, has no entity in a GameTest that
 * runs a client frame clock; it is {@code es_mp_montage}'s, on the driver and watcher copies.
 */
@GameTestHolder(EntityStudio.MODID)
public final class MontageGameTest {

    private static final float EPS = 1e-3f;

    private MontageGameTest() {}

    /**
     * The montage editor's preview graph extracts root motion from montages — the game's default
     * mode — instead of baking Ignore into the graph, so the viewport's Process Root Motion setting
     * has something to process. Baked-in Ignore was why every montage lunged on the spot in the
     * editor with no way to see it move.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theMontagePreviewGraphExtractsRootMotionFromMontages(GameTestHelper helper) {
        // Assembled in Java now rather than compiled from IR, so this asks the compiled graph
        // directly — which is also the stronger question: the mode the runtime will use, not the
        // mode a tag claimed on the way in.
        var graph = com.lowdragmc.entitystudio.gui.editor.montage.MontagePreviewGraph.build(
                MontageSlotTrack.DEFAULT_SLOT, null);
        assertEq(
                helper,
                "the preview graph's root motion mode",
                com.lowdragmc.entitystudio.core.animgraph.RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY,
                graph.rootMotionMode());
        var slot = graph.mainRoot() instanceof com.lowdragmc.entitystudio.core.animgraph.nodes.OutputPoseNode out
                ? out.input()
                : null;
        assertTrue(
                helper,
                "and it is Slot -> Output",
                slot instanceof com.lowdragmc.entitystudio.core.animgraph.nodes.SlotNode);
        assertEq(
                helper,
                "playing the preview slot",
                MontageSlotTrack.DEFAULT_SLOT,
                ((com.lowdragmc.entitystudio.core.animgraph.nodes.SlotNode) slot).slotName());
        // ⚠️ A host may ask for a different mode (the viewport's Process Root Motion toggle), and a
        // source that ignored it would hand a shared binding back in the wrong one.
        assertEq(
                helper,
                "and an override is honoured",
                com.lowdragmc.entitystudio.core.animgraph.RootMotionMode.IGNORE_ROOT_MOTION,
                com.lowdragmc.entitystudio.gui.editor.montage.MontagePreviewGraph.build(
                                MontageSlotTrack.DEFAULT_SLOT,
                                com.lowdragmc.entitystudio.core.animgraph.RootMotionMode.IGNORE_ROOT_MOTION)
                        .rootMotionMode());
        helper.succeed();
    }

    /** {@code SequencePlayer(idle) → Slot(DefaultSlot) → Output}, with a {@code Speed} variable. */
    private static AnimationBlueprint slotBlueprint() {
        return withFloatVariable(montageSlotBlueprint("idle"), "Speed");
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
    private static Clip swing() {
        Track track = new Track("spine", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0, 1f}, new float[] {
            0, 0, 0, 10f, 0, 0
        });
        return new Clip("swing", 1f, false, new Track[] {track}, Clip.NO_NOTIFIES, null);
    }

    /** The root travels four blocks along +x in one second, and offers that as root motion. */
    private static Clip lunge() {
        return rootMotionClip("lunge", 4f);
    }

    private static float spineX(AnimGraphInstance instance) {
        LocalPose pose = new LocalPose(3);
        instance.evaluate(pose);
        return pose.tx(1);
    }

    private static AnimationBlueprintComponent onAPig(
            GameTestHelper helper, AnimationBlueprint blueprint, Clip... clips) {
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
        pigOf = pig;
        return component;
    }

    private static net.minecraft.world.entity.Entity pigOf;

    /**
     * The whole chain on a server entity: play → the tick advances the montage → the Slot node
     * poses from the snapshot the next frame takes → the tick's own dispatch delivers the
     * montage's queued notify, and its branching point fires inside the crossing tick.
     *
     * <p>⚠️ <b>The tick, not the frame's join</b>, and the name says so because it once did not.
     * A GameTest pig is a server entity, so nothing here exercises the client path where the frame
     * advances the montage and the frame's join delivers what it queued — that half is asserted on
     * two real client copies by {@code es_mp_montage} ({@code MpMontageScenario}), where the driver
     * and the watcher each hear the montage's notify through their own frame clock. Both halves
     * exist because they are different code, and a green suite here says nothing about the other.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMontagePlayedOnAServerEntityPosesItThroughTheSlotAndItsNotifiesArriveOnTheTick(
            GameTestHelper helper) {
        AnimationBlueprint blueprint = slotBlueprint();
        onNotifySetSpeed(blueprint, "queued_hit", 42f);
        onNotifySetSpeed(blueprint, "branch_hit", 7f);
        Clip swing = swing();
        var component = onAPig(helper, blueprint, swing);
        AnimGraphInstance instance = component.instance();
        MontagePlayer montages = component.montages();

        frameThenTick(pigOf);
        assertEq(helper, "before the montage the slot shows the source", 1f, spineX(instance), EPS);

        Montage montage = ESGameTestHelpers.montageOf(
                "swing_montage",
                swing,
                NotifyEvent.instant(
                                1, 0.15f, 0, new com.lowdragmc.entitystudio.runtime.notify.NamedNotify("branch_hit"))
                        .withTickType(NotifyTickType.BRANCHING_POINT),
                NotifyEvent.instant(
                        2, 0.3f, 0, new com.lowdragmc.entitystudio.runtime.notify.NamedNotify("queued_hit")));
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
        assertTrue(
                helper,
                "the branching point fired on the tick that crossed 0.15 s (" + frames + " calls)",
                frames == 3);
        // ⚠️ An exact value, not a band. The pose follows on the NEXT frame, which snapshots the
        // montage where the tick left it: three ticks = 0.15 s, and the clip is 10 units per
        // second, so 1.5. A band wide enough to hold 2.0 as well would accept a snapshot taken
        // after the tick instead of before it, which is the ordering this is here to pin.
        frameThenTick(pigOf);
        frames++;
        float atBranch = spineX(instance);
        assertEq(
                helper, "and the pose is the montage at the position the previous tick left it", 1.5f, atBranch, 1e-3f);

        while (instance.getParam(instance.paramIndex("Speed")) != 42f && frames < 40) {
            frameThenTick(pigOf);
            frames++;
        }
        // the sixth tick crosses 0.3 s and the tick's own dispatch delivers what it queued —
        // nothing the test called, and no frame join
        assertTrue(
                helper,
                "the queued notify was delivered on the tick that crossed 0.3 s (" + frames + " calls)",
                frames == 6);
        assertEq(
                helper,
                "the montage's position is the ticks it was given",
                frames / 20f,
                montages.position(montage),
                0.001f);
        assertTrue(
                helper,
                "nothing is left in either queue",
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

        component.montages().play(ESGameTestHelpers.montageOf("lunge_montage", lunge));
        for (int i = 0; i < 10; i++) {
            frameThenTick(pigOf); // ten ticks: half a second of montage on a server entity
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
        Montage montage = ESGameTestHelpers.montageOf("swing_montage", swing);
        component.montages().play(montage);
        for (int i = 0; i < 6; i++) {
            frameThenTick(pigOf);
        }
        assertTrue(helper, "playing", component.montages().isActive(montage));

        component.setEnabled(false);
        assertTrue(
                helper,
                "gone with the component",
                component.montages().instances().isEmpty()
                        && !component.montages().isActive(montage));
        helper.succeed();
    }
}
