package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIGeometries;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIGeometry;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUITickMode;
import com.lowdragmc.kilagraph.blueprint.nodes.ui.UINode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector4f;

/**
 * <b>What a script says to a World UI</b> — what Unreal's {@code UWidgetComponent} exposes to
 * Blueprint: {@code GetUserWidgetObject}, {@code RequestRedraw}, {@code IsWidgetVisible},
 * {@code GetCurrentDrawSize}, and the getters and setters of its settings.
 *
 * <p>⚠️ Left out, and why: {@code GetRenderTarget} / {@code GetMaterialInstance} (there is no
 * material, and the target is an internal framebuffer), {@code Get/SetOwnerPlayer} (one local
 * player), {@code Get/SetWidgetSpace} (world space only), {@code Get/SetTickWhenOffscreen} (folded
 * into the tick mode), {@code Get/SetWindowFocusable} / {@code WindowVisibility} (no input yet).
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
            WorldUIComponent component = aimed(ctx, "Get User Widget Object");
            ModularUI widget = component == null ? null : component.userWidget();
            ctx.setOutput("widget", widget);
            ctx.setOutput("root", widget == null ? null : widget.ui.rootElement);
            ctx.setOutput("ok", widget != null);
        }
    }

    /**
     * Shows an interface built in the graph — {@code Load UI Xml}, {@code Parse UI Xml},
     * {@code Make UI} — in place of the one the component names. Unreal's {@code SetWidget}; see
     * {@link WorldUIComponent#setWidget} for the one way it differs (unwired, it brings the
     * component's own back, where Unreal's shows nothing) and why.
     */
    @NodeAttribute(name = "es_world_ui_set_widget", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetWidget extends UINode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /** A World UI, or an object carrying one; unwired, the script's owner. */
        @InputPort
        public ESTarget target;
        /** The interface to show; unwired, the component's own again. */
        @InputPort
        public UI widget;
        /** False on a server, where nothing is drawn. */
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            WorldUIComponent component = aimed(ctx, "Set Widget");
            boolean ok = component != null && component.setWidget(ctx.getInput("widget", UI.class, null));
            ctx.setOutput("ok", ok);
            ctx.flow("next");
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
            WorldUIComponent component = aimed(ctx, "Request Redraw");
            if (component != null) {
                component.requestRedraw();
            }
            done(ctx, component);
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
            WorldUIComponent component = aimed(ctx, "Is Widget Visible");
            ctx.setOutput("visible", component != null && component.isWidgetVisible());
        }
    }

    // ---- the component's settings — Unreal's Blueprint getters and setters on UWidgetComponent
    //
    // ⚠️ None of these replicates, as none of Unreal's does: a World UI's settings are drawing
    // instructions, and only a client draws. A server-side script that sets one changes the server's
    // copy, which nothing looks at — set them where the picture is.

    @Nullable
    private static WorldUIComponent aimed(ExecContext ctx, String node) {
        return ScriptTargets.component(ctx, EsScriptEnv.contextOf(ctx), node, WorldUIComponent.class);
    }

    @Nullable
    private static WorldUIComponent aimed(EvalContext ctx, String node) {
        return ScriptTargets.component(ctx, EsScriptEnv.contextOf(ctx), node, WorldUIComponent.class);
    }

    /** Sets {@code ok} to whether there was a component, and carries on — the tail the setters share. */
    private static void done(ExecContext ctx, @Nullable WorldUIComponent component) {
        ctx.setOutput("ok", component != null);
        ctx.flow("next");
    }

    /** A 0..1 colour, as Unreal's {@code FLinearColor} pins are, packed the way the component stores it. */
    private static int argb(@Nullable Vector4f color) {
        Vector4f c = color == null ? WHITE : color;
        return channel(c.w) << 24 | channel(c.x) << 16 | channel(c.y) << 8 | channel(c.z);
    }

    private static int channel(float value) {
        return Math.round(Math.max(0f, Math.min(1f, value)) * 255f);
    }

    private static final Vector4f WHITE = new Vector4f(1f, 1f, 1f, 1f);

    /** Unreal's {@code GetDrawSize}: the canvas as authored. {@code Get Current Draw Size} is the one in use. */
    @NodeAttribute(name = "es_world_ui_get_draw_size", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetDrawSize extends UINode {
        @InputPort
        public ESTarget target;
        @OutputPort
        public int width;
        @OutputPort
        public int height;

        @Override
        public void evaluate(EvalContext ctx) {
            WorldUIComponent component = aimed(ctx, "Get Draw Size");
            ctx.setOutput("width", component == null ? 0 : component.drawWidth());
            ctx.setOutput("height", component == null ? 0 : component.drawHeight());
        }
    }

    /**
     * Unreal's {@code SetDrawSize}. A new size is a new layout of the same interface — what a script
     * put in it stays — and a new picture at the next draw.
     */
    @NodeAttribute(name = "es_world_ui_set_draw_size", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetDrawSize extends UINode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public int width = 64;
        @InputPort
        public int height = 16;
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            WorldUIComponent component = aimed(ctx, "Set Draw Size");
            if (component != null) {
                Integer width = ctx.getInput("width", Integer.class, 64);
                Integer height = ctx.getInput("height", Integer.class, 16);
                component.setDrawSize(width == null ? 64 : width, height == null ? 16 : height);
            }
            done(ctx, component);
        }
    }

    /** Unreal's {@code GetPivot}: where the object's origin sits on the canvas, 0..1. */
    @NodeAttribute(name = "es_world_ui_get_pivot", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetPivot extends UINode {
        @InputPort
        public ESTarget target;
        @OutputPort
        public float x;
        @OutputPort
        public float y;

        @Override
        public void evaluate(EvalContext ctx) {
            WorldUIComponent component = aimed(ctx, "Get Pivot");
            ctx.setOutput("x", component == null ? 0f : component.pivotX());
            ctx.setOutput("y", component == null ? 0f : component.pivotY());
        }
    }

    /** Unreal's {@code SetPivot}. */
    @NodeAttribute(name = "es_world_ui_set_pivot", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetPivot extends UINode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public float x = 0.5f;
        @InputPort
        public float y = 0.5f;
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            WorldUIComponent component = aimed(ctx, "Set Pivot");
            if (component != null) {
                Float x = ctx.getInput("x", Float.class, 0.5f);
                Float y = ctx.getInput("y", Float.class, 0.5f);
                component.setPivot(x == null ? 0.5f : x, y == null ? 0.5f : y);
            }
            done(ctx, component);
        }
    }

    /** Unreal's {@code GetTwoSided}. */
    @NodeAttribute(name = "es_world_ui_get_two_sided", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetTwoSided extends UINode {
        @InputPort
        public ESTarget target;
        @OutputPort
        public boolean twoSided;

        @Override
        public void evaluate(EvalContext ctx) {
            WorldUIComponent component = aimed(ctx, "Get Two Sided");
            ctx.setOutput("twoSided", component != null && component.twoSided());
        }
    }

    /** Unreal's {@code SetTwoSided}. */
    @NodeAttribute(name = "es_world_ui_set_two_sided", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetTwoSided extends UINode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public boolean twoSided = true;
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            WorldUIComponent component = aimed(ctx, "Set Two Sided");
            if (component != null) {
                component.setTwoSided(Boolean.TRUE.equals(ctx.getInput("twoSided", Boolean.class, true)));
            }
            done(ctx, component);
        }
    }

    /** Unreal's {@code GetManuallyRedraw}. */
    @NodeAttribute(name = "es_world_ui_get_manually_redraw", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetManuallyRedraw extends UINode {
        @InputPort
        public ESTarget target;
        @OutputPort
        public boolean manuallyRedraw;

        @Override
        public void evaluate(EvalContext ctx) {
            WorldUIComponent component = aimed(ctx, "Get Manually Redraw");
            ctx.setOutput("manuallyRedraw", component != null && component.manuallyRedraw());
        }
    }

    /** Unreal's {@code SetManuallyRedraw}: redraw only on {@code Request Redraw}. */
    @NodeAttribute(name = "es_world_ui_set_manually_redraw", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetManuallyRedraw extends UINode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public boolean manuallyRedraw = true;
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            WorldUIComponent component = aimed(ctx, "Set Manually Redraw");
            if (component != null) {
                component.setManuallyRedraw(Boolean.TRUE.equals(ctx.getInput("manuallyRedraw", Boolean.class, true)));
            }
            done(ctx, component);
        }
    }

    /** Unreal's {@code GetRedrawTime}: seconds between redraws, 0 for every frame. */
    @NodeAttribute(name = "es_world_ui_get_redraw_time", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetRedrawTime extends UINode {
        @InputPort
        public ESTarget target;
        @OutputPort
        public float seconds;

        @Override
        public void evaluate(EvalContext ctx) {
            WorldUIComponent component = aimed(ctx, "Get Redraw Time");
            ctx.setOutput("seconds", component == null ? 0f : component.redrawInterval());
        }
    }

    /** Unreal's {@code SetRedrawTime}. Slows the picture only — the interface still ticks every tick. */
    @NodeAttribute(name = "es_world_ui_set_redraw_time", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetRedrawTime extends UINode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public float seconds = 0f;
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            WorldUIComponent component = aimed(ctx, "Set Redraw Time");
            if (component != null) {
                Float seconds = ctx.getInput("seconds", Float.class, 0f);
                component.setRedrawInterval(seconds == null ? 0f : seconds);
            }
            done(ctx, component);
        }
    }

    /** Unreal's {@code GetDrawAtDesiredSize}. */
    @NodeAttribute(name = "es_world_ui_get_draw_at_desired_size", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetDrawAtDesiredSize extends UINode {
        @InputPort
        public ESTarget target;
        @OutputPort
        public boolean drawAtDesiredSize;

        @Override
        public void evaluate(EvalContext ctx) {
            WorldUIComponent component = aimed(ctx, "Get Draw At Desired Size");
            ctx.setOutput("drawAtDesiredSize", component != null && component.drawAtDesiredSize());
        }
    }

    /** Unreal's {@code SetDrawAtDesiredSize}: size the canvas to what the interface measures. */
    @NodeAttribute(name = "es_world_ui_set_draw_at_desired_size", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetDrawAtDesiredSize extends UINode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public boolean drawAtDesiredSize = true;
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            WorldUIComponent component = aimed(ctx, "Set Draw At Desired Size");
            if (component != null) {
                component.setDrawAtDesiredSize(
                        Boolean.TRUE.equals(ctx.getInput("drawAtDesiredSize", Boolean.class, true)));
            }
            done(ctx, component);
        }
    }

    /**
     * Unreal's {@code GetGeometryMode} — as the id the geometry is registered under ({@code plane},
     * {@code cylinder}, {@code none}, or a mod's), since the set is open where Unreal's enum is not.
     */
    @NodeAttribute(name = "es_world_ui_get_geometry_mode", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetGeometryMode extends UINode {
        @InputPort
        public ESTarget target;
        @OutputPort
        public String mode;

        @Override
        public void evaluate(EvalContext ctx) {
            WorldUIComponent component = aimed(ctx, "Get Geometry Mode");
            ctx.setOutput("mode", component == null ? "" : component.geometry().id());
        }
    }

    /**
     * Unreal's {@code SetGeometryMode}, by registered id. The same kind keeps its settings, as
     * choosing it again in the Inspector does; {@code ok} is false for an id nothing registered.
     */
    @NodeAttribute(name = "es_world_ui_set_geometry_mode", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetGeometryMode extends UINode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public String mode = WorldUIGeometry.Plane.ID;
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            WorldUIComponent component = aimed(ctx, "Set Geometry Mode");
            WorldUIGeometry made = null;
            if (component != null) {
                String id = ctx.getInput("mode", String.class, WorldUIGeometry.Plane.ID);
                made = WorldUIGeometries.create(id == null ? "" : id);
                if (made != null && !made.id().equals(component.geometry().id())) {
                    component.setGeometry(made);
                }
            }
            done(ctx, made == null ? null : component);
        }
    }

    /** Unreal's {@code GetCylinderArcAngle}, in degrees — 0 when the geometry is not a cylinder. */
    @NodeAttribute(name = "es_world_ui_get_cylinder_arc_angle", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetCylinderArcAngle extends UINode {
        @InputPort
        public ESTarget target;
        @OutputPort
        public float degrees;

        @Override
        public void evaluate(EvalContext ctx) {
            WorldUIComponent component = aimed(ctx, "Get Cylinder Arc Angle");
            ctx.setOutput("degrees", component != null && component.geometry() instanceof WorldUIGeometry.Cylinder cylinder
                    ? cylinder.arcAngle() : 0f);
        }
    }

    /**
     * Unreal's {@code SetCylinderArcAngle}, in degrees, clamped to 1–180 as Unreal clamps it.
     *
     * <p>⚠️ Only on a cylinder: the angle is the cylinder's own setting, so {@code ok} is false on any
     * other geometry and nothing is kept for later — where Unreal's component remembers it.
     */
    @NodeAttribute(name = "es_world_ui_set_cylinder_arc_angle", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetCylinderArcAngle extends UINode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public float degrees = 45f;
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            WorldUIComponent component = aimed(ctx, "Set Cylinder Arc Angle");
            WorldUIGeometry.Cylinder cylinder = component != null
                    && component.geometry() instanceof WorldUIGeometry.Cylinder c ? c : null;
            if (cylinder != null) {
                Float degrees = ctx.getInput("degrees", Float.class, 45f);
                cylinder.setArcAngle(degrees == null ? 45f : degrees);
            }
            done(ctx, cylinder == null ? null : component);
        }
    }

    /** Unreal's {@code SetBackgroundColor}: what the canvas is cleared to, 0..1 per channel. */
    @NodeAttribute(name = "es_world_ui_set_background_color", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetBackgroundColor extends UINode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public Vector4f color = new Vector4f(0f, 0f, 0f, 0f);
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            WorldUIComponent component = aimed(ctx, "Set Background Color");
            if (component != null) {
                component.setBackgroundColor(argb(ctx.getInput("color", Vector4f.class, new Vector4f())));
            }
            done(ctx, component);
        }
    }

    /**
     * Unreal's {@code SetTintColorAndOpacity}: multiplied over every pixel, 0..1 per channel. Its
     * alpha fades the whole interface without any element having to know.
     */
    @NodeAttribute(name = "es_world_ui_set_tint_color_and_opacity", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetTintColorAndOpacity extends UINode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public Vector4f color = new Vector4f(1f, 1f, 1f, 1f);
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            WorldUIComponent component = aimed(ctx, "Set Tint Color And Opacity");
            if (component != null) {
                component.setTintColorAndOpacity(argb(ctx.getInput("color", Vector4f.class, WHITE)));
            }
            done(ctx, component);
        }
    }

    /** Unreal's {@code SetTickMode}: always, never, or while something is drawing it. */
    @NodeAttribute(name = "es_world_ui_set_tick_mode", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetTickMode extends UINode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public WorldUITickMode mode = WorldUITickMode.AUTOMATIC;
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            WorldUIComponent component = aimed(ctx, "Set Tick Mode");
            if (component != null) {
                component.setTickMode(ctx.getInput("mode", WorldUITickMode.class, WorldUITickMode.AUTOMATIC));
            }
            done(ctx, component);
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
            WorldUIComponent component = aimed(ctx, "Get Current Draw Size");
            ctx.setOutput("width", component == null ? 0 : component.currentDrawWidth());
            ctx.setOutput("height", component == null ? 0 : component.currentDrawHeight());
        }
    }
}
