package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRWire;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.curve.CurvePresets;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveCodec;
import com.lowdragmc.entitystudio.core.curve.RichCurveKey;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphFrontend;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimStateMachineGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.ESAnimGraphView;
import com.lowdragmc.entitystudio.gui.editor.animgraph.StateMachineCanvas;
import com.lowdragmc.entitystudio.gui.editor.animgraph.StateMachineNodeModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.StateNodeModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.ABPEditorView;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.configurator.BlendOptionSelector;
import com.lowdragmc.entitystudio.gui.editor.curve.CurveFieldConfigurator;
import com.lowdragmc.entitystudio.gui.editor.curve.InlineCurveEditor;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.editor.ui.ViewContainer;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Selector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.GraphLogger;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphPanel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.SpawnFlags;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.lwjgl.glfw.GLFW;

/**
 * The state machine canvas: framing on open, transition markers, and the two interaction zones of a
 * state box.
 *
 * <p>Zones are the interesting part. The drawn frame band pulls a transition and the body moves the
 * state, and the only way to tell them apart is to hover each and ask the box which one it thinks it
 * is under — a distinction that is invisible to every other kind of test and immediately obvious to
 * a user who tries to drag a state and gets a wire instead.
 */
@LDLRegisterClient(
        name = "es_state_machine",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class StateMachineScenario implements UIScenario {

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "abp", "state_machine").guiScale(2).settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.settleMs(1000)
                .step("create and open a state machine", EsFixtures::createAndOpenStateMachine)
                .waitUntil("the blueprint editor is open", ctx -> EsUiTest.blueprintView(ctx) != null);
        EsUiTest.collapseScene(s, EsUiTest::blueprintView);
        s.screenshot("20_sm_main_graph");
        s.check("the graph's preview panel starts folded, its inspector open", ctx -> {
            ABPEditorView view = EsUiTest.blueprintView(ctx);
            var graphView = view == null ? null : view.graphEditor().getCurrentView();
            ctx.require("a graph view", graphView != null);
            Boolean previewFolded = null, inspectorFolded = null;
            for (var child : graphView.getPanelLayer().getChildren()) {
                if (child instanceof GraphPanel panel) {
                    if (panel.getSelectedTool() == graphView.preview) {
                        previewFolded = panel.collapseToggle.isOn();
                    } else if (panel.getSelectedTool() == graphView.inspector) {
                        inspectorFolded = panel.collapseToggle.isOn();
                    }
                }
            }
            ctx.log("preview folded " + previewFolded + ", inspector folded " + inspectorFolded);
            return Boolean.TRUE.equals(previewFolded) && Boolean.FALSE.equals(inspectorFolded);
        });

        // The editor's own navigation API rather than a synthetic double click on the node: what
        // this scenario looks at is how the canvas RENDERS, and the dive gesture itself is already
        // covered by the GameTests.
        s.settleMs(800)
                .step("dive into the state machine", ctx -> {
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
                })
                .waitUntil("the state machine canvas is up", ctx -> canvas(ctx) != null)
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
                return new float[] {markers.getFirst().x, markers.getFirst().y};
            });
            g.check(
                            "the transition is selected",
                            ctx -> canvas(ctx) != null && canvas(ctx).hasSelection())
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
            g.check("every wire starts on the default blend mode and no curve", ctx -> {
                List<IRWire> wires = transitionWires(ctx);
                ctx.require("the fixture's three transitions are in the IR", wires.size() == 3);
                for (IRWire wire : wires) {
                    ctx.log("blendMode = " + wire.stringAttr("blendMode", "") + ", curve = " + curveOf(wire));
                    if (!AlphaBlendOption.DEFAULT.name().equals(wire.stringAttr("blendMode", ""))
                            || !curveOf(wire).isEmpty()) {
                        return false;
                    }
                }
                return true;
            });
            // ⚠️ The curve row belongs to Custom and to nothing else: a curve editor sitting under
            // HermiteCubic edits something nothing reads. The row is a
            // ConfiguratorSelectorConfigurator, so this is the half that says the swap happens.
            g.check("a built-in mode offers no curve row at all", ctx -> ctx.count("#es_transition_blend_curve") == 0);

            g.settleMs(400)
                    .step("pick the Custom blend mode", ctx -> {
                        @SuppressWarnings("unchecked")
                        Selector<AlphaBlendOption> selector =
                                ctx.el("#es_transition_blend_mode").as(Selector.class);
                        // ⚠️ setSelected, not setValue: setValue moves the widget and never runs the
                        // row's writer, which is how a "green" row can write nothing at all
                        selector.setSelected(AlphaBlendOption.CUSTOM);
                    })
                    .check("the IR says Custom", ctx -> transitionWire(ctx, AlphaBlendOption.CUSTOM) != null)
                    .check("and the curve row arrived with it", ctx -> ctx.count("#es_transition_blend_curve") == 1)
                    // picking the mode writes the mode alone — one undo step, nothing left behind under
                    // another mode; the curve of no keys plays linear and is shown as that line (the
                    // first edit below carries the line's two keys into the IR)
                    .check("the curve still has no keys", ctx -> drawn(ctx).isEmpty())
                    // ⚠️ The wait is load-bearing, not politeness: the plot had no laid-out size a
                    // moment ago, and the gestures below aim at points computed from its content
                    // box. Without it the aim reads a stale box, the press lands on the canvas
                    // behind, and a drag's move steps PAN THE GRAPH — which also drops the
                    // selection, so every step after it fails for a reason of its own. Framed on
                    // the line, not on no keys (time to 2.1), so a point aimed at is the one hit.
                    .waitUntil(
                            "the plot is laid out on screen and framed on the line",
                            ctx -> plot(ctx).isVisible()
                                    && plot(ctx).getContentWidth() > 10f
                                    && plot(ctx).viewMaxInput() < 2f)
                    // ⚠️⚠️ And that the whole box is in the panel and can be hit. The Inspector here is
                    // narrower than Unreal's 200-wide plot: a plot that wide ran past the panel's edge,
                    // its right end — the line's last key — clipped away, and a plot as tall as Unreal's
                    // put its bottom below the fold. (Before that, the old plot shared its line with the
                    // row's help icon, which took the hits on its top right.)
                    .check("every corner of the plot is in the panel and belongs to the plot", ctx -> {
                        var mui = ctx.requireUI();
                        InlineCurveEditor p = plot(ctx);
                        for (float fx : new float[] {0.03f, 0.5f, 0.97f}) {
                            for (float fy : new float[] {0.97f, 0.5f, 0.03f}) {
                                float x = p.getContentX() + fx * p.getContentWidth();
                                float y = p.getContentY() + fy * p.getContentHeight();
                                if (fx < 0.5f && fy < 0.5f) {
                                    continue; // the zoom buttons' corner
                                }
                                // the plot, or a key of it there — the line's ends sit in two of the corners — but
                                // not one of the plot's buttons or fields drawn over it
                                var hit = mui.hitTestAtScreen(x, y);
                                boolean control = hit instanceof Button
                                        || hit instanceof TextField
                                        || (hit != null && hit.getParent() instanceof TextField);
                                if (hit != p && (!p.isAncestorOf(hit) || control)) {
                                    ctx.log("something else owns " + fx + "," + fy);
                                    return false;
                                }
                            }
                        }
                        return true;
                    })
                    .screenshot("26_sm_transition_custom_curve");

            // a key of one's own: Shift+click away from the line adds one where the mouse is
            g.keyDown(GLFW.GLFW_KEY_LEFT_SHIFT);
            EsUiTest.clickPoint(
                    g,
                    "Shift+click a new key into the middle",
                    ctx -> point(ctx, plot(ctx).screenFor(0.5f, 0.85f)));
            g.keyUp(GLFW.GLFW_KEY_LEFT_SHIFT);
            g.waitUntil(
                            "the IR has three keys, the new one where it was put",
                            ctx -> drawn(ctx).numKeys() == 3 && near(drawn(ctx).key(1), 0.5f, 0.85f))
                    .check(
                            "between the two of the line it was shown as",
                            ctx -> drawn(ctx).key(0).time == 0f
                                    && drawn(ctx).key(0).value == 0f
                                    && drawn(ctx).key(2).time == 1f
                                    && drawn(ctx).key(2).value == 1f)
                    // the key selected, its Time and Value fields take it — below the plot, covering none of it,
                    // the Value under the Time when the two do not fit on one line
                    .waitUntil(
                            "the key's fields take it",
                            ctx -> ctx.el("#es_curve_value").element().isActive()
                                    && ctx.el("#es_curve_value").element().getSizeWidth() > 0)
                    .check("both below the plot, as wide as it at most, and theirs to click", ctx -> {
                        var mui = ctx.requireUI();
                        InlineCurveEditor p = plot(ctx);
                        float plotBottom = p.getPositionY() + p.getSizeHeight();
                        for (String id : new String[] {"#es_curve_time", "#es_curve_value"}) {
                            var field = ctx.el(id).element();
                            float right = field.getPositionX() + field.getSizeWidth();
                            float centerX = field.getPositionX() + field.getSizeWidth() / 2;
                            float centerY = field.getPositionY() + field.getSizeHeight() / 2;
                            var hit = mui.hitTestAtScreen(centerX, centerY);
                            ctx.log(id + " at " + field.getPositionY() + " ends at " + right + "; the plot's bottom "
                                    + plotBottom + ", right " + (p.getPositionX() + p.getSizeWidth()));
                            if (field.getPositionY() < plotBottom
                                    || right > p.getPositionX() + p.getSizeWidth()
                                    || hit == null
                                    || (hit != field && !field.isAncestorOf(hit))) {
                                return false;
                            }
                        }
                        return true;
                    });

            EsUiTest.drag(
                    g,
                    "drag that key somewhere else",
                    ctx -> point(
                            ctx,
                            plot(ctx)
                                    .screenFor(
                                            drawn(ctx).key(1).time, drawn(ctx).key(1).value)),
                    ctx -> point(ctx, plot(ctx).screenFor(DRAGGED_X, DRAGGED_Y)));
            // the gesture ends a pixel off its target on purpose (see EsUiTest.drag), so this is
            // "the key went where it was pulled", not an exact coordinate
            g.waitUntil(
                            "the dragged key landed in the IR",
                            ctx -> drawn(ctx).numKeys() == 3 && near(drawn(ctx).key(1), DRAGGED_X, DRAGGED_Y))
                    .check(
                            "and the ends stayed where they were",
                            ctx -> near(drawn(ctx).key(0), 0f, 0f)
                                    && near(drawn(ctx).key(2), 1f, 1f))
                    .screenshot("27_sm_transition_curve_dragged");

            // the closed row draws the shape that plays — under the line where the key was pulled
            // down, so not the straight line it started as
            g.check("the closed row's thumbnail draws the curve", ctx -> {
                BlendOptionSelector.Swatch swatch = swatch(ctx);
                float expected = AlphaBlendOption.CUSTOM.apply(DRAGGED_X, drawn(ctx));
                ctx.log("drawn at " + DRAGGED_X + " = " + (swatch == null ? "none" : swatch.valueAt(DRAGGED_X))
                        + ", plays " + expected);
                return swatch != null
                        && Math.abs(swatch.valueAt(DRAGGED_X) - expected) < 1e-4f
                        && expected < DRAGGED_X - 0.05f;
            });

            // the library's presets copy in over the curve, as in every curve row
            EsUiTest.clickPoint(g, "Load", ctx -> {
                var bounds = field(ctx).loadButton;
                return new float[] {
                    bounds.getPositionX() + bounds.getSizeWidth() / 2,
                    bounds.getPositionY() + bounds.getSizeHeight() / 2
                };
            });
            g.waitUntil("the library's menu", ctx -> ctx.exists("#es_curve_field_menu"));
            EsUiTest.hoverMenuBranch(
                    g,
                    "open Presets",
                    Component.translatable("es.curve.presets").getString());
            EsUiTest.clickMenuLeaf(g, "Ease Out", "Ease Out");
            g.waitUntil("the IR carries Ease Out's curve", ctx -> drawn(ctx)
                    .equals(CurvePresets.ALL.stream()
                            .filter(p -> p.name().equals("Ease Out"))
                            .findFirst()
                            .orElseThrow()
                            .curve()
                            .get()));

            // ⚠️ Opened through the widget, not clicked: a collapsed group's rows are not laid out,
            // so no query matches them — and by this point the header of a group further down is
            // itself below the fold, where a click lands on the canvas behind and clears the
            // selection.
            g.settleMs(300)
                    .step("open the Rules group", ctx -> ctx.el("#es_transition_rules_group")
                            .as(ConfiguratorGroup.class)
                            .setCollapse(false))
                    .step("type a re-entry delay", ctx -> ctx.el("#es_transition_min_time_before_reentry")
                            .as(TextField.class)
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
            g.settleMs(300)
                    .step("flip the Disabled toggle", ctx -> ctx.el("#es_transition_disabled")
                            .as(Toggle.class)
                            .setOn(true, true))
                    // ⚠️ Both halves: the canvas's own count, and PIXELS. The count alone would
                    // pass with a canvas that knows which transition is off and draws it exactly
                    // as before, which is the whole thing the switch needed to say on the graph.
                    .check(
                            "the canvas counts one switched off",
                            ctx -> canvas(ctx) != null && canvas(ctx).disabledTransitionCount() == 1)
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
                        var compiled = AnimGraphCompiler.compile(AnimGraphFrontend.translate(view.blueprint()));
                        ctx.log("report = " + compiled.report().messages());
                        return compiled.success();
                    })
                    .screenshot("28_sm_transition_disabled");

            // the three notify names (Unreal's TransitionStart / TransitionEnd / TransitionInterrupt).
            // What Start and End then do is asserted end to end in AnimNotifyGameTest, which has a
            // real notify registry and a real Event Graph, and when Interrupt fires in
            // TransitionSettingsTest; here the question is again only whether the rows write them down.
            g.settleMs(300)
                    .step("type the three notify names", ctx -> {
                        ctx.el("#es_transition_notifies_group")
                                .as(ConfiguratorGroup.class)
                                .setCollapse(false);
                        ctx.el("#es_transition_start_notify")
                                .as(TextField.class)
                                .setText("Departed", true);
                        ctx.el("#es_transition_end_notify").as(TextField.class).setText("Arrived", true);
                        ctx.el("#es_transition_interrupt_notify")
                                .as(TextField.class)
                                .setText("CutShort", true);
                    })
                    .check("all three names reached the IR, each under its own key", ctx -> {
                        IRWire wire = transitionWire(ctx, AlphaBlendOption.CUSTOM);
                        ctx.require("the Custom wire is still there", wire != null);
                        ctx.log("start = '" + wire.stringAttr("startNotify", "") + "', end = '"
                                + wire.stringAttr("endNotify", "") + "', interrupt = '"
                                + wire.stringAttr("interruptNotify", "") + "'");
                        return "Departed".equals(wire.stringAttr("startNotify", ""))
                                && "Arrived".equals(wire.stringAttr("endNotify", ""))
                                && "CutShort".equals(wire.stringAttr("interruptNotify", ""));
                    })
                    .screenshot("29_sm_transition_notifies");
        });

        s.group("selecting a state reaches the same pane", g -> g.settleMs(600)
                .step("select a state", ctx -> {
                    ABPEditorView view = EsUiTest.blueprintView(ctx);
                    StateMachineCanvas canvas = canvas(ctx);
                    ctx.require("there is a state machine canvas", view != null && canvas != null);
                    for (var node : view.graphEditor()
                            .getCurrentView()
                            .getGraph()
                            .graphModel
                            .getNodeModels()) {
                        if (node instanceof StateNodeModel state) {
                            canvas.selectState(state);
                            return;
                        }
                    }
                    throw new IllegalStateException("no state to select");
                })
                .check("the graph inspector filled", StateMachineScenario::graphInspectorHasContent)
                .screenshot("23_sm_state_selected")
                // Unreal's state node Events (StateEntered / StateLeft / StateFullyBlended); when they fire is
                // AnimNotifyGameTest's — here only whether the rows write them down
                .settleMs(300)
                .step("type the state's three notify names", ctx -> {
                    ctx.el("#es_state_notifies_group")
                            .as(ConfiguratorGroup.class)
                            .setCollapse(false);
                    ctx.el("#es_state_entered_notify").as(TextField.class).setText("In", true);
                    ctx.el("#es_state_left_notify").as(TextField.class).setText("Out", true);
                    ctx.el("#es_state_fully_blended_notify").as(TextField.class).setText("Full", true);
                })
                .check("all three reached the state in the IR, each under its own key", ctx -> {
                    ABPEditorView view = EsUiTest.blueprintView(ctx);
                    ctx.require("a blueprint is open", view != null);
                    for (IRGraph nested : AnimGraphFrontend.translate(view.blueprint())
                            .nested()
                            .values()) {
                        for (var node : nested.nodes()) {
                            if ("sm.state".equals(node.typeId())
                                    && !node.stringOption("enteredNotify", "").isEmpty()) {
                                ctx.log(node.stringOption("name", "") + ": " + node.options());
                                return "In".equals(node.stringOption("enteredNotify", ""))
                                        && "Out".equals(node.stringOption("leftNotify", ""))
                                        && "Full".equals(node.stringOption("fullyBlendedNotify", ""));
                            }
                        }
                    }
                    return false;
                })
                .screenshot("23b_sm_state_notifies"));

        // the inspector's Color is drawn; there is no Min Width, as every state is drawn at one size
        s.group("a state's Color fills its box", g -> g.step("colour a state magenta", ctx -> {
                    StateNodeModel state = firstState(ctx);
                    ctx.require("states are not resizable", !state.isResizable());
                    ctx.require(
                            "no magenta before",
                            EsUiTest.countPixels(canvas(ctx).boxFor(state), 0xFFFF00FF, 8) == 0);
                    state.setColor(0xFFFF00FF);
                })
                .timeoutMs(3_000)
                .waitUntil(
                        "its box drawn magenta",
                        ctx -> EsUiTest.countPixels(canvas(ctx).boxFor(firstState(ctx)), 0xFFFF00FF, 8) > 50)
                .step("its colour back", ctx -> firstState(ctx).resetColor()));

        // Add State is one step of the graph's history, the state's own body graph with it
        s.group("Add State is undone by one undo", g -> g.step("add a state", ctx -> {
                    ctx.put(STATES, states(ctx));
                    ((ESAnimGraphView) EsUiTest.blueprintView(ctx).graphEditor().getCurrentView())
                            .addStateAt(new Vector2f(400, 300));
                })
                .check("one more state", ctx -> states(ctx) == ctx.<Integer>get(STATES) + 1)
                .step("undo", ctx -> EsUiTest.blueprintView(ctx)
                        .graphEditor()
                        .getCurrentView()
                        .getHistoryStack()
                        .undo())
                .check("the state gone again", ctx -> states(ctx) == ctx.<Integer>get(STATES)));

        s.group("the drawn frame is the transition-drag zone", g -> {
            EsUiTest.hoverPoint(
                    g,
                    "hover the state's frame band",
                    ctx -> point(ctx, canvas(ctx).frameZonePoint()));
            g.check("the frame band reports the ring zone", ctx -> {
                        var box = canvas(ctx) == null ? null : canvas(ctx).firstStateBox();
                        return box != null && box.isRingHover();
                    })
                    .screenshot("24_sm_frame_zone");
        });

        s.group("the body is not", g -> {
            EsUiTest.hoverPoint(
                    g, "hover the state's body", ctx -> point(ctx, canvas(ctx).bodyZonePoint()));
            g.check("the body does not report the ring zone", ctx -> {
                        var box = canvas(ctx) == null ? null : canvas(ctx).firstStateBox();
                        return box != null && !box.isRingHover();
                    })
                    .screenshot("25_sm_body_zone");
        });

        s.group("clicking empty canvas drops both the selection and the panel", g -> {
            EsUiTest.clickPoint(g, "empty canvas", ctx -> {
                StateMachineCanvas canvas = canvas(ctx);
                ctx.require("there is a state machine canvas", canvas != null);
                return new float[] {canvas.getPositionX() + 20, canvas.getPositionY() + canvas.getSizeHeight() - 20};
            });
            g.check(
                            "the selection cleared",
                            ctx -> canvas(ctx) != null && !canvas(ctx).hasSelection())
                    .check("and the graph inspector emptied with it", ctx -> !graphInspectorHasContent(ctx));
        });

        // framing on open zooms out as far as the machine needs, past where the boxes' text gets small
        s.group("a state machine wider than the canvas is framed whole", g -> g.step(
                        "a state far to the right, and the machine opened again", ctx -> {
                            var editor = EsUiTest.blueprintView(ctx).graphEditor();
                            ((ESAnimGraphView) editor.getCurrentView()).addStateAt(new Vector2f(2400, 0));
                            editor.popToLevel(0);
                            for (var node : editor.getCurrentView()
                                    .getGraph()
                                    .graphModel
                                    .getNodeModels()) {
                                if (node instanceof StateMachineNodeModel machine) {
                                    editor.enterSubgraph(machine);
                                    return;
                                }
                            }
                            throw new IllegalStateException("no state machine node found");
                        })
                .waitUntil("the state machine canvas is up", ctx -> canvas(ctx) != null)
                .waitUntil("⭐ every box on screen", ctx -> {
                    StateMachineCanvas canvas = canvas(ctx);
                    List<float[]> boxes = canvas.boxScreenBounds();
                    float left = canvas.getContentX(), top = canvas.getContentY();
                    float right = left + canvas.getContentWidth(), bottom = top + canvas.getContentHeight();
                    return boxes.size() > states(ctx)
                            && boxes.stream()
                                    .allMatch(b -> b[0] >= left && b[1] >= top && b[2] <= right && b[3] <= bottom);
                })
                .check("framed further out than 0.8, where framing used to stop", ctx -> {
                    ctx.log("frame scale " + canvas(ctx).getScale());
                    return canvas(ctx).getScale() < 0.8f;
                })
                .screenshot("26_sm_framed_wide"));

        // the main graph's diagnostics after an edit inside a state machine: back up, they are read again
        s.group("back out of a state machine, the main graph's diagnostics are current", g -> g.step(
                        "back to the main graph, and an empty state machine put in it", ctx -> {
                            var editor = EsUiTest.blueprintView(ctx).graphEditor();
                            editor.popToLevel(0);
                            var model = editor.getCurrentView().getGraph().graphModel;
                            AnimStateMachineGraph inner = new AnimStateMachineGraph(true);
                            model.addLocalSubgraph(inner.graphModel);
                            var node = model.createNodeWithType(
                                    StateMachineNodeModel.class,
                                    "Empty",
                                    new Vector2f(0, 300),
                                    null,
                                    n -> n.setLocalSubgraph(inner.graphModel),
                                    SpawnFlags.DEFAULT);
                            node.defineNode();
                            ctx.put(EMPTY_MACHINE, node);
                            // in place of the machine feeding Output Pose: a node nothing reaches is not compiled
                            for (var other : model.getNodeModels()) {
                                if (other instanceof ICustomNodeModel custom
                                        && custom.getNode() instanceof OutputPoseEditorNode
                                        && other instanceof NodeModel output) {
                                    for (var port : output.getInputsByDisplayOrder()) {
                                        if (port.getPortId().equals("result")) {
                                            model.deleteWires(List.copyOf(port.getConnectedWires()));
                                            for (var from : node.getOutputsByDisplayOrder()) {
                                                if (from.getPortId().equals("pose")) {
                                                    model.createWire(port, from);
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            editor.getCurrentView().refreshGraphLogger();
                        })
                .check("the main graph says it has no states", ctx -> saysNoStates(ctx))
                .step("dive in and add a state", ctx -> {
                    var editor = EsUiTest.blueprintView(ctx).graphEditor();
                    editor.enterSubgraph(ctx.<StateMachineNodeModel>get(EMPTY_MACHINE));
                    ((ESAnimGraphView) editor.getCurrentView()).addStateAt(new Vector2f(0, 0));
                })
                .step(
                        "back up",
                        ctx -> EsUiTest.blueprintView(ctx).graphEditor().popToLevel(0))
                .check("⭐ and the main graph no longer says so", ctx -> !saysNoStates(ctx)));

        // Ctrl+S after working in the blueprint, from the shared Inspector, saves the blueprint and not the prefab
        s.group("Ctrl+S from the shared Inspector saves the blueprint worked in", g -> {
            EsUiTest.clickPoint(g, "work in the blueprint's canvas", ctx -> {
                UIElement graph = EsUiTest.blueprintView(ctx).graphEditor().getCurrentView();
                return new float[] {graph.getPositionX() + 30, graph.getPositionY() + graph.getSizeHeight() - 30};
            });
            g.step(
                            "an unsaved edit",
                            ctx -> EsUiTest.blueprintView(ctx).graphEditor().markAsDirty())
                    .check(
                            "unsaved",
                            ctx -> EsUiTest.blueprintView(ctx).graphEditor().isDirty());
            EsUiTest.clickPoint(g, "click in the shared Inspector", ctx -> {
                UIElement inspector = EsUiTest.editor(ctx).inspectorView;
                ctx.require("the shared Inspector is on screen", inspector.isDisplayed());
                return new float[] {
                    inspector.getPositionX() + inspector.getSizeWidth() / 2,
                    inspector.getPositionY() + inspector.getSizeHeight() / 2
                };
            });
            g.key(GLFW.GLFW_KEY_S, Keys.MOD_CONTROL)
                    .timeoutMs(3_000)
                    .waitUntil(
                            "⭐ the blueprint saved",
                            ctx -> !EsUiTest.blueprintView(ctx).graphEditor().isDirty());
        });

        // a click on what cannot take the focus (a toggle, a button, a gap) leaves it on the pane around the document
        s.group("Ctrl+S with the focus on the blueprint's pane saves the blueprint", g -> {
            EsUiTest.clickPoint(g, "work in the blueprint's canvas", ctx -> {
                UIElement graph = EsUiTest.blueprintView(ctx).graphEditor().getCurrentView();
                return new float[] {graph.getPositionX() + 30, graph.getPositionY() + graph.getSizeHeight() - 30};
            });
            g.step(
                            "an unsaved edit",
                            ctx -> EsUiTest.blueprintView(ctx).graphEditor().markAsDirty())
                    .check(
                            "unsaved",
                            ctx -> EsUiTest.blueprintView(ctx).graphEditor().isDirty())
                    .step("the focus on the pane around it", ctx -> {
                        UIElement pane = EsUiTest.blueprintView(ctx);
                        while (pane != null && !(pane instanceof ViewContainer)) {
                            pane = pane.getParent();
                        }
                        ctx.require("the blueprint is shown in a pane", pane != null);
                        pane.focus();
                    });
            g.key(GLFW.GLFW_KEY_S, Keys.MOD_CONTROL)
                    .timeoutMs(3_000)
                    .waitUntil(
                            "⭐ the blueprint saved, not the prefab",
                            ctx -> !EsUiTest.blueprintView(ctx).graphEditor().isDirty());
        });

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
    }

    private static float[] point(TestContext ctx, @Nullable Vector2f at) {
        ctx.require("the state box has that zone on screen", at != null);
        return new float[] {at.x, at.y};
    }

    /** Where the added key is dragged to, in curve units. */
    private static final float DRAGGED_X = 0.35f;

    private static final float DRAGGED_Y = 0.25f;

    /** How much of the canvas is the fill a switched-off transition's marker is drawn in. */
    private static int greyMarkerPixels(TestContext ctx) {
        StateMachineCanvas canvas = canvas(ctx);
        return canvas == null ? 0 : EsUiTest.countPixels(canvas, StateMachineCanvas.DISABLED_FILL, 6);
    }

    private static final String GREY_BEFORE = "greyMarkerPixelsBefore";
    private static final String STATES = "statesBefore";
    private static final String EMPTY_MACHINE = "emptyMachine";

    /** The transition's curve row, under Custom. */
    private static CurveFieldConfigurator field(TestContext ctx) {
        return ctx.el("#es_transition_blend_curve").as(CurveFieldConfigurator.class);
    }

    private static InlineCurveEditor plot(TestContext ctx) {
        return field(ctx).curveEditor;
    }

    /** The edited transition's curve, as the IR has it. */
    private static RichCurve drawn(TestContext ctx) {
        return curveOf(transitionWire(ctx, AlphaBlendOption.CUSTOM));
    }

    /** Within a couple of pixels' worth of the plot: a key put where the mouse was. */
    private static boolean near(RichCurveKey key, float time, float value) {
        return Math.abs(key.time - time) < 0.05f && Math.abs(key.value - value) < 0.05f;
    }

    /** What the closed blend mode row draws, or null. */
    @Nullable
    private static BlendOptionSelector.Swatch swatch(TestContext ctx) {
        @SuppressWarnings("unchecked")
        Selector<AlphaBlendOption> selector =
                ctx.el("#es_transition_blend_mode").as(Selector.class);
        for (var child : selector.preview.getChildren()) {
            if (child instanceof BlendOptionSelector.Swatch swatch) {
                return swatch;
            }
        }
        return null;
    }

    /** Every transition of the translated blueprint — the entry wire, which has no rule, aside. */
    private static List<IRWire> transitionWires(TestContext ctx) {
        ABPEditorView view = EsUiTest.blueprintView(ctx);
        if (view == null) {
            return List.of();
        }
        List<IRWire> wires = new ArrayList<>();
        for (IRGraph nested :
                AnimGraphFrontend.translate(view.blueprint()).nested().values()) {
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

    /** A wire's curve as the compiler reads it; no keys for no wire. */
    private static RichCurve curveOf(@Nullable IRWire wire) {
        return wire == null ? new RichCurve() : RichCurveCodec.fromText(wire.stringAttr("curve", ""));
    }

    @Nullable
    private static StateMachineCanvas canvas(TestContext ctx) {
        ABPEditorView view = EsUiTest.blueprintView(ctx);
        return view != null && view.graphEditor().getCurrentView() instanceof ESAnimGraphView graphView
                ? graphView.stateMachineCanvas()
                : null;
    }

    private static List<Vector2f> markers(TestContext ctx) {
        StateMachineCanvas canvas = canvas(ctx);
        return canvas == null ? List.of() : canvas.markerScreenPositions();
    }

    /** Whether the main graph's diagnostics, as its footer shows them, carry "state machine has no states". */
    private static boolean saysNoStates(TestContext ctx) {
        var view = EsUiTest.blueprintView(ctx).graphEditor().getCurrentView();
        try {
            var field = GraphView.class.getDeclaredField("graphLogEntries");
            field.setAccessible(true);
            List<?> entries = (List<?>) field.get(view);
            List<String> said = new ArrayList<>();
            for (Object entry : entries) {
                said.add(((GraphLogger.Entry) entry).message().getString());
            }
            ctx.log("main graph says " + said);
            return said.stream().anyMatch(message -> message.contains("has no states"));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static int states(TestContext ctx) {
        int count = 0;
        for (var node : EsUiTest.blueprintView(ctx)
                .graphEditor()
                .getCurrentView()
                .getGraph()
                .graphModel
                .getNodeModels()) {
            if (node instanceof StateNodeModel) {
                count++;
            }
        }
        return count;
    }

    private static StateNodeModel firstState(TestContext ctx) {
        ABPEditorView view = EsUiTest.blueprintView(ctx);
        ctx.require("a blueprint is open", view != null && canvas(ctx) != null);
        for (var node :
                view.graphEditor().getCurrentView().getGraph().graphModel.getNodeModels()) {
            if (node instanceof StateNodeModel state) {
                return state;
            }
        }
        throw new IllegalStateException("no state");
    }

    /** The graph view's own inspector panel — where state and transition properties land. */
    private static boolean graphInspectorHasContent(TestContext ctx) {
        ABPEditorView view = EsUiTest.blueprintView(ctx);
        var graphView = view == null ? null : view.graphEditor().getCurrentView();
        return graphView != null && graphView.inspector.getInspectedConfigurable() != null;
    }
}
