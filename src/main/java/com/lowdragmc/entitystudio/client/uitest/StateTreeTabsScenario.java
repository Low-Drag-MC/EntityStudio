package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.statetree.PropertyBindingPath;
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
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeDebugTextTask;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Menu;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextArea;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * <b>The State Tree editor's other tabs and its view options</b> (doc 52 §3.9, S1c-4) — Unreal's {@code ue-editor-tabs.md}:
 * <ul>
 *     <li>S1c-4a: a state's tick mark from the compile, a task header's; the view options (Display Node hides lines and
 *     the marks, Display Count the "(N)", the heights size the rows); Display Nodes IDs from the toolbar's Developer menu.</li>
 *     <li>S1c-4b: the Bindings tab and a click bringing a binding into view; the Outliner — search, selection both ways,
 *     links, its menu and keys, folding, drags within it and to and from States.</li>
 *     <li>S1c-4c: Find — Enter, the results nested and lit, a double-click going there (a state's node in Details, a global
 *     one in Asset Details), Select All and Copy; Statistics — the last compile's lines, none after a failed one, read only.</li>
 * </ul>
 * The tree: Root ▸ Rated ⟨a custom tick rate; Debug Text⟩, Ticking ⟨Delay⟩, Quiet ⟨Debug Text⟩, Polling ⟨Debug Text; On Tick →
 * Quiet⟩ ▸ Inner ▸ Deep; a global Debug Text named Announcer. The editor's preferences are put back afterwards.
 */
@LDLRegisterClient(name = "es_state_tree_tabs", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class StateTreeTabsScenario implements UIScenario {

    private static final String NAME = "ScenarioStateTreeTabs";
    private static final String PATH = "es.st_tabs.path";
    private static final String PREFS = "es.st_tabs.prefs";
    private static final String TICKER = "es.st_tabs.ticker";
    private static final String GLOBAL = "es.st_tabs.global";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "state_tree").guiScale(2).scenarioTimeoutMs(150_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.step("remember the editor's preferences", ctx -> ctx.put(PREFS, EditorPrefs.snapshot()));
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
            StateTreeEditorState polling = root.addChildState("Polling");
            polling.addTask(new StateTreeDebugTextTask());
            polling.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, quiet);
            polling.addChildState("Inner").addChildState("Deep");
            data.rootParameters.add("Wait", float.class);
            data.rootParameters.set("Wait", 2f);
            StateTreeDebugTextTask announcer = new StateTreeDebugTextTask();
            announcer.name = "Announcer";
            ctx.put(GLOBAL, data.addGlobalTask(announcer).id);
            data.addPropertyBinding(new PropertyBindingPath(data.rootParametersId, List.of(
                    new PropertyBindingPath.Segment("Wait", -1))), new PropertyBindingPath(delay.id, List.of(
                    new PropertyBindingPath.Segment("duration", -1))));
            ctx.put(PATH, EsUiTest.addAndOpen(ctx, StateTreeResource.INSTANCE, NAME, StateTreeCodec.write(data)));
        });
        s.waitUntil("open, compiled", ctx -> view(ctx) != null && document(ctx).compiled() != null
                && ctx.exists("#es_st_row_" + state(ctx, "Polling").id));

        // ---- S1c-4a ----
        s.group("a state's tick mark says why it ticks, from the compile; a task's header has one too", g -> {
            g.waitUntil("Rated marked: its custom tick rate", ctx -> ctx.exists(rowTick(ctx, "Rated"))
                            && EsUiTest.textOf(ctx.el(rowTick(ctx, "Rated")).element()).equals("⟳"))
                    .check("Polling marked: its transition ticks", ctx -> ctx.exists(rowTick(ctx, "Polling")))
                    .check("Ticking not: a Delay schedules its own wake-up, as Unreal's (not considered for scheduling)",
                            ctx -> !ctx.exists(rowTick(ctx, "Ticking")))
                    .check("Quiet not: nothing in it ticks", ctx -> !ctx.exists(rowTick(ctx, "Quiet")));
            EsUiTest.clickPoint(g, "select Quiet", ctx -> boxOf(ctx, "Quiet"));
            g.waitUntil("its Debug Text's header not marked", ctx -> ctx.exists(nodeTick(ctx, "Quiet"))
                    && !ctx.el(nodeTick(ctx, "Quiet")).element().isDisplayed());
            // a task kind that ticks: no built-in one does, so a Debug Text told to — added after the compile
            g.step("give Quiet a task that ticks", ctx -> {
                StateTreeDebugTextTask ticker = new StateTreeDebugTextTask();
                ticker.shouldCallTick = true;
                view(ctx).edit("es.state_tree.editor.undo.add_node", () -> ctx.put(TICKER,
                        state(ctx, "Quiet").addTask(ticker).id));
            });
            g.waitUntil("not compiled yet, its header shows its own: it ticks", ctx -> ctx.exists(tickerTick(ctx))
                            && ctx.el(tickerTick(ctx)).element().isDisplayed()
                            && EsUiTest.textOf(ctx.el(tickerTick(ctx)).element()).equals("⟳"))
                    .check("the row, from the last compile, not", ctx -> !ctx.exists(rowTick(ctx, "Quiet")))
                    .screenshot("st_tabs_01_tick_marks");
        });
        s.group("view options: Display Node hides lines and the marks, a menu that stays open; one bit a click", g -> {
            EsUiTest.clickPoint(g, "open the view options", EsUiTest.at("#es_st_view_options"));
            g.waitUntil("the panel open", ctx -> ctx.exists("#es_st_view_options_panel"))
                    .check("Display Node: all four, three named", ctx -> EsUiTest.textOf(ctx.el("#es_st_view_display_node")
                            .element()).equals("Condition | Task | Transition | ..."));
            EsUiTest.clickPoint(g, "open Display Node", EsUiTest.at("#es_st_view_display_node"));
            g.waitUntil("its menu", ctx -> menuSays(ctx).contains("Flag"));
            EsUiTest.clickMenuLeaf(g, "Flag off", "Flag");
            g.waitUntil("no tick marks: the rows' gone, the header's hidden", ctx ->
                            !StateTreeEditorSettings.showsNode(StateTreeEditorSettings.FLAG)
                                    && !ctx.exists(rowTick(ctx, "Rated"))
                                    && !ctx.el(tickerTick(ctx)).element().isDisplayed())
                    .check("the menu still open", ctx -> menuSays(ctx).contains("Task"))
                    .waitUntil("the button names the three left", ctx -> EsUiTest.textOf(
                            ctx.el("#es_st_view_display_node").element()).equals("Condition | Task | Transition"));
            EsUiTest.clickMenuLeaf(g, "Task off", "Task");
            g.waitUntil("no tasks line", ctx -> !ctx.exists(chip(ctx, "Ticking")));
            EsUiTest.clickMenuLeaf(g, "Transition off", "Transition");
            g.waitUntil("no transitions", ctx -> !ctx.exists("#es_st_chip_" + state(ctx, "Polling").transitions.getFirst().id))
                    .check("the box stays", ctx -> ctx.exists("#es_st_row_" + state(ctx, "Polling").id));
            EsUiTest.clickMenuLeaf(g, "Task back", "Task");
            EsUiTest.clickMenuLeaf(g, "Transition back", "Transition");
            EsUiTest.clickMenuLeaf(g, "Flag back", "Flag");
            g.waitUntil("all back", ctx -> ctx.exists(chip(ctx, "Ticking")) && ctx.exists(rowTick(ctx, "Rated"))
                    && ctx.el(tickerTick(ctx)).element().isDisplayed()
                    && ctx.exists("#es_st_chip_" + state(ctx, "Polling").transitions.getFirst().id))
                    .check("kept in the preferences", ctx -> StateTreeEditorSettings.displayNode() == 127);
        });
        s.group("view options: Display Count takes the (N) off and puts it back; the heights size the rows", g -> {
            g.waitUntil("Quiet's Tasks (2), Transitions (0); Global Tasks (1)", ctx -> countSays(ctx, "tasks", "(2)")
                    && countSays(ctx, "transitions", "(0)") && countSays(ctx, "global_tasks", "(1)"));
            EsUiTest.clickPoint(g, "open Display Count", EsUiTest.at("#es_st_view_display_count"));
            g.waitUntil("its menu: six, no Flag", ctx -> menuSays(ctx).contains("Evaluator") && !menuSays(ctx).contains("Flag"));
            EsUiTest.clickMenuLeaf(g, "Task off", "Task");
            g.waitUntil("Tasks and Global Tasks without, Transitions with", ctx ->
                    !ctx.el("#es_st_count_tasks").element().isDisplayed()
                            && !ctx.el("#es_st_count_global_tasks").element().isDisplayed()
                            && countSays(ctx, "transitions", "(0)"));
            EsUiTest.clickMenuLeaf(g, "Task back", "Task");
            g.waitUntil("back", ctx -> countSays(ctx, "tasks", "(2)"));
            g.step("State Height 20, Node Height 14", ctx -> {
                ((NumberConfigurator) ctx.el("#es_st_view_state_height").element()).textField.setText("20", true);
                ((NumberConfigurator) ctx.el("#es_st_view_node_height").element()).textField.setText("14", true);
            });
            g.waitUntil("Rated's box 20 high, Ticking's Delay 14", ctx -> ctx.exists(rowTick(ctx, "Rated"))
                            && ctx.el(rowTick(ctx, "Rated")).element().getParent().getSizeHeight() == 20f
                            && ctx.exists(chip(ctx, "Ticking")) && ctx.el(chip(ctx, "Ticking")).element().getSizeHeight() == 14f)
                    .screenshot("st_tabs_02_heights")
                    .step("back to 12 and 9", ctx -> {
                        ((NumberConfigurator) ctx.el("#es_st_view_state_height").element()).textField.setText("12", true);
                        ((NumberConfigurator) ctx.el("#es_st_view_node_height").element()).textField.setText("9", true);
                    })
                    .waitUntil("as before", ctx -> ctx.exists(rowTick(ctx, "Rated"))
                            && ctx.el(rowTick(ctx, "Rated")).element().getParent().getSizeHeight() == 12f);
            EsUiTest.clickPoint(g, "click away, on Quiet's box", ctx -> boxOf(ctx, "Quiet"));
            g.waitUntil("the panel gone", ctx -> !ctx.exists("#es_st_view_options_panel"));
        });
        s.group("Display Nodes IDs, from the toolbar's Developer menu: ids by the states, on the chips, rows in Details", g -> {
            openDisplayIds(g);
            g.waitUntil("on", ctx -> StateTreeEditorSettings.displayIds())
                    .waitUntil("Quiet's id after its box", ctx -> ctx.exists("#es_st_row_id_" + state(ctx, "Quiet").id)
                            && EsUiTest.textOf(ctx.el("#es_st_row_id_" + state(ctx, "Quiet").id).element())
                            .equals(idText(state(ctx, "Quiet").id)))
                    .check("its Debug Text chip ends in (id)", ctx -> EsUiTest.textOf(ctx.el(chip(ctx, "Quiet")).element())
                            .endsWith("(" + idText(state(ctx, "Quiet").tasks.getFirst().id) + ")"))
                    .waitUntil("Details: the state's id row and the task's", ctx ->
                            ctx.exists("#es_st_id_" + state(ctx, "Quiet").id)
                                    && ctx.exists("#es_st_id_" + state(ctx, "Quiet").tasks.getFirst().id))
                    .screenshot("st_tabs_03_ids");
            EsUiTest.clickPoint(g, "select Polling", ctx -> boxOf(ctx, "Polling"));
            g.waitUntil("its transition's id row", ctx ->
                    ctx.exists("#es_st_id_" + state(ctx, "Polling").transitions.getFirst().id))
                    .check("a transition chip gets none (Unreal's)", ctx -> !EsUiTest.textOf(ctx.el("#es_st_chip_"
                            + state(ctx, "Polling").transitions.getFirst().id).element()).contains("("));
            openDisplayIds(g);
            g.waitUntil("off: all gone", ctx -> !StateTreeEditorSettings.displayIds()
                    && !ctx.exists("#es_st_row_id_" + state(ctx, "Quiet").id)
                    && !ctx.exists("#es_st_id_" + state(ctx, "Polling").transitions.getFirst().id));
        });

        // ---- S1c-4b ----
        s.group("the Bindings tab: each binding as Unreal writes it, a missing struct flagged; a click brings it into view", g -> {
            g.step("a binding from a struct the tree does not have", ctx -> view(ctx).edit(
                    "es.state_tree.editor.undo.set_binding", () -> data(ctx).addPropertyBinding(
                            new PropertyBindingPath(UUID.randomUUID(), List.of(new PropertyBindingPath.Segment("value", -1))),
                            new PropertyBindingPath(state(ctx, "Quiet").tasks.getFirst().id, List.of(
                                    new PropertyBindingPath.Segment("bindableText", -1))))));
            g.step("show the Bindings tab", ctx -> showTab(ctx, "#es_st_bindings"));
            g.waitUntil("Wait into the Delay's Duration, first", ctx -> cellSays(ctx, "0_source_struct",
                            "Parameter 'Global/Parameters'") && cellSays(ctx, "0_source_path", "Wait")
                            && cellSays(ctx, "0_target_struct", "Task 'Root/Ticking/Delay Task'")
                            && cellSays(ctx, "0_target_path", "Duration"))
                    .check("nothing wrong with it", ctx -> !ctx.exists("#es_st_bindings_0_source_struct_error")
                            && !ctx.exists("#es_st_bindings_0_target_path_error"))
                    .check("the missing one: ??? and the error, its path's too", ctx -> cellSays(ctx, "1_source_struct", "???")
                            && ctx.exists("#es_st_bindings_1_source_struct_error")
                            && ctx.exists("#es_st_bindings_1_source_path_error"))
                    .screenshot("st_tabs_04_bindings");
            EsUiTest.clickPoint(g, "select Quiet", ctx -> boxOf(ctx, "Quiet"));
            EsUiTest.clickPoint(g, "the Duration's path", EsUiTest.at("#es_st_bindings_0_target_path"));
            g.waitUntil("Ticking selected, its Duration's row lit in Details", ctx -> selected(ctx, "Ticking")
                    && litIs(ctx, durationRowLine(ctx)));
            EsUiTest.clickPoint(g, "select Quiet", ctx -> boxOf(ctx, "Quiet"));
            EsUiTest.clickPoint(g, "the parameters' struct", EsUiTest.at("#es_st_bindings_0_source_struct"));
            g.waitUntil("a global struct: the selection left alone, Asset Details' Parameters lit", ctx -> selected(ctx, "Quiet")
                    && litIs(ctx, ((Configurator) ctx.el("#es_st_category_root_parameters").element()).lineContainer));
            EsUiTest.clickPoint(g, "Wait's path", EsUiTest.at("#es_st_bindings_0_source_path"));
            g.waitUntil("its row lit (a tree's parameter has no binding row: its value's)", ctx ->
                    litIs(ctx, ((Configurator) ctx.el("#es_st_parameter_value_root_Wait").element()).lineContainer));
            g.step("the missing binding taken away again", ctx -> view(ctx).edit("es.state_tree.editor.undo.remove_binding",
                    () -> data(ctx).bindings.removeIf(b -> StateTreeEditorStructs.find(data(ctx), b.sourcePath().structId()) == null)));
            g.waitUntil("one line left", ctx -> ctx.exists("#es_st_bindings_0_source_struct")
                    && !ctx.exists("#es_st_bindings_1_source_struct"));
        });
        s.group("the Outliner: a compact tree; a search keeps matches, their subtrees and the states above; selection both ways; "
                + "links outlined", g -> {
            g.step("show the Outliner", ctx -> showTab(ctx, "#es_st_outliner"));
            g.waitUntil("a row a state", ctx -> List.of("Root", "Rated", "Ticking", "Quiet", "Polling", "Inner", "Deep")
                    .stream().allMatch(name -> outlined(ctx, name)));
            g.typeInto("#es_st_outliner_search", "pol");
            g.waitUntil("Polling with its subtree and Root; the rest gone", ctx -> outlined(ctx, "Polling")
                    && outlined(ctx, "Inner") && outlined(ctx, "Deep") && outlined(ctx, "Root")
                    && !outlined(ctx, "Quiet") && !outlined(ctx, "Rated"))
                    .screenshot("st_tabs_05_outliner_search");
            EsUiTest.clickPoint(g, "clear it", EsUiTest.at("#es_st_outliner_clear"));
            g.waitUntil("all back", ctx -> outlined(ctx, "Quiet") && outlined(ctx, "Rated"));
            EsUiTest.clickPoint(g, "Polling in the Outliner", ctx -> centerOf(outlineRow(ctx, "Polling")));
            g.waitUntil("selected for States and Details too", ctx -> selected(ctx, "Polling"))
                    .waitUntil("Quiet outlined green: Polling goes to it", ctx -> outlineRow(ctx, "Quiet").hasClass("es-st-linked-out"));
            EsUiTest.clickPoint(g, "Quiet in States", ctx -> boxOf(ctx, "Quiet"));
            g.waitUntil("Polling outlined yellow: it goes to Quiet", ctx -> outlineRow(ctx, "Polling").hasClass("es-st-linking-in")
                    && !outlineRow(ctx, "Quiet").hasClass("es-st-linked-out"));
        });
        s.group("the Outliner's menu has no Rename; Duplicate from it, Delete by its key; Shift folds a subtree; folding kept; "
                + "a row dragged onto another", g -> {
            EsUiTest.rightClickPoint(g, "the menu on Quiet", ctx -> centerOf(outlineRow(ctx, "Quiet")));
            g.waitUntil("Unreal's entries, no Rename, no Paste As Nodes", ctx -> menuSays(ctx).containsAll(
                            List.of("Cut", "Copy", "Duplicate", "Delete", "State Enabled"))
                    && !menuSays(ctx).contains("Rename") && !menuSays(ctx).contains("Paste As Nodes and Transitions"));
            EsUiTest.clickMenuLeaf(g, "Duplicate", "Duplicate");
            g.waitUntil("two Quiets", ctx -> named(ctx, "Quiet").size() == 2);
            EsUiTest.clickPoint(g, "the copy in the Outliner", ctx -> centerOf(ctx.el(
                    "#es_st_outliner_row_" + named(ctx, "Quiet").get(1).id).element()));
            g.key(GLFW.GLFW_KEY_DELETE);
            g.waitUntil("Delete, while the Outliner has the keys, took it away", ctx -> named(ctx, "Quiet").size() == 1);
            EsUiTest.clickPoint(g, "fold Inner", ctx -> arrowOf(ctx, "Inner"));
            g.waitUntil("Deep hidden", ctx -> !outlined(ctx, "Deep"));
            g.keyDown(GLFW.GLFW_KEY_LEFT_SHIFT);
            EsUiTest.clickPoint(g, "Shift on Polling's arrow", ctx -> arrowOf(ctx, "Polling"));
            g.keyUp(GLFW.GLFW_KEY_LEFT_SHIFT);
            g.waitUntil("Polling folded", ctx -> !outlined(ctx, "Inner"));
            g.keyDown(GLFW.GLFW_KEY_LEFT_SHIFT);
            EsUiTest.clickPoint(g, "Shift on it again", ctx -> arrowOf(ctx, "Polling"));
            g.keyUp(GLFW.GLFW_KEY_LEFT_SHIFT);
            g.waitUntil("open, and all under it: Deep shown", ctx -> outlined(ctx, "Inner") && outlined(ctx, "Deep"));
            EsUiTest.clickPoint(g, "fold Polling", ctx -> arrowOf(ctx, "Polling"));
            g.waitUntil("folded", ctx -> !outlined(ctx, "Inner"));
            g.step("add a state: the Outliner made again", ctx -> view(ctx).edit("es.state_tree.editor.undo.add_state",
                    () -> data(ctx).subTrees.getFirst().addChildState("Extra")));
            g.waitUntil("Extra shown, Polling still folded", ctx -> outlined(ctx, "Extra") && !outlined(ctx, "Inner"));
            EsUiTest.drag(g, "drag Extra onto Polling", ctx -> centerOf(outlineRow(ctx, "Extra")),
                    ctx -> centerOf(outlineRow(ctx, "Polling")));
            g.waitUntil("Extra Polling's first child", ctx -> !state(ctx, "Polling").children.isEmpty()
                    && state(ctx, "Polling").children.getFirst().name.equals("Extra"));
            // Unreal's two views share the drag: a row of one dropped onto a row of the other
            EsUiTest.drag(g, "drag Extra from the Outliner onto Quiet in States", ctx -> centerOf(outlineRow(ctx, "Extra")),
                    ctx -> centerOf(ctx.el("#es_st_row_" + state(ctx, "Quiet").id).element().getParent()));
            g.waitUntil("Extra Quiet's child", ctx -> state(ctx, "Extra").parent() == state(ctx, "Quiet"));
            EsUiTest.drag(g, "drag Rated from States onto Ticking in the Outliner", ctx -> boxOf(ctx, "Rated"),
                    ctx -> centerOf(outlineRow(ctx, "Ticking")));
            g.waitUntil("Rated Ticking's child", ctx -> state(ctx, "Rated").parent() == state(ctx, "Ticking"));
        });

        // ---- S1c-4c ----
        s.group("Find: Enter looks for the whole query, case not minded, in values and names; states nested, the query lit; "
                + "a double-click goes there", g -> {
            g.step("show the Find tab", ctx -> showTab(ctx, "#es_st_find"));
            g.typeInto("#es_st_find_search", "quiet");
            g.waitUntil("nothing before Enter", ctx -> findRows(ctx).isEmpty());
            g.key(GLFW.GLFW_KEY_ENTER);
            g.waitUntil("the asset, Root, Quiet with its Name, Polling with its transition's target", ctx -> foundIs(ctx,
                            "asset:" + NAME, "state:Root", "state:Quiet", "value:Name = Quiet", "state:Polling",
                            "value:Transition To = Quiet"))
                    .check("nested: each a step further in, Polling beside Quiet", ctx -> {
                        List<UIElement> rows = findRows(ctx);
                        float[] x = new float[rows.size()];
                        for (int i = 0; i < x.length; i++) {
                            x[i] = rows.get(i).getPositionX();
                        }
                        return x[0] < x[1] && x[1] < x[2] && x[2] < x[3] && x[4] == x[2] && x[5] == x[3];
                    })
                    .check("the query lit as it is written there", ctx -> litPart(findRows(ctx).get(2)).equals("Quiet")
                            && litPart(findRows(ctx).get(3)).equals("Quiet") && litPart(findRows(ctx).get(1)).isEmpty())
                    .screenshot("st_tabs_06_find");
            EsUiTest.clickPoint(g, "select Quiet", ctx -> boxOf(ctx, "Quiet"));
            EsUiTest.doubleClick(g, "double-click Polling's transition target", ctx -> centerOf(findRows(ctx).get(5)));
            g.waitUntil("Polling selected", ctx -> selected(ctx, "Polling"));
            g.typeInto("#es_st_find_search", "DURATION");
            g.key(GLFW.GLFW_KEY_ENTER);
            g.waitUntil("by a name: the Delay's Duration under its node, under Ticking", ctx -> foundIs(ctx, "asset:" + NAME,
                    "state:Root", "state:Ticking", "node:Delay Task", "value:Duration = 1.0"));
            EsUiTest.doubleClick(g, "double-click it", ctx -> centerOf(findRows(ctx).get(4)));
            g.waitUntil("Ticking selected, its Delay lit in Details", ctx -> selected(ctx, "Ticking")
                    && litIs(ctx, lineOf(ctx, "#es_st_node_" + state(ctx, "Ticking").tasks.getFirst().id)));
        });
        s.group("Find: a global node's value clears the selection and lights it in Asset Details; Select All and Copy, a tab a "
                + "level; Enter on nothing clears", g -> {
            g.step("Asset Details in front", ctx -> showTab(ctx, "#es_st_category_root_parameters"));
            g.typeInto("#es_st_find_search", "announcer");
            g.key(GLFW.GLFW_KEY_ENTER);
            g.waitUntil("under the asset: the node, its Name", ctx -> foundIs(ctx, "asset:" + NAME, "node:Announcer",
                    "value:Name = Announcer"));
            EsUiTest.doubleClick(g, "double-click its Name", ctx -> centerOf(findRows(ctx).get(2)));
            g.waitUntil("nothing selected, the task lit in Asset Details", ctx -> document(ctx).selectedStates().isEmpty()
                    && litIs(ctx, lineOf(ctx, "#es_st_node_" + ctx.get(GLOBAL))));
            EsUiTest.clickPoint(g, "pick its Name", ctx -> centerOf(findRows(ctx).get(2)));
            EsUiTest.rightClickPoint(g, "the menu", ctx -> centerOf(findRows(ctx).get(2)));
            g.waitUntil("Select All, Copy", ctx -> menuSays(ctx).equals(List.of("Select All", "Copy")));
            EsUiTest.clickMenuLeaf(g, "Copy", "Copy");
            g.waitUntil("the picked line, two tabs in", ctx -> clipboardLines(ctx).equals(List.of("\t\tName = Announcer")));
            // a closed menu gives the keys to no one (LDLib2's Menu) — a click back into the list first
            EsUiTest.clickPoint(g, "pick the node", ctx -> centerOf(findRows(ctx).get(1)));
            g.key(GLFW.GLFW_KEY_A, GLFW.GLFW_MOD_CONTROL);
            g.waitUntil("Ctrl+A: all three", ctx -> findTree(ctx).getSelected().size() == 3);
            g.key(GLFW.GLFW_KEY_C, GLFW.GLFW_MOD_CONTROL);
            g.waitUntil("Ctrl+C: the asset by its path, then each a tab further in", ctx -> clipboardLines(ctx).equals(
                    List.of(ctx.get(PATH).toString(), "\tAnnouncer", "\t\tName = Announcer")));
            g.typeInto("#es_st_find_search", "display name");
            g.key(GLFW.GLFW_KEY_ENTER);
            g.waitUntil("Asset Details' theme colour by its name's label", ctx -> foundIs(ctx, "asset:" + NAME,
                    "value:Display Name = Default Color"));
            g.typeInto("#es_st_find_search", "");
            g.key(GLFW.GLFW_KEY_ENTER);
            g.waitUntil("Enter on nothing: the results gone", ctx -> findRows(ctx).isEmpty());
        });
        s.group("Statistics: the last compile's lines, a count each; a new compile, new lines; none after a failed one; "
                + "selected and copied, never changed", g -> {
            g.step("show the Statistics tab", ctx -> showTab(ctx, "#es_st_statistics"));
            g.waitUntil("the opening compile's: Root its parameters and Polling's 4", ctx -> statisticsSay(ctx,
                            "State Tree Max: 7 nodes", "Evaluators: 0 nodes", "GlobalTask: 1 nodes", "Shared Data: 0 nodes",
                            "State Root: 5 nodes"))
                    .screenshot("st_tabs_07_statistics");
            g.step("a task for Deep", ctx -> view(ctx).edit("es.state_tree.editor.undo.add_node",
                    () -> state(ctx, "Deep").addTask(new StateTreeDebugTextTask())));
            g.waitUntil("still the last compile's", ctx -> statisticsSay(ctx, "State Tree Max: 7 nodes", "Evaluators: 0 nodes",
                    "GlobalTask: 1 nodes", "Shared Data: 0 nodes", "State Root: 5 nodes"));
            EsUiTest.clickPoint(g, "Compile", EsUiTest.at("#es_state_tree_compile"));
            g.waitUntil("compiled: Polling 1 + 1 + Inner's 3", ctx -> statisticsSay(ctx, "State Tree Max: 8 nodes",
                    "Evaluators: 0 nodes", "GlobalTask: 1 nodes", "Shared Data: 0 nodes", "State Root: 6 nodes"));
            EsUiTest.clickPoint(g, "into the text", EsUiTest.at("#es_st_statistics_text"));
            g.type("x").key(GLFW.GLFW_KEY_BACKSPACE).key(GLFW.GLFW_KEY_ENTER).key(GLFW.GLFW_KEY_DELETE)
                    .key(GLFW.GLFW_KEY_X, GLFW.GLFW_MOD_CONTROL).key(GLFW.GLFW_KEY_V, GLFW.GLFW_MOD_CONTROL);
            g.key(GLFW.GLFW_KEY_A, GLFW.GLFW_MOD_CONTROL).key(GLFW.GLFW_KEY_C, GLFW.GLFW_MOD_CONTROL);
            g.waitUntil("Ctrl+A, Ctrl+C: all of it copied", ctx -> clipboardLines(ctx).equals(List.of(
                            "State Tree Max: 8 nodes", "Evaluators: 0 nodes", "GlobalTask: 1 nodes", "Shared Data: 0 nodes",
                            "State Root: 6 nodes")))
                    .check("typing, Enter, Backspace, Delete, Cut and Paste changed nothing", ctx -> statisticsShown(ctx).equals(
                            List.of("State Tree Max: 8 nodes", "Evaluators: 0 nodes", "GlobalTask: 1 nodes",
                                    "Shared Data: 0 nodes", "State Root: 6 nodes")));
            g.step("Extra a Linked state linking nowhere", ctx -> view(ctx).edit("es.state_tree.editor.undo.set_property",
                    () -> state(ctx, "Extra").type = StateType.LINKED));
            EsUiTest.clickPoint(g, "Compile", EsUiTest.at("#es_state_tree_compile"));
            g.waitUntil("a failed compile: nothing", ctx -> document(ctx).compiled() == null && statisticsSay(ctx));
            g.step("Extra a state again", ctx -> view(ctx).edit("es.state_tree.editor.undo.set_property",
                    () -> state(ctx, "Extra").type = StateType.STATE));
            EsUiTest.clickPoint(g, "Compile", EsUiTest.at("#es_state_tree_compile"));
            g.waitUntil("the lines back", ctx -> statisticsSay(ctx, "State Tree Max: 8 nodes", "Evaluators: 0 nodes",
                    "GlobalTask: 1 nodes", "Shared Data: 0 nodes", "State Root: 6 nodes"));
        });

        s.teardown("put the preferences back", ctx -> {
            CompoundTag saved = ctx.get(PREFS);
            if (saved != null) {
                EditorPrefs.restore(saved);
            }
            StateTreeEditorSettings.setDisplayIds(false);
        });
        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("take the scenario's tree back out", ctx -> {
            var provider = EsUiTest.fileProvider(StateTreeResource.INSTANCE);
            if (provider != null && ctx.get(PATH) != null) {
                provider.removeResource(ctx.get(PATH));
            }
        });
    }

    /** The toolbar's ▾ ▸ Developer ▸ Display Nodes IDs. */
    private static void openDisplayIds(ScenarioBuilder g) {
        EsUiTest.clickPoint(g, "the compile options", EsUiTest.at("#es_state_tree_compile_options"));
        g.waitUntil("its menu", ctx -> !ctx.query().select(".__menu_branch-node__").list().isEmpty());
        EsUiTest.hoverMenuBranch(g, "Developer", "Developer");
        g.waitUntil("Display Nodes IDs offered", ctx -> menuSays(ctx).contains("Display Nodes IDs"));
        EsUiTest.clickMenuLeaf(g, "Display Nodes IDs", "Display Nodes IDs");
        g.waitUntil("the menus gone", ctx -> ctx.query().type(Menu.class).list().isEmpty());
    }

    // ---- reading ----

    @Nullable
    private static StateTreeEditorView view(TestContext ctx) {
        for (var open : EsUiTest.editor(ctx).rootWindow.getAllViews()) {
            if (open instanceof StateTreeEditorView tree) {
                return tree;
            }
        }
        return null;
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
        UIElement box = ctx.el("#es_st_row_" + state(ctx, name).id).element().getChildren().getFirst().getChildren().getFirst();
        return new float[]{box.getPositionX() + box.getSizeWidth() / 2f, box.getPositionY() + box.getSizeHeight() / 2f};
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
        return ctx.exists("#es_st_count_" + idPart) && ctx.el("#es_st_count_" + idPart).element().isDisplayed()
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
        StateTreeEditorState state = named(ctx, name).isEmpty() ? null : named(ctx, name).getFirst();
        return state != null && ctx.exists("#es_st_outliner_row_" + state.id);
    }

    private static UIElement outlineRow(TestContext ctx, String name) {
        return ctx.el("#es_st_outliner_row_" + state(ctx, name).id).element();
    }

    /** The fold arrow of a state's Outliner row: the first thing on its line. */
    private static float[] arrowOf(TestContext ctx, String name) {
        return centerOf(outlineRow(ctx, name).getParent().getChildren().getFirst());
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
        return new float[]{element.getPositionX() + element.getSizeWidth() / 2f,
                element.getPositionY() + element.getSizeHeight() / 2f};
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
        for (UIElement row : EsUiTest.descendantsWithIdPrefix(ctx.el("#es_st_find").element(), "es_st_find_")) {
            if (row.hasClass("es-st-find-row")) {
                rows.add(row);
            }
        }
        return rows;
    }

    /**
     * Whether Find shows exactly {@code expected}, each {@code kind:text} — the asset's line holding its name, a state's or a
     * node's ending in its name (after its icon), a value's saying it.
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
            boolean ok = switch (kind) {
                case "asset" -> says.contains(text);
                case "value" -> says.equals(text);
                default -> says.equals(text) || says.endsWith(" " + text);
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
