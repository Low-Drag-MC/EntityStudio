package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.constX;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.frameThenTick;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.giveBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIGeometry;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUITickMode;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIWidgets;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.blueprint.nodes.optional.NotNullNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.math.HDRColor;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * The World UI nodes on a server, and the seam they go through.
 *
 * <p>The client's real interfaces are exercised by {@code es_world_ui_script}; what is pinned here is
 * what the design promises everywhere else: a server-side script asks for a World UI's widget and
 * gets nothing back rather than an exception — Unreal never creates the widget on a dedicated
 * server either — while the nodes that are about the component itself still reach it. And, with a
 * stand-in installed the way a client installs {@code WorldUIs.ACCESS}, that the nodes hand it the
 * script's own component and pass on exactly what it answers.
 */
@GameTestHolder(EntityStudio.MODID)
public final class WorldUINodesGameTest {

    private static final String SCRIPT_REF = "estest:world_ui_nodes";

    /** The draw size the component is given — not a default, so a node that read another would show it. */
    private static final int WIDTH = 72;

    private static final int HEIGHT = 18;

    private WorldUINodesGameTest() {}

    /**
     * Begin Play: widget = whether Get User Widget Object answered; Request Render Update; visible = Is Widget Visible;
     * width, height = Get Current Draw Width / Height; setWidget = Set Widget's answer.
     */
    private static CompoundTag script() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));

        NodeModel widget = GraphAuthoring.addFunction(
                model, WorldUIComponent.class, "getUserWidgetObject", new Vector2f(300, 300));
        NodeModel answered = GraphAuthoring.addNode(model, NotNullNode.class, new Vector2f(300, 200));
        GraphAuthoring.wire(model, widget, MemberNodes.RESULT, answered, "in");
        NodeModel gotWidget = setFrom(model, "widget", answered, "out", 300, 0);
        GraphAuthoring.wire(model, begin, "next", gotWidget, "trigger");

        NodeModel redraw =
                GraphAuthoring.addFunction(model, WorldUIComponent.class, "requestRenderUpdate", new Vector2f(600, 0));
        GraphAuthoring.wire(model, gotWidget, "next", redraw, "trigger");

        NodeModel visible =
                GraphAuthoring.addFunction(model, WorldUIComponent.class, "isWidgetVisible", new Vector2f(1200, 200));
        NodeModel setVisible = setFrom(model, "visible", visible, MemberNodes.RESULT, 1200, 0);
        GraphAuthoring.wire(model, redraw, "next", setVisible, "trigger");

        NodeModel width = GraphAuthoring.addFunction(
                model, WorldUIComponent.class, "getCurrentDrawWidth", new Vector2f(1500, 200));
        NodeModel setWidth = setFrom(model, "width", width, MemberNodes.RESULT, 1500, 0);
        GraphAuthoring.wire(model, setVisible, "next", setWidth, "trigger");
        NodeModel height = GraphAuthoring.addFunction(
                model, WorldUIComponent.class, "getCurrentDrawHeight", new Vector2f(1800, 200));
        NodeModel setHeight = setFrom(model, "height", height, MemberNodes.RESULT, 1800, 0);
        GraphAuthoring.wire(model, setWidth, "next", setHeight, "trigger");

        NodeModel setWidget =
                GraphAuthoring.addFunction(model, WorldUIComponent.class, "setWidget", new Vector2f(2100, 0));
        GraphAuthoring.wire(model, setHeight, "next", setWidget, "trigger");
        NodeModel setWidgetOk = setFrom(model, "setWidget", setWidget, MemberNodes.RESULT, 2400, 0);
        GraphAuthoring.wire(model, setWidget, "next", setWidgetOk, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static NodeModel setFrom(
            CustomGraphModelImpl model, String var, NodeModel from, String port, float x, float y) {
        NodeModel set = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(x, y));
        GraphAuthoring.setOption(set, "varName", var);
        GraphAuthoring.wire(model, from, port, set, "value");
        return set;
    }

    /** A pig whose root carries a World UI and the script, run for a few ticks. */
    private static ScriptComponent runScript(GameTestHelper helper) {
        CompoundTag script = script();
        buildFloor(helper);
        var pig = pig(helper, new BlockPos(1, 2, 1));
        var component = giveBlueprint(
                pig,
                clipBlueprint("idle"),
                clipLibrary(
                        ref -> constX("idle", "spine", 1f, 1f, true), ref -> SCRIPT_REF.equals(ref) ? script : null),
                root -> {
                    WorldUIComponent ui = new WorldUIComponent();
                    ui.setDrawSize(WIDTH, HEIGHT);
                    root.addComponent(ui);
                    ScriptComponent scripted = new ScriptComponent();
                    scripted.setScriptRef(SCRIPT_REF);
                    root.addComponent(scripted);
                });
        component.setUpdateRateOptimization(false);
        ScriptComponent scripted = component.owner().getComponent(ScriptComponent.class);
        assertTrue(helper, "the script rides beside the World UI", scripted != null);
        for (int i = 0; i < 3; i++) {
            frameThenTick(pig);
        }
        assertTrue(helper, "the script ran", scripted.runner() != null);
        return scripted;
    }

    /** The shape a dedicated server has: nothing installed, so there is no widget to hand back. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aServerHasNoWidgetButStillReachesTheComponent(GameTestHelper helper) {
        WorldUIWidgets.Access before = WorldUIWidgets.current();
        WorldUIWidgets.install(null);
        try {
            ScriptComponent scripted = runScript(helper);
            EsScriptRunner runner = scripted.runner();
            WorldUIComponent ui = scripted.owner().getComponent(WorldUIComponent.class);
            assertEq(
                    helper,
                    "Get User Widget Object answers nothing: nothing is drawn here",
                    false,
                    runner.variable("widget"));
            assertEq(
                    helper,
                    "Request Render Update reached the component and asked it for exactly one redraw",
                    1,
                    ui.redrawRequests());
            assertEq(helper, "nothing is visible on a server", false, runner.variable("visible"));
            assertEq(
                    helper,
                    "the current draw size is the draw size while nothing laid it out",
                    WIDTH,
                    runner.variable("width"));
            assertEq(helper, "in both directions", HEIGHT, runner.variable("height"));
            assertEq(
                    helper,
                    "Set Widget is not ok: there is no interface here to replace",
                    false,
                    runner.variable("setWidget"));
            assertTrue(helper, "and the script never gave up", !runner.hasFailed());
        } finally {
            WorldUIWidgets.install(before);
        }
        helper.succeed();
    }

    /** The seam: a stand-in installed, the nodes ask it about the script's own component and pass its answers on. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void withAnAnswerInstalledTheNodesAskItAboutTheirOwnComponent(GameTestHelper helper) {
        WorldUIWidgets.Access before = WorldUIWidgets.current();
        Recording access = new Recording();
        WorldUIWidgets.install(access);
        try {
            ScriptComponent scripted = runScript(helper);
            EsScriptRunner runner = scripted.runner();
            WorldUIComponent ui = scripted.owner().getComponent(WorldUIComponent.class);
            assertTrue(
                    helper,
                    "the widget was asked for the script's own World UI (" + access.askedFor + ")",
                    access.askedFor == ui);
            assertEq(helper, "and the stand-in's visibility came through", true, runner.variable("visible"));
            assertEq(helper, "and its measured size, not the draw size", 99, runner.variable("width"));
            assertEq(helper, "in both directions", 33, runner.variable("height"));
            assertTrue(
                    helper,
                    "Set Widget handed it the script's own World UI (" + access.widgetFor + ")",
                    access.widgetFor == ui);
            assertEq(helper, "and passed its answer on", true, runner.variable("setWidget"));
            assertTrue(helper, "the script never gave up", !runner.hasFailed());
        } finally {
            WorldUIWidgets.install(before);
        }
        helper.succeed();
    }

    private static final String SETTINGS_REF = "estest:world_ui_settings";

    /** A material reference Set Material writes and Get Material reads back; nothing resolves it, nothing has to. */
    private static final String PANEL_MATERIAL = "file(Panel.material)";

    /**
     * Begin Play: every setter, each with a value that is not the default — so a node that set
     * nothing, set the wrong field or dropped its constant on the way through the graph's NBT would
     * each leave a default showing — then every getter into a variable.
     */
    private static CompoundTag settingsScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel last = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        float[] x = {300};

        NodeModel size = call(model, last, "setDrawSize", x);
        GraphAuthoring.setInputConstant(size, "width", 120);
        GraphAuthoring.setInputConstant(size, "height", 30);
        NodeModel pivot = call(model, size, "setPivot", x);
        GraphAuthoring.setInputConstant(pivot, "x", 0.25f);
        GraphAuthoring.setInputConstant(pivot, "y", 0.75f);
        NodeModel twoSided = set(model, pivot, "twoSided", x);
        GraphAuthoring.setInputConstant(twoSided, "value", false);
        NodeModel manual = set(model, twoSided, "manuallyRedraw", x);
        GraphAuthoring.setInputConstant(manual, "value", true);
        NodeModel redraw = set(model, manual, "redrawTime", x);
        GraphAuthoring.setInputConstant(redraw, "value", 0.5f);
        NodeModel desired = set(model, redraw, "drawAtDesiredSize", x);
        GraphAuthoring.setInputConstant(desired, "value", true);
        NodeModel geometry = call(model, desired, "setGeometryMode", x);
        GraphAuthoring.setInputConstant(geometry, "mode", WorldUIGeometry.Cylinder.ID);
        NodeModel arc = call(model, geometry, "setCylinderArcAngle", x);
        GraphAuthoring.setInputConstant(arc, "degrees", 120f);
        NodeModel background = set(model, arc, "backgroundColor", x);
        GraphAuthoring.setInputConstant(background, "value", new HDRColor(1f, 0f, 0f, 0.5f, 1f));
        NodeModel tint = set(model, background, "tintColorAndOpacity", x);
        GraphAuthoring.setInputConstant(tint, "value", new HDRColor(0f, 1f, 0f, 1f, 1f));
        NodeModel tickMode = set(model, tint, "tickMode", x);
        GraphAuthoring.setInputConstant(tickMode, "value", WorldUITickMode.DISABLED);
        NodeModel castShadow = set(model, tickMode, "castShadow", x);
        GraphAuthoring.setInputConstant(castShadow, "value", true);
        NodeModel material = call(model, castShadow, "setMaterial", x);
        GraphAuthoring.setInputConstant(material, "material", PANEL_MATERIAL);

        last = material;
        last = read(
                model,
                last,
                GraphAuthoring.addGetter(model, WorldUIComponent.class, "castShadow", new Vector2f(x[0], 200)),
                "value",
                "castShadow",
                x);
        last = read(
                model,
                last,
                GraphAuthoring.addFunction(model, WorldUIComponent.class, "getMaterial", new Vector2f(x[0], 200)),
                MemberNodes.RESULT,
                "material",
                x);
        last = read(
                model,
                last,
                GraphAuthoring.addGetter(model, WorldUIComponent.class, "drawWidth", new Vector2f(x[0], 200)),
                "value",
                "drawWidth",
                x);
        last = read(
                model,
                last,
                GraphAuthoring.addGetter(model, WorldUIComponent.class, "drawHeight", new Vector2f(x[0], 200)),
                "value",
                "drawHeight",
                x);
        last = read(
                model,
                last,
                GraphAuthoring.addGetter(model, WorldUIComponent.class, "pivotX", new Vector2f(x[0], 200)),
                "value",
                "pivotX",
                x);
        last = read(
                model,
                last,
                GraphAuthoring.addGetter(model, WorldUIComponent.class, "pivotY", new Vector2f(x[0], 200)),
                "value",
                "pivotY",
                x);
        last = read(
                model,
                last,
                GraphAuthoring.addGetter(model, WorldUIComponent.class, "twoSided", new Vector2f(x[0], 200)),
                "value",
                "twoSided",
                x);
        last = read(
                model,
                last,
                GraphAuthoring.addGetter(model, WorldUIComponent.class, "manuallyRedraw", new Vector2f(x[0], 200)),
                "value",
                "manual",
                x);
        last = read(
                model,
                last,
                GraphAuthoring.addGetter(model, WorldUIComponent.class, "redrawTime", new Vector2f(x[0], 200)),
                "value",
                "redraw",
                x);
        last = read(
                model,
                last,
                GraphAuthoring.addGetter(model, WorldUIComponent.class, "drawAtDesiredSize", new Vector2f(x[0], 200)),
                "value",
                "desired",
                x);
        last = read(
                model,
                last,
                GraphAuthoring.addFunction(model, WorldUIComponent.class, "getGeometryMode", new Vector2f(x[0], 200)),
                MemberNodes.RESULT,
                "geometry",
                x);
        last = read(
                model,
                last,
                GraphAuthoring.addFunction(
                        model, WorldUIComponent.class, "getCylinderArcAngle", new Vector2f(x[0], 200)),
                MemberNodes.RESULT,
                "arc",
                x);
        read(
                model,
                last,
                GraphAuthoring.addGetter(model, WorldUIComponent.class, "tintColorAndOpacity", new Vector2f(x[0], 200)),
                "value",
                "tint",
                x);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** A function of the World UI, run after {@code after}. */
    private static NodeModel call(CustomGraphModelImpl model, NodeModel after, String function, float[] x) {
        NodeModel node = GraphAuthoring.addFunction(model, WorldUIComponent.class, function, new Vector2f(x[0], 0));
        x[0] += 300;
        GraphAuthoring.wire(model, after, "next", node, "trigger");
        return node;
    }

    /** A Set of one of the World UI's properties, run after {@code after}. */
    private static NodeModel set(CustomGraphModelImpl model, NodeModel after, String property, float[] x) {
        NodeModel node = GraphAuthoring.addSetter(model, WorldUIComponent.class, property, new Vector2f(x[0], 0));
        x[0] += 300;
        GraphAuthoring.wire(model, after, "next", node, "trigger");
        return node;
    }

    /** A Set Var after {@code after} that reads one output of {@code getter}. */
    private static NodeModel read(
            CustomGraphModelImpl model, NodeModel after, NodeModel getter, String port, String var, float[] x) {
        NodeModel set = setFrom(model, var, getter, port, x[0], 0);
        x[0] += 300;
        GraphAuthoring.wire(model, after, "next", set, "trigger");
        return set;
    }

    /** Every setter reaches its field, and every getter reads the field back. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theSettingsNodesWriteAndReadEveryField(GameTestHelper helper) {
        CompoundTag script = settingsScript();
        buildFloor(helper);
        var pig = pig(helper, new BlockPos(1, 2, 1));
        var blueprint = giveBlueprint(
                pig,
                clipBlueprint("idle"),
                clipLibrary(
                        ref -> constX("idle", "spine", 1f, 1f, true), ref -> SETTINGS_REF.equals(ref) ? script : null),
                root -> {
                    root.addComponent(new WorldUIComponent());
                    ScriptComponent scripted = new ScriptComponent();
                    scripted.setScriptRef(SETTINGS_REF);
                    root.addComponent(scripted);
                });
        blueprint.setUpdateRateOptimization(false);
        for (int i = 0; i < 3; i++) {
            frameThenTick(pig);
        }
        ScriptComponent scripted = blueprint.owner().getComponent(ScriptComponent.class);
        WorldUIComponent ui = blueprint.owner().getComponent(WorldUIComponent.class);
        EsScriptRunner runner = scripted.runner();
        assertTrue(helper, "the script ran", runner != null && !runner.hasFailed());

        assertEq(helper, "Set Draw Size", "120x30", ui.drawWidth() + "x" + ui.drawHeight());
        assertEq(helper, "Set Pivot", "0.25,0.75", ui.pivotX() + "," + ui.pivotY());
        assertEq(helper, "Set Two Sided", false, ui.twoSided());
        assertEq(helper, "Set Manually Redraw", true, ui.manuallyRedraw());
        assertEq(helper, "Set Redraw Time", 0.5f, ui.redrawInterval());
        assertEq(helper, "Set Draw At Desired Size", true, ui.drawAtDesiredSize());
        assertEq(
                helper,
                "Set Geometry Mode — a registered id through the graph's NBT",
                WorldUIGeometry.Cylinder.ID,
                ui.geometry().id());
        // After Set Geometry Mode, on the cylinder it made: the angle is the cylinder's own setting
        assertEq(helper, "Set Cylinder Arc Angle", 120f, ((WorldUIGeometry.Cylinder) ui.geometry()).arcAngle());
        assertEq(
                helper,
                "Set Background Color — half-transparent red",
                new HDRColor(1f, 0f, 0f, 0.5f, 1f),
                ui.backgroundColor());
        assertEq(
                helper,
                "Set Tint Color And Opacity — opaque green",
                new HDRColor(0f, 1f, 0f, 1f, 1f),
                ui.tintColorAndOpacity());
        assertEq(helper, "Set Tick Mode", WorldUITickMode.DISABLED, ui.tickMode());
        assertEq(helper, "Set Cast Shadow", true, ui.castsShadow());
        assertEq(helper, "Set Material", PANEL_MATERIAL, ui.materialRef());
        assertEq(helper, "Get Cast Shadow", true, runner.variable("castShadow"));
        assertEq(helper, "Get Material", PANEL_MATERIAL, runner.variable("material"));

        assertEq(helper, "Get Draw Width", 120, runner.variable("drawWidth"));
        assertEq(helper, "Get Draw Height", 30, runner.variable("drawHeight"));
        assertEq(helper, "Get Pivot X", 0.25f, runner.variable("pivotX"));
        assertEq(helper, "Get Pivot Y", 0.75f, runner.variable("pivotY"));
        assertEq(helper, "Get Two Sided", false, runner.variable("twoSided"));
        assertEq(helper, "Get Manually Redraw", true, runner.variable("manual"));
        assertEq(helper, "Get Redraw Time", 0.5f, runner.variable("redraw"));
        assertEq(helper, "Get Draw At Desired Size", true, runner.variable("desired"));
        assertEq(helper, "Get Geometry Mode", WorldUIGeometry.Cylinder.ID, runner.variable("geometry"));
        assertEq(helper, "Get Cylinder Arc Angle", 120f, runner.variable("arc"));
        assertEq(
                helper,
                "Get Tint Color And Opacity reads the colour back",
                new HDRColor(0f, 1f, 0f, 1f, 1f),
                runner.variable("tint"));
        helper.succeed();
    }

    /** Remembers what it was asked about, and answers visible at 99 by 33. */
    private static final class Recording implements WorldUIWidgets.Access {
        @Nullable
        WorldUIComponent askedFor;

        @Nullable
        WorldUIComponent widgetFor;

        @Override
        public boolean setWidget(WorldUIComponent component, @Nullable UI widget) {
            widgetFor = component;
            return true;
        }

        @Nullable
        @Override
        public ModularUI userWidget(WorldUIComponent component) {
            askedFor = component;
            return null;
        }

        @Override
        public boolean isWidgetVisible(WorldUIComponent component) {
            return true;
        }

        @Override
        public int @Nullable [] currentDrawSize(WorldUIComponent component) {
            return new int[] {99, 33};
        }

        @Nullable
        @Override
        public ResourceLocation renderTarget(WorldUIComponent component) {
            return null;
        }
    }
}
