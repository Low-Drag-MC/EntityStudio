package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.gui.editor.ESPlayback;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphDebug;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.ABPEditorView;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import org.joml.Vector3f;

/**
 * The end-to-end blueprint editor: a graph pointed at an imported model, playing a real clip, with
 * variables — everything the shell scenarios claim, actually running.
 *
 * <p>The assertions that matter here read what the <b>renderer</b> resolves to, not what the driver
 * under test produces. Those are not the same thing: any nearer pose source shadows the driver, and
 * then a perfect blend is computed that nothing on screen reads. Every other check in this file can
 * be green while the preview shows one frozen pose.
 */
@LDLRegisterClient(name = "es_abp_full", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class BlueprintFullScenario implements UIScenario {

    private static final String NODES_BEFORE = "nodes_before";
    private static final String PLAYERS_BEFORE = "players_before";
    private static final String DRAGGED_CLIP = "dragged_clip";
    private static final String ORIGIN = "preview_origin";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "abp", "preview").guiScale(2).scenarioTimeoutMs(240_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        // ⚠️ Scoped to the CACHE provider, which is where an import product lives — not to "the first
        // clip in the library". The library also holds whatever the author has saved into global/,
        // and a hand-made copy sorting ahead of the imports made this fail for a reason that had
        // nothing to do with the sentence it asserts.
        s.check("the re-imported clip carries an extracted root motion track", ctx -> {
            var cache = EsUiTest.cacheProvider(ClipResource.INSTANCE);
            Clip found = null;
            String foundAt = null;
            if (cache != null) {
                for (var entry : cache) {
                    if (entry.getValue() instanceof Clip clip && clip.rootMotion() != null) {
                        found = clip;
                        foundAt = String.valueOf(entry.getKey());
                        break;
                    }
                }
            }
            ctx.log("clip with root motion in cache = " + foundAt);
            return found != null;
        });

        s.settleMs(1200).step("create and open the full blueprint", EsFixtures::createAndOpenFullBlueprint)
                .waitUntil("the preview compiled a live instance", ctx -> {
                    var driver = EsUiTest.previewDriver(ctx);
                    return driver != null && driver.instance() != null;
                });
        EsUiTest.collapseScene(s, EsUiTest::blueprintView);

        s.group("the preview shows the blueprint under edit", g -> g
                .check("the preview built its own object tree", ctx -> EsUiTest.previewDriver(ctx) != null)
                .check("and the renderer resolves to THAT blueprint's pose", ctx -> {
                    var driver = EsUiTest.previewDriver(ctx);
                    var root = driver == null || driver.owner() == null ? null : driver.owner().root();
                    var rendered = EsUiTest.renderedPoseSource(root);
                    ctx.log("pose sources = " + (root == null ? -1 : EsUiTest.countPoseSources(root))
                            + ", renderer uses "
                            + (rendered == null ? null : rendered.getClass().getSimpleName()));
                    // doc 17 §5: one pose source per rig, and it must be the one under edit
                    return rendered == driver;
                }))
                .screenshot("30_full_preview");

        s.group("the outliner rows fill the inspector", g -> g
                .click(EsUiTest.row("preview_values"))
                .check("preview values are populated",
                        ctx -> view(ctx) != null && view(ctx).inspectorHasContent())
                .screenshot("31_full_preview_values")
                .click(EsUiTest.row("basic_settings"))
                .screenshot("32_full_preview_settings")
                // the variable itself, not the Variables group header — that one deliberately
                // clears the inspector
                .click(EsUiTest.row("variable_Alpha"))
                .screenshot("33_full_variable_alpha"));

        EsUiTest.idGraphCanvas(s);
        s.group("dragging a variable onto the canvas makes a getter", g -> {
            g.step("count the nodes first", ctx -> ctx.put(NODES_BEFORE, nodeCount(ctx)));
            g.drag(EsUiTest.row("variable_Alpha"), EsUiTest.GRAPH_CANVAS);
            g.check("the drop created a node", ctx -> {
                int after = nodeCount(ctx);
                ctx.log("graph nodes " + ctx.<Integer>get(NODES_BEFORE) + " -> " + after);
                return after > ctx.<Integer>get(NODES_BEFORE);
            });
            // the documented fallback for the same operation, pure API — it separates "getter
            // creation is broken" from "the harness could not synthesize the drag"
            g.settleMs(500).step("create a getter through the double-click fallback", ctx -> {
                ABPEditorView view = view(ctx);
                ctx.require("a blueprint editor is open", view != null);
                view.createGetterAtViewCenter(view.blueprint().variable("Alpha"));
            });
            g.check("the fallback created a getter too",
                    ctx -> nodeCount(ctx) > ctx.<Integer>get(NODES_BEFORE));
            g.screenshot("34_full_getter_dropped");
        });

        s.group("the Scene's play gate", g -> g
                .check("the scene starts stopped", ctx -> !ESPlayback.isPlaying())
                // the transport shares a tab strip with Resources; bring it to the front as a user
                // would, or its button is not hit-testable at all
                .settleMs(400).step("bring the transport tab to the front and id its button", ctx -> {
                    var transport = EsUiTest.editor(ctx).transportView;
                    var container = transport.getViewContainer();
                    if (container != null) {
                        container.selectView(transport);
                    }
                    transport.simulateButton.setId("es_simulate");
                })
                .click("#es_simulate")
                .check("Play Scene toggled the global gate", ctx -> ESPlayback.isPlaying()));

        s.group("dropping a clip spawns a Sequence Player playing it", g -> {
            g.step("arm a clip drag source", ctx -> {
                String ref = EsUiTest.firstRef(ClipResource.INSTANCE, null);
                ctx.require("there is a clip in the library to drag", ref != null);
                ctx.put(DRAGGED_CLIP, ref);
                ctx.put(NODES_BEFORE, nodeCount(ctx));
                ctx.put(PLAYERS_BEFORE, playersOfDraggedClip(ctx));
                EsUiTest.armAssetDrag(ctx, ClipResource.INSTANCE, ref, "clip");
            });
            g.drag(EsUiTest.DRAG_SOURCE, EsUiTest.GRAPH_CANVAS);
            g.check("the drop created a node", ctx -> nodeCount(ctx) > ctx.<Integer>get(NODES_BEFORE))
                    // the fixture already contains one player on this very clip, so "a player
                    // exists" would pass without the drop ever happening — the count proves it
                    .check("and it is a Sequence Player bound to the dropped clip",
                            ctx -> playersOfDraggedClip(ctx) > ctx.<Integer>get(PLAYERS_BEFORE))
                    .screenshot("35_full_clip_dropped");
        });

        s.group("the preview drives the wire overlay", g -> g
                .check("live pose weight reaches the graph's nodes", ctx -> {
                    float weight = liveOutputWeight(ctx);
                    ctx.log("main pose weight = " + weight);
                    return weight > 0.5f;
                })
                .screenshot("36_full_wire_flow")
                // a selected wire must stay recognisably selected UNDER the flow overlay
                .step("select a pose wire", ctx -> {
                    ABPEditorView view = view(ctx);
                    var graphView = view == null ? null : view.graphEditor().getCurrentView();
                    var graph = graphView == null ? null : graphView.getGraph();
                    ctx.require("there is a graph", graph != null);
                    for (var wire : graph.graphModel.getWireModels()) {
                        if (wire != null && wire.getFromPort() != null && AnimTypeHandles.POSE_LOCAL
                                .equals(wire.getFromPort().getDataTypeHandle())) {
                            graphView.clearAllSelected();
                            graphView.addSelected(wire);
                            return;
                        }
                    }
                    throw new IllegalStateException("no pose wire to select");
                })
                .check("the wire is selected", ctx -> {
                    ABPEditorView view = view(ctx);
                    var graphView = view == null ? null : view.graphEditor().getCurrentView();
                    return graphView != null && !graphView.getSelected().isEmpty();
                })
                .screenshot("37_full_wire_flow_selected"));

        // ---- the viewport: the same scene editor the clip and montage editors have
        s.group("the preview viewport", g -> g
                .check("has the projection selector, the root motion selector, the transport and the view axes", ctx -> {
                    ABPEditorView view = view(ctx);
                    var panel = view == null ? null : view.previewPanel();
                    var sceneEditor = panel == null ? null : panel.sceneEditor();
                    ctx.require("the preview viewport is a scene editor", sceneEditor != null);
                    boolean projection = !sceneEditor.topBar.getChildren().isEmpty();
                    boolean rootMotion = !EsUiTest.descendantsWithIdPrefix(sceneEditor.topBar, "es_abp_root_motion_process").isEmpty();
                    boolean play = !EsUiTest.descendantsWithIdPrefix(panel, "es_abp_preview_play").isEmpty();
                    boolean rate = !EsUiTest.descendantsWithIdPrefix(panel, "es_abp_preview_rate").isEmpty();
                    boolean axes = ctx.query().type(com.lowdragmc.entitystudio.gui.editor.view.ViewAxes.class).count() > 0;
                    boolean gizmoBar = sceneEditor.gizmoBar.isDisplayed();
                    ctx.log("projection " + projection + ", root motion " + rootMotion + ", play " + play
                            + ", rate " + rate + ", axes " + axes + ", gizmo bar shown " + gizmoBar);
                    return projection && rootMotion && play && rate && axes && !gizmoBar;
                })
                // through the header's own selector, the way a person does it
                .step("switch the viewport to orthographic", ctx -> projectionSelector(ctx).setValue(true, true))
                .settleMs(800)
                .check("and it is", ctx -> view(ctx).previewPanel().sceneEditor().scene.isUseOrtho())
                .screenshot("37b_full_preview_ortho")
                .step("and back, close in on the floor", ctx -> {
                    projectionSelector(ctx).setValue(false, true);
                    var scene = view(ctx).previewPanel().sceneEditor().scene;
                    scene.setZoom(1.2f);
                    scene.setCameraYawAndPitch(35f, 8f);
                })
                .settleMs(500)
                .screenshot("37c_full_preview_close")
                .step("pick x2.0 on the transport's speed selector", ctx -> {
                    var selectors = EsUiTest.descendantsWithIdPrefix(view(ctx).previewPanel(), "es_abp_preview_rate");
                    ctx.require("the rate selector is there", !selectors.isEmpty());
                    @SuppressWarnings("unchecked")
                    var rate = (com.lowdragmc.lowdraglib2.gui.ui.elements.Selector<Float>) selectors.get(0);
                    rate.setValue(2f, true);
                })
                .check("the preview plays at twice speed", ctx -> {
                    float rate = view(ctx).previewPanel().playRate();
                    ctx.log("play rate = " + rate);
                    return Math.abs(rate - 2f) < 1e-4f;
                })
                .step("and back to x1.0", ctx -> {
                    var selectors = EsUiTest.descendantsWithIdPrefix(view(ctx).previewPanel(), "es_abp_preview_rate");
                    @SuppressWarnings("unchecked")
                    var rate = (com.lowdragmc.lowdraglib2.gui.ui.elements.Selector<Float>) selectors.get(0);
                    rate.setValue(1f, true);
                }));

        // ---- root motion: processed by default, like Persona; Ignore pins the body
        s.group("root motion", g -> g
                .check("the preview processes root motion by default — Loop and Reset — so the driver is not pinned", ctx -> {
                    var driver = EsUiTest.previewDriver(ctx);
                    var panel = view(ctx).previewPanel();
                    ctx.log("process = " + panel.rootMotionProcess() + ", in place = " + (driver == null ? "-" : driver.isPreviewInPlace()));
                    return panel.rootMotionProcess() == com.lowdragmc.entitystudio.gui.editor.clip.RootMotionPreview.Process.LOOP_AND_RESET
                            && driver != null && !driver.isPreviewInPlace();
                })
                .step("switch it to Ignore", ctx -> view(ctx).previewPanel().setRootMotionProcess(
                        com.lowdragmc.entitystudio.gui.editor.clip.RootMotionPreview.Process.IGNORE))
                .settleMs(900).step("record where the preview stands", ctx -> ctx.put(ORIGIN, previewPosition(ctx)))
                .check("which pins the driver in place", ctx -> {
                    var driver = EsUiTest.previewDriver(ctx);
                    return driver != null && driver.isPreviewInPlace();
                })
                .check("so a walking clip loops on the spot", ctx -> {
                    float moved = previewPosition(ctx).distance(ctx.get(ORIGIN));
                    ctx.log("in-place preview moved " + moved);
                    return moved < 0.05f;
                })
                .settleMs(1500).step("switch to Root Motion from Everything, and let the body walk (Loop)", ctx -> {
                    ABPEditorView view = view(ctx);
                    AnimationBlueprintComponent driver = EsUiTest.previewDriver(ctx);
                    ctx.require("there is a preview", view != null && driver != null);
                    view.blueprint().setRootMotionMode(RootMotionMode.ROOT_MOTION_FROM_EVERYTHING);
                    view.previewPanel().setRootMotionProcess(com.lowdragmc.entitystudio.gui.editor.clip.RootMotionPreview.Process.LOOP);
                    driver.invalidate();
                })
                .settleMs(1200).step("record the new origin", ctx -> ctx.put(ORIGIN, previewPosition(ctx)))
                .check("root motion moves the preview object", ctx -> {
                    float moved = previewPosition(ctx).distance(ctx.get(ORIGIN));
                    ctx.log("root-motion-driven preview moved " + moved);
                    return moved > 0.05f;
                })
                .screenshot("38_full_root_motion"));

        s.teardown("stop the scene", ctx -> {
            if (ESPlayback.isPlaying()) {
                ESPlayback.setPlaying(false);
            }
        }).teardown("close the editor", ctx -> ctx.mc().setScreen(null));
    }

    // ---- lookups ----

    private static ABPEditorView view(TestContext ctx) {
        return EsUiTest.blueprintView(ctx);
    }

    private static int nodeCount(TestContext ctx) {
        ABPEditorView view = view(ctx);
        var graph = view == null ? null : view.graphEditor().getCurrentView().getGraph();
        return graph == null ? -1 : graph.graphModel.getNodeModels().size();
    }

    private static int playersOfDraggedClip(TestContext ctx) {
        ABPEditorView view = view(ctx);
        var graph = view == null ? null : view.graphEditor().getCurrentView().getGraph();
        String clip = ctx.get(DRAGGED_CLIP, "");
        if (graph == null || clip.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (var node : graph.graphModel.getNodeModels()) {
            if (node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof SequencePlayerEditorNode player
                    && clip.equals(player.readStringOption("clip", ""))) {
                count++;
            }
        }
        return count;
    }

    /** Weight flowing out of whatever pose node feeds the main graph's Output Pose. */
    private static float liveOutputWeight(TestContext ctx) {
        ABPEditorView view = view(ctx);
        var driver = view == null ? null : view.previewDriver();
        var instance = driver == null ? null : driver.instance();
        var graph = view == null ? null : view.blueprint().mainGraph();
        if (instance == null || graph == null) {
            return -1f;
        }
        float best = 0f;
        for (var wire : graph.graphModel.getWireModels()) {
            if (wire == null || wire.getFromPort() == null) {
                continue;
            }
            var node = wire.getFromPort().getNodeModel();
            if (node != null) {
                best = Math.max(best, AnimGraphDebug.weightOf(instance, node.getUid()));
            }
        }
        return best;
    }

    /** Where the preview's own object tree currently stands. */
    private static Vector3f previewPosition(TestContext ctx) {
        var driver = EsUiTest.previewDriver(ctx);
        var owner = driver == null ? null : driver.owner();
        return owner == null ? new Vector3f() : new Vector3f(owner.transform().localPosition());
    }

    /** The scene editor's own perspective / orthographic selector — the first thing in its header. */
    @SuppressWarnings("unchecked")
    private static com.lowdragmc.lowdraglib2.gui.ui.elements.Selector<Boolean> projectionSelector(TestContext ctx) {
        var sceneEditor = view(ctx).previewPanel().sceneEditor();
        ctx.require("the preview viewport is a scene editor", sceneEditor != null);
        for (var child : sceneEditor.topBar.getChildren()) {
            if (child instanceof com.lowdragmc.lowdraglib2.gui.ui.elements.Selector<?> selector
                    && !selector.getCandidates().isEmpty() && selector.getCandidates().get(0) instanceof Boolean) {
                return (com.lowdragmc.lowdraglib2.gui.ui.elements.Selector<Boolean>) selector;
            }
        }
        throw new IllegalStateException("no projection selector in the preview's header");
    }
}
