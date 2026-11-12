package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.curve.CurvePresets;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveInterpMode;
import com.lowdragmc.entitystudio.core.curve.RichCurveKey;
import com.lowdragmc.entitystudio.core.curve.RichCurveTangentMode;
import com.lowdragmc.entitystudio.core.statetree.PropertyBindingPath;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConsiderations.EnumInput;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConsiderations.FloatInput;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorBindings;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorNode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionBehavior;
import com.lowdragmc.entitystudio.gui.editor.curve.CurveEditorPanel;
import com.lowdragmc.entitystudio.gui.editor.curve.CurveFieldConfigurator;
import com.lowdragmc.entitystudio.gui.editor.curve.InlineCurveEditor;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.CurveResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders;
import com.lowdragmc.entitystudio.gui.editor.resource.StateTreeResource;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeEditorView;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.entitystudio.runtime.curve.CurveFloat;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponentSchema;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.BuiltinPath;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import java.io.File;
import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * <b>The curve row and the score table</b> (doc 52 §4.18.6, doc 53): a Float Input's Response Curve drawn in Details — Unreal's
 * legacy {@code SCurveEditor} gestures, its keys as elements, the key fields typed into, the pop-out window over the same curve,
 * the library's presets loaded, a copy saved, a library curve dropped on — and an Enum Input's score per value. Each group's
 * name says what it proves.
 */
@LDLRegisterClient(
        name = "es_curve_editor",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class CurveEditorScenario implements UIScenario {

    private static final String NAME = "ScenarioCurves";
    private static final String PATH = "curve_scenario_path";
    private static final String DROPPED = "curve_scenario_dropped";
    private static final String TANGENT = "curve_scenario_tangent";
    private static final String STEP = "curve_scenario_step";
    private static final String VALUE = "curve_scenario_value";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "curve")
                .guiScale(2)
                .scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    /** Root, picking by utility → Scored ⟨a Float Input of Health, an Enum Input of Day⟩. */
    private static StateTreeEditorData tree() {
        StateTreeEditorData data = new StateTreeEditorData();
        data.schema = new StateTreeComponentSchema();
        data.rootParameters.add("Health", float.class);
        data.rootParameters.add("Day", DayOfWeek.class);
        StateTreeEditorState root = data.addSubTree("Root");
        root.selectionBehavior = SelectionBehavior.TRY_SELECT_CHILDREN_WITH_HIGHEST_UTILITY;
        StateTreeEditorState scored = root.addChildState("Scored");
        StateTreeEditorNode<FloatInput> input = scored.addConsideration(new FloatInput());
        data.addPropertyBinding(data.rootParametersId, "Health", input.id, "input");
        StateTreeEditorNode<EnumInput> day = scored.addConsideration(new EnumInput());
        StateTreeEditorBindings.bind(
                data,
                PropertyBindingPath.parse(data.rootParametersId, "Day"),
                PropertyBindingPath.parse(day.id, "input"));
        return data;
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);

        s.settleMs(300)
                .step(
                        "make the tree and open it",
                        ctx -> ctx.put(
                                PATH,
                                EsUiTest.addAndOpen(
                                        ctx, StateTreeResource.INSTANCE, NAME, StateTreeCodec.write(tree()))));
        s.waitUntil("open", ctx -> view(ctx) != null && ctx.exists("#es_st_row_" + scored(ctx).id));
        EsUiTest.clickPoint(s, "select Scored", ctx -> EsUiTest.at("#es_st_row_" + scored(ctx).id)
                .apply(ctx));
        s.waitUntil("its Details: the Response Curve's editor", ctx -> ctx.exists("#es_curve_field_editor"));
        EsUiTest.clickPoint(
                s, "open the Response Curve group (closed to begin with, as Unreal's struct rows are)", ctx -> {
                    for (UIElement at = curveEditor(ctx).getParent(); at != null; at = at.getParent()) {
                        if (at instanceof ConfiguratorGroup group && group.isCollapse()) {
                            UIElement line = group.lineContainer;
                            return new float[] {line.getPositionX() + 10, line.getPositionY() + line.getSizeHeight() / 2
                            };
                        }
                    }
                    throw new IllegalStateException("no closed group around the curve editor");
                });
        s.waitUntil("the curve editor shown", ctx -> curveEditor(ctx).isDisplayed());
        scrollDetailsTo(s, "bring the curve into view", ctx -> curveEditor(ctx));

        s.group(
                "an empty Response Curve is drawn as the identity it scores — Linear, (0, 0) to (1, 1) — framed on it, and "
                        + "the node's own curve stays empty until the curve is edited",
                g -> g
                        // framed on no keys it would be time -0.1 to 2.1, as Unreal frames an empty curve
                        .waitUntil(
                                "framed on the line",
                                ctx -> curveEditor(ctx).getContentWidth() > 10f
                                        && curveEditor(ctx).viewMaxInput() > 1f
                                        && curveEditor(ctx).viewMaxInput() < 2f)
                        .waitUntil("a key of the plot under (0, 0)", ctx -> keyUnder(ctx, 0f, 0f))
                        .waitUntil("and under (1, 1)", ctx -> keyUnder(ctx, 1f, 1f))
                        .check("the node's curve still has no keys", ctx -> drawn(ctx)
                                .isEmpty())
                        .screenshot("curve_01_empty_identity"));

        s.group(
                "the first edit carries the line's keys into the node: Shift+click away from the line adds a key where the "
                        + "mouse is — Linear, Auto, selected, the fields show it",
                g -> {
                    g.keyDown(GLFW.GLFW_KEY_LEFT_SHIFT);
                    EsUiTest.clickPoint(g, "Shift+click at (0.5, 0.2)", ctx -> point(ctx, 0.5f, 0.2f));
                    g.keyUp(GLFW.GLFW_KEY_LEFT_SHIFT);
                    g.waitUntil(
                                    "the node's curve: three keys, the new one near (0.5, 0.2)",
                                    ctx -> drawn(ctx).numKeys() == 3
                                            && near(drawn(ctx).key(1), 0.5f, 0.2f))
                            .check(
                                    "between the two of the line it was shown as",
                                    ctx -> drawn(ctx).key(0).time == 0f
                                            && drawn(ctx).key(0).value == 0f
                                            && drawn(ctx).key(2).time == 1f
                                            && drawn(ctx).key(2).value == 1f)
                            .check("Linear, Auto, tangents 0", ctx -> {
                                RichCurveKey key = drawn(ctx).key(1);
                                return key.interpMode == RichCurveInterpMode.LINEAR
                                        && key.tangentMode == RichCurveTangentMode.AUTO
                                        && key.arriveTangent == 0
                                        && key.leaveTangent == 0;
                            })
                            .check("selected", ctx -> selected(ctx, 1))
                            .waitUntil(
                                    "the time and value fields take it, its time in one",
                                    ctx -> ctx.el("#es_curve_time").element().isActive()
                                            && valueField(ctx).isActive()
                                            && timeText(ctx).equals(Float.toString(selectedKey(ctx).time)))
                            .screenshot("curve_02_first_key");
                });

        s.group("the line's two keys deleted, the one put in is the curve: a lone key", g -> {
            EsUiTest.clickPoint(g, "click the first key", ctx -> keyPoint(ctx, 0));
            g.waitUntil("it alone selected", ctx -> selected(ctx, 0))
                    .key(GLFW.GLFW_KEY_DELETE, 0)
                    .waitUntil("two keys", ctx -> drawn(ctx).numKeys() == 2)
                    // past the double-click time since the click before
                    .waitMs(300);
            EsUiTest.clickPoint(g, "click the last key", ctx -> keyPoint(ctx, 1));
            g.waitUntil("it alone selected", ctx -> selected(ctx, 1))
                    .key(GLFW.GLFW_KEY_DELETE, 0)
                    .waitUntil(
                            "one key, near (0.5, 0.2)",
                            ctx -> drawn(ctx).numKeys() == 1 && near(drawn(ctx).key(0), 0.5f, 0.2f));
        });

        s.group("Shift+click on the line adds the key on it: one key is its value everywhere, so at 0.2", g -> {
            g.keyDown(GLFW.GLFW_KEY_LEFT_SHIFT);
            EsUiTest.clickPoint(
                    g,
                    "Shift+click on the line at time 0.1",
                    ctx -> point(ctx, 0.1f, drawn(ctx).key(0).value));
            g.keyUp(GLFW.GLFW_KEY_LEFT_SHIFT);
            g.waitUntil(
                    "two keys, the new one at the line's value",
                    ctx -> drawn(ctx).numKeys() == 2
                            && Math.abs(drawn(ctx).key(0).time - 0.1f) < 0.03f
                            && drawn(ctx).key(0).value == drawn(ctx).key(1).value);
        });

        s.group("a right click on a key opens Unreal's key menu; Auto makes it cubic and works its tangents out", g -> {
            g.keyDown(GLFW.GLFW_KEY_LEFT_SHIFT);
            EsUiTest.clickPoint(g, "a third key, higher, at time 0.9", ctx -> point(ctx, 0.9f, 1.0f));
            g.keyUp(GLFW.GLFW_KEY_LEFT_SHIFT);
            g.waitUntil("three keys", ctx -> drawn(ctx).numKeys() == 3);
            EsUiTest.rightClickPoint(g, "right-click the middle key", ctx -> keyPoint(ctx, 1));
            g.waitUntil(
                    "the key menu",
                    ctx -> ctx.query().select(".__menu_leaf-node__").count() > 0);
            EsUiTest.clickMenuLeaf(g, "Auto", "Auto");
            g.waitUntil(
                            "the middle key cubic Auto",
                            ctx -> drawn(ctx).key(1).interpMode == RichCurveInterpMode.CUBIC
                                    && drawn(ctx).key(1).tangentMode == RichCurveTangentMode.AUTO)
                    .check("its tangents worked out: the slope from the first key to the last", ctx -> {
                        RichCurve curve = drawn(ctx);
                        RichCurveKey prev = curve.key(0);
                        RichCurveKey key = curve.key(1);
                        RichCurveKey next = curve.key(2);
                        float expected =
                                ((key.value - prev.value) + (next.value - key.value)) / (next.time - prev.time);
                        return Math.abs(key.leaveTangent - expected) < 1e-4f && key.arriveTangent == key.leaveTangent;
                    })
                    .screenshot("curve_03_auto");
        });

        s.group(
                "Shift+click works no other key's tangents out, as Unreal's AddNewKey: the Auto key keeps its own",
                g -> {
                    g.step(
                            "remember the Auto key's tangent",
                            ctx -> ctx.put(TANGENT, drawn(ctx).key(1).leaveTangent));
                    g.keyDown(GLFW.GLFW_KEY_LEFT_SHIFT);
                    // worked out again, its tangent would be the slope to this key: (0.1 - 0.2) / (0.7 - 0.1)
                    EsUiTest.clickPoint(
                            g, "Shift+click at (0.7, 0.1), between it and the last", ctx -> point(ctx, 0.7f, 0.1f));
                    g.keyUp(GLFW.GLFW_KEY_LEFT_SHIFT);
                    g.waitUntil("four keys", ctx -> drawn(ctx).numKeys() == 4)
                            .check("the Auto key's tangents as they were", ctx -> {
                                float was = ctx.get(TANGENT);
                                RichCurveKey key = drawn(ctx).key(1);
                                return key.leaveTangent == was && key.arriveTangent == was;
                            })
                            .key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                            .waitUntil(
                                    "undone: the three keys", ctx -> drawn(ctx).numKeys() == 3);
                });

        s.group("a key dragged moves to where it is dropped; Delete deletes it and an undo brings it back", g -> {
            EsUiTest.drag(
                    g, "drag the last key to (0.75, 1.0)", ctx -> keyPoint(ctx, 2), ctx -> point(ctx, 0.75f, 1.0f));
            g.waitUntil(
                            "moved",
                            ctx -> drawn(ctx).numKeys() == 3 && near(drawn(ctx).key(2), 0.75f, 1.0f))
                    // ⚠️ no click to select it: a click this soon after the drop is a double-click (300 ms), which
                    // opens
                    // the pop-out — and the drag already selected it alone, as Unreal's does
                    .waitUntil("it alone selected", ctx -> selected(ctx, 2));
            g.key(GLFW.GLFW_KEY_DELETE, 0)
                    .waitUntil("deleted", ctx -> drawn(ctx).numKeys() == 2)
                    .key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                    .waitUntil("back", ctx -> drawn(ctx).numKeys() == 3)
                    .check(
                            "where the drag left it: one undo takes back the delete alone, each gesture its own step",
                            ctx -> near(drawn(ctx).key(2), 0.75f, 1.0f));
        });

        s.group(
                "a key is an element of its own: what is under the mouse there is the key, a press beside its centre takes "
                        + "it, and a double-click on it is two clicks on it, not the plot's — no editor window; a value typed moves the "
                        + "key as it is typed, back where it was while the field holds no number, the typing one undo step",
                g -> {
                    EsUiTest.hoverPoint(
                            g, "the mouse just beside the middle key's centre", ctx -> beside(keyPoint(ctx, 1)));
                    g.check("under the mouse: an element of the plot, not the plot", ctx -> {
                        float[] at = beside(keyPoint(ctx, 1));
                        UIElement hit = ctx.requireUI().hitTestAtScreen(at[0], at[1]);
                        return hit != null
                                && hit != curveEditor(ctx)
                                && curveEditor(ctx).isAncestorOf(hit);
                    });
                    EsUiTest.clickPoint(g, "click there", ctx -> beside(keyPoint(ctx, 1)));
                    g.waitUntil("the middle key alone selected", ctx -> selected(ctx, 1));
                    EsUiTest.doubleClick(g, "double-click the middle key", ctx -> keyPoint(ctx, 1));
                    g.frames(5)
                            .checkNotExists("#es_curve_field_window")
                            .waitUntil("it alone selected", ctx -> selected(ctx, 1))
                            .waitUntil("its Value field takes it", ctx -> valueField(ctx)
                                    .isActive())
                            .step("remember its value and the last undo step", ctx -> {
                                ctx.put(VALUE, drawn(ctx).key(1).value);
                                ctx.put(STEP, lastStep(ctx));
                            })
                            // the plot's key moves as it is typed; the node's curve is told once, when the typing ends
                            .typeInto("#es_curve_value", "0.8")
                            .waitUntil(
                                    "at 0.8 as it is typed, the field still taken",
                                    ctx -> valueField(ctx).isFocused() && selectedKey(ctx).value == 0.8f)
                            .key(Keys.BACKSPACE)
                            .key(Keys.BACKSPACE)
                            .key(Keys.BACKSPACE)
                            .waitUntil(
                                    "the field emptied: back where it was",
                                    ctx -> selectedKey(ctx).value == (float) ctx.get(VALUE))
                            .type("0.8")
                            .waitUntil("at 0.8 again", ctx -> selectedKey(ctx).value == 0.8f)
                            .key(GLFW.GLFW_KEY_ENTER)
                            .waitUntil(
                                    "the typing one step, on top of the one before it",
                                    ctx -> oneStepOver(ctx, ctx.get(STEP)))
                            .check("the node's curve has it", ctx -> drawn(ctx).key(1).value == 0.8f);
                    EsUiTest.clickPoint(
                            g, "click an empty spot", ctx -> viewFraction(ctx, curveEditor(ctx), 0.95f, 0.05f));
                    g.waitUntil("the field let go", ctx -> !valueField(ctx).isFocused())
                            .key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                            .waitUntil(
                                    "one undo puts it back", ctx -> drawn(ctx).key(1).value == (float) ctx.get(VALUE));
                });

        s.group(
                "of two keys a press is on both of, it takes the one nearer the mouse, though the other is selected and drawn "
                        + "over it",
                g -> {
                    // past the double-click time since the last click on the plot, which would open the editor window
                    g.waitMs(300).keyDown(GLFW.GLFW_KEY_LEFT_SHIFT);
                    EsUiTest.clickPoint(
                            g,
                            "Shift+click on the line 10 px right of the first key",
                            ctx -> rightOf(keyPoint(ctx, 0), 10));
                    g.keyUp(GLFW.GLFW_KEY_LEFT_SHIFT);
                    g.waitUntil(
                                    "four keys, the new one alone selected",
                                    ctx -> drawn(ctx).numKeys() == 4 && selected(ctx, 1))
                            .check(
                                    "4 px right of the first key is on the new key too: within half its grab square of both",
                                    ctx -> {
                                        float[] press = rightOf(keyPoint(ctx, 0), 4);
                                        float[] first = keyPoint(ctx, 0);
                                        float[] second = keyPoint(ctx, 1);
                                        float half = (11 + 4) / 2f;
                                        return Math.abs(press[0] - first[0]) <= half
                                                && Math.abs(press[1] - first[1]) <= half
                                                && Math.abs(press[0] - second[0]) <= half
                                                && Math.abs(press[1] - second[1]) <= half;
                                    });
                    EsUiTest.clickPoint(g, "click 4 px right of the first key", ctx -> rightOf(keyPoint(ctx, 0), 4));
                    g.waitUntil("the first key alone selected", ctx -> selected(ctx, 0))
                            .key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                            .waitUntil(
                                    "undone: the three keys", ctx -> drawn(ctx).numKeys() == 3);
                });

        s.group(
                "a double-click on a Fit button is two presses of it, as Unreal's button takes one: no editor window",
                g -> {
                    EsUiTest.doubleClick(g, "double-click Fit Horizontal", EsUiTest.at("#es_curve_fit_horizontal"));
                    g.frames(5).checkNotExists("#es_curve_field_window");
                });

        s.group(
                "a double-click opens the curve editor over the same curve: a key put in there is the field's and the "
                        + "window stays; Ctrl+S in it saves the tree; an undo takes the key out and closes the window with the "
                        + "Details built again, as Unreal's pop-out goes",
                g -> {
                    // the undo before re-framed the plot on the curve put back: aim by the view
                    EsUiTest.doubleClick(
                            g, "double-click an empty spot", ctx -> viewFraction(ctx, curveEditor(ctx), 0.15f, 0.75f));
                    g.waitUntil(
                                    "the window",
                                    ctx -> ctx.exists("#es_curve_field_panel")
                                            && panel(ctx).view.getContentWidth() > 0)
                            .waitUntil(
                                    "framed on the keys", ctx -> panel(ctx).view.inputMax() < 3.0f)
                            .screenshot("curve_04_editor_window");
                    g.step("middle click on the curve at 0.6 s", ctx -> {
                        float[] at = panelPoint(ctx, 0.6f, drawn(ctx).eval(0.6f));
                        ctx.input().moveTo(at[0], at[1]);
                        ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_MIDDLE);
                        ctx.input().mouseUp(at[0], at[1], Keys.MOUSE_MIDDLE);
                    });
                    g.waitUntil("the field's curve has it", ctx -> drawn(ctx).numKeys() == 4)
                            .check("the tree has changes to save", ctx -> view(ctx)
                                    .isDirty())
                            .check("the window still open", ctx -> ctx.exists("#es_curve_field_window"));
                    // the keys go where the focus is: in the window's plot, below the curve
                    EsUiTest.clickPoint(g, "click into the window's plot", ctx -> windowFraction(ctx, 0.5f, 0.05f));
                    // a key the panel does not take is the tree's: its own save, not the project's
                    g.key(GLFW.GLFW_KEY_S, GLFW.GLFW_MOD_CONTROL)
                            .waitUntil("the tree saved", ctx -> !view(ctx).isDirty())
                            .key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                            .waitUntil("taken out", ctx -> drawn(ctx).numKeys() == 3)
                            .waitUntil(
                                    "the window gone with the row it was of",
                                    ctx -> !ctx.exists("#es_curve_field_window"));
                });

        s.group(
                "Load copies a preset in: every preset listed with its shape, Ease In's copied over the curve — a copy: a "
                        + "key changed in place after is not the library's",
                g -> {
                    EsUiTest.clickPoint(g, "Load", EsUiTest.at("#es_curve_field_load"));
                    g.waitUntil("the library's menu", ctx -> ctx.exists("#es_curve_field_menu"));
                    EsUiTest.hoverMenuBranch(
                            g,
                            "open Presets",
                            Component.translatable("es.curve.presets").getString());
                    g.waitUntil("every preset, each once", ctx -> {
                                List<String> said = new ArrayList<>();
                                for (var leaf : ctx.query()
                                        .select(".__menu_leaf-node__")
                                        .list()) {
                                    said.add(EsUiTest.textOf(leaf.element()).trim());
                                }
                                return CurvePresets.ALL.stream()
                                        .allMatch(p -> said.stream()
                                                        .filter(p.name()::equals)
                                                        .count()
                                                == 1);
                            })
                            .screenshot("curve_05_presets");
                    EsUiTest.clickMenuLeaf(g, "Ease In", "Ease In");
                    g.waitUntil("the curve is Ease In's", ctx -> drawn(ctx).equals(preset("Ease In")))
                            .waitMs(300);
                    // the key changed is the plot's — what the load copied into — not the node's copy of it
                    EsUiTest.clickPoint(g, "frame the plot on it: time", EsUiTest.at("#es_curve_fit_horizontal"));
                    g.waitMs(300);
                    EsUiTest.clickPoint(g, "and value", EsUiTest.at("#es_curve_fit_vertical"));
                    g.waitMs(300);
                    EsUiTest.clickPoint(
                            g,
                            "click its last key",
                            ctx -> keyPoint(ctx, drawn(ctx).numKeys() - 1));
                    g.waitUntil(
                                    "it alone selected",
                                    ctx -> selected(ctx, drawn(ctx).numKeys() - 1))
                            .step("change it in place", ctx -> {
                                ctx.put(VALUE, selectedKey(ctx).value);
                                selectedKey(ctx).value = 0.5f;
                            })
                            .check("the library's Ease In as it was", ctx -> builtIn("Ease In")
                                    .equals(preset("Ease In")))
                            .step("and back", ctx -> selectedKey(ctx).value = ctx.get(VALUE));
                });

        s.group("Save keeps a copy in the library — a key changed in place after is not the saved one's", g -> {
            EsUiTest.clickPoint(g, "Save", EsUiTest.at("#es_curve_field_save"));
            g.waitUntil("asked where", ctx -> ctx.query().type(Dialog.class).count() > 0)
                    .screenshot("curve_06_save_dialog");
            EsUiTest.clickPoint(g, "Save it there", EsUiTest.at(".__confirm-button__"));
            g.waitUntil("a library curve of it", ctx -> saved(ctx) != null)
                    .check("the same shape", ctx -> saved(ctx).floatCurve.equals(drawn(ctx)))
                    .waitMs(300);
            EsUiTest.clickPoint(g, "click the plot's first key", ctx -> keyPoint(ctx, 0));
            g.waitUntil("it alone selected", ctx -> selected(ctx, 0))
                    .step("change it in place", ctx -> selectedKey(ctx).value = 0.25f)
                    .check(
                            "the saved one's as it was",
                            ctx -> saved(ctx).floatCurve.firstKey().value == 0f);
        });

        s.group(
                "a library curve dragged over the row tints the plot and, dropped, is copied in as a step of its own: one "
                        + "undo takes the drop back alone",
                g -> {
                    float[] start = new float[2];
                    float[] end = new float[2];
                    g.step("arm a drag of a library curve: a line down", ctx -> {
                        CurveFloat dragged = new CurveFloat();
                        dragged.floatCurve.addKey(0.0f, 1.0f);
                        dragged.floatCurve.addKey(1.0f, 0.0f);
                        ctx.put(DROPPED, dragged);
                        EsUiTest.armObjectDrag(ctx, dragged, "a line down");
                    });
                    g.step("aim from it to the plot", ctx -> {
                        System.arraycopy(EsUiTest.at(EsUiTest.DRAG_SOURCE).apply(ctx), 0, start, 0, 2);
                        System.arraycopy(viewFraction(ctx, curveEditor(ctx), 0.5f, 0.5f), 0, end, 0, 2);
                        ctx.input().moveTo(start[0], start[1]);
                    });
                    g.step("press it", ctx -> ctx.input().mouseDown(start[0], start[1], Keys.MOUSE_LEFT));
                    g.step("nudge it", ctx -> ctx.input().dragTo(start[0] + 1, start[1] + 1, Keys.MOUSE_LEFT));
                    g.step("carry it halfway", ctx -> ctx.input()
                            .dragTo((start[0] + end[0]) / 2, (start[1] + end[1]) / 2, Keys.MOUSE_LEFT));
                    g.step("over the plot", ctx -> ctx.input().dragTo(end[0], end[1], Keys.MOUSE_LEFT));
                    g.step("a little further over it", ctx -> ctx.input().dragTo(end[0] + 1, end[1], Keys.MOUSE_LEFT));
                    g.waitUntil("the plot tinted for the drop", ctx -> field(ctx)
                                    .isDroppable())
                            .step("drop it", ctx -> ctx.input().mouseUp(end[0], end[1], Keys.MOUSE_LEFT))
                            .waitUntil(
                                    "copied in", ctx -> drawn(ctx).equals(((CurveFloat) ctx.get(DROPPED)).floatCurve))
                            .check("the tint gone", ctx -> !field(ctx).isDroppable())
                            .key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                            // the step before the drop is the load, as recorded: Ease In as it came in
                            .waitUntil("the drop alone taken back", ctx -> drawn(ctx)
                                    .equals(preset("Ease In")));
                });

        s.group("an Enum Input's +: a row of its enum's first value; a score typed is the table's", g -> {
            scrollDetailsTo(g, "bring the scores into view", ctx -> ctx.el("#es_enum_score_add")
                    .element());
            EsUiTest.clickPoint(g, "+", EsUiTest.at("#es_enum_score_add"));
            g.waitUntil(
                            "one row: Monday, 0",
                            ctx -> enumInput(ctx).enumValueScorePairs.data.size() == 1
                                    && enumInput(ctx).enumValueScorePairs.data.getFirst().enumValue.value
                                            == DayOfWeek.MONDAY)
                    .waitMs(300)
                    .check(
                            "still there a few frames on",
                            ctx -> enumInput(ctx).enumValueScorePairs.data.size() == 1)
                    .step("type 0.7 as its score", ctx -> ((NumberConfigurator)
                                    ctx.el("#es_enum_score_score").element())
                            .textField.setText("0.7"))
                    .waitUntil(
                            "the table's score 0.7",
                            ctx -> Math.abs(enumInput(ctx)
                                                    .enumValueScorePairs
                                                    .data
                                                    .getFirst()
                                                    .score
                                            - 0.7f)
                                    < 1e-4f)
                    .screenshot("curve_07_scores");
        });

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("take the scenario's assets back out", ctx -> {
            var trees = EsUiTest.fileProvider(StateTreeResource.INSTANCE);
            if (trees != null && ctx.get(PATH) != null) {
                trees.removeResource(ctx.get(PATH));
            }
            var curves = EsUiTest.fileProvider(CurveResource.INSTANCE);
            File file = savedFile();
            if (file != null) {
                IResourcePath path = new FilePath(file);
                if (curves != null && curves.hasResource(path)) {
                    curves.removeResource(path);
                }
                if (file.isFile()) {
                    file.delete();
                }
            }
        });
    }

    // ---- reading ----

    private static StateTreeEditorView view(TestContext ctx) {
        for (var open : EsUiTest.editor(ctx).rootWindow.getAllViews()) {
            if (open instanceof StateTreeEditorView tree) {
                return tree;
            }
        }
        return null;
    }

    private static StateTreeEditorData data(TestContext ctx) {
        return view(ctx).document().data();
    }

    private static StateTreeEditorState scored(TestContext ctx) {
        return data(ctx).subTrees.getFirst().children.getFirst();
    }

    private static FloatInput floatInput(TestContext ctx) {
        return (FloatInput) scored(ctx).considerations.get(0).getNode();
    }

    private static EnumInput enumInput(TestContext ctx) {
        return (EnumInput) scored(ctx).considerations.get(1).getNode();
    }

    /** The field's curve, as the tree holds it now. */
    private static RichCurve drawn(TestContext ctx) {
        return floatInput(ctx).responseCurve.curveInfo;
    }

    private static InlineCurveEditor curveEditor(TestContext ctx) {
        return (InlineCurveEditor) ctx.el("#es_curve_field_editor").element();
    }

    private static TextField valueField(TestContext ctx) {
        return (TextField) ctx.el("#es_curve_value").element();
    }

    private static String timeText(TestContext ctx) {
        return ((TextField) ctx.el("#es_curve_time").element()).getValue();
    }

    /** The editor's last undo step, or null for none. */
    static Object lastStep(TestContext ctx) {
        var steps = EsUiTest.editor(ctx).historyView.getUndoStack();
        return steps.isEmpty() ? null : steps.peek();
    }

    /** Whether exactly one undo step has been made since {@code before} was the last: a new one, and {@code before} under it. */
    static boolean oneStepOver(TestContext ctx, Object before) {
        var steps = EsUiTest.editor(ctx).historyView.getUndoStack();
        if (steps.isEmpty() || steps.peek() == before) {
            return false;
        }
        return before == null ? steps.size() == 1 : steps.size() >= 2 && steps.get(steps.size() - 2) == before;
    }

    /** The curve editor window's panel. */
    private static CurveEditorPanel panel(TestContext ctx) {
        return (CurveEditorPanel) ctx.el("#es_curve_field_panel").element();
    }

    private static float[] panelPoint(TestContext ctx, float time, float value) {
        var at = panel(ctx).view.screenFor(time, value);
        return new float[] {at.x, at.y};
    }

    /** A point at fractions of the window plot's time and value ranges, from its bottom left. */
    private static float[] windowFraction(TestContext ctx, float time, float value) {
        var view = panel(ctx).view;
        return panelPoint(ctx, (float) (view.inputMin() + time * (view.inputMax() - view.inputMin())), (float)
                (view.outputMin() + value * (view.outputMax() - view.outputMin())));
    }

    /** The Response Curve's row. */
    private static CurveFieldConfigurator field(TestContext ctx) {
        return (CurveFieldConfigurator) curveEditor(ctx).getParent();
    }

    /** A new curve of the built-in preset {@code name}. */
    private static RichCurve preset(String name) {
        return CurvePresets.ALL.stream()
                .filter(p -> p.name().equals(name))
                .findFirst()
                .orElseThrow()
                .curve()
                .get();
    }

    /** The library's own built-in curve {@code name} — what the menu copies from. */
    private static RichCurve builtIn(String name) {
        for (var entry : AssetLookup.listResourceEntries(CurveResource.INSTANCE)) {
            if (entry.path() instanceof BuiltinPath && entry.getResourceName().equals(name)) {
                return entry.getResource().floatCurve;
            }
        }
        throw new IllegalStateException("no built-in curve " + name);
    }

    /** Where Save puts the field's curve to begin with: the curve library, under the field's name. */
    private static File savedFile() {
        var library = ResourceFolders.library(CurveResource.INSTANCE);
        if (library == null) {
            return null;
        }
        String name = Component.translatable("es.state_tree.property.curve")
                .getString()
                .replace(' ', '_');
        return new File(library.resourceLocation, name + CurveResource.INSTANCE.getFileExtension());
    }

    /** The library curve Save wrote, or null. */
    private static CurveFloat saved(TestContext ctx) {
        File file = savedFile();
        return file == null || !file.isFile()
                ? null
                : CurveResource.INSTANCE.getResourceInstance().getResource(new FilePath(file));
    }

    private static float[] point(TestContext ctx, float time, float value) {
        var at = curveEditor(ctx).screenFor(time, value);
        return new float[] {at.x, at.y};
    }

    /** A point at fractions of an editor's time and value ranges, from its bottom left. */
    private static float[] viewFraction(TestContext ctx, InlineCurveEditor editor, float time, float value) {
        var at = editor.screenFor(
                editor.viewMinInput() + time * (editor.viewMaxInput() - editor.viewMinInput()),
                editor.viewMinOutput() + value * (editor.viewMaxOutput() - editor.viewMinOutput()));
        return new float[] {at.x, at.y};
    }

    private static float[] keyPoint(TestContext ctx, int index) {
        RichCurveKey key = drawn(ctx).key(index);
        return point(ctx, key.time, key.value);
    }

    /**
     * Whether the plot's selection is the node's key {@code index} alone. The plot edits a copy of the node's curve (an empty
     * one is shown as the Linear it scores), so its keys are the node's by time and value, not by identity.
     */
    private static boolean selected(TestContext ctx, int index) {
        var keys = curveEditor(ctx).selectedKeys();
        RichCurveKey kept = drawn(ctx).key(index);
        return keys.size() == 1 && keys.getFirst().time == kept.time && keys.getFirst().value == kept.value;
    }

    private static RichCurveKey selectedKey(TestContext ctx) {
        return curveEditor(ctx).selectedKeys().getFirst();
    }

    /** Whether a key of the plot, not the plot or one of its buttons or fields, is under (time, value). */
    private static boolean keyUnder(TestContext ctx, float time, float value) {
        float[] at = point(ctx, time, value);
        UIElement hit = ctx.requireUI().hitTestAtScreen(at[0], at[1]);
        return hit != null
                && hit != curveEditor(ctx)
                && curveEditor(ctx).isAncestorOf(hit)
                && !(hit instanceof Button)
                && !(hit instanceof TextField)
                && !(hit.getParent() instanceof TextField);
    }

    /** Three pixels right of {@code at}: on the key still, not on its centre. */
    private static float[] beside(float[] at) {
        return rightOf(at, 3);
    }

    private static float[] rightOf(float[] at, float pixels) {
        return new float[] {at[0] + pixels, at[1]};
    }

    /** Within a couple of pixels' worth of the view: a key put where the mouse was. */
    private static boolean near(RichCurveKey key, float time, float value) {
        return Math.abs(key.time - time) < 0.03f && Math.abs(key.value - value) < 0.04f;
    }

    /** Scrolls Details until the element is in view, through the scroll bar. */
    private static void scrollDetailsTo(ScenarioBuilder s, String label, Function<TestContext, UIElement> element) {
        s.step(label, ctx -> {
            UIElement target = element.apply(ctx);
            ScrollerView scroller = null;
            for (UIElement at = target.getParent(); at != null && scroller == null; at = at.getParent()) {
                if (at instanceof ScrollerView view) {
                    scroller = view;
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
    }
}
