package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorOps;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyBag;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyType;
import com.lowdragmc.entitystudio.gui.editor.ESPrefabProject;
import com.lowdragmc.entitystudio.gui.editor.resource.StateTreeResource;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeDocument;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponent;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * <b>A state tree component's parameters in the Inspector</b> (doc 52 §3.8, S1c-3c) — Unreal's {@code FStateTreeReference}
 * details: a prefab whose object runs a tree with a Speed parameter shows it under the component, the asset's value and not
 * to be edited until its override switch is on; switched on, it is the component's, edited in its row; each change one undo
 * step; switched off, the asset's again.
 */
@LDLRegisterClient(name = "es_state_tree_component", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class StateTreeComponentScenario implements UIScenario {

    private static final String TREE = "ScenarioComponentTree";
    private static final String TREE_PATH = "es.st_component.tree_path";
    private static final String PREFAB = "es.st_component.prefab";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "state_tree").guiScale(2).scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.step("write a tree with a Speed of 1.5, and a prefab running it", ctx -> {
            var provider = EsUiTest.fileProvider(StateTreeResource.INSTANCE);
            ctx.require("a tree provider", provider != null);
            StateTreeEditorData data = StateTreeCodec.read(StateTreeDocument.newPayload());
            data.rootParameters.add("Speed", float.class);
            data.rootParameters.set("Speed", 1.5f);
            IResourcePath path = provider.createSubPath(TREE);
            provider.addResource(path, StateTreeCodec.write(data));
            ctx.put(TREE_PATH, path);
            ESObject thinker = new ESObject("Thinker");
            StateTreeComponent component = new StateTreeComponent();
            component.setStateTree(EsUiTest.firstRef(StateTreeResource.INSTANCE, TREE));
            thinker.addComponent(component);
            ctx.put(PREFAB, EsFixtures.writePrefab("uitest_state_tree_component", thinker));
        });
        s.step("open the prefab", ctx -> {
            var file = PrefabLoader.fileFor(ctx.get(PREFAB));
            try {
                EsUiTest.editor(ctx).loadProject(ESPrefabProject.TYPE.loadProjectFromFile(file), file);
            } catch (Exception e) {
                ctx.require("the prefab opened: " + e, false);
            }
        }).settleMs(300);
        // the project open asks whether to save it first — "no", answered when it is asked, however late it comes
        s.step("not saving the open project, until the prefab is in", ctx -> {
            for (var button : ctx.query().select(".__reject-button__").list()) {
                var bounds = ElementBounds.of(button.element());
                ctx.input().mouseDown(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
                ctx.input().mouseUp(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
            }
            if (component(ctx) == null) {
                ctx.repeat("the prefab to come in");
            }
        });
        s.waitUntil("the prefab in the editor", ctx -> component(ctx) != null && ctx.query().type(Dialog.class).count() == 0)
                .step("select the Thinker", ctx -> EsUiTest.editor(ctx).hierarchyView.select(EsUiTest.editor(ctx)
                        .prefabRoot()))
                .waitUntil("its component shown", ctx -> ctx.exists("#es_component_icon_state_tree"));

        s.group("Speed under the component: the asset's 1.5 until overridden, then the component's; each change a step", g -> {
            g.step("open the component's rows if they are folded", ctx -> {
                if (!ctx.exists("#es_st_override_switch_Speed")
                        || ElementBounds.of(ctx.el("#es_st_override_switch_Speed").element()).width() <= 0) {
                    var bounds = ElementBounds.of(ctx.el("#es_component_icon_state_tree").element());
                    ctx.input().mouseDown(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
                    ctx.input().mouseUp(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
                }
            });
            g.waitUntil("Speed's row and its switch", ctx -> ctx.exists("#es_st_override_switch_Speed")
                            && ElementBounds.of(toggle(ctx).toggleButton).width() > 0)
                    .check("the asset's value shown", ctx -> Float.valueOf(1.5f).equals(speedRow(ctx).getValue()))
                    .check("not overridden: not to be edited", ctx -> !toggle(ctx).isOn()
                            && !speedRow(ctx).inlineContainer.isActive())
                    .check("Run on Clients Too there, off", ctx -> !component(ctx).runsOnClients())
                    .screenshot("st_component_01");
            EsUiTest.clickPoint(g, "switch the override on", ctx -> center(toggle(ctx).toggleButton));
            g.waitUntil("overridden with the asset's value", ctx -> overriddenSpeed(ctx) != null
                            && Float.valueOf(1.5f).equals(overriddenSpeed(ctx).value()))
                    .waitUntil("its value open to edit", ctx -> speedRow(ctx).inlineContainer.isActive())
                    .step("type 4", ctx -> speedRow(ctx).textField.setText("4", true))
                    .check("the component's Speed 4, a float", ctx -> Float.valueOf(4f).equals(overriddenSpeed(ctx).value()));
            g.step("out of the field", ctx -> speedRow(ctx).textField.blur());
            g.key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL)
                    .waitUntil("undone: 1.5 again, still overridden, its row saying so", ctx -> overriddenSpeed(ctx) != null
                            && Float.valueOf(1.5f).equals(overriddenSpeed(ctx).value())
                            && Float.valueOf(1.5f).equals(speedRow(ctx).getValue()))
                    .key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL)
                    .waitUntil("undone: not overridden", ctx -> overriddenSpeed(ctx) == null && !toggle(ctx).isOn())
                    .key(GLFW.GLFW_KEY_Y, Keys.MOD_CONTROL)
                    .waitUntil("redone: overridden", ctx -> overriddenSpeed(ctx) != null)
                    .key(GLFW.GLFW_KEY_Y, Keys.MOD_CONTROL)
                    .waitUntil("redone: the 4, its row saying so", ctx -> overriddenSpeed(ctx) != null
                            && Float.valueOf(4f).equals(overriddenSpeed(ctx).value())
                            && Float.valueOf(4f).equals(speedRow(ctx).getValue()));
            g.waitUntil("its switch shows it", ctx -> toggle(ctx).isOn());
            EsUiTest.clickPoint(g, "switch the override off", ctx -> center(toggle(ctx).toggleButton));
            g.waitUntil("the asset's value again, not the 4", ctx -> overriddenSpeed(ctx) == null
                    && Float.valueOf(1.5f).equals(speedRow(ctx).getValue()));
        });

        // Unreal's details sync and refresh on OnPostCompile: ours on the asset saved over — what the component runs
        s.group("the tree saved over: the rows follow without selecting again, an override synced to its parameter", g -> {
            g.step("override Speed with 4", ctx -> ctx.require("overridden",
                    component(ctx).setParameterOverride("Speed", 4f)));
            g.step("save the tree with Speed an int and a Range of 3.5", ctx -> saveTree(ctx, data -> {
                StateTreeEditorOps.retypeParameter(data.rootParameters, "Speed", StateTreePropertyType.of(int.class));
                data.rootParameters.add("Range", float.class);
                data.rootParameters.set("Range", 3.5f);
            }));
            g.waitUntil("Range's row came up", ctx -> ctx.exists("#es_st_override_switch_Range"))
                    .check("Speed's override follows its parameter: the int 4", ctx -> overriddenSpeed(ctx) != null
                            && overriddenSpeed(ctx).type().equals(StateTreePropertyType.of(int.class))
                            && Integer.valueOf(4).equals(overriddenSpeed(ctx).value()))
                    .waitUntil("its row says 4", ctx -> ctx.exists("#es_st_override_Speed")
                            && Integer.valueOf(4).equals(speedRow(ctx).getValue()));
            g.step("save the tree with no parameters", ctx -> saveTree(ctx, data -> data.rootParameters.clear()));
            g.waitUntil("no rows, no Parameters group", ctx -> !ctx.exists("#es_st_override_switch_Range")
                    && !ctx.el("#es_st_component_parameters").element().isDisplayed());
            g.step("save the tree with a Range again", ctx -> saveTree(ctx, data -> data.rootParameters.add("Range",
                    float.class)));
            g.waitUntil("the group back with its row", ctx -> ctx.exists("#es_st_override_switch_Range")
                    && ctx.el("#es_st_component_parameters").element().isDisplayed());
        });

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("delete the prefab and the tree this wrote", ctx -> {
            ResourceLocation prefab = ctx.get(PREFAB);
            if (prefab != null) {
                java.io.File file = PrefabLoader.fileFor(prefab);
                if (file.isFile() && !file.delete()) {
                    ctx.log("could not delete " + file);
                }
            }
            var provider = EsUiTest.fileProvider(StateTreeResource.INSTANCE);
            if (provider != null && ctx.get(TREE_PATH) != null) {
                provider.removeResource(ctx.get(TREE_PATH));
            }
        });
    }

    /** The tree changed and saved over, as the State Tree editor's Save does. */
    private static void saveTree(TestContext ctx, java.util.function.Consumer<StateTreeEditorData> change) {
        var provider = EsUiTest.fileProvider(StateTreeResource.INSTANCE);
        IResourcePath path = ctx.get(TREE_PATH);
        ctx.require("the tree there", provider != null && path != null && provider.getResource(path) != null);
        StateTreeEditorData data = StateTreeCodec.read(provider.getResource(path));
        change.accept(data);
        ctx.require("saved", provider.addResource(path, StateTreeCodec.write(data)));
    }

    @Nullable
    private static StateTreeComponent component(TestContext ctx) {
        ESObject root = EsUiTest.editor(ctx).prefabRoot();
        return root == null ? null : root.getComponent(StateTreeComponent.class);
    }

    @Nullable
    private static StateTreePropertyBag.Entry overriddenSpeed(TestContext ctx) {
        for (StateTreePropertyBag.Entry entry : component(ctx).parameterOverrides()) {
            if (entry.name().equals("Speed")) {
                return entry;
            }
        }
        return null;
    }

    private static Toggle toggle(TestContext ctx) {
        return ((BooleanConfigurator) ctx.el("#es_st_override_switch_Speed").element()).toggle;
    }

    private static NumberConfigurator speedRow(TestContext ctx) {
        return (NumberConfigurator) ctx.el("#es_st_override_Speed").element();
    }

    private static float[] center(com.lowdragmc.lowdraglib2.gui.ui.UIElement element) {
        return new float[]{element.getPositionX() + element.getSizeWidth() / 2f,
                element.getPositionY() + element.getSizeHeight() / 2f};
    }
}
