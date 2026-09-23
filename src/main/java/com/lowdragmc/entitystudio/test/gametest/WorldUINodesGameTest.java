package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIWidgets;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.EsWorldUINodes;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.constX;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.frameThenTick;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.giveBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;

/**
 * The World UI nodes on a server, and the seam they go through.
 *
 * <p>The client's real interfaces are exercised by {@code es_world_ui_script}; what is pinned here is
 * what the design promises everywhere else: a server-side script asks for a World UI's widget and
 * gets {@code ok = false} rather than an exception — Unreal never creates the widget on a dedicated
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

    private WorldUINodesGameTest() {
    }

    /**
     * Begin Play: widget = Get User Widget Object.ok; Request Redraw → redrawn = ok;
     * visible = Is Widget Visible; width, height = Get Current Draw Size.
     */
    private static CompoundTag script() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));

        NodeModel widget = GraphAuthoring.addNode(model, EsWorldUINodes.GetUserWidgetObject.class, new Vector2f(300, 200));
        NodeModel gotWidget = setFrom(model, "widget", widget, "ok", 300, 0);
        GraphAuthoring.wire(model, begin, "next", gotWidget, "trigger");

        NodeModel redraw = GraphAuthoring.addNode(model, EsWorldUINodes.RequestRedraw.class, new Vector2f(600, 0));
        GraphAuthoring.wire(model, gotWidget, "next", redraw, "trigger");
        NodeModel redrawn = setFrom(model, "redrawn", redraw, "ok", 900, 0);
        GraphAuthoring.wire(model, redraw, "next", redrawn, "trigger");

        NodeModel visible = GraphAuthoring.addNode(model, EsWorldUINodes.IsWidgetVisible.class, new Vector2f(1200, 200));
        NodeModel setVisible = setFrom(model, "visible", visible, "visible", 1200, 0);
        GraphAuthoring.wire(model, redrawn, "next", setVisible, "trigger");

        NodeModel size = GraphAuthoring.addNode(model, EsWorldUINodes.GetCurrentDrawSize.class, new Vector2f(1500, 200));
        NodeModel setWidth = setFrom(model, "width", size, "width", 1500, 0);
        GraphAuthoring.wire(model, setVisible, "next", setWidth, "trigger");
        NodeModel setHeight = setFrom(model, "height", size, "height", 1800, 0);
        GraphAuthoring.wire(model, setWidth, "next", setHeight, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static NodeModel setFrom(CustomGraphModelImpl model, String var, NodeModel from, String port,
                                     float x, float y) {
        NodeModel set = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(x, y));
        GraphAuthoring.setOption(set, "varName", var);
        GraphAuthoring.wire(model, from, port, set, "value");
        return set;
    }

    /** A pig whose root carries a World UI and the script, run for a few ticks. */
    private static ScriptComponent runScript(GameTestHelper helper) {
        CompoundTag script = script();
        buildFloor(helper);
        var pig = pig(helper, new net.minecraft.core.BlockPos(1, 2, 1));
        var component = giveBlueprint(pig, clipBlueprint("idle"),
                clipLibrary(ref -> constX("idle", "spine", 1f, 1f, true), ref -> SCRIPT_REF.equals(ref) ? script : null),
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
            assertEq(helper, "Get User Widget Object is not ok: nothing is drawn here", false, runner.variable("widget"));
            assertEq(helper, "Request Redraw found the component", true, runner.variable("redrawn"));
            assertEq(helper, "and asked it for exactly one redraw", 1, ui.redrawRequests());
            assertEq(helper, "nothing is visible on a server", false, runner.variable("visible"));
            assertEq(helper, "the current draw size is the draw size while nothing laid it out", WIDTH,
                    runner.variable("width"));
            assertEq(helper, "in both directions", HEIGHT, runner.variable("height"));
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
            assertTrue(helper, "the widget was asked for the script's own World UI (" + access.askedFor + ")",
                    access.askedFor == ui);
            assertEq(helper, "and the stand-in's visibility came through", true, runner.variable("visible"));
            assertEq(helper, "and its measured size, not the draw size", 99, runner.variable("width"));
            assertEq(helper, "in both directions", 33, runner.variable("height"));
            assertTrue(helper, "the script never gave up", !runner.hasFailed());
        } finally {
            WorldUIWidgets.install(before);
        }
        helper.succeed();
    }

    /** Remembers what it was asked about, and answers visible at 99 by 33. */
    private static final class Recording implements WorldUIWidgets.Access {
        @Nullable
        WorldUIComponent askedFor;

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
            return new int[]{99, 33};
        }
    }
}
