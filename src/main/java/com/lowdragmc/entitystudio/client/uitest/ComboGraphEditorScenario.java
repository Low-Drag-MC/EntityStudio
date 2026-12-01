package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.combo.ComboGraph;
import com.lowdragmc.entitystudio.core.combo.ComboLatePress;
import com.lowdragmc.entitystudio.core.combo.ComboLink;
import com.lowdragmc.entitystudio.core.combo.ComboMove;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.gui.editor.ability.AbilityDocument;
import com.lowdragmc.entitystudio.gui.editor.combo.ComboGraphCanvas;
import com.lowdragmc.entitystudio.gui.editor.combo.ComboGraphContainer;
import com.lowdragmc.entitystudio.gui.editor.combo.ComboGraphEditorView;
import com.lowdragmc.entitystudio.gui.editor.effects.EffectParameterReadout;
import com.lowdragmc.entitystudio.gui.editor.resource.AbilityResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ComboGraphResource;
import com.lowdragmc.entitystudio.gui.editor.resource.DraggedAsset;
import com.lowdragmc.entitystudio.gui.editor.resource.MontageResource;
import com.lowdragmc.entitystudio.runtime.notify.ComboCancelPointNotify;
import com.lowdragmc.entitystudio.runtime.notify.ComboWindowNotify;
import com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Selector;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import java.util.List;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.lwjgl.glfw.GLFW;

/**
 * <b>The combo graph tab</b> (doc 57 §11.6), authored the way an author would: two montages dropped from the Resources
 * panel become two moves; an arrow pulled from the Entry pill's frame to the first is an entry way, one from the first to
 * the second a way on; each takes its press from the tag picker, the way on its window from the first move's montage; an
 * undo and a redo; Save puts it in the library; a move deleted takes its ways with it and an undo brings them all back;
 * and the graph dropped on an ability's <i>Combo Graph</i> row is the one it runs.
 *
 * <p>Every assertion reads the tab's graph or the library's asset — never the widget back — so a row that edits only
 * itself fails here.
 */
@LDLRegisterClient(
        name = "es_combo_graph_editor",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ComboGraphEditorScenario implements UIScenario {

    private static final String COOLDOWN_CUSTOM = "#es_combo_move_cooldown_custom";
    private static final String START_EFFECT_ADD = "#es_combo_move_start_effect_add";
    private static final String START_EFFECT_PARAMETER_ADD = "#es_combo_move_start_effect_parameters_add";
    private static final String COST_PARAMETER_ADD = "#es_combo_move_cost_parameters_add";
    private static final String NAME = "ScenarioCombo";
    private static final String MONTAGE_A = "ScenarioComboSlash";
    private static final String MONTAGE_B = "ScenarioComboThrust";
    private static final String ABILITY = "ScenarioComboMoves";
    private static final String LIGHT = "scenario.combo.light";
    private static final String HEAVY = "scenario.combo.heavy";
    private static final String PATH = "combo_scenario_path";
    private static final String PATH_A = "combo_scenario_montage_a";
    private static final String PATH_B = "combo_scenario_montage_b";
    private static final String ABILITY_PATH = "combo_scenario_ability";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "combo", "combo_graph").guiScale(2).settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.settleMs(1000)
                .step("two montages in the library, an empty combo graph opened", ctx -> {
                    var montages = EsUiTest.fileProvider(MontageResource.INSTANCE);
                    ctx.require("a montage folder to write in", montages != null);
                    IResourcePath a = montages.createSubPath(MONTAGE_A);
                    // the first has a combo window the way on will name, and two cancel points, the later named; the
                    // second
                    // marks none
                    montages.addResource(
                            a,
                            ESGameTestHelpers.montageOf(
                                    MONTAGE_A,
                                    "swing",
                                    1.0f,
                                    Montage.defaultSections(),
                                    ESGameTestHelpers.noBlend(),
                                    true,
                                    NotifyEvent.state(1, 0.4f, 0.5f, 0, ComboWindowNotify.named("next")),
                                    NotifyEvent.instant(2, 0.6f, 1, new ComboCancelPointNotify()),
                                    NotifyEvent.instant(3, 0.8f, 1, ComboCancelPointNotify.named("late"))));
                    IResourcePath b = montages.createSubPath(MONTAGE_B);
                    montages.addResource(
                            b,
                            ESGameTestHelpers.montageOf(
                                    MONTAGE_B,
                                    "swing",
                                    1.2f,
                                    Montage.defaultSections(),
                                    ESGameTestHelpers.noBlend(),
                                    true));
                    ctx.put(PATH_A, a);
                    ctx.put(PATH_B, b);
                    ctx.put(PATH, EsUiTest.addAndOpen(ctx, ComboGraphResource.INSTANCE, NAME, new ComboGraph()));
                })
                .waitUntil("the combo graph tab is open", ctx -> view(ctx) != null);
        EsUiTest.collapseScene(s, ComboGraphEditorScenario::view);
        s.screenshot("combo_01_empty");

        s.group(
                "a montage dropped on the canvas is a move that plays it, named after it, selected; its cancel point "
                        + "read off its montage",
                g -> {
                    g.step("arm a drag of the first montage", ctx -> armMontage(ctx, PATH_A, MONTAGE_A));
                    EsUiTest.drag(
                            g,
                            "drop it on the canvas",
                            EsUiTest.at(EsUiTest.DRAG_SOURCE),
                            ctx -> canvasPoint(ctx, 0.45f, 0.4f));
                    g.waitUntil("a move", ctx -> graph(ctx).moves().size() == 1)
                            .check("named after the montage, playing it", ctx -> {
                                ComboMove move = graph(ctx).moves().getFirst();
                                ctx.log("move = " + move + ", montage = " + move.montage());
                                return move.name().equals(MONTAGE_A)
                                        && move.montage().equals(((IResourcePath) ctx.get(PATH_A)).getPathWithType());
                            })
                            .check(
                                    "selected, in the Details pane",
                                    ctx -> view(ctx).canvas.hasSelection() && ctx.exists("#es_combo_move_name"))
                            .waitUntil("⭐ its cancel point, the montage's earliest marker", ctx -> EsUiTest.textOf(
                                            ctx.el("#es_combo_move_cancel_at").element())
                                    .contains("0.60"))
                            .check("one undo step, and unsaved", ctx -> view(ctx)
                                    .isDirty())
                            .check("the Cancel Point row offers the earliest and the montage's named marker", ctx -> {
                                List<String> offered = cancelPointSelector(ctx).getCandidates();
                                ctx.log("cancel points offered = " + offered);
                                return offered.equals(List.of("", "late"));
                            })
                            .step("pick the late one", ctx -> cancelPointSelector(ctx)
                                    .setSelected("late"))
                            .waitUntil(
                                    "⭐ the move goes on at the marker it picked",
                                    ctx -> "late"
                                                    .equals(graph(ctx)
                                                            .moves()
                                                            .getFirst()
                                                            .cancelPointName())
                                            && EsUiTest.textOf(ctx.el("#es_combo_move_cancel_at")
                                                            .element())
                                                    .contains("0.80"))
                            .check(
                                    "its own key past its windows: nothing, by default",
                                    ctx -> graph(ctx).moves().getFirst().latePress() == ComboLatePress.NOTHING)
                            .step("set it to start itself over", ctx -> latePressSelector(ctx)
                                    .setSelected(ComboLatePress.SELF))
                            .waitUntil(
                                    "⭐ the move starts itself over",
                                    ctx -> graph(ctx).moves().getFirst().latePress() == ComboLatePress.SELF)
                            .screenshot("combo_01b_cancel_point")
                            .step("its cooldown: 1.5 seconds, and no effect of its own", ctx -> ((NumberConfigurator)
                                            ctx.el("#es_combo_move_cooldown_seconds")
                                                    .element())
                                    .textField.setText("1.5", true))
                            .waitUntil("⭐ on the built-in cooldown, for its own seconds", ctx -> {
                                ComboMove move = graph(ctx).moves().getFirst();
                                return move.cooldownSeconds() == 1.5f
                                        && AbilitySettings.BUILT_IN_COOLDOWN.equals(move.cooldownEffectRef());
                            })
                            .check("its own cooldown effect is tucked away: none named", ctx -> ctx.el(COOLDOWN_CUSTOM)
                                    .as(ConfiguratorGroup.class)
                                    .isCollapse())
                            .step("bring it into view", ctx -> reveal(ctx, COOLDOWN_CUSTOM));
                    EsUiTest.clickPoint(g, "open Custom Cooldown Effect", EsUiTest.at(COOLDOWN_CUSTOM));
                    g.waitUntil("opened", ctx -> !ctx.el(COOLDOWN_CUSTOM)
                                    .as(ConfiguratorGroup.class)
                                    .isCollapse())
                            // shown though there was nothing to show as the pane was made: a readout hidden itself was
                            // never ticked again
                            .waitUntil(
                                    "⭐ what the built-in cooldown reads is listed beside it: its seconds, given",
                                    ctx -> ctx.query().type(EffectParameterReadout.class).list().stream()
                                            .map(ref -> EsUiTest.textOf(ref.element()))
                                            .anyMatch(text -> text.contains("duration")
                                                    && !text.contains(
                                                            Component.translatable("es.parameter.readout.missing")
                                                                    .getString())))
                            .step("bring its start effects into view", ctx -> reveal(ctx, START_EFFECT_ADD));
                    EsUiTest.clickPoint(g, "a start effect: +", EsUiTest.at(START_EFFECT_ADD));
                    g.waitUntil(
                                    "⭐ a start effect row",
                                    ctx -> graph(ctx)
                                                    .moves()
                                                    .getFirst()
                                                    .startEffects()
                                                    .size()
                                            == 1)
                            .step("bring its numbers into view", ctx -> reveal(ctx, START_EFFECT_PARAMETER_ADD));
                    EsUiTest.clickPoint(g, "a number for it: +", EsUiTest.at(START_EFFECT_PARAMETER_ADD));
                    g.waitUntil(
                                    "⭐ the start effect is handed a number of its own",
                                    ctx -> graph(ctx)
                                                    .moves()
                                                    .getFirst()
                                                    .startEffects()
                                                    .getFirst()
                                                    .parameters()
                                                    .size()
                                            == 1)
                            .screenshot("combo_01c_cooldown_and_start_effect")
                            .step("bring its cost's numbers into view", ctx -> reveal(ctx, COST_PARAMETER_ADD));
                    EsUiTest.clickPoint(g, "a number for its cost: +", EsUiTest.at(COST_PARAMETER_ADD));
                    g.waitUntil(
                            "⭐ the move's own cost is handed a number",
                            ctx -> graph(ctx)
                                            .moves()
                                            .getFirst()
                                            .cost()
                                            .parameters()
                                            .size()
                                    == 1);
                    g.step("arm a drag of the second montage", ctx -> armMontage(ctx, PATH_B, MONTAGE_B));
                    EsUiTest.drag(
                            g,
                            "drop it to the right",
                            EsUiTest.at(EsUiTest.DRAG_SOURCE),
                            ctx -> canvasPoint(ctx, 0.75f, 0.4f));
                    g.waitUntil("two moves", ctx -> graph(ctx).moves().size() == 2)
                            .waitUntil("⭐ the second's montage marks none: it plays out", ctx -> EsUiTest.textOf(
                                            ctx.el("#es_combo_move_cancel_at").element())
                                    .equals(Component.translatable("es.combo.move.cancel_at.none")
                                            .getString()))
                            .screenshot("combo_02_two_moves");
                });

        s.group("a name typed into the cleared field is the name, spaces and all; its typing one undo step", g -> {
            g.typeInto("#es_combo_move_name", "Thrust Two")
                    .waitUntil("renamed", ctx -> graph(ctx).moveNamed("Thrust Two") != null)
                    .check(
                            "and nothing else is called the old name",
                            ctx -> graph(ctx).moveNamed(MONTAGE_B) == null);
            EsUiTest.clickPoint(g, "an empty spot on the canvas", ctx -> canvasPoint(ctx, 0.2f, 0.85f));
            g.key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL)
                    .waitUntil(
                            "one undo: the montage's name again",
                            ctx -> graph(ctx).moveNamed(MONTAGE_B) != null
                                    && graph(ctx).moveNamed("Thrust Two") == null);
        });

        s.group("an arrow from the Entry pill is an entry way, selected; its press picked from the tag picker", g -> {
            EsUiTest.drag(
                    g,
                    "pull an arrow from the Entry pill's frame to the first move",
                    ctx -> point(ctx, view(ctx).canvas.framePointOf(ComboGraphCanvas.ENTRY)),
                    ctx -> point(
                            ctx,
                            view(ctx).canvas.bodyPointOf(move(ctx, MONTAGE_A).id())));
            g.waitUntil(
                            "an entry way to the first move",
                            ctx -> graph(ctx).links().size() == 1
                                    && graph(ctx).links().getFirst().isEntry()
                                    && graph(ctx)
                                            .links()
                                            .getFirst()
                                            .to()
                                            .equals(move(ctx, MONTAGE_A).id()))
                    .check(
                            "selected: its Details, no Window row for the entry's",
                            ctx -> ctx.exists("#es_combo_link_input") && !ctx.exists("#es_combo_link_window"))
                    .check(
                            "drawn greyed out: it takes no press yet",
                            ctx -> view(ctx).canvas.disabledLinkCount() == 1);
            pickTag(g, LIGHT);
            g.waitUntil(
                            "its press is the light tap",
                            ctx -> graph(ctx).links().getFirst().input().name().equals(LIGHT))
                    .check("and it is drawn live", ctx -> view(ctx).canvas.disabledLinkCount() == 0);
        });

        s.group(
                "an arrow from the first move to the second is a way on; its window chosen from the first move's montage",
                g -> {
                    EsUiTest.drag(
                            g,
                            "pull an arrow from the first move's frame to the second",
                            ctx -> point(
                                    ctx,
                                    view(ctx)
                                            .canvas
                                            .framePointOf(move(ctx, MONTAGE_A).id())),
                            ctx -> point(
                                    ctx,
                                    view(ctx)
                                            .canvas
                                            .bodyPointOf(move(ctx, MONTAGE_B).id())));
                    g.waitUntil("a way on from the first to the second", ctx -> wayOn(ctx) != null)
                            .awaitElement("#es_combo_link_window");
                    pickTag(g, HEAVY);
                    g.waitUntil(
                                    "its press is the heavy one",
                                    ctx -> wayOn(ctx) != null
                                            && wayOn(ctx).input().name().equals(HEAVY))
                            .check("the Window row offers the whole move and the montage's window", ctx -> {
                                List<String> offered = windowSelector(ctx).getCandidates();
                                ctx.log("windows offered = " + offered);
                                return offered.contains("") && offered.contains("next");
                            })
                            // ⚠️ setSelected, not setValue: setValue moves the widget and never runs the row's writer
                            .step("choose the window", ctx -> windowSelector(ctx)
                                    .setSelected("next"))
                            .waitUntil("the way on is taken in it", ctx -> "next"
                                    .equals(wayOn(ctx).window()))
                            .screenshot("combo_03_ways_on");
                    // nothing has the keys after the dropdown: a click on the canvas gives them back, as an author's
                    // would
                    EsUiTest.clickPoint(g, "an empty spot on the canvas", ctx -> canvasPoint(ctx, 0.2f, 0.85f));
                    g.key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL)
                            .waitUntil(
                                    "one undo: any point of the move again",
                                    ctx -> wayOn(ctx) != null
                                            && wayOn(ctx).window().isEmpty())
                            .key(GLFW.GLFW_KEY_Y, Keys.MOD_CONTROL)
                            .waitUntil(
                                    "redone",
                                    ctx -> wayOn(ctx) != null
                                            && "next".equals(wayOn(ctx).window()))
                            // the click that gave the canvas the keys put the way on down: its Details again
                            .step(
                                    "select the way on again",
                                    ctx -> view(ctx).canvas.selectLink(wayOn(ctx)))
                            .awaitElement("#es_combo_link_window")
                            // a window the montage has not got: said beside the row, as a missing cancel point is
                            .check("no warning while the montage has the window", ctx -> !ctx.el(
                                            "#es_combo_link_window_missing")
                                    .element()
                                    .isDisplayed())
                            .step("name a window the montage has not got", ctx -> wayOn(ctx)
                                    .setWindow("gone"))
                            .waitUntil("⭐ the row says it is not on the montage", ctx -> ctx.el(
                                            "#es_combo_link_window_missing")
                                    .element()
                                    .isDisplayed())
                            .step("the window it had", ctx -> wayOn(ctx).setWindow("next"))
                            .waitUntil("and the warning gone", ctx -> !ctx.el("#es_combo_link_window_missing")
                                    .element()
                                    .isDisplayed());
                });

        s.group("Save puts the tab's graph in the library", g -> g.click("#es_combo_save")
                .waitUntil("saved", ctx -> !view(ctx).isDirty())
                .check("the library's graph: the two moves, the entry way and the way on, as authored", ctx -> {
                    ComboGraph saved =
                            EsUiTest.fileProvider(ComboGraphResource.INSTANCE).getResource(ctx.get(PATH));
                    ctx.require("the asset is there", saved != null);
                    ComboLink entry = saved.linksFrom(null).isEmpty()
                            ? null
                            : saved.linksFrom(null).getFirst();
                    ComboMove first = saved.moveNamed(MONTAGE_A);
                    ComboMove second = saved.moveNamed(MONTAGE_B);
                    List<ComboLink> on = first == null ? List.of() : saved.linksFrom(first.id());
                    ctx.log("saved moves " + saved.moves() + ", links "
                            + saved.links().size());
                    return saved.moves().size() == 2
                            && saved.links().size() == 2
                            && entry != null
                            && entry.input().name().equals(LIGHT)
                            && second != null
                            && on.size() == 1
                            && on.getFirst().to().equals(second.id())
                            && on.getFirst().input().name().equals(HEAVY)
                            && "next".equals(on.getFirst().window());
                }));

        s.group("a move deleted takes its ways with it; an undo brings them all back", g -> {
            EsUiTest.rightClickPoint(
                    g,
                    "the first move's menu",
                    ctx -> point(
                            ctx,
                            view(ctx).canvas.bodyPointOf(move(ctx, MONTAGE_A).id())));
            EsUiTest.clickMenuLeaf(g, "Delete Move", "Delete Move");
            g.waitUntil(
                    "one move, no ways",
                    ctx -> graph(ctx).moves().size() == 1 && graph(ctx).links().isEmpty());
            // the menu gone, nothing has the keys: a click on the canvas gives them back, as an author's would
            EsUiTest.clickPoint(g, "an empty spot on the canvas", ctx -> canvasPoint(ctx, 0.2f, 0.85f));
            g.key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL)
                    .waitUntil(
                            "back: two moves, both ways",
                            ctx -> graph(ctx).moves().size() == 2
                                    && graph(ctx).links().size() == 2
                                    && wayOn(ctx) != null)
                    .check("and clean again: it is what was saved", ctx -> !view(ctx)
                            .isDirty())
                    .screenshot("combo_04_undo_delete");
        });

        s.group("the graph dropped on an ability's Combo Graph row is the one it runs", g -> {
            g.step(
                            "open a new ability",
                            ctx -> ctx.put(
                                    ABILITY_PATH,
                                    EsUiTest.addAndOpen(
                                            ctx, AbilityResource.INSTANCE, ABILITY, new AbilityDocument().toPayload())))
                    .awaitElement("#es_ability_combo_graph")
                    .step("arm a drag of the combo graph", ctx -> {
                        IResourcePath path = ctx.get(PATH);
                        EsUiTest.armObjectDrag(
                                ctx,
                                new DraggedAsset(
                                        EsUiTest.fileProvider(ComboGraphResource.INSTANCE)
                                                .getResource(path),
                                        path),
                                NAME);
                    });
            EsUiTest.drag(g, "drop it on the row", EsUiTest.at(EsUiTest.DRAG_SOURCE), ctx -> {
                List<UIElement> boxes = EsUiTest.descendantsWithIdPrefix(
                        ctx.el("#es_ability_combo_graph").element(), "es_asset_pick");
                ctx.require("the row's asset box", !boxes.isEmpty());
                return center(boxes.getFirst());
            });
            g.waitUntil("the row names the graph", ctx -> EsUiTest.textOf(
                                    ctx.el("#es_ability_combo_graph").element())
                            .contains(NAME))
                    .screenshot("combo_05_ability_row");
        });

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("take the scenario's assets back out", ctx -> {
            remove(ComboGraphResource.INSTANCE, ctx.get(PATH));
            remove(MontageResource.INSTANCE, ctx.get(PATH_A));
            remove(MontageResource.INSTANCE, ctx.get(PATH_B));
            remove(AbilityResource.INSTANCE, ctx.get(ABILITY_PATH));
        });
    }

    private static <T> void remove(Resource<T> resource, @Nullable IResourcePath path) {
        var provider = EsUiTest.fileProvider(resource);
        if (provider != null && path != null && provider.hasResource(path)) {
            provider.removeResource(path);
        }
    }

    // ---- the tab ----

    @Nullable
    private static ComboGraphEditorView view(TestContext ctx) {
        IResourcePath path = ctx.get(PATH);
        return path == null ? null : ComboGraphContainer.openOn(path);
    }

    private static ComboGraph graph(TestContext ctx) {
        ComboGraphEditorView view = view(ctx);
        ctx.require("the combo graph tab is open", view != null);
        return view.graph();
    }

    private static ComboMove move(TestContext ctx, String name) {
        ComboMove move = graph(ctx).moveNamed(name);
        ctx.require("a move called " + name, move != null);
        return move;
    }

    /** The way on from the first move to the second, or null. */
    @Nullable
    private static ComboLink wayOn(TestContext ctx) {
        ComboMove first = graph(ctx).moveNamed(MONTAGE_A);
        ComboMove second = graph(ctx).moveNamed(MONTAGE_B);
        if (first == null || second == null) {
            return null;
        }
        for (ComboLink link : graph(ctx).linksFrom(first.id())) {
            if (link.to().equals(second.id())) {
                return link;
            }
        }
        return null;
    }

    /** Scrolls the pane {@code selector} is in until it shows: the Details pane runs taller than the tab. */
    private static void reveal(TestContext ctx, String selector) {
        UIElement target = ctx.el(selector).element();
        for (UIElement at = target.getParent(); at != null; at = at.getParent()) {
            if (at instanceof ScrollerView scroller) {
                scroller.scrollToChild(target);
                return;
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static Selector<String> windowSelector(TestContext ctx) {
        return ctx.el("#es_combo_link_window").as(Selector.class);
    }

    @SuppressWarnings("unchecked")
    private static Selector<String> cancelPointSelector(TestContext ctx) {
        return ctx.el("#es_combo_move_cancel_point").as(Selector.class);
    }

    @SuppressWarnings("unchecked")
    private static Selector<ComboLatePress> latePressSelector(TestContext ctx) {
        return ctx.el("#es_combo_move_late_press").as(Selector.class);
    }

    // ---- gestures ----

    private static void armMontage(TestContext ctx, String key, String label) {
        IResourcePath path = ctx.get(key);
        EsUiTest.armObjectDrag(
                ctx,
                new DraggedAsset(EsUiTest.fileProvider(MontageResource.INSTANCE).getResource(path), path),
                label);
    }

    /** The selected way's press, picked from the tag picker by typing it, as an author would. */
    private static void pickTag(ScenarioBuilder g, String tag) {
        EsUiTest.clickPoint(g, "open the press's tag picker", ctx -> {
            List<UIElement> fields = EsUiTest.descendantsWithIdPrefix(
                    ctx.el("#es_combo_link_input").element(), "es_tag_field");
            ctx.require("the Input row's tag field", !fields.isEmpty());
            return center(fields.getFirst());
        });
        g.awaitElement("#es_tag_picker_search")
                .typeInto("#es_tag_picker_search", tag)
                .waitUntil("the typed tag offered", ctx -> ctx.exists("#es_tag_found_" + tag.replace('.', '_')));
        EsUiTest.doubleClick(g, "choose it", EsUiTest.at("#es_tag_found_" + tag.replace('.', '_')));
    }

    private static float[] canvasPoint(TestContext ctx, float fx, float fy) {
        UIElement canvas = view(ctx).canvas;
        return new float[] {
            canvas.getPositionX() + canvas.getSizeWidth() * fx, canvas.getPositionY() + canvas.getSizeHeight() * fy
        };
    }

    private static float[] point(TestContext ctx, @Nullable Vector2f at) {
        ctx.require("the box has that point on screen", at != null);
        return new float[] {at.x, at.y};
    }

    private static float[] center(UIElement element) {
        return new float[] {
            element.getPositionX() + element.getSizeWidth() / 2f, element.getPositionY() + element.getSizeHeight() / 2f
        };
    }
}
