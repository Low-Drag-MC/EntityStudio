package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.blueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.constX;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.EventGraphRunner;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyTickType;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphFrontend;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpLayer;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LinkedAnimLayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.runtime.animation.MontageEvents;
import com.lowdragmc.entitystudio.runtime.asset.AnimGraphIRCodec;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventGraph;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.runtime.eventgraph.EventGraphExecution;
import com.lowdragmc.entitystudio.runtime.input.EsInputNodes;
import com.lowdragmc.entitystudio.runtime.notify.NamedNotifyState;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.EsDelegateNodes;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.FlowControlLibrary;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.PrintNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.AddNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.action.RunCommandNode;
import com.lowdragmc.kilagraph.blueprint.nodes.optional.NotNullNode;
import com.lowdragmc.kilagraph.blueprint.nodes.string.ContainsNode;
import com.lowdragmc.kilagraph.graph.core.PortIds;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

/**
 * An Animation Blueprint's Event Graph is a script graph, its blueprint the host (doc 14 §8): it offers what a
 * script does but the entries its blueprint does not run, and runs its own — Initialize, Begin Play, Post Evaluate,
 * Linked Layers Initialized — with a Delay that comes back and a custom event called, as Unreal's AnimInstance does.
 */
@GameTestHolder(EntityStudio.MODID)
public final class EventGraphHostGameTest {

    private EventGraphHostGameTest() {}

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void itOffersWhatAScriptDoesButTheEntriesItsBlueprintDoesNotRun(GameTestHelper helper) {
        var offered = new EsEventGraph(true).getLibrarySupportNodes();
        assertTrue(helper, "a script's Begin Play — its blueprint's", offered.contains(EsScriptNodes.BeginPlay.class));
        assertTrue(helper, "an event it is bound to", offered.contains(EsDelegateNodes.OnEvent.class));
        assertTrue(
                helper,
                "a custom event, and calling one",
                offered.contains(EsLatentNodes.CustomScriptEvent.class)
                        && offered.contains(EsLatentNodes.CallCustomScriptEvent.class));
        assertTrue(
                helper,
                "its own entries",
                offered.contains(EsEventNodes.InitializeAnimation.class)
                        && offered.contains(EsEventNodes.PostEvaluateAnimation.class)
                        && offered.contains(EsEventNodes.LinkedAnimationLayersInitialized.class)
                        && offered.contains(EsEventNodes.OnAnimNotify.class));
        assertTrue(
                helper,
                "printing and writing the world, as Unreal's",
                offered.contains(PrintNode.class) && offered.contains(RunCommandNode.class));
        assertTrue(
                helper,
                "not a script's end, tick or input",
                !offered.contains(EsScriptNodes.EndPlay.class)
                        && !offered.contains(EsScriptNodes.Tick.class)
                        && offered.stream().noneMatch(EsInputNodes.InputActionEvent.class::isAssignableFrom));
        assertTrue(
                helper,
                "nor an rpc, nor a notify script's entry",
                !offered.contains(EsScriptNodes.ServerRpc.class)
                        && !offered.contains(EsScriptNodes.CallServerRpc.class)
                        && !offered.contains(EsScriptNodes.AnimNotify.class));
        var loadable = new EsEventGraph(true).getSupportNodes();
        assertTrue(
                helper,
                "nor KilaGraph's Set Variable, which writes no blueprint variable",
                !loadable.contains(SetVarNode.class));
        // loading is a script's too, Set Variable aside — a node left out of this list is dropped from a saved graph
        int missing = 0;
        StringBuilder named = new StringBuilder();
        for (var node : new EsScriptGraph().getSupportNodes()) {
            if (node != SetVarNode.class && !loadable.contains(node)) {
                if (missing++ < 5) {
                    named.append(node.getSimpleName()).append(' ');
                }
            }
        }
        assertTrue(
                helper,
                "it loads every node a script does (" + missing + " not, e.g. " + named + ")",
                missing == 0 && loadable.size() > 100);
        helper.succeed();
    }

    /**
     * Initialize Animation as the component first prepares a frame; Begin Play, whose Delay comes back on the tree's
     * timers and calls a custom event of the graph; Post Evaluate; and retired, a wait left pending never comes back.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void itsOwnEntriesRunAndAWaitComesBackUntilItIsRetired(GameTestHelper helper) {
        ESObject root = new ESObject();
        AnimationBlueprintComponent component = MovementNodesGameTest.installOnTree(root, hostBlueprint(), null);
        component.advance(1f / 60f);
        AnimGraphInstance instance = component.instance();
        assertTrue(helper, "built", instance != null && instance.eventGraph() != null);
        EventGraphRunner graph = instance.eventGraph();
        assertEq(
                helper,
                "Initialize Animation ran as the first frame was prepared",
                1f,
                read(instance, "Initialized"),
                0f);
        component.advance(1f / 60f);
        component.advance(1f / 60f);
        assertEq(helper, "and not again on the frames after", 1f, read(instance, "Initialized"), 0f);

        graph.beginPlay(instance);
        assertEq(helper, "Begin Play waits", 0f, read(instance, "Waited"), 0f);
        for (int i = 0; i < 4; i++) {
            root.tree().timers().tick(0.05f);
        }
        assertEq(helper, "the Delay came back", 1f, read(instance, "Waited"), 0f);
        assertEq(helper, "and called the custom event", 1f, read(instance, "Pinged"), 0f);

        graph.postEvaluate(instance);
        assertEq(helper, "Post Evaluate ran", 1f, read(instance, "Evaluated"), 0f);

        // played again after being retired, its wait is let go with it
        graph.retire(instance);
        instance.setParamRaw(instance.paramIndex("Waited"), 0f);
        graph.beginPlay(instance);
        graph.retire(instance);
        for (int i = 0; i < 4; i++) {
            root.tree().timers().tick(0.05f);
        }
        assertEq(helper, "a wait pending as it was retired never comes back", 0f, read(instance, "Waited"), 0f);
        helper.succeed();
    }

    /**
     * An event it is bound to — its own montage starting, Unreal's {@code OnMontageStarted} on the AnimInstance — is
     * heard once it has begun play, as a script hears it; retired, no longer.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void itHearsItsOwnMontageStartUntilItIsRetired(GameTestHelper helper) {
        AnimationBlueprint blueprint = ESGameTestHelpers.montageSlotBlueprint("a");
        blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), "Started");
        blueprint.refreshVariableTypedNodes();
        CustomGraphModelImpl event = blueprint.eventGraph().graphModel;
        NodeModel started = GraphAuthoring.addEvent(event, MontageEvents.STARTED, new Vector2f(0, 0));
        set(event, started, "next", "Started", 300, 0);

        ESObject root = new ESObject();
        AnimationBlueprintComponent component = MovementNodesGameTest.installOnTree(root, blueprint, null);
        component.advance(1f / 60f);
        AnimGraphInstance instance = component.instance();
        assertTrue(helper, "built", instance != null && instance.eventGraph() != null);
        Montage montage = ESGameTestHelpers.montageOf(
                "swing", "b", 1f, Montage.defaultSections(), ESGameTestHelpers.noBlend(), false);

        component.montages().play(montage);
        assertEq(helper, "not before it began play", 0f, read(instance, "Started"), 0f);
        component.montages().stop(0f, null);

        instance.eventGraph().beginPlay(instance);
        component.montages().play(montage);
        assertEq(helper, "heard once it began play", 1f, read(instance, "Started"), 0f);
        component.montages().stop(0f, null);

        instance.eventGraph().retire(instance);
        instance.setParamRaw(instance.paramIndex("Started"), 0f);
        component.montages().play(montage);
        assertEq(helper, "and not once retired", 0f, read(instance, "Started"), 0f);
        helper.succeed();
    }

    /**
     * A notify delivered from inside a run — the update stopping a montage whose window is open, which closes it on the
     * spot — is handled there and then, with its delivery, as Unreal calls {@code AnimNotify_} at once: before the rest
     * of the update runs, and naming its notify. (It used to be queued behind the run, and lose its delivery.)
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aNotifyDeliveredInsideARunIsHandledThereWithItsDelivery(GameTestHelper helper) {
        AnimationBlueprint blueprint = ESGameTestHelpers.montageSlotBlueprint("a");
        blueprint.renameVariable(blueprint.addVariable(VarType.BOOL), "Stop");
        for (String name : new String[] {"After", "SawAfter", "Named", "Opened", "Ended"}) {
            blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), name);
        }
        blueprint.refreshVariableTypedNodes();
        CustomGraphModelImpl event = blueprint.eventGraph().graphModel;
        // Update: if Stop → Montage Stop → After = 1
        NodeModel stop = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(0, 100));
        setOption(stop, "var", "Stop");
        NodeModel branch = addNode(event, BranchNode.class, new Vector2f(300, 0));
        wire(event, stop, "out", branch, "cond");
        wire(event, blueprint.eventGraph().entryNode(), "next", branch, "in");
        NodeModel stopMontage = GraphAuthoring.addFunction(
                event, AnimationBlueprintComponent.class, "montageStop", new Vector2f(600, 0));
        setInputConstant(stopMontage, "inBlendOutTime", 0f);
        wire(event, branch, "trueExec", stopMontage, MemberNodes.TRIGGER);
        set(event, stopMontage, "next", "After", 900, 0);
        // the window's begin: Opened = 1
        NodeModel opened = addNode(event, EsEventNodes.OnAnimNotifyStateBegin.class, new Vector2f(0, 250));
        setOption(opened, "notify", "Win");
        set(event, opened, "next", "Opened", 300, 250);
        // its end: Ended = 1 → SawAfter = After → if its name says Win → Named = 1
        NodeModel ended = addNode(event, EsEventNodes.OnAnimNotifyStateEnd.class, new Vector2f(0, 400));
        setOption(ended, "notify", "Win");
        NodeModel endedSet = set(event, ended, "next", "Ended", 150, 400);
        NodeModel after = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(150, 500));
        setOption(after, "var", "After");
        NodeModel sawAfter = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(300, 400));
        setOption(sawAfter, "var", "SawAfter");
        wire(event, after, "out", sawAfter, "value");
        wire(event, endedSet, "next", sawAfter, "trigger");
        NodeModel named = addNode(event, ContainsNode.class, new Vector2f(450, 500));
        wire(event, ended, "name", named, "in");
        setInputConstant(named, "needle", "Win");
        NodeModel ifNamed = addNode(event, BranchNode.class, new Vector2f(600, 400));
        wire(event, named, "out", ifNamed, "cond");
        wire(event, sawAfter, "next", ifNamed, "in");
        set(event, ifNamed, "trueExec", "Named", 900, 400);

        ESObject root = new ESObject();
        AnimationBlueprintComponent component = MovementNodesGameTest.installOnTree(root, blueprint, null);
        component.advance(1f / 20f);
        AnimGraphInstance instance = component.instance();
        assertTrue(helper, "built", instance != null && instance.eventGraph() != null);
        Montage montage = ESGameTestHelpers.montageOf(
                "swing",
                "b",
                1f,
                Montage.defaultSections(),
                ESGameTestHelpers.noBlend(),
                false,
                // a branching point, as a combo window is: being cut closes it at once (MontageInstance.stop)
                NotifyEvent.state(1, 0.1f, 0.8f, 0, new NamedNotifyState("Win"))
                        .withTickType(NotifyTickType.BRANCHING_POINT));
        component.montages().play(montage);
        for (int i = 0; i < 6; i++) {
            component.advance(1f / 20f);
        }
        assertEq(helper, "the window opened", 1f, read(instance, "Opened"), 0f);
        assertEq(helper, "and nothing has stopped it yet", 0f, read(instance, "Ended") + read(instance, "After"), 0f);

        instance.setParamRaw(instance.paramIndex("Stop"), 1f);
        component.advance(1f / 20f);
        assertEq(helper, "the update stopped the montage", 1f, read(instance, "After"), 0f);
        assertEq(helper, "which ended its window", 1f, read(instance, "Ended"), 0f);
        assertEq(
                helper,
                "its window's end was handled inside, before the update went on",
                0f,
                read(instance, "SawAfter"),
                0f);
        assertEq(helper, "and knew which notify it was", 1f, read(instance, "Named"), 0f);
        helper.succeed();
    }

    /**
     * Switched off, the component lets its graph's waits go — and what they kept readable — and switched back on, its
     * graph takes waits again (it used to stay retired: every Delay after the switch was cancelled as it started).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void switchedOffAndOnItsGraphWaitsAgain(GameTestHelper helper) {
        AnimGraph main = new AnimGraph(true);
        CustomGraphModelImpl pose = main.graphModel;
        NodeModel sequence = addNode(pose, SequencePlayerEditorNode.class);
        setOption(sequence, "clip", "a");
        wire(pose, sequence, "pose", MovementNodesGameTest.findCustom(pose, OutputPoseEditorNode.class), "result");
        AnimationBlueprint blueprint = blueprint(main);
        blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), "Waited");
        blueprint.refreshVariableTypedNodes();
        // Update → Delay(0.1) → Waited = 1
        CustomGraphModelImpl event = blueprint.eventGraph().graphModel;
        NodeModel delay = GraphAuthoring.addFunction(event, FlowControlLibrary.class, "delay", new Vector2f(300, 0));
        setInputConstant(delay, "duration", 0.1f);
        wire(event, blueprint.eventGraph().entryNode(), "next", delay, MemberNodes.TRIGGER);
        set(event, delay, MemberNodes.COMPLETED, "Waited", 600, 0);

        ESObject root = new ESObject();
        AnimationBlueprintComponent component = MovementNodesGameTest.installOnTree(root, blueprint, null);
        component.advance(1f / 60f);
        AnimGraphInstance instance = component.instance();
        EventGraphExecution graph = (EventGraphExecution) instance.eventGraph();
        assertTrue(
                helper,
                "its update's wait is pending, and keeps what the update published",
                graph.retainsExecOutputs());

        component.setEnabled(false);
        assertTrue(helper, "switched off, what was kept is let go", !graph.retainsExecOutputs());
        for (int i = 0; i < 4; i++) {
            root.tree().timers().tick(0.05f);
        }
        assertEq(helper, "and the wait never came back", 0f, read(instance, "Waited"), 0f);

        component.setEnabled(true);
        component.advance(1f / 60f);
        for (int i = 0; i < 4; i++) {
            root.tree().timers().tick(0.05f);
        }
        assertEq(helper, "switched back on, a wait it starts comes back", 1f, read(instance, "Waited"), 0f);
        helper.succeed();
    }

    private static final String OVERLAY_REF = "estest:overlay";

    /**
     * A layer overlay's Event Graph runs its Initialize Animation after the base is bound to its tree — its owner there
     * to read — as Unreal's {@code InitializeGroupedLayers} follows the base's Initialize in
     * {@code UAnimInstance::InitializeAnimation}.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLayerInitializesOnItsTree(GameTestHelper helper) {
        AnimationBlueprintComponent component = overlaid(OVERLAY_REF);
        AnimGraphInstance layer = component.linkedInstances().get(OVERLAY_REF);
        assertTrue(helper, "the overlay was built", layer != null && layer.eventGraph() != null);
        assertEq(helper, "its Initialize Animation ran", 1f, read(layer, "Initialized"), 0f);
        assertEq(helper, "with its owner there to read", 1f, read(layer, "Owned"), 0f);
        assertEq(
                helper,
                "the base said its layers were initialized, once",
                1f,
                read(component.instance(), "LayersReady"),
                0f);
        // Post Evaluate: the base's, then each layer's (USkeletalMeshComponent::DoInstancePostEvaluation)
        assertEq(helper, "the overlay heard Post Evaluate as well", 1f, read(layer, "Evaluated"), 0f);
        component.advance(1f / 60f);
        assertEq(helper, "every evaluated frame", 2f, read(layer, "Evaluated"), 0f);
        assertEq(helper, "and layers initialized still once", 1f, read(component.instance(), "LayersReady"), 0f);
        helper.succeed();
    }

    /**
     * Linked Animation Layers Initialized is said once, right after Initialize, as Unreal's — even while one of the
     * overlays named cannot be found, whose link is retried and would otherwise keep it unsaid.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void layersInitializedIsSaidWithAnOverlayMissing(GameTestHelper helper) {
        AnimationBlueprintComponent component = overlaid(OVERLAY_REF, "estest:nowhere");
        assertTrue(
                helper,
                "the overlay that exists was linked",
                component.linkedInstances().containsKey(OVERLAY_REF));
        assertEq(helper, "said, with the other still missing", 1f, read(component.instance(), "LayersReady"), 0f);
        for (int i = 0; i < 25; i++) {
            component.advance(1f / 60f);
        }
        assertEq(
                helper,
                "and not again as the missing one is retried",
                1f,
                read(component.instance(), "LayersReady"),
                0f);
        helper.succeed();
    }

    /**
     * The animator rebuilt — the blueprint edited, the component told to — takes its old run's waits with it: the
     * Delay its Initialize started never comes back into the instance let go, while the new instance's does.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRebuiltAnimatorTakesItsOldWaitsWithIt(GameTestHelper helper) {
        AnimationBlueprintComponent component = overlaid();
        AnimGraphInstance first = component.instance();
        assertEq(helper, "the first instance started its wait", 1f, read(first, "Initialized"), 0f);
        component.invalidate();
        component.resolveNow();
        component.advance(1f / 60f);
        AnimGraphInstance second = component.instance();
        assertTrue(helper, "rebuilt", second != null && second != first);
        for (int i = 0; i < 4; i++) {
            component.owner().tree().timers().tick(0.05f);
        }
        assertEq(helper, "the new instance's wait came back", 1f, read(second, "Waited"), 0f);
        assertEq(helper, "the old one's never did", 0f, read(first, "Waited"), 0f);
        helper.succeed();
    }

    /**
     * Taken off, an overlay's waits go with it: a Delay its Initialize started never comes back into the instance let
     * go — where one kept on comes back.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLayerTakenOffTakesItsWaitsWithIt(GameTestHelper helper) {
        AnimationBlueprintComponent kept = overlaid(OVERLAY_REF);
        AnimGraphInstance keptLayer = kept.linkedInstances().get(OVERLAY_REF);
        AnimationBlueprintComponent dropped = overlaid(OVERLAY_REF);
        AnimGraphInstance droppedLayer = dropped.linkedInstances().get(OVERLAY_REF);
        assertTrue(helper, "both overlays were built", keptLayer != null && droppedLayer != null);

        dropped.setLayers(List.of());
        for (int i = 0; i < 25; i++) {
            dropped.advance(1f / 60f);
        }
        assertTrue(helper, "one was taken off", dropped.linkedInstances().isEmpty());
        for (int i = 0; i < 4; i++) {
            kept.owner().tree().timers().tick(0.05f);
            dropped.owner().tree().timers().tick(0.05f);
        }
        assertEq(helper, "the one kept on: its wait came back", 1f, read(keptLayer, "Waited"), 0f);
        assertEq(helper, "the one taken off: never into it", 0f, read(droppedLayer, "Waited"), 0f);
        helper.succeed();
    }

    /**
     * An overlay put on from the Inspector is linked where it was put on and sent to the other copies. LDLib2's list
     * editor clears and refills the component's own list and then calls the setter with that same list, which is what
     * this does. Compared against the field, that edit was no change: Runtime showed the overlay on the server's copy
     * while nothing was linked there and no client heard of it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anOverlayTheListEditorPutsOnIsLinkedAndSent(GameTestHelper helper) {
        AnimationBlueprintComponent server = overlaid(OVERLAY_REF);
        AnimationBlueprintComponent client = overlaid(OVERLAY_REF);
        for (AnimationBlueprintComponent side : List.of(server, client)) {
            side.setLayers(List.of());
            for (int i = 0; i < 25; i++) {
                side.advance(1f / 60f);
            }
        }
        assertTrue(
                helper,
                "both start with nothing linked",
                server.linkedInstances().isEmpty() && client.linkedInstances().isEmpty());
        var schema = server.stateSchema();
        // what is already published is not this test's
        schema.capture(server, schema.allMask(), server.stateShadow(schema), new ESStateBytes());
        server.clearStateDirty();

        List<AssetRef> live = liveLayers(server);
        live.clear();
        live.add(new AssetRef(OVERLAY_REF));
        server.setLayers(live);

        assertTrue(helper, "the edit is announced", server.isStateDirty());
        long moved = schema.capture(server, schema.allMask(), server.stateShadow(schema), new ESStateBytes());
        assertTrue(helper, "and the overlay list is what moved", moved != 0L);
        ESStateBytes message = new ESStateBytes();
        schema.write(server, moved, message);
        client.stateSchema().read(client, moved, ESStateBytes.reading(message.toByteArray()));
        for (int i = 0; i < 25; i++) {
            server.advance(1f / 60f);
            client.advance(1f / 60f);
        }
        assertTrue(
                helper,
                "the copy it was put on links it",
                server.linkedInstances().get(OVERLAY_REF) != null);
        assertTrue(
                helper,
                "and so does the copy it was sent to",
                client.linkedInstances().get(OVERLAY_REF) != null);
        helper.succeed();
    }

    /**
     * Of two overlays implementing the same layer, the lower in the list fills it, so dragging one above the other in
     * the Inspector swaps which plays — reordered here in place, as the list editor does.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void reorderingTwoOverlaysOfOneLayerSwapsWhichFillsIt(GameTestHelper helper) {
        String upper = "estest:overlay_upper";
        String lower = "estest:overlay_lower";
        CompoundTag upperIr = AnimGraphIRCodec.write(AnimGraphFrontend.translate(layered("b")));
        CompoundTag lowerIr = AnimGraphIRCodec.write(AnimGraphFrontend.translate(layered("c")));
        ESAssets assets = ESGameTestHelpers.clipAssets(
                        ref -> constX(ref, "spine", "a".equals(ref) ? 1f : "b".equals(ref) ? 3f : 5f, 1f, true),
                        ref -> null,
                        ref -> null)
                .source(AssetSource.of(
                        ESAssetKinds.BLUEPRINT_IR,
                        ref -> upper.equals(ref) ? upperIr : lower.equals(ref) ? lowerIr : null))
                .build();
        CompoundTag baseIr = AnimGraphIRCodec.write(AnimGraphFrontend.translate(layered("a")));
        ESObject root = new ESObject();
        PrefabInstance.in(assets).editor(true).adopt(root);
        AnimationBlueprintComponent component = new AnimationBlueprintComponent();
        component.setSkeletonRef("s");
        component.setLiveIr(() -> baseIr);
        component.setLayers(List.of(new AssetRef(upper), new AssetRef(lower)));
        root.addComponent(component);
        component.resolveNow();
        for (int i = 0; i < 25; i++) {
            component.advance(1f / 60f);
        }
        assertEq(helper, "both are linked", 2, component.linkedInstances().size());
        assertEq(
                helper,
                "the lower one fills the layer",
                5f,
                component.animationPose().tx(1),
                1e-4f);

        List<AssetRef> live = liveLayers(component);
        Collections.reverse(live);
        component.setLayers(live);
        for (int i = 0; i < 25; i++) {
            component.advance(1f / 60f);
        }
        assertEq(
                helper,
                "dragged below it, the other one does",
                3f,
                component.animationPose().tx(1),
                1e-4f);
        helper.succeed();
    }

    /** The component's own overlay list, read the way LDLib2's list editor reads it: through the field. */
    @SuppressWarnings("unchecked")
    private static List<AssetRef> liveLayers(AnimationBlueprintComponent component) {
        try {
            Field field = AnimationBlueprintComponent.class.getDeclaredField("layers");
            field.setAccessible(true);
            return (List<AssetRef>) field.get(component);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * A component on a tree of its own, one frame on, playing {@link #layered} with {@code layers} linked in — the base
     * counting Linked Animation Layers Initialized, and with none linked, the overlay's graph its own.
     */
    private static AnimationBlueprintComponent overlaid(String... layers) {
        AnimationBlueprint overlay = overlayBlueprint();
        CompoundTag overlayIr = AnimGraphIRCodec.write(AnimGraphFrontend.translate(overlay));
        CompoundTag overlayEvent = overlay.eventGraph().graphModel.serializeNBT(Platform.getFrozenRegistry());
        ESAssets assets = ESGameTestHelpers.clipAssets(
                        ref -> "a".equals(ref)
                                ? constX("a", "spine", 1f, 1f, true)
                                : constX("b", "spine", 3f, 1f, true),
                        ref -> null,
                        ref -> null)
                .source(AssetSource.of(ESAssetKinds.BLUEPRINT_IR, ref -> OVERLAY_REF.equals(ref) ? overlayIr : null))
                .source(AssetSource.of(
                        ESAssetKinds.BLUEPRINT_EVENT_GRAPH, ref -> OVERLAY_REF.equals(ref) ? overlayEvent : null))
                .build();
        // with no layer linked in, the base is the overlay's own graph — Initialize, its Delay and all
        AnimationBlueprint base = layers.length == 0 ? overlayBlueprint() : layered("a");
        base.renameVariable(base.addVariable(VarType.FLOAT), "LayersReady");
        base.refreshVariableTypedNodes();
        NodeModel ready = addNode(
                base.eventGraph().graphModel,
                EsEventNodes.LinkedAnimationLayersInitialized.class,
                new Vector2f(0, 800));
        set(base.eventGraph().graphModel, ready, "next", "LayersReady", 300, 800);
        CompoundTag baseIr = AnimGraphIRCodec.write(AnimGraphFrontend.translate(base));
        CompoundTag baseEvent = base.eventGraph().graphModel.serializeNBT(Platform.getFrozenRegistry());
        ESObject root = new ESObject();
        PrefabInstance.in(assets).editor(true).adopt(root);
        AnimationBlueprintComponent component = new AnimationBlueprintComponent();
        component.setSkeletonRef("s");
        component.setLiveIr(() -> baseIr);
        component.setLiveEventGraph(() -> baseEvent);
        List<AssetRef> refs = new ArrayList<>();
        for (String layer : layers) {
            refs.add(new AssetRef(layer));
        }
        component.setLayers(refs);
        root.addComponent(component);
        component.resolveNow();
        component.advance(1f / 60f);
        return component;
    }

    /**
     * Main: {@code Linked Anim Layer("UpperBody") → Output}; the layer plays {@code clip} — so one blueprint of this shape
     * linked into another serves its call site, which is what a layer overlay is.
     */
    private static AnimationBlueprint layered(String clip) {
        AnimationBlueprint blueprint = blueprint(new AnimGraph());
        AbpLayer layer = blueprint.addLayer();
        blueprint.renameLayer(layer, "UpperBody");
        blueprint.setLayerInputs(layer, List.of("Base"));
        var body = layer.graph().graphModel;
        NodeModel player = addNode(body, SequencePlayerEditorNode.class, new Vector2f(0, 0));
        setOption(player, "clip", clip);
        wire(body, player, "pose", MovementNodesGameTest.findCustom(body, OutputPoseEditorNode.class), "result");
        var main = blueprint.mainGraph().graphModel;
        NodeModel call = addNode(main, LinkedAnimLayerEditorNode.class, new Vector2f(0, 0));
        setOption(call, LinkedAnimLayerEditorNode.OPTION_LAYER, "UpperBody");
        wire(main, call, "pose", MovementNodesGameTest.findCustom(main, OutputPoseEditorNode.class), "result");
        return blueprint;
    }

    /** Initialize Animation → Initialized = 1 → Owned = (Get Owner is set) → Delay(0.1) → Waited = 1. */
    private static AnimationBlueprint overlayBlueprint() {
        AnimationBlueprint blueprint = layered("b");
        for (String name : new String[] {"Initialized", "Waited", "Evaluated"}) {
            blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), name);
        }
        blueprint.renameVariable(blueprint.addVariable(VarType.BOOL), "Owned");
        blueprint.refreshVariableTypedNodes();

        CustomGraphModelImpl event = blueprint.eventGraph().graphModel;
        NodeModel initialize = addNode(event, EsEventNodes.InitializeAnimation.class, new Vector2f(0, 0));
        NodeModel initialized = set(event, initialize, "next", "Initialized", 300, 0);
        NodeModel owner = GraphAuthoring.addFunction(event, ScriptContext.class, "getOwner", new Vector2f(300, 200));
        NodeModel isSet = addNode(event, NotNullNode.class, new Vector2f(450, 200));
        wire(event, owner, MemberNodes.RESULT, isSet, "in");
        NodeModel owned = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(600, 0));
        setOption(owned, "var", "Owned");
        wire(event, isSet, "out", owned, "value");
        wire(event, initialized, "next", owned, "trigger");
        NodeModel delay = GraphAuthoring.addFunction(event, FlowControlLibrary.class, "delay", new Vector2f(900, 0));
        setInputConstant(delay, "duration", 0.1f);
        wire(event, owned, "next", delay, MemberNodes.TRIGGER);
        set(event, delay, MemberNodes.COMPLETED, "Waited", 1200, 0);

        // Post Evaluate Animation → Evaluated = Evaluated + 1
        NodeModel evaluated = addNode(event, EsEventNodes.PostEvaluateAnimation.class, new Vector2f(0, 400));
        NodeModel count = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(150, 500));
        setOption(count, "var", "Evaluated");
        NodeModel plusOne = addNode(event, AddNode.class, new Vector2f(300, 500));
        wire(event, count, "out", plusOne, PortIds.in(1));
        setInputConstant(plusOne, PortIds.in(2), 1f);
        NodeModel setCount = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(450, 400));
        setOption(setCount, "var", "Evaluated");
        wire(event, plusOne, "out", setCount, "value");
        wire(event, evaluated, "next", setCount, "trigger");
        return blueprint;
    }

    private static float read(AnimGraphInstance instance, String variable) {
        return instance.getParam(instance.paramIndex(variable));
    }

    /**
     * Initialize Animation → Initialized = Initialized + 1; Begin Play → Delay(0.1) → Waited = 1 → Call "Ping";
     * Ping → Pinged = 1; Post Evaluate → Evaluated = 1.
     */
    private static AnimationBlueprint hostBlueprint() {
        AnimGraph main = new AnimGraph(true);
        CustomGraphModelImpl pose = main.graphModel;
        NodeModel output = MovementNodesGameTest.findCustom(pose, OutputPoseEditorNode.class);
        NodeModel sequence = addNode(pose, SequencePlayerEditorNode.class);
        setOption(sequence, "clip", "a");
        wire(pose, sequence, "pose", output, "result");

        AnimationBlueprint blueprint = blueprint(main);
        for (String name : new String[] {"Initialized", "Waited", "Pinged", "Evaluated"}) {
            blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), name);
        }
        blueprint.refreshVariableTypedNodes();

        CustomGraphModelImpl event = blueprint.eventGraph().graphModel;
        NodeModel initialize = addNode(event, EsEventNodes.InitializeAnimation.class, new Vector2f(0, 0));
        // counted, not set: a second run would leave a 1 that reads the same as the first
        NodeModel runs = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(150, 100));
        setOption(runs, "var", "Initialized");
        NodeModel plusOne = addNode(event, AddNode.class, new Vector2f(300, 100));
        wire(event, runs, "out", plusOne, PortIds.in(1));
        setInputConstant(plusOne, PortIds.in(2), 1f);
        NodeModel setRuns = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(450, 0));
        setOption(setRuns, "var", "Initialized");
        wire(event, plusOne, "out", setRuns, "value");
        wire(event, initialize, "next", setRuns, "trigger");

        NodeModel begin = addNode(event, EsScriptNodes.BeginPlay.class, new Vector2f(0, 200));
        NodeModel delay = GraphAuthoring.addFunction(event, FlowControlLibrary.class, "delay", new Vector2f(300, 200));
        setInputConstant(delay, "duration", 0.1f);
        wire(event, begin, "next", delay, MemberNodes.TRIGGER);
        NodeModel waited = set(event, delay, MemberNodes.COMPLETED, "Waited", 600, 200);
        NodeModel call = addNode(event, EsLatentNodes.CallCustomScriptEvent.class, new Vector2f(900, 200));
        setOption(call, EsLatentNodes.CallCustomScriptEvent.EVENT_OPTION, "Ping");
        wire(event, waited, "next", call, "trigger");

        NodeModel ping = addNode(event, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 400));
        setOption(ping, "name", "Ping");
        set(event, ping, "next", "Pinged", 300, 400);

        NodeModel evaluated = addNode(event, EsEventNodes.PostEvaluateAnimation.class, new Vector2f(0, 600));
        set(event, evaluated, "next", "Evaluated", 300, 600);
        return blueprint;
    }

    private static NodeModel set(
            CustomGraphModelImpl event, NodeModel after, String port, String variable, float x, float y) {
        NodeModel set = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(x, y));
        setOption(set, "var", variable);
        setInputConstant(set, "value", 1f);
        wire(event, after, port, set, "trigger");
        return set;
    }
}
