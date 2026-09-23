package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.kilagraph.blueprint.nodes.ui.UINode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;

/**
 * <b>What a script says to a World UI</b> — the functions Unreal's {@code UWidgetComponent} exposes
 * to Blueprint: {@code GetUserWidgetObject}, {@code RequestRedraw}, {@code IsWidgetVisible},
 * {@code GetCurrentDrawSize}.
 *
 * <p>{@code Get User Widget Object} is the seam the rest hangs off. It hands back the live
 * {@code ModularUI} and its root element, which is what LDLib2's own UI nodes take, so a script finds
 * an element, sets its text or its value and styles it with the nodes that were already in the
 * library — there are no World UI copies of any of them.
 *
 * <p>Common code, run on every copy of the entity, and only a client has an interface to hand back:
 * on a server {@code Get User Widget Object} answers {@code ok = false}, as Unreal's does on a
 * dedicated server, where the widget is never created. The component itself is on both sides, so a
 * node aimed at an object without one warns — that is a mistake in the graph, not a server.
 *
 * <p>⚠️ Built on {@link UINode}: they reach into a live UI tree, which belongs to the thread that
 * draws it.
 */
public final class EsWorldUINodes {

    public static final String GROUP = "es_world_ui";

    private EsWorldUINodes() {
    }

    public static void init() {
    }

    /**
     * The live interface of a World UI — Unreal's {@code GetUserWidgetObject}. Wire {@code root} into
     * LDLib2's UI nodes ({@code Select By Id}, {@code Set Text}, …) to change what it shows.
     */
    @NodeAttribute(name = "es_world_ui_widget", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetUserWidgetObject extends UINode {
        /** A World UI, or an object carrying one; unwired, the script's owner. */
        @InputPort
        public ESTarget target;
        @OutputPort
        public ModularUI widget;
        @OutputPort
        public UIElement root;
        /** False on a server, and where the component names nothing this side can build. */
        @OutputPort
        public boolean ok;

        @Override
        public void evaluate(EvalContext ctx) {
            WorldUIComponent component = ScriptTargets.component(ctx, EsScriptEnv.contextOf(ctx),
                    "Get User Widget Object", WorldUIComponent.class);
            ModularUI widget = component == null ? null : component.userWidget();
            ctx.setOutput("widget", widget);
            ctx.setOutput("root", widget == null ? null : widget.ui.rootElement);
            ctx.setOutput("ok", widget != null);
        }
    }

    /**
     * Asks for one redraw — Unreal's {@code RequestRedraw}, and its {@code RequestRenderUpdate} too:
     * here one request already brings a {@code DISABLED} interface up to date before it is drawn,
     * which is the whole of what the second one adds.
     */
    @NodeAttribute(name = "es_world_ui_request_redraw", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class RequestRedraw extends UINode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /** A World UI, or an object carrying one; unwired, the script's owner. */
        @InputPort
        public ESTarget target;
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            WorldUIComponent component = ScriptTargets.component(ctx, EsScriptEnv.contextOf(ctx),
                    "Request Redraw", WorldUIComponent.class);
            if (component != null) {
                component.requestRedraw();
            }
            ctx.setOutput("ok", component != null);
            ctx.flow("next");
        }
    }

    /** Whether the interface was drawn on the last frame — Unreal's {@code IsWidgetVisible}. */
    @NodeAttribute(name = "es_world_ui_is_widget_visible", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class IsWidgetVisible extends UINode {
        /** A World UI, or an object carrying one; unwired, the script's owner. */
        @InputPort
        public ESTarget target;
        @OutputPort
        public boolean visible;

        @Override
        public void evaluate(EvalContext ctx) {
            WorldUIComponent component = ScriptTargets.component(ctx, EsScriptEnv.contextOf(ctx),
                    "Is Widget Visible", WorldUIComponent.class);
            ctx.setOutput("visible", component != null && component.isWidgetVisible());
        }
    }

    /**
     * The canvas the interface is laid out at, in interface pixels — Unreal's
     * {@code GetCurrentDrawSize}: the draw size, unless Draw At Desired Size measured another.
     */
    @NodeAttribute(name = "es_world_ui_current_draw_size", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetCurrentDrawSize extends UINode {
        /** A World UI, or an object carrying one; unwired, the script's owner. */
        @InputPort
        public ESTarget target;
        @OutputPort
        public int width;
        @OutputPort
        public int height;

        @Override
        public void evaluate(EvalContext ctx) {
            WorldUIComponent component = ScriptTargets.component(ctx, EsScriptEnv.contextOf(ctx),
                    "Get Current Draw Size", WorldUIComponent.class);
            ctx.setOutput("width", component == null ? 0 : component.currentDrawWidth());
            ctx.setOutput("height", component == null ? 0 : component.currentDrawHeight());
        }
    }
}
