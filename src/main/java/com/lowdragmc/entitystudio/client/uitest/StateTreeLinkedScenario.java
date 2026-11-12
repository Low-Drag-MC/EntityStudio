package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.statetree.PropertyBindingPath;
import com.lowdragmc.entitystudio.core.statetree.StateTreeDelayTask;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorBindings;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorOps;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyBag;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeStateLink;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionBehavior;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator;
import com.lowdragmc.entitystudio.gui.editor.resource.DraggedAsset;
import com.lowdragmc.entitystudio.gui.editor.resource.StateTreeResource;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeDocument;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeEditorView;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * <b>Linked states in the State Tree editor</b> (doc 52 §4.19.6, 2c-2 / 2c-3): the Type row offering them; a Linked Asset
 * state's tree in its row, the States row and the Outliner; its parameters the tree's root parameters, a fixed layout, each
 * with its override switch; the switch's own undo step, the binding it takes away; the warning that a binding stops the
 * override; the picker (Create New, Edit, Clear, the trees of this kind only); a tree linking itself refused by the compile;
 * Find looking into the linked trees, each once — one linked twice, the tree searched linked back — its Copy writing a linked
 * tree by its own path; a tree saved under it followed; a Linked state's parameters its subtree's, an override kept across a
 * rename.
 */
@LDLRegisterClient(
        name = "es_state_tree_linked",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class StateTreeLinkedScenario implements UIScenario {

    private static final String PARENT = "ScenarioLinkedParent";
    private static final String CHILD = "ScenarioLinkedChild";
    private static final String CHILD_TWO = "ScenarioLinkedChildTwo";
    private static final String OTHER_KIND = "ScenarioLinkedOtherKind";
    /** Linked twice by the child, linking the second tree and the tree linking them all — for Find. */
    private static final String HUB = "ScenarioLinkedFindHub";

    private static final String HUB_PATH = "es.st_linked.hub";
    private static final String PARENT_PATH = "es.st_linked.parent";
    private static final String CHILD_PATH = "es.st_linked.child";
    private static final String CHILD_TWO_PATH = "es.st_linked.child_two";
    private static final String OTHER_PATH = "es.st_linked.other";
    private static final String STEPS = "es.st_linked.steps";
    private static final String VERSION = "es.st_linked.version";
    private static final String FOLDED = "es.st_linked.folded";
    /** A kind of tree this game does not have: the picker must not offer it. */
    private static final String OTHER_SCHEMA = "es_scenario:other_kind";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "state_tree")
                .guiScale(2)
                .scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.step("write the trees, and open the one linking them", ctx -> {
            IResourceProvider<CompoundTag> provider = EsUiTest.fileProvider(StateTreeResource.INSTANCE);
            ctx.require("the library's state tree folder", provider != null);
            // a run killed half way leaves its new tree: this one's Create New must find the name free
            File made = newTreeFile(provider);
            if (made.isFile()) {
                provider.removeResource(new FilePath(made));
            }
            StateTreeEditorData child = StateTreeCodec.read(StateTreeDocument.newPayload());
            child.rootParameters.add("Speed", float.class);
            child.rootParameters.set("Speed", 2.5f);
            child.rootParameters.add("Label", String.class);
            child.rootParameters.set("Label", "child");
            child.subTrees.getFirst().addChildState("Pounce");
            // for Find: the child links a hub twice; the hub links the second tree, and the tree linking them all
            String hubRef = provider.createSubPath(HUB).getPathWithType();
            child.subTrees.getFirst().addChildState("Hub A", StateType.LINKED_ASSET).linkedAsset = hubRef;
            child.subTrees.getFirst().addChildState("Hub B", StateType.LINKED_ASSET).linkedAsset = hubRef;
            ctx.put(CHILD_PATH, write(provider, CHILD, StateTreeCodec.write(child)));
            StateTreeEditorData two = StateTreeCodec.read(StateTreeDocument.newPayload());
            two.rootParameters.add("Count", int.class);
            two.rootParameters.set("Count", 4);
            two.subTrees.getFirst().addChildState("Lurk");
            ctx.put(CHILD_TWO_PATH, write(provider, CHILD_TWO, StateTreeCodec.write(two)));
            StateTreeEditorData otherKind = StateTreeCodec.read(StateTreeDocument.newPayload());
            otherKind.subTrees.getFirst().addChildState("Use", StateType.LINKED_ASSET).selectionBehavior =
                    SelectionBehavior.TRY_ENTER_STATE;
            CompoundTag other = StateTreeCodec.write(otherKind);
            other.getCompound("schema").putString("type", OTHER_SCHEMA);
            ctx.put(OTHER_PATH, write(provider, OTHER_KIND, other));

            StateTreeEditorData data = StateTreeCodec.read(StateTreeDocument.newPayload());
            data.rootParameters.add("Base", float.class);
            data.rootParameters.set("Base", 1f);
            StateTreeEditorState root = data.subTrees.getFirst();
            StateTreeEditorState useChild = root.addChildState("Use Child", StateType.LINKED_ASSET);
            useChild.selectionBehavior = SelectionBehavior.TRY_ENTER_STATE;
            useChild.linkedAsset = ref(ctx, CHILD_PATH);
            StateTreeEditorState sub = data.addSubTree("Sub", StateType.SUBTREE);
            sub.parameters.add("Amount", int.class);
            sub.parameters.set("Amount", 3);
            StateTreeEditorState subTwo = data.addSubTree("Sub Two", StateType.SUBTREE);
            subTwo.parameters.add("Rate", float.class);
            subTwo.parameters.set("Rate", 1.5f);
            root.addChildState("Plain").addTask(new StateTreeDelayTask());
            StateTreeEditorState useSub = root.addChildState("Use Sub", StateType.LINKED);
            useSub.selectionBehavior = SelectionBehavior.TRY_ENTER_STATE;
            useSub.linkedSubtree = StateTreeStateLink.to(sub);
            data.reparentStates();
            ctx.put(
                    PARENT_PATH,
                    EsUiTest.addAndOpen(ctx, StateTreeResource.INSTANCE, PARENT, StateTreeCodec.write(data)));
            StateTreeEditorData hub = StateTreeCodec.read(StateTreeDocument.newPayload());
            hub.subTrees.getFirst().addChildState("To Two", StateType.LINKED_ASSET).linkedAsset =
                    ref(ctx, CHILD_TWO_PATH);
            hub.subTrees.getFirst().addChildState("To Parent", StateType.LINKED_ASSET).linkedAsset =
                    ref(ctx, PARENT_PATH);
            ctx.put(HUB_PATH, write(provider, HUB, StateTreeCodec.write(hub)));
        });
        s.waitUntil(
                "open, its linked states' parameters what they link — found through the library as it opened",
                ctx -> view(ctx) != null
                        && ctx.exists("#es_st_row_" + state(ctx, "Use Child").id)
                        && names(state(ctx, "Use Child").parameters).equals(List.of("Speed", "Label"))
                        && names(state(ctx, "Use Sub").parameters).equals(List.of("Amount")));

        s.group(
                "a Linked Asset state: its tree in its row, in the States row and in the Outliner; its parameters the tree's"
                        + " root parameters, a fixed layout, each with its override switch off",
                g -> {
                    EsUiTest.clickPoint(g, "select Use Child", ctx -> center(ctx, state(ctx, "Use Child")));
                    g.waitUntil(
                                    "its Linked Asset row",
                                    ctx -> ctx.exists("#es_st_linked_asset")
                                            && ctx.exists("#es_st_parameter_value_state_Speed"))
                            .check(
                                    "the row holds its tree, by name",
                                    ctx -> ref(ctx, CHILD_PATH)
                                                    .equals(linkedAssetRow(ctx).getValue())
                                            && EsUiTest.textOf(linkedAssetRow(ctx))
                                                    .contains(CHILD))
                            .check(
                                    "the tree's values",
                                    ctx -> Float.valueOf(2.5f)
                                                    .equals(state(ctx, "Use Child")
                                                            .parameters
                                                            .get("Speed"))
                                            && "child"
                                                    .equals(state(ctx, "Use Child")
                                                            .parameters
                                                            .get("Label")))
                            .check(
                                    "fixed: no + nor empty button",
                                    ctx -> !ctx.exists("#es_st_add_parameter_state")
                                            && !ctx.exists("#es_st_empty_parameters_state"))
                            .check(
                                    "a plain name, no menu",
                                    ctx -> ctx.el("#es_st_parameter_state_Speed")
                                                    .element()
                                            instanceof Label)
                            .check("its switch off", ctx -> !overrideSwitch(ctx, "Speed")
                                    .getValue())
                            .check(
                                    "off: neither the value nor its binding button can be changed",
                                    ctx -> !valueRow(ctx, "Speed")
                                                    .inlineContainer
                                                    .isActive()
                                            && !bindButton(ctx, "Speed").isActive())
                            .check(
                                    "the States row names the tree; the Linked state's, its subtree",
                                    ctx -> EsUiTest.textOf(ctx.el("#es_st_row_linked_" + state(ctx, "Use Child").id)
                                                            .element())
                                                    .equals("↪ " + CHILD)
                                            && EsUiTest.textOf(ctx.el("#es_st_row_linked_" + state(ctx, "Use Sub").id)
                                                            .element())
                                                    .equals("↪ Sub"))
                            .screenshot("st_linked_01_asset_state");
                    g.step("show the Outliner", ctx -> showTab(ctx, "#es_st_outliner"));
                    g.waitUntil(
                                    "the Outliner names them too",
                                    ctx -> outlinerLinked(ctx, "Use Child").equals("↪ " + CHILD)
                                            && outlinerLinked(ctx, "Use Sub").equals("↪ Sub"))
                            .screenshot("st_linked_02_outliner");
                });

        s.group(
                "the switch on keeps the value shown and lets it change; off gives the tree's back and takes its binding;"
                        + " each switch its own undo step",
                g -> {
                    clickInDetails(
                            g, "switch Speed's override on", ctx -> overrideSwitch(ctx, "Speed").toggle.toggleButton);
                    g.waitUntil(
                                    "overridden, 2.5 kept",
                                    ctx -> overridden(ctx, "Use Child", "Speed")
                                            && Float.valueOf(2.5f)
                                                    .equals(state(ctx, "Use Child")
                                                            .parameters
                                                            .get("Speed")))
                            .check("one step: Change Override for Speed", ctx -> "Change Override for Speed"
                                    .equals(lastStep(ctx)))
                            .waitUntil(
                                    "the value and its binding button open",
                                    ctx -> valueRow(ctx, "Speed")
                                                    .inlineContainer
                                                    .isActive()
                                            && bindButton(ctx, "Speed").isActive())
                            .step("type 7", ctx -> ((NumberConfigurator) valueRow(ctx, "Speed"))
                                    .textField.setText("7", true))
                            .check("7", ctx -> Float.valueOf(7f)
                                    .equals(state(ctx, "Use Child").parameters.get("Speed")))
                            .step("bind it to the tree's Base", ctx -> view(ctx)
                                    .edit("es.state_tree.editor.undo.set_binding", () -> data(ctx)
                                            .addPropertyBinding(base(ctx), speed(ctx))))
                            .waitUntil(
                                    "bound: its value folded under the button",
                                    ctx -> StateTreeEditorBindings.at(data(ctx), speed(ctx)) != null)
                            .ticks(3)
                            .check("bound but untagged: no warning", ctx -> !warningShown(ctx));
                    EsUiTest.hoverPoint(
                            g, "the mouse off the switch, its tip gone", ctx -> center(ctx, state(ctx, "Use Child")));
                    g.waitMs(200).screenshot("st_linked_03_overridden");
                    clickInDetails(g, "switch it off", ctx -> overrideSwitch(ctx, "Speed").toggle.toggleButton);
                    g.waitUntil(
                                    "the tree's 2.5 back; not overridden, not bound",
                                    ctx -> !overridden(ctx, "Use Child", "Speed")
                                            && Float.valueOf(2.5f)
                                                    .equals(state(ctx, "Use Child")
                                                            .parameters
                                                            .get("Speed"))
                                            && StateTreeEditorBindings.at(data(ctx), speed(ctx)) == null)
                            .waitUntil("closed again", ctx -> !valueRow(ctx, "Speed")
                                    .inlineContainer
                                    .isActive());
                    EsUiTest.clickPoint(g, "select Use Child", ctx -> center(ctx, state(ctx, "Use Child")));
                    g.key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                            .waitUntil(
                                    "one undo: overridden at 7, bound again",
                                    ctx -> overridden(ctx, "Use Child", "Speed")
                                            && Float.valueOf(7f)
                                                    .equals(state(ctx, "Use Child")
                                                            .parameters
                                                            .get("Speed"))
                                            && StateTreeEditorBindings.at(data(ctx), speed(ctx)) != null)
                            .key(GLFW.GLFW_KEY_Y, GLFW.GLFW_MOD_CONTROL)
                            .waitUntil(
                                    "redone: off again",
                                    ctx -> !overridden(ctx, "Use Child", "Speed")
                                            && StateTreeEditorBindings.at(data(ctx), speed(ctx)) == null);
                });

        s.group(
                "with a tag, a binding on its parameters says its tree's override will not work; without one, nothing",
                g -> {
                    g.step("tag it", ctx -> view(ctx)
                                    .edit(
                                            "es.state_tree.editor.undo.set_property",
                                            () -> state(ctx, "Use Child").tag = GameplayTag.of("scenario.linked")))
                            .ticks(3)
                            .check("tagged, nothing bound: no warning", ctx -> !warningShown(ctx))
                            .step("Speed overridden and bound", ctx -> view(ctx)
                                    .edit("es.state_tree.editor.undo.set_binding", () -> {
                                        StateTreeEditorOps.setParametersPropertyOverridden(
                                                data(ctx),
                                                state(ctx, "Use Child"),
                                                entry(ctx, "Use Child", "Speed").id(),
                                                true);
                                        data(ctx).addPropertyBinding(base(ctx), speed(ctx));
                                    }))
                            .waitUntil("the warning", StateTreeLinkedScenario::warningShown)
                            .screenshot("st_linked_04_warning")
                            .step("the binding taken away", ctx -> view(ctx)
                                    .edit("es.state_tree.editor.undo.remove_binding", () -> data(ctx)
                                            .removePropertyBindingExact(speed(ctx))))
                            .waitUntil("no warning", ctx -> !warningShown(ctx))
                            // a binding alone makes no new rows (the overrides are as they were): the row's own tick
                            // shows it
                            .step("bound again, alone", ctx -> view(ctx)
                                    .edit("es.state_tree.editor.undo.set_binding", () -> data(ctx)
                                            .addPropertyBinding(base(ctx), speed(ctx))))
                            .waitUntil("the warning again", StateTreeLinkedScenario::warningShown)
                            .step("untagged", ctx -> view(ctx)
                                    .edit(
                                            "es.state_tree.editor.undo.set_property",
                                            () -> state(ctx, "Use Child").tag = GameplayTag.NONE))
                            .waitUntil("no warning without a tag", ctx -> !warningShown(ctx))
                            .step("the binding taken away again", ctx -> view(ctx)
                                    .edit("es.state_tree.editor.undo.remove_binding", () -> data(ctx)
                                            .removePropertyBindingExact(speed(ctx))));
                });

        s.group("a tree dragged onto the row: one of another kind is refused, one of this kind linked", g -> {
            g.step(
                    "arm a drag of the tree of another kind",
                    ctx -> EsUiTest.armObjectDrag(
                            ctx,
                            new DraggedAsset(
                                    EsUiTest.fileProvider(StateTreeResource.INSTANCE)
                                            .getResource(ctx.get(OTHER_PATH)),
                                    ctx.get(OTHER_PATH)),
                            OTHER_KIND));
            EsUiTest.drag(
                    g,
                    "drop it on the Linked Asset row",
                    EsUiTest.at(EsUiTest.DRAG_SOURCE),
                    StateTreeLinkedScenario::linkedAssetName);
            g.ticks(5)
                    .check("refused: still the first tree", ctx -> ref(ctx, CHILD_PATH)
                            .equals(state(ctx, "Use Child").linkedAsset))
                    .step(
                            "arm a drag of the second tree",
                            ctx -> EsUiTest.armObjectDrag(
                                    ctx,
                                    new DraggedAsset(
                                            EsUiTest.fileProvider(StateTreeResource.INSTANCE)
                                                    .getResource(ctx.get(CHILD_TWO_PATH)),
                                            ctx.get(CHILD_TWO_PATH)),
                                    CHILD_TWO));
            EsUiTest.drag(
                    g,
                    "drop it on the row",
                    EsUiTest.at(EsUiTest.DRAG_SOURCE),
                    StateTreeLinkedScenario::linkedAssetName);
            g.waitUntil(
                    "linked: its Count the parameters",
                    ctx -> ref(ctx, CHILD_TWO_PATH).equals(state(ctx, "Use Child").linkedAsset)
                            && names(state(ctx, "Use Child").parameters).equals(List.of("Count")));
            EsUiTest.clickPoint(g, "select Use Child", ctx -> center(ctx, state(ctx, "Use Child")));
            g.key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                    .waitUntil(
                            "one undo: the first tree back",
                            ctx -> ref(ctx, CHILD_PATH).equals(state(ctx, "Use Child").linkedAsset)
                                    && names(state(ctx, "Use Child").parameters).equals(List.of("Speed", "Label")));
        });

        s.group(
                "the picker: Create New, Edit, Clear, then the trees of this kind by name — this one too, not another kind;"
                        + " a pick links one, its parameters the state's",
                g -> {
                    openPicker(g);
                    g.check("Create New Asset: a State Tree", ctx -> ctx.exists("#es_st_asset_pick_create"))
                            .check(
                                    "the current tree's Edit and Clear",
                                    ctx -> ctx.exists("#es_st_asset_pick_edit")
                                            && ctx.exists("#es_st_asset_pick_clear"))
                            .check(
                                    "the trees of this kind, this one among them",
                                    ctx -> ctx.exists(pick(CHILD))
                                            && ctx.exists(pick(CHILD_TWO))
                                            && ctx.exists(pick(PARENT)))
                            .check("not a tree of another kind", ctx -> !ctx.exists(pick(OTHER_KIND)))
                            .screenshot("st_linked_05_picker")
                            .typeInto("#es_st_asset_search", "Two")
                            .waitUntil("found", ctx -> ctx.exists("#es_st_asset_found_tree_" + CHILD_TWO));
                    EsUiTest.doubleClick(g, "pick it", EsUiTest.at("#es_st_asset_found_tree_" + CHILD_TWO));
                    g.waitUntil(
                                    "linked to it; its Count the parameters, no override left",
                                    ctx -> ref(ctx, CHILD_TWO_PATH).equals(state(ctx, "Use Child").linkedAsset)
                                            && names(state(ctx, "Use Child").parameters)
                                                    .equals(List.of("Count"))
                                            && state(ctx, "Use Child")
                                                    .parameterOverrides
                                                    .isEmpty())
                            .waitUntil(
                                    "the rows and the States row follow",
                                    ctx -> ctx.exists("#es_st_parameter_value_state_Count")
                                            && EsUiTest.textOf(ctx.el("#es_st_row_linked_" + state(ctx, "Use Child").id)
                                                            .element())
                                                    .equals("↪ " + CHILD_TWO));
                    EsUiTest.clickPoint(g, "select Use Child", ctx -> center(ctx, state(ctx, "Use Child")));
                    g.key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                            .waitUntil(
                                    "one undo: the first tree back, its parameters and Speed's override",
                                    ctx -> ref(ctx, CHILD_PATH).equals(state(ctx, "Use Child").linkedAsset)
                                            && names(state(ctx, "Use Child").parameters)
                                                    .equals(List.of("Speed", "Label"))
                                            && overridden(ctx, "Use Child", "Speed"));
                });

        s.group(
                "the Type row offers Linked, Linked Asset and Subtree: Plain made a Linked Asset state loses its task and is"
                        + " entered itself; one undo brings it back",
                g -> {
                    EsUiTest.clickPoint(g, "select Plain", ctx -> center(ctx, state(ctx, "Plain")));
                    g.waitUntil("its Type row", ctx -> typeRow(ctx) != null)
                            .check("the three offered, as Unreal's component schema does", ctx -> typeRow(ctx)
                                    .selector
                                    .getCandidates()
                                    .containsAll(List.of(StateType.LINKED, StateType.LINKED_ASSET, StateType.SUBTREE)))
                            .step(
                                    "make it a Linked Asset state",
                                    ctx -> typeRow(ctx).selector.setSelected(StateType.LINKED_ASSET))
                            .waitUntil(
                                    "a Linked Asset state: no task, entered itself, its row",
                                    ctx -> state(ctx, "Plain").type == StateType.LINKED_ASSET
                                            && state(ctx, "Plain").tasks.isEmpty()
                                            && state(ctx, "Plain").selectionBehavior
                                                    == SelectionBehavior.TRY_ENTER_STATE
                                            && ctx.exists("#es_st_linked_asset"));
                    // two Linked Asset states picked: one row, as Unreal's details show what its objects share; set on
                    // both
                    g.step("select Plain and Use Child", ctx -> view(ctx)
                                    .document()
                                    .select(List.of(state(ctx, "Plain").id, state(ctx, "Use Child").id)))
                            .waitUntil(
                                    "the Linked Asset row still there",
                                    ctx -> ctx.exists("#es_st_linked_asset")
                                            && linkedAssetRow(ctx).isDisplayed());
                    openPicker(g);
                    EsUiTest.doubleClick(g, "pick the child tree", EsUiTest.at(pick(CHILD)));
                    g.waitUntil(
                            "on both",
                            ctx -> ref(ctx, CHILD_PATH).equals(state(ctx, "Plain").linkedAsset)
                                    && ref(ctx, CHILD_PATH).equals(state(ctx, "Use Child").linkedAsset));
                    // the picker gone, the keys go to the tree again once it is clicked
                    EsUiTest.clickPoint(g, "select Plain", ctx -> center(ctx, state(ctx, "Plain")));
                    g.key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                            .waitUntil(
                                    "one undo: Plain with no tree again",
                                    ctx -> state(ctx, "Plain").linkedAsset == null
                                            && ref(ctx, CHILD_PATH).equals(state(ctx, "Use Child").linkedAsset));
                    EsUiTest.clickPoint(g, "select Plain", ctx -> center(ctx, state(ctx, "Plain")));
                    g.key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                            .waitUntil(
                                    "one undo: a state with its task",
                                    ctx -> state(ctx, "Plain").type == StateType.STATE
                                            && state(ctx, "Plain").tasks.size() == 1);
                });

        s.group("a tree linking itself: offered, and refused by the compile with Unreal's words", g -> {
            EsUiTest.clickPoint(g, "select Use Child", ctx -> center(ctx, state(ctx, "Use Child")));
            openPicker(g);
            EsUiTest.doubleClick(g, "this tree", EsUiTest.at(pick(PARENT)));
            g.waitUntil("linked to itself", ctx -> ref(ctx, PARENT_PATH).equals(state(ctx, "Use Child").linkedAsset));
            EsUiTest.clickPoint(g, "select Use Child", ctx -> center(ctx, state(ctx, "Use Child")));
            g.key(GLFW.GLFW_KEY_F7)
                    .waitUntil(
                            "the compile fails",
                            ctx -> view(ctx).document().compileStatus() == StateTreeDocument.CompileStatus.ERROR)
                    .check("saying the tree may not link itself", ctx -> view(ctx).document().messages().stream()
                            .anyMatch(
                                    message -> message.text().contains("It is not allowed to link to the same tree")));
            EsUiTest.clickPoint(g, "select Use Child", ctx -> center(ctx, state(ctx, "Use Child")));
            g.key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                    .waitUntil(
                            "one undo: the child again",
                            ctx -> ref(ctx, CHILD_PATH).equals(state(ctx, "Use Child").linkedAsset)
                                    && names(state(ctx, "Use Child").parameters).equals(List.of("Speed", "Label")));
        });

        s.group(
                "Find looks into the trees it links: Pounce found under the child's own line; a double-click opens the child"
                        + " with it selected",
                g -> {
                    g.step("show Find", ctx -> showTab(ctx, "#es_st_find"))
                            .typeInto("#es_st_find_search", "pounce")
                            .key(GLFW.GLFW_KEY_ENTER)
                            .waitUntil(
                                    "found under the child's line",
                                    ctx -> found(ctx, "Pounce") != null && found(ctx, CHILD) != null)
                            .screenshot("st_linked_10_find");
                    EsUiTest.doubleClick(g, "go there", ctx -> {
                        UIElement row = found(ctx, "Pounce");
                        return new float[] {
                            row.getPositionX() + row.getSizeWidth() / 2f, row.getPositionY() + row.getSizeHeight() / 2f
                        };
                    });
                    g.waitUntil(
                                    "the child open, Pounce selected",
                                    ctx -> viewOf(ctx, CHILD_PATH) != null
                                            && viewOf(ctx, CHILD_PATH)
                                                            .document()
                                                            .firstSelected()
                                                    != null
                                            && "Pounce"
                                                    .equals(viewOf(ctx, CHILD_PATH)
                                                            .document()
                                                            .firstSelected()
                                                            .name))
                            .step("close the child's tab", ctx -> viewOf(ctx, CHILD_PATH)
                                    .removeSelf())
                            .waitUntil("closed", ctx -> viewOf(ctx, CHILD_PATH) == null)
                            .step("back to the tree linking it", ctx -> EsUiTest.bringToFront(view(ctx)));
                });

        s.group(
                "Find searches each tree once: the hub the child links twice, not the tree linking them all again; a Linked"
                        + " Asset state's line names its tree; Copy writes a linked tree by its own path",
                g -> {
                    g.step("show Find", ctx -> showTab(ctx, "#es_st_find"))
                            .typeInto("#es_st_find_search", "lurk")
                            .key(GLFW.GLFW_KEY_ENTER)
                            .waitUntil(
                                    "Lurk found once, under the second tree's one line",
                                    ctx -> foundAll(ctx, "Lurk").size() == 2
                                            && foundAll(ctx, CHILD_TWO).size() == 1)
                            .typeInto("#es_st_find_search", "base")
                            .key(GLFW.GLFW_KEY_ENTER)
                            .waitUntil(
                                    "Base found in the tree searched, which the hub links, once",
                                    ctx -> found(ctx, "Base") != null
                                            && foundAll(ctx, PARENT).size() == 1)
                            .typeInto("#es_st_find_search", "hub")
                            .key(GLFW.GLFW_KEY_ENTER)
                            .waitUntil(
                                    "the child's Linked Asset lines by the hub's name",
                                    ctx -> foundAll(ctx, "Linked Asset = " + HUB)
                                                    .size()
                                            == 2)
                            .typeInto("#es_st_find_search", "pounce")
                            .key(GLFW.GLFW_KEY_ENTER)
                            .waitUntil("Pounce found", ctx -> found(ctx, "Pounce") != null);
                    EsUiTest.clickPoint(g, "a result, for the keys", ctx -> {
                        UIElement row = found(ctx, "Pounce");
                        return new float[] {
                            row.getPositionX() + row.getSizeWidth() / 2f, row.getPositionY() + row.getSizeHeight() / 2f
                        };
                    });
                    g.key(GLFW.GLFW_KEY_A, GLFW.GLFW_MOD_CONTROL)
                            .key(GLFW.GLFW_KEY_C, GLFW.GLFW_MOD_CONTROL)
                            .waitUntil("Ctrl+A, Ctrl+C: the child's line by its own path", ctx -> List.of(ctx.mc()
                                            .keyboardHandler
                                            .getClipboard()
                                            .split("\\R"))
                                    .getFirst()
                                    .equals(ref(ctx, CHILD_PATH)))
                            .step("back to its Asset Details", ctx -> showTab(ctx, "#es_st_category_root_parameters"));
                });

        s.group(
                "Edit opens the tree in a tab of its own; a parameter added there and saved comes to the state, the tree"
                        + " still saved and no step made — and nothing comes when nothing it follows was saved",
                g -> {
                    g.step(
                                    "save the tree linking it",
                                    ctx -> ctx.require("saved", view(ctx).saveDocument()))
                            .check("saved", ctx -> !view(ctx).isDirty())
                            .waitUntil(
                                    "Edit shown",
                                    ctx -> ctx.exists("#es_st_linked_asset_edit")
                                            && ctx.el("#es_st_linked_asset_edit")
                                                    .element()
                                                    .isDisplayed());
                    clickInDetails(
                            g, "Edit", ctx -> ctx.el("#es_st_linked_asset_edit").element());
                    g.waitUntil("the tree open in its own tab", ctx -> viewOf(ctx, CHILD_PATH) != null)
                            .step(
                                    "remember the steps so far",
                                    ctx -> ctx.put(
                                            STEPS,
                                            EsUiTest.editor(ctx)
                                                    .historyView
                                                    .getUndoStack()
                                                    .size()))
                            .step("add a parameter to it and save it", ctx -> {
                                StateTreeEditorView child = viewOf(ctx, CHILD_PATH);
                                child.edit(
                                        "es.state_tree.editor.undo.add_property",
                                        () -> StateTreeEditorOps.addParameter(
                                                child.document().data().rootParameters));
                                ctx.require("saved", child.saveDocument());
                            })
                            .step("back to the tree linking it", ctx -> EsUiTest.bringToFront(view(ctx)))
                            .waitUntil("followed: NewProperty too, at the end", ctx -> names(
                                            state(ctx, "Use Child").parameters)
                                    .equals(List.of("Speed", "Label", "NewProperty")))
                            .check("Speed still overridden", ctx -> overridden(ctx, "Use Child", "Speed"))
                            .check("still saved: Unreal's re-sync does not Modify the tree", ctx -> !view(ctx)
                                    .isDirty())
                            .check(
                                    "no step of its own: only the other tree's Add Property",
                                    ctx -> EsUiTest.editor(ctx)
                                                    .historyView
                                                    .getUndoStack()
                                                    .size()
                                            == (int) ctx.get(STEPS) + 1)
                            .waitUntil("its row", ctx -> ctx.exists("#es_st_parameter_value_state_NewProperty"))
                            .screenshot("st_linked_06_followed")
                            .step(
                                    "remember the tree's version",
                                    ctx -> ctx.put(VERSION, view(ctx).document().version()))
                            .ticks(40)
                            .check(
                                    "nothing saved meanwhile: not followed again",
                                    ctx -> view(ctx).document().version() == (int) ctx.get(VERSION))
                            .step(
                                    "save the second tree — linked further down, by the child's hub — its parameters as they were",
                                    ctx -> {
                                        IResourceProvider<CompoundTag> provider =
                                                EsUiTest.fileProvider(StateTreeResource.INSTANCE);
                                        CompoundTag two = provider.getResource(ctx.get(CHILD_TWO_PATH))
                                                .copy();
                                        two.getCompound("parameters").putString("note", "saved again");
                                        provider.addResource(ctx.get(CHILD_TWO_PATH), two);
                                    })
                            .ticks(40)
                            .check(
                                    "not followed: what Use Child follows did not change",
                                    ctx -> view(ctx).document().version() == (int) ctx.get(VERSION))
                            .step("close the tree's tab", ctx -> viewOf(ctx, CHILD_PATH)
                                    .removeSelf())
                            .waitUntil("closed", ctx -> viewOf(ctx, CHILD_PATH) == null);
                    openPicker(g);
                    EsUiTest.doubleClick(g, "the picker's Edit", EsUiTest.at("#es_st_asset_pick_edit"));
                    g.waitUntil("the tree open again", ctx -> viewOf(ctx, CHILD_PATH) != null)
                            .step("back to the tree linking it", ctx -> EsUiTest.bringToFront(view(ctx)))
                            .waitUntil(
                                    "its Edit shown",
                                    ctx -> ctx.exists("#es_st_linked_asset_edit")
                                            && ctx.el("#es_st_linked_asset_edit")
                                                    .element()
                                                    .isDisplayed());
                    clickInDetails(g, "Edit with its tab open", ctx -> ctx.el("#es_st_linked_asset_edit")
                            .element());
                    g.ticks(5)
                            .check(
                                    "the tab it has brought forward, no second one",
                                    ctx -> treeViews(ctx) == 2
                                            && viewOf(ctx, CHILD_PATH) != null
                                            && viewOf(ctx, CHILD_PATH).isDisplayed())
                            .step("close the tree's tab", ctx -> viewOf(ctx, CHILD_PATH)
                                    .removeSelf())
                            .waitUntil("closed", ctx -> viewOf(ctx, CHILD_PATH) == null)
                            .step("back to the tree linking it", ctx -> EsUiTest.bringToFront(view(ctx)));
                });

        s.group("Create New makes a tree of this kind beside this one, named as Unreal names it, and links it", g -> {
            openPicker(g);
            EsUiTest.doubleClick(g, "Create New Asset: State Tree", EsUiTest.at("#es_st_asset_pick_create"));
            g.waitUntil(
                            "asked where to save it",
                            ctx -> ctx.query().type(Dialog.class).count() > 0)
                    .check("NewStateTree", ctx -> {
                        List<TextField> fields = new ArrayList<>();
                        collect(ctx.query().type(Dialog.class).one().element(), TextField.class, fields);
                        ctx.log("offered: "
                                + fields.stream().map(TextField::getText).toList());
                        return fields.stream().anyMatch(field -> field.getText().equals("NewStateTree"));
                    });
            EsUiTest.clickPoint(g, "save it there", EsUiTest.at(".__confirm-button__"));
            g.waitUntil("linked to it", ctx -> new FilePath(
                                    newTreeFile(EsUiTest.fileProvider(StateTreeResource.INSTANCE)))
                            .getPathWithType()
                            .equals(state(ctx, "Use Child").linkedAsset))
                    .check("beside this tree, of its kind, with no parameters", ctx -> {
                        File file = newTreeFile(EsUiTest.fileProvider(StateTreeResource.INSTANCE));
                        CompoundTag saved = EsUiTest.fileProvider(StateTreeResource.INSTANCE)
                                .getResource(new FilePath(file));
                        return file.isFile()
                                && saved != null
                                && StateTreeCodec.schemaTypeOf(saved)
                                        .equals(StateTreeCodec.schemaTypeOf(data(ctx).schema));
                    })
                    .check(
                            "found: the tree it links is the new one, compiled",
                            ctx -> data(ctx).assets.get(state(ctx, "Use Child").linkedAsset) != null)
                    .waitUntil(
                            "its parameters none — the new tree's",
                            ctx -> state(ctx, "Use Child").parameters.size() == 0
                                    && state(ctx, "Use Child")
                                            .parameterOverrides
                                            .isEmpty())
                    .waitUntil("the States row names it", ctx -> EsUiTest.textOf(
                                    ctx.el("#es_st_row_linked_" + state(ctx, "Use Child").id)
                                            .element())
                            .equals("↪ NewStateTree"))
                    .check("not opened, as Unreal's is not", ctx -> treeViews(ctx) == 1)
                    .screenshot("st_linked_07_created");
        });

        s.group("Clear: nothing linked, None in the States row; Edit gone from the row and the picker", g -> {
            openPicker(g);
            EsUiTest.doubleClick(g, "Clear", EsUiTest.at("#es_st_asset_pick_clear"));
            g.waitUntil("no tree", ctx -> state(ctx, "Use Child").linkedAsset == null)
                    .waitUntil("None", ctx -> EsUiTest.textOf(ctx.el("#es_st_row_linked_" + state(ctx, "Use Child").id)
                                    .element())
                            .equals("↪ None"))
                    .waitUntil(
                            "no Edit on the row",
                            ctx -> !ctx.el("#es_st_linked_asset_edit").element().isDisplayed());
            openPicker(g);
            g.check(
                    "no Edit in the picker, Clear still",
                    ctx -> !ctx.exists("#es_st_asset_pick_edit") && ctx.exists("#es_st_asset_pick_clear"));
            EsUiTest.clickPoint(g, "a click elsewhere puts it away", ctx -> center(ctx, state(ctx, "Use Child")));
            g.waitUntil("closed", ctx -> !ctx.exists("#es_st_asset_search"))
                    .check("nothing picked", ctx -> state(ctx, "Use Child").linkedAsset == null);
        });

        s.group(
                "a Linked state's parameters are its subtree's: an override is kept when the subtree's parameter is renamed",
                g -> {
                    EsUiTest.clickPoint(g, "select Use Sub", ctx -> center(ctx, state(ctx, "Use Sub")));
                    g.waitUntil(
                            "its Amount, switch off",
                            ctx -> ctx.exists("#es_st_parameter_override_state_Amount")
                                    && !overrideSwitch(ctx, "Amount").getValue());
                    clickInDetails(
                            g, "switch Amount's override on", ctx -> overrideSwitch(ctx, "Amount").toggle.toggleButton);
                    g.waitUntil("open", ctx -> valueRow(ctx, "Amount")
                                    .inlineContainer
                                    .isActive())
                            .step("type 9", ctx -> ((NumberConfigurator) valueRow(ctx, "Amount"))
                                    .textField.setText("9", true))
                            .check("9", ctx -> Integer.valueOf(9)
                                    .equals(state(ctx, "Use Sub").parameters.get("Amount")));
                    EsUiTest.clickPoint(g, "select Sub", ctx -> center(ctx, state(ctx, "Sub")));
                    g.waitUntil(
                            "its own parameters: a name to rename",
                            ctx -> ctx.exists("#es_st_parameter_state_Amount")
                                    && !(ctx.el("#es_st_parameter_state_Amount").element() instanceof Label));
                    clickInDetails(g, "Amount's name", ctx -> ctx.el("#es_st_parameter_state_Amount")
                            .element());
                    EsUiTest.clickMenuLeaf(g, "Rename", "Rename");
                    g.waitUntil("open for typing", ctx -> ctx.exists("#es_st_parameter_rename"))
                            .typeInto("#es_st_parameter_rename", "Total")
                            .key(GLFW.GLFW_KEY_ENTER)
                            .waitUntil("renamed", ctx -> names(state(ctx, "Sub").parameters)
                                    .equals(List.of("Total")));
                    EsUiTest.clickPoint(g, "select Use Sub", ctx -> center(ctx, state(ctx, "Use Sub")));
                    g.waitUntil(
                                    "Total, still overridden at 9",
                                    ctx -> names(state(ctx, "Use Sub").parameters)
                                                    .equals(List.of("Total"))
                                            && overridden(ctx, "Use Sub", "Total")
                                            && Integer.valueOf(9)
                                                    .equals(state(ctx, "Use Sub")
                                                            .parameters
                                                            .get("Total")))
                            .waitUntil(
                                    "its row under the new name, open",
                                    ctx -> ctx.exists("#es_st_parameter_value_state_Total")
                                            && valueRow(ctx, "Total")
                                                    .inlineContainer
                                                    .isActive())
                            .screenshot("st_linked_08_subtree");
                });

        s.group(
                "another subtree picked in Details: its parameters, no override left, one step 'Set Linked Subtree'",
                g -> {
                    clickInDetails(g, "the Linked Subtree row", ctx -> ctx.el("#es_st_link_linked_subtree")
                            .element());
                    g.waitUntil("the subtree picker open", ctx -> ctx.exists("#es_st_state_search"))
                            .check(
                                    "the subtrees only",
                                    ctx -> ctx.exists("#es_st_pick_state_" + state(ctx, "Sub Two").id)
                                            && !ctx.exists("#es_st_pick_state_" + state(ctx, "Use Child").id));
                    EsUiTest.doubleClick(
                            g, "pick Sub Two", ctx -> EsUiTest.at("#es_st_pick_state_" + state(ctx, "Sub Two").id)
                                    .apply(ctx));
                    g.waitUntil(
                                    "Sub Two's Rate, at its 1.5, no override",
                                    ctx -> names(state(ctx, "Use Sub").parameters)
                                                    .equals(List.of("Rate"))
                                            && Float.valueOf(1.5f)
                                                    .equals(state(ctx, "Use Sub")
                                                            .parameters
                                                            .get("Rate"))
                                            && state(ctx, "Use Sub")
                                                    .parameterOverrides
                                                    .isEmpty())
                            .check("one step: Set Linked Subtree", ctx -> "Set Linked Subtree".equals(lastStep(ctx)))
                            .waitUntil("the States row names it", ctx -> EsUiTest.textOf(
                                            ctx.el("#es_st_row_linked_" + state(ctx, "Use Sub").id)
                                                    .element())
                                    .equals("↪ Sub Two"));
                    EsUiTest.clickPoint(g, "select Use Sub", ctx -> center(ctx, state(ctx, "Use Sub")));
                    g.key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                            .waitUntil(
                                    "one undo: Sub's Total back, overridden at 9",
                                    ctx -> names(state(ctx, "Use Sub").parameters)
                                                    .equals(List.of("Total"))
                                            && overridden(ctx, "Use Sub", "Total")
                                            && Integer.valueOf(9)
                                                    .equals(state(ctx, "Use Sub")
                                                            .parameters
                                                            .get("Total")));
                });

        s.group("a list's override switch only switches: the list is not folded or unfolded with it", g -> {
            g.step("Sub given a list", ctx -> view(ctx)
                    .edit("es.state_tree.editor.undo.add_property", () -> state(ctx, "Sub")
                            .parameters
                            .add("Waits", StateTreePropertyType.listOf(Float.class))));
            EsUiTest.clickPoint(g, "select Use Sub", ctx -> center(ctx, state(ctx, "Use Sub")));
            g.waitUntil(
                            "its Waits, a list, its switch off",
                            ctx -> ctx.exists("#es_st_parameter_override_state_Waits")
                                    && valueRow(ctx, "Waits") instanceof ConfiguratorGroup
                                    && !overrideSwitch(ctx, "Waits").getValue())
                    .step(
                            "its fold remembered",
                            ctx -> ctx.put(FOLDED, ((ConfiguratorGroup) valueRow(ctx, "Waits")).isCollapse()));
            clickInDetails(g, "switch Waits' override on", ctx -> overrideSwitch(ctx, "Waits").toggle.toggleButton);
            g.waitUntil(
                            "overridden, its row back",
                            ctx -> overridden(ctx, "Use Sub", "Waits")
                                    && ctx.exists("#es_st_parameter_value_state_Waits"))
                    .ticks(3)
                    .check(
                            "⭐ folded as it was",
                            ctx -> ((ConfiguratorGroup) valueRow(ctx, "Waits")).isCollapse()
                                    == (boolean) ctx.get(FOLDED));
        });

        s.group("a tree of another kind offers only the trees of its own kind", g -> {
            g.step("the tree closed, the other kind's opened", ctx -> {
                view(ctx).removeSelf();
                EsUiTest.openByRef(ctx, StateTreeResource.INSTANCE, ref(ctx, OTHER_PATH));
            });
            g.waitUntil(
                    "open",
                    ctx -> viewOf(ctx, OTHER_PATH) != null
                            && ctx.exists("#es_st_row_" + stateIn(ctx, OTHER_PATH, "Use").id));
            EsUiTest.clickPoint(
                    g, "select its Use", ctx -> EsUiTest.at("#es_st_row_" + stateIn(ctx, OTHER_PATH, "Use").id)
                            .apply(ctx));
            g.waitUntil("its Linked Asset row", ctx -> ctx.exists("#es_st_linked_asset"));
            openPicker(g);
            g.check(
                            "itself, of its kind; none of the others",
                            ctx -> ctx.exists(pick(OTHER_KIND))
                                    && !ctx.exists(pick(CHILD))
                                    && !ctx.exists(pick(PARENT)))
                    .screenshot("st_linked_09_other_kind");
            EsUiTest.clickPoint(g, "put it away", ctx -> EsUiTest.at("#es_st_row_" + stateIn(ctx, OTHER_PATH, "Use").id)
                    .apply(ctx));
            g.waitUntil("closed", ctx -> !ctx.exists("#es_st_asset_search"));
        });

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("take the scenario's trees back out", ctx -> {
            IResourceProvider<CompoundTag> provider = EsUiTest.fileProvider(StateTreeResource.INSTANCE);
            if (provider == null) {
                return;
            }
            for (String key : List.of(PARENT_PATH, CHILD_PATH, CHILD_TWO_PATH, OTHER_PATH, HUB_PATH)) {
                IResourcePath path = ctx.get(key);
                if (path != null) {
                    provider.removeResource(path);
                }
            }
            File made = newTreeFile(provider);
            if (made.isFile()) {
                provider.removeResource(new FilePath(made));
            }
        });
    }

    // ---- the fixture ----

    private static IResourcePath write(IResourceProvider<CompoundTag> provider, String name, CompoundTag payload) {
        IResourcePath path = provider.createSubPath(name);
        provider.addResource(path, payload);
        return path;
    }

    private static String ref(TestContext ctx, String key) {
        IResourcePath path = ctx.get(key);
        return path.getPathWithType();
    }

    /** Where Create New saves a new tree: beside this one, under Unreal's name. */
    private static File newTreeFile(IResourceProvider<CompoundTag> provider) {
        File folder = ((FilePath) provider.createSubPath(PARENT)).file.getParentFile();
        return new File(folder, "NewStateTree" + StateTreeResource.INSTANCE.getFileExtension());
    }

    // ---- reading ----

    /** The tree linking the others. */
    @Nullable
    private static StateTreeEditorView view(TestContext ctx) {
        return viewOf(ctx, PARENT_PATH);
    }

    @Nullable
    private static StateTreeEditorView viewOf(TestContext ctx, String key) {
        IResourcePath path = ctx.get(key);
        for (var open : EsUiTest.editor(ctx).rootWindow.getAllViews()) {
            if (open instanceof StateTreeEditorView tree && Objects.equals(tree.assetPath(), path)) {
                return tree;
            }
        }
        return null;
    }

    private static StateTreeEditorData data(TestContext ctx) {
        return view(ctx).document().data();
    }

    private static StateTreeEditorState state(TestContext ctx, String name) {
        return stateIn(ctx, PARENT_PATH, name);
    }

    /** The state named {@code name} of the tree open for the asset at {@code key}. */
    private static StateTreeEditorState stateIn(TestContext ctx, String key, String name) {
        StateTreeEditorView open = viewOf(ctx, key);
        ctx.require("the tree " + key + " open", open != null);
        StateTreeEditorState[] found = new StateTreeEditorState[1];
        open.document().data().forEachState(state -> {
            if (found[0] == null && state.name.equals(name)) {
                found[0] = state;
            }
        });
        ctx.require("a state named " + name, found[0] != null);
        return found[0];
    }

    /** How many trees are open in the editor. */
    private static int treeViews(TestContext ctx) {
        int count = 0;
        for (var open : EsUiTest.editor(ctx).rootWindow.getAllViews()) {
            if (open instanceof StateTreeEditorView) {
                count++;
            }
        }
        return count;
    }

    private static StateTreePropertyBag.Entry entry(TestContext ctx, String state, String parameter) {
        StateTreePropertyBag.Entry entry = state(ctx, state).parameters.entry(parameter);
        ctx.require(state + " has " + parameter, entry != null);
        return entry;
    }

    private static boolean overridden(TestContext ctx, String state, String parameter) {
        StateTreePropertyBag.Entry entry = state(ctx, state).parameters.entry(parameter);
        return entry != null && state(ctx, state).parameterOverrides.contains(entry.id());
    }

    private static List<String> names(StateTreePropertyBag bag) {
        return bag.entries().stream().map(StateTreePropertyBag.Entry::name).toList();
    }

    /** The tree's Base, a binding's source. */
    private static PropertyBindingPath base(TestContext ctx) {
        return new PropertyBindingPath(
                data(ctx).rootParametersId, List.of(new PropertyBindingPath.Segment("Base", -1)));
    }

    /** Use Child's Speed, as a binding names it. */
    private static PropertyBindingPath speed(TestContext ctx) {
        return new PropertyBindingPath(
                state(ctx, "Use Child").parametersId, List.of(new PropertyBindingPath.Segment("Speed", -1)));
    }

    /** The last undo step's name, or null. */
    @Nullable
    private static String lastStep(TestContext ctx) {
        var steps = EsUiTest.editor(ctx).historyView.getUndoStack();
        return steps.isEmpty() ? null : steps.peek().name().getString();
    }

    @SuppressWarnings("unchecked")
    private static AssetRefConfigurator<CompoundTag> linkedAssetRow(TestContext ctx) {
        return (AssetRefConfigurator<CompoundTag>) ctx.el("#es_st_linked_asset").element();
    }

    private static BooleanConfigurator overrideSwitch(TestContext ctx, String parameter) {
        return (BooleanConfigurator)
                ctx.el("#es_st_parameter_override_state_" + parameter).element();
    }

    private static Configurator valueRow(TestContext ctx, String parameter) {
        return (Configurator)
                ctx.el("#es_st_parameter_value_state_" + parameter).element();
    }

    /** The binding button on the selected state's parameter row. */
    private static UIElement bindButton(TestContext ctx, String parameter) {
        UIElement row = valueRow(ctx, parameter);
        for (UIElement child : ((Configurator) row).lineContainer.getChildren()) {
            if (child.getId() != null
                    && child.getId().startsWith("es_st_bind_")
                    && !child.getId().startsWith("es_st_bind_reset")) {
                return child;
            }
        }
        throw new IllegalStateException(parameter + "'s row has no binding button");
    }

    private static boolean warningShown(TestContext ctx) {
        return ctx.exists("#es_st_linked_asset_warning")
                && ctx.el("#es_st_linked_asset_warning").element().isDisplayed();
    }

    private static String outlinerLinked(TestContext ctx, String state) {
        String id = "#es_st_outliner_linked_" + state(ctx, state).id;
        return ctx.exists(id) ? EsUiTest.textOf(ctx.el(id).element()) : "";
    }

    private static String pick(String tree) {
        return "#es_st_asset_pick_tree_" + tree;
    }

    /** Details' Type row: the dropdown offering Group. */
    @Nullable
    @SuppressWarnings("unchecked")
    private static SelectorConfigurator<StateType> typeRow(TestContext ctx) {
        List<SelectorConfigurator<?>> rows = new ArrayList<>();
        collect(view(ctx), SelectorConfigurator.class, rows);
        for (SelectorConfigurator<?> row : rows) {
            if (row.selector.getCandidates().contains(StateType.GROUP) && row.getSizeWidth() > 0) {
                return (SelectorConfigurator<StateType>) row;
            }
        }
        return null;
    }

    /** Find's result line saying {@code text}, or null. */
    @Nullable
    private static UIElement found(TestContext ctx, String text) {
        List<UIElement> all = foundAll(ctx, text);
        return all.isEmpty() ? null : all.getFirst();
    }

    /** Every line of Find's results saying {@code text}. */
    private static List<UIElement> foundAll(TestContext ctx, String text) {
        List<UIElement> rows = new ArrayList<>();
        for (var row : ctx.query().select(".es-st-find-row").list()) {
            if (EsUiTest.textOf(row.element()).contains(text)) {
                rows.add(row.element());
            }
        }
        return rows;
    }

    /** The Linked Asset row's name and thumbnail — what opens its picker and takes a tree dropped on it. */
    private static UIElement linkedAssetNameBox(TestContext ctx) {
        List<UIElement> found = EsUiTest.descendantsWithIdPrefix(linkedAssetRow(ctx), "es_asset_pick");
        ctx.require("the row's name", !found.isEmpty());
        return found.getFirst();
    }

    private static float[] linkedAssetName(TestContext ctx) {
        UIElement box = linkedAssetNameBox(ctx);
        return new float[] {box.getPositionX() + box.getSizeWidth() / 2f, box.getPositionY() + box.getSizeHeight() / 2f
        };
    }

    // ---- acting ----

    /** The Linked Asset row's name clicked: the picker open. */
    private static void openPicker(ScenarioBuilder s) {
        clickInDetails(s, "open the Linked Asset picker", StateTreeLinkedScenario::linkedAssetNameBox);
        s.waitUntil("the picker open", ctx -> ctx.exists("#es_st_asset_search"));
    }

    /** Scrolls Details until the element is in view — through its scroll bar — then clicks it. */
    private static void clickInDetails(ScenarioBuilder s, String label, Function<TestContext, UIElement> element) {
        s.step(label + " :scroll into view", ctx -> {
            UIElement target = element.apply(ctx);
            ScrollerView scroller = null;
            for (UIElement at = target.getParent(); at != null && scroller == null; at = at.getParent()) {
                if (at instanceof ScrollerView found) {
                    scroller = found;
                }
            }
            ctx.require("it is in a scroller", scroller != null);
            float top = scroller.viewPort.getPositionY();
            float bottom = top + scroller.viewPort.getSizeHeight();
            if (target.getPositionY() >= top && target.getPositionY() + target.getSizeHeight() <= bottom) {
                return;
            }
            float range = scroller.getContainerHeight() - scroller.viewPort.getContentHeight();
            float offset = target.getPositionY() - scroller.viewContainer.getPositionY();
            float wanted = offset - (scroller.viewPort.getContentHeight() - target.getSizeHeight()) / 2f;
            scroller.verticalScroller.setNormalizedValue(range <= 0 ? 0f : Math.max(0f, Math.min(1f, wanted / range)));
            ctx.repeat("the layout to follow the scroll");
        });
        EsUiTest.clickPoint(s, label, ctx -> {
            UIElement target = element.apply(ctx);
            return new float[] {
                target.getPositionX() + target.getSizeWidth() / 2f, target.getPositionY() + target.getSizeHeight() / 2f
            };
        });
    }

    private static float[] center(TestContext ctx, StateTreeEditorState state) {
        return EsUiTest.at("#es_st_row_" + state.id).apply(ctx);
    }

    private static void showTab(TestContext ctx, String selector) {
        for (UIElement at = ctx.el(selector).element(); at != null; at = at.getParent()) {
            if (at instanceof View tab && tab.getViewContainer() != null) {
                tab.getViewContainer().selectView(tab);
                return;
            }
        }
        ctx.require("a tab holds " + selector, false);
    }

    @SuppressWarnings("unchecked")
    private static <T> void collect(@Nullable UIElement root, Class<?> type, List<T> into) {
        if (root == null) {
            return;
        }
        for (UIElement child : root.getChildren()) {
            if (type.isInstance(child)) {
                into.add((T) child);
            }
            collect(child, type, into);
        }
    }
}
