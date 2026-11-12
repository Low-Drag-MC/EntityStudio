package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.statetree.PropertyBindingPath;
import com.lowdragmc.entitystudio.core.statetree.StateTreeConditionBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeDelayTask;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorBindings;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorColor;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorNode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorOps;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorPropertyBinding;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorTransition;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyBag;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyFunctions;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTaskBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ConditionEvaluationMode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ExpressionOperand;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeUnknownNode;
import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import com.lowdragmc.entitystudio.gui.editor.resource.StateTreeResource;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeDocument;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeEditorView;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventGraph;
import com.lowdragmc.entitystudio.runtime.script.EsStateTreeNodeGraph;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeDebugTextTask;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeParameterRows;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Menu;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * <b>The State Tree editor</b> (doc 52 §3.6–§3.8): states added, named, copied, pasted, duplicated, cut, deleted and
 * switched off, with undo; transitions and their menu; a failing compile and Save; the node picker, a node's header and
 * menu; the chips in the States rows; parameters, event payloads and theme colours; bindings; F7, Ctrl+S and Save on
 * Compile. Each group's name says what it proves.
 */
@LDLRegisterClient(
        name = "es_state_tree_editor",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class StateTreeEditorScenario implements UIScenario {

    private static final String NAME = "ScenarioStateTree";
    private static final String PATH = "es.state_tree.scenario_path";
    private static final String SECOND = "es.state_tree.second";
    private static final String REST = "es.state_tree.rest";
    private static final String VERSION = "es.state_tree.version";
    private static final String TASKS = "es.state_tree.tasks";
    private static final String PAUSE = "es.state_tree.pause";
    private static final String SAVE_ON_COMPILE = "es.state_tree.save_on_compile";
    private static final String CHASE_TRIGGER = "es.state_tree.chase_trigger";
    /** The editor preference the toolbar's Save on Compile writes. */
    private static final String SAVE_ON_COMPILE_KEY = "state_tree.save_on_compile";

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

        s.settleMs(300)
                .step(
                        "make a new tree and open it",
                        ctx -> ctx.put(
                                PATH,
                                EsUiTest.addAndOpen(
                                        ctx, StateTreeResource.INSTANCE, NAME, StateTreeDocument.newPayload())));

        s.group("a new tree opens in its three panes", g -> g.settleMs(600)
                .check("an editor tab opened", ctx -> view(ctx) != null)
                .check("named after the asset", ctx -> {
                    String tab = EsUiTest.tabText(ctx, view(ctx));
                    ctx.log("tab: '" + tab + "'");
                    return tab.equals(NAME);
                })
                .check(
                        "holding one top state, Root",
                        ctx -> data(ctx).subTrees.size() == 1
                                && data(ctx).subTrees.getFirst().name.equals("Root"))
                .check("its Root row on screen", ctx -> ctx.exists("#es_st_row_" + root(ctx).id))
                .check(
                        "compiled as it opened: good",
                        ctx -> document(ctx).compileStatus() == StateTreeDocument.CompileStatus.GOOD)
                .screenshot("st_01_new_tree"));

        // ---- adding and naming states ----
        s.group("+ Add State with nothing selected adds under Root and opens its name", g -> {
            g.click("#es_st_add_state")
                    .settleMs(400)
                    .check("a nameless state under Root, selected", ctx -> {
                        StateTreeEditorState added = selected(ctx);
                        return added != null && added.parent() == root(ctx) && added.name.isEmpty();
                    })
                    .check("its name open for typing", ctx -> ctx.exists("#es_st_rename"));
            g.type("Chase")
                    .key(GLFW.GLFW_KEY_ENTER)
                    .settleMs(300)
                    .check("named Chase", ctx -> selected(ctx) != null && "Chase".equals(selected(ctx).name));
        });
        s.group("+ Add State with Chase selected adds a sibling after it", g -> {
            g.click("#es_st_add_state").settleMs(400);
            g.type("Idle").key(GLFW.GLFW_KEY_ENTER).settleMs(300).check("Root's children are Chase, Idle", ctx -> names(
                            root(ctx).children)
                    .equals(List.of("Chase", "Idle")));
        });
        s.group("the context menu adds a child", g -> {
            EsUiTest.clickPoint(g, "select Chase", ctx -> center(ctx, state(ctx, "Chase")));
            EsUiTest.rightClickPoint(g, "open the menu on Chase", ctx -> center(ctx, state(ctx, "Chase")));
            g.settleMs(300);
            EsUiTest.hoverMenuBranch(g, "Add State", "Add State");
            g.settleMs(300);
            EsUiTest.clickMenuLeaf(g, "Add Child State", "Add Child State");
            g.settleMs(400);
            g.type("Inner")
                    .key(GLFW.GLFW_KEY_ENTER)
                    .settleMs(300)
                    .check("Chase has a child Inner", ctx -> names(state(ctx, "Chase").children)
                            .equals(List.of("Inner")))
                    .screenshot("st_02_states");
        });

        // ---- a transition ----
        s.group("a transition added in Details goes where the picker says", g -> {
            EsUiTest.clickPoint(g, "select Chase", ctx -> center(ctx, state(ctx, "Chase")));
            g.settleMs(400)
                    .click("#es_st_add_transition")
                    .settleMs(500)
                    .check("one transition, on completion back to Root", ctx -> {
                        List<StateTreeEditorTransition> t = state(ctx, "Chase").transitions;
                        return t.size() == 1
                                && t.getFirst().trigger == TransitionTrigger.ON_STATE_COMPLETED
                                && t.getFirst().state.linkType == TransitionType.GOTO_STATE
                                && root(ctx).id.equals(t.getFirst().state.id);
                    });
            EsUiTest.clickPoint(g, "open the target picker", EsUiTest.at("#es_st_link_transition_to"));
            g.settleMs(400);
            EsUiTest.doubleClick(g, "pick Idle", ctx -> center(ctx, "#es_st_pick_state_" + state(ctx, "Idle").id));
            g.settleMs(400)
                    .check("it goes to Idle now", ctx -> state(ctx, "Idle")
                            .id
                            .equals(state(ctx, "Chase").transitions.getFirst().state.id))
                    .screenshot("st_03_transition");
            EsUiTest.clickPoint(g, "select Inner", ctx -> center(ctx, state(ctx, "Inner")));
            g.settleMs(400)
                    .click("#es_st_add_transition")
                    .settleMs(500)
                    .check("one two levels down goes to the top state, not its parent", ctx -> {
                        List<StateTreeEditorTransition> t = state(ctx, "Inner").transitions;
                        return t.size() == 1 && root(ctx).id.equals(t.getFirst().state.id);
                    });
            g.step("send Inner's transition to Chase", ctx -> {
                StateTreeEditorTransition transition =
                        state(ctx, "Inner").transitions.getFirst();
                StateTreeEditorState chase = state(ctx, "Chase");
                view(ctx).edit("es.state_tree.editor.undo.set_transition_to", () -> {
                    transition.state.id = chase.id;
                    transition.state.name = chase.name;
                });
            });
        });

        // ---- copy, paste, delete, undo ----
        s.group("a copied state pastes with new ids and its transition among the copies", g -> {
            EsUiTest.clickPoint(g, "select Idle", ctx -> center(ctx, state(ctx, "Idle")));
            g.key(GLFW.GLFW_KEY_C, GLFW.GLFW_MOD_CONTROL).settleMs(200);
            EsUiTest.clickPoint(g, "select Chase", ctx -> center(ctx, state(ctx, "Chase")));
            g.key(GLFW.GLFW_KEY_C, GLFW.GLFW_MOD_CONTROL)
                    .settleMs(200)
                    .key(GLFW.GLFW_KEY_V, GLFW.GLFW_MOD_CONTROL)
                    .settleMs(500)
                    .check("a second Chase after the first", ctx -> names(root(ctx).children)
                            .equals(List.of("Chase", "Chase", "Idle")))
                    .check("with its own id, its child copied", ctx -> {
                        StateTreeEditorState first = root(ctx).children.get(0);
                        StateTreeEditorState copy = root(ctx).children.get(1);
                        return !first.id.equals(copy.id)
                                && names(copy.children).equals(List.of("Inner"))
                                && !copy.children.getFirst().id.equals(first.children.getFirst().id);
                    })
                    .check("its transition still to Idle — outside the copy, left as it was", ctx -> {
                        StateTreeEditorState copy = root(ctx).children.get(1);
                        return copy.transitions.size() == 1
                                && state(ctx, "Idle").id.equals(copy.transitions.getFirst().state.id);
                    })
                    .check(
                            "its Inner's transition to the copy of Chase — a link among the copies follows them",
                            ctx -> {
                                StateTreeEditorState copy = root(ctx).children.get(1);
                                return copy.id.equals(
                                        copy.children.getFirst().transitions.getFirst().state.id);
                            })
                    .check("the original's still to the original", ctx -> {
                        StateTreeEditorState first = root(ctx).children.get(0);
                        return first.id.equals(
                                first.children.getFirst().transitions.getFirst().state.id);
                    })
                    .check(
                            "the copy selected",
                            ctx -> selected(ctx) == root(ctx).children.get(1));
            g.key(GLFW.GLFW_KEY_DELETE).settleMs(400).check("Delete takes it away", ctx -> names(root(ctx).children)
                    .equals(List.of("Chase", "Idle")));
            g.key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL).settleMs(400).check("undo puts it back", ctx -> names(
                            root(ctx).children)
                    .equals(List.of("Chase", "Chase", "Idle")));
            g.key(GLFW.GLFW_KEY_Y, GLFW.GLFW_MOD_CONTROL).settleMs(400).check("redo takes it away again", ctx -> names(
                            root(ctx).children)
                    .equals(List.of("Chase", "Idle")));
        });

        // ---- switching off, renaming with F2 ----
        s.group("a state switched off from the menu, renamed with F2", g -> {
            EsUiTest.rightClickPoint(g, "open the menu on Idle", ctx -> center(ctx, state(ctx, "Idle")));
            g.settleMs(300);
            EsUiTest.clickMenuLeaf(g, "State Enabled", "State Enabled");
            g.settleMs(300).check("Idle switched off", ctx -> !state(ctx, "Idle").enabled);
            g.key(GLFW.GLFW_KEY_F2).settleMs(300).check("F2 opens its name", ctx -> ctx.exists("#es_st_rename"));
            g.repeat(6, b -> b.key(GLFW.GLFW_KEY_BACKSPACE));
            g.type("Rest")
                    .key(GLFW.GLFW_KEY_ENTER)
                    .settleMs(300)
                    .check("renamed Rest", ctx -> names(root(ctx).children).equals(List.of("Chase", "Rest")))
                    .check("and the transition's name caught up", ctx -> "Rest"
                            .equals(state(ctx, "Chase").transitions.getFirst().state.name));
        });

        // ---- a failing compile ----
        s.group("a compile that fails lists the state, and a click selects it", g -> {
            g.step("send Chase's transition to a state that is not there", ctx -> {
                StateTreeEditorTransition transition =
                        state(ctx, "Chase").transitions.getFirst();
                view(ctx).edit("es.state_tree.editor.undo.set_transition_to", () -> {
                    transition.state.id = UUID.randomUUID();
                    transition.state.name = "Gone";
                });
            });
            g.step("select Rest, away from Chase", ctx -> document(ctx).select(List.of(state(ctx, "Rest").id)));
            g.click("#es_state_tree_compile")
                    .settleMs(500)
                    .check(
                            "the compile failed",
                            ctx -> document(ctx).compileStatus() == StateTreeDocument.CompileStatus.ERROR)
                    .check("an error about Chase listed", ctx -> {
                        var named = EsUiTest.descendantsWithIdPrefix(view(ctx), "es_st_result_state_");
                        ctx.log("messages naming a state: " + named.size() + " — "
                                + document(ctx).messages());
                        return !named.isEmpty()
                                && EsUiTest.textOf(named.getFirst()).contains("Chase");
                    });
            EsUiTest.clickPoint(g, "click the state in the message", ctx -> {
                var element = EsUiTest.descendantsWithIdPrefix(view(ctx), "es_st_result_state_")
                        .getFirst();
                return new float[] {
                    element.getPositionX() + element.getSizeWidth() / 2f,
                    element.getPositionY() + element.getSizeHeight() / 2f
                };
            });
            g.settleMs(300)
                    .check("Chase selected", ctx -> selected(ctx) == state(ctx, "Chase"))
                    .screenshot("st_04_compile_error");
        });

        // ---- saving ----
        s.group("Save writes the tree", g -> {
            g.step("point the transition back at Rest", ctx -> {
                StateTreeEditorTransition transition =
                        state(ctx, "Chase").transitions.getFirst();
                StateTreeEditorState rest = state(ctx, "Rest");
                view(ctx).edit("es.state_tree.editor.undo.set_transition_to", () -> {
                    transition.state.id = rest.id;
                    transition.state.name = rest.name;
                });
            });
            g.click("#es_state_tree_save")
                    .settleMs(400)
                    .check("clean after saving", ctx -> !view(ctx).isDirty())
                    .check("the file holds the tree", ctx -> {
                        var provider = EsUiTest.fileProvider(StateTreeResource.INSTANCE);
                        CompoundTag saved = provider.getResource(ctx.<IResourcePath>get(PATH));
                        StateTreeEditorData read = StateTreeCodec.read(saved);
                        StateTreeEditorState root = read.subTrees.getFirst();
                        ctx.log("saved: " + names(root.children));
                        return names(root.children).equals(List.of("Chase", "Rest"))
                                && root.children
                                        .getFirst()
                                        .transitions
                                        .getFirst()
                                        .state
                                        .id
                                        .equals(root.children.get(1).id)
                                && !root.children.get(1).enabled;
                    });
        });

        // ---- top states, Paste As Children, Duplicate's place, Cut ----
        s.group("a state added beside Root is a top state of its own, shown", g -> {
            EsUiTest.rightClickPoint(g, "open the menu on Root", ctx -> center(ctx, root(ctx)));
            g.settleMs(300);
            EsUiTest.hoverMenuBranch(g, "Add State", "Add State");
            g.settleMs(300);
            EsUiTest.clickMenuLeaf(g, "Add Sibling State", "Add Sibling State");
            g.settleMs(400)
                    .check("a nameless top state after Root, its row on screen", ctx -> {
                        List<StateTreeEditorState> tops = data(ctx).subTrees;
                        return tops.size() == 2
                                && tops.get(1).name.isEmpty()
                                && ctx.exists("#es_st_row_" + tops.get(1).id);
                    })
                    .check("its name open for typing", ctx -> ctx.exists("#es_st_rename"));
            g.type("Second").key(GLFW.GLFW_KEY_ENTER).settleMs(300).check("named Second", ctx -> "Second"
                    .equals(data(ctx).subTrees.get(1).name));
            g.step("remember Second", ctx -> ctx.put(SECOND, data(ctx).subTrees.get(1).id));
            g.key(GLFW.GLFW_KEY_DELETE)
                    .settleMs(400)
                    .check(
                            "deleted, its row goes too",
                            ctx -> data(ctx).subTrees.size() == 1
                                    && !ctx.exists("#es_st_row_" + ctx.<UUID>get(SECOND)));
            g.key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                    .settleMs(400)
                    .check(
                            "undone, it and its row come back",
                            ctx -> data(ctx).subTrees.size() == 2 && ctx.exists("#es_st_row_" + ctx.<UUID>get(SECOND)));
            g.key(GLFW.GLFW_KEY_Y, GLFW.GLFW_MOD_CONTROL)
                    .settleMs(400)
                    .check("redone, gone again", ctx -> data(ctx).subTrees.size() == 1);
        });
        s.group("Ctrl+Shift+V pastes the copy under the selected state", g -> {
            EsUiTest.clickPoint(g, "select Rest", ctx -> center(ctx, state(ctx, "Rest")));
            g.key(GLFW.GLFW_KEY_C, GLFW.GLFW_MOD_CONTROL).settleMs(200);
            EsUiTest.clickPoint(g, "select Chase", ctx -> center(ctx, state(ctx, "Chase")));
            g.key(GLFW.GLFW_KEY_V, GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_SHIFT)
                    .settleMs(500)
                    .check("a copy of Rest is Chase's last child, on screen", ctx -> {
                        List<StateTreeEditorState> children = state(ctx, "Chase").children;
                        return names(children).equals(List.of("Inner", "Rest"))
                                && ctx.exists("#es_st_row_" + children.get(1).id);
                    });
            g.key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                    .settleMs(400)
                    .check("undone", ctx -> names(state(ctx, "Chase").children).equals(List.of("Inner")));
        });
        s.group("Duplicate puts the copy after the first selected of the top-most states", g -> {
            g.step("select Inner, then Chase", ctx -> document(ctx)
                    .select(List.of(state(ctx, "Inner").id, state(ctx, "Chase").id)));
            g.key(GLFW.GLFW_KEY_D, GLFW.GLFW_MOD_CONTROL)
                    .settleMs(500)
                    .check(
                            "a copy of Chase — Inner is in it — after Chase, not in it",
                            ctx -> names(root(ctx).children).equals(List.of("Chase", "Chase", "Rest"))
                                    && names(root(ctx).children.getFirst().children)
                                            .equals(List.of("Inner")));
            g.key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL).settleMs(400).check("undone", ctx -> names(root(ctx).children)
                    .equals(List.of("Chase", "Rest")));
        });
        s.group("Cut takes a state away, Paste puts it back with new ids", g -> {
            // Chase on the clipboard first: a Cut that only deleted would leave it there, and the paste would be a
            // Chase
            EsUiTest.clickPoint(g, "select Chase", ctx -> center(ctx, state(ctx, "Chase")));
            g.key(GLFW.GLFW_KEY_C, GLFW.GLFW_MOD_CONTROL).settleMs(200);
            EsUiTest.clickPoint(g, "select Rest", ctx -> center(ctx, state(ctx, "Rest")));
            g.step("remember Rest", ctx -> ctx.put(REST, state(ctx, "Rest").id));
            g.key(GLFW.GLFW_KEY_X, GLFW.GLFW_MOD_CONTROL)
                    .settleMs(400)
                    .check("Rest cut", ctx -> names(root(ctx).children).equals(List.of("Chase")));
            EsUiTest.clickPoint(g, "select Chase", ctx -> center(ctx, state(ctx, "Chase")));
            g.key(GLFW.GLFW_KEY_V, GLFW.GLFW_MOD_CONTROL)
                    .settleMs(500)
                    .check(
                            "pasted after Chase, a new state",
                            ctx -> names(root(ctx).children).equals(List.of("Chase", "Rest"))
                                    && !state(ctx, "Rest").id.equals(ctx.<UUID>get(REST)))
                    .check(
                            "Chase's transition still names the one cut — Unreal's paste gives new ids",
                            ctx -> ctx.<UUID>get(REST)
                                    .equals(state(ctx, "Chase").transitions.getFirst().state.id));
            g.key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                    .settleMs(300)
                    .key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                    .settleMs(400)
                    .check(
                            "both undone: the one cut is back",
                            ctx -> state(ctx, "Rest").id.equals(ctx.<UUID>get(REST)));
        });

        // ---- open rows and the selection through an undo ----
        s.group("an undo leaves rows open or closed and keeps the selection", g -> {
            g.step("remember the version", ctx -> ctx.put(VERSION, document(ctx).version()));
            EsUiTest.clickPoint(g, "close Chase's row", ctx -> arrowOf(ctx, state(ctx, "Chase")));
            g.settleMs(300)
                    .check(
                            "closed, its state's flag with it",
                            ctx -> !state(ctx, "Chase").expanded && !ctx.exists("#es_st_row_" + state(ctx, "Inner").id))
                    .check("which is no edit", ctx -> document(ctx).version() == ctx.<Integer>get(VERSION));
            EsUiTest.clickPoint(g, "open it again", ctx -> arrowOf(ctx, state(ctx, "Chase")));
            g.settleMs(300)
                    .check(
                            "open",
                            ctx -> state(ctx, "Chase").expanded && ctx.exists("#es_st_row_" + state(ctx, "Inner").id));
            EsUiTest.clickPoint(g, "select Inner", ctx -> center(ctx, state(ctx, "Inner")));
            g.key(GLFW.GLFW_KEY_F2).settleMs(300);
            g.repeat(6, b -> b.key(GLFW.GLFW_KEY_BACKSPACE));
            g.type("Deep").key(GLFW.GLFW_KEY_ENTER).settleMs(300).check("renamed Deep", ctx -> names(
                            state(ctx, "Chase").children)
                    .equals(List.of("Deep")));
            g.key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                    .settleMs(400)
                    .check("the rename undone", ctx -> names(state(ctx, "Chase").children)
                            .equals(List.of("Inner")))
                    .check(
                            "Chase still open",
                            ctx -> state(ctx, "Chase").expanded && ctx.exists("#es_st_row_" + state(ctx, "Inner").id))
                    .check("Inner still selected", ctx -> selected(ctx) == state(ctx, "Inner"));
            EsUiTest.clickPoint(g, "close Chase's row", ctx -> arrowOf(ctx, state(ctx, "Chase")));
            g.settleMs(300);
            g.key(GLFW.GLFW_KEY_Y, GLFW.GLFW_MOD_CONTROL)
                    .settleMs(400)
                    .check(
                            "the rename redone, Chase still closed",
                            ctx -> names(state(ctx, "Chase").children).equals(List.of("Deep"))
                                    && !state(ctx, "Chase").expanded
                                    && !ctx.exists("#es_st_row_" + state(ctx, "Deep").id));
            EsUiTest.clickPoint(g, "open Chase's row", ctx -> arrowOf(ctx, state(ctx, "Chase")));
            g.settleMs(300);
        });

        // ---- Details: a state's type, the transition menu ----
        s.group("Type set to Group in Details takes the state's tasks away", g -> {
            g.step("give Rest a task", ctx -> {
                StateTreeEditorState rest = state(ctx, "Rest");
                view(ctx).edit("es.state_tree.editor.undo.set_property", () -> rest.addTask(new StateTreeDelayTask()));
            });
            EsUiTest.clickPoint(g, "select Rest", ctx -> center(ctx, state(ctx, "Rest")));
            g.settleMs(400)
                    .waitUntil("the Type row came up", ctx -> typeRow(ctx) != null)
                    .step("set Type to Group", ctx -> typeRow(ctx).selector.setSelected(StateType.GROUP))
                    .settleMs(300)
                    .check(
                            "Rest is a group with no tasks",
                            ctx -> state(ctx, "Rest").type == StateType.GROUP
                                    && state(ctx, "Rest").tasks.isEmpty());
            EsUiTest.clickPoint(g, "select Rest", ctx -> center(ctx, state(ctx, "Rest")));
            g.key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                    .settleMs(400)
                    .check(
                            "undone: a state with its task",
                            ctx -> state(ctx, "Rest").type == StateType.STATE
                                    && state(ctx, "Rest").tasks.size() == 1);
        });
        s.group("a run of changes to one row is one undo step", g -> {
            EsUiTest.clickPoint(g, "select Rest", ctx -> center(ctx, state(ctx, "Rest")));
            g.settleMs(400)
                    .waitUntil("the Custom Tick Rate row came up", ctx -> tickRateRow(ctx) != null)
                    .step("type 2, then 25", ctx -> {
                        NumberConfigurator row = tickRateRow(ctx);
                        row.textField.setText("2", true);
                        row.textField.setText("25", true);
                    })
                    .settleMs(200)
                    .check("the rate is 25", ctx -> state(ctx, "Rest").customTickRate == 25f)
                    .step("undo once", ctx -> EsUiTest.editor(ctx).historyView.undo())
                    .settleMs(300)
                    .check("back to 0 — 2 and 25 were one step", ctx -> state(ctx, "Rest").customTickRate == 0f);
        });
        s.group("the transition menu duplicates, copies, pastes and deletes", g -> {
            EsUiTest.clickPoint(g, "select Chase", ctx -> center(ctx, state(ctx, "Chase")));
            g.settleMs(400);
            EsUiTest.clickPoint(
                    g,
                    "open Chase's transition menu",
                    ctx -> center(
                            ctx,
                            "#es_st_transition_menu_"
                                    + state(ctx, "Chase").transitions.getFirst().id));
            g.settleMs(300);
            EsUiTest.clickMenuLeaf(g, "Duplicate", "Duplicate");
            g.settleMs(400).check("two transitions, the copy above with its own id and the same target", ctx -> {
                List<StateTreeEditorTransition> t = state(ctx, "Chase").transitions;
                return t.size() == 2
                        && !t.get(0).id.equals(t.get(1).id)
                        && t.get(0).state.id.equals(t.get(1).state.id);
            });
            EsUiTest.clickPoint(
                    g,
                    "open the first transition's menu",
                    ctx -> center(
                            ctx,
                            "#es_st_transition_menu_"
                                    + state(ctx, "Chase").transitions.getFirst().id));
            g.settleMs(300);
            EsUiTest.clickMenuLeaf(g, "Copy All", "Copy All");
            g.settleMs(200);
            EsUiTest.clickPoint(g, "select Rest", ctx -> center(ctx, state(ctx, "Rest")));
            g.settleMs(400).click("#es_st_add_transition").settleMs(500);
            EsUiTest.clickPoint(
                    g,
                    "open Rest's transition menu",
                    ctx -> center(
                            ctx,
                            "#es_st_transition_menu_"
                                    + state(ctx, "Rest").transitions.getFirst().id));
            g.settleMs(300);
            EsUiTest.clickMenuLeaf(g, "Paste", "Paste");
            g.settleMs(400).check("Rest's transition overwritten by the two copied, each with a new id", ctx -> {
                List<StateTreeEditorTransition> rest = state(ctx, "Rest").transitions;
                List<StateTreeEditorTransition> chase = state(ctx, "Chase").transitions;
                return rest.size() == 2
                        && rest.stream().noneMatch(t -> chase.stream().anyMatch(c -> c.id.equals(t.id)))
                        && rest.get(0).state.id.equals(chase.get(0).state.id);
            });
            EsUiTest.clickPoint(
                    g,
                    "open Rest's transition menu again",
                    ctx -> center(
                            ctx,
                            "#es_st_transition_menu_"
                                    + state(ctx, "Rest").transitions.getFirst().id));
            g.settleMs(300);
            EsUiTest.clickMenuLeaf(g, "Delete All", "Delete All");
            g.settleMs(400).check("all of Rest's gone", ctx -> state(ctx, "Rest")
                    .transitions
                    .isEmpty());
        });

        // ---- Details: nodes ----
        // ⚠️ settleMs(N) is the wait after the NEXT step, and none after a check here: what the UI shows is waited for
        s.group("+ on Tasks opens the node picker: tasks by category, and a search that keeps the tree", g -> {
            EsUiTest.clickPoint(g, "select Rest", ctx -> center(ctx, state(ctx, "Rest")));
            g.waitUntil("Rest's Tasks came up", ctx -> ctx.exists("#es_st_add_node_tasks"));
            clickInDetails(g, "open the node picker", ctx -> "#es_st_add_node_tasks");
            g.waitUntil("the picker open", ctx -> ctx.exists("#es_st_node_pick_es_debug_text"))
                    .check(
                            "tasks offered, no conditions",
                            ctx -> ctx.exists("#es_st_node_pick_es_move_to")
                                    && ctx.exists("#es_st_node_pick_es_delay")
                                    && !ctx.exists("#es_st_node_pick_es_compare_int"))
                    // waited for, not checked once: the picker's rows sit at its corner until it is laid out
                    .waitUntil("categories first, then the types, each by name; Move To under AI › Action", ctx -> {
                        // a row's depth is its arrow's margin — the arrow TreeList puts in front of it
                        UIElement ai = rowArrow(ctx, "#es_st_node_pick_category_es_state_tree_category_ai");
                        UIElement action = rowArrow(ctx, "#es_st_node_pick_category_es_state_tree_category_action");
                        UIElement moveTo = rowArrow(ctx, "#es_st_node_pick_es_move_to");
                        UIElement debug = rowArrow(ctx, "#es_st_node_pick_es_debug_text");
                        UIElement delay = rowArrow(ctx, "#es_st_node_pick_es_delay");
                        return ai.getPositionY() < action.getPositionY()
                                && action.getPositionY() < moveTo.getPositionY()
                                && moveTo.getPositionY() < debug.getPositionY()
                                && debug.getPositionY() < delay.getPositionY()
                                && ai.getPositionX() < action.getPositionX()
                                && action.getPositionX() < moveTo.getPositionX()
                                && Math.abs(debug.getPositionX() - ai.getPositionX()) < 0.5f;
                    })
                    .typeInto("#es_st_node_search", "text debug")
                    .waitUntil(
                            "every word found in Debug Text Task alone",
                            ctx -> ctx.exists("#es_st_node_found_es_debug_text")
                                    && !ctx.exists("#es_st_node_found_es_delay"));
            EsUiTest.doubleClick(g, "pick Debug Text", EsUiTest.at("#es_st_node_found_es_debug_text"));
            g.check("a Debug Text task after Rest's Delay", ctx -> {
                        List<StateTreeEditorNode<?>> tasks = state(ctx, "Rest").tasks;
                        return tasks.size() == 2 && tasks.get(1).getNode() instanceof StateTreeDebugTextTask;
                    })
                    .waitUntil("its header came up", ctx -> ctx.exists("#es_st_node_title_" + task(ctx, 1).id))
                    .check("its header says what it does", ctx -> "Debug Text \"\"".equals(titleOf(ctx, task(ctx, 1))))
                    .check(
                            "its completion switch cannot be changed, the Delay's can",
                            ctx -> !completion(ctx, task(ctx, 1)).isActive()
                                    && completion(ctx, task(ctx, 0)).isActive())
                    .screenshot("st_04_nodes");
            clickInDetails(g, "the Delay's completion switch", ctx -> "#es_st_node_completion_" + task(ctx, 0).id);
            g.check(
                    "the Delay no longer counts for completion",
                    ctx -> !((StateTreeTaskBase) task(ctx, 0).getNode()).consideredForCompletion);
            EsUiTest.clickPoint(g, "select Rest", ctx -> center(ctx, state(ctx, "Rest")));
            g.key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL).check("undone: it counts again", ctx -> ((StateTreeTaskBase)
                            task(ctx, 0).getNode())
                    .consideredForCompletion);
            g.key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                    .check(
                            "undone: the Debug Text gone",
                            ctx -> state(ctx, "Rest").tasks.size() == 1);
            g.key(GLFW.GLFW_KEY_Y, GLFW.GLFW_MOD_CONTROL)
                    .check("redone: back", ctx -> state(ctx, "Rest").tasks.size() == 2);
        });
        s.group(
                "a node's rows: its own settings and its data's; a value typed is one step and the header follows it",
                g -> {
                    g.waitUntil(
                                    "the Delay's Duration row came up",
                                    ctx -> numberRow(ctx, task(ctx, 0), "Duration") != null)
                            .step("type 2 into Duration", ctx -> numberRow(ctx, task(ctx, 0), "Duration")
                                    .textField
                                    .setText("2", true))
                            .check(
                                    "the Delay waits 2 s",
                                    ctx -> task(ctx, 0).<StateTreeDelayTask.Data>getInstanceData().duration == 2f)
                            .waitUntil("its header reads Delay 2.0", ctx -> "Delay 2.0"
                                    .equals(titleOf(ctx, task(ctx, 0))));
                    EsUiTest.clickPoint(g, "select Rest", ctx -> center(ctx, state(ctx, "Rest")));
                    g.key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                            .check(
                                    "one undo: 1 s again",
                                    ctx -> task(ctx, 0).<StateTreeDelayTask.Data>getInstanceData().duration == 1f)
                            .waitUntil("its header reads Delay 1.0 again", ctx -> "Delay 1.0"
                                    .equals(titleOf(ctx, task(ctx, 0))));
                });
        s.group("the node menu duplicates, copies and pastes, switches a task off and deletes all", g -> {
            nodeMenu(g, "open the Delay's menu", ctx -> task(ctx, 0));
            EsUiTest.clickMenuLeaf(g, "Duplicate", "Duplicate");
            g.check("a copy above the Delay, its own id", ctx -> {
                List<StateTreeEditorNode<?>> tasks = state(ctx, "Rest").tasks;
                return tasks.size() == 3
                        && tasks.get(0).getNode() instanceof StateTreeDelayTask
                        && tasks.get(1).getNode() instanceof StateTreeDelayTask
                        && !tasks.get(0).id.equals(tasks.get(1).id);
            });
            g.step("remember the tasks", ctx -> ctx.put(TASKS, ids(state(ctx, "Rest").tasks)));
            nodeMenu(g, "open the first Delay's menu", ctx -> task(ctx, 0));
            EsUiTest.clickMenuLeaf(g, "Copy All", "Copy All");
            nodeMenu(g, "open the Debug Text's menu", ctx -> task(ctx, 2));
            EsUiTest.clickMenuLeaf(g, "Paste", "Paste");
            g.check("the Debug Text overwritten by the three copied, each with a new id", ctx -> {
                List<StateTreeEditorNode<?>> tasks = state(ctx, "Rest").tasks;
                List<UUID> before = ctx.get(TASKS);
                return tasks.size() == 5
                        && ids(tasks).subList(0, 2).equals(before.subList(0, 2))
                        && tasks.subList(2, 5).stream().noneMatch(t -> before.contains(t.id))
                        && tasks.get(4).getNode() instanceof StateTreeDebugTextTask;
            });
            nodeMenu(g, "open the last task's menu", ctx -> task(ctx, 4));
            EsUiTest.clickMenuLeaf(g, "Task Enabled", "Task Enabled");
            g.check("switched off", ctx -> !((StateTreeTaskBase) task(ctx, 4).getNode()).taskEnabled)
                    .waitUntil(
                            "its header saying so",
                            ctx -> ctx.exists("#es_st_node_" + task(ctx, 4).id)
                                    && EsUiTest.textOf(header(ctx, task(ctx, 4)))
                                            .contains("DISABLED"));
            nodeMenu(g, "open its menu again", ctx -> task(ctx, 4));
            EsUiTest.clickMenuLeaf(g, "Delete All", "Delete All");
            g.check("Rest has no tasks", ctx -> state(ctx, "Rest").tasks.isEmpty());
            EsUiTest.clickPoint(g, "select Rest", ctx -> center(ctx, state(ctx, "Rest")));
            g.key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                    .check(
                            "undone: all five back",
                            ctx -> state(ctx, "Rest").tasks.size() == 5);
        });
        s.group("the node menu replaces, renames and deletes one; a right click on the header opens it too", g -> {
            g.step("remember the tasks", ctx -> ctx.put(TASKS, ids(state(ctx, "Rest").tasks)));
            nodeMenu(g, "open the first task's menu", ctx -> task(ctx, 0));
            EsUiTest.clickMenuLeaf(g, "Replace With", "Replace With");
            g.waitUntil("the picker open", ctx -> ctx.exists("#es_st_node_pick_es_debug_text"))
                    .typeInto("#es_st_node_search", "debug")
                    .waitUntil("Debug Text found", ctx -> ctx.exists("#es_st_node_found_es_debug_text"));
            EsUiTest.doubleClick(g, "pick Debug Text", EsUiTest.at("#es_st_node_found_es_debug_text"));
            g.check("the first task a Debug Text now, a new node in its place", ctx -> {
                List<UUID> before = ctx.get(TASKS);
                return task(ctx, 0).getNode() instanceof StateTreeDebugTextTask
                        && !before.contains(task(ctx, 0).id)
                        && ids(state(ctx, "Rest").tasks).subList(1, 5).equals(before.subList(1, 5));
            });
            nodeMenu(g, "open the second task's menu", ctx -> task(ctx, 1));
            EsUiTest.clickMenuLeaf(g, "Rename", "Rename");
            g.waitUntil("its name open for typing", ctx -> ctx.exists("#es_st_node_rename"))
                    .typeInto("#es_st_node_rename", "Pause")
                    .key(GLFW.GLFW_KEY_ENTER)
                    .check("named Pause", ctx -> "Pause".equals(task(ctx, 1).getNode().name))
                    .waitUntil("its header says Pause", ctx -> "Pause".equals(titleOf(ctx, task(ctx, 1))));
            g.step("remember Pause", ctx -> ctx.put(PAUSE, task(ctx, 1).id));
            nodeMenu(g, "open Pause's menu", ctx -> task(ctx, 1));
            clickMenuEntry(g, "Delete", "Delete");
            g.check(
                    "Pause alone gone",
                    ctx -> state(ctx, "Rest").tasks.size() == 4
                            && !ids(state(ctx, "Rest").tasks).contains(ctx.<UUID>get(PAUSE)));
            scrollDetailsTo(
                    g, "bring the first task's header into view", ctx -> "#es_st_node_title_" + task(ctx, 0).id);
            EsUiTest.rightClickPoint(
                    g,
                    "right-click the first task's header",
                    ctx -> center(ctx, "#es_st_node_title_" + task(ctx, 0).id));
            g.waitUntil("the node menu open", ctx -> menuSays(ctx).contains("Replace With…"));
            // its Copy leaves the Debug Text on the clipboard — a task, for the refusals below
            clickMenuEntry(g, "Copy", "Copy");
        });
        s.group(
                "enter conditions: IF, the operand, an indent's brackets, Force True; tasks do not paste into them",
                g -> {
                    clickInDetails(
                            g, "open the node picker on Enter Conditions", ctx -> "#es_st_add_node_enter_conditions");
                    g.waitUntil(
                                    "conditions offered, no tasks",
                                    ctx -> ctx.exists("#es_st_node_pick_es_compare_int")
                                            && !ctx.exists("#es_st_node_pick_es_delay"))
                            .typeInto("#es_st_node_search", "gameplay")
                            .waitUntil(
                                    "a category's name found shows all it holds",
                                    ctx -> ctx.exists("#es_st_node_found_es_matches_tag")
                                            && ctx.exists("#es_st_node_found_es_has_tag")
                                            && ctx.exists("#es_st_node_found_es_has_tags")
                                            && ctx.exists("#es_st_node_found_es_matches_tag_query")
                                            && !ctx.exists("#es_st_node_found_es_compare_int"))
                            .typeInto("#es_st_node_search", "integer")
                            .waitUntil("Integer Compare found", ctx -> ctx.exists("#es_st_node_found_es_compare_int"));
                    EsUiTest.doubleClick(g, "pick Integer Compare", EsUiTest.at("#es_st_node_found_es_compare_int"));
                    clickInDetails(g, "open the node picker again", ctx -> "#es_st_add_node_enter_conditions");
                    g.waitUntil("the picker open", ctx -> ctx.exists("#es_st_node_pick_es_compare_int"))
                            .typeInto("#es_st_node_search", "integer")
                            .waitUntil("Integer Compare found", ctx -> ctx.exists("#es_st_node_found_es_compare_int"));
                    EsUiTest.doubleClick(g, "pick Integer Compare", EsUiTest.at("#es_st_node_found_es_compare_int"));
                    g.check(
                                    "two conditions",
                                    ctx -> state(ctx, "Rest").enterConditions.size() == 2)
                            .waitUntil(
                                    "the first reads IF, the second has its operand and indent",
                                    ctx -> ctx.exists("#es_st_node_" + condition(ctx, 1).id)
                                            && !ctx.exists("#es_st_node_operand_" + condition(ctx, 0).id)
                                            && ctx.exists("#es_st_node_operand_" + condition(ctx, 1).id)
                                            && ctx.exists("#es_st_node_indent_" + condition(ctx, 1).id))
                            .check(
                                    "Left, an input, is marked IN and has no value to type; Right has one",
                                    ctx -> hasText(
                                                    ctx.el("#es_st_node_" + condition(ctx, 0).id)
                                                            .element(),
                                                    "IN")
                                            && numberRow(ctx, condition(ctx, 0), "Left") == null
                                            && numberRow(ctx, condition(ctx, 0), "Right") != null);
                    clickInDetails(g, "indent the second", ctx -> "#es_st_node_indent_" + condition(ctx, 1).id);
                    g.check("indented once", ctx -> condition(ctx, 1).expressionIndent == 1)
                            .waitUntil(
                                    "its outdent button live",
                                    ctx -> ctx.exists("#es_st_node_outdent_" + condition(ctx, 1).id)
                                            && ctx.el("#es_st_node_outdent_" + condition(ctx, 1).id)
                                                    .element()
                                                    .isActive());
                    clickInDetails(g, "outdent it", ctx -> "#es_st_node_outdent_" + condition(ctx, 1).id);
                    g.check("back to none", ctx -> condition(ctx, 1).expressionIndent == 0)
                            .waitUntil(
                                    "its indent button back",
                                    ctx -> ctx.exists("#es_st_node_indent_" + condition(ctx, 1).id));
                    clickInDetails(g, "indent it again", ctx -> "#es_st_node_indent_" + condition(ctx, 1).id);
                    g.check("indented once more", ctx -> condition(ctx, 1).expressionIndent == 1)
                            .waitUntil(
                                    "its operand button back",
                                    ctx -> ctx.exists("#es_st_node_operand_" + condition(ctx, 1).id));
                    clickInDetails(
                            g, "open the second's operand", ctx -> "#es_st_node_operand_" + condition(ctx, 1).id);
                    g.waitUntil("the operand menu open", ctx -> menuSays(ctx).contains("OR"));
                    EsUiTest.clickMenuLeaf(g, "OR", "OR");
                    g.check("joined by OR", ctx -> condition(ctx, 1).expressionOperand == ExpressionOperand.OR)
                            .waitUntil("Rest's row reads IF ((0 == 0 OR 0 == 0))", ctx -> {
                                String row = EsUiTest.textOf(ctx.el("#es_st_row_" + state(ctx, "Rest").id)
                                        .element());
                                return row.contains("IF ((0 == 0") && row.contains("OR 0 == 0))");
                            })
                            .waitUntil(
                                    "and the headers in Details too: (( on the first, )) on the second",
                                    ctx -> ctx.exists("#es_st_node_" + condition(ctx, 1).id)
                                            && EsUiTest.textOf(header(ctx, condition(ctx, 0)))
                                                    .contains("((")
                                            && EsUiTest.textOf(header(ctx, condition(ctx, 1)))
                                                    .contains("))"));
                    nodeMenu(g, "open the first's menu", ctx -> condition(ctx, 0));
                    EsUiTest.clickMenuLeaf(g, "Force True", "Force True");
                    g.check(
                                    "forced true",
                                    ctx -> ((StateTreeConditionBase)
                                                            condition(ctx, 0).getNode())
                                                    .evaluationMode
                                            == ConditionEvaluationMode.FORCED_TRUE)
                            .waitUntil(
                                    "its header saying so",
                                    ctx -> ctx.exists("#es_st_node_" + condition(ctx, 0).id)
                                            && EsUiTest.textOf(header(ctx, condition(ctx, 0)))
                                                    .contains("TRUE"));
                    g.step("remember the conditions", ctx -> ctx.put(TASKS, ids(state(ctx, "Rest").enterConditions)));
                    nodeMenu(g, "open the first's menu again", ctx -> condition(ctx, 0));
                    // the clipboard holds a task, copied above
                    EsUiTest.clickMenuLeaf(g, "Paste", "Paste");
                    g.waitUntil(
                                    "the author is told why",
                                    ctx -> dialogSays(ctx, "only accepts nodes of type Condition"))
                            .check("and the conditions are as they were", ctx -> ids(state(ctx, "Rest").enterConditions)
                                    .equals(ctx.get(TASKS)));
                    closeDialogs(g);
                    // an Integer Compare's Left is an input nothing binds yet: the tree does not compile with them
                    clickInDetails(g, "empty Enter Conditions", ctx -> "#es_st_empty_enter_conditions");
                    g.check(
                            "Rest's enter conditions all gone",
                            ctx -> state(ctx, "Rest").enterConditions.isEmpty());
                });
        s.group("a transition's Conditions and Asset Details' Global Tasks take their own kinds", g -> {
            EsUiTest.clickPoint(g, "select Chase", ctx -> center(ctx, state(ctx, "Chase")));
            g.waitUntil(
                    "Chase's transition came up",
                    ctx -> ctx.exists("#es_st_add_node_transition_conditions_"
                            + state(ctx, "Chase").transitions.getFirst().id));
            clickInDetails(
                    g,
                    "open the picker on its Conditions",
                    ctx -> "#es_st_add_node_transition_conditions_"
                            + state(ctx, "Chase").transitions.getFirst().id);
            g.waitUntil(
                            "conditions offered, no tasks",
                            ctx -> ctx.exists("#es_st_node_pick_es_compare_int")
                                    && !ctx.exists("#es_st_node_pick_es_delay"))
                    .typeInto("#es_st_node_search", "integer")
                    .waitUntil("Integer Compare found", ctx -> ctx.exists("#es_st_node_found_es_compare_int"));
            EsUiTest.doubleClick(g, "pick Integer Compare", EsUiTest.at("#es_st_node_found_es_compare_int"));
            g.check(
                    "the transition has its condition",
                    ctx -> state(ctx, "Chase").transitions.getFirst().conditions.size() == 1);
            clickInDetails(
                    g,
                    "open the transition's menu",
                    ctx -> "#es_st_transition_menu_"
                            + state(ctx, "Chase").transitions.getFirst().id);
            g.waitUntil("the transition menu open", ctx -> menuSays(ctx).contains("Paste"));
            // still the task copied above
            EsUiTest.clickMenuLeaf(g, "Paste", "Paste");
            g.waitUntil("a task is not a transition", ctx -> dialogSays(ctx, "only accepts nodes of type Transition"))
                    .check(
                            "the transition as it was",
                            ctx -> state(ctx, "Chase")
                                            .transitions
                                            .getFirst()
                                            .conditions
                                            .size()
                                    == 1);
            closeDialogs(g);
            nodeMenu(
                    g,
                    "open the condition's menu",
                    ctx -> state(ctx, "Chase").transitions.getFirst().conditions.getFirst());
            EsUiTest.clickMenuLeaf(g, "Delete All", "Delete All");
            g.check(
                    "its conditions gone again",
                    ctx -> state(ctx, "Chase").transitions.getFirst().conditions.isEmpty());
            clickInDetails(g, "open the picker on Global Tasks", ctx -> "#es_st_add_node_global_tasks");
            g.waitUntil(
                            "tasks offered, no conditions",
                            ctx -> ctx.exists("#es_st_node_pick_es_delay")
                                    && !ctx.exists("#es_st_node_pick_es_compare_int"))
                    .typeInto("#es_st_node_search", "delay")
                    .waitUntil("Delay found", ctx -> ctx.exists("#es_st_node_found_es_delay"));
            EsUiTest.doubleClick(g, "pick Delay", EsUiTest.at("#es_st_node_found_es_delay"));
            g.check(
                            "a global Delay",
                            ctx -> data(ctx).globalTasks.size() == 1
                                    && data(ctx).globalTasks.getFirst().getNode() instanceof StateTreeDelayTask)
                    .waitUntil(
                            "shown in Asset Details",
                            ctx -> ctx.exists(
                                    "#es_st_node_" + data(ctx).globalTasks.getFirst().id));
            clickInDetails(g, "empty Global Tasks", ctx -> "#es_st_empty_global_tasks");
            g.check("no global tasks again", ctx -> data(ctx).globalTasks.isEmpty());
        });

        // ---- States: the chips ----
        s.group(
                "a chip brings its item into view in Details; Alt+click on a transition's, or Navigate, goes where it goes",
                g -> {
                    // a Details longer than any screen: the 4K layout the scenarios are made for fits Rest's whole
                    // Details otherwise
                    g.step("give Rest forty parameters", ctx -> {
                        StateTreeEditorState rest = state(ctx, "Rest");
                        view(ctx).edit("es.state_tree.editor.undo.add_property", () -> {
                            for (int i = 0; i < 40; i++) {
                                StateTreeEditorOps.addParameter(rest.parameters);
                            }
                        });
                    });
                    EsUiTest.clickPoint(g, "select Rest", ctx -> center(ctx, state(ctx, "Rest")));
                    g.waitUntil("Rest's tasks in Details", ctx -> ctx.exists("#es_st_node_" + lastTask(ctx).id))
                            .step(
                                    "Details scrolled to the top",
                                    ctx -> detailsScroller(ctx).verticalScroller.setNormalizedValue(0))
                            .waitUntil(
                                    "its last task below the fold",
                                    ctx -> !inDetailsView(ctx, "#es_st_node_" + lastTask(ctx).id));
                    EsUiTest.clickPoint(
                            g, "click Rest's last task's chip", ctx -> center(ctx, "#es_st_chip_" + lastTask(ctx).id));
                    g.waitUntil(
                                    "the task brought into view in Details",
                                    ctx -> inDetailsView(ctx, "#es_st_node_" + lastTask(ctx).id))
                            .check(
                                    "Rest alone selected",
                                    ctx -> document(ctx).selectedStates().equals(List.of(state(ctx, "Rest"))))
                            .screenshot("st_05_chip_focus");
                    EsUiTest.clickPoint(g, "select Chase", ctx -> center(ctx, state(ctx, "Chase")));
                    g.waitUntil("Chase's Transitions in Details", ctx -> detailsGroup(ctx, "Transitions") != null)
                            .step("fold Chase's Transitions", ctx -> detailsGroup(ctx, "Transitions")
                                    .setCollapse(true))
                            .waitUntil(
                                    "its transition out of view, folded",
                                    ctx -> !inDetailsView(
                                            ctx,
                                            "#es_st_transition_"
                                                    + state(ctx, "Chase")
                                                            .transitions
                                                            .getFirst()
                                                            .id));
                    EsUiTest.clickPoint(
                            g,
                            "click Chase's transition's chip",
                            ctx -> center(
                                    ctx,
                                    "#es_st_chip_"
                                            + state(ctx, "Chase").transitions.getFirst().id));
                    g.waitUntil(
                                    "the transition opened and brought into view",
                                    ctx -> inDetailsView(
                                            ctx,
                                            "#es_st_transition_"
                                                    + state(ctx, "Chase")
                                                            .transitions
                                                            .getFirst()
                                                            .id))
                            .check("Chase selected", ctx -> selected(ctx) == state(ctx, "Chase"));
                    g.keyDown(GLFW.GLFW_KEY_LEFT_ALT);
                    EsUiTest.clickPoint(
                            g,
                            "Alt+click it",
                            ctx -> center(
                                    ctx,
                                    "#es_st_chip_"
                                            + state(ctx, "Chase").transitions.getFirst().id));
                    g.keyUp(GLFW.GLFW_KEY_LEFT_ALT);
                    g.check("where it goes, Rest, selected", ctx -> selected(ctx) == state(ctx, "Rest"));
                    EsUiTest.rightClickPoint(
                            g,
                            "open Deep's transition's chip menu",
                            ctx -> center(
                                    ctx,
                                    "#es_st_chip_"
                                            + state(ctx, "Deep").transitions.getFirst().id));
                    g.waitUntil("the chip menu open", ctx -> menuSays(ctx).contains("Navigate"))
                            .check(
                                    "a right click on a chip selects nothing",
                                    ctx -> selected(ctx) == state(ctx, "Rest"));
                    EsUiTest.clickMenuLeaf(g, "Navigate", "Navigate");
                    g.check("Navigate went to Chase", ctx -> selected(ctx) == state(ctx, "Chase"));
                    g.step("give Rest a transition that ends the tree", ctx -> {
                        StateTreeEditorState rest = state(ctx, "Rest");
                        view(ctx)
                                .edit(
                                        "es.state_tree.editor.undo.add_transition",
                                        () -> rest.addTransition(
                                                TransitionTrigger.ON_STATE_COMPLETED, TransitionType.SUCCEEDED));
                    });
                    g.waitUntil(
                            "its chip came up",
                            ctx -> ctx.exists("#es_st_chip_"
                                    + state(ctx, "Rest").transitions.getFirst().id));
                    EsUiTest.rightClickPoint(
                            g,
                            "open its chip menu",
                            ctx -> center(
                                    ctx,
                                    "#es_st_chip_"
                                            + state(ctx, "Rest").transitions.getFirst().id));
                    g.waitUntil("Navigate there, but it goes nowhere", ctx -> menuSays(ctx)
                            .contains("Navigate"));
                    EsUiTest.clickMenuLeaf(g, "Navigate", "Navigate");
                    g.check("so clicking it does nothing", ctx -> selected(ctx) == state(ctx, "Chase"))
                            .check("and the menu stays", ctx -> menuSays(ctx).contains("Navigate"));
                    clickMenuEntry(g, "close the menu through its Copy", "Copy");
                    g.keyDown(GLFW.GLFW_KEY_LEFT_ALT);
                    EsUiTest.clickPoint(
                            g,
                            "Alt+click it",
                            ctx -> center(
                                    ctx,
                                    "#es_st_chip_"
                                            + state(ctx, "Rest").transitions.getFirst().id));
                    g.keyUp(GLFW.GLFW_KEY_LEFT_ALT);
                    g.check(
                            "Alt+click on it selects nothing at all, as Unreal's",
                            ctx -> document(ctx).selectedStates().isEmpty());
                    EsUiTest.clickPoint(g, "select Rest", ctx -> center(ctx, state(ctx, "Rest")));
                    g.key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                            .check(
                                    "the transition undone",
                                    ctx -> state(ctx, "Rest").transitions.isEmpty())
                            .key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                            .check(
                                    "the forty parameters undone",
                                    ctx -> state(ctx, "Rest").parameters.size() == 0);
                });
        s.group(
                "a chip's menu duplicates; a task's chip dragged onto another state moves it, with Ctrl copies it",
                g -> {
                    g.step("remember Rest's tasks", ctx -> ctx.put(TASKS, ids(state(ctx, "Rest").tasks)));
                    EsUiTest.rightClickPoint(
                            g, "open the first task's chip menu", ctx -> center(ctx, "#es_st_chip_" + task(ctx, 0).id));
                    g.waitUntil("the chip menu open", ctx -> menuSays(ctx).contains("Duplicate"));
                    EsUiTest.clickMenuLeaf(g, "Duplicate", "Duplicate");
                    g.check("a copy above it, its own id", ctx -> {
                                List<UUID> before = ctx.get(TASKS);
                                return state(ctx, "Rest").tasks.size() == before.size() + 1
                                        && task(ctx, 1).id.equals(before.getFirst())
                                        && !before.contains(task(ctx, 0).id);
                            })
                            .waitUntil(
                                    "Details, showing Rest, shows the copy too",
                                    ctx -> ctx.exists("#es_st_node_" + task(ctx, 0).id));
                    EsUiTest.clickPoint(g, "select Rest", ctx -> center(ctx, state(ctx, "Rest")));
                    g.key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL).check("undone", ctx -> ids(state(ctx, "Rest").tasks)
                            .equals(ctx.get(TASKS)));
                    EsUiTest.drag(
                            g,
                            "drag Rest's first task onto Chase",
                            ctx -> center(ctx, "#es_st_chip_" + task(ctx, 0).id),
                            ctx -> center(ctx, state(ctx, "Chase")));
                    g.check("moved: the same node on Chase, gone from Rest", ctx -> {
                                UUID moved = ctx.<List<UUID>>get(TASKS).getFirst();
                                return ids(state(ctx, "Chase").tasks).equals(List.of(moved))
                                        && !ids(state(ctx, "Rest").tasks).contains(moved);
                            })
                            .waitUntil(
                                    "Details, showing Rest, lets it go",
                                    ctx -> !ctx.exists("#es_st_node_"
                                            + ctx.<List<UUID>>get(TASKS).getFirst()));
                    g.keyDown(GLFW.GLFW_KEY_LEFT_CONTROL);
                    EsUiTest.drag(
                            g,
                            "Ctrl-drag it from Chase onto Deep",
                            ctx -> center(
                                    ctx,
                                    "#es_st_chip_" + state(ctx, "Chase").tasks.getFirst().id),
                            ctx -> center(ctx, state(ctx, "Deep")));
                    g.keyUp(GLFW.GLFW_KEY_LEFT_CONTROL);
                    g.check("copied: Chase keeps it, Deep has a copy of its own", ctx -> {
                        UUID moved = ctx.<List<UUID>>get(TASKS).getFirst();
                        List<StateTreeEditorNode<?>> deep = state(ctx, "Deep").tasks;
                        return ids(state(ctx, "Chase").tasks).equals(List.of(moved))
                                && deep.size() == 1
                                && !deep.getFirst().id.equals(moved)
                                && deep.getFirst().getNode().getClass()
                                        == state(ctx, "Chase")
                                                .tasks
                                                .getFirst()
                                                .getNode()
                                                .getClass();
                    });
                    g.step("give Rest a task of a type this build does not have", ctx -> {
                        StateTreeEditorState rest = state(ctx, "Rest");
                        view(ctx)
                                .edit(
                                        "es.state_tree.editor.undo.add_node",
                                        () -> rest.tasks.add(new StateTreeEditorNode<>(
                                                new StateTreeUnknownNode("othermod:task", new CompoundTag()))));
                    });
                    g.waitUntil("its chip came up", ctx -> ctx.exists("#es_st_chip_" + lastTask(ctx).id));
                    g.keyDown(GLFW.GLFW_KEY_LEFT_CONTROL);
                    EsUiTest.drag(
                            g,
                            "Ctrl-drag it onto Chase",
                            ctx -> center(ctx, "#es_st_chip_" + lastTask(ctx).id),
                            ctx -> center(ctx, state(ctx, "Chase")));
                    g.keyUp(GLFW.GLFW_KEY_LEFT_CONTROL);
                    g.waitUntil("refused, as Unreal's", ctx -> dialogSays(ctx, "Clipboard text contains invalid data"))
                            .check(
                                    "Chase as it was",
                                    ctx -> state(ctx, "Chase").tasks.size() == 1);
                    closeDialogs(g);
                    EsUiTest.clickPoint(g, "select Rest", ctx -> center(ctx, state(ctx, "Rest")));
                    g.key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                            .key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                            .key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                            .check(
                                    "all three undone: Rest's tasks as they were",
                                    ctx -> ids(state(ctx, "Rest").tasks).equals(ctx.get(TASKS))
                                            && state(ctx, "Chase").tasks.isEmpty()
                                            && state(ctx, "Deep").tasks.isEmpty());
                });
        s.group("Paste As Nodes and Transitions gives every selected state copies of its own", g -> {
            EsUiTest.rightClickPoint(
                    g, "open Rest's first task's chip menu", ctx -> center(ctx, "#es_st_chip_" + task(ctx, 0).id));
            g.waitUntil("the chip menu open", ctx -> menuSays(ctx).contains("Copy All"));
            EsUiTest.clickMenuLeaf(g, "Copy All", "Copy All");
            EsUiTest.clickPoint(g, "select Chase", ctx -> center(ctx, state(ctx, "Chase")));
            g.keyDown(GLFW.GLFW_KEY_LEFT_CONTROL);
            // its box, not the middle of the row — a chip there is a click of its own
            EsUiTest.clickPoint(g, "Ctrl+click Deep's box", ctx -> boxOf(ctx, state(ctx, "Deep")));
            g.keyUp(GLFW.GLFW_KEY_LEFT_CONTROL);
            g.check(
                    "Chase and Deep selected",
                    ctx -> document(ctx).selectedStates().equals(List.of(state(ctx, "Chase"), state(ctx, "Deep"))));
            EsUiTest.rightClickPoint(g, "open the menu on Deep", ctx -> center(ctx, state(ctx, "Deep")));
            g.waitUntil("the states menu open", ctx -> !menuSays(ctx).isEmpty());
            EsUiTest.hoverMenuBranch(g, "Paste", "Paste");
            g.waitUntil("its Paste open", ctx -> menuSays(ctx).contains("Paste As Nodes and Transitions"));
            EsUiTest.clickMenuLeaf(g, "Paste As Nodes and Transitions", "Paste As Nodes and Transitions");
            g.check("both have copies of Rest's tasks, each its own", ctx -> {
                List<UUID> chase = ids(state(ctx, "Chase").tasks);
                List<UUID> deep = ids(state(ctx, "Deep").tasks);
                List<UUID> rest = ids(state(ctx, "Rest").tasks);
                return chase.size() == rest.size()
                        && deep.size() == rest.size()
                        && chase.stream().noneMatch(deep::contains)
                        && chase.stream().noneMatch(rest::contains)
                        && deep.stream().noneMatch(rest::contains);
            });
            g.key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                    .check(
                            "one undo takes both back",
                            ctx -> state(ctx, "Chase").tasks.isEmpty()
                                    && state(ctx, "Deep").tasks.isEmpty());
        });

        // ---- parameters, payloads, theme ----
        s.group("Asset Details' Parameters: + adds a Bool, its name's menu gives it a type and a value", g -> {
            clickInDetails(g, "+ on the tree's Parameters", ctx -> "#es_st_add_parameter_root");
            clickInDetails(g, "+ again", ctx -> "#es_st_add_parameter_root");
            g.check(
                            "NewProperty and NewProperty_1, both Bools",
                            ctx -> paramNames(data(ctx).rootParameters).equals(List.of("NewProperty", "NewProperty_1"))
                                    && data(ctx)
                                            .rootParameters
                                            .typeOf("NewProperty_1")
                                            .equals(StateTreePropertyType.of(boolean.class)))
                    .waitUntil("their rows came up", ctx -> ctx.exists("#es_st_parameter_root_NewProperty_1"));
            clickInDetails(g, "NewProperty's name", ctx -> "#es_st_parameter_root_NewProperty");
            g.waitUntil("its menu: the type, Single or Array, Rename, Remove, Move Up, Move Down", ctx -> {
                // a separator is an entry with nothing to say
                List<String> said =
                        menuSays(ctx).stream().filter(text -> !text.isEmpty()).toList();
                ctx.log("menu: " + said);
                return said.size() == 7
                        && said.subList(1, 7)
                                .equals(List.of("Single", "Array", "Rename", "Remove", "Move Up", "Move Down"));
            });
            clickMenuEntryAt(g, "its type", 0);
            g.waitUntil("the type list open", ctx -> ctx.exists("#es_st_type_search"))
                    .check("None is no type a parameter can be", ctx -> !ctx.exists("#es_st_type_pick_none"))
                    .check(
                            "a Gameplay Tag offered: a node holds one",
                            ctx -> ctx.exists("#es_st_type_pick_com_lowdragmc_entitystudio_core_tags_gameplaytag"))
                    .check(
                            "an object, a component and each kind of component offered: a node written as a graph takes them",
                            ctx -> ctx.exists("#es_st_type_pick_com_lowdragmc_entitystudio_runtime_prefab_esobject")
                                    && ctx.exists(
                                            "#es_st_type_pick_com_lowdragmc_entitystudio_runtime_prefab_escomponent")
                                    && ctx.exists(
                                            "#es_st_type_pick_com_lowdragmc_entitystudio_runtime_statetree_statetreecomponent"))
                    .check("a kind of component by its name, not its key", ctx -> {
                        String says = EsUiTest.textOf(ctx.el(
                                        "#es_st_type_pick_com_lowdragmc_entitystudio_runtime_statetree_statetreecomponent")
                                .element());
                        ctx.log("the State Tree component's type says " + says);
                        return says.contains("State Tree") && !says.contains("state_tree");
                    })
                    .typeInto("#es_st_type_search", "float")
                    .waitUntil("Float found", ctx -> ctx.exists("#es_st_type_found_float"));
            EsUiTest.doubleClick(g, "pick it", EsUiTest.at("#es_st_type_found_float"));
            g.check(
                            "a float now, its false a 0",
                            ctx -> data(ctx)
                                            .rootParameters
                                            .typeOf("NewProperty")
                                            .equals(StateTreePropertyType.of(float.class))
                                    && Float.valueOf(0f)
                                            .equals(data(ctx).rootParameters.get("NewProperty")))
                    .waitUntil(
                            "its value a number row",
                            ctx -> ctx.exists("#es_st_parameter_value_root_NewProperty")
                                    && ctx.el("#es_st_parameter_value_root_NewProperty")
                                                    .element()
                                            instanceof NumberConfigurator)
                    .step("type 2.5 into it", ctx -> ((NumberConfigurator)
                                    ctx.el("#es_st_parameter_value_root_NewProperty")
                                            .element())
                            .textField.setText("2.5", true))
                    .check("2.5, a float", ctx -> Float.valueOf(2.5f)
                            .equals(data(ctx).rootParameters.get("NewProperty")))
                    .screenshot("st_06_parameters");
            EsUiTest.clickPoint(g, "select Rest", ctx -> center(ctx, state(ctx, "Rest")));
            g.key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                    .check("one undo: 0 again", ctx -> Float.valueOf(0f)
                            .equals(data(ctx).rootParameters.get("NewProperty")))
                    .key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                    .check("another: a Bool again", ctx -> data(ctx)
                            .rootParameters
                            .typeOf("NewProperty")
                            .equals(StateTreePropertyType.of(boolean.class)))
                    .key(GLFW.GLFW_KEY_Y, GLFW.GLFW_MOD_CONTROL)
                    .check("redone: a float", ctx -> data(ctx)
                            .rootParameters
                            .typeOf("NewProperty")
                            .equals(StateTreePropertyType.of(float.class)));
        });
        s.group("an Array parameter: + adds the element type's own default, kept", g -> {
            g.waitUntil("NewProperty's row came up", ctx -> ctx.exists("#es_st_parameter_root_NewProperty"));
            clickInDetails(g, "NewProperty's name", ctx -> "#es_st_parameter_root_NewProperty");
            g.waitUntil("its menu", ctx -> menuSays(ctx).contains("Array"));
            clickMenuEntry(g, "Array", "Array");
            g.check(
                            "an array of floats, empty",
                            ctx -> data(ctx)
                                            .rootParameters
                                            .typeOf("NewProperty")
                                            .equals(StateTreePropertyType.listOf(Float.class))
                                    && List.of().equals(data(ctx).rootParameters.get("NewProperty")))
                    .waitUntil(
                            "its value a list",
                            ctx -> ctx.exists("#es_st_parameter_value_root_NewProperty")
                                    && ctx.el("#es_st_parameter_value_root_NewProperty")
                                                    .element()
                                            instanceof ArrayConfiguratorGroup<?>)
                    .step("open it", ctx -> ((ArrayConfiguratorGroup<?>)
                                    ctx.el("#es_st_parameter_value_root_NewProperty")
                                            .element())
                            .setCollapse(false))
                    .waitUntil(
                            "its + shown",
                            ctx -> ((ArrayConfiguratorGroup<?>) ctx.el("#es_st_parameter_value_root_NewProperty")
                                                    .element())
                                            .addButton.getSizeWidth()
                                    > 0);
            EsUiTest.clickPoint(
                    g,
                    "its +",
                    ctx -> centerOf(((ArrayConfiguratorGroup<?>) ctx.el("#es_st_parameter_value_root_NewProperty")
                                    .element())
                            .addButton));
            g.waitUntil("one element, a float 0", ctx -> List.of(0f)
                            .equals(data(ctx).rootParameters.get("NewProperty")))
                    .ticks(5)
                    .check("still there a few ticks on", ctx -> List.of(0f)
                            .equals(data(ctx).rootParameters.get("NewProperty")));
            EsUiTest.clickPoint(g, "select Rest", ctx -> center(ctx, state(ctx, "Rest")));
            g.key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                    .check("the + undone in one step", ctx -> List.of()
                            .equals(data(ctx).rootParameters.get("NewProperty")))
                    .key(GLFW.GLFW_KEY_Y, GLFW.GLFW_MOD_CONTROL)
                    .check("redone: the float 0 back", ctx -> List.of(0f)
                            .equals(data(ctx).rootParameters.get("NewProperty")));
        });
        // ⚠️ the user, 2026-10-29: a parameter made a block position crashed the game — it held null, and the row's
        // editor
        // read its x off it as the row was made
        s.group("a parameter made a block position: at the origin, its row up, the game still here", g -> {
            clickInDetails(g, "NewProperty_1's name", ctx -> "#es_st_parameter_root_NewProperty_1");
            g.waitUntil("its menu", ctx -> menuSays(ctx).contains("Array"));
            clickMenuEntryAt(g, "its type", 0);
            g.waitUntil("the type list open", ctx -> ctx.exists("#es_st_type_search"))
                    .typeInto("#es_st_type_search", "pos")
                    .waitUntil("Block Pos found", ctx -> ctx.exists("#es_st_type_found_net_minecraft_core_blockpos"));
            EsUiTest.doubleClick(g, "pick it", EsUiTest.at("#es_st_type_found_net_minecraft_core_blockpos"));
            g.check(
                            "a block position at the origin",
                            ctx -> data(ctx)
                                            .rootParameters
                                            .typeOf("NewProperty_1")
                                            .equals(StateTreePropertyType.of(BlockPos.class))
                                    && BlockPos.ZERO.equals(
                                            data(ctx).rootParameters.get("NewProperty_1")))
                    .waitUntil("its value row up", ctx -> ctx.exists("#es_st_parameter_value_root_NewProperty_1"))
                    // and every type a parameter can be — the types the type list reads (an Event Graph pin's, a node
                    // graph's variable's) — makes its row, unset as well as at its default
                    .check("every type's row made, unset or at its default", ctx -> {
                        List<String> failed = new ArrayList<>();
                        List<TypeHandle> handles = new ArrayList<>(EsEventGraph.pinTypes());
                        handles.addAll(EsStateTreeNodeGraph.variableTypes());
                        int made = 0;
                        for (TypeHandle handle : handles) {
                            if (!(handle.resolve() instanceof Class<?> raw) || raw == void.class || raw == Void.class) {
                                continue;
                            }
                            for (boolean unset : new boolean[] {true, false}) {
                                try {
                                    StateTreePropertyType type = StateTreePropertyType.of(raw);
                                    Object value = unset ? null : type.defaultValue();
                                    StateTreeParameterRows.valueRow("", type, () -> value, v -> {});
                                    made++;
                                } catch (RuntimeException e) {
                                    failed.add(raw.getSimpleName() + (unset ? " unset" : " default") + ": " + e);
                                }
                            }
                        }
                        ctx.log(made + " rows made; failed: " + failed);
                        return made > 40 && failed.isEmpty();
                    });
            EsUiTest.clickPoint(g, "select Rest", ctx -> center(ctx, state(ctx, "Rest")));
            g.key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL).check("undone: a Bool again", ctx -> data(ctx)
                    .rootParameters
                    .typeOf("NewProperty_1")
                    .equals(StateTreePropertyType.of(boolean.class)));
        });
        s.group("a parameter renamed: a taken name stays red in the field, a good one is cleaned and taken", g -> {
            clickInDetails(g, "NewProperty's name", ctx -> "#es_st_parameter_root_NewProperty");
            g.waitUntil("its menu", ctx -> menuSays(ctx).contains("Rename"));
            clickMenuEntry(g, "Rename", "Rename");
            g.waitUntil("its name open for typing", ctx -> ctx.exists("#es_st_parameter_rename"))
                    .typeInto("#es_st_parameter_rename", "newproperty_1")
                    .key(GLFW.GLFW_KEY_ENTER)
                    .waitUntil(
                            "taken, case not minded: red, still open",
                            ctx -> ctx.exists("#es_st_parameter_rename")
                                    && ((TextField) ctx.el("#es_st_parameter_rename")
                                                            .element())
                                                    .getTextFieldStyle()
                                                    .textColor()
                                            == 0xFFFF5555)
                    .check("nothing renamed", ctx -> paramNames(data(ctx).rootParameters)
                            .equals(List.of("NewProperty", "NewProperty_1")))
                    .typeInto("#es_st_parameter_rename", "Top Speed")
                    .key(GLFW.GLFW_KEY_ENTER)
                    .check("named Top_Speed, in its place", ctx -> paramNames(data(ctx).rootParameters)
                            .equals(List.of("Top_Speed", "NewProperty_1")))
                    .waitUntil("its row under the new name", ctx -> ctx.exists("#es_st_parameter_root_Top_Speed"));
            clickInDetails(g, "NewProperty_1's name", ctx -> "#es_st_parameter_root_NewProperty_1");
            g.waitUntil("its menu", ctx -> menuSays(ctx).contains("Move Up"));
            clickMenuEntry(g, "Move Up", "Move Up");
            g.check("first now", ctx -> paramNames(data(ctx).rootParameters)
                            .equals(List.of("NewProperty_1", "Top_Speed")))
                    .waitUntil("its row again", ctx -> ctx.exists("#es_st_parameter_root_NewProperty_1"));
            clickInDetails(g, "NewProperty_1's name again", ctx -> "#es_st_parameter_root_NewProperty_1");
            g.waitUntil("its menu", ctx -> menuSays(ctx).contains("Remove"));
            clickMenuEntry(g, "Remove", "Remove");
            g.check("removed", ctx -> paramNames(data(ctx).rootParameters).equals(List.of("Top_Speed")));
            clickInDetails(g, "empty the tree's Parameters", ctx -> "#es_st_empty_parameters_root");
            g.check("none left", ctx -> data(ctx).rootParameters.size() == 0);
            EsUiTest.clickPoint(g, "select Rest", ctx -> center(ctx, state(ctx, "Rest")));
            g.key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                    .check("one undo: Top_Speed back, its id kept", ctx -> paramNames(data(ctx).rootParameters)
                            .equals(List.of("Top_Speed")));
        });
        s.group("a state's Parameters: + adds a Bool; Copy Parameter Bindings On Tick", g -> {
            EsUiTest.clickPoint(g, "select Rest", ctx -> center(ctx, state(ctx, "Rest")));
            g.waitUntil("Rest's Parameters came up", ctx -> ctx.exists("#es_st_add_parameter_state"));
            clickInDetails(g, "+ on Rest's Parameters", ctx -> "#es_st_add_parameter_state");
            g.check("Rest has NewProperty", ctx -> paramNames(state(ctx, "Rest").parameters)
                            .equals(List.of("NewProperty")))
                    .waitUntil("its row came up", ctx -> ctx.exists("#es_st_parameter_state_NewProperty"))
                    .waitUntil(
                            "Copy Parameter Bindings On Tick shown",
                            ctx -> toggleRow(ctx, "Copy Parameter Bindings On Tick") != null);
            clickInDetailsElement(
                    g,
                    "switch Copy Parameter Bindings On Tick on",
                    ctx -> toggleRow(ctx, "Copy Parameter Bindings On Tick").toggle.toggleButton);
            g.check("on", ctx -> state(ctx, "Rest").copyParameterBindingsOnTick);
        });
        s.group("a required event's Payload Struct: picked, its fields OUT under it, None takes it away", g -> {
            g.waitUntil("Required Event To Enter shown", ctx -> toggleRow(ctx, "Required Event To Enter") != null);
            clickInDetailsElement(
                    g,
                    "switch Required Event To Enter on",
                    ctx -> toggleRow(ctx, "Required Event To Enter").toggle.toggleButton);
            g.waitUntil("its Payload Struct row", ctx -> ctx.exists("#es_st_payload_pick_state"));
            clickInDetails(g, "pick its payload", ctx -> "#es_st_payload_pick_state");
            g.waitUntil("the type list, None first", ctx -> ctx.exists("#es_st_type_pick_none"))
                    .typeInto("#es_st_type_search", "vec3")
                    .waitUntil("Vec3 found", ctx -> ctx.exists("#es_st_type_found_net_minecraft_world_phys_vec3"));
            EsUiTest.doubleClick(g, "pick it", EsUiTest.at("#es_st_type_found_net_minecraft_world_phys_vec3"));
            g.check("the payload a Vec3", ctx -> state(ctx, "Rest").requiredEventToEnter.payloadStruct == Vec3.class)
                    .waitUntil(
                            "its row made again for it",
                            ctx -> ctx.exists("#es_st_payload_state")
                                    && !EsUiTest.textOf(ctx.el("#es_st_payload_pick_state")
                                                    .element())
                                            .contains("None"));
            clickInDetailsElement(g, "open the payload's fields", ctx -> ((ConfiguratorGroup)
                            ctx.el("#es_st_payload_state").element())
                    .label);
            g.waitUntil("its public fields, each OUT", ctx -> {
                        UIElement payload = ctx.el("#es_st_payload_state").element();
                        return hasText(payload, "X")
                                && hasText(payload, "Y")
                                && hasText(payload, "Z")
                                && hasText(payload, "OUT");
                    })
                    .check(
                            "a number has nothing under it: a plain row",
                            ctx -> childGroup(ctx.el("#es_st_payload_state").element(), "X") == null)
                    .screenshot("st_07_payload");
            clickInDetails(g, "pick the payload again", ctx -> "#es_st_payload_pick_state");
            g.waitUntil("the type list", ctx -> ctx.exists("#es_st_type_pick_none"));
            EsUiTest.doubleClick(g, "pick None", EsUiTest.at("#es_st_type_pick_none"));
            g.check("no payload", ctx -> state(ctx, "Rest").requiredEventToEnter.payloadStruct == null)
                    .waitUntil(
                            "Required Event To Enter shown", ctx -> toggleRow(ctx, "Required Event To Enter") != null);
            clickInDetailsElement(
                    g,
                    "switch Required Event To Enter off",
                    ctx -> toggleRow(ctx, "Required Event To Enter").toggle.toggleButton);
            g.check("off", ctx -> !state(ctx, "Rest").hasRequiredEventToEnter);
        });
        s.group("a transition's On Event payload: a float picked is held as a Float", g -> {
            // set while Chase is not shown: selecting it then builds its rows for the trigger
            g.step("Chase's first transition on an event", ctx -> {
                StateTreeEditorTransition transition =
                        state(ctx, "Chase").transitions.getFirst();
                ctx.put(CHASE_TRIGGER, transition.trigger);
                view(ctx)
                        .edit(
                                "es.state_tree.editor.undo.set_property",
                                () -> StateTreeEditorOps.setTrigger(transition, TransitionTrigger.ON_EVENT));
            });
            EsUiTest.clickPoint(g, "select Chase", ctx -> center(ctx, state(ctx, "Chase")));
            g.waitUntil(
                    "its Payload Struct row",
                    ctx -> ctx.exists("#es_st_payload_pick_transition_"
                            + state(ctx, "Chase").transitions.getFirst().id));
            clickInDetails(
                    g,
                    "pick its payload",
                    ctx -> "#es_st_payload_pick_transition_"
                            + state(ctx, "Chase").transitions.getFirst().id);
            g.waitUntil("the type list", ctx -> ctx.exists("#es_st_type_pick_none"))
                    .typeInto("#es_st_type_search", "float")
                    .waitUntil("Float found", ctx -> ctx.exists("#es_st_type_found_float"));
            EsUiTest.doubleClick(g, "pick it", EsUiTest.at("#es_st_type_found_float"));
            g.check(
                            "the payload the boxed Float: a payload is an object",
                            ctx -> state(ctx, "Chase").transitions.getFirst().requiredEvent.payloadStruct
                                    == Float.class)
                    // the type list's name for it, as the parameters' type button says
                    .waitUntil(
                            "its row says float",
                            ctx -> ctx.exists("#es_st_payload_pick_transition_"
                                            + state(ctx, "Chase").transitions.getFirst().id)
                                    && EsUiTest.textOf(ctx.el("#es_st_payload_pick_transition_"
                                                            + state(ctx, "Chase")
                                                                    .transitions
                                                                    .getFirst()
                                                                    .id)
                                                    .element())
                                            .contains("float"));
            EsUiTest.clickPoint(g, "select Chase", ctx -> center(ctx, state(ctx, "Chase")));
            g.key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                    .check(
                            "undone: no payload",
                            ctx -> state(ctx, "Chase").transitions.getFirst().requiredEvent.payloadStruct == null)
                    .key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                    .check("and its trigger as it was", ctx -> Integer.valueOf(
                                    state(ctx, "Chase").transitions.getFirst().trigger)
                            .equals(ctx.get(CHASE_TRIGGER)));
        });
        s.group(
                "Theme: a colour added is grey and nameless; one deleted takes its states to the default; none left gets it back",
                g -> {
                    clickInDetails(g, "open Theme", ctx -> "#es_st_theme");
                    g.waitUntil(
                            "its Colors open",
                            ctx -> ctx.exists("#es_st_add_color")
                                    && ctx.el("#es_st_add_color").element().getSizeWidth() > 0);
                    clickInDetails(g, "+ on Colors", ctx -> "#es_st_add_color");
                    g.check(
                                    "a second colour: grey, no name",
                                    ctx -> data(ctx).colors.size() == 2
                                            && data(ctx).colors.get(1).rgb == 0xAAAAAA
                                            && data(ctx).colors.get(1).name.isEmpty())
                            .waitUntil(
                                    "Rest's Color row offers it",
                                    ctx -> colorRow(ctx) != null
                                            && colorRow(ctx)
                                                            .selector
                                                            .getCandidates()
                                                            .size()
                                                    == 2)
                            .waitUntil(
                                    "its name field came up",
                                    ctx -> ctx.exists("#es_st_color_name_"
                                            + data(ctx).colors.get(1).id));
                    clickInDetails(
                            g,
                            "its name field",
                            ctx -> "#es_st_color_name_" + data(ctx).colors.get(1).id);
                    g.key(GLFW.GLFW_KEY_A, GLFW.GLFW_MOD_CONTROL)
                            .key(GLFW.GLFW_KEY_BACKSPACE)
                            .type("Danger")
                            .key(GLFW.GLFW_KEY_ENTER)
                            .check("named Danger", ctx -> "Danger"
                                    .equals(data(ctx).colors.get(1).name));
                    g.step("draw Rest in it", ctx -> {
                        StateTreeEditorState rest = state(ctx, "Rest");
                        UUID danger = data(ctx).colors.get(1).id;
                        view(ctx).edit("es.state_tree.editor.undo.set_property", () -> rest.colorRef = danger);
                    });
                    clickInDetails(
                            g,
                            "its menu",
                            ctx -> "#es_st_color_menu_" + data(ctx).colors.get(1).id);
                    g.waitUntil("its menu open", ctx -> menuSays(ctx).contains("Delete"));
                    clickMenuEntry(g, "Delete", "Delete");
                    g.check(
                            "deleted; Rest drawn in the default",
                            ctx -> data(ctx).colors.size() == 1
                                    && state(ctx, "Rest").colorRef.equals(StateTreeEditorColor.DEFAULT_ID));
                    EsUiTest.clickPoint(g, "select Rest", ctx -> center(ctx, state(ctx, "Rest")));
                    g.key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                            .check(
                                    "undone: Danger back, Rest in it",
                                    ctx -> data(ctx).colors.size() == 2
                                            && state(ctx, "Rest")
                                                    .colorRef
                                                    .equals(data(ctx).colors.get(1).id));
                    g.waitUntil(
                            "Colors shown again",
                            ctx -> ctx.exists("#es_st_empty_colors")
                                    && ctx.el("#es_st_empty_colors").element().getSizeWidth() > 0);
                    clickInDetails(g, "empty Colors", ctx -> "#es_st_empty_colors");
                    g.check(
                            "the default alone, back; Rest in it",
                            ctx -> data(ctx).colors.equals(List.of(StateTreeEditorColor.defaultColor()))
                                    && state(ctx, "Rest").colorRef.equals(StateTreeEditorColor.DEFAULT_ID));
                });

        // ---- bindings ----
        s.group(
                "a binding: the button's menu lists the sources by section, a pick binds and folds the value, Remove takes it away",
                g -> {
                    g.step("give the tree a Wait parameter", ctx -> view(ctx)
                            .edit(
                                    "es.state_tree.editor.undo.add_property",
                                    () -> data(ctx).rootParameters.add("Wait", float.class)));
                    EsUiTest.clickPoint(g, "select Rest", ctx -> center(ctx, state(ctx, "Rest")));
                    g.waitUntil(
                                    "the first Delay's Duration has its binding button",
                                    ctx -> ctx.exists(bindButton(ctx, delay(ctx, 0))))
                            .check(
                                    "an Input of the Debug Text has one too",
                                    ctx -> ctx.exists("#es_st_bind_"
                                            + key(new PropertyBindingPath(
                                                    task(ctx, 0).id,
                                                    List.of(new PropertyBindingPath.Segment("referenceActor", -1))))))
                            .check(
                                    "a node's own setting has none",
                                    ctx -> !ctx.exists("#es_st_bind_"
                                            + key(new PropertyBindingPath(
                                                    task(ctx, 0).nodeId(),
                                                    List.of(new PropertyBindingPath.Segment("text", -1))))))
                            .check(
                                    "a state's parameter has one",
                                    ctx -> ctx.exists("#es_st_bind_"
                                            + key(new PropertyBindingPath(
                                                    state(ctx, "Rest").parametersId,
                                                    List.of(new PropertyBindingPath.Segment("NewProperty", -1))))));
                    clickInDetails(g, "open the Duration's binding menu", ctx -> bindButton(ctx, delay(ctx, 0)));
                    g.waitUntil(
                                    "the menu: Global first, the tree's parameters in it",
                                    ctx -> ctx.exists("#es_st_bind_pick_heading_section_0")
                                            && ctx.exists("#es_st_bind_pick_struct_" + data(ctx).rootParametersId))
                            .check("nothing bound: no Remove Binding", ctx -> !ctx.exists("#es_st_bind_pick_remove"))
                            .typeInto("#es_st_bind_search", "wait")
                            .waitUntil(
                                    "Wait found",
                                    ctx -> ctx.exists(
                                            "#es_st_bind_found_member_" + data(ctx).rootParametersId + "_Wait"));
                    EsUiTest.doubleClick(
                            g,
                            "pick it",
                            ctx -> center(ctx, "#es_st_bind_found_member_" + data(ctx).rootParametersId + "_Wait"));
                    g.check("the Duration bound to Parameters.Wait", ctx -> {
                                StateTreeEditorPropertyBinding binding =
                                        StateTreeEditorBindings.at(data(ctx), duration(ctx, 0));
                                return binding != null
                                        && binding.sourcePath()
                                                .equals(new PropertyBindingPath(
                                                        data(ctx).rootParametersId,
                                                        List.of(new PropertyBindingPath.Segment("Wait", -1))));
                            })
                            .waitUntil(
                                    "the button says so and the value is folded away",
                                    ctx -> ctx.exists(bindButton(ctx, delay(ctx, 0)))
                                            && EsUiTest.textOf(ctx.el(bindButton(ctx, delay(ctx, 0)))
                                                            .element())
                                                    .contains("Parameters.Wait")
                                            && !bindRow(ctx, delay(ctx, 0))
                                                    .inlineContainer
                                                    .isDisplayed())
                            .screenshot("st_08_binding");
                    EsUiTest.clickPoint(g, "select Rest", ctx -> center(ctx, state(ctx, "Rest")));
                    g.key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                            .check(
                                    "undone: unbound",
                                    ctx -> StateTreeEditorBindings.at(data(ctx), duration(ctx, 0)) == null)
                            .key(GLFW.GLFW_KEY_Y, GLFW.GLFW_MOD_CONTROL)
                            .check(
                                    "redone: bound",
                                    ctx -> StateTreeEditorBindings.at(data(ctx), duration(ctx, 0)) != null)
                            .waitUntil("its button back", ctx -> ctx.exists(bindButton(ctx, delay(ctx, 0))));
                    clickInDetails(g, "open the menu again", ctx -> bindButton(ctx, delay(ctx, 0)));
                    g.waitUntil("Remove Binding there now", ctx -> ctx.exists("#es_st_bind_pick_remove"));
                    EsUiTest.doubleClick(g, "Remove Binding", EsUiTest.at("#es_st_bind_pick_remove"));
                    g.check("unbound", ctx -> StateTreeEditorBindings.at(data(ctx), duration(ctx, 0)) == null)
                            .waitUntil(
                                    "the value shown again",
                                    ctx -> ctx.exists(bindButton(ctx, delay(ctx, 0)))
                                            && bindRow(ctx, delay(ctx, 0))
                                                    .inlineContainer
                                                    .isDisplayed());
                });
        s.group(
                "Promote to Parameter makes a parameter of the property's type and value; a binding copies, pastes and resets",
                g -> {
                    clickInDetails(g, "open the Duration's binding menu", ctx -> bindButton(ctx, delay(ctx, 0)));
                    g.waitUntil(
                            "Promote to Parameter, a destination per section",
                            ctx -> ctx.exists("#es_st_bind_pick_destination_" + data(ctx).rootParametersId));
                    EsUiTest.doubleClick(
                            g,
                            "promote into the tree's parameters",
                            ctx -> center(ctx, "#es_st_bind_pick_destination_" + data(ctx).rootParametersId));
                    g.check(
                                    "a float parameter named after the field, holding its 1.0",
                                    ctx -> StateTreePropertyType.of(float.class)
                                                    .equals(data(ctx)
                                                            .rootParameters
                                                            .typeOf("duration"))
                                            && Float.valueOf(1f)
                                                    .equals(data(ctx)
                                                            .rootParameters
                                                            .get("duration")))
                            .check("and the Duration bound to it", ctx -> {
                                StateTreeEditorPropertyBinding binding =
                                        StateTreeEditorBindings.at(data(ctx), duration(ctx, 0));
                                return binding != null
                                        && binding.sourcePath()
                                                .equals(new PropertyBindingPath(
                                                        data(ctx).rootParametersId,
                                                        List.of(new PropertyBindingPath.Segment("duration", -1))));
                            })
                            .waitUntil("its button back", ctx -> ctx.exists(bindButton(ctx, delay(ctx, 0))))
                            .waitUntil(
                                    "Asset Details shows the new parameter",
                                    ctx -> ctx.exists("#es_st_parameter_root_duration"));
                    EsUiTest.rightClickPoint(
                            g,
                            "right-click the bound Duration's name",
                            ctx -> centerOf(bindRow(ctx, delay(ctx, 0)).label));
                    g.waitUntil("Copy Binding offered", ctx -> menuSays(ctx).contains("Copy Binding"));
                    clickMenuEntry(g, "Copy Binding", "Copy Binding");
                    scrollDetailsTo(g, "bring the second Delay into view", ctx -> bindButton(ctx, delay(ctx, 1)));
                    EsUiTest.rightClickPoint(
                            g,
                            "right-click the second Delay's Duration",
                            ctx -> centerOf(bindRow(ctx, delay(ctx, 1)).label));
                    g.waitUntil("Paste Binding offered", ctx -> menuSays(ctx).contains("Paste Binding"));
                    clickMenuEntry(g, "Paste Binding", "Paste Binding");
                    g.check("the second Delay bound to the same parameter", ctx -> {
                        StateTreeEditorPropertyBinding binding =
                                StateTreeEditorBindings.at(data(ctx), duration(ctx, 1));
                        return binding != null
                                && binding.sourcePath()
                                        .segments()
                                        .getFirst()
                                        .name()
                                        .equals("duration");
                    });
                    g.waitUntil(
                            "the Debug Text's Bindable Text has its button",
                            ctx -> ctx.exists("#es_st_bind_" + key(bindableText(ctx))));
                    scrollDetailsTo(g, "bring it into view", ctx -> "#es_st_bind_" + key(bindableText(ctx)));
                    EsUiTest.rightClickPoint(
                            g,
                            "right-click the Debug Text's Bindable Text",
                            ctx -> centerOf(((Configurator) ctx.el("#es_st_bind_" + key(bindableText(ctx)))
                                            .element()
                                            .getParent()
                                            .getParent())
                                    .label));
                    g.waitUntil("Paste Binding offered", ctx -> menuSays(ctx).contains("Paste Binding"));
                    clickMenuEntry(g, "Paste Binding", "Paste Binding");
                    g.waitUntil(
                                    "a float into a string: refused, as Unreal's",
                                    ctx -> dialogSays(ctx, "is not compatible with Target Property"))
                            .check(
                                    "not bound",
                                    ctx -> StateTreeEditorBindings.at(data(ctx), bindableText(ctx)) == null);
                    closeDialogs(g);
                    clickInDetails(
                            g, "the second Delay's reset arrow", ctx -> "#es_st_bind_reset_" + key(duration(ctx, 1)));
                    g.check(
                            "its binding gone, the first's kept",
                            ctx -> StateTreeEditorBindings.at(data(ctx), duration(ctx, 1)) == null
                                    && StateTreeEditorBindings.at(data(ctx), duration(ctx, 0)) != null);
                    EsUiTest.clickPoint(g, "select Rest", ctx -> center(ctx, state(ctx, "Rest")));
                    g.key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                            .check(
                                    "undone: bound again",
                                    ctx -> StateTreeEditorBindings.at(data(ctx), duration(ctx, 1)) != null)
                            .key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                            .check(
                                    "the paste undone",
                                    ctx -> StateTreeEditorBindings.at(data(ctx), duration(ctx, 1)) == null)
                            .key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                            .check(
                                    "the promotion undone in one step: parameter and binding",
                                    ctx -> !data(ctx).rootParameters.has("duration")
                                            && StateTreeEditorBindings.at(data(ctx), duration(ctx, 0)) == null)
                            .waitUntil(
                                    "and Asset Details without it",
                                    ctx -> !ctx.exists("#es_st_parameter_root_duration"));
                });
        s.group(
                "a property function: the menu's last section offers what fits; picked, its inputs come under the row, each "
                        + "bound as any row is — a function in a function; Copy and Paste give the row pasted onto a copy of its own",
                g -> {
                    clickInDetails(g, "open the Duration's binding menu", ctx -> bindButton(ctx, delay(ctx, 0)));
                    g.waitUntil(
                                    "the Property Functions section",
                                    ctx -> ctx.exists("#es_st_bind_pick_heading_functions"))
                            .typeInto("#es_st_bind_search", "add")
                            .waitUntil("Add found", ctx -> ctx.exists("#es_st_bind_found_function_es_add_float"));
                    EsUiTest.doubleClick(g, "pick it", ctx -> center(ctx, "#es_st_bind_found_function_es_add_float"));
                    g.check(
                                    "the Duration worked out by a new Add",
                                    ctx -> function(ctx, duration(ctx, 0))
                                            instanceof StateTreePropertyFunctions.AddFloat)
                            .waitUntil(
                                    "its button says what the Add works out; its inputs under it, each with a button",
                                    ctx -> ctx.exists(bindButton(ctx, delay(ctx, 0)))
                                            && EsUiTest.textOf(ctx.el(bindButton(ctx, delay(ctx, 0)))
                                                            .element())
                                                    .contains("(0 + 0)")
                                            && ctx.exists(functionInputButton(ctx, duration(ctx, 0), "left"))
                                            && ctx.exists(functionInputButton(ctx, duration(ctx, 0), "right")))
                            .check(
                                    "its Result not shown",
                                    ctx -> !ctx.exists(functionInputButton(ctx, duration(ctx, 0), "result")));
                    clickInDetails(
                            g,
                            "open its Left's binding menu",
                            ctx -> functionInputButton(ctx, duration(ctx, 0), "left"));
                    g.waitUntil("the menu open", ctx -> ctx.exists("#es_st_bind_search"))
                            .typeInto("#es_st_bind_search", "multiply")
                            .waitUntil(
                                    "Multiply found",
                                    ctx -> ctx.exists("#es_st_bind_found_function_es_multiply_float"));
                    EsUiTest.doubleClick(
                            g, "pick it", ctx -> center(ctx, "#es_st_bind_found_function_es_multiply_float"));
                    g.check(
                                    "the Add's Left worked out by a Multiply",
                                    ctx -> function(ctx, functionInput(ctx, duration(ctx, 0), "left"))
                                            instanceof StateTreePropertyFunctions.MultiplyFloat)
                            .waitUntil(
                                    "the Duration's button says both",
                                    ctx -> ctx.exists(bindButton(ctx, delay(ctx, 0)))
                                            && EsUiTest.textOf(ctx.el(bindButton(ctx, delay(ctx, 0)))
                                                            .element())
                                                    .contains("((0 * 0) + 0)"))
                            .screenshot("st_09_property_function");
                    EsUiTest.rightClickPoint(
                            g,
                            "right-click the bound Duration's name",
                            ctx -> centerOf(bindRow(ctx, delay(ctx, 0)).label));
                    g.waitUntil("Copy Binding offered", ctx -> menuSays(ctx).contains("Copy Binding"));
                    clickMenuEntry(g, "Copy Binding", "Copy Binding");
                    scrollDetailsTo(g, "bring the second Delay into view", ctx -> bindButton(ctx, delay(ctx, 1)));
                    EsUiTest.rightClickPoint(
                            g,
                            "right-click the second Delay's Duration",
                            ctx -> centerOf(bindRow(ctx, delay(ctx, 1)).label));
                    g.waitUntil("Paste Binding offered", ctx -> menuSays(ctx).contains("Paste Binding"));
                    clickMenuEntry(g, "Paste Binding", "Paste Binding");
                    g.check("the second Duration worked out by an Add of its own, a Multiply of its own in it", ctx -> {
                        StateTreeEditorPropertyBinding first = StateTreeEditorBindings.at(data(ctx), duration(ctx, 0));
                        StateTreeEditorPropertyBinding second = StateTreeEditorBindings.at(data(ctx), duration(ctx, 1));
                        return first != null
                                && second != null
                                && second.function() != null
                                && second.function().getNode() instanceof StateTreePropertyFunctions.AddFloat
                                && !second.function().id.equals(first.function().id)
                                && function(ctx, functionInput(ctx, duration(ctx, 1), "left"))
                                        instanceof StateTreePropertyFunctions.MultiplyFloat
                                && !functionInput(ctx, duration(ctx, 1), "left")
                                        .equals(functionInput(ctx, duration(ctx, 0), "left"));
                    });
                    EsUiTest.clickPoint(g, "select Rest", ctx -> center(ctx, state(ctx, "Rest")));
                    g.key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                            .check(
                                    "the paste undone",
                                    ctx -> StateTreeEditorBindings.at(data(ctx), duration(ctx, 1)) == null)
                            .key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                            .check(
                                    "the Multiply undone",
                                    ctx -> StateTreeEditorBindings.at(
                                                    data(ctx), functionInput(ctx, duration(ctx, 0), "left"))
                                            == null)
                            .key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                            .check(
                                    "the Add undone: nothing bound",
                                    ctx -> StateTreeEditorBindings.at(data(ctx), duration(ctx, 0)) == null
                                            && data(ctx).bindings.stream().noneMatch(b -> b.function() != null));
                    g.step(
                            "as a file written by hand could have it: an Add on the Duration whose Left is bound into itself",
                            ctx -> view(ctx).edit("es.state_tree.editor.undo.set_binding", () -> {
                                StateTreeEditorNode<StateTreePropertyFunctions.AddFloat> add = data(ctx)
                                        .addFunctionBinding(
                                                new StateTreePropertyFunctions.AddFloat(), duration(ctx, 0));
                                data(ctx)
                                        .bindings
                                        .add(new StateTreeEditorPropertyBinding(
                                                new PropertyBindingPath(
                                                        add.id, List.of(new PropertyBindingPath.Segment("result", -1))),
                                                new PropertyBindingPath(
                                                        add.id, List.of(new PropertyBindingPath.Segment("left", -1))),
                                                false,
                                                add));
                            }));
                    EsUiTest.clickPoint(g, "select Chase", ctx -> center(ctx, state(ctx, "Chase")));
                    EsUiTest.clickPoint(
                            g, "select Rest: its Details made again", ctx -> center(ctx, state(ctx, "Rest")));
                    g.waitUntil(
                                    "Details made, the Add's rows there once",
                                    ctx -> ctx.exists(bindButton(ctx, delay(ctx, 0)))
                                            && EsUiTest.descendantsWithIdPrefix(view(ctx), "es_st_function_")
                                                            .size()
                                                    == 1)
                            .key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                            .check("undone", ctx -> data(ctx).bindings.stream().noneMatch(b -> b.function() != null));
                });
        s.group(
                "a list's elements bind one by one: each its own button, its value's right click its menu; a source list's "
                        + "element picked by its index",
                g -> {
                    g.step(
                            "give the tree a list Waits of 1, 2, 3 and Rest's NewProperty a list of one float",
                            ctx -> view(ctx).edit("es.state_tree.editor.undo.add_property", () -> {
                                data(ctx).rootParameters.add("Waits", StateTreePropertyType.listOf(Float.class));
                                data(ctx).rootParameters.set("Waits", new ArrayList<>(List.of(1f, 2f, 3f)));
                                StateTreeEditorOps.retypeParameter(
                                        state(ctx, "Rest").parameters,
                                        "NewProperty",
                                        StateTreePropertyType.listOf(Float.class));
                                state(ctx, "Rest").parameters.set("NewProperty", new ArrayList<>(List.of(0f)));
                            }));
                    // shown again for the new type: a change made outside Details shows when the state is selected
                    // again
                    EsUiTest.clickPoint(g, "select Chase", ctx -> center(ctx, state(ctx, "Chase")));
                    EsUiTest.clickPoint(g, "select Rest", ctx -> center(ctx, state(ctx, "Rest")));
                    g.waitUntil(
                                    "Rest's list parameter's row",
                                    ctx -> ctx.exists("#es_st_parameter_value_state_NewProperty")
                                            && ctx.el("#es_st_parameter_value_state_NewProperty")
                                                            .element()
                                                    instanceof ArrayConfiguratorGroup<?>)
                            .step("open it", ctx -> ((ArrayConfiguratorGroup<?>)
                                            ctx.el("#es_st_parameter_value_state_NewProperty")
                                                    .element())
                                    .setCollapse(false))
                            .waitUntil(
                                    "its element has a binding button of its own",
                                    ctx -> ctx.exists(elementButton(ctx, 0))
                                            && ctx.el(elementButton(ctx, 0))
                                                            .element()
                                                            .getSizeWidth()
                                                    > 0)
                            .check("as the list has", ctx -> ctx.exists("#es_st_bind_" + key(restList(ctx, -1))));
                    scrollDetailsTo(g, "bring the element into view", ctx -> elementButton(ctx, 0));
                    EsUiTest.rightClickPoint(
                            g, "right-click the element's value", ctx -> centerOf(elementRow(ctx, 0).inner));
                    g.waitUntil(
                            "its menu has Copy Binding and Paste Binding: the element's row is one row",
                            ctx -> menuSays(ctx).contains("Copy Binding")
                                    && menuSays(ctx).contains("Paste Binding"));
                    closeMenus(g);
                    clickInDetails(g, "open the element's binding menu", ctx -> elementButton(ctx, 0));
                    g.waitUntil("the menu open", ctx -> ctx.exists("#es_st_bind_search"))
                            .typeInto("#es_st_bind_search", "waits")
                            .waitUntil(
                                    "Waits found, its element row with an index box",
                                    ctx -> ctx.exists("#es_st_bind_found_index_element_" + data(ctx).rootParametersId
                                            + "_Waits"));
                    EsUiTest.clickPoint(
                            g,
                            "into the index box",
                            ctx -> center(
                                    ctx, "#es_st_bind_found_index_element_" + data(ctx).rootParametersId + "_Waits"));
                    g.key(GLFW.GLFW_KEY_A, GLFW.GLFW_MOD_CONTROL)
                            .key(GLFW.GLFW_KEY_BACKSPACE)
                            .type("2")
                            .key(GLFW.GLFW_KEY_ENTER)
                            .check("the element bound to Waits[2]", ctx -> {
                                StateTreeEditorPropertyBinding binding =
                                        StateTreeEditorBindings.at(data(ctx), restList(ctx, 0));
                                return binding != null
                                        && binding.sourcePath()
                                                .equals(new PropertyBindingPath(
                                                        data(ctx).rootParametersId,
                                                        List.of(new PropertyBindingPath.Segment("Waits", 2))));
                            })
                            .waitUntil(
                                    "its button says so, its value folded away",
                                    ctx -> ctx.exists(elementButton(ctx, 0))
                                            && EsUiTest.textOf(ctx.el(elementButton(ctx, 0))
                                                            .element())
                                                    .contains("Waits")
                                            && !elementRow(ctx, 0)
                                                    .inlineContainer
                                                    .isDisplayed())
                            .step("the list open", ctx -> ((ArrayConfiguratorGroup<?>)
                                            ctx.el("#es_st_parameter_value_state_NewProperty")
                                                    .element())
                                    .setCollapse(false))
                            .waitUntil(
                                    "its + shown",
                                    ctx -> ((ArrayConfiguratorGroup<?>)
                                                            ctx.el("#es_st_parameter_value_state_NewProperty")
                                                                    .element())
                                                    .addButton.getSizeWidth()
                                            > 0);
                    scrollDetailsToElement(g, "bring the + into view", ctx -> ((ArrayConfiguratorGroup<?>)
                                    ctx.el("#es_st_parameter_value_state_NewProperty")
                                            .element())
                            .addButton);
                    EsUiTest.clickPoint(
                            g,
                            "the list's +",
                            ctx -> centerOf(
                                    ((ArrayConfiguratorGroup<?>) ctx.el("#es_st_parameter_value_state_NewProperty")
                                                    .element())
                                            .addButton));
                    g.waitUntil("a second element", ctx -> List.of(0f, 0f)
                                    .equals(state(ctx, "Rest").parameters.get("NewProperty")))
                            .waitUntil(
                                    "made again: the new element its own button, the first still bound",
                                    ctx -> ctx.exists(elementButton(ctx, 1))
                                            && EsUiTest.textOf(ctx.el(elementButton(ctx, 0))
                                                            .element())
                                                    .contains("Waits")
                                            && !EsUiTest.textOf(ctx.el(elementButton(ctx, 1))
                                                            .element())
                                                    .contains("Waits"));
                    EsUiTest.clickPoint(g, "select Rest", ctx -> center(ctx, state(ctx, "Rest")));
                    g.key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                            .check("the + undone", ctx -> List.of(0f)
                                    .equals(state(ctx, "Rest").parameters.get("NewProperty")))
                            .key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                            .check(
                                    "the binding undone",
                                    ctx -> StateTreeEditorBindings.at(data(ctx), restList(ctx, 0)) == null)
                            .key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                            .check(
                                    "Waits gone, NewProperty a Bool again",
                                    ctx -> !data(ctx).rootParameters.has("Waits")
                                            && state(ctx, "Rest")
                                                    .parameters
                                                    .typeOf("NewProperty")
                                                    .equals(StateTreePropertyType.of(boolean.class)))
                            // the list's row lives on a tick under a Bool: it must not read it as a list
                            .waitUntil(
                                    "its row a switch again",
                                    ctx -> ctx.exists("#es_st_parameter_value_state_NewProperty")
                                            && ctx.el("#es_st_parameter_value_state_NewProperty")
                                                            .element()
                                                    instanceof BooleanConfigurator);
                });

        // ---- F7, Ctrl+S, Save on Compile ----
        s.group("F7 compiles, Ctrl+S saves, and Save on Compile saves a good compile", g -> {
            g.step("Save on Compile: Never, remembering what it was", ctx -> {
                ctx.put(SAVE_ON_COMPILE, EditorPrefs.number(SAVE_ON_COMPILE_KEY, 0));
                EditorPrefs.setNumber(SAVE_ON_COMPILE_KEY, 0);
            });
            EsUiTest.clickPoint(g, "select Chase", ctx -> center(ctx, state(ctx, "Chase")));
            g.key(GLFW.GLFW_KEY_F7)
                    .settleMs(400)
                    .check(
                            "compiled: good",
                            ctx -> document(ctx).compileStatus() == StateTreeDocument.CompileStatus.GOOD)
                    .check("not saved by it — Save on Compile is Never", ctx -> view(ctx)
                            .isDirty());
            g.key(GLFW.GLFW_KEY_S, GLFW.GLFW_MOD_CONTROL).settleMs(400).check("Ctrl+S saved", ctx -> !view(ctx)
                    .isDirty());
            // a button acts as it is pressed: the menu it opens is under the release, so not a click on the selector
            EsUiTest.clickPoint(g, "open the compile options", EsUiTest.at("#es_state_tree_compile_options"));
            g.settleMs(300);
            EsUiTest.clickMenuLeaf(g, "On Success Only", "On Success Only");
            g.settleMs(200).check("set", ctx -> EditorPrefs.number(SAVE_ON_COMPILE_KEY, 0) == 1);
            g.step("an edit", ctx -> {
                StateTreeEditorState rest = state(ctx, "Rest");
                view(ctx).edit("es.state_tree.editor.undo.set_property", () -> rest.description = "after the save");
            });
            g.click("#es_state_tree_compile")
                    .settleMs(400)
                    .check(
                            "the good compile saved it",
                            ctx -> !view(ctx).isDirty()
                                    && document(ctx).compileStatus() == StateTreeDocument.CompileStatus.GOOD);
        });

        s.teardown("put Save on Compile back", ctx -> {
            Float was = ctx.get(SAVE_ON_COMPILE);
            if (was != null) {
                EditorPrefs.setNumber(SAVE_ON_COMPILE_KEY, was);
            }
        });
        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("take the scenario's tree back out", ctx -> {
            var provider = EsUiTest.fileProvider(StateTreeResource.INSTANCE);
            if (provider != null && ctx.get(PATH) != null) {
                provider.removeResource(ctx.get(PATH));
            }
        });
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

    private static StateTreeEditorState root(TestContext ctx) {
        return data(ctx).subTrees.getFirst();
    }

    @Nullable
    private static StateTreeEditorState selected(TestContext ctx) {
        return document(ctx).firstSelected();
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

    private static List<String> names(List<StateTreeEditorState> states) {
        return states.stream().map(state -> state.name).toList();
    }

    private static float[] center(TestContext ctx, StateTreeEditorState state) {
        return center(ctx, "#es_st_row_" + state.id);
    }

    /** The open / close arrow in front of a state's row — the first thing in the row the tree made for it. */
    private static float[] arrowOf(TestContext ctx, StateTreeEditorState state) {
        UIElement arrow = ctx.el("#es_st_row_" + state.id)
                .element()
                .getParent()
                .getChildren()
                .getFirst();
        return new float[] {
            arrow.getPositionX() + arrow.getSizeWidth() / 2f, arrow.getPositionY() + arrow.getSizeHeight() / 2f
        };
    }

    /**
     * Scrolls Details until the element is in view, then clicks it — a node low in a long list is below the fold, where a click
     * lands on whatever is drawn there. Through the scroll bar: a wheel over Details could turn a number row instead.
     */
    private static void clickInDetails(ScenarioBuilder s, String label, Function<TestContext, String> selector) {
        scrollDetailsTo(s, label + " :scroll into view", selector);
        EsUiTest.clickPoint(s, label, ctx -> center(ctx, selector.apply(ctx)));
    }

    /** {@link #clickInDetails} for an element no selector names — a row's switch. */
    private static void clickInDetailsElement(
            ScenarioBuilder s, String label, Function<TestContext, UIElement> element) {
        scrollDetailsToElement(s, label + " :scroll into view", element);
        EsUiTest.clickPoint(s, label, ctx -> centerOf(element.apply(ctx)));
    }

    /** The scroll half of {@link #clickInDetails}. */
    private static void scrollDetailsTo(ScenarioBuilder s, String label, Function<TestContext, String> selector) {
        scrollDetailsToElement(s, label, ctx -> ctx.el(selector.apply(ctx)).element());
    }

    private static void scrollDetailsToElement(
            ScenarioBuilder s, String label, Function<TestContext, UIElement> element) {
        s.step(label, ctx -> {
            UIElement target = element.apply(ctx);
            ScrollerView scroller = null;
            for (UIElement at = target.getParent(); at != null && scroller == null; at = at.getParent()) {
                if (at instanceof ScrollerView view) {
                    scroller = view;
                }
            }
            ctx.require("it is in a scroller", scroller != null);
            float left = scroller.viewPort.getPositionX();
            ctx.require(
                    "it is across the pane's width, not pushed off its side",
                    target.getPositionX() >= left - 0.5f
                            && target.getPositionX() + target.getSizeWidth()
                                    <= left + scroller.viewPort.getSizeWidth() + 0.5f);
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
    }

    /** Whether the top of what {@code selector} names — a node's or a transition's header — is in Details' view. */
    private static boolean inDetailsView(TestContext ctx, String selector) {
        if (!ctx.exists(selector)) {
            return false;
        }
        UIElement element = ctx.el(selector).element();
        ScrollerView scroller = null;
        for (UIElement at = element.getParent(); at != null && scroller == null; at = at.getParent()) {
            if (at instanceof ScrollerView view) {
                scroller = view;
            }
        }
        if (scroller == null) {
            return false;
        }
        float top = scroller.viewPort.getPositionY();
        float bottom = top + scroller.viewPort.getSizeHeight();
        float header = Math.min(element.getSizeHeight(), 14);
        ctx.log(selector + " at " + element.getPositionY() + " in view " + top + ".." + bottom);
        return element.getSizeHeight() > 0
                && element.getPositionY() >= top - 0.5f
                && element.getPositionY() + header <= bottom + 0.5f;
    }

    /** A node's "⋯" in Details clicked, waited for its menu. */
    private static void nodeMenu(ScenarioBuilder s, String label, Function<TestContext, StateTreeEditorNode<?>> node) {
        clickInDetails(s, label, ctx -> "#es_st_node_menu_" + node.apply(ctx).id);
        s.waitUntil(label + " :open", ctx -> !menuSays(ctx).isEmpty());
    }

    /** What the open menus' entries say. */
    private static List<String> menuSays(TestContext ctx) {
        List<String> said = new ArrayList<>();
        for (var ref : ctx.query().select(".__menu_leaf-node__").list()) {
            said.add(EsUiTest.textOf(ref.element()));
        }
        return said;
    }

    /** {@link EsUiTest#clickMenuLeaf} for the entry saying exactly {@code text} — "Delete" beside "Delete All". */
    private static void clickMenuEntry(ScenarioBuilder s, String label, String text) {
        float[] at = new float[2];
        s.step(label + " :aim", ctx -> {
            List<UIElement> hit = new ArrayList<>();
            for (var ref : ctx.query().select(".__menu_leaf-node__").list()) {
                if (EsUiTest.textOf(ref.element()).equals(text)) {
                    hit.add(ref.element());
                }
            }
            ctx.require("exactly one entry says '" + text + "' (menu: " + menuSays(ctx) + ")", hit.size() == 1);
            UIElement element = hit.getFirst();
            at[0] = element.getPositionX() + element.getSizeWidth() / 2f;
            at[1] = element.getPositionY() + element.getSizeHeight() / 2f;
            ctx.input().moveTo(at[0], at[1]);
        });
        s.step(label, ctx -> {
            ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_LEFT);
            ctx.input().mouseUp(at[0], at[1], Keys.MOUSE_LEFT);
        });
    }

    /** Rest's Delay {@code n}. */
    private static StateTreeEditorNode<?> delay(TestContext ctx, int n) {
        List<StateTreeEditorNode<?>> delays = state(ctx, "Rest").tasks.stream()
                .filter(task -> task.getNode() instanceof StateTreeDelayTask)
                .toList();
        ctx.require("Rest has a Delay " + n, n < delays.size());
        return delays.get(n);
    }

    /** The Duration of Rest's Delay {@code n}, as a binding names it. */
    private static PropertyBindingPath duration(TestContext ctx, int n) {
        return new PropertyBindingPath(delay(ctx, n).id, List.of(new PropertyBindingPath.Segment("duration", -1)));
    }

    /** The Bindable Text of Rest's first task, a Debug Text. */
    private static PropertyBindingPath bindableText(TestContext ctx) {
        return new PropertyBindingPath(task(ctx, 0).id, List.of(new PropertyBindingPath.Segment("bindableText", -1)));
    }

    /** A path as the binding column's ids carry it. */
    private static String key(PropertyBindingPath path) {
        return path.structId() + "_"
                + path.toString().replace('.', '_').replace('[', '_').replace(']', '_');
    }

    /** The binding button of a Delay's Duration. */
    private static String bindButton(TestContext ctx, StateTreeEditorNode<?> delay) {
        return "#es_st_bind_"
                + key(new PropertyBindingPath(delay.id, List.of(new PropertyBindingPath.Segment("duration", -1))));
    }

    /** The property function {@code target} is worked out by, or null. */
    @Nullable
    private static Object function(TestContext ctx, PropertyBindingPath target) {
        StateTreeEditorPropertyBinding binding = StateTreeEditorBindings.at(data(ctx), target);
        return binding == null || binding.function() == null
                ? null
                : binding.function().getNode();
    }

    /** The input {@code name} of the function {@code target} is worked out by. */
    private static PropertyBindingPath functionInput(TestContext ctx, PropertyBindingPath target, String name) {
        StateTreeEditorPropertyBinding binding = StateTreeEditorBindings.at(data(ctx), target);
        UUID function = binding == null || binding.function() == null ? new UUID(0, 0) : binding.function().id;
        return new PropertyBindingPath(function, List.of(new PropertyBindingPath.Segment(name, -1)));
    }

    /** The binding button of that input's row. */
    private static String functionInputButton(TestContext ctx, PropertyBindingPath target, String name) {
        return "#es_st_bind_" + key(functionInput(ctx, target, name));
    }

    /** The row a Delay's Duration's binding button is on. */
    private static Configurator bindRow(TestContext ctx, StateTreeEditorNode<?> delay) {
        return (Configurator)
                ctx.el(bindButton(ctx, delay)).element().getParent().getParent();
    }

    /** Rest's NewProperty, its element {@code index} — the list itself for -1. */
    private static PropertyBindingPath restList(TestContext ctx, int index) {
        return new PropertyBindingPath(
                state(ctx, "Rest").parametersId, List.of(new PropertyBindingPath.Segment("NewProperty", index)));
    }

    /** The binding button of Rest's NewProperty's element {@code index}. */
    private static String elementButton(TestContext ctx, int index) {
        return "#es_st_bind_" + key(restList(ctx, index));
    }

    /** The row of Rest's NewProperty's element {@code index}. */
    private static ArrayConfiguratorGroup<?>.ItemConfigurator elementRow(TestContext ctx, int index) {
        return (ArrayConfiguratorGroup<?>.ItemConfigurator)
                ctx.el(elementButton(ctx, index)).element().getParent().getParent();
    }

    /** {@link #clickMenuEntry} for the open menus' entry {@code index} — one whose words are not known beforehand. */
    private static void clickMenuEntryAt(ScenarioBuilder s, String label, int index) {
        float[] at = new float[2];
        s.step(label + " :aim", ctx -> {
            var leaves = ctx.query().select(".__menu_leaf-node__").list();
            ctx.require("the menu has an entry " + index + " (menu: " + menuSays(ctx) + ")", index < leaves.size());
            System.arraycopy(centerOf(leaves.get(index).element()), 0, at, 0, 2);
            ctx.input().moveTo(at[0], at[1]);
        });
        s.step(label, ctx -> {
            ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_LEFT);
            ctx.input().mouseUp(at[0], at[1], Keys.MOUSE_LEFT);
        });
    }

    private static float[] centerOf(UIElement element) {
        return new float[] {
            element.getPositionX() + element.getSizeWidth() / 2f, element.getPositionY() + element.getSizeHeight() / 2f
        };
    }

    private static List<String> paramNames(StateTreePropertyBag bag) {
        return bag.entries().stream().map(StateTreePropertyBag.Entry::name).toList();
    }

    /** The shown switch row labelled {@code label} in the editor, or null. */
    @Nullable
    private static BooleanConfigurator toggleRow(TestContext ctx, String label) {
        List<BooleanConfigurator> rows = new ArrayList<>();
        collect(view(ctx), BooleanConfigurator.class, rows);
        for (BooleanConfigurator row : rows) {
            if (label.equals(row.getLabel().getString()) && row.getSizeWidth() > 0) {
                return row;
            }
        }
        return null;
    }

    /** The group labelled {@code label} under {@code root}, or null. */
    @Nullable
    private static ConfiguratorGroup childGroup(UIElement root, String label) {
        List<ConfiguratorGroup> groups = new ArrayList<>();
        collect(root, ConfiguratorGroup.class, groups);
        for (ConfiguratorGroup group : groups) {
            if (label.equals(group.getLabel().getString())) {
                return group;
            }
        }
        return null;
    }

    /** Details' Color row: the dropdown offering the default colour. */
    @Nullable
    private static SelectorConfigurator<?> colorRow(TestContext ctx) {
        List<SelectorConfigurator<?>> rows = new ArrayList<>();
        collect(view(ctx), SelectorConfigurator.class, rows);
        for (SelectorConfigurator<?> row : rows) {
            if (row.selector.getCandidates().contains(StateTreeEditorColor.DEFAULT_ID) && row.getSizeWidth() > 0) {
                return row;
            }
        }
        return null;
    }

    private static boolean dialogSays(TestContext ctx, String text) {
        return ctx.query().type(Dialog.class).list().stream()
                .anyMatch(dialog -> EsUiTest.textOf(dialog.element()).contains(text));
    }

    private static void closeMenus(ScenarioBuilder s) {
        s.step("close the menu", ctx -> {
            for (var menu : ctx.query().type(Menu.class).list()) {
                ((Menu<?, ?>) menu.element()).close();
            }
        });
        s.waitUntil("the menu gone", ctx -> menuSays(ctx).isEmpty());
    }

    private static void closeDialogs(ScenarioBuilder s) {
        s.step("close the notice", ctx -> {
            for (var dialog : ctx.query().type(Dialog.class).list()) {
                ((Dialog) dialog.element()).close();
            }
        });
        s.waitUntil(
                "the notice gone", ctx -> ctx.query().type(Dialog.class).list().isEmpty());
    }

    /** A node's header in Details — what it says beside its rows. */
    private static UIElement header(TestContext ctx, StateTreeEditorNode<?> node) {
        return ((ConfiguratorGroup) ctx.el("#es_st_node_" + node.id).element()).lineContainer;
    }

    /** A node's number row labelled {@code label} in Details, or null. */
    @Nullable
    private static NumberConfigurator numberRow(TestContext ctx, StateTreeEditorNode<?> node, String label) {
        if (!ctx.exists("#es_st_node_" + node.id)) {
            return null;
        }
        List<NumberConfigurator> rows = new ArrayList<>();
        collect(ctx.el("#es_st_node_" + node.id).element(), NumberConfigurator.class, rows);
        for (NumberConfigurator row : rows) {
            if (label.equals(row.getLabel().getString())) {
                return row;
            }
        }
        return null;
    }

    /** Whether some text under {@code root} says exactly {@code text}. */
    private static boolean hasText(UIElement root, String text) {
        if (root instanceof TextElement element && text.equals(element.getText().getString())) {
            return true;
        }
        for (UIElement child : root.getChildren()) {
            if (hasText(child, text)) {
                return true;
            }
        }
        return false;
    }

    /** The scroller Details shows the selected state in. */
    private static ScrollerView detailsScroller(TestContext ctx) {
        for (UIElement at = ctx.el("#es_st_add_transition").element(); at != null; at = at.getParent()) {
            if (at instanceof ScrollerView scroller) {
                return scroller;
            }
        }
        throw new IllegalStateException("Details has no scroller");
    }

    /** Details' category labelled {@code label} — for a state, its State, Enter Conditions, Tasks, Transitions. */
    @Nullable
    private static ConfiguratorGroup detailsGroup(TestContext ctx, String label) {
        if (!ctx.exists("#es_st_add_transition")) {
            return null;
        }
        List<ConfiguratorGroup> groups = new ArrayList<>();
        collect(detailsScroller(ctx), ConfiguratorGroup.class, groups);
        for (ConfiguratorGroup group : groups) {
            if (label.equals(group.getLabel().getString())) {
                return group;
            }
        }
        return null;
    }

    /** The arrow TreeList puts first in a picker row (the row the id names) — its margin is the row's depth. */
    private static UIElement rowArrow(TestContext ctx, String selector) {
        return ctx.el(selector).element().getChildren().getFirst();
    }

    /** The middle of a state's box in its row — its name, not the chips beside it. */
    private static float[] boxOf(TestContext ctx, StateTreeEditorState state) {
        UIElement box = ctx.el("#es_st_row_" + state.id)
                .element()
                .getChildren()
                .getFirst()
                .getChildren()
                .getFirst();
        return new float[] {box.getPositionX() + box.getSizeWidth() / 2f, box.getPositionY() + box.getSizeHeight() / 2f
        };
    }

    private static StateTreeEditorNode<?> lastTask(TestContext ctx) {
        return task(ctx, state(ctx, "Rest").tasks.size() - 1);
    }

    /** Rest's task {@code index}. */
    private static StateTreeEditorNode<?> task(TestContext ctx, int index) {
        List<StateTreeEditorNode<?>> tasks = state(ctx, "Rest").tasks;
        ctx.require("Rest has a task " + index, index < tasks.size());
        return tasks.get(index);
    }

    /** Rest's enter condition {@code index}. */
    private static StateTreeEditorNode<?> condition(TestContext ctx, int index) {
        List<StateTreeEditorNode<?>> conditions = state(ctx, "Rest").enterConditions;
        ctx.require("Rest has an enter condition " + index, index < conditions.size());
        return conditions.get(index);
    }

    private static List<UUID> ids(List<StateTreeEditorNode<?>> nodes) {
        return nodes.stream().map(node -> node.id).toList();
    }

    /** What a node's header says it is. */
    private static String titleOf(TestContext ctx, StateTreeEditorNode<?> node) {
        return ((Label) ctx.el("#es_st_node_title_" + node.id).element())
                .getText()
                .getString();
    }

    /** A task's completion switch on its header. */
    private static Button completion(TestContext ctx, StateTreeEditorNode<?> node) {
        return (Button) ctx.el("#es_st_node_completion_" + node.id).element();
    }

    /** Details' Custom Tick Rate row. */
    @Nullable
    private static NumberConfigurator tickRateRow(TestContext ctx) {
        List<NumberConfigurator> rows = new ArrayList<>();
        collect(view(ctx), NumberConfigurator.class, rows);
        for (NumberConfigurator row : rows) {
            if ("Custom Tick Rate".equals(row.getLabel().getString()) && row.getSizeWidth() > 0) {
                return row;
            }
        }
        return null;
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

    private static float[] center(TestContext ctx, String selector) {
        return EsUiTest.at(selector).apply(ctx);
    }
}
