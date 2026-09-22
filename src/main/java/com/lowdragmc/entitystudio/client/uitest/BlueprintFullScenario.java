package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.clip.Clip;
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
@LDLRegisterClient(name = "es_abp_full", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class BlueprintFullScenario implements UIScenario {

    private static final String NODES_BEFORE = "nodes_before";
    private static final String VARS_BEFORE = "vars_before";
    private static final String PLAYERS_BEFORE = "players_before";
    private static final String DRAGGED_CLIP = "dragged_clip";
    private static final String ORIGIN = "preview_origin";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "abp", "preview").guiScale(2).scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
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

        // ⚠️⚠️⚠️ The controls this shipped with and had no test that touched them. Everything below
        // was asserted against the SAVED ASSET before — "the projection came out with Armed in it" —
        // which proves the writer and nothing about the two things an author actually uses: the +
        // button and the Replicate tick. A panel that never drew them would have stayed green.
        // ⚠️⚠️⚠️ <b>"Offered" and "usable" stopped being the same thing when the type list opened
        // up.</b> The picker now lists every type the Event Graph carries — every type LDLib2 knows,
        // every asset kind, anything a mod adds — and nothing checked that a variable of each could
        // actually be edited. An author picked an enum, got a blank Details row, and had no way to
        // tell an unsupported type from a broken panel. Reported as a bug, twice, for two types.
        //
        // ⚠️ A uitest and not a GameTest: the row comes from LDLib2's configurator accessors, whose
        // registry does not exist on a dedicated server — the GameTest version of this failed for
        // want of a registry rather than for want of an editor.
        s.group("every type the blackboard offers can actually be edited", g -> {
            // ⚠️⚠️ The contract is "either editable or a runtime-only reference", not "editable".
            // MovementView, Entity and Level have no authored value on purpose — they are filled by
            // whoever decides what the graph is about. What must not be offered is a type that is
            // neither: an execution wire, a UI class, the UNKNOWN placeholder.
            g.check("each offered type is either editable or a reference", ctx -> {
                var blueprint = view(ctx).blueprint();
                var offered = blueprint.eventGraph().graphModel.getVariableSupportTypes();
                ctx.require("the blackboard offers something at all", !offered.isEmpty());
                java.util.List<String> broken = new java.util.ArrayList<>();
                for (var handle : offered) {
                    var variable = blueprint.addVariable(handle);
                    if (variable == null) {
                        broken.add(handle.getIdentification() + " (no declaration)");
                        continue;
                    }
                    var kind = com.lowdragmc.entitystudio.runtime.script.ScriptVariableKinds
                            .forDeclaration(variable);
                    var row = com.lowdragmc.entitystudio.runtime.script.ScriptVariableKinds.row(
                            kind, variable.getName(), () -> null, value -> { }, () -> null,
                            com.lowdragmc.entitystudio.runtime.script.ScriptVariableKinds
                                    .declaredDefault(variable), variable);
                    boolean reference = com.lowdragmc.entitystudio.runtime.animation.EsVarTypes
                            .of(handle).isReference();
                    if (row == null && !reference) {
                        broken.add(handle.getIdentification());
                    }
                    blueprint.removeVariable(variable);
                }
                ctx.log(offered.size() + " offered, " + broken.size()
                        + " neither editable nor a reference: " + broken);
                return broken.isEmpty();
            });
        });

        s.group("the + button adds a variable outright, without asking for a type first", g -> {
            g.step("count the variables first", ctx ->
                    ctx.put(VARS_BEFORE, view(ctx).blueprint().variables().size()));
            // the + lives on the Variables group row (Persona's placement)
            g.click("#" + com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpOutlinerPanel
                    .addButtonId(com.lowdragmc.entitystudio.gui.editor.animgraph.abp
                            .AbpTreeNode.Kind.VARIABLES)).settleMs(400);
            g.check("one appeared, uniquely named, and nothing asked which type", ctx -> {
                var variables = view(ctx).blueprint().variables();
                int before = ctx.get(VARS_BEFORE);
                var names = variables.stream().map(v -> v.getName()).toList();
                ctx.log("variables " + before + " -> " + variables.size() + " " + names);
                return variables.size() == before + 1
                        && names.size() == new java.util.HashSet<>(names).size();
            });
            g.check("and it is local, so it is nobody's to override until an author says so", ctx -> {
                var added = view(ctx).blueprint().variables().getLast();
                ctx.log(added.getName() + " scope = " + added.getScope());
                return added.getScope() == com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable
                        .VariableScope.LOCAL;
            });
        });

        s.group("Replicate is a tick in the variable's own details, and it sticks", g -> {
            // ⚠️ Waited for rather than clicked straight away: adding a variable above rebuilds the
            // outliner through host.revalidate(), and the rows are gone for the frames in between.
            g.timeoutMs(10_000).waitUntil("the rows are back after the rebuild", ctx -> {
                boolean there = ctx.exists(EsUiTest.row("variable_Alpha"));
                ctx.log("Alpha's row present = " + there);
                return there;
            });
            g.click(EsUiTest.row("variable_Alpha")).settleMs(400);
            g.check("Alpha starts off the wire, because nobody asked for it", ctx ->
                    !view(ctx).blueprint().isReplicated(view(ctx).blueprint().variable("Alpha")));
            g.step("tick it", ctx -> {
                var blueprint = view(ctx).blueprint();
                blueprint.setReplicated(blueprint.variable("Alpha"), true);
            }).settleMs(300);
            // ⚠️ Through the projection the component reads, not through the field that was just
            // set — the field agreeing with itself is not the question. This is the whole path: tick
            // -> declaration -> asset segment -> the set AnimContext gates the wire on.
            g.check("and the projection a component reads now carries it", ctx -> {
                var exposed = com.lowdragmc.entitystudio.runtime.animation.ExposedVariables
                        .write(view(ctx).blueprint().variables());
                var replicated = com.lowdragmc.entitystudio.runtime.animation.ExposedVariables
                        .replicatedNames(exposed);
                ctx.log("replicated = " + replicated);
                return replicated.contains("Alpha");
            });
            g.screenshot("35_full_variable_replicate");
        });

        s.group("a local variable gets no override row; an exposed one does", g -> {
            g.check("local, so the projection offers nothing to override", ctx -> {
                var blueprint = view(ctx).blueprint();
                blueprint.variable("Alpha").setScope(com.lowdragmc.lowdraglib2.nodegraphtookit
                        .model.variable.VariableScope.LOCAL);
                var rows = com.lowdragmc.entitystudio.runtime.animation.ExposedVariables.read(
                        com.lowdragmc.entitystudio.runtime.animation.ExposedVariables
                                .write(blueprint.variables()));
                ctx.log("override rows while local: " + rows.size());
                return rows.isEmpty();
            });
            g.check("widened to exposed, and the row is there", ctx -> {
                var blueprint = view(ctx).blueprint();
                blueprint.variable("Alpha").setScope(com.lowdragmc.lowdraglib2.nodegraphtookit
                        .model.variable.VariableScope.EXPOSED);
                var rows = com.lowdragmc.entitystudio.runtime.animation.ExposedVariables.read(
                        com.lowdragmc.entitystudio.runtime.animation.ExposedVariables
                                .write(blueprint.variables()));
                ctx.log("override rows while exposed: "
                        + rows.stream().map(v -> v.getName()).toList());
                return rows.size() == 1 && rows.getFirst().getName().equals("Alpha");
            });
            // ⚠️ And the tick survived the widening, which is the half that would break if the two
            // flags were ever coupled back together — see ExposedVariables#write.
            g.check("and Alpha is still on the wire either way", ctx ->
                    com.lowdragmc.entitystudio.runtime.animation.ExposedVariables.replicatedNames(
                            com.lowdragmc.entitystudio.runtime.animation.ExposedVariables
                                    .write(view(ctx).blueprint().variables())).contains("Alpha"));
        });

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

        // ⚠️ There was a group here for the Scene's Play Scene gate, and the whole thing is gone: the
        // prefab editor does not run animation, because a pose source that runs there takes the bone
        // objects over and every transform in the Hierarchy becomes read-only. A viewport that plays
        // animation is a preview and builds its own tree. See {@code PrefabInstance.beingEdited}.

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

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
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
