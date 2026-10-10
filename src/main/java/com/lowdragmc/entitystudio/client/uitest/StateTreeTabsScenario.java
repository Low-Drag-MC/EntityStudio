package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.statetree.StateTreeDelayTask;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import com.lowdragmc.entitystudio.gui.editor.resource.StateTreeResource;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeDocument;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeEditorSettings;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeEditorView;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeDebugTextTask;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Menu;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * <b>The State Tree editor's other tabs and its view options</b> (doc 52 §3.9, S1c-4) — Unreal's {@code ue-editor-tabs.md}:
 * <ul>
 *     <li>S1c-4a: a state's tick mark from the compile, a task header's; the view options (Display Node hides lines and
 *     the marks, Display Count the "(N)", the heights size the rows); Display Nodes IDs from the toolbar's Developer menu.</li>
 * </ul>
 * The tree: Root ▸ Rated ⟨a custom tick rate; Debug Text⟩, Ticking ⟨Delay⟩, Quiet ⟨Debug Text⟩, Polling ⟨Debug Text; On Tick →
 * Quiet⟩. The editor's preferences are put back afterwards.
 */
@LDLRegisterClient(name = "es_state_tree_tabs", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class StateTreeTabsScenario implements UIScenario {

    private static final String NAME = "ScenarioStateTreeTabs";
    private static final String PATH = "es.st_tabs.path";
    private static final String PREFS = "es.st_tabs.prefs";
    private static final String TICKER = "es.st_tabs.ticker";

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
            root.addChildState("Ticking").addTask(new StateTreeDelayTask());
            StateTreeEditorState quiet = root.addChildState("Quiet");
            quiet.addTask(new StateTreeDebugTextTask());
            StateTreeEditorState polling = root.addChildState("Polling");
            polling.addTask(new StateTreeDebugTextTask());
            polling.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, quiet);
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
            g.waitUntil("Quiet's Tasks (2), Transitions (0); Global Tasks (0)", ctx -> countSays(ctx, "tasks", "(2)")
                    && countSays(ctx, "transitions", "(0)") && countSays(ctx, "global_tasks", "(0)"));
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
}
