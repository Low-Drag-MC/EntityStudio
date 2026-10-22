package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveInterpMode;
import com.lowdragmc.entitystudio.core.curve.RichCurveKey;
import com.lowdragmc.entitystudio.core.curve.RichCurveTangentMode;
import com.lowdragmc.entitystudio.core.statetree.PropertyBindingPath;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConsiderations.EnumInput;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorBindings;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorNode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionBehavior;
import com.lowdragmc.entitystudio.gui.editor.curve.InlineCurveEditor;
import com.lowdragmc.entitystudio.gui.editor.resource.CurveResource;
import com.lowdragmc.entitystudio.gui.editor.resource.StateTreeResource;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeEditorView;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.entitystudio.runtime.curve.CurveFloat;
import com.lowdragmc.entitystudio.runtime.curve.RuntimeFloatCurve;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponentSchema;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeFloatInputConsideration;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import org.lwjgl.glfw.GLFW;

import java.io.File;
import java.time.DayOfWeek;
import java.util.function.Function;

/**
 * <b>The curve editors and the score table</b> (doc 52 §4.18.6): a Float Input's Response Curve drawn in Details — Unreal's
 * legacy {@code SCurveEditor} gestures, its pop-out window over the same curve, a curve asset named in its place (read-only,
 * converted back), one created from it — and an Enum Input's score per value. Each group's name says what it proves.
 */
@LDLRegisterClient(name = "es_curve_editor", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class CurveEditorScenario implements UIScenario {

    private static final String NAME = "ScenarioCurves";
    private static final String PATH = "curve_scenario_path";
    private static final String EXTERNAL = "curve_scenario_external";
    private static final String CREATED = "curve_scenario_created";
    private static final String TANGENT = "curve_scenario_tangent";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "curve").guiScale(2).scenarioTimeoutMs(180_000)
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
        StateTreeEditorNode<StateTreeFloatInputConsideration> input = scored.addConsideration(
                new StateTreeFloatInputConsideration());
        data.addPropertyBinding(data.rootParametersId, "Health", input.id, "input");
        StateTreeEditorNode<EnumInput> day = scored.addConsideration(new EnumInput());
        StateTreeEditorBindings.bind(data, PropertyBindingPath.parse(data.rootParametersId, "Day"),
                PropertyBindingPath.parse(day.id, "input"));
        return data;
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);

        s.settleMs(300).step("make the tree and open it", ctx ->
                ctx.put(PATH, EsUiTest.addAndOpen(ctx, StateTreeResource.INSTANCE, NAME, StateTreeCodec.write(tree()))));
        s.waitUntil("open", ctx -> view(ctx) != null && ctx.exists("#es_st_row_" + scored(ctx).id));
        EsUiTest.clickPoint(s, "select Scored", ctx -> EsUiTest.at("#es_st_row_" + scored(ctx).id).apply(ctx));
        s.waitUntil("its Details: the Response Curve's editor", ctx -> ctx.exists("#es_runtime_curve_editor"));
        EsUiTest.clickPoint(s, "open the Response Curve group (closed to begin with, as Unreal's struct rows are)", ctx -> {
            for (UIElement at = curveEditor(ctx).getParent(); at != null; at = at.getParent()) {
                if (at instanceof ConfiguratorGroup group && group.isCollapse()) {
                    UIElement line = group.lineContainer;
                    return new float[]{line.getPositionX() + 10, line.getPositionY() + line.getSizeHeight() / 2};
                }
            }
            throw new IllegalStateException("no closed group around the curve editor");
        });
        s.waitUntil("the curve editor shown", ctx -> curveEditor(ctx).isDisplayed());
        scrollDetailsTo(s, "bring the curve into view", ctx -> curveEditor(ctx));

        s.group("an empty curve opens framed as Unreal frames one — time -0.1 to 2.1, value -0.6 to 1.6", g -> g
                .waitUntil("framed", ctx -> Math.abs(curveEditor(ctx).viewMinInput() + 0.1f) < 1e-4f
                        && Math.abs(curveEditor(ctx).viewMaxInput() - 2.1f) < 1e-4f)
                .check("value -0.6 to 1.6", ctx -> Math.abs(curveEditor(ctx).viewMinOutput() + 0.6f) < 1e-4f
                        && Math.abs(curveEditor(ctx).viewMaxOutput() - 1.6f) < 1e-4f)
                .screenshot("curve_01_empty"));

        s.group("Shift+click away from the curve adds a key where the mouse is: Linear, Auto, selected, the fields show it",
                g -> {
            g.keyDown(GLFW.GLFW_KEY_LEFT_SHIFT);
            EsUiTest.clickPoint(g, "Shift+click at (1, 0.5)", ctx -> point(ctx, 1.0f, 0.5f));
            g.keyUp(GLFW.GLFW_KEY_LEFT_SHIFT);
            g.waitUntil("one key, near (1, 0.5)", ctx -> drawn(ctx).numKeys() == 1
                            && near(drawn(ctx).key(0), 1.0f, 0.5f))
                    .check("Linear, Auto, tangents 0", ctx -> {
                        RichCurveKey key = drawn(ctx).key(0);
                        return key.interpMode == RichCurveInterpMode.LINEAR && key.tangentMode == RichCurveTangentMode.AUTO
                                && key.arriveTangent == 0 && key.leaveTangent == 0;
                    })
                    .check("selected", ctx -> curveEditor(ctx).selectedKeys().equals(java.util.List.of(drawn(ctx).key(0))))
                    .waitUntil("the time and value fields shown", ctx -> ctx.exists("#es_curve_time")
                            && ctx.el("#es_curve_time").element().isDisplayed())
                    .screenshot("curve_02_one_key");
        });

        s.group("Shift+click on the line adds the key on it: one key is its value everywhere, so at 0.5", g -> {
            g.keyDown(GLFW.GLFW_KEY_LEFT_SHIFT);
            EsUiTest.clickPoint(g, "Shift+click on the line at time 0.2", ctx -> point(ctx, 0.2f, drawn(ctx).key(0).value));
            g.keyUp(GLFW.GLFW_KEY_LEFT_SHIFT);
            g.waitUntil("two keys, the new one at the line's value", ctx -> drawn(ctx).numKeys() == 2
                    && Math.abs(drawn(ctx).key(0).time - 0.2f) < 0.03f
                    && drawn(ctx).key(0).value == drawn(ctx).key(1).value);
        });

        s.group("a right click on a key opens Unreal's key menu; Auto makes it cubic and works its tangents out", g -> {
            g.keyDown(GLFW.GLFW_KEY_LEFT_SHIFT);
            // below the plot's Time / Value fields, which sit along its top
            EsUiTest.clickPoint(g, "a third key, higher, at time 1.8", ctx -> point(ctx, 1.8f, 1.0f));
            g.keyUp(GLFW.GLFW_KEY_LEFT_SHIFT);
            g.waitUntil("three keys", ctx -> drawn(ctx).numKeys() == 3);
            EsUiTest.rightClickPoint(g, "right-click the middle key", ctx -> keyPoint(ctx, 1));
            g.waitUntil("the key menu", ctx -> ctx.query().select(".__menu_leaf-node__").count() > 0);
            EsUiTest.clickMenuLeaf(g, "Auto", "Auto");
            g.waitUntil("the middle key cubic Auto", ctx -> drawn(ctx).key(1).interpMode == RichCurveInterpMode.CUBIC
                            && drawn(ctx).key(1).tangentMode == RichCurveTangentMode.AUTO)
                    .check("its tangents worked out: the slope from the first key to the last", ctx -> {
                        RichCurve curve = drawn(ctx);
                        RichCurveKey prev = curve.key(0);
                        RichCurveKey key = curve.key(1);
                        RichCurveKey next = curve.key(2);
                        float expected = ((key.value - prev.value) + (next.value - key.value)) / (next.time - prev.time);
                        return Math.abs(key.leaveTangent - expected) < 1e-4f && key.arriveTangent == key.leaveTangent;
                    })
                    .screenshot("curve_03_auto");
        });

        s.group("Shift+click works no other key's tangents out, as Unreal's AddNewKey: the Auto key keeps its own", g -> {
            g.step("remember the Auto key's tangent", ctx -> ctx.put(TANGENT, drawn(ctx).key(1).leaveTangent));
            g.keyDown(GLFW.GLFW_KEY_LEFT_SHIFT);
            // worked out again, its tangent would be the slope to this key: (0.2 - 0.5) / (1.4 - 0.2)
            EsUiTest.clickPoint(g, "Shift+click at (1.4, 0.2), between it and the last", ctx -> point(ctx, 1.4f, 0.2f));
            g.keyUp(GLFW.GLFW_KEY_LEFT_SHIFT);
            g.waitUntil("four keys", ctx -> drawn(ctx).numKeys() == 4)
                    .check("the Auto key's tangents as they were", ctx -> {
                        float was = ctx.get(TANGENT);
                        RichCurveKey key = drawn(ctx).key(1);
                        return key.leaveTangent == was && key.arriveTangent == was;
                    })
                    .key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                    .waitUntil("undone: the three keys", ctx -> drawn(ctx).numKeys() == 3);
        });

        s.group("a key dragged moves to where it is dropped; Delete deletes it and an undo brings it back", g -> {
            EsUiTest.drag(g, "drag the last key to (1.5, 1.0)", ctx -> keyPoint(ctx, 2), ctx -> point(ctx, 1.5f, 1.0f));
            g.waitUntil("moved", ctx -> drawn(ctx).numKeys() == 3 && near(drawn(ctx).key(2), 1.5f, 1.0f))
                    // ⚠️ no click to select it: a click this soon after the drop is a double-click (300 ms), which opens
                    // the pop-out — and the drag already selected it alone, as Unreal's does
                    .waitUntil("it alone selected", ctx -> curveEditor(ctx).selectedKeys().equals(
                            java.util.List.of(drawn(ctx).key(2))));
            g.key(GLFW.GLFW_KEY_DELETE, 0)
                    .waitUntil("deleted", ctx -> drawn(ctx).numKeys() == 2)
                    .key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                    .waitUntil("back", ctx -> drawn(ctx).numKeys() == 3)
                    .check("where the drag left it: one undo takes back the delete alone, each gesture its own step",
                            ctx -> near(drawn(ctx).key(2), 1.5f, 1.0f));
        });

        s.group("a double-click on a Fit button is two presses of it, as Unreal's button takes one: no pop-out", g -> {
            EsUiTest.doubleClick(g, "double-click Fit Horizontal", EsUiTest.at("#es_curve_fit_horizontal"));
            g.frames(5).checkNotExists("#es_runtime_curve_popout");
        });

        s.group("a double-click opens the pop-out over the same curve: a key added there is the Details' curve's too", g -> {
            // the undo before re-framed the plot on the curve put back: aim by the view, below the Time / Value fields
            EsUiTest.doubleClick(g, "double-click an empty spot", ctx -> viewFraction(ctx, curveEditor(ctx), 0.15f, 0.75f));
            g.waitUntil("the pop-out", ctx -> ctx.exists("#es_runtime_curve_popout_editor"))
                    .waitUntil("framed on the keys", ctx -> popOut(ctx).viewMaxInput() < 2.0f)
                    .screenshot("curve_04_popout");
            g.keyDown(GLFW.GLFW_KEY_LEFT_SHIFT);
            EsUiTest.clickPoint(g, "Shift+click in it, away from the curve", ctx -> viewFraction(ctx, popOut(ctx), 0.5f, 0.3f));
            g.keyUp(GLFW.GLFW_KEY_LEFT_SHIFT);
            g.waitUntil("the Details' curve has it", ctx -> drawn(ctx).numKeys() == 4)
                    .step("close the pop-out", ctx -> ((Dialog) ctx.el("#es_runtime_curve_popout").element()).close())
                    .waitUntil("closed", ctx -> !ctx.exists("#es_runtime_curve_popout"));
        });

        s.group("an asset named in its place is shown and takes no edit; Convert copies its keys back and clears the name",
                g -> {
            g.step("a curve asset of two keys in the library, named", ctx -> {
                var provider = EsUiTest.fileProvider(CurveResource.INSTANCE);
                IResourcePath path = provider.createSubPath("ScenarioExternal");
                CurveFloat asset = new CurveFloat();
                asset.floatCurve.addKey(0.0f, 0.25f);
                asset.floatCurve.addKey(2.0f, 0.75f);
                provider.addResource(path, asset);
                ctx.put(EXTERNAL, path);
                view(ctx).edit("es.state_tree.editor.undo.set_property",
                        () -> held(ctx).externalCurve = AssetRef.of(path.getPathWithType()));
            });
            g.waitUntil("the asset's curve shown", ctx -> curveEditor(ctx).viewMaxInput() > 2.0f
                            && ctx.el("#es_runtime_curve_convert").element().isActive())
                    .screenshot("curve_05_external");
            g.keyDown(GLFW.GLFW_KEY_LEFT_SHIFT);
            EsUiTest.clickPoint(g, "Shift+click away from the asset's line", ctx -> viewFraction(ctx, curveEditor(ctx), 0.5f, 0.2f));
            g.keyUp(GLFW.GLFW_KEY_LEFT_SHIFT);
            g.waitMs(200)
                    .check("no key added to either", ctx -> held(ctx).editorCurveData.numKeys() == 4 && asset(ctx) != null
                            && asset(ctx).floatCurve.numKeys() == 2)
                    .check("Create External Curve off while one is named",
                            ctx -> !ctx.el("#es_runtime_curve_create").element().isActive());
            EsUiTest.clickPoint(g, "Convert to Internal Curve", EsUiTest.at("#es_runtime_curve_convert"));
            g.waitUntil("the name cleared", ctx -> held(ctx).externalCurve.isEmpty())
                    .check("the drawn keys now the asset's", ctx -> held(ctx).editorCurveData.numKeys() == 2
                            && held(ctx).editorCurveData.key(0).value == 0.25f
                            && held(ctx).editorCurveData.key(1).value == 0.75f);
        });

        s.group("Create External Curve saves the drawn keys as an asset where the dialog says, and names it", g -> {
            EsUiTest.clickPoint(g, "Create External Curve", EsUiTest.at("#es_runtime_curve_create"));
            g.waitUntil("asked where", ctx -> ctx.query().type(Dialog.class).count() > 0)
                    .screenshot("curve_06_create_dialog");
            EsUiTest.clickPoint(g, "Save it there", EsUiTest.at(".__confirm-button__"));
            g.waitUntil("named", ctx -> !held(ctx).externalCurve.isEmpty())
                    .check("a file of the drawn keys", ctx -> {
                        IResourcePath path = IResourcePath.parse(held(ctx).externalCurve.ref());
                        ctx.put(CREATED, path);
                        CurveFloat created = asset(ctx);
                        return path != null && created != null && created.floatCurve.numKeys() == 2
                                && created.floatCurve.key(1).value == 0.75f;
                    });
        });

        s.group("an Enum Input's +: a row of its enum's first value; a score typed is the table's", g -> {
            scrollDetailsTo(g, "bring the scores into view", ctx -> ctx.el("#es_enum_score_add").element());
            EsUiTest.clickPoint(g, "+", EsUiTest.at("#es_enum_score_add"));
            g.waitUntil("one row: Monday, 0", ctx -> enumInput(ctx).enumValueScorePairs.data.size() == 1
                            && enumInput(ctx).enumValueScorePairs.data.getFirst().enumValue.value == DayOfWeek.MONDAY)
                    .waitMs(300)
                    .check("still there a few frames on", ctx -> enumInput(ctx).enumValueScorePairs.data.size() == 1)
                    .step("type 0.7 as its score", ctx -> ((NumberConfigurator) ctx.el("#es_enum_score_score").element())
                            .textField.setText("0.7"))
                    .waitUntil("the table's score 0.7", ctx ->
                            Math.abs(enumInput(ctx).enumValueScorePairs.data.getFirst().score - 0.7f) < 1e-4f)
                    .screenshot("curve_07_scores");
        });

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("take the scenario's assets back out", ctx -> {
            var trees = EsUiTest.fileProvider(StateTreeResource.INSTANCE);
            if (trees != null && ctx.get(PATH) != null) {
                trees.removeResource(ctx.get(PATH));
            }
            var curves = EsUiTest.fileProvider(CurveResource.INSTANCE);
            for (String key : new String[]{EXTERNAL, CREATED}) {
                IResourcePath path = ctx.get(key);
                if (path != null) {
                    if (curves != null && curves.hasResource(path)) {
                        curves.removeResource(path);
                    }
                    File file = path instanceof com.lowdragmc.lowdraglib2.editor.resource.FilePath files ? files.file : null;
                    if (file != null && file.isFile()) {
                        file.delete();
                    }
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

    private static StateTreeFloatInputConsideration floatInput(TestContext ctx) {
        return (StateTreeFloatInputConsideration) scored(ctx).considerations.get(0).getNode();
    }

    private static EnumInput enumInput(TestContext ctx) {
        return (EnumInput) scored(ctx).considerations.get(1).getNode();
    }

    private static RuntimeFloatCurve held(TestContext ctx) {
        return floatInput(ctx).responseCurve.curveInfo;
    }

    /** The drawn curve, as the tree holds it now. */
    private static RichCurve drawn(TestContext ctx) {
        return held(ctx).editorCurveData;
    }

    private static CurveFloat asset(TestContext ctx) {
        String ref = held(ctx).externalCurve.ref();
        IResourcePath path = ref.isEmpty() ? ctx.get(EXTERNAL) : IResourcePath.parse(ref);
        return path == null ? null : CurveResource.INSTANCE.getResourceInstance().getResource(path);
    }

    private static InlineCurveEditor curveEditor(TestContext ctx) {
        return (InlineCurveEditor) ctx.el("#es_runtime_curve_editor").element();
    }

    private static InlineCurveEditor popOut(TestContext ctx) {
        return (InlineCurveEditor) ctx.el("#es_runtime_curve_popout_editor").element();
    }

    private static float[] point(TestContext ctx, float time, float value) {
        var at = curveEditor(ctx).screenFor(time, value);
        return new float[]{at.x, at.y};
    }

    /** A point at fractions of an editor's time and value ranges, from its bottom left. */
    private static float[] viewFraction(TestContext ctx, InlineCurveEditor editor, float time, float value) {
        var at = editor.screenFor(editor.viewMinInput() + time * (editor.viewMaxInput() - editor.viewMinInput()),
                editor.viewMinOutput() + value * (editor.viewMaxOutput() - editor.viewMinOutput()));
        return new float[]{at.x, at.y};
    }

    private static float[] keyPoint(TestContext ctx, int index) {
        RichCurveKey key = drawn(ctx).key(index);
        return point(ctx, key.time, key.value);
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
