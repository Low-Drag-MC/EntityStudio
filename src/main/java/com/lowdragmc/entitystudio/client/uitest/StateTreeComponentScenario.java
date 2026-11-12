package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorOps;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyBag;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyType;
import com.lowdragmc.entitystudio.gui.editor.ESPrefabProject;
import com.lowdragmc.entitystudio.gui.editor.resource.DraggedAsset;
import com.lowdragmc.entitystudio.gui.editor.resource.StateTreeResource;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeDocument;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESRegistries;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponent;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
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
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * <b>A state tree component's parameters in the Inspector</b> (doc 52 §3.8) — Unreal's {@code FStateTreeReference} details:
 * a tree's Speed parameter shows under the component with the asset's value, not to be edited until its override switch is
 * on; switched on, it is the component's, edited in its row, each change one undo step; switched off, the asset's again.
 * An object or a component parameter is pointed at by dragging — an object off the Hierarchy, a component off its bar.
 * Then the linked state tree overrides (doc 52 §4.19.9), Unreal's array of rows — a tag, a tree, the tree's parameters with
 * their switches — with +, the empty button, the row's Insert / Delete / Duplicate, its tag picked naming it, and a tree of
 * a kind this build does not know refused; each a step.
 */
@LDLRegisterClient(
        name = "es_state_tree_component",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class StateTreeComponentScenario implements UIScenario {

    private static final String TREE = "ScenarioComponentTree";
    private static final String TREE_PATH = "es.st_component.tree_path";
    private static final String LINKED = "ScenarioComponentLinkedTree";
    private static final String LINKED_PATH = "es.st_component.linked_path";
    private static final String UNKNOWN_KIND = "ScenarioComponentUnknownKindTree";
    private static final String UNKNOWN_KIND_PATH = "es.st_component.unknown_kind_path";
    /** The tag picked for a row of the linked state tree overrides — typed, as an author may before declaring it. */
    private static final String ROW_TAG = "scenario.pounce";

    private static final String PREFAB = "es.st_component.prefab";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "state_tree")
                .guiScale(2)
                .scenarioTimeoutMs(120_000)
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
            thinker.addChild(new ESObject("Eye"));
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
                })
                .settleMs(300);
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
        s.waitUntil(
                        "the prefab in the editor",
                        ctx -> component(ctx) != null
                                && ctx.query().type(Dialog.class).count() == 0)
                .step("select the Thinker", ctx -> EsUiTest.editor(ctx)
                        .hierarchyView
                        .select(EsUiTest.editor(ctx).prefabRoot()))
                .waitUntil("its component shown", ctx -> ctx.exists("#es_component_icon_state_tree"));

        s.group(
                "Speed under the component: the asset's 1.5 until overridden, then the component's; each change a step",
                g -> {
                    g.step("open the component's rows if they are folded", ctx -> {
                        if (!ctx.exists("#es_st_override_switch_Speed")
                                || ElementBounds.of(ctx.el("#es_st_override_switch_Speed")
                                                        .element())
                                                .width()
                                        <= 0) {
                            var bounds = ElementBounds.of(
                                    ctx.el("#es_component_icon_state_tree").element());
                            ctx.input().mouseDown(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
                            ctx.input().mouseUp(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
                        }
                    });
                    g.waitUntil(
                                    "Speed's row and its switch",
                                    ctx -> ctx.exists("#es_st_override_switch_Speed")
                                            && ElementBounds.of(toggle(ctx).toggleButton)
                                                            .width()
                                                    > 0)
                            .check("the asset's value shown", ctx -> Float.valueOf(1.5f)
                                    .equals(speedRow(ctx).getValue()))
                            .check(
                                    "not overridden: not to be edited",
                                    ctx -> !toggle(ctx).isOn()
                                            && !speedRow(ctx).inlineContainer.isActive())
                            .check("Run on Clients Too there, off", ctx -> !component(ctx)
                                    .runsOnClients())
                            .screenshot("st_component_01");
                    EsUiTest.clickPoint(g, "switch the override on", ctx -> center(toggle(ctx).toggleButton));
                    g.waitUntil(
                                    "overridden with the asset's value",
                                    ctx -> overriddenSpeed(ctx) != null
                                            && Float.valueOf(1.5f)
                                                    .equals(overriddenSpeed(ctx).value()))
                            .waitUntil(
                                    "its value open to edit",
                                    ctx -> speedRow(ctx).inlineContainer.isActive())
                            .step("type 4", ctx -> speedRow(ctx).textField.setText("4", true))
                            .check("the component's Speed 4, a float", ctx -> Float.valueOf(4f)
                                    .equals(overriddenSpeed(ctx).value()));
                    g.step("out of the field", ctx -> speedRow(ctx).textField.blur());
                    g.key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL)
                            .waitUntil(
                                    "undone: 1.5 again, still overridden, its row saying so",
                                    ctx -> overriddenSpeed(ctx) != null
                                            && Float.valueOf(1.5f)
                                                    .equals(overriddenSpeed(ctx).value())
                                            && Float.valueOf(1.5f)
                                                    .equals(speedRow(ctx).getValue()))
                            .key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL)
                            .waitUntil(
                                    "undone: not overridden",
                                    ctx -> overriddenSpeed(ctx) == null
                                            && !toggle(ctx).isOn())
                            .key(GLFW.GLFW_KEY_Y, Keys.MOD_CONTROL)
                            .waitUntil("redone: overridden", ctx -> overriddenSpeed(ctx) != null)
                            .key(GLFW.GLFW_KEY_Y, Keys.MOD_CONTROL)
                            .waitUntil(
                                    "redone: the 4, its row saying so",
                                    ctx -> overriddenSpeed(ctx) != null
                                            && Float.valueOf(4f)
                                                    .equals(overriddenSpeed(ctx).value())
                                            && Float.valueOf(4f)
                                                    .equals(speedRow(ctx).getValue()));
                    g.waitUntil("its switch shows it", ctx -> toggle(ctx).isOn())
                            .waitUntil(
                                    "the 4 not the asset's: its reset arrow shown",
                                    ctx -> ctx.exists("#es_st_override_reset_Speed")
                                            && ctx.el("#es_st_override_reset_Speed")
                                                    .element()
                                                    .isDisplayed())
                            .screenshot("st_component_01_reset");
                    EsUiTest.clickPoint(
                            g,
                            "reset it",
                            ctx -> center(ctx.el("#es_st_override_reset_Speed").element()));
                    g.waitUntil(
                                    "the asset's 1.5, still overridden, the arrow gone",
                                    ctx -> overriddenSpeed(ctx) != null
                                            && Float.valueOf(1.5f)
                                                    .equals(overriddenSpeed(ctx).value())
                                            && toggle(ctx).isOn()
                                            && !ctx.el("#es_st_override_reset_Speed")
                                                    .element()
                                                    .isDisplayed())
                            .key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL)
                            .waitUntil(
                                    "the reset a step of its own: undone, the 4",
                                    ctx -> overriddenSpeed(ctx) != null
                                            && Float.valueOf(4f)
                                                    .equals(overriddenSpeed(ctx).value()));
                    EsUiTest.clickPoint(g, "switch the override off", ctx -> center(toggle(ctx).toggleButton));
                    g.waitUntil(
                            "the asset's value again, not the 4",
                            ctx -> overriddenSpeed(ctx) == null
                                    && Float.valueOf(1.5f).equals(speedRow(ctx).getValue()));
                });

        // Unreal's details sync and refresh on OnPostCompile: ours on the asset saved over — what the component runs
        s.group(
                "the tree saved over: the rows follow without selecting again, an override synced to its parameter",
                g -> {
                    g.step(
                            "override Speed with 4",
                            ctx -> ctx.require("overridden", component(ctx).setParameterOverride("Speed", 4f)));
                    g.step(
                            "save the tree with Speed an int and a Range of 3.5",
                            ctx -> saveTree(ctx, data -> {
                                StateTreeEditorOps.retypeParameter(
                                        data.rootParameters, "Speed", StateTreePropertyType.of(int.class));
                                data.rootParameters.add("Range", float.class);
                                data.rootParameters.set("Range", 3.5f);
                            }));
                    g.waitUntil("Range's row came up", ctx -> ctx.exists("#es_st_override_switch_Range"))
                            .check(
                                    "Speed's override follows its parameter: the int 4",
                                    ctx -> overriddenSpeed(ctx) != null
                                            && overriddenSpeed(ctx).type().equals(StateTreePropertyType.of(int.class))
                                            && Integer.valueOf(4)
                                                    .equals(overriddenSpeed(ctx).value()))
                            .waitUntil(
                                    "its row says 4",
                                    ctx -> ctx.exists("#es_st_override_Speed")
                                            && Integer.valueOf(4)
                                                    .equals(speedRow(ctx).getValue()));
                    g.step(
                            "save the tree with no parameters",
                            ctx -> saveTree(ctx, data -> data.rootParameters.clear()));
                    g.waitUntil(
                            "no rows, no Parameters group",
                            ctx -> !ctx.exists("#es_st_override_switch_Range")
                                    && !ctx.el("#es_st_component_parameters")
                                            .element()
                                            .isDisplayed());
                    g.step(
                            "save the tree with a Range again",
                            ctx -> saveTree(ctx, data -> data.rootParameters.add("Range", float.class)));
                    g.waitUntil(
                            "the group back with its row",
                            ctx -> ctx.exists("#es_st_override_switch_Range")
                                    && ctx.el("#es_st_component_parameters")
                                            .element()
                                            .isDisplayed());
                });

        // doc 52 §4.1.1, ruling 1: what the tree asset cannot point at, each component points at in its own prefab
        s.group(
                "an object and a component parameter: the Eye dragged off the Hierarchy, the component off its bar — each kept"
                        + " as a reference to it",
                g -> {
                    g.step(
                            "save the tree with an object and a component parameter",
                            ctx -> saveTree(ctx, data -> {
                                data.rootParameters.add("Target", ESObject.class);
                                data.rootParameters.add("Brain", StateTreeComponent.class);
                            }));
                    g.waitUntil(
                            "their rows came up",
                            ctx -> ctx.exists("#es_st_override_switch_Target")
                                    && ctx.exists("#es_st_override_switch_Brain"));
                    EsUiTest.clickPoint(g, "override Target", ctx -> center(toggleOf(ctx, "Target").toggleButton));
                    EsUiTest.clickPoint(g, "override Brain", ctx -> center(toggleOf(ctx, "Brain").toggleButton));
                    g.waitUntil(
                                    "both overridden",
                                    ctx -> override(ctx, "Target") != null && override(ctx, "Brain") != null)
                            .waitUntil("the Eye in the Hierarchy", ctx -> ctx.exists("#es_hier_Eye"));
                    EsUiTest.drag(
                            g,
                            "the Eye onto Target",
                            EsUiTest.at("#es_hier_Eye"),
                            EsUiTest.at("#es_st_override_Target"));
                    g.waitUntil(
                            "Target: the Eye, kept as a reference to it",
                            ctx -> override(ctx, "Target").value() instanceof ESObjectRef ref
                                    && ref.resolve(EsUiTest.editor(ctx).prefabRoot()) == eye(ctx));
                    EsUiTest.drag(
                            g,
                            "the component's bar onto Brain",
                            EsUiTest.at("#es_component_label_state_tree"),
                            EsUiTest.at("#es_st_override_Brain"));
                    g.waitUntil(
                                    "Brain: the component itself, kept as a reference to it",
                                    ctx -> override(ctx, "Brain").value() instanceof ESComponentRef ref
                                            && ref.resolve(EsUiTest.editor(ctx).prefabRoot()) == component(ctx))
                            .screenshot("st_component_02_references");
                });

        // Unreal's LinkedStateTreeOverrides in Details (StateTreeReferenceOverridesDetails.cpp): a row each — tag,
        // tree, the
        // tree's parameters with their switches — the array's + and its element menu
        s.group(
                "Linked State Tree Overrides: + adds a row; a tree dropped on it brings its parameters, each with its switch;"
                        + " the row's menu deletes it; each a step",
                g -> {
                    g.step("write a second tree, with a Range of 2", ctx -> {
                        var provider = EsUiTest.fileProvider(StateTreeResource.INSTANCE);
                        StateTreeEditorData linked = StateTreeCodec.read(StateTreeDocument.newPayload());
                        linked.rootParameters.add("Range", float.class);
                        linked.rootParameters.set("Range", 2f);
                        IResourcePath path = provider.createSubPath(LINKED);
                        provider.addResource(path, StateTreeCodec.write(linked));
                        ctx.put(LINKED_PATH, path);
                    });
                    g.waitUntil(
                            "the table's +",
                            ctx -> ctx.exists("#es_st_linked_override_add")
                                    && ElementBounds.of(ctx.el("#es_st_linked_override_add")
                                                            .element())
                                                    .width()
                                            > 0);
                    EsUiTest.clickPoint(g, "+", EsUiTest.at("#es_st_linked_override_add"));
                    g.waitUntil(
                                    "a row: no tag, no tree",
                                    ctx -> linkedRows(ctx).size() == 1
                                            && linkedRows(ctx)
                                                    .getCompound(0)
                                                    .getString("tree")
                                                    .isEmpty()
                                            && ctx.exists("#es_st_linked_override_0"))
                            .key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL)
                            .waitUntil("one undo: none", ctx -> linkedRows(ctx).isEmpty())
                            .key(GLFW.GLFW_KEY_Y, Keys.MOD_CONTROL)
                            .waitUntil(
                                    "redone",
                                    ctx -> linkedRows(ctx).size() == 1 && ctx.exists("#es_st_linked_override_0"))
                            .step("arm a drag of the second tree", ctx -> {
                                IResourcePath path = ctx.get(LINKED_PATH);
                                EsUiTest.armObjectDrag(
                                        ctx,
                                        new DraggedAsset(
                                                EsUiTest.fileProvider(StateTreeResource.INSTANCE)
                                                        .getResource(path),
                                                path),
                                        LINKED);
                            });
                    EsUiTest.drag(g, "drop it on the row's State Tree", EsUiTest.at(EsUiTest.DRAG_SOURCE), ctx -> {
                        List<UIElement> boxes = EsUiTest.descendantsWithIdPrefix(
                                ctx.el("#es_st_linked_override_0").element(), "es_asset_pick");
                        ctx.require("the row's State Tree", !boxes.isEmpty());
                        return center(boxes.getFirst());
                    });
                    g.waitUntil(
                            "the row's tree, its Range under it with a switch",
                            ctx -> linkedRows(ctx).size() == 1
                                    && linkedRows(ctx)
                                            .getCompound(0)
                                            .getString("tree")
                                            .equals(((IResourcePath) ctx.get(LINKED_PATH)).getPathWithType())
                                    && ctx.exists("#es_st_override_switch_linked_0_Range"));
                    EsUiTest.clickPoint(
                            g,
                            "override Range",
                            ctx -> center(((BooleanConfigurator) ctx.el("#es_st_override_switch_linked_0_Range")
                                            .element())
                                    .toggle
                                    .toggleButton));
                    g.waitUntil(
                                    "Range overridden on the row, at the tree's 2",
                                    ctx -> linkedRows(ctx).size() == 1
                                            && linkedRows(ctx)
                                                    .getCompound(0)
                                                    .getCompound("parameters")
                                                    .toString()
                                                    .contains("Range"))
                            .screenshot("st_component_03_linked_overrides");
                    EsUiTest.rightClickPoint(
                            g,
                            "the row's menu",
                            ctx -> center(((ConfiguratorGroup)
                                            ctx.el("#es_st_linked_override_0").element())
                                    .lineContainer));
                    EsUiTest.clickMenuLeaf(g, "Delete", "Delete");
                    g.waitUntil("deleted", ctx -> linkedRows(ctx).isEmpty() && !ctx.exists("#es_st_linked_override_0"));
                    // the menu gone, nothing has the keys: a click in the editor gives them back, as an author's would
                    EsUiTest.clickPoint(g, "the Thinker in the Hierarchy", EsUiTest.at("#es_hier_Thinker"));
                    g.key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL)
                            .waitUntil(
                                    "one undo: back, its tree with it, its Range at the tree's 2",
                                    ctx -> linkedRows(ctx).size() == 1
                                            && !linkedRows(ctx)
                                                    .getCompound(0)
                                                    .getString("tree")
                                                    .isEmpty()
                                            && Float.valueOf(2f).equals(rowParameter(ctx, 0, "Range")));
                });

        // the rest of Unreal's array: the element's tag (its row named by it), Duplicate, Insert, the empty button
        s.group(
                "the row's tag picked names the row; Duplicate copies the row, Insert puts a blank one before it, the empty"
                        + " button takes them all; each a step; a tree of a kind this build does not know refused",
                g -> {
                    EsUiTest.clickPoint(g, "open the row's tag picker", ctx -> center(tagField(ctx, 0)));
                    g.awaitElement("#es_tag_picker_search")
                            .typeInto("#es_tag_picker_search", ROW_TAG)
                            .waitUntil(
                                    "the typed tag offered",
                                    ctx -> ctx.exists("#es_tag_found_" + ROW_TAG.replace('.', '_')));
                    EsUiTest.doubleClick(g, "choose it", EsUiTest.at("#es_tag_found_" + ROW_TAG.replace('.', '_')));
                    g.waitUntil(
                            "the row's tag, and the row named by it",
                            ctx -> linkedRows(ctx).size() == 1
                                    && ROW_TAG.equals(
                                            linkedRows(ctx).getCompound(0).getString("tag"))
                                    && ctx.exists("#es_st_linked_override_0")
                                    && EsUiTest.textOf(((ConfiguratorGroup) ctx.el("#es_st_linked_override_0")
                                                            .element())
                                                    .lineContainer)
                                            .contains(ROW_TAG));
                    EsUiTest.clickPoint(g, "the Thinker in the Hierarchy", EsUiTest.at("#es_hier_Thinker"));
                    g.key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL)
                            .waitUntil("one undo: no tag", ctx -> linkedRows(ctx)
                                    .getCompound(0)
                                    .getString("tag")
                                    .isEmpty())
                            .key(GLFW.GLFW_KEY_Y, Keys.MOD_CONTROL)
                            .waitUntil(
                                    "redone",
                                    ctx -> ROW_TAG.equals(linkedRows(ctx)
                                                    .getCompound(0)
                                                    .getString("tag"))
                                            && ctx.exists("#es_st_linked_override_0"));

                    EsUiTest.rightClickPoint(
                            g,
                            "the row's menu",
                            ctx -> center(((ConfiguratorGroup)
                                            ctx.el("#es_st_linked_override_0").element())
                                    .lineContainer));
                    EsUiTest.clickMenuLeaf(g, "Duplicate", "Duplicate");
                    g.waitUntil("two rows, the copy after it: its tag, its tree, its Range at 2", ctx -> {
                        ListTag rows = linkedRows(ctx);
                        return rows.size() == 2
                                && ROW_TAG.equals(rows.getCompound(1).getString("tag"))
                                && rows.getCompound(1)
                                        .getString("tree")
                                        .equals(rows.getCompound(0).getString("tree"))
                                && Float.valueOf(2f).equals(rowParameter(ctx, 1, "Range"))
                                && ctx.exists("#es_st_override_switch_linked_1_Range");
                    });
                    EsUiTest.clickPoint(
                            g,
                            "the copy's Range switched off",
                            ctx -> center(((BooleanConfigurator) ctx.el("#es_st_override_switch_linked_1_Range")
                                            .element())
                                    .toggle
                                    .toggleButton));
                    g.waitUntil(
                            "off on the copy only: the copy is its own",
                            ctx -> rowParameter(ctx, 1, "Range") == null
                                    && Float.valueOf(2f).equals(rowParameter(ctx, 0, "Range")));
                    EsUiTest.clickPoint(g, "the Thinker in the Hierarchy", EsUiTest.at("#es_hier_Thinker"));
                    g.key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL)
                            .waitUntil("one undo: the copy's Range on again", ctx -> Float.valueOf(2f)
                                    .equals(rowParameter(ctx, 1, "Range")))
                            .key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL)
                            .waitUntil(
                                    "one more: no copy", ctx -> linkedRows(ctx).size() == 1);

                    EsUiTest.rightClickPoint(
                            g,
                            "the row's menu",
                            ctx -> center(((ConfiguratorGroup)
                                            ctx.el("#es_st_linked_override_0").element())
                                    .lineContainer));
                    EsUiTest.clickMenuLeaf(g, "Insert", "Insert");
                    g.waitUntil("a blank row before it", ctx -> {
                        ListTag rows = linkedRows(ctx);
                        return rows.size() == 2
                                && rows.getCompound(0).getString("tag").isEmpty()
                                && rows.getCompound(0).getString("tree").isEmpty()
                                && ROW_TAG.equals(rows.getCompound(1).getString("tag"))
                                && ctx.exists("#es_st_linked_override_1");
                    });
                    g.step("write a tree of a kind this build does not know", ctx -> {
                                var provider = EsUiTest.fileProvider(StateTreeResource.INSTANCE);
                                CompoundTag payload = StateTreeDocument.newPayload();
                                payload.getCompound("schema").putString("type", "estest:no_such_kind");
                                IResourcePath path = provider.createSubPath(UNKNOWN_KIND);
                                provider.addResource(path, payload);
                                ctx.put(UNKNOWN_KIND_PATH, path);
                            })
                            .step("arm a drag of it", ctx -> {
                                IResourcePath path = ctx.get(UNKNOWN_KIND_PATH);
                                EsUiTest.armObjectDrag(
                                        ctx,
                                        new DraggedAsset(
                                                EsUiTest.fileProvider(StateTreeResource.INSTANCE)
                                                        .getResource(path),
                                                path),
                                        UNKNOWN_KIND);
                            });
                    EsUiTest.drag(
                            g, "drop it on the blank row's State Tree", EsUiTest.at(EsUiTest.DRAG_SOURCE), ctx -> {
                                List<UIElement> boxes = EsUiTest.descendantsWithIdPrefix(
                                        ctx.el("#es_st_linked_override_0").element(), "es_asset_pick");
                                ctx.require("the row's State Tree", !boxes.isEmpty());
                                return center(boxes.getFirst());
                            });
                    // nothing to wait for: a few ticks for a drop that would land, then the row read
                    g.ticks(5)
                            .check(
                                    "refused: the blank row has no tree",
                                    ctx -> linkedRows(ctx).size() == 2
                                            && linkedRows(ctx)
                                                    .getCompound(0)
                                                    .getString("tree")
                                                    .isEmpty())
                            .screenshot("st_component_04_linked_rows");

                    EsUiTest.clickPoint(g, "the empty button", EsUiTest.at("#es_st_linked_override_empty"));
                    g.waitUntil("no rows", ctx -> linkedRows(ctx).isEmpty() && !ctx.exists("#es_st_linked_override_0"));
                    EsUiTest.clickPoint(g, "the Thinker in the Hierarchy", EsUiTest.at("#es_hier_Thinker"));
                    g.key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL)
                            .waitUntil(
                                    "one undo: both back",
                                    ctx -> linkedRows(ctx).size() == 2
                                            && ROW_TAG.equals(linkedRows(ctx)
                                                    .getCompound(1)
                                                    .getString("tag")));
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
            if (provider != null && ctx.get(LINKED_PATH) != null) {
                provider.removeResource(ctx.get(LINKED_PATH));
            }
            if (provider != null && ctx.get(UNKNOWN_KIND_PATH) != null) {
                provider.removeResource(ctx.get(UNKNOWN_KIND_PATH));
            }
        });
    }

    /** The component's linked state tree overrides as it saves them: a row each. */
    private static ListTag linkedRows(TestContext ctx) {
        CompoundTag saved = (CompoundTag) component(ctx).serializeAdditionalNBT(ESRegistries.lookup());
        return saved.getList("linked", Tag.TAG_COMPOUND);
    }

    /** The value row {@code row} of the linked state tree overrides sets {@code parameter} to, or null for none set. */
    @Nullable
    private static Object rowParameter(TestContext ctx, int row, String parameter) {
        ListTag rows = linkedRows(ctx);
        if (row >= rows.size()) {
            return null;
        }
        StateTreePropertyBag set = new StateTreePropertyBag();
        StateTreeCodec.readOverrides(rows.getCompound(row).getCompound("parameters"), set);
        StateTreePropertyBag.Entry entry = set.entry(parameter);
        return entry == null ? null : entry.value();
    }

    /** The tag field of row {@code row} of the linked state tree overrides. */
    private static UIElement tagField(TestContext ctx, int row) {
        List<UIElement> fields = EsUiTest.descendantsWithIdPrefix(
                ctx.el("#es_st_linked_override_" + row).element(), "es_tag_field");
        ctx.require("the row's State Tag", !fields.isEmpty());
        return fields.getFirst();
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
        return override(ctx, "Speed");
    }

    @Nullable
    private static StateTreePropertyBag.Entry override(TestContext ctx, String parameter) {
        for (StateTreePropertyBag.Entry entry : component(ctx).parameterOverrides()) {
            if (entry.name().equals(parameter)) {
                return entry;
            }
        }
        return null;
    }

    @Nullable
    private static ESObject eye(TestContext ctx) {
        for (ESObject child : EsUiTest.editor(ctx).prefabRoot().childObjects()) {
            if ("Eye".equals(child.name())) {
                return child;
            }
        }
        return null;
    }

    private static Toggle toggle(TestContext ctx) {
        return toggleOf(ctx, "Speed");
    }

    private static Toggle toggleOf(TestContext ctx, String parameter) {
        return ((BooleanConfigurator)
                        ctx.el("#es_st_override_switch_" + parameter).element())
                .toggle;
    }

    private static NumberConfigurator speedRow(TestContext ctx) {
        return (NumberConfigurator) ctx.el("#es_st_override_Speed").element();
    }

    private static float[] center(com.lowdragmc.lowdraglib2.gui.ui.UIElement element) {
        return new float[] {
            element.getPositionX() + element.getSizeWidth() / 2f, element.getPositionY() + element.getSizeHeight() / 2f
        };
    }
}
