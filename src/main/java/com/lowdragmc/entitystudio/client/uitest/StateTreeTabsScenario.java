package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.statetree.PropertyBindingPath;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConsiderations;
import com.lowdragmc.entitystudio.core.statetree.StateTreeDelayTask;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorNode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorStructs;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import com.lowdragmc.entitystudio.gui.editor.resource.StateTreeResource;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeDocument;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeEditorSettings;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeEditorView;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponentSchema;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeDebugTextTask;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.ui.SplittableWindow;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.ViewContainer;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ILibraryItem;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ItemLibraryPanel;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Menu;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextArea;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList;
import com.lowdragmc.lowdraglib2.gui.util.ITreeNode;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.monster.Zombie;
import org.appliedenergistics.yoga.YogaEdge;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * <b>The State Tree editor's other tabs and its view options</b> (doc 52 §3.9, §3.11; spec
 * {@code 52-research/ue-editor-tabs.md}): tick marks, the view options and Display Nodes IDs; the Bindings tab, the
 * Outliner, Find and Statistics; drags between States and the Outliner and between editors; folds; Add State under a fold;
 * the target picker; the schema's owner class.
 * The tree: Root ▸ Rated ⟨a custom tick rate; Debug Text⟩, Ticking ⟨Delay⟩, Quiet ⟨Debug Text; parameter Patience⟩,
 * Polling ⟨Debug Text; On Tick → Quiet; enter condition Compare Bool⟩ ▸ Inner ⟨consideration Constant⟩ ▸ Deep; a global Debug
 * Text named Announcer; the tree's parameters Wait and Ready, bound to the Delay's Duration and the condition's Left. The
 * editor's preferences are put back afterwards.
 */
@LDLRegisterClient(
        name = "es_state_tree_tabs",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class StateTreeTabsScenario implements UIScenario {

    private static final String NAME = "ScenarioStateTreeTabs";
    private static final String PATH = "es.st_tabs.path";
    private static final String PREFS = "es.st_tabs.prefs";
    private static final String TICKER = "es.st_tabs.ticker";
    private static final String GLOBAL = "es.st_tabs.global";
    private static final String CONDITION = "es.st_tabs.condition";
    private static final String OTHER = "es.st_tabs.other";
    private static final String OTHER_PATH = "es.st_tabs.other_path";
    private static final String COPY_PATH = "es.st_tabs.copy_path";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "state_tree")
                .guiScale(2)
                .scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.step("remember the editor's preferences, then start from the view options' defaults", ctx -> {
            ctx.put(PREFS, EditorPrefs.snapshot());
            // a run killed half way leaves its choices saved: the next one must not start from them
            for (String key : List.of(
                    StateTreeEditorSettings.DISPLAY_NODE,
                    StateTreeEditorSettings.DISPLAY_COUNT,
                    StateTreeEditorSettings.STATE_HEIGHT,
                    StateTreeEditorSettings.NODE_HEIGHT)) {
                EditorPrefs.remove(key);
            }
        });
        s.step("write the tree and open it", ctx -> {
            StateTreeEditorData data = StateTreeCodec.read(StateTreeDocument.newPayload());
            StateTreeEditorState root = data.subTrees.getFirst();
            StateTreeEditorState rated = root.addChildState("Rated");
            rated.hasCustomTickRate = true;
            rated.customTickRate = 0.5f;
            rated.addTask(new StateTreeDebugTextTask());
            StateTreeEditorNode<?> delay = root.addChildState("Ticking").addTask(new StateTreeDelayTask());
            StateTreeEditorState quiet = root.addChildState("Quiet");
            quiet.addTask(new StateTreeDebugTextTask());
            quiet.parameters.add("Patience", float.class);
            quiet.parameters.set("Patience", 3f);
            StateTreeEditorState polling = root.addChildState("Polling");
            polling.addTask(new StateTreeDebugTextTask());
            polling.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, quiet);
            ctx.put(CONDITION, polling.addEnterCondition(new StateTreeCommonConditions.CompareBool()).id);
            StateTreeEditorState inner = polling.addChildState("Inner");
            inner.addChildState("Deep");
            inner.addConsideration(new StateTreeCommonConsiderations.Constant());
            data.rootParameters.add("Wait", float.class);
            data.rootParameters.set("Wait", 2f);
            StateTreeDebugTextTask announcer = new StateTreeDebugTextTask();
            announcer.name = "Announcer";
            ctx.put(GLOBAL, data.addGlobalTask(announcer).id);
            data.addPropertyBinding(
                    new PropertyBindingPath(
                            data.rootParametersId, List.of(new PropertyBindingPath.Segment("Wait", -1))),
                    new PropertyBindingPath(delay.id, List.of(new PropertyBindingPath.Segment("duration", -1))));
            // an Input must be bound to compile (Unreal's too)
            data.rootParameters.add("Ready", boolean.class);
            data.addPropertyBinding(
                    new PropertyBindingPath(
                            data.rootParametersId, List.of(new PropertyBindingPath.Segment("Ready", -1))),
                    new PropertyBindingPath(ctx.get(CONDITION), List.of(new PropertyBindingPath.Segment("left", -1))));
            ctx.put(PATH, EsUiTest.addAndOpen(ctx, StateTreeResource.INSTANCE, NAME, StateTreeCodec.write(data)));
        });
        s.waitUntil(
                "open, compiled",
                ctx -> view(ctx) != null
                        && document(ctx).compiled() != null
                        && ctx.exists("#es_st_row_" + state(ctx, "Polling").id));

        // ---- tick marks, view options, node ids ----
        s.group("a state's tick mark says why it ticks, from the compile; a task's header has one too", g -> {
            g.waitUntil(
                            "Rated marked: its custom tick rate",
                            ctx -> ctx.exists(rowTick(ctx, "Rated"))
                                    && EsUiTest.textOf(ctx.el(rowTick(ctx, "Rated"))
                                                    .element())
                                            .equals("⟳"))
                    .check("Polling marked: its transition ticks", ctx -> ctx.exists(rowTick(ctx, "Polling")))
                    .check(
                            "Ticking not: a Delay schedules its own wake-up, as Unreal's (not considered for scheduling)",
                            ctx -> !ctx.exists(rowTick(ctx, "Ticking")))
                    .check("Quiet not: nothing in it ticks", ctx -> !ctx.exists(rowTick(ctx, "Quiet")));
            EsUiTest.clickPoint(g, "select Quiet", ctx -> boxOf(ctx, "Quiet"));
            g.waitUntil(
                    "its Debug Text's header not marked",
                    ctx -> ctx.exists(nodeTick(ctx, "Quiet"))
                            && !ctx.el(nodeTick(ctx, "Quiet")).element().isDisplayed());
            // a task kind that ticks: no built-in one does, so a Debug Text told to — added after the compile
            g.step("give Quiet a task that ticks", ctx -> {
                StateTreeDebugTextTask ticker = new StateTreeDebugTextTask();
                ticker.shouldCallTick = true;
                view(ctx)
                        .edit(
                                "es.state_tree.editor.undo.add_node",
                                () -> ctx.put(TICKER, state(ctx, "Quiet").addTask(ticker).id));
            });
            g.waitUntil(
                            "not compiled yet, its header shows its own: it ticks",
                            ctx -> ctx.exists(tickerTick(ctx))
                                    && ctx.el(tickerTick(ctx)).element().isDisplayed()
                                    && EsUiTest.textOf(ctx.el(tickerTick(ctx)).element())
                                            .equals("⟳"))
                    .check("the row, from the last compile, not", ctx -> !ctx.exists(rowTick(ctx, "Quiet")))
                    .screenshot("st_tabs_01_tick_marks");
        });
        s.group("view options: Display Node hides lines and the marks, a menu that stays open; one bit a click", g -> {
            EsUiTest.clickPoint(g, "open the view options", EsUiTest.at("#es_st_view_options"));
            g.waitUntil("the panel open", ctx -> ctx.exists("#es_st_view_options_panel"))
                    .check("Display Node: all four, three named", ctx -> EsUiTest.textOf(
                                    ctx.el("#es_st_view_display_node").element())
                            .equals("Condition | Task | Transition | ..."));
            EsUiTest.clickPoint(g, "open Display Node", EsUiTest.at("#es_st_view_display_node"));
            g.waitUntil("its menu", ctx -> menuSays(ctx).contains("Flag"));
            EsUiTest.clickMenuLeaf(g, "Flag off", "Flag");
            g.waitUntil(
                            "no tick marks: the rows' gone, the header's hidden",
                            ctx -> !StateTreeEditorSettings.showsNode(StateTreeEditorSettings.FLAG)
                                    && !ctx.exists(rowTick(ctx, "Rated"))
                                    && !ctx.el(tickerTick(ctx)).element().isDisplayed())
                    .check("the menu still open", ctx -> menuSays(ctx).contains("Task"))
                    .waitUntil("the button names the three left", ctx -> EsUiTest.textOf(
                                    ctx.el("#es_st_view_display_node").element())
                            .equals("Condition | Task | Transition"));
            EsUiTest.clickMenuLeaf(g, "Task off", "Task");
            g.waitUntil("no tasks line", ctx -> !ctx.exists(chip(ctx, "Ticking")));
            EsUiTest.clickMenuLeaf(g, "Transition off", "Transition");
            g.waitUntil(
                            "no transitions",
                            ctx -> !ctx.exists("#es_st_chip_"
                                    + state(ctx, "Polling").transitions.getFirst().id))
                    .check("the box stays", ctx -> ctx.exists("#es_st_row_" + state(ctx, "Polling").id))
                    .check(
                            "Polling's enter condition still there",
                            ctx -> ctx.exists("#es_st_chip_" + ctx.get(CONDITION)));
            EsUiTest.clickMenuLeaf(g, "Condition off", "Condition");
            g.waitUntil(
                    "no line under the box: Polling's enter condition gone",
                    ctx -> !ctx.exists("#es_st_chip_" + ctx.get(CONDITION)));
            EsUiTest.clickMenuLeaf(g, "Task back", "Task");
            EsUiTest.clickMenuLeaf(g, "Transition back", "Transition");
            EsUiTest.clickMenuLeaf(g, "Flag back", "Flag");
            EsUiTest.clickMenuLeaf(g, "Condition back", "Condition");
            g.waitUntil(
                            "all back",
                            ctx -> ctx.exists(chip(ctx, "Ticking"))
                                    && ctx.exists(rowTick(ctx, "Rated"))
                                    && ctx.el(tickerTick(ctx)).element().isDisplayed()
                                    && ctx.exists("#es_st_chip_"
                                            + state(ctx, "Polling").transitions.getFirst().id)
                                    && ctx.exists("#es_st_chip_" + ctx.get(CONDITION)))
                    .check("kept in the preferences", ctx -> StateTreeEditorSettings.displayNode() == 127);
        });
        s.group("view options: Display Count takes the (N) off and puts it back; the heights size the rows", g -> {
            g.waitUntil(
                    "Quiet's Tasks (2), Transitions (0), Parameters (1); Global Tasks (1), Parameters (2)",
                    ctx -> countSays(ctx, "tasks", "(2)")
                            && countSays(ctx, "transitions", "(0)")
                            && countSays(ctx, "state_parameters", "(1)")
                            && countSays(ctx, "global_tasks", "(1)")
                            && countSays(ctx, "root_parameters", "(2)"));
            EsUiTest.clickPoint(g, "open Display Count", EsUiTest.at("#es_st_view_display_count"));
            g.waitUntil(
                    "its menu: six, no Flag",
                    ctx -> menuSays(ctx).contains("Evaluator") && !menuSays(ctx).contains("Flag"));
            EsUiTest.clickMenuLeaf(g, "Task off", "Task");
            g.waitUntil(
                    "Tasks and Global Tasks without, Transitions with",
                    ctx -> !ctx.el("#es_st_count_tasks").element().isDisplayed()
                            && !ctx.el("#es_st_count_global_tasks").element().isDisplayed()
                            && countSays(ctx, "transitions", "(0)"));
            EsUiTest.clickMenuLeaf(g, "Task back", "Task");
            g.waitUntil("back", ctx -> countSays(ctx, "tasks", "(2)"));
            EsUiTest.clickMenuLeaf(g, "Parameter off", "Parameter");
            g.waitUntil(
                    "both Parameters without, Tasks with",
                    ctx -> !ctx.el("#es_st_count_state_parameters").element().isDisplayed()
                            && !ctx.el("#es_st_count_root_parameters").element().isDisplayed()
                            && countSays(ctx, "tasks", "(2)"));
            EsUiTest.clickMenuLeaf(g, "Parameter back", "Parameter");
            g.waitUntil(
                    "back",
                    ctx -> countSays(ctx, "state_parameters", "(1)") && countSays(ctx, "root_parameters", "(2)"));
            g.step("State Height 20, Node Height 14", ctx -> {
                ((NumberConfigurator) ctx.el("#es_st_view_state_height").element()).textField.setText("20", true);
                ((NumberConfigurator) ctx.el("#es_st_view_node_height").element()).textField.setText("14", true);
            });
            g.waitUntil(
                            "Rated's box 20 high, Ticking's Delay 14",
                            ctx -> ctx.exists(rowTick(ctx, "Rated"))
                                    && ctx.el(rowTick(ctx, "Rated"))
                                                    .element()
                                                    .getParent()
                                                    .getSizeHeight()
                                            == 20f
                                    && ctx.exists(chip(ctx, "Ticking"))
                                    && ctx.el(chip(ctx, "Ticking")).element().getSizeHeight() == 14f)
                    .screenshot("st_tabs_02_heights")
                    .step("back to 12 and 9", ctx -> {
                        ((NumberConfigurator) ctx.el("#es_st_view_state_height").element())
                                .textField.setText("12", true);
                        ((NumberConfigurator) ctx.el("#es_st_view_node_height").element()).textField.setText("9", true);
                    })
                    .waitUntil(
                            "as before",
                            ctx -> ctx.exists(rowTick(ctx, "Rated"))
                                    && ctx.el(rowTick(ctx, "Rated"))
                                                    .element()
                                                    .getParent()
                                                    .getSizeHeight()
                                            == 12f);
            // the header's gap left of the eye: the panel hangs below the header over the top rows, Quiet's among them
            EsUiTest.clickPoint(g, "click away, on the States header", ctx -> {
                UIElement add = ctx.el("#es_st_add_state").element();
                UIElement eye = ctx.el("#es_st_view_options").element();
                return new float[] {
                    (add.getPositionX() + add.getSizeWidth() + eye.getPositionX()) / 2f,
                    eye.getPositionY() + eye.getSizeHeight() / 2f
                };
            });
            g.waitUntil("the panel gone", ctx -> !ctx.exists("#es_st_view_options_panel"))
                    .check("Quiet still selected", ctx -> selected(ctx, "Quiet"));
        });
        s.group(
                "Display Nodes IDs, from the toolbar's Developer menu: ids by the states, on the chips, rows in Details",
                g -> {
                    openDisplayIds(g);
                    g.waitUntil("on", ctx -> StateTreeEditorSettings.displayIds())
                            .waitUntil(
                                    "Quiet's id after its box",
                                    ctx -> ctx.exists("#es_st_row_id_" + state(ctx, "Quiet").id)
                                            && EsUiTest.textOf(ctx.el("#es_st_row_id_" + state(ctx, "Quiet").id)
                                                            .element())
                                                    .equals(idText(state(ctx, "Quiet").id)))
                            .check("its Debug Text chip ends in (id)", ctx -> EsUiTest.textOf(
                                            ctx.el(chip(ctx, "Quiet")).element())
                                    .endsWith("("
                                            + idText(state(ctx, "Quiet").tasks.getFirst().id) + ")"))
                            .waitUntil(
                                    "Details: the state's id row and the task's",
                                    ctx -> ctx.exists("#es_st_id_" + state(ctx, "Quiet").id)
                                            && ctx.exists("#es_st_id_"
                                                    + state(ctx, "Quiet").tasks.getFirst().id))
                            .waitUntil(
                                    "Asset Details made again: Announcer's id row",
                                    ctx -> ctx.exists("#es_st_id_" + ctx.get(GLOBAL)))
                            .check("an enter condition's chip ends in (id) too", ctx -> EsUiTest.textOf(
                                            ctx.el("#es_st_chip_" + ctx.get(CONDITION))
                                                    .element())
                                    .endsWith("(" + idText(ctx.get(CONDITION)) + ")"))
                            .screenshot("st_tabs_03_ids");
                    EsUiTest.clickPoint(g, "select Polling", ctx -> boxOf(ctx, "Polling"));
                    g.waitUntil(
                                    "its transition's id row",
                                    ctx -> ctx.exists("#es_st_id_"
                                            + state(ctx, "Polling").transitions.getFirst().id))
                            .check("a transition chip gets none (Unreal's)", ctx -> !EsUiTest.textOf(
                                            ctx.el("#es_st_chip_"
                                                            + state(ctx, "Polling")
                                                                    .transitions
                                                                    .getFirst()
                                                                    .id)
                                                    .element())
                                    .contains("("))
                            .check(
                                    "Polling's counts: Enter Conditions (1), Transitions (1)",
                                    ctx -> countSays(ctx, "enter_conditions", "(1)")
                                            && countSays(ctx, "transitions", "(1)"));
                    openDisplayIds(g);
                    g.waitUntil(
                            "off: all gone",
                            ctx -> !StateTreeEditorSettings.displayIds()
                                    && !ctx.exists("#es_st_row_id_" + state(ctx, "Quiet").id)
                                    && !ctx.exists("#es_st_id_"
                                            + state(ctx, "Polling").transitions.getFirst().id));
                });

        // ---- the Bindings tab, the Outliner ----
        s.group(
                "the Bindings tab: each binding as Unreal writes it, a missing struct flagged; a click brings it into view",
                g -> {
                    g.step("a binding from a struct the tree does not have", ctx -> view(ctx)
                            .edit("es.state_tree.editor.undo.set_binding", () -> data(ctx)
                                    .addPropertyBinding(
                                            new PropertyBindingPath(
                                                    UUID.randomUUID(),
                                                    List.of(new PropertyBindingPath.Segment("value", -1))),
                                            new PropertyBindingPath(
                                                    state(ctx, "Quiet").tasks.getFirst().id,
                                                    List.of(new PropertyBindingPath.Segment("bindableText", -1))))));
                    g.step("show the Bindings tab", ctx -> showTab(ctx, "#es_st_bindings"));
                    g.waitUntil(
                                    "Wait into the Delay's Duration, first",
                                    ctx -> cellSays(ctx, "0_source_struct", "Parameter 'Global/Parameters'")
                                            && cellSays(ctx, "0_source_path", "Wait")
                                            && cellSays(ctx, "0_target_struct", "Task 'Root/Ticking/Delay Task'")
                                            && cellSays(ctx, "0_target_path", "Duration"))
                            .check(
                                    "nothing wrong with it",
                                    ctx -> !ctx.exists("#es_st_bindings_0_source_struct_error")
                                            && !ctx.exists("#es_st_bindings_0_target_path_error"))
                            .check(
                                    "Ready into Polling's enter condition, its place ending in /EnterConditions",
                                    ctx -> cellSays(ctx, "1_source_path", "Ready")
                                            && ctx.exists("#es_st_bindings_1_target_struct_text")
                                            && EsUiTest.textOf(ctx.el("#es_st_bindings_1_target_struct_text")
                                                            .element())
                                                    .startsWith("Condition 'Root/Polling/EnterConditions/"))
                            .check(
                                    "the missing one: ??? and the error, its path's too",
                                    ctx -> cellSays(ctx, "2_source_struct", "???")
                                            && ctx.exists("#es_st_bindings_2_source_struct_error")
                                            && ctx.exists("#es_st_bindings_2_source_path_error"))
                            .screenshot("st_tabs_04_bindings");
                    EsUiTest.clickPoint(g, "select Quiet", ctx -> boxOf(ctx, "Quiet"));
                    EsUiTest.clickPoint(g, "the Duration's path", EsUiTest.at("#es_st_bindings_0_target_path"));
                    g.waitUntil(
                            "Ticking selected, its Duration's row lit in Details",
                            ctx -> selected(ctx, "Ticking") && litIs(ctx, durationRowLine(ctx)));
                    EsUiTest.clickPoint(g, "select Quiet", ctx -> boxOf(ctx, "Quiet"));
                    EsUiTest.clickPoint(g, "the parameters' struct", EsUiTest.at("#es_st_bindings_0_source_struct"));
                    g.waitUntil(
                            "a global struct: the selection left alone, Asset Details' Parameters lit",
                            ctx -> selected(ctx, "Quiet")
                                    && litIs(
                                            ctx,
                                            ((Configurator) ctx.el("#es_st_category_root_parameters")
                                                            .element())
                                                    .lineContainer));
                    EsUiTest.clickPoint(g, "Wait's path", EsUiTest.at("#es_st_bindings_0_source_path"));
                    g.waitUntil(
                            "its row lit (a tree's parameter has no binding row: its value's)",
                            ctx -> litIs(
                                    ctx,
                                    ((Configurator) ctx.el("#es_st_parameter_value_root_Wait")
                                                    .element())
                                            .lineContainer));
                    EsUiTest.clickPoint(g, "select Quiet", ctx -> boxOf(ctx, "Quiet"));
                    EsUiTest.clickPoint(g, "the Delay's struct", EsUiTest.at("#es_st_bindings_0_target_struct"));
                    g.waitUntil(
                            "a state's struct: Ticking selected, its Delay lit in Details",
                            ctx -> selected(ctx, "Ticking")
                                    && litIs(
                                            ctx,
                                            lineOf(
                                                    ctx,
                                                    "#es_st_node_"
                                                            + state(ctx, "Ticking")
                                                                    .tasks
                                                                    .getFirst()
                                                                    .id)));
                    EsUiTest.clickPoint(g, "the missing struct", EsUiTest.at("#es_st_bindings_2_source_struct"));
                    g.ticks(5).check("nowhere to go: the selection as it was", ctx -> selected(ctx, "Ticking"));
                    g.step("the missing binding taken away again", ctx -> view(ctx)
                            .edit("es.state_tree.editor.undo.remove_binding", () -> data(ctx)
                                    .bindings
                                    .removeIf(b -> StateTreeEditorStructs.find(
                                                    data(ctx), b.sourcePath().structId())
                                            == null)));
                    g.waitUntil(
                            "two lines left",
                            ctx -> ctx.exists("#es_st_bindings_1_source_struct")
                                    && !ctx.exists("#es_st_bindings_2_source_struct"));
                });
        s.group(
                "the Outliner: a compact tree; a search keeps matches, their subtrees and the states above; selection both ways; "
                        + "links outlined",
                g -> {
                    g.step("show the Outliner", ctx -> showTab(ctx, "#es_st_outliner"));
                    g.waitUntil(
                            "a row a state",
                            ctx -> List.of("Root", "Rated", "Ticking", "Quiet", "Polling", "Inner", "Deep").stream()
                                    .allMatch(name -> outlined(ctx, name)));
                    g.typeInto("#es_st_outliner_search", "pol");
                    g.waitUntil(
                                    "Polling with its subtree and Root; the rest gone",
                                    ctx -> outlined(ctx, "Polling")
                                            && outlined(ctx, "Inner")
                                            && outlined(ctx, "Deep")
                                            && outlined(ctx, "Root")
                                            && !outlined(ctx, "Quiet")
                                            && !outlined(ctx, "Rated"))
                            .screenshot("st_tabs_05_outliner_search");
                    // Unreal searches again on every change; 'İ' lower-cases to two characters, its row lit all the
                    // same
                    g.step("add İpol under Root while searching", ctx -> view(ctx)
                            .edit(
                                    "es.state_tree.editor.undo.add_state",
                                    () -> data(ctx).subTrees.getFirst().addChildState("İpol")));
                    g.waitUntil(
                            "searched again: İpol shown, its match lit",
                            ctx -> outlined(ctx, "İpol")
                                    && litPart(ctx.el("#es_st_outliner_name_" + state(ctx, "İpol").id)
                                                    .element())
                                            .equals("pol"));
                    g.step("rename Polling Xyz", ctx -> view(ctx)
                            .edit("es.state_tree.editor.undo.rename", () -> state(ctx, "Polling").name = "Xyz"));
                    g.waitUntil(
                            "Xyz no match: gone, with what was kept for being under it; İpol stays",
                            ctx -> !outlined(ctx, "Xyz") && !outlined(ctx, "Inner") && outlined(ctx, "İpol"));
                    g.step("Polling again", ctx -> view(ctx)
                            .edit("es.state_tree.editor.undo.rename", () -> state(ctx, "Xyz").name = "Polling"));
                    g.waitUntil("back", ctx -> outlined(ctx, "Polling") && outlined(ctx, "Deep"));
                    EsUiTest.clickPoint(g, "clear it", EsUiTest.at("#es_st_outliner_clear"));
                    g.waitUntil("all back", ctx -> outlined(ctx, "Quiet") && outlined(ctx, "Rated"));
                    EsUiTest.clickPoint(g, "Polling in the Outliner", ctx -> centerOf(outlineRow(ctx, "Polling")));
                    g.waitUntil("selected for States and Details too", ctx -> selected(ctx, "Polling"))
                            .waitUntil("Quiet outlined green: Polling goes to it", ctx -> outlineRow(ctx, "Quiet")
                                    .hasClass("es-st-linked-out"));
                    EsUiTest.clickPoint(g, "Quiet in States", ctx -> boxOf(ctx, "Quiet"));
                    g.waitUntil(
                                    "Polling outlined yellow: it goes to Quiet",
                                    ctx -> outlineRow(ctx, "Polling").hasClass("es-st-linking-in")
                                            && !outlineRow(ctx, "Quiet").hasClass("es-st-linked-out"))
                            .waitUntil("picked in the Outliner too", ctx -> treeSelection(ctx, "#es_st_outliner")
                                    .equals(List.of(state(ctx, "Quiet").id)));
                });
        s.group(
                "the Outliner's menu has no Rename; Duplicate from it, Delete by its key; Ctrl+A; Shift folds a subtree; folding "
                        + "kept and keeping the selection; a row dragged onto another",
                g -> {
                    EsUiTest.clickPoint(g, "Rated in the Outliner", ctx -> centerOf(outlineRow(ctx, "Rated")));
                    EsUiTest.rightClickPoint(
                            g, "the menu on Quiet, not picked", ctx -> centerOf(outlineRow(ctx, "Quiet")));
                    g.waitUntil(
                                    "Unreal's entries, no Rename, no Paste As Nodes",
                                    ctx -> menuSays(ctx)
                                                    .containsAll(List.of(
                                                            "Cut", "Copy", "Duplicate", "Delete", "State Enabled"))
                                            && !menuSays(ctx).contains("Rename")
                                            && !menuSays(ctx).contains("Paste As Nodes and Transitions"))
                            .check("the right click picked Quiet first", ctx -> selected(ctx, "Quiet"));
                    EsUiTest.clickMenuLeaf(g, "Duplicate", "Duplicate");
                    g.waitUntil("two Quiets", ctx -> named(ctx, "Quiet").size() == 2);
                    EsUiTest.clickPoint(
                            g,
                            "the copy in the Outliner",
                            ctx -> centerOf(ctx.el("#es_st_outliner_row_"
                                            + named(ctx, "Quiet").get(1).id)
                                    .element()));
                    g.key(GLFW.GLFW_KEY_DELETE);
                    g.waitUntil(
                            "Delete, while the Outliner has the keys, took it away",
                            ctx -> named(ctx, "Quiet").size() == 1);
                    g.key(GLFW.GLFW_KEY_A, GLFW.GLFW_MOD_CONTROL);
                    g.waitUntil("Ctrl+A: every row shown, top to bottom", ctx -> selectedIds(ctx)
                            .equals(treeOrder(ctx)));
                    EsUiTest.clickPoint(g, "Deep in the Outliner", ctx -> centerOf(outlineRow(ctx, "Deep")));
                    g.waitUntil("Deep picked", ctx -> selected(ctx, "Deep"));
                    EsUiTest.clickPoint(g, "fold Inner", ctx -> arrowOf(ctx, "Inner"));
                    g.waitUntil("Deep hidden", ctx -> !outlined(ctx, "Deep"))
                            .check(
                                    "and still selected (Unreal's views pass on no selection by code)",
                                    ctx -> selected(ctx, "Deep"));
                    g.keyDown(GLFW.GLFW_KEY_LEFT_SHIFT);
                    EsUiTest.clickPoint(g, "Shift on Polling's arrow", ctx -> arrowOf(ctx, "Polling"));
                    g.keyUp(GLFW.GLFW_KEY_LEFT_SHIFT);
                    g.waitUntil("Polling folded", ctx -> !outlined(ctx, "Inner"));
                    g.keyDown(GLFW.GLFW_KEY_LEFT_SHIFT);
                    EsUiTest.clickPoint(g, "Shift on it again", ctx -> arrowOf(ctx, "Polling"));
                    g.keyUp(GLFW.GLFW_KEY_LEFT_SHIFT);
                    g.waitUntil(
                            "open, and all under it: Deep shown",
                            ctx -> outlined(ctx, "Inner") && outlined(ctx, "Deep"));
                    EsUiTest.clickPoint(g, "fold Polling", ctx -> arrowOf(ctx, "Polling"));
                    g.waitUntil("folded", ctx -> !outlined(ctx, "Inner"));
                    g.typeInto("#es_st_outliner_search", "deep");
                    g.waitUntil(
                            "while searching all open: Deep under Polling",
                            ctx -> outlined(ctx, "Inner") && outlined(ctx, "Deep"));
                    EsUiTest.clickPoint(g, "clear it", EsUiTest.at("#es_st_outliner_clear"));
                    g.waitUntil(
                            "Polling folded again: a search does not touch what is remembered",
                            ctx -> outlined(ctx, "Quiet") && !outlined(ctx, "Inner"));
                    EsUiTest.clickPoint(g, "open Polling", ctx -> arrowOf(ctx, "Polling"));
                    g.waitUntil(
                            "Inner opens as it was left: Deep shown",
                            ctx -> outlined(ctx, "Inner") && outlined(ctx, "Deep"));
                    EsUiTest.clickPoint(g, "fold Polling", ctx -> arrowOf(ctx, "Polling"));
                    g.waitUntil("folded", ctx -> !outlined(ctx, "Inner"));
                    g.step("add a state: the Outliner made again", ctx -> view(ctx)
                            .edit(
                                    "es.state_tree.editor.undo.add_state",
                                    () -> data(ctx).subTrees.getFirst().addChildState("Extra")));
                    g.waitUntil(
                            "Extra shown, Polling still folded",
                            ctx -> outlined(ctx, "Extra") && !outlined(ctx, "Inner"));
                    EsUiTest.drag(
                            g,
                            "drag Extra onto Polling",
                            ctx -> centerOf(outlineRow(ctx, "Extra")),
                            ctx -> centerOf(outlineRow(ctx, "Polling")));
                    g.waitUntil(
                            "Extra Polling's first child",
                            ctx -> !state(ctx, "Polling").children.isEmpty()
                                    && state(ctx, "Polling")
                                            .children
                                            .getFirst()
                                            .name
                                            .equals("Extra"));
                    // Unreal's two views share the drag: a row of one dropped onto a row of the other
                    EsUiTest.drag(
                            g,
                            "drag Extra from the Outliner onto Quiet in States",
                            ctx -> centerOf(outlineRow(ctx, "Extra")),
                            ctx -> centerOf(ctx.el("#es_st_row_" + state(ctx, "Quiet").id)
                                    .element()
                                    .getParent()));
                    g.waitUntil(
                            "Extra Quiet's child", ctx -> state(ctx, "Extra").parent() == state(ctx, "Quiet"));
                    // the Outliner was made again under that drop: what it had picked up must not come back with
                    // another drag
                    EsUiTest.drag(
                            g,
                            "a task's chip let go over Ticking in the Outliner",
                            ctx -> centerOf(ctx.el(chip(ctx, "Quiet")).element()),
                            ctx -> centerOf(outlineRow(ctx, "Ticking")));
                    g.ticks(5)
                            .check(
                                    "nothing moved: Extra still Quiet's, Quiet's tasks as they were",
                                    ctx -> state(ctx, "Extra").parent() == state(ctx, "Quiet")
                                            && state(ctx, "Quiet").tasks.size() == 2
                                            && state(ctx, "Ticking").children.isEmpty());
                    EsUiTest.drag(
                            g,
                            "drag Rated from States onto Ticking in the Outliner",
                            ctx -> boxOf(ctx, "Rated"),
                            ctx -> centerOf(outlineRow(ctx, "Ticking")));
                    g.waitUntil(
                            "Rated Ticking's child", ctx -> state(ctx, "Rated").parent() == state(ctx, "Ticking"));
                });
        s.group("States: Ctrl+A picks every row shown; a fold keeps the states it hides selected", g -> {
            EsUiTest.clickPoint(g, "Quiet in States", ctx -> boxOf(ctx, "Quiet"));
            g.key(GLFW.GLFW_KEY_A, GLFW.GLFW_MOD_CONTROL);
            g.waitUntil(
                    "every row shown, top to bottom", ctx -> selectedIds(ctx).equals(treeOrder(ctx)));
            EsUiTest.clickPoint(g, "Deep in States", ctx -> boxOf(ctx, "Deep"));
            g.waitUntil("Deep picked", ctx -> selected(ctx, "Deep"));
            EsUiTest.clickPoint(g, "fold Inner in States", ctx -> statesArrowOf(ctx, "Inner"));
            g.waitUntil("Deep's row gone", ctx -> !ctx.exists("#es_st_row_" + state(ctx, "Deep").id))
                    .check("and Deep still selected", ctx -> selected(ctx, "Deep"));
            g.step("a state added elsewhere: the rows made again", ctx -> view(ctx)
                    .edit(
                            "es.state_tree.editor.undo.add_state",
                            () -> data(ctx).subTrees.getFirst().addChildState("Spare")));
            g.waitUntil("Spare's row", ctx -> ctx.exists("#es_st_row_" + state(ctx, "Spare").id))
                    .check(
                            "Inner still folded over the selected Deep: a rebuild puts the selection back, it opens nothing",
                            ctx -> !ctx.exists("#es_st_row_" + state(ctx, "Deep").id) && selected(ctx, "Deep"));
            EsUiTest.clickPoint(g, "open Inner in States", ctx -> statesArrowOf(ctx, "Inner"));
            g.waitUntil("back", ctx -> ctx.exists("#es_st_row_" + state(ctx, "Deep").id));
        });

        // ---- Find, Statistics ----
        s.group(
                "Find: Enter looks for the whole query, case not minded, in values and names; states nested, the query lit; "
                        + "a double-click goes there",
                g -> {
                    g.step("show the Find tab", ctx -> showTab(ctx, "#es_st_find"));
                    g.typeInto("#es_st_find_search", "quiet");
                    g.waitMs(400).check("nothing before Enter, however long", ctx -> findRows(ctx)
                            .isEmpty());
                    g.key(GLFW.GLFW_KEY_ENTER);
                    g.waitUntil(
                                    "the asset, Root, Quiet with its Name, Polling with its transition's target",
                                    ctx -> foundIs(
                                            ctx,
                                            "asset:" + NAME,
                                            "state:Root",
                                            "state:Quiet",
                                            "value:Name = Quiet",
                                            "state:Polling",
                                            "value:Transition To = Quiet"))
                            .check("nested: each a step further in, Polling beside Quiet", ctx -> {
                                List<UIElement> rows = findRows(ctx);
                                float[] x = new float[rows.size()];
                                for (int i = 0; i < x.length; i++) {
                                    x[i] = rows.get(i).getPositionX();
                                }
                                return x[0] < x[1] && x[1] < x[2] && x[2] < x[3] && x[4] == x[2] && x[5] == x[3];
                            })
                            .check(
                                    "the query lit as it is written there",
                                    ctx -> litPart(findRows(ctx).get(2)).equals("Quiet")
                                            && litPart(findRows(ctx).get(3)).equals("Quiet")
                                            && litPart(findRows(ctx).get(1)).isEmpty())
                            .screenshot("st_tabs_06_find");
                    EsUiTest.clickPoint(g, "select Quiet", ctx -> boxOf(ctx, "Quiet"));
                    EsUiTest.doubleClick(
                            g,
                            "double-click Polling's transition target",
                            ctx -> centerOf(findRows(ctx).get(5)));
                    g.waitUntil("Polling selected", ctx -> selected(ctx, "Polling"));
                    g.typeInto("#es_st_find_search", "DURATION");
                    g.key(GLFW.GLFW_KEY_ENTER);
                    g.waitUntil(
                            "by a name: the Delay's Duration under its node, under Ticking",
                            ctx -> foundIs(
                                    ctx,
                                    "asset:" + NAME,
                                    "state:Root",
                                    "state:Ticking",
                                    "node:Delay Task",
                                    "value:Duration = 1.0"));
                    EsUiTest.doubleClick(
                            g, "double-click it", ctx -> centerOf(findRows(ctx).get(4)));
                    g.waitUntil(
                            "Ticking selected, its Delay lit in Details",
                            ctx -> selected(ctx, "Ticking")
                                    && litIs(
                                            ctx,
                                            lineOf(
                                                    ctx,
                                                    "#es_st_node_"
                                                            + state(ctx, "Ticking")
                                                                    .tasks
                                                                    .getFirst()
                                                                    .id)));
                });
        s.group(
                "Find: a global node's value clears the selection and lights it in Asset Details; Select All and Copy, a tab a "
                        + "level; Enter on nothing clears",
                g -> {
                    g.step("Asset Details in front", ctx -> showTab(ctx, "#es_st_category_root_parameters"));
                    g.typeInto("#es_st_find_search", "announcer");
                    g.key(GLFW.GLFW_KEY_ENTER);
                    g.waitUntil(
                            "under the asset: the node, its Name",
                            ctx -> foundIs(ctx, "asset:" + NAME, "node:Announcer", "value:Name = Announcer"));
                    EsUiTest.doubleClick(
                            g,
                            "double-click its Name",
                            ctx -> centerOf(findRows(ctx).get(2)));
                    g.waitUntil(
                            "nothing selected, the task lit in Asset Details",
                            ctx -> document(ctx).selectedStates().isEmpty()
                                    && litIs(ctx, lineOf(ctx, "#es_st_node_" + ctx.get(GLOBAL))));
                    EsUiTest.clickPoint(
                            g, "pick the node", ctx -> centerOf(findRows(ctx).get(1)));
                    EsUiTest.rightClickPoint(
                            g,
                            "the menu on its Name, not picked",
                            ctx -> centerOf(findRows(ctx).get(2)));
                    g.waitUntil("Select All, Copy", ctx -> menuSays(ctx).equals(List.of("Select All", "Copy")));
                    EsUiTest.clickMenuLeaf(g, "Copy", "Copy");
                    g.waitUntil(
                            "the right click picked the Name alone: its line, two tabs in",
                            ctx -> clipboardLines(ctx).equals(List.of("\t\tName = Announcer")));
                    // the menu done, the keys back with the list
                    g.key(GLFW.GLFW_KEY_A, GLFW.GLFW_MOD_CONTROL);
                    g.waitUntil(
                            "Ctrl+A: all three",
                            ctx -> findTree(ctx).getSelected().size() == 3);
                    g.key(GLFW.GLFW_KEY_C, GLFW.GLFW_MOD_CONTROL);
                    g.waitUntil("Ctrl+C: the asset by its path, then each a tab further in", ctx -> clipboardLines(ctx)
                                    .equals(List.of(pathOf(ctx, PATH), "\tAnnouncer", "\t\tName = Announcer")))
                            .check(
                                    "the asset's line is its path as written",
                                    ctx -> clipboardLines(ctx).getFirst().startsWith("file(")
                                            && clipboardLines(ctx).getFirst().contains(NAME));
                    g.typeInto("#es_st_find_search", "display name");
                    g.key(GLFW.GLFW_KEY_ENTER);
                    g.waitUntil(
                            "Asset Details' theme colour by its name's label",
                            ctx -> foundIs(ctx, "asset:" + NAME, "value:Display Name = Default Color"));
                    g.typeInto("#es_st_find_search", "");
                    g.key(GLFW.GLFW_KEY_ENTER);
                    g.waitUntil("Enter on nothing: the results gone", ctx -> findRows(ctx)
                            .isEmpty());
                });
        s.group(
                "Find: the parameters, a condition's and a consideration's values; an Input row shows a type, not a value",
                g -> {
                    find(
                            g,
                            "patience",
                            "a state's parameter",
                            "asset:" + NAME,
                            "state:Root",
                            "state:Quiet",
                            "value:Patience = 3.0");
                    find(g, "wait", "the tree's parameter, under the asset", "asset:" + NAME, "value:Wait = 2.0");
                    find(
                            g,
                            "right",
                            "Polling's enter condition",
                            "asset:" + NAME,
                            "state:Root",
                            "state:Polling",
                            "node:*",
                            "value:Right = False");
                    find(g, "left", "its Input: not looked at");
                    find(
                            g,
                            "constant",
                            "Inner's consideration",
                            "asset:" + NAME,
                            "state:Root",
                            "state:Polling",
                            "state:Inner",
                            "node:*",
                            "value:Constant = 0.0");
                });
        s.group(
                "Statistics: the last compile's lines, a count each; a new compile, new lines; none after a failed one; "
                        + "selected and copied, never changed",
                g -> {
                    g.step("show the Statistics tab", ctx -> showTab(ctx, "#es_st_statistics"));
                    g.waitUntil(
                                    "the opening compile's: Root its parameters and Polling's 4",
                                    ctx -> statisticsSay(
                                            ctx,
                                            "State Tree Max: 7 nodes",
                                            "Evaluators: 0 nodes",
                                            "GlobalTask: 1 nodes",
                                            "Shared Data: 0 nodes",
                                            "State Root: 5 nodes"))
                            .screenshot("st_tabs_07_statistics");
                    g.step("a task for Deep", ctx -> view(ctx)
                            .edit("es.state_tree.editor.undo.add_node", () -> state(ctx, "Deep")
                                    .addTask(new StateTreeDebugTextTask())));
                    g.ticks(3)
                            .check(
                                    "still the last compile's: the tree as it is now would say 8 and 6",
                                    ctx -> statisticsSay(
                                            ctx,
                                            "State Tree Max: 7 nodes",
                                            "Evaluators: 0 nodes",
                                            "GlobalTask: 1 nodes",
                                            "Shared Data: 0 nodes",
                                            "State Root: 5 nodes"));
                    EsUiTest.clickPoint(g, "Compile", EsUiTest.at("#es_state_tree_compile"));
                    g.waitUntil(
                            "compiled: Polling 1 + 1 + Inner's 3",
                            ctx -> statisticsSay(
                                    ctx,
                                    "State Tree Max: 8 nodes",
                                    "Evaluators: 0 nodes",
                                    "GlobalTask: 1 nodes",
                                    "Shared Data: 0 nodes",
                                    "State Root: 6 nodes"));
                    g.step(
                            "something else on the clipboard",
                            ctx -> ctx.mc().keyboardHandler.setClipboard("elsewhere"));
                    EsUiTest.clickPoint(g, "into the text", EsUiTest.at("#es_st_statistics_text"));
                    // all of it picked before each: any of them let through would change it (a cut takes the picked
                    // text away)
                    readOnly(g, "typing", b -> b.type("x"));
                    readOnly(g, "Backspace", b -> b.key(GLFW.GLFW_KEY_BACKSPACE));
                    readOnly(g, "Enter", b -> b.key(GLFW.GLFW_KEY_ENTER));
                    readOnly(g, "Delete", b -> b.key(GLFW.GLFW_KEY_DELETE));
                    readOnly(g, "Ctrl+X", b -> b.key(GLFW.GLFW_KEY_X, GLFW.GLFW_MOD_CONTROL));
                    readOnly(g, "Ctrl+V", b -> b.key(GLFW.GLFW_KEY_V, GLFW.GLFW_MOD_CONTROL));
                    g.key(GLFW.GLFW_KEY_A, GLFW.GLFW_MOD_CONTROL).key(GLFW.GLFW_KEY_C, GLFW.GLFW_MOD_CONTROL);
                    g.waitUntil("Ctrl+A, Ctrl+C: all of it copied", ctx -> clipboardLines(ctx)
                            .equals(List.of(
                                    "State Tree Max: 8 nodes",
                                    "Evaluators: 0 nodes",
                                    "GlobalTask: 1 nodes",
                                    "Shared Data: 0 nodes",
                                    "State Root: 6 nodes")));
                    g.step("Extra a Linked state linking nowhere", ctx -> view(ctx)
                            .edit(
                                    "es.state_tree.editor.undo.set_property",
                                    () -> state(ctx, "Extra").type = StateType.LINKED));
                    EsUiTest.clickPoint(g, "Compile", EsUiTest.at("#es_state_tree_compile"));
                    g.waitUntil(
                            "a failed compile: nothing", ctx -> document(ctx).compiled() == null && statisticsSay(ctx));
                    g.step("Extra a state again", ctx -> view(ctx)
                            .edit(
                                    "es.state_tree.editor.undo.set_property",
                                    () -> state(ctx, "Extra").type = StateType.STATE));
                    EsUiTest.clickPoint(g, "Compile", EsUiTest.at("#es_state_tree_compile"));
                    g.waitUntil(
                            "the lines back",
                            ctx -> statisticsSay(
                                    ctx,
                                    "State Tree Max: 8 nodes",
                                    "Evaluators: 0 nodes",
                                    "GlobalTask: 1 nodes",
                                    "Shared Data: 0 nodes",
                                    "State Root: 6 nodes"));
                });

        // ---- drag order, drags between editors, the Outliner's folds kept (doc 52 §3.9.4) ----
        s.group(
                "several states dragged land in the order they were picked (Unreal moves its selection in order)",
                g -> {
                    EsUiTest.clickPoint(g, "Quiet in States", ctx -> boxOf(ctx, "Quiet"));
                    g.keyDown(GLFW.GLFW_KEY_LEFT_CONTROL);
                    EsUiTest.clickPoint(g, "then Polling", ctx -> boxOf(ctx, "Polling"));
                    EsUiTest.clickPoint(g, "then Ticking", ctx -> boxOf(ctx, "Ticking"));
                    g.keyUp(GLFW.GLFW_KEY_LEFT_CONTROL);
                    g.waitUntil("the three, in that order", ctx -> selectedIds(ctx)
                            .equals(List.of(
                                    state(ctx, "Quiet").id, state(ctx, "Polling").id, state(ctx, "Ticking").id)));
                    EsUiTest.drag(g, "drag them onto İpol", ctx -> boxOf(ctx, "Ticking"), ctx -> boxOf(ctx, "İpol"));
                    g.waitUntil(
                            "İpol's children: Quiet, Polling, Ticking — not the tree's order",
                            ctx -> state(ctx, "İpol").children.stream()
                                    .map(child -> child.name)
                                    .toList()
                                    .equals(List.of("Quiet", "Polling", "Ticking")));
                });
        s.group(
                "a drag of states stays in its document: a row of another tree's editor, side by side, is not taken",
                g -> {
                    g.step("a second tree, opened", ctx -> {
                        StateTreeEditorData other = StateTreeCodec.read(StateTreeDocument.newPayload());
                        ctx.put(OTHER, other.subTrees.getFirst().addChildState("Alpha").id);
                        other.subTrees.getFirst().addChildState("Beta");
                        ctx.put(
                                OTHER_PATH,
                                EsUiTest.addAndOpen(
                                        ctx, StateTreeResource.INSTANCE, NAME + "Other", StateTreeCodec.write(other)));
                    });
                    g.waitUntil("open", ctx -> otherView(ctx) != null && ctx.exists("#es_st_row_" + ctx.get(OTHER)));
                    g.step("side by side: the second to the right", ctx -> {
                        View second = otherView(ctx);
                        ViewContainer container = second.getViewContainer();
                        ctx.require(
                                "the editors share a stack",
                                container != null && container.getParent() instanceof SplittableWindow);
                        SplittableWindow window = (SplittableWindow) container.getParent();
                        container.removeView(second);
                        ViewContainer right =
                                window.splitNew(YogaEdge.RIGHT).getSecond().getViewContainer();
                        ctx.require("a stack on the right", right != null);
                        right.addView(second);
                        if (view(ctx).getViewContainer() != null) {
                            view(ctx).getViewContainer().selectView(view(ctx));
                        }
                    });
                    g.waitUntil(
                            "both shown",
                            ctx -> ctx.el("#es_st_row_" + ctx.get(OTHER))
                                            .element()
                                            .isDisplayed()
                                    && ctx.el("#es_st_row_" + state(ctx, "Quiet").id)
                                            .element()
                                            .isDisplayed());
                    EsUiTest.drag(
                            g,
                            "Alpha from the second's States onto Quiet in the first's",
                            ctx -> centerOf(
                                    ctx.el("#es_st_row_" + ctx.get(OTHER)).element()),
                            ctx -> boxOf(ctx, "Quiet"));
                    g.ticks(5)
                            .check("neither changed: Alpha the second's still, Quiet's children as they were", ctx -> {
                                StateTreeEditorData other = ((StateTreeEditorView) otherView(ctx))
                                        .document()
                                        .data();
                                return other.findState(ctx.get(OTHER)) != null
                                        && other.subTrees.getFirst().children.stream()
                                                .anyMatch(child -> child.id.equals(ctx.get(OTHER)))
                                        && state(ctx, "Quiet").children.stream()
                                                .map(child -> child.name)
                                                .toList()
                                                .equals(List.of("Extra"));
                            });
                    g.step("the second closed", ctx -> {
                        View second = otherView(ctx);
                        if (second != null && second.getViewContainer() != null) {
                            second.getViewContainer().removeView(second);
                        }
                    });
                });
        s.group("the Outliner's folding is kept for the asset: closed and opened again, Polling is still folded", g -> {
            g.step("show the Outliner", ctx -> showTab(ctx, "#es_st_outliner"));
            g.waitUntil("Polling open (opened to show what was dropped into it)", ctx -> outlined(ctx, "Inner"));
            EsUiTest.clickPoint(g, "fold Polling", ctx -> arrowOf(ctx, "Polling"));
            g.waitUntil("folded", ctx -> !outlined(ctx, "Inner"));
            g.step("close the editor", ctx -> ctx.mc().setScreen(null));
            EsUiTest.openEditorWithProject(g);
            g.step(
                    "open the tree again",
                    ctx -> EsUiTest.openByRef(ctx, StateTreeResource.INSTANCE, pathOf(ctx, PATH)));
            g.waitUntil("open", ctx -> view(ctx) != null && ctx.exists("#es_st_row_" + state(ctx, "Polling").id));
            g.step("show the Outliner", ctx -> showTab(ctx, "#es_st_outliner"));
            g.waitUntil(
                    "Polling folded, as it was left; Quiet shown",
                    ctx -> outlined(ctx, "Polling") && outlined(ctx, "Quiet") && !outlined(ctx, "Inner"));
        });

        // ---- Details' folds, Add State, the target picker, the owner class, a drag between copies (doc 52 §3.11) ----
        s.group(
                "Details keeps each task's fold: one folded stays so as the panel is made again, the others open",
                g -> {
                    g.step("Ticking given a second task, then picked", ctx -> view(ctx)
                            .edit("es.state_tree.editor.undo.add_node", () -> state(ctx, "Ticking")
                                    .addTask(new StateTreeDebugTextTask())));
                    EsUiTest.clickPoint(g, "Ticking in States", ctx -> boxOf(ctx, "Ticking"));
                    g.waitUntil("both its tasks in Details", ctx -> state(ctx, "Ticking").tasks.stream()
                            .allMatch(task -> ctx.exists("#es_st_node_" + task.id)));
                    g.step("fold its first task", ctx -> nodeGroup(ctx, 0).setCollapse(true));
                    g.step("a third task: Details made again", ctx -> view(ctx)
                            .edit("es.state_tree.editor.undo.add_node", () -> state(ctx, "Ticking")
                                    .addTask(new StateTreeDelayTask())));
                    g.waitUntil(
                            "the first still folded, the second and the new one open",
                            ctx -> ctx.exists("#es_st_node_"
                                            + state(ctx, "Ticking").tasks.get(2).id)
                                    && nodeGroup(ctx, 0).isCollapse()
                                    && !nodeGroup(ctx, 1).isCollapse()
                                    && !nodeGroup(ctx, 2).isCollapse());
                });
        s.group("+ Add State beside a selected state its parent folds over: the new one shown, its name open", g -> {
            // picked from elsewhere (the Outliner, Find): the rows above it opened to show it
            g.step("Deep picked", ctx -> document(ctx).select(List.of(state(ctx, "Deep").id)));
            g.waitUntil(
                    "Deep's row shown, picked",
                    ctx -> ctx.exists("#es_st_row_" + state(ctx, "Deep").id) && selected(ctx, "Deep"));
            EsUiTest.clickPoint(g, "fold Inner in States", ctx -> statesArrowOf(ctx, "Inner"));
            g.waitUntil(
                    "Deep's row gone, Deep still picked",
                    ctx -> !ctx.exists("#es_st_row_" + state(ctx, "Deep").id) && selected(ctx, "Deep"));
            g.click("#es_st_add_state");
            g.waitUntil("a nameless state beside Deep, its row shown and its name open", ctx -> {
                List<StateTreeEditorState> picked = document(ctx).selectedStates();
                return picked.size() == 1
                        && picked.getFirst().name.isEmpty()
                        && picked.getFirst().parent() == state(ctx, "Inner")
                        && ctx.exists("#es_st_row_" + picked.getFirst().id)
                        && ctx.exists("#es_st_rename");
            });
            g.type("Beside").key(GLFW.GLFW_KEY_ENTER);
            g.waitUntil("named Beside", ctx -> named(ctx, "Beside").size() == 1);
        });
        s.group(
                "the target picker opens on the current target; a search keeps the tree — a match with all above it",
                g -> {
                    EsUiTest.clickPoint(g, "Polling in States", ctx -> boxOf(ctx, "Polling"));
                    g.waitUntil("its transition in Details", ctx -> ctx.exists("#es_st_link_transition_to"));
                    EsUiTest.clickPoint(g, "open the target picker", EsUiTest.at("#es_st_link_transition_to"));
                    g.waitUntil("Quiet, its target, picked as it opens", ctx -> {
                        String row = "#es_st_pick_state_" + state(ctx, "Quiet").id;
                        return ctx.exists(row)
                                && pickedIn(ctx.el(row).element()).equals(List.of("Quiet"));
                    });
                    g.typeInto("#es_st_state_search", "zzz deep");
                    g.waitUntil(
                            "Deep found by one of the words, Inner and Polling above it",
                            ctx -> ctx.exists("#es_st_found_state_" + state(ctx, "Deep").id)
                                    && ctx.exists("#es_st_found_state_" + state(ctx, "Inner").id)
                                    && ctx.exists("#es_st_found_state_" + state(ctx, "Polling").id)
                                    && !ctx.exists("#es_st_found_state_" + state(ctx, "Quiet").id));
                    g.step("the picker closed, nothing picked", ctx -> {
                        for (UIElement at = ctx.el("#es_st_state_search").element(); at != null; at = at.getParent()) {
                            if (at instanceof ItemLibraryPanel<?> picker) {
                                picker.hide();
                                return;
                            }
                        }
                        ctx.require("the search is in a picker", false);
                    });
                    g.waitUntil(
                            "the picker gone, the target as it was",
                            ctx -> !ctx.exists("#es_st_state_search")
                                    && state(ctx, "Polling")
                                            .transitions
                                            .getFirst()
                                            .state
                                            .id
                                            .equals(state(ctx, "Quiet").id));
                });
        s.group("Asset Details follows the schema's owner class: its context row says the new class", g -> {
            g.step("show Asset Details", ctx -> showTab(ctx, "#es_st_category_root_parameters"));
            g.waitUntil("its owner's context row", ctx -> ctx.exists("#es_st_context_type_" + ownerContext(ctx)));
            g.step("the owner class set to Zombie", ctx -> view(ctx)
                    .edit(
                            "es.state_tree.editor.undo.set_property",
                            () -> ((StateTreeComponentSchema) data(ctx).schema).ownerClass = Zombie.class.getName()));
            g.waitUntil(
                    "the row says Zombie",
                    ctx -> ctx.exists("#es_st_context_type_" + ownerContext(ctx))
                            && "Zombie"
                                    .equals(textOf(ctx.el("#es_st_context_type_" + ownerContext(ctx))
                                            .element())));
        });
        s.group(
                "a task's chip dragged onto a row of another editor — a copy of this tree, its ids the same — is not taken",
                g -> {
                    g.step(
                            "a copy of the tree, opened",
                            ctx -> ctx.put(
                                    COPY_PATH,
                                    EsUiTest.addAndOpen(
                                            ctx,
                                            StateTreeResource.INSTANCE,
                                            NAME + "Copy",
                                            StateTreeCodec.write(data(ctx)))));
                    g.waitUntil("open", ctx -> copyView(ctx) != null);
                    g.step("side by side: the copy to the right", ctx -> {
                        View copy = copyView(ctx);
                        ViewContainer container = copy.getViewContainer();
                        ctx.require(
                                "the editors share a stack",
                                container != null && container.getParent() instanceof SplittableWindow);
                        SplittableWindow window = (SplittableWindow) container.getParent();
                        container.removeView(copy);
                        ViewContainer right =
                                window.splitNew(YogaEdge.RIGHT).getSecond().getViewContainer();
                        ctx.require("a stack on the right", right != null);
                        right.addView(copy);
                        if (view(ctx).getViewContainer() != null) {
                            view(ctx).getViewContainer().selectView(view(ctx));
                        }
                    });
                    g.waitUntil("Quiet's chip in this one, Rated's row in the copy, both shown", ctx -> {
                        UIElement chip = inEditor(
                                ctx,
                                view(ctx),
                                "es_st_chip_" + state(ctx, "Quiet").tasks.getFirst().id);
                        UIElement row = inEditor(ctx, copyView(ctx), "es_st_row_" + state(ctx, "Rated").id);
                        return chip != null && chip.isDisplayed() && row != null && row.isDisplayed();
                    });
                    EsUiTest.drag(
                            g,
                            "Quiet's task from this editor onto Rated in the copy",
                            ctx -> centerOf(inEditor(
                                    ctx,
                                    view(ctx),
                                    "es_st_chip_" + state(ctx, "Quiet").tasks.getFirst().id)),
                            ctx -> centerOf(inEditor(ctx, copyView(ctx), "es_st_row_" + state(ctx, "Rated").id)));
                    g.ticks(5)
                            .check(
                                    "neither tree changed: Quiet keeps its task in both, Rated has only its own",
                                    ctx -> {
                                        StateTreeEditorData copy =
                                                copyView(ctx).document().data();
                                        UUID task = state(ctx, "Quiet").tasks.getFirst().id;
                                        return ids(state(ctx, "Quiet").tasks).contains(task)
                                                && ids(stateIn(copy, "Quiet").tasks)
                                                        .contains(task)
                                                && ids(stateIn(copy, "Rated").tasks)
                                                        .equals(ids(state(ctx, "Rated").tasks));
                                    });
                    g.step("the copy closed", ctx -> {
                        View copy = copyView(ctx);
                        if (copy != null && copy.getViewContainer() != null) {
                            copy.getViewContainer().removeView(copy);
                        }
                    });
                });

        s.teardown("put the preferences back", ctx -> {
            CompoundTag saved = ctx.get(PREFS);
            if (saved != null) {
                EditorPrefs.restore(saved);
            }
            StateTreeEditorSettings.setDisplayIds(false);
        });
        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("take the scenario's trees back out", ctx -> {
            var provider = EsUiTest.fileProvider(StateTreeResource.INSTANCE);
            if (provider != null) {
                for (String key : List.of(PATH, OTHER_PATH, COPY_PATH)) {
                    if (ctx.get(key) != null) {
                        provider.removeResource(ctx.get(key));
                    }
                }
            }
        });
    }

    /** Enter on {@code query} in Find: exactly {@code expected} found ({@link #foundIs}) — nothing, for none. */
    private static void find(ScenarioBuilder g, String query, String what, String... expected) {
        g.typeInto("#es_st_find_search", query);
        g.key(GLFW.GLFW_KEY_ENTER);
        if (expected.length == 0) {
            g.ticks(3).check(query + ": " + what, ctx -> findRows(ctx).isEmpty());
        } else {
            g.waitUntil(query + ": " + what, ctx -> foundIs(ctx, expected));
        }
    }

    /** The Statistics text all picked, then {@code edit}: still as it was. */
    private static void readOnly(ScenarioBuilder g, String edit, Consumer<ScenarioBuilder> keys) {
        g.key(GLFW.GLFW_KEY_A, GLFW.GLFW_MOD_CONTROL);
        keys.accept(g);
        g.ticks(2)
                .check(
                        edit + " changed nothing",
                        ctx -> statisticsSay(
                                ctx,
                                "State Tree Max: 8 nodes",
                                "Evaluators: 0 nodes",
                                "GlobalTask: 1 nodes",
                                "Shared Data: 0 nodes",
                                "State Root: 6 nodes"));
    }

    /** The toolbar's ▾ ▸ Developer ▸ Display Nodes IDs. */
    private static void openDisplayIds(ScenarioBuilder g) {
        EsUiTest.clickPoint(g, "the compile options", EsUiTest.at("#es_state_tree_compile_options"));
        g.waitUntil(
                "its menu",
                ctx -> !ctx.query().select(".__menu_branch-node__").list().isEmpty());
        EsUiTest.hoverMenuBranch(g, "Developer", "Developer");
        g.waitUntil("Display Nodes IDs offered", ctx -> menuSays(ctx).contains("Display Nodes IDs"));
        EsUiTest.clickMenuLeaf(g, "Display Nodes IDs", "Display Nodes IDs");
        g.waitUntil("the menus gone", ctx -> ctx.query().type(Menu.class).list().isEmpty());
    }

    // ---- reading ----

    /** The scenario's tree's editor. */
    @Nullable
    private static StateTreeEditorView view(TestContext ctx) {
        return editorOf(ctx, ctx.get(PATH));
    }

    /** The second tree's editor. */
    @Nullable
    private static StateTreeEditorView otherView(TestContext ctx) {
        return editorOf(ctx, ctx.get(OTHER_PATH));
    }

    /** The copy's editor. */
    @Nullable
    private static StateTreeEditorView copyView(TestContext ctx) {
        return editorOf(ctx, ctx.get(COPY_PATH));
    }

    /** The element called {@code id} in {@code editor} — two editors of copies of one tree have the same ids. */
    @Nullable
    private static UIElement inEditor(TestContext ctx, @Nullable UIElement editor, String id) {
        if (editor == null) {
            return null;
        }
        for (UIElement element : EsUiTest.descendantsWithIdPrefix(editor, id)) {
            if (id.equals(element.getId())) {
                return element;
            }
        }
        return null;
    }

    /** Ticking's task {@code index}: its group in Details. */
    private static ConfiguratorGroup nodeGroup(TestContext ctx, int index) {
        return (ConfiguratorGroup)
                ctx.el("#es_st_node_" + state(ctx, "Ticking").tasks.get(index).id)
                        .element();
    }

    /** What the tree a picker row is in has picked: each one's name. */
    private static List<String> pickedIn(UIElement row) {
        UIElement at = row;
        while (at != null && !(at instanceof TreeList<?>)) {
            at = at.getParent();
        }
        List<String> out = new ArrayList<>();
        if (at instanceof TreeList<?> tree) {
            for (Object node : tree.getSelected()) {
                if (((ITreeNode<?, ?>) node).getKey() instanceof ILibraryItem item) {
                    out.add(item.getDisplayName().getString());
                }
            }
        }
        return out;
    }

    /** The name of the schema's context entry for the owner — the first. */
    private static String ownerContext(TestContext ctx) {
        return data(ctx).schema.contextData().getFirst().name();
    }

    private static String textOf(UIElement element) {
        return element instanceof Label label ? label.getText().getString() : "";
    }

    private static List<UUID> ids(List<StateTreeEditorNode<?>> nodes) {
        return nodes.stream().map(node -> node.id).toList();
    }

    private static StateTreeEditorState stateIn(StateTreeEditorData data, String name) {
        StateTreeEditorState[] found = new StateTreeEditorState[1];
        data.forEachState(state -> {
            if (found[0] == null && state.name.equals(name)) {
                found[0] = state;
            }
        });
        return found[0];
    }

    @Nullable
    private static StateTreeEditorView editorOf(TestContext ctx, @Nullable IResourcePath path) {
        if (path == null) {
            return null;
        }
        for (var open : EsUiTest.editor(ctx).rootWindow.getAllViews()) {
            if (open instanceof StateTreeEditorView tree
                    && tree.assetPath() != null
                    && tree.assetPath().getPathWithType().equals(path.getPathWithType())) {
                return tree;
            }
        }
        return null;
    }

    /** An asset's path as written — what {@code IResourcePath.parse} reads back (a path object has no words of its own). */
    private static String pathOf(TestContext ctx, String key) {
        IResourcePath path = ctx.get(key);
        return path.getPathWithType();
    }

    private static StateTreeDocument document(TestContext ctx) {
        return view(ctx).document();
    }

    private static StateTreeEditorData data(TestContext ctx) {
        return document(ctx).data();
    }

    private static StateTreeEditorState state(TestContext ctx, String name) {
        StateTreeEditorState[] found = new StateTreeEditorState[1];
        data(ctx).forEachState(state -> {
            if (found[0] == null && state.name.equals(name)) {
                found[0] = state;
            }
        });
        ctx.require("a state named " + name, found[0] != null);
        return found[0];
    }

    /** The middle of a state's box — not its row's, where a chip may be. */
    private static float[] boxOf(TestContext ctx, String name) {
        UIElement box = ctx.el("#es_st_row_" + state(ctx, name).id)
                .element()
                .getChildren()
                .getFirst()
                .getChildren()
                .getFirst();
        return new float[] {box.getPositionX() + box.getSizeWidth() / 2f, box.getPositionY() + box.getSizeHeight() / 2f
        };
    }

    private static String rowTick(TestContext ctx, String name) {
        return "#es_st_row_tick_" + state(ctx, name).id;
    }

    /** The tick mark on the header of the state's first task. */
    private static String nodeTick(TestContext ctx, String name) {
        return "#es_st_node_tick_" + state(ctx, name).tasks.getFirst().id;
    }

    /** The tick mark on the header of the ticking task given to Quiet. */
    private static String tickerTick(TestContext ctx) {
        return "#es_st_node_tick_" + ctx.get(TICKER);
    }

    /** The chip of the state's first task. */
    private static String chip(TestContext ctx, String name) {
        return "#es_st_chip_" + state(ctx, name).tasks.getFirst().id;
    }

    private static boolean countSays(TestContext ctx, String idPart, String text) {
        return ctx.exists("#es_st_count_" + idPart)
                && ctx.el("#es_st_count_" + idPart).element().isDisplayed()
                && EsUiTest.textOf(ctx.el("#es_st_count_" + idPart).element()).equals(text);
    }

    private static List<String> menuSays(TestContext ctx) {
        List<String> said = new ArrayList<>();
        for (var ref : ctx.query().select(".__menu_leaf-node__").list()) {
            said.add(EsUiTest.textOf(ref.element()));
        }
        return said;
    }

    private static String idText(UUID id) {
        return id.toString().replace("-", "").toUpperCase(Locale.ROOT);
    }

    /** The tab holding {@code selector}'s element brought to the front of its stack, as a click on the tab does. */
    private static void showTab(TestContext ctx, String selector) {
        for (UIElement at = ctx.el(selector).element(); at != null; at = at.getParent()) {
            if (at instanceof View tab && tab.getViewContainer() != null) {
                tab.getViewContainer().selectView(tab);
                return;
            }
        }
        ctx.require("a tab holds " + selector, false);
    }

    /** Whether the Bindings tab's cell {@code part} ({@code 0_source_struct}…) says {@code text}. */
    private static boolean cellSays(TestContext ctx, String part, String text) {
        String id = "#es_st_bindings_" + part + "_text";
        return ctx.exists(id) && EsUiTest.textOf(ctx.el(id).element()).equals(text);
    }

    private static boolean selected(TestContext ctx, String name) {
        List<StateTreeEditorState> selection = document(ctx).selectedStates();
        return selection.size() == 1 && selection.getFirst().name.equals(name);
    }

    /** Whether {@code line} is the one lit by a focus (the 1 s highlight). */
    private static boolean litIs(TestContext ctx, @Nullable UIElement line) {
        return line != null && line.hasClass("es-st-lit");
    }

    /** The line of the Delay's Duration row in Details: the one its binding button sits on. */
    @Nullable
    private static UIElement durationRowLine(TestContext ctx) {
        String id = "#es_st_bind_" + state(ctx, "Ticking").tasks.getFirst().id + "_duration";
        return ctx.exists(id) ? ctx.el(id).element().getParent() : null;
    }

    private static boolean outlined(TestContext ctx, String name) {
        StateTreeEditorState state =
                named(ctx, name).isEmpty() ? null : named(ctx, name).getFirst();
        return state != null && ctx.exists("#es_st_outliner_row_" + state.id);
    }

    private static UIElement outlineRow(TestContext ctx, String name) {
        return ctx.el("#es_st_outliner_row_" + state(ctx, name).id).element();
    }

    /** The fold arrow of a state's Outliner row: the first thing on its line. */
    private static float[] arrowOf(TestContext ctx, String name) {
        return centerOf(outlineRow(ctx, name).getParent().getChildren().getFirst());
    }

    /** The fold arrow of a state's row in States: the first thing on its line. */
    private static float[] statesArrowOf(TestContext ctx, String name) {
        return centerOf(ctx.el("#es_st_row_" + state(ctx, name).id)
                .element()
                .getParent()
                .getChildren()
                .getFirst());
    }

    private static List<UUID> selectedIds(TestContext ctx) {
        return document(ctx).selectedStates().stream().map(state -> state.id).toList();
    }

    /** Every state, top to bottom as a tree shows them with all its rows open. */
    private static List<UUID> treeOrder(TestContext ctx) {
        List<UUID> out = new ArrayList<>();
        data(ctx).forEachState(state -> out.add(state.id));
        return out;
    }

    /** The states a panel's tree has picked, in its order. */
    private static List<UUID> treeSelection(TestContext ctx, String panel) {
        TreeList<?> tree = treeIn(ctx.el(panel).element());
        ctx.require(panel + " has a tree", tree != null);
        List<UUID> out = new ArrayList<>();
        for (Object node : tree.getSelected()) {
            out.add((UUID) ((ITreeNode<?, ?>) node).getKey());
        }
        return out;
    }

    private static List<StateTreeEditorState> named(TestContext ctx, String name) {
        List<StateTreeEditorState> out = new ArrayList<>();
        data(ctx).forEachState(state -> {
            if (state.name.equals(name)) {
                out.add(state);
            }
        });
        return out;
    }

    private static float[] centerOf(UIElement element) {
        return new float[] {
            element.getPositionX() + element.getSizeWidth() / 2f, element.getPositionY() + element.getSizeHeight() / 2f
        };
    }

    /** The highlight line of a Details row: a configurator's line, else the element. */
    @Nullable
    private static UIElement lineOf(TestContext ctx, String selector) {
        if (!ctx.exists(selector)) {
            return null;
        }
        UIElement element = ctx.el(selector).element();
        return element instanceof Configurator row ? row.lineContainer : element;
    }

    /** Find's result lines, top to bottom. */
    private static List<UIElement> findRows(TestContext ctx) {
        List<UIElement> rows = new ArrayList<>();
        for (UIElement row :
                EsUiTest.descendantsWithIdPrefix(ctx.el("#es_st_find").element(), "es_st_find_")) {
            if (row.hasClass("es-st-find-row")) {
                rows.add(row);
            }
        }
        return rows;
    }

    /**
     * Whether Find shows exactly {@code expected}, each {@code kind:text} — the asset's line holding its name, a state's or a
     * node's ending in its name (after its icon; {@code *} for any), a value's saying it.
     */
    private static boolean foundIs(TestContext ctx, String... expected) {
        List<UIElement> rows = findRows(ctx);
        if (rows.size() != expected.length) {
            return false;
        }
        for (int i = 0; i < expected.length; i++) {
            String kind = expected[i].substring(0, expected[i].indexOf(':'));
            String text = expected[i].substring(kind.length() + 1);
            String says = EsUiTest.textOf(rows.get(i));
            boolean ok =
                    switch (kind) {
                        case "asset" -> says.contains(text);
                        case "value" -> says.equals(text);
                        default -> text.equals("*") || says.equals(text) || says.endsWith(" " + text);
                    };
            if (!rows.get(i).getId().startsWith("es_st_find_" + kind + "_") || !ok) {
                return false;
            }
        }
        return true;
    }

    /** The part of a line written lit (yellow, underlined). */
    private static String litPart(UIElement line) {
        StringBuilder out = new StringBuilder();
        if (line instanceof TextElement text) {
            for (Component part : text.getText().toFlatList()) {
                if (part.getStyle().isUnderlined()) {
                    out.append(part.getString());
                }
            }
        }
        return out.toString();
    }

    private static TreeList<?> findTree(TestContext ctx) {
        TreeList<?> found = treeIn(ctx.el("#es_st_find").element());
        ctx.require("Find has its tree", found != null);
        return found;
    }

    @Nullable
    private static TreeList<?> treeIn(UIElement element) {
        if (element instanceof TreeList<?> tree) {
            return tree;
        }
        for (UIElement child : element.getChildren()) {
            TreeList<?> found = treeIn(child);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static List<String> clipboardLines(TestContext ctx) {
        return List.of(ctx.mc().keyboardHandler.getClipboard().split("\\R"));
    }

    private static List<String> statisticsShown(TestContext ctx) {
        return List.of(((TextArea) ctx.el("#es_st_statistics_text").element()).getValue());
    }

    /** Whether the Statistics text is {@code lines} — none: empty. */
    private static boolean statisticsSay(TestContext ctx, String... lines) {
        return statisticsShown(ctx).equals(lines.length == 0 ? List.of("") : List.of(lines));
    }
}
