package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.kilagraph.blueprint.nodes.ui.UINode;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;

/**
 * <b>The one World UI node that is not a script member</b> — Unreal's {@code GetUserWidgetObject}, which hands
 * over the live interface and its root at once.
 *
 * <p>Everything else a script says to a World UI is the component's own API, placed as script members
 * ({@code WorldUIComponent}, doc 47): its settings are properties, its calls functions. This one stays a node
 * because it takes a struct apart — widget, root, ok — which the member nodes do not do yet.
 *
 * <p>Common code, run on every copy of the entity, and only a client has an interface to hand back: on a
 * server it answers {@code ok = false}, as Unreal's does on a dedicated server, where the widget is never
 * created.
 *
 * <p>⚠️ Built on {@link UINode}: it reaches into a live UI tree, which belongs to the thread that draws it.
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
}
