package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeTypes;
import com.lowdragmc.entitystudio.core.statetree.StateTreeProperty;
import com.lowdragmc.entitystudio.gui.editor.resource.StateTreeGraphNodeResource;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeGraphNodeDocument;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeGraphNodeEditorView;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeNodeGraphCodec;
import com.lowdragmc.entitystudio.runtime.script.EsStateTreeVariableDeclarationModel;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeGraphSignature;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeNodeGraphSettings;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.blackboard.BlackboardVariableProperty;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>The editor of a state tree node written as a graph</b> (doc 52 §4.5, 2c-1): the Resources page's Add asks which kind
 * first, and the new asset is of it, its graph empty; Details holds the class settings, a task's own only in a task's;
 * a setting changed and saved is in the asset; a variable says what it is to the tree — an Output only in a task's or an
 * evaluator's graph — and that is saved too. Each group's name says what it proves.
 */
@LDLRegisterClient(name = "es_state_tree_node_editor", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class StateTreeGraphNodeEditorScenario implements UIScenario {

    private static final String TASK_NAME = "ScenarioGraphTask";
    private static final String TASK_PATH = "es.st_node.task_path";
    private static final String ADDED_PATH = "es.st_node.added_path";
    private static final String BEFORE = "es.st_node.before";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "state_tree").guiScale(2).scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);

        s.group("Add asks which kind first, and the new asset is of that kind", g -> {
            g.step("show the page of state tree nodes", ctx -> {
                ctx.put(BEFORE, paths());
                ctx.require("the page is there", EsUiTest.openResourceType(ctx, StateTreeGraphNodeResource.INSTANCE,
                        provider()));
            });
            g.settleMs(400);
            EsUiTest.rightClickPoint(g, "open the page's menu in an empty corner", StateTreeGraphNodeEditorScenario::corner);
            g.settleMs(300);
            EsUiTest.clickMenuLeaf(g, "Add a New Resource", "Add a New Resource");
            g.settleMs(300).check("asked which kind: the four", ctx -> menuSays(ctx).containsAll(
                    List.of("Task", "Condition", "Evaluator", "Consideration")));
            EsUiTest.clickMenuLeaf(g, "a condition", "Condition");
            g.settleMs(400).check("one new asset, and a condition", ctx -> {
                List<IResourcePath> added = new ArrayList<>(paths());
                added.removeAll(ctx.<List<IResourcePath>>get(BEFORE));
                ctx.log("added: " + added);
                if (added.size() != 1) {
                    return false;
                }
                ctx.put(ADDED_PATH, added.getFirst());
                CompoundTag payload = provider().getResource(added.getFirst());
                return payload != null && StateTreeNodeGraphCodec.settingsOf(payload).base == StateTreeNodeTypes.Kind.CONDITION;
            });
        });

        s.group("the new condition opens with an empty graph and no task settings", g -> {
            g.step("open it", ctx -> open(ctx, ctx.get(ADDED_PATH)));
            g.settleMs(600).waitUntil("its editor opened", ctx -> view(ctx) != null)
                    .check("its graph empty, as Unreal's new Blueprint node's", ctx ->
                            view(ctx).document().graph().graphModel.getNodeModels().isEmpty())
                    .check("its kind shown", ctx -> ctx.exists("#es_st_node_setting_base"))
                    .check("the picker's settings shown", ctx -> ctx.exists("#es_st_node_setting_display_name")
                            && ctx.exists("#es_st_node_setting_category") && ctx.exists("#es_st_node_setting_hidden"))
                    .check("no task settings", ctx -> !ctx.exists("#es_st_node_setting_state_change_on_reselect"))
                    .screenshot("st_node_01_condition");
        });

        s.group("a variable of a condition's graph is an Input, a Parameter or a Context — never an Output", g -> {
            g.step("add a variable", ctx -> view(ctx).graphEditor().graphView.blackboard.createVariable());
            g.settleMs(400).waitUntil("its row came up", ctx -> variableRow(ctx) != null);
            EsUiTest.clickPoint(g, "select it", ctx -> centre(variableRow(ctx).titleBar));
            g.settleMs(400).waitUntil("what it is to the tree shown", ctx -> usageRow(ctx) != null)
                    .check("a Parameter to begin with", ctx -> usageRow(ctx).selector.getValue()
                            == StateTreeProperty.Usage.PARAMETER)
                    .check("no Output to pick", ctx -> usageRow(ctx).selector.getCandidates().equals(List.of(
                            StateTreeProperty.Usage.INPUT, StateTreeProperty.Usage.PARAMETER,
                            StateTreeProperty.Usage.CONTEXT)))
                    .screenshot("st_node_02_condition_variable");
            g.step("close it", ctx -> view(ctx).graphEditor().clear())
                    .step("and its tab", ctx -> view(ctx).removeSelf());
        });

        s.group("a task's settings are in its Details, and a change is saved", g -> {
            g.step("make a task and open it", ctx -> ctx.put(TASK_PATH, EsUiTest.addAndOpen(ctx,
                    StateTreeGraphNodeResource.INSTANCE, TASK_NAME,
                    StateTreeGraphNodeDocument.newPayload(StateTreeNodeTypes.Kind.TASK))));
            g.settleMs(600).waitUntil("its editor opened", ctx -> view(ctx) != null)
                    .check("the task's settings shown", ctx -> ctx.exists("#es_st_node_setting_state_change_on_reselect")
                            && ctx.exists("#es_st_node_setting_copy_on_tick")
                            && ctx.exists("#es_st_node_setting_considered_for_completion"))
                    .check("not changed yet", ctx -> !view(ctx).graphEditor().isDirty());
            EsUiTest.clickPoint(g, "switch Copy on Tick off", ctx -> centre(flagRow(ctx, "copy_on_tick").toggle));
            g.settleMs(300)
                    .check("switched off in the document", ctx ->
                            !StateTreeNodeGraphCodec.readSettings(view(ctx).document().toPayload())
                                    .shouldCopyBoundPropertiesOnTick)
                    .check("the editor has something to save", ctx -> view(ctx).graphEditor().isDirty());
            EsUiTest.clickPoint(g, "Save", ctx -> centre(view(ctx).graphEditor().saveButton));
            g.settleMs(400)
                    .check("saved", ctx -> !view(ctx).graphEditor().isDirty())
                    .check("the asset has it off, and the rest as they were", ctx -> {
                        StateTreeNodeGraphSettings saved = StateTreeNodeGraphCodec.readSettings(
                                provider().getResource(ctx.get(TASK_PATH)));
                        return saved.base == StateTreeNodeTypes.Kind.TASK && !saved.shouldCopyBoundPropertiesOnTick
                                && saved.shouldCopyBoundPropertiesOnExitState && saved.consideredForCompletion;
                    })
                    .screenshot("st_node_03_task_settings");
        });

        s.group("a task's variable may be an Output, and what it is to the tree is saved", g -> {
            g.step("add a variable", ctx -> view(ctx).graphEditor().graphView.blackboard.createVariable());
            g.settleMs(400).waitUntil("its row came up", ctx -> variableRow(ctx) != null);
            EsUiTest.clickPoint(g, "select it", ctx -> centre(variableRow(ctx).titleBar));
            g.settleMs(400).waitUntil("what it is to the tree shown", ctx -> usageRow(ctx) != null)
                    .check("an Output among the four", ctx -> usageRow(ctx).selector.getCandidates().equals(List.of(
                            StateTreeProperty.Usage.INPUT, StateTreeProperty.Usage.PARAMETER,
                            StateTreeProperty.Usage.OUTPUT, StateTreeProperty.Usage.CONTEXT)))
                    .step("make it an Output", ctx -> usageRow(ctx).selector.setSelected(StateTreeProperty.Usage.OUTPUT))
                    .settleMs(300)
                    .check("the variable is an Output now", ctx -> EsStateTreeVariableDeclarationModel.usageOf(
                            variableRow(ctx).getModel()) == StateTreeProperty.Usage.OUTPUT)
                    .check("the editor has something to save", ctx -> view(ctx).graphEditor().isDirty());
            EsUiTest.clickPoint(g, "Save", ctx -> centre(view(ctx).graphEditor().saveButton));
            g.settleMs(400).check("the asset's node property is an Output", ctx -> {
                StateTreeGraphSignature signature = StateTreeGraphSignature.of(provider().getResource(ctx.get(TASK_PATH)));
                ctx.log("saved: " + (signature == null ? null : signature.variables()));
                return signature != null && signature.variables().size() == 1
                        && signature.variables().getFirst().usage() == StateTreeProperty.Usage.OUTPUT;
            }).screenshot("st_node_04_task_variable");
        });

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("take the scenario's assets back out", ctx -> {
            IResourceProvider<CompoundTag> provider = provider();
            for (String key : List.of(TASK_PATH, ADDED_PATH)) {
                IResourcePath path = ctx.get(key);
                if (provider != null && path != null) {
                    provider.removeResource(path);
                }
            }
        });
    }

    // ---- reading ----

    private static IResourceProvider<CompoundTag> provider() {
        return EsUiTest.fileProvider(StateTreeGraphNodeResource.INSTANCE);
    }

    /** Where the library's node graphs are now. */
    private static List<IResourcePath> paths() {
        List<IResourcePath> paths = new ArrayList<>();
        for (var entry : StateTreeGraphNodeResource.INSTANCE.getResourceInstance().listAllResourceEntries()) {
            paths.add(entry.path());
        }
        return paths;
    }

    /** Opens the asset at {@code path} through the page's own edit flow, as a double-click does. */
    private static void open(TestContext ctx, IResourcePath path) {
        var container = StateTreeGraphNodeResource.INSTANCE.createResourceProviderContainer(provider());
        container.setEditor(EsUiTest.editor(ctx));
        container.editResource(path);
    }

    @Nullable
    private static StateTreeGraphNodeEditorView view(TestContext ctx) {
        for (var open : EsUiTest.editor(ctx).rootWindow.getAllViews()) {
            if (open instanceof StateTreeGraphNodeEditorView view) {
                return view;
            }
        }
        return null;
    }

    /** The page's bottom right, inside it — where no asset's tile is drawn. */
    private static float[] corner(TestContext ctx) {
        UIElement page = EsUiTest.providerContainer(ctx, StateTreeGraphNodeResource.INSTANCE, provider());
        ElementBounds bounds = ElementBounds.of(page);
        return new float[]{bounds.right() - 6, bounds.bottom() - 6};
    }

    private static List<String> menuSays(TestContext ctx) {
        List<String> said = new ArrayList<>();
        for (var ref : ctx.query().select(".__menu_leaf-node__").list()) {
            said.add(EsUiTest.textOf(ref.element()));
        }
        ctx.log("menu says " + said);
        return said;
    }

    /** The open editor's one variable row. */
    @Nullable
    private static BlackboardVariableProperty variableRow(TestContext ctx) {
        List<BlackboardVariableProperty> rows = new ArrayList<>();
        collect(view(ctx).graphEditor().graphView.blackboard, BlackboardVariableProperty.class, rows);
        return rows.size() == 1 ? rows.getFirst() : null;
    }

    /**
     * The row in the graph's Inspector saying what the selected variable is to the tree — the blackboard row's own value
     * editor builds one too, from the same declaration.
     */
    @Nullable
    @SuppressWarnings("unchecked")
    private static SelectorConfigurator<StateTreeProperty.Usage> usageRow(TestContext ctx) {
        List<SelectorConfigurator<?>> rows = new ArrayList<>();
        collect(view(ctx).graphEditor().graphView.inspector, SelectorConfigurator.class, rows);
        for (SelectorConfigurator<?> row : rows) {
            if ("es_st_node_variable_usage".equals(row.getId()) && row.isDisplayed()) {
                return (SelectorConfigurator<StateTreeProperty.Usage>) row;
            }
        }
        return null;
    }

    private static BooleanConfigurator flagRow(TestContext ctx, String setting) {
        return (BooleanConfigurator) ctx.el("#es_st_node_setting_" + setting).element();
    }

    private static float[] centre(UIElement element) {
        ElementBounds bounds = ElementBounds.of(element);
        return new float[]{bounds.centerX(), bounds.centerY()};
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
