package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeTypes;
import com.lowdragmc.entitystudio.core.statetree.StateTreeProperty;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyBag;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyType;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders;
import com.lowdragmc.entitystudio.gui.editor.resource.StateTreeGraphNodeResource;
import com.lowdragmc.entitystudio.gui.editor.resource.StateTreeResource;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeDocument;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeEditorView;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeGraphNodeDocument;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeGraphNodeEditorView;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeNodeGraphCodec;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.EsStateTreeNodeGraph;
import com.lowdragmc.entitystudio.runtime.script.EsStateTreeNodes;
import com.lowdragmc.entitystudio.runtime.script.EsStateTreeVariableDeclarationModel;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeBuiltins;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeGraphSignature;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeGraphTask;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeNodeGraphSettings;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.blueprint.nodes.string.ConcatNode;
import com.lowdragmc.kilagraph.graph.core.PortIds;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.ui.View;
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
import org.joml.Vector2f;
import org.lwjgl.glfw.GLFW;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * <b>The editor of a state tree node written as a graph</b> (doc 52 §4.5, 2c-1): the Resources page's Add asks which kind
 * first, and the new asset is of it, its graph empty; Details holds the class settings, a task's own only in a task's;
 * a setting changed and saved is in the asset; a variable says what it is to the tree — an Output only in a task's or an
 * evaluator's graph — and that is saved too. In a tree (2c-2), a graph is an entry of the node picker, a node of it shows
 * its rows in Unreal's order, is titled by what its Get Description says, and its header opens its graph and finds it among
 * the assets. Each group's name says what it proves.
 */
@LDLRegisterClient(name = "es_state_tree_node_editor", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class StateTreeGraphNodeEditorScenario implements UIScenario {

    private static final String TASK_NAME = "ScenarioGraphTask";
    private static final String TREE_NAME = "ScenarioGraphNodeTree";
    private static final String TASK_PATH = "es.st_node.task_path";
    private static final String TREE_PATH = "es.st_node.tree_path";
    private static final String ROWS_NAME = "ScenarioRowOrder";
    private static final String ROWS_PATH = "es.st_node.rows_path";
    private static final String ADDED_PATH = "es.st_node.added_path";
    private static final String BEFORE = "es.st_node.before";
    private static final String UNLISTED = "uitest_st_node_unlisted";
    private static final String LISTED = "uitest_st_node_listed";
    private static final String OBJECT_TYPE_FOUND = "#es_st_type_found_com_lowdragmc_entitystudio_runtime_prefab_esobject";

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

        s.group("the task graph is an entry of a tree's node picker, and a node of it shows its Output", g -> {
            g.step("close the graph", ctx -> {
                view(ctx).graphEditor().clear();
                view(ctx).removeSelf();
            }).step("make a tree and open it", ctx -> ctx.put(TREE_PATH, EsUiTest.addAndOpen(ctx,
                    StateTreeResource.INSTANCE, TREE_NAME, StateTreeDocument.newPayload())));
            g.settleMs(600).waitUntil("the tree opened", ctx -> treeView(ctx) != null);
            EsUiTest.clickPoint(g, "select Root", ctx -> EsUiTest.at("#es_st_row_" + root(ctx).id).apply(ctx));
            g.waitUntil("Root's Tasks came up", ctx -> ctx.exists("#es_st_add_node_tasks"));
            EsUiTest.clickPoint(g, "open the node picker", EsUiTest.at("#es_st_add_node_tasks"));
            g.waitUntil("the graph among the tasks", ctx -> ctx.exists(graphPick(ctx, "es_st_node_pick_")))
                    .typeInto("#es_st_node_search", "scenario graph")
                    .waitUntil("found by the words of its name", ctx -> ctx.exists(graphPick(ctx, "es_st_node_found_")))
                    .screenshot("st_node_05_picker");
            EsUiTest.doubleClick(g, "pick it", ctx -> EsUiTest.at(graphPick(ctx, "es_st_node_found_")).apply(ctx));
            g.waitUntil("a task of the graph on Root", ctx -> !root(ctx).tasks.isEmpty()
                            && root(ctx).tasks.getFirst().getNode() instanceof StateTreeGraphTask)
                    .check("of the asset saved", ctx -> ((StateTreeGraphTask) root(ctx).tasks.getFirst().getNode()).graph
                            .ref().equals(graphRef()))
                    .check("called by its file's name in words", ctx -> {
                        ctx.log("called: " + root(ctx).tasks.getFirst().getName());
                        return "Scenario Graph Task".equals(root(ctx).tasks.getFirst().getName());
                    })
                    .waitUntil("its Output's row came up", ctx -> ctx.exists(outputRow(ctx)))
                    .check("marked OUT", ctx -> {
                        String out = Component.translatable("es.state_tree.editor.pill.out").getString();
                        List<Label> labels = new ArrayList<>();
                        collect(ctx.el(outputRow(ctx)).element(), Label.class, labels);
                        return labels.stream().anyMatch(label -> out.equals(label.getText().getString()));
                    })
                    .check("with a binding button", ctx -> !EsUiTest.descendantsWithIdPrefix(
                            ctx.el(outputRow(ctx)).element(), "es_st_bind_").isEmpty())
                    .screenshot("st_node_06_in_tree");
        });

        s.group("a graph node's rows: its Contexts, Inputs, the Parameters shown in the tree, its Outputs — in that order", g -> {
            g.step("save a graph whose variables are declared out of that order", ctx -> {
                IResourcePath path = provider().createSubPath(ROWS_NAME);
                provider().addResource(path, rowsGraph());
                ctx.put(ROWS_PATH, path);
            });
            EsUiTest.clickPoint(g, "open the node picker", EsUiTest.at("#es_st_add_node_tasks"));
            g.waitUntil("the picker open", ctx -> ctx.exists("#es_st_node_search"))
                    .typeInto("#es_st_node_search", "row order")
                    .waitUntil("found", ctx -> ctx.exists(graphPick(ctx, ROWS_NAME, "es_st_node_found_")));
            EsUiTest.doubleClick(g, "pick it", ctx -> EsUiTest.at(graphPick(ctx, ROWS_NAME, "es_st_node_found_")).apply(ctx));
            g.waitUntil("its rows came up", ctx -> root(ctx).tasks.size() == 2 && ctx.exists(propertyRow(ctx, 1, "Out")))
                    .check("top to bottom: Ctx, In, Shown, Out", ctx -> {
                        float ctxY = ctx.el(propertyRow(ctx, 1, "Ctx")).bounds().y();
                        float inY = ctx.el(propertyRow(ctx, 1, "In")).bounds().y();
                        float shownY = ctx.el(propertyRow(ctx, 1, "Shown")).bounds().y();
                        float outY = ctx.el(propertyRow(ctx, 1, "Out")).bounds().y();
                        ctx.log("rows at " + ctxY + ", " + inY + ", " + shownY + ", " + outY);
                        return ctxY < inY && inY < shownY && shownY < outY;
                    })
                    .check("a Parameter not shown in the tree has no row", ctx -> !ctx.exists(propertyRow(ctx, 1, "Hidden")))
                    .check("titled by what its Get Description says, its markup read", ctx -> {
                        String title = EsUiTest.textOf(ctx.el("#es_st_node_title_" + root(ctx).tasks.get(1).id).element());
                        ctx.log("titled: " + title);
                        return "Order 0.000000".equals(title);
                    })
                    .screenshot("st_node_07_rows");
        });

        s.group("a graph node's header opens its graph, and finds it among the assets", g -> {
            g.waitUntil("its two buttons came up", ctx -> ctx.exists(headerButton(ctx, "edit"))
                    && ctx.exists(headerButton(ctx, "browse")));
            EsUiTest.clickPoint(g, "Edit the node's graph", ctx -> EsUiTest.at(headerButton(ctx, "edit")).apply(ctx));
            g.settleMs(600).waitUntil("a graph opened", ctx -> view(ctx) != null)
                    .check("the node's: its variables", ctx -> {
                        List<String> names = new ArrayList<>();
                        for (var declaration : view(ctx).document().graph().graphModel.getGraphVariableModels()) {
                            names.add(declaration.getName());
                        }
                        ctx.log("opened: " + names);
                        return names.equals(List.of("Out", "Hidden", "Shown", "In", "Ctx"));
                    })
                    .screenshot("st_node_08_edit_graph");
            g.step("close it", ctx -> {
                view(ctx).graphEditor().clear();
                view(ctx).removeSelf();
            });
            g.settleMs(300).waitUntil("the tree's Details again", ctx -> ctx.exists(headerButton(ctx, "browse")));
            EsUiTest.clickPoint(g, "Browse to the node's graph", ctx -> EsUiTest.at(headerButton(ctx, "browse")).apply(ctx));
            g.waitUntil("the Assets tab shown", ctx -> {
                var resources = EsUiTest.editor(ctx).resourceView;
                return resources.tabView.getSelectedTab() == resources.getAssetBrowserTab();
            }).waitUntil("the graph's file selected there", ctx -> {
                File selected = EsUiTest.editor(ctx).resourceView.getAssetBrowser().getSelectedFile();
                File file = ((FilePath) ctx.<IResourcePath>get(ROWS_PATH)).file;
                ctx.log("selected: " + selected);
                return selected != null && selected.getAbsoluteFile().toPath().normalize()
                        .equals(file.getAbsoluteFile().toPath().normalize());
            }).screenshot("st_node_09_browse_graph");
        });

        s.group("a graph's Description saved is followed by the open tree: the node's title, the tree still saved, its compile"
                + " out of date", g -> {
            EsUiTest.clickPoint(g, "Save the tree", EsUiTest.at("#es_state_tree_save"));
            EsUiTest.clickPoint(g, "Compile it", EsUiTest.at("#es_state_tree_compile"));
            g.settleMs(300).check("saved and compiled", ctx -> !treeView(ctx).isDirty()
                    && treeView(ctx).document().compileStatus() != StateTreeDocument.CompileStatus.UNKNOWN);
            EsUiTest.clickPoint(g, "Edit the node's graph", ctx -> EsUiTest.at(headerButton(ctx, "edit")).apply(ctx));
            g.settleMs(600).waitUntil("the graph opened", ctx -> view(ctx) != null)
                    .step("give it a Description", ctx -> ((StringConfigurator) ctx.el("#es_st_node_setting_description")
                            .element()).textField.setText("<s>Ordered</> rows", true))
                    .waitUntil("something to save", ctx -> view(ctx).graphEditor().isDirty());
            EsUiTest.clickPoint(g, "Save the graph", ctx -> centre(view(ctx).graphEditor().saveButton));
            g.settleMs(300).check("saved", ctx -> !view(ctx).graphEditor().isDirty())
                    .step("back to the tree", ctx -> {
                        view(ctx).graphEditor().clear();
                        view(ctx).removeSelf();
                    })
                    .waitUntil("the node titled by the Description, its markup read", ctx -> "Ordered rows".equals(
                            EsUiTest.textOf(ctx.el("#es_st_node_title_" + root(ctx).tasks.get(1).id).element())))
                    .check("the tree as it was saved", ctx -> !treeView(ctx).isDirty())
                    .check("its compile out of date", ctx -> treeView(ctx).document().compileStatus()
                            == StateTreeDocument.CompileStatus.UNKNOWN)
                    .screenshot("st_node_10_follow_description");
        });

        s.group("a graph's new Input saved is followed: the node has it, with its row, and the tree is unsaved", g -> {
            EsUiTest.clickPoint(g, "Edit the node's graph", ctx -> EsUiTest.at(headerButton(ctx, "edit")).apply(ctx));
            g.settleMs(600).waitUntil("the graph opened", ctx -> view(ctx) != null)
                    .step("add an Input — marked shown in the tree too, which an Input's row does not need", ctx -> {
                        var declaration = (VariableDeclarationModel) view(ctx).document().graph().graphModel
                                .createVariable("Fresh", float.class, 0f, VariableKind.LOCAL);
                        EsStateTreeVariableDeclarationModel.setUsage(declaration, StateTreeProperty.Usage.INPUT);
                        declaration.setScope(VariableScope.EXPOSED);
                    })
                    .waitUntil("something to save", ctx -> view(ctx).graphEditor().isDirty());
            EsUiTest.clickPoint(g, "Save the graph", ctx -> centre(view(ctx).graphEditor().saveButton));
            g.settleMs(300).check("saved", ctx -> !view(ctx).graphEditor().isDirty())
                    .step("back to the tree", ctx -> {
                        view(ctx).graphEditor().clear();
                        view(ctx).removeSelf();
                    })
                    .waitUntil("the new Input's row came up", ctx -> ctx.exists(propertyRow(ctx, 1, "Fresh")))
                    .check("in the node's data", ctx -> root(ctx).tasks.get(1).<StateTreePropertyBag>getInstanceData()
                            .has("Fresh"))
                    .check("the tree has something to save", ctx -> treeView(ctx).isDirty())
                    .screenshot("st_node_11_follow_input");
        });

        s.group("Find looks through a graph node's properties as Details shows them: a Parameter shown in the tree, by its"
                + " value; an Input, and a Parameter not shown, not", g -> {
            g.step("show the Find tab", ctx -> showTab(ctx, "#es_st_find"));
            find(g, "shown", "Shown's value under the node", List.of("Shown = 0.0"));
            find(g, "fresh", "not the Input Fresh, which shows its type — shown in the tree or not", List.of());
            find(g, "shown", "Shown again", List.of("Shown = 0.0"));
            find(g, "hidden", "not Hidden, which the tree does not show", List.of());
        });

        s.group("the tree's object parameter says it is set on the State Tree component; a state's says its type", g -> {
            g.step("an object parameter on the tree", ctx -> treeView(ctx).edit("es.state_tree.editor.undo.add_property",
                    () -> treeView(ctx).document().data().rootParameters.add("Target", ESObject.class)));
            g.step("Asset Details in front", ctx -> showTab(ctx, "#es_st_category_root_parameters"));
            g.waitUntil("the tree's row", ctx -> ctx.exists("#es_st_parameter_value_root_Target"))
                    .check("set on the State Tree component", ctx -> EsUiTest.textOf(ctx.el(
                            "#es_st_parameter_value_root_Target").element()).contains(Component.translatable(
                            "es.state_tree.editor.parameters.set_on_component").getString()));
            EsUiTest.clickPoint(g, "+ on Root's Parameters", EsUiTest.at("#es_st_add_parameter_state"));
            g.waitUntil("its row", ctx -> ctx.exists("#es_st_parameter_state_NewProperty"));
            EsUiTest.clickPoint(g, "its name", EsUiTest.at("#es_st_parameter_state_NewProperty"));
            g.waitUntil("its menu", ctx -> !ctx.query().select(".__menu_leaf-node__").list().isEmpty());
            EsUiTest.clickPoint(g, "its type, the menu's first", ctx -> centre(
                    ctx.query().select(".__menu_leaf-node__").list().getFirst().element()));
            g.waitUntil("the type list", ctx -> ctx.exists("#es_st_type_search"))
                    .typeInto("#es_st_type_search", "esobject")
                    .waitUntil("ESObject found", ctx -> ctx.exists(OBJECT_TYPE_FOUND));
            EsUiTest.doubleClick(g, "pick it", EsUiTest.at(OBJECT_TYPE_FOUND));
            g.waitUntil("an object now", ctx -> StateTreePropertyType.of(ESObject.class)
                            .equals(root(ctx).parameters.typeOf("NewProperty")))
                    .waitUntil("a state's row says its type, which it can be bound to", ctx -> {
                        if (!ctx.exists("#es_st_parameter_value_state_NewProperty")) {
                            return false;
                        }
                        String says = EsUiTest.textOf(ctx.el("#es_st_parameter_value_state_NewProperty").element());
                        ctx.log("the state's says " + says);
                        return says.contains("ESObject") && !says.contains(Component.translatable(
                                "es.state_tree.editor.parameters.set_on_component").getString());
                    })
                    .screenshot("st_node_16_object_parameter");
        });

        s.group("New Task saves an empty task graph beside the tree as Unreal names it, opens it, and leaves the tree as it"
                + " was", g -> {
            g.step("nothing of that name left over", ctx -> {
                if (newTaskFile().isFile()) {
                    provider().removeResource(new FilePath(newTaskFile()));
                }
            });
            g.waitUntil("New Task, New Condition and New Consideration; no New Evaluator, as Unreal's",
                    ctx -> ctx.exists("#es_state_tree_new_task") && ctx.exists("#es_state_tree_new_condition")
                            && ctx.exists("#es_state_tree_new_consideration") && !ctx.exists("#es_state_tree_new_evaluator"));
            EsUiTest.clickPoint(g, "New Task", EsUiTest.at("#es_state_tree_new_task"));
            g.waitUntil("asked where to save it", ctx -> ctx.query().type(Dialog.class).count() > 0)
                    .check("named as Unreal names it", ctx -> {
                        List<TextField> fields = new ArrayList<>();
                        collect(ctx.query().type(Dialog.class).one().element(), TextField.class, fields);
                        ctx.log("offered: " + fields.stream().map(TextField::getText).toList());
                        return fields.stream().anyMatch(field -> field.getText().equals("StateTreeTask_New"));
                    })
                    .screenshot("st_node_12_new_task_dialog");
            EsUiTest.clickPoint(g, "Save it there", EsUiTest.at(".__confirm-button__"));
            g.waitUntil("a task graph opened", ctx -> view(ctx) != null
                            && view(ctx).document().kind() == StateTreeNodeTypes.Kind.TASK)
                    .check("saved beside the tree", ctx -> newTaskFile().isFile())
                    .check("an empty task graph", ctx -> {
                        CompoundTag saved = provider().getResource(new FilePath(newTaskFile()));
                        return saved != null && StateTreeNodeGraphCodec.settingsOf(saved).base == StateTreeNodeTypes.Kind.TASK
                                && StateTreeNodeGraphCodec.graphOf(saved).isEmpty();
                    })
                    .check("the tree as it was: Root's two tasks", ctx -> root(ctx).tasks.size() == 2)
                    .screenshot("st_node_13_new_task");
            g.step("close it", ctx -> {
                view(ctx).graphEditor().clear();
                view(ctx).removeSelf();
            });
        });

        s.group("New Task under a name already there is refused", g -> {
            EsUiTest.clickPoint(g, "New Task again", EsUiTest.at("#es_state_tree_new_task"));
            g.waitUntil("asked where", ctx -> ctx.query().type(Dialog.class).count() > 0);
            EsUiTest.clickPoint(g, "the same name", EsUiTest.at(".__confirm-button__"));
            g.waitUntil("told the name is taken", ctx -> ctx.query().type(Dialog.class).list().stream()
                            .anyMatch(dialog -> EsUiTest.textOf(dialog.element()).contains(
                                    Component.translatable("es.state_tree.editor.new_node.taken").getString())))
                    .check("nothing opened", ctx -> view(ctx) == null)
                    .screenshot("st_node_14_name_taken");
            g.step("close the notice", ctx -> {
                for (var dialog : ctx.query().type(Dialog.class).list()) {
                    ((Dialog) dialog.element()).close();
                }
            });
        });

        s.group("saved into a folder no page lists, the author is asked whether to list it: not listed, it is still made and"
                + " opened; listed, the page has it", g -> {
            EsUiTest.clickPoint(g, "New Condition", EsUiTest.at("#es_state_tree_new_condition"));
            g.waitUntil("asked where", ctx -> ctx.query().type(Dialog.class).count() > 0)
                    .step("into a folder of its own", ctx -> dialogField(ctx).setText(UNLISTED + "/StateTreeCondition_New",
                            true));
            EsUiTest.clickPoint(g, "Save it there", EsUiTest.at(".__confirm-button__"));
            g.waitUntil("asked whether to list the folder", ctx -> dialogSays(ctx, "es.state_tree.editor.new_node.list_folder"))
                    .screenshot("st_node_15_list_folder");
            EsUiTest.clickPoint(g, "No", EsUiTest.at(".__reject-button__"));
            g.waitUntil("the condition graph opened", ctx -> view(ctx) != null
                            && view(ctx).document().kind() == StateTreeNodeTypes.Kind.CONDITION)
                    .check("made in that folder", ctx -> new File(folder(UNLISTED), "StateTreeCondition_New"
                            + StateTreeGraphNodeResource.INSTANCE.getFileExtension()).isFile())
                    .check("which no page lists", ctx -> ResourceFolders.find(StateTreeGraphNodeResource.INSTANCE,
                            folder(UNLISTED)) == null)
                    .step("close it", ctx -> {
                        view(ctx).graphEditor().clear();
                        view(ctx).removeSelf();
                    });
            EsUiTest.clickPoint(g, "New Consideration", EsUiTest.at("#es_state_tree_new_consideration"));
            g.waitUntil("asked where", ctx -> ctx.query().type(Dialog.class).count() > 0)
                    .step("into another folder of its own", ctx -> dialogField(ctx).setText(
                            LISTED + "/StateTreeConsideration_New", true));
            EsUiTest.clickPoint(g, "Save it there", EsUiTest.at(".__confirm-button__"));
            g.waitUntil("asked whether to list the folder", ctx -> dialogSays(ctx, "es.state_tree.editor.new_node.list_folder"));
            EsUiTest.clickPoint(g, "Yes", EsUiTest.at(".__confirm-button__"));
            g.waitUntil("the consideration graph opened", ctx -> view(ctx) != null
                            && view(ctx).document().kind() == StateTreeNodeTypes.Kind.CONSIDERATION)
                    .check("the folder listed on the page, the graph with it", ctx -> {
                        var listed = ResourceFolders.find(StateTreeGraphNodeResource.INSTANCE, folder(LISTED));
                        return listed != null && listed.hasResource(new FilePath(new File(folder(LISTED),
                                "StateTreeConsideration_New" + StateTreeGraphNodeResource.INSTANCE.getFileExtension())));
                    })
                    .step("close it", ctx -> {
                        view(ctx).graphEditor().clear();
                        view(ctx).removeSelf();
                    });
        });

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("take the scenario's assets back out", ctx -> {
            IResourceProvider<CompoundTag> provider = provider();
            for (String key : List.of(TASK_PATH, ADDED_PATH, ROWS_PATH)) {
                IResourcePath path = ctx.get(key);
                if (provider != null && path != null) {
                    provider.removeResource(path);
                }
            }
            if (provider != null && newTaskFile().isFile()) {
                provider.removeResource(new FilePath(newTaskFile()));
            }
            // the folder listed by the scenario unlisted again, and both its folders gone
            var listed = ResourceFolders.find(StateTreeGraphNodeResource.INSTANCE, folder(LISTED));
            if (listed != null) {
                StateTreeGraphNodeResource.INSTANCE.getResourceInstance().removeCustomProvider(listed);
            }
            for (String name : List.of(UNLISTED, LISTED)) {
                File[] files = folder(name).listFiles();
                for (File file : files == null ? new File[0] : files) {
                    file.delete();
                }
                folder(name).delete();
            }
            IResourceProvider<CompoundTag> trees = EsUiTest.fileProvider(StateTreeResource.INSTANCE);
            if (trees != null && ctx.get(TREE_PATH) != null) {
                trees.removeResource(ctx.get(TREE_PATH));
            }
        });
    }

    /** The saved task graph's reference, as the library lists it. */
    private static String graphRef() {
        return graphRef(TASK_NAME);
    }

    private static String graphRef(String name) {
        for (String ref : ESAssets.client().refs(ESAssetKinds.STATE_TREE_NODE)) {
            if (ref.contains(name)) {
                return ref;
            }
        }
        return "";
    }

    /** The picker's row for the saved task graph — in its tree ({@code es_st_node_pick_}) or its search's. */
    private static String graphPick(TestContext ctx, String in) {
        return graphPick(ctx, TASK_NAME, in);
    }

    private static String graphPick(TestContext ctx, String name, String in) {
        return "#" + in + (StateTreeBuiltins.GRAPH_TASK + "@" + graphRef(name)).replaceAll("[^A-Za-z0-9_]", "_");
    }

    /** The row of the graph node's one variable, an Output. */
    private static String outputRow(TestContext ctx) {
        return propertyRow(ctx, 0, "New_Variable");
    }

    /** The row of the property {@code name} of Root's task {@code index}. */
    private static String propertyRow(TestContext ctx, int index, String name) {
        return "#es_st_property_" + root(ctx).tasks.get(index).id + "_" + name;
    }

    /** Enter on {@code query} in Find: the value rows it shows are exactly {@code values}. */
    private static void find(ScenarioBuilder g, String query, String what, List<String> values) {
        g.typeInto("#es_st_find_search", query);
        g.key(GLFW.GLFW_KEY_ENTER);
        // an empty answer after a full one: the old rows still there would fail it, so nothing is passed by not looking
        g.waitUntil(query + ": " + what, ctx -> {
            List<String> found = new ArrayList<>();
            for (UIElement row : EsUiTest.descendantsWithIdPrefix(ctx.el("#es_st_find").element(), "es_st_find_value_")) {
                found.add(EsUiTest.textOf(row));
            }
            ctx.log(query + " found " + found);
            return found.equals(values);
        });
    }

    /** The tab holding {@code selector} brought to the front. */
    private static void showTab(TestContext ctx, String selector) {
        for (UIElement at = ctx.el(selector).element(); at != null; at = at.getParent()) {
            if (at instanceof View tab && tab.getViewContainer() != null) {
                tab.getViewContainer().selectView(tab);
                return;
            }
        }
        ctx.require("a tab holds " + selector, false);
    }

    /** A folder in the library's for the scenario's own — {@link #UNLISTED} or {@link #LISTED}. */
    private static File folder(String name) {
        return new File(ResourceFolders.library(StateTreeGraphNodeResource.INSTANCE).resourceLocation, name);
    }

    /** The save dialog's name field. */
    private static TextField dialogField(TestContext ctx) {
        List<TextField> fields = new ArrayList<>();
        collect(ctx.query().type(Dialog.class).one().element(), TextField.class, fields);
        return fields.getFirst();
    }

    /** Whether an open dialog says what {@code key} does. */
    private static boolean dialogSays(TestContext ctx, String key) {
        String words = Component.translatable(key).getString();
        return ctx.query().type(Dialog.class).list().stream()
                .anyMatch(dialog -> EsUiTest.textOf(dialog.element()).contains(words));
    }

    /** Where New Task saves first: beside the tree — the library's folder — as Unreal names a new task Blueprint. */
    private static File newTaskFile() {
        return new File(ResourceFolders.library(StateTreeGraphNodeResource.INSTANCE).resourceLocation,
                "StateTreeTask_New" + StateTreeGraphNodeResource.INSTANCE.getFileExtension());
    }

    /** The header button {@code which} — {@code edit} or {@code browse} — of Root's second task. */
    private static String headerButton(TestContext ctx, String which) {
        return "#es_st_node_" + which + "_" + root(ctx).tasks.get(1).id;
    }

    /**
     * A task graph of five variables declared out of the order the node shows them in: Out (an Output), Hidden (a Parameter
     * not shown in the tree), Shown (one shown), In (an Input), Ctx (a Context of the tree's owner); its Get Description
     * says "<b>Order</> " and Shown.
     */
    private static CompoundTag rowsGraph() {
        EsStateTreeNodeGraph graph = EsStateTreeNodeGraph.factory(StateTreeNodeTypes.Kind.TASK).get();
        CustomGraphModelImpl model = graph.graphModel;
        declare(model, "Out", float.class, StateTreeProperty.Usage.OUTPUT, false);
        declare(model, "Hidden", float.class, StateTreeProperty.Usage.PARAMETER, false);
        VariableDeclarationModelBase shown = declare(model, "Shown", float.class, StateTreeProperty.Usage.PARAMETER, true);
        declare(model, "In", float.class, StateTreeProperty.Usage.INPUT, false);
        declare(model, "Ctx", Entity.class, StateTreeProperty.Usage.CONTEXT, false);
        NodeModel entry = GraphAuthoring.addNode(model, EsStateTreeNodes.GetDescription.class, new Vector2f());
        NodeModel value = GraphAuthoring.addNode(model, EsStateTreeNodes.GetPropertyDescription.class, new Vector2f(0, 200));
        SetVarNode.prefill(value, shown);
        NodeModel words = GraphAuthoring.addNode(model, ConcatNode.class, new Vector2f(200, 100));
        GraphAuthoring.setInputConstant(words, PortIds.in(1), "<b>Order</> ");
        GraphAuthoring.wire(model, value, "returnValue", words, PortIds.in(2));
        NodeModel answer = GraphAuthoring.addNode(model, EsStateTreeNodes.DescriptionReturn.class, new Vector2f(400, 0));
        GraphAuthoring.wire(model, words, "out", answer, "returnValue");
        GraphAuthoring.wire(model, entry, "next", answer, "trigger");
        StateTreeNodeGraphSettings settings = new StateTreeNodeGraphSettings();
        settings.base = StateTreeNodeTypes.Kind.TASK;
        return StateTreeNodeGraphCodec.write(model.serializeNBT(Platform.getFrozenRegistry()), settings);
    }

    private static VariableDeclarationModel declare(CustomGraphModelImpl model, String name, Class<?> type,
                                                    StateTreeProperty.Usage usage, boolean shown) {
        var declaration = (VariableDeclarationModel) model.createVariable(name, type,
                type == float.class ? 0f : null, VariableKind.LOCAL);
        EsStateTreeVariableDeclarationModel.setUsage(declaration, usage);
        if (shown) {
            declaration.setScope(VariableScope.EXPOSED);
        }
        return declaration;
    }

    @Nullable
    private static StateTreeEditorView treeView(TestContext ctx) {
        for (var open : EsUiTest.editor(ctx).rootWindow.getAllViews()) {
            if (open instanceof StateTreeEditorView view) {
                return view;
            }
        }
        return null;
    }

    private static StateTreeEditorState root(TestContext ctx) {
        return treeView(ctx).document().data().subTrees.getFirst();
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
