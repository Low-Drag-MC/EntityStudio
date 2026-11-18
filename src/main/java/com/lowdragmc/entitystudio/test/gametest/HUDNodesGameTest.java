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
import com.lowdragmc.entitystudio.runtime.input.PerspectiveFilter;
import com.lowdragmc.entitystudio.runtime.prefab.HUDComponent;
import com.lowdragmc.entitystudio.runtime.prefab.HUDLayer;
import com.lowdragmc.entitystudio.runtime.prefab.HUDWidgets;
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
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.List;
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
 * The HUD nodes on a server, and the seam they go through — {@code WorldUINodesGameTest}'s two promises for the HUD: a
 * server-side script asking for the HUD's interface gets nothing rather than an exception, while the nodes about the
 * component itself still reach it; and with a stand-in installed the way a client installs {@code HUDs.ACCESS}, the
 * nodes hand it the script's own component and pass on what it answers. What a client actually draws is
 * {@code es_hud}'s.
 */
@GameTestHolder(EntityStudio.MODID)
public final class HUDNodesGameTest {

    private static final String SCRIPT_REF = "estest:hud_nodes";

    private HUDNodesGameTest() {}

    /**
     * Begin Play: widget = whether Get User Widget Object answered; visible = Is Widget Visible; setWidget = Set
     * Widget's answer; then Z Order, Layer, Perspective and Show Under Screens set to something that is not their
     * default, and the hotbar hidden; zOrder = Get Z Order read back.
     */
    private static CompoundTag script() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));

        NodeModel widget =
                GraphAuthoring.addFunction(model, HUDComponent.class, "getUserWidgetObject", new Vector2f(300, 300));
        NodeModel answered = GraphAuthoring.addNode(model, NotNullNode.class, new Vector2f(300, 200));
        GraphAuthoring.wire(model, widget, MemberNodes.RESULT, answered, "in");
        NodeModel gotWidget = setFrom(model, "widget", answered, "out", 300, 0);
        GraphAuthoring.wire(model, begin, "next", gotWidget, "trigger");

        NodeModel visible =
                GraphAuthoring.addFunction(model, HUDComponent.class, "isWidgetVisible", new Vector2f(600, 200));
        NodeModel setVisible = setFrom(model, "visible", visible, MemberNodes.RESULT, 600, 0);
        GraphAuthoring.wire(model, gotWidget, "next", setVisible, "trigger");

        NodeModel setWidget = GraphAuthoring.addFunction(model, HUDComponent.class, "setWidget", new Vector2f(900, 0));
        GraphAuthoring.wire(model, setVisible, "next", setWidget, "trigger");
        NodeModel setWidgetOk = setFrom(model, "setWidget", setWidget, MemberNodes.RESULT, 1200, 0);
        GraphAuthoring.wire(model, setWidget, "next", setWidgetOk, "trigger");

        NodeModel zOrder = GraphAuthoring.addSetter(model, HUDComponent.class, "zOrder", new Vector2f(1500, 0));
        GraphAuthoring.setInputConstant(zOrder, "value", 5);
        GraphAuthoring.wire(model, setWidgetOk, "next", zOrder, "trigger");
        NodeModel layer = GraphAuthoring.addSetter(model, HUDComponent.class, "layer", new Vector2f(1800, 0));
        GraphAuthoring.setInputConstant(layer, "value", HUDLayer.BELOW_VANILLA);
        GraphAuthoring.wire(model, zOrder, "next", layer, "trigger");
        NodeModel perspective =
                GraphAuthoring.addSetter(model, HUDComponent.class, "perspective", new Vector2f(2100, 0));
        GraphAuthoring.setInputConstant(perspective, "value", PerspectiveFilter.FIRST_PERSON);
        GraphAuthoring.wire(model, layer, "next", perspective, "trigger");
        NodeModel underScreens =
                GraphAuthoring.addSetter(model, HUDComponent.class, "showUnderScreens", new Vector2f(2250, 0));
        GraphAuthoring.setInputConstant(underScreens, "value", false);
        GraphAuthoring.wire(model, perspective, "next", underScreens, "trigger");
        NodeModel hide =
                GraphAuthoring.addFunction(model, HUDComponent.class, "setGuiLayerHidden", new Vector2f(2400, 0));
        GraphAuthoring.setInputConstant(hide, "layer", "minecraft:hotbar");
        GraphAuthoring.setInputConstant(hide, "hidden", true);
        GraphAuthoring.wire(model, underScreens, "next", hide, "trigger");

        NodeModel getZOrder = GraphAuthoring.addGetter(model, HUDComponent.class, "zOrder", new Vector2f(2700, 200));
        NodeModel readZOrder = setFrom(model, "zOrder", getZOrder, "value", 2700, 0);
        GraphAuthoring.wire(model, hide, "next", readZOrder, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static NodeModel setFrom(
            CustomGraphModelImpl model, String var, NodeModel from, String port, float x, float y) {
        NodeModel set = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(x, y));
        GraphAuthoring.setOption(set, "varName", var);
        GraphAuthoring.wire(model, from, port, set, "value");
        return set;
    }

    /** A pig whose root carries a HUD and the script, run for a few ticks. */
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
                    root.addComponent(new HUDComponent());
                    ScriptComponent scripted = new ScriptComponent();
                    scripted.setScriptRef(SCRIPT_REF);
                    root.addComponent(scripted);
                });
        component.setUpdateRateOptimization(false);
        ScriptComponent scripted = component.owner().getComponent(ScriptComponent.class);
        assertTrue(helper, "the script rides beside the HUD", scripted != null);
        for (int i = 0; i < 3; i++) {
            frameThenTick(pig);
        }
        assertTrue(helper, "the script ran", scripted.runner() != null);
        return scripted;
    }

    /** The shape a dedicated server has: nothing installed, so there is no interface to hand back. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aServerHasNoWidgetButStillReachesTheComponent(GameTestHelper helper) {
        HUDWidgets.Access before = HUDWidgets.current();
        HUDWidgets.install(null);
        try {
            ScriptComponent scripted = runScript(helper);
            EsScriptRunner runner = scripted.runner();
            HUDComponent hud = scripted.owner().getComponent(HUDComponent.class);
            assertEq(
                    helper,
                    "Get User Widget Object answers nothing: nothing is drawn here",
                    false,
                    runner.variable("widget"));
            assertEq(helper, "nothing is visible on a server", false, runner.variable("visible"));
            assertEq(
                    helper,
                    "Set Widget is not ok: there is no interface here to replace",
                    false,
                    runner.variable("setWidget"));
            assertEq(helper, "Set Z Order reached the component", 5, hud.zOrder());
            assertEq(helper, "and Get Z Order read it back", 5, runner.variable("zOrder"));
            assertEq(helper, "Set Layer", HUDLayer.BELOW_VANILLA, hud.layer());
            assertEq(helper, "Set Perspective", PerspectiveFilter.FIRST_PERSON, hud.perspective());
            assertEq(helper, "Set Show Under Screens", false, hud.showUnderScreens());
            assertEq(helper, "Set Gui Layer Hidden", List.of("minecraft:hotbar"), hud.hiddenGuiLayers());
            assertTrue(helper, "and the script never gave up", !runner.hasFailed());
        } finally {
            HUDWidgets.install(before);
        }
        helper.succeed();
    }

    /** The seam: a stand-in installed, the nodes ask it about the script's own component and pass its answers on. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void withAnAnswerInstalledTheNodesAskItAboutTheirOwnComponent(GameTestHelper helper) {
        HUDWidgets.Access before = HUDWidgets.current();
        Recording access = new Recording();
        HUDWidgets.install(access);
        try {
            ScriptComponent scripted = runScript(helper);
            EsScriptRunner runner = scripted.runner();
            HUDComponent hud = scripted.owner().getComponent(HUDComponent.class);
            assertTrue(
                    helper,
                    "the widget was asked for the script's own HUD (" + access.askedFor + ")",
                    access.askedFor == hud);
            assertEq(helper, "and the stand-in's visibility came through", true, runner.variable("visible"));
            assertTrue(
                    helper,
                    "Set Widget handed it the script's own HUD (" + access.widgetFor + ")",
                    access.widgetFor == hud);
            assertEq(helper, "and passed its answer on", true, runner.variable("setWidget"));
            assertTrue(helper, "the script never gave up", !runner.hasFailed());
        } finally {
            HUDWidgets.install(before);
        }
        helper.succeed();
    }

    /** Remembers what it was asked about, and answers visible. */
    private static final class Recording implements HUDWidgets.Access {
        @Nullable
        HUDComponent askedFor;

        @Nullable
        HUDComponent widgetFor;

        @Nullable
        @Override
        public ModularUI userWidget(HUDComponent component) {
            askedFor = component;
            return null;
        }

        @Override
        public boolean setWidget(HUDComponent component, @Nullable UI widget) {
            widgetFor = component;
            return true;
        }

        @Override
        public boolean isWidgetVisible(HUDComponent component) {
            return true;
        }

        @Override
        public List<ResourceLocation> guiLayers() {
            return List.of();
        }
    }
}
