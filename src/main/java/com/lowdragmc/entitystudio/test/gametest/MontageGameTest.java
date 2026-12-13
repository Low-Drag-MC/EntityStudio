package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.OutputPoseNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.SlotNode;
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
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphFrontend;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.montage.MontagePreviewGraph;
import com.lowdragmc.entitystudio.runtime.asset.AnimGraphIRCodec;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.runtime.notify.NamedNotify;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

/**
 * A montage on a real entity, driven the way the world drives it (doc 24 §4.9.2): the Slot node
 * poses the entity from the montage's snapshot, the dispatch delivers what the montage queued, and
 * the montage's root motion is consumed. Every {@code MontagePlayer} test in JUnit holds the
 * player by hand; these are the only ones that go through {@code AnimationBlueprintComponent}.
 *
 * <p>The pig here is a server entity, so the tick is what advances its montages (doc 24 §4.5); a frame is run beside
 * each tick only so the graph has one to pose in. These pin the tick half of §4.9.2. The frame half, where a client
 * copy advances its montages on the frame and the frame's join delivers the notify, is different code with no entity
 * in a GameTest running a client frame clock; it is {@code es_mp_montage}'s ({@code MpMontageScenario}), on the
 * driver and watcher copies, and a green suite here says nothing about it.
 */
@GameTestHolder(EntityStudio.MODID)
public final class MontageGameTest {

    private static final float EPS = 1e-3f;

    private MontageGameTest() {}

    /**
     * The montage editor's preview graph extracts root motion from montages (the game's default mode) instead of
     * baking Ignore into the graph, so the viewport's Process Root Motion setting has something to process. Baked-in
     * Ignore made every montage lunge on the spot in the editor.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theMontagePreviewGraphExtractsRootMotionFromMontages(GameTestHelper helper) {
        // asks the compiled graph: the mode the runtime will use, not one a tag claimed on the way in
        var graph = MontagePreviewGraph.build(MontageSlotTrack.DEFAULT_SLOT, null);
        assertEq(
                helper,
                "the preview graph's root motion mode",
                RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY,
                graph.rootMotionMode());
        var slot = graph.mainRoot() instanceof OutputPoseNode out ? out.input() : null;
        assertTrue(helper, "and it is Slot -> Output", slot instanceof SlotNode);
        assertEq(helper, "playing the preview slot", MontageSlotTrack.DEFAULT_SLOT, ((SlotNode) slot).slotName());
        // A host may ask for a different mode (the viewport's Process Root Motion toggle), and a
        // source that ignored it would hand a shared binding back in the wrong one.
        assertEq(
                helper,
                "and an override is honoured",
                RootMotionMode.IGNORE_ROOT_MOTION,
                MontagePreviewGraph.build(MontageSlotTrack.DEFAULT_SLOT, RootMotionMode.IGNORE_ROOT_MOTION)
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
        var pig = pig(helper, new BlockPos(1, 2, 1));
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

    private static Entity pigOf;

    /**
     * The whole chain on a server entity: play → the tick advances the montage → the Slot node poses from the
     * snapshot the next frame takes → the tick's own dispatch delivers the montage's queued notify, and its branching
     * point fires inside the crossing tick. The tick, not the frame's join (see the class comment); the name says so
     * because it once did not.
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
                NotifyEvent.instant(1, 0.15f, 0, new NamedNotify("branch_hit"))
                        .withTickType(NotifyTickType.BRANCHING_POINT),
                NotifyEvent.instant(2, 0.3f, 0, new NamedNotify("queued_hit")));
        int id = montages.play(montage);
        assertTrue(helper, "the montage started", id > 0 && montages.isPlaying(montage));

        // a twentieth of a second per call, by the tick, whatever the frame the driver also runs says; the frame
        // poses the slot from where the tick left the montage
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
        // An exact value, not a band. The pose follows on the next frame, which snapshots the montage where the
        // tick left it: three ticks = 0.15 s at 10 units per second, so 1.5. A band wide enough to hold 2.0 as well
        // would accept a snapshot taken after the tick instead of before it, which is the ordering this pins.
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

    /**
     * In a level root motion never moves the drawn prefab: moving the owner carried the mesh off its entity for as long
     * as the montage ran (a rider's, sliding out of the seat it was put in). The entity is what travels — through its
     * mover, or vanilla's move when it has none ({@code VanillaRootMotionGameTest}), which reads the montage by its
     * reference. Played by object, as here, nothing could read it, and the body stays where it was.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMontagesRootMotionLeavesABodyWithNoMoverOnTheSpot(GameTestHelper helper) {
        Clip lunge = lunge();
        var component = onAPig(helper, slotBlueprint(), lunge);
        var owner = component.owner();
        float before = owner.transform().localPosition().x;
        double x0 = pigOf.getX();

        component.montages().play(ESGameTestHelpers.montageOf("lunge_montage", lunge));
        for (int i = 0; i < 10; i++) {
            frameThenTick(pigOf); // ten ticks: half a second of montage on a server entity
        }
        assertTrue(helper, "the lunge plays", component.montages().instances().size() == 1);
        assertEq(helper, "the owner stays on the body", 0f, owner.transform().localPosition().x - before, EPS);
        assertEq(helper, "and the body where it was", 0f, (float) (pigOf.getX() - x0), EPS);

        LocalPose pose = new LocalPose(3);
        component.instance().evaluate(pose);
        assertEq(helper, "and the travel is not left in the pose instead", 0f, pose.tx(0), EPS);
        helper.succeed();
    }

    /**
     * An editor preview — a tree in no level — is moved by the root motion it consumes, which is what the viewport's
     * Process Root Motion toggle turns on and off.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPreviewsMontageRootMotionMovesItsOwner(GameTestHelper helper) {
        Clip lunge = lunge();
        var blueprint = slotBlueprint();
        var root = new ESObject();
        var component = new AnimationBlueprintComponent();
        component.setSkeletonRef("s");
        root.addComponent(component);
        PrefabInstance.in(clipLibrary(ref -> {
                    if ("idle".equals(ref)) {
                        return constX("idle", "spine", 1f, 1f, true);
                    }
                    return lunge.name().equals(ref) ? lunge : null;
                }))
                .adopt(root);
        CompoundTag ir = AnimGraphIRCodec.write(AnimGraphFrontend.translate(blueprint));
        CompoundTag eventTag = blueprint.eventGraph().graphModel.serializeNBT(Platform.getFrozenRegistry());
        component.setLiveIr(() -> ir);
        component.setLiveEventGraph(() -> eventTag);
        component.resolveNow();
        component.setUpdateRateOptimization(false);
        assertTrue(helper, "a document: no level", root.tree().level() == null);
        assertTrue(helper, "the blueprint resolved", component.instance() != null);
        float before = root.transform().localPosition().x;

        component.montages().play(ESGameTestHelpers.montageOf("lunge_montage", lunge));
        for (int i = 0; i < 10; i++) {
            component.advance(1f / 20f);
        }
        float travelled = root.transform().localPosition().x - before;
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
