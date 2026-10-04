package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRWire;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.blend.BlendCurve;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphFrontend;
import com.lowdragmc.entitystudio.gui.editor.animgraph.ESAnimGraphView;
import com.lowdragmc.entitystudio.gui.editor.animgraph.StateMachineCanvas;
import com.lowdragmc.entitystudio.gui.editor.animgraph.StateMachineNodeModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.StateNodeModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.ABPEditorView;
import com.lowdragmc.entitystudio.gui.editor.configurator.BlendCurveConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Selector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

import java.util.List;

/**
 * The state machine canvas: framing on open, transition markers, and the two interaction zones of a
 * state box.
 *
 * <p>Zones are the interesting part. The drawn frame band pulls a transition and the body moves the
 * state, and the only way to tell them apart is to hover each and ask the box which one it thinks it
 * is under — a distinction that is invisible to every other kind of test and immediately obvious to
 * a user who tries to drag a state and gets a wire instead.
 */
@LDLRegisterClient(name = "es_state_machine", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class StateMachineScenario implements UIScenario {

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "abp", "state_machine").guiScale(2).settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.settleMs(1000).step("create and open a state machine", EsFixtures::createAndOpenStateMachine)
                .waitUntil("the blueprint editor is open", ctx -> EsUiTest.blueprintView(ctx) != null);
        EsUiTest.collapseScene(s, EsUiTest::blueprintView);
        s.screenshot("20_sm_main_graph");

        // The editor's own navigation API rather than a synthetic double click on the node: what
        // this scenario looks at is how the canvas RENDERS, and the dive gesture itself is already
        // covered by the GameTests.
        s.settleMs(800).step("dive into the state machine", ctx -> {
            ABPEditorView view = EsUiTest.blueprintView(ctx);
            ctx.require("a blueprint editor is open", view != null);
            var graph = view.graphEditor().getGraph();
            ctx.require("a graph is loaded", graph != null);
            for (var node : graph.graphModel.getNodeModels()) {
                if (node instanceof StateMachineNodeModel smNode) {
                    view.graphEditor().enterSubgraph(smNode);
                    return;
                }
            }
            throw new IllegalStateException("no state machine node found");
        }).waitUntil("the state machine canvas is up", ctx -> canvas(ctx) != null)
                .screenshot("21_sm_canvas");

        // three transitions between two states collapse onto ONE line with three markers
        s.check("three transitions produce three markers", ctx -> {
            ctx.log("transition markers = " + markers(ctx).size());
            return markers(ctx).size() == 3;
        });

        s.group("clicking a transition marker inspects it", g -> {
            EsUiTest.clickPoint(g, "the first transition marker", ctx -> {
                List<Vector2f> markers = markers(ctx);
                ctx.require("there is a marker to click", !markers.isEmpty());
                return new float[]{markers.getFirst().x, markers.getFirst().y};
            });
            g.check("the transition is selected", ctx -> canvas(ctx) != null && canvas(ctx).hasSelection())
                    // the graph's OWN inspector, the same one stock node selection uses — the
                    // blueprint's Details pane must be left alone
                    .check("its properties are in the graph inspector", StateMachineScenario::graphInspectorHasContent)
                    .check("and the blueprint Details pane is untouched", ctx -> {
                        ABPEditorView view = EsUiTest.blueprintView(ctx);
                        return view != null && !view.inspectorHasContent();
                    })
                    .screenshot("22_sm_transition_selected");
        });

        // ⚠️ The authoring half of the transition settings: a row that edits nothing but its own
        // widget looks identical in a screenshot to one that works. Every assertion below reads the
        // translated IR — the same form the compiler is handed — rather than the widget back.
        s.group("the transition settings write themselves into the IR", g -> {
            g.check("every wire starts on the default blend mode and the straight line", ctx -> {
                List<IRWire> wires = transitionWires(ctx);
                ctx.require("the fixture's three transitions are in the IR", wires.size() == 3);
                for (IRWire wire : wires) {
                    ctx.log("blendMode = " + wire.stringAttr("blendMode", "") + ", curve = "
                            + curveOf(wire));
                    if (!AlphaBlendOption.DEFAULT.name().equals(wire.stringAttr("blendMode", ""))
                            || !curveOf(wire).isLinearRamp()) {
                        return false;
                    }
                }
                return true;
            });
            // ⚠️ The curve rows belong to Custom and to nothing else: a curve editor sitting under
            // HermiteCubic edits something nothing reads. The row is a
            // ConfiguratorSelectorConfigurator, so this is the half that says the swap happens.
            g.check("a built-in mode offers no curve rows at all", ctx ->
                    ctx.count("#es_transition_blend_curve") == 0
                            && ctx.count("#es_transition_curve_interp") == 0);

            g.settleMs(400).step("pick the Custom blend mode", ctx -> {
                @SuppressWarnings("unchecked")
                Selector<AlphaBlendOption> selector = ctx.el("#es_transition_blend_mode")
                        .as(Selector.class);
                // ⚠️ setSelected, not setValue: setValue moves the widget and never runs the
                // row's writer, which is how a "green" row can write nothing at all
                selector.setSelected(AlphaBlendOption.CUSTOM);
            }).check("the IR says Custom", ctx -> transitionWire(ctx, AlphaBlendOption.CUSTOM) != null)
                    .check("and the curve rows arrived with it", ctx ->
                            ctx.count("#es_transition_blend_curve") == 1
                                    && ctx.count("#es_transition_curve_interp") == 1)
                    // ⚠️ The settle is load-bearing, not politeness: the plot had no laid-out size
                    // a moment ago, and the gestures below aim at points computed from its content
                    // box. Without it the aim reads a stale box, the press lands on the canvas
                    // behind, and a drag's move steps PAN THE GRAPH — which also drops the
                    // selection, so every step after it fails for a reason of its own.
                    .settleMs(400)
                    .check("the plot is laid out on screen",
                            ctx -> plot(ctx).isVisible() && plot(ctx).getContentWidth() > 10f)
                    // ⚠️⚠️ And that the whole box can be hit. The plot is a full-width row UNDER
                    // its label for a reason: in the inline slot beside it, the row's 14x14 help
                    // icon was laid out on top of the box's top-right, so the hit test found the
                    // icon there and a gesture aimed into it fell through to the canvas behind.
                    .check("every corner of the box belongs to the plot", ctx -> {
                        var mui = ctx.requireUI();
                        var p = plot(ctx);
                        for (float x : new float[]{0.03f, 0.5f, 0.97f}) {
                            for (float y : new float[]{0.97f, 0.5f, 0.03f}) {
                                var probe = p.screenFor(x, y);
                                if (mui.hitTestAtScreen(probe.x, probe.y) != p) {
                                    ctx.log("something else owns " + x + "," + y);
                                    return false;
                                }
                            }
                        }
                        return true;
                    })
                    .screenshot("26_sm_transition_custom_curve");

            // and now what the two-handle version could not do at all: a key of one's own
            EsUiTest.doubleClick(g, "double-click a new key into the middle",
                    ctx -> point(ctx, plot(ctx).screenFor(0.5f, 0.85f)));
            g.settleMs(300).check("the IR has three keys, the new one where it was put", ctx -> {
                BlendCurve curve = curveOf(transitionWire(ctx, AlphaBlendOption.CUSTOM));
                ctx.log("curve = " + curve);
                return curve.keyCount() == 3 && Math.abs(curve.keyTime(1) - 0.5f) < 0.1f
                        && Math.abs(curve.keyValue(1) - 0.85f) < 0.1f;
            });

            EsUiTest.drag(g, "drag that key somewhere else",
                    ctx -> point(ctx, plot(ctx).keyScreen(1)),
                    ctx -> point(ctx, plot(ctx).screenFor(DRAGGED_X, DRAGGED_Y)));
            g.check("the dragged key landed in the IR", ctx -> {
                BlendCurve curve = curveOf(transitionWire(ctx, AlphaBlendOption.CUSTOM));
                ctx.log("curve = " + curve);
                // the gesture ends a pixel off its target on purpose (see EsUiTest.drag), so this
                // is "the key went where it was pulled", not an exact coordinate
                return curve.keyCount() == 3
                        && Math.abs(curve.keyTime(1) - DRAGGED_X) < 0.1f
                        && Math.abs(curve.keyValue(1) - DRAGGED_Y) < 0.1f;
            }).check("and the ends stayed pinned where they were", ctx -> {
                BlendCurve curve = curveOf(transitionWire(ctx, AlphaBlendOption.CUSTOM));
                return curve.keyTime(0) == 0f && curve.keyValue(0) == 0f
                        && curve.keyTime(2) == 1f && curve.keyValue(2) == 1f;
            }).screenshot("27_sm_transition_curve_dragged");

            g.settleMs(300).step("switch the curve to Cubic", ctx -> {
                @SuppressWarnings("unchecked")
                Selector<Interpolation> selector = ctx.el("#es_transition_curve_interp")
                        .as(Selector.class);
                selector.setSelected(Interpolation.CUBIC);
            }).check("the IR carries the mode with the keys", ctx ->
                    curveOf(transitionWire(ctx, AlphaBlendOption.CUSTOM)).interp()
                            == Interpolation.CUBIC);

            EsUiTest.rightClickPoint(g, "right-click that key",
                    ctx -> point(ctx, plot(ctx).keyScreen(1)));
            g.settleMs(300).check("it is gone, and the two ends are not deletable", ctx -> {
                BlendCurve curve = curveOf(transitionWire(ctx, AlphaBlendOption.CUSTOM));
                ctx.log("curve = " + curve);
                return curve.keyCount() == 2;
            });

            // ⚠️ Opened through the widget, not clicked: a collapsed group's rows are not laid out,
            // so no query matches them — and by this point the header of a group further down is
            // itself below the fold, where a click lands on the canvas behind and clears the
            // selection. The gesture that opens a group is covered by the Blend Curve one above.
            g.settleMs(300).step("open the Rules group", ctx -> ctx
                            .el("#es_transition_rules_group").as(ConfiguratorGroup.class)
                            .setCollapse(false))
                    .step("type a re-entry delay", ctx -> ctx
                            .el("#es_transition_min_time_before_reentry").as(TextField.class)
                            .setText("0.75", true))
                    .check("the delay reached the IR", ctx -> {
                        IRWire wire = transitionWire(ctx, AlphaBlendOption.CUSTOM);
                        ctx.require("the Custom wire is still there", wire != null);
                        return Math.abs(wire.floatAttr("minTimeBeforeReentry", -1f) - 0.75f) < 1e-3f;
                    });

            // ⚠️ Flipped through the widget rather than clicked, for the same reason as the row
            // above: inside a group that had to be opened by API, so its rows have no dependable
            // place on screen to aim at.
            g.check("nothing is switched off yet", ctx -> {
                // ⚠️ The dim fill is not unique on the canvas — a state box is grey too — so the
                // pixel half of this is a BEFORE and AFTER, not an absolute count.
                ctx.put(GREY_BEFORE, greyMarkerPixels(ctx));
                ctx.log("grey pixels before = " + ctx.get(GREY_BEFORE, 0));
                return canvas(ctx) != null && canvas(ctx).disabledTransitionCount() == 0;
            });
            g.settleMs(300).step("flip the Disabled toggle", ctx -> ctx
                            .el("#es_transition_disabled").as(Toggle.class).setOn(true, true))
                    // ⚠️ Both halves: the canvas's own count, and PIXELS. The count alone would
                    // pass with a canvas that knows which transition is off and draws it exactly
                    // as before, which is the whole thing the switch needed to say on the graph.
                    .check("the canvas counts one switched off", ctx ->
                            canvas(ctx) != null && canvas(ctx).disabledTransitionCount() == 1)
                    .settleMs(200)
                    .check("and one marker is actually drawn grey", ctx -> {
                        int before = ctx.get(GREY_BEFORE, 0);
                        int grey = greyMarkerPixels(ctx);
                        ctx.log("grey marker pixels " + before + " -> " + grey);
                        // a marker is a chip of about 14 units across, so its fill is worth a few
                        // hundred pixels at this window size; 50 is well clear of dithering
                        return grey > before + 50;
                    })
                    .check("the IR marks the wire disabled", ctx -> {
                        IRWire wire = transitionWire(ctx, AlphaBlendOption.CUSTOM);
                        ctx.require("the Custom wire is still there", wire != null);
                        return wire.boolAttr("disabled", false);
                    })
                    .check("and the graph still compiles with one way out switched off", ctx -> {
                        // that the disabled wire is then not baked, and never fires, is asserted on
                        // the posed skeleton in TransitionSettingsTest — here the question is only
                        // whether the toggle reached the compiler's input at all
                        ABPEditorView view = EsUiTest.blueprintView(ctx);
                        ctx.require("a blueprint is open", view != null);
                        var compiled = AnimGraphCompiler.compile(
                                AnimGraphFrontend.translate(view.blueprint()));
                        ctx.log("report = " + compiled.report().messages());
                        return compiled.success();
                    })
                    .screenshot("28_sm_transition_disabled");

            // the three notify names (Unreal's TransitionStart / TransitionEnd / TransitionInterrupt).
            // What Start and End then do is asserted end to end in AnimNotifyGameTest, which has a
            // real notify registry and a real Event Graph, and when Interrupt fires in
            // TransitionSettingsTest; here the question is again only whether the rows write them down.
            g.settleMs(300).step("type the three notify names", ctx -> {
                ctx.el("#es_transition_notifies_group").as(ConfiguratorGroup.class)
                        .setCollapse(false);
                ctx.el("#es_transition_start_notify").as(TextField.class).setText("Departed", true);
                ctx.el("#es_transition_end_notify").as(TextField.class).setText("Arrived", true);
                ctx.el("#es_transition_interrupt_notify").as(TextField.class).setText("CutShort", true);
            }).check("all three names reached the IR, each under its own key", ctx -> {
                IRWire wire = transitionWire(ctx, AlphaBlendOption.CUSTOM);
                ctx.require("the Custom wire is still there", wire != null);
                ctx.log("start = '" + wire.stringAttr("startNotify", "") + "', end = '"
                        + wire.stringAttr("endNotify", "") + "', interrupt = '"
                        + wire.stringAttr("interruptNotify", "") + "'");
                return "Departed".equals(wire.stringAttr("startNotify", ""))
                        && "Arrived".equals(wire.stringAttr("endNotify", ""))
                        && "CutShort".equals(wire.stringAttr("interruptNotify", ""));
            }).screenshot("29_sm_transition_notifies");
        });

        s.group("selecting a state reaches the same pane", g -> g
                .settleMs(600).step("select a state", ctx -> {
                    ABPEditorView view = EsUiTest.blueprintView(ctx);
                    StateMachineCanvas canvas = canvas(ctx);
                    ctx.require("there is a state machine canvas", view != null && canvas != null);
                    for (var node : view.graphEditor().getCurrentView().getGraph()
                            .graphModel.getNodeModels()) {
                        if (node instanceof StateNodeModel state) {
                            canvas.selectState(state);
                            return;
                        }
                    }
                    throw new IllegalStateException("no state to select");
                })
                .check("the graph inspector filled", StateMachineScenario::graphInspectorHasContent)
                .screenshot("23_sm_state_selected"));

        s.group("the drawn frame is the transition-drag zone", g -> {
            EsUiTest.hoverPoint(g, "hover the state's frame band",
                    ctx -> point(ctx, canvas(ctx).frameZonePoint()));
            g.check("the frame band reports the ring zone", ctx -> {
                var box = canvas(ctx) == null ? null : canvas(ctx).firstStateBox();
                return box != null && box.isRingHover();
            }).screenshot("24_sm_frame_zone");
        });

        s.group("the body is not", g -> {
            EsUiTest.hoverPoint(g, "hover the state's body",
                    ctx -> point(ctx, canvas(ctx).bodyZonePoint()));
            g.check("the body does not report the ring zone", ctx -> {
                var box = canvas(ctx) == null ? null : canvas(ctx).firstStateBox();
                return box != null && !box.isRingHover();
            }).screenshot("25_sm_body_zone");
        });

        s.group("clicking empty canvas drops both the selection and the panel", g -> {
            EsUiTest.clickPoint(g, "empty canvas", ctx -> {
                StateMachineCanvas canvas = canvas(ctx);
                ctx.require("there is a state machine canvas", canvas != null);
                return new float[]{canvas.getPositionX() + 20,
                        canvas.getPositionY() + canvas.getSizeHeight() - 20};
            });
            g.check("the selection cleared", ctx -> canvas(ctx) != null && !canvas(ctx).hasSelection())
                    .check("and the graph inspector emptied with it",
                            ctx -> !graphInspectorHasContent(ctx));
        });

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
    }

    private static float[] point(TestContext ctx, @Nullable Vector2f at) {
        ctx.require("the state box has that zone on screen", at != null);
        return new float[]{at.x, at.y};
    }

    /** Where the added key is dragged to, in curve units. */
    private static final float DRAGGED_X = 0.35f;
    private static final float DRAGGED_Y = 0.25f;

    /** How much of the canvas is the fill a switched-off transition's marker is drawn in. */
    private static int greyMarkerPixels(TestContext ctx) {
        StateMachineCanvas canvas = canvas(ctx);
        return canvas == null ? 0
                : EsUiTest.countPixels(canvas, StateMachineCanvas.DISABLED_FILL, 6);
    }

    private static final String GREY_BEFORE = "greyMarkerPixelsBefore";

    private static BlendCurveConfigurator.Plot plot(TestContext ctx) {
        return ctx.el("#es_transition_blend_curve").as(BlendCurveConfigurator.Plot.class);
    }

    /** Every transition of the translated blueprint — the entry wire, which has no rule, aside. */
    private static List<IRWire> transitionWires(TestContext ctx) {
        ABPEditorView view = EsUiTest.blueprintView(ctx);
        if (view == null) {
            return List.of();
        }
        List<IRWire> wires = new java.util.ArrayList<>();
        for (IRGraph nested : AnimGraphFrontend.translate(view.blueprint()).nested().values()) {
            if (!IRGraph.STATE_MACHINE.equals(nested.graphType())) {
                continue;
            }
            for (IRWire wire : nested.wires()) {
                if (wire.nestedKey() != null) {
                    wires.add(wire);
                }
            }
        }
        return wires;
    }

    /**
     * The one transition whose blend mode is {@code mode}, or null when no wire — or more than one
     * — has it. That uniqueness is what identifies the transition being edited: the fixture has
     * three, and the other two still carry the default.
     */
    @Nullable
    private static IRWire transitionWire(TestContext ctx, AlphaBlendOption mode) {
        IRWire found = null;
        for (IRWire wire : transitionWires(ctx)) {
            if (mode.name().equals(wire.stringAttr("blendMode", ""))) {
                if (found != null) {
                    return null;
                }
                found = wire;
            }
        }
        return found;
    }

    private static BlendCurve curveOf(@Nullable IRWire wire) {
        return wire == null ? BlendCurve.LINEAR
                : BlendCurve.parse(wire.stringAttr("curve", ""), BlendCurve.LINEAR);
    }

    @Nullable
    private static StateMachineCanvas canvas(TestContext ctx) {
        ABPEditorView view = EsUiTest.blueprintView(ctx);
        return view != null && view.graphEditor().getCurrentView() instanceof ESAnimGraphView graphView
                ? graphView.stateMachineCanvas() : null;
    }

    private static List<Vector2f> markers(TestContext ctx) {
        StateMachineCanvas canvas = canvas(ctx);
        return canvas == null ? List.of() : canvas.markerScreenPositions();
    }

    /** The graph view's own inspector panel — where state and transition properties land. */
    private static boolean graphInspectorHasContent(TestContext ctx) {
        ABPEditorView view = EsUiTest.blueprintView(ctx);
        var graphView = view == null ? null : view.graphEditor().getCurrentView();
        return graphView != null && graphView.inspector.getInspectedConfigurable() != null;
    }
}
