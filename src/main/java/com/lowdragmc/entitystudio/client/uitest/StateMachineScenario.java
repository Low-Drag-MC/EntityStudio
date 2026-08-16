package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.animgraph.ESAnimGraphView;
import com.lowdragmc.entitystudio.gui.editor.animgraph.StateMachineCanvas;
import com.lowdragmc.entitystudio.gui.editor.animgraph.StateMachineNodeModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.StateNodeModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.ABPEditorView;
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
@LDLRegisterClient(name = "es_state_machine", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class StateMachineScenario implements UIScenario {

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "abp", "state_machine").guiScale(2);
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
