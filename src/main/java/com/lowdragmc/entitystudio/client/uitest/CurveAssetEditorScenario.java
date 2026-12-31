package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveCodec;
import com.lowdragmc.entitystudio.core.curve.RichCurveExtrapolation;
import com.lowdragmc.entitystudio.core.curve.RichCurveInterpMode;
import com.lowdragmc.entitystudio.core.curve.RichCurveKey;
import com.lowdragmc.entitystudio.core.curve.RichCurveTangentMode;
import com.lowdragmc.entitystudio.core.curve.RichCurveTangentWeightMode;
import com.lowdragmc.entitystudio.gui.editor.curve.CurveEditorPanel;
import com.lowdragmc.entitystudio.gui.editor.curve.CurveEditorView;
import com.lowdragmc.entitystudio.gui.editor.resource.CurveResource;
import com.lowdragmc.entitystudio.runtime.curve.CurveFloat;
import com.lowdragmc.lowdraglib2.editor.resource.BuiltinResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import java.io.File;
import java.util.List;
import org.lwjgl.glfw.GLFW;

/**
 * <b>The curve asset editor, driven by the mouse and the keyboard</b> (doc 52 §4.18.6): a curve asset opened from the library
 * frames itself; a key dragged lands on the time snap and a grid line, and an undo puts it back; a middle click on the curve
 * inserts a key that Delete removes; a key's right-click menu, the number keys with nothing selected, a marquee and the Value
 * field; a handle dragged turns a key's tangents; Weighted and Flatten from the toolbar; Post-Infinity from the curve's menu;
 * Bake, Smart Snap and Smart Reduce from the Filter window; keys copied, cut and pasted; Smart Snap's Ctrl+H. Each group's
 * name says what it proves.
 */
@LDLRegisterClient(
        name = "es_curve_asset_editor",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class CurveAssetEditorScenario implements UIScenario {

    private static final String NAME = "ScenarioCurveAsset";
    private static final String PATH = "curve_asset_scenario_path";
    private static final String STEP = "curve_asset_scenario_step";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "curve")
                .guiScale(2)
                .scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    /** Three cubic Auto keys: up from 0 to 1 at 1 s, down to 0 at 2 s. */
    private static CurveFloat asset() {
        CurveFloat asset = new CurveFloat();
        for (float[] at : new float[][] {{0, 0}, {1, 1}, {2, 0}}) {
            RichCurveKey key = asset.floatCurve.addKey(at[0], at[1]);
            key.interpMode = RichCurveInterpMode.CUBIC;
        }
        asset.floatCurve.autoSetTangents();
        return asset;
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.settleMs(300)
                .step(
                        "make the curve asset and open it",
                        ctx -> ctx.put(PATH, EsUiTest.addAndOpen(ctx, CurveResource.INSTANCE, NAME, asset())));
        s.waitUntil(
                "its tab",
                ctx -> ctx.exists("#es_curve_asset_panel") && view(ctx).getContentWidth() > 0);

        s.group(
                "it opens framed on its keys: Unreal's auto frame, 50 pixels of the height around them",
                g -> g.waitUntil(
                                "framed",
                                ctx -> view(ctx).inputMin() < 0
                                        && view(ctx).inputMax() > 2
                                        && view(ctx).outputMin() < 0
                                        && view(ctx).outputMax() > 1)
                        .check(
                                "not by more than half the range each side",
                                ctx -> view(ctx).inputMin() > -1 && view(ctx).inputMax() < 3)
                        .screenshot("curve_asset_01_open"));

        s.group("a key dragged lands on the 0.1 s snap and a grid line; Ctrl+Z puts it back", g -> {
            EsUiTest.drag(
                    g,
                    "drag the middle key towards (1.43, 0.71)",
                    ctx -> keyPoint(ctx, 1),
                    ctx -> point(ctx, 1.43, 0.71));
            g.waitUntil("moved to 1.4", ctx -> Math.abs(curve(ctx).key(1).time - 1.4f) < 1e-5f)
                    .check("its value on a line of the value grid", ctx -> {
                        float value = curve(ctx).key(1).value;
                        return value != 1f && panel(ctx).editor.snapValue(value) == value;
                    })
                    .screenshot("curve_asset_02_dragged")
                    .key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                    .waitUntil(
                            "back at (1, 1)",
                            ctx -> curve(ctx).key(1).time == 1f && curve(ctx).key(1).value == 1f);
        });

        s.group("a middle click on the curve inserts a key there, selected; Delete removes it", g -> {
            g.step("middle click on the curve at 0.5 s", ctx -> {
                float[] at = point(ctx, 0.5, curve(ctx).eval(0.5f));
                ctx.input().moveTo(at[0], at[1]);
                ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_MIDDLE);
                ctx.input().mouseUp(at[0], at[1], Keys.MOUSE_MIDDLE);
            });
            g.waitUntil(
                            "four keys, the new one at 0.5",
                            ctx -> curve(ctx).numKeys() == 4
                                    && Math.abs(curve(ctx).key(1).time - 0.5f) < 1e-5f)
                    .check(
                            "cubic Auto, as the key before it",
                            ctx -> curve(ctx).key(1).interpMode == RichCurveInterpMode.CUBIC
                                    && curve(ctx).key(1).tangentMode == RichCurveTangentMode.AUTO)
                    .check("it alone selected", ctx -> panel(ctx)
                            .editor
                            .selectedKeys()
                            .equals(List.of(curve(ctx).key(1))))
                    .key(GLFW.GLFW_KEY_DELETE)
                    .waitUntil("three again", ctx -> curve(ctx).numKeys() == 3);
        });

        s.group(
                "Ctrl+Z while a key is held does nothing, as Unreal can't undo with a change open; the drop is one step",
                g -> {
                    float[] start = new float[2];
                    float[] end = new float[2];
                    g.step("aim at the middle key", ctx -> {
                        System.arraycopy(keyPoint(ctx, 1), 0, start, 0, 2);
                        System.arraycopy(point(ctx, 1.43, 0.71), 0, end, 0, 2);
                        ctx.input().moveTo(start[0], start[1]);
                    });
                    g.step("press it", ctx -> ctx.input().mouseDown(start[0], start[1], Keys.MOUSE_LEFT));
                    g.step("nudge it", ctx -> ctx.input().dragTo(start[0] + 1, start[1] + 1, Keys.MOUSE_LEFT));
                    g.step("drag it towards (1.43, 0.71), held", ctx -> ctx.input()
                            .dragTo(end[0], end[1], Keys.MOUSE_LEFT));
                    // the delete just before is there to be undone, were the undo let through
                    g.waitUntil(
                                    "moved, the drag's change open",
                                    ctx -> Math.abs(curve(ctx).key(1).time - 1.4f) < 1e-5f
                                            && panel(ctx).editor.changeOpen())
                            .key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                            .step("drop it", ctx -> ctx.input().mouseUp(end[0], end[1], Keys.MOUSE_LEFT))
                            .waitUntil("dropped", ctx -> !panel(ctx).editor.changeOpen())
                            .check(
                                    "the undo did nothing: three keys, the middle one at 1.4",
                                    ctx -> curve(ctx).numKeys() == 3
                                            && Math.abs(curve(ctx).key(1).time - 1.4f) < 1e-5f)
                            .key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                            .waitUntil(
                                    "one undo takes the whole drag back",
                                    ctx -> curve(ctx).key(1).time == 1f
                                            && curve(ctx).key(1).value == 1f)
                            .check(
                                    "and only it: the delete before still done",
                                    ctx -> curve(ctx).numKeys() == 3);
                });

        s.group("a key's right-click menu sets Linear; with nothing selected 2 makes every key cubic User", g -> {
            EsUiTest.rightClickPoint(g, "right-click the first key", ctx -> keyPoint(ctx, 0));
            g.waitUntil(
                    "its menu", ctx -> ctx.query().select(".__menu_leaf-node__").count() > 0);
            EsUiTest.clickMenuLeaf(g, "Linear", "Linear");
            g.waitUntil("the first key Linear", ctx -> curve(ctx).key(0).interpMode == RichCurveInterpMode.LINEAR);
            EsUiTest.clickPoint(g, "click empty space: nothing selected", ctx -> point(ctx, 1.0, 0.3));
            g.waitUntil("none selected", ctx -> panel(ctx).editor.selection.isEmpty())
                    .key(GLFW.GLFW_KEY_2)
                    .waitUntil("every key cubic User", ctx -> curve(ctx).keys().stream()
                            .allMatch(key -> key.interpMode == RichCurveInterpMode.CUBIC
                                    && key.tangentMode == RichCurveTangentMode.USER))
                    .waitForTextContains("#es_curve_tangent_mode", "Cubic (flat)");
        });

        s.group(
                "a marquee around two keys selects them; a value typed sets both as it is typed, the typing one undo step",
                g -> {
                    EsUiTest.drag(
                            g,
                            "marquee from the view's top left corner to below the second key",
                            ctx -> viewPoint(ctx, 0.03, 0.06),
                            ctx -> new float[] {point(ctx, 1.2, 0)[0], viewPoint(ctx, 0, 0.97)[1]});
                    g.waitUntil("the two keys selected", ctx -> panel(ctx)
                                    .editor
                                    .selectedKeys()
                                    .equals(List.of(
                                            curve(ctx).key(0), curve(ctx).key(1))))
                            .waitUntil(
                                    "Time shows nothing for two times",
                                    ctx -> panel(ctx).timeField.getValue().isEmpty())
                            .step(
                                    "remember the last undo step",
                                    ctx -> ctx.put(STEP, CurveEditorScenario.lastStep(ctx)))
                            .typeInto("#es_curve_key_value", "0.25")
                            .waitUntil(
                                    "both at 0.25 as it is typed, the field still taken",
                                    ctx -> panel(ctx).valueField.isFocused()
                                            && curve(ctx).key(0).value == 0.25f
                                            && curve(ctx).key(1).value == 0.25f)
                            .key(GLFW.GLFW_KEY_ENTER)
                            .waitUntil(
                                    "the typing one step, on top of the one before it",
                                    ctx -> CurveEditorScenario.oneStepOver(ctx, ctx.get(STEP)))
                            .screenshot("curve_asset_03_marquee")
                            // what the field shows is no number to set: typed back to it, the keys go back where they
                            // were
                            .step(
                                    "remember the last undo step",
                                    ctx -> ctx.put(STEP, CurveEditorScenario.lastStep(ctx)))
                            // Enter may leave the number selected, to be typed over
                            .key(Keys.END)
                            .type("1")
                            .waitUntil(
                                    "both at 0.251 as it is typed",
                                    ctx -> curve(ctx).key(0).value == 0.251f
                                            && curve(ctx).key(1).value == 0.251f)
                            .key(Keys.BACKSPACE)
                            .waitUntil(
                                    "typed back to what it showed: both at 0.25 again",
                                    ctx -> curve(ctx).key(0).value == 0.25f
                                            && curve(ctx).key(1).value == 0.25f)
                            .key(GLFW.GLFW_KEY_ENTER)
                            .frames(3)
                            .check(
                                    "and no step for a typing that moved nothing",
                                    ctx -> CurveEditorScenario.lastStep(ctx) == ctx.get(STEP));
                });

        s.group("a selected key's leaving handle dragged up turns both its tangents (User, not Break)", g -> {
            // a click on a key already selected with others keeps them all (Unreal's, to drag them): clear first
            EsUiTest.clickPoint(g, "click empty space", ctx -> viewPoint(ctx, 0.5, 0.06));
            EsUiTest.clickPoint(g, "select the middle key alone", ctx -> keyPoint(ctx, 1));
            g.waitUntil("it alone", ctx -> panel(ctx)
                            .editor
                            .selectedKeys()
                            .equals(List.of(curve(ctx).key(1))))
                    .step(
                            "make it flat for the handle to sit 60 px to its right",
                            ctx -> panel(ctx).editor.flattenSelection());
            EsUiTest.drag(
                    g,
                    "drag its leaving handle 30 px up",
                    ctx -> handlePoint(ctx, 1, 60, 0),
                    ctx -> handlePoint(ctx, 1, 60, -30));
            g.waitUntil("climbing out of the key", ctx -> curve(ctx).key(1).leaveTangent > 0)
                    .check("about 30 up for 60 across, in the view's units", ctx -> {
                        RichCurveKey key = curve(ctx).key(1);
                        double expected = 0.5 / displayRatio(ctx);
                        return Math.abs(key.leaveTangent - expected) < expected * 0.1;
                    })
                    .check(
                            "the arriving side the same",
                            ctx -> curve(ctx).key(1).arriveTangent == curve(ctx).key(1).leaveTangent)
                    .screenshot("curve_asset_04_handle");
        });

        s.group("Weighted Tangents and Flatten from the toolbar act on the selected key", g -> {
            EsUiTest.clickPoint(g, "Weighted Tangents", EsUiTest.at("#es_curve_weighted"));
            g.waitUntil(
                    "weighted both sides",
                    ctx -> curve(ctx).key(1).tangentWeightMode == RichCurveTangentWeightMode.WEIGHTED_BOTH);
            EsUiTest.clickPoint(g, "Flatten", EsUiTest.at("#es_curve_flatten"));
            g.waitUntil(
                            "flat",
                            ctx -> curve(ctx).key(1).leaveTangent == 0f
                                    && curve(ctx).key(1).arriveTangent == 0f)
                    .check(
                            "still weighted",
                            ctx -> curve(ctx).key(1).tangentWeightMode == RichCurveTangentWeightMode.WEIGHTED_BOTH);
        });

        s.group("Post-Infinity from the curve's own menu, with its keys selected", g -> {
            EsUiTest.clickPoint(g, "click empty space for the plot's keys", ctx -> viewPoint(ctx, 0.5, 0.06));
            g.key(GLFW.GLFW_KEY_A, GLFW.GLFW_MOD_CONTROL)
                    .waitUntil(
                            "all selected", ctx -> panel(ctx).editor.selection.count() == 3);
            EsUiTest.rightClickPoint(
                    g,
                    "right-click the curve between keys",
                    ctx -> point(ctx, 1.5, curve(ctx).eval(1.5f)));
            g.waitUntil(
                    "the curve's menu",
                    ctx -> ctx.query().select(".__menu_branch-node__").count() > 0);
            EsUiTest.hoverMenuBranch(g, "open Post-Infinity", "Post-Infinity");
            g.waitUntil("its entries", ctx -> ctx.query().select(".__menu_leaf-node__").list().stream()
                    .anyMatch(ref -> EsUiTest.textOf(ref.element()).contains("Oscillate")));
            EsUiTest.clickMenuLeaf(g, "Oscillate (Ping Pong)", "Oscillate");
            g.waitUntil(
                            "oscillating after the last key",
                            ctx -> curve(ctx).postInfinityExtrap == RichCurveExtrapolation.OSCILLATE)
                    .screenshot("curve_asset_05_oscillate");
        });

        s.group(
                "the mark round the point the mouse is over is the point's own shape: a Linear key's triangle, a Constant "
                        + "key's square",
                g -> {
                    g.step("a Linear first key and a Constant last key", ctx -> {
                        curve(ctx).key(0).interpMode = RichCurveInterpMode.LINEAR;
                        curve(ctx).key(2).interpMode = RichCurveInterpMode.CONSTANT;
                    });
                    EsUiTest.hoverPoint(g, "over the Linear key", ctx -> keyPoint(ctx, 0));
                    g.frames(3).screenshot("curve_asset_07_mark_triangle");
                    EsUiTest.hoverPoint(g, "over the Constant key", ctx -> keyPoint(ctx, 2));
                    g.frames(3).screenshot("curve_asset_08_mark_square");
                });

        s.group("Filter... Bake on three Linear keys from 0 to 1: a key every 0.1 s, the ends kept", g -> {
            g.step("three Linear keys, nothing selected", ctx -> {
                CurveFloat triangle = new CurveFloat();
                triangle.floatCurve.addKey(0, 0);
                triangle.floatCurve.addKey(0.5f, 1);
                triangle.floatCurve.addKey(1, 0);
                RichCurveCodec.readCurve(RichCurveCodec.writeCurve(triangle.floatCurve), curve(ctx));
                panel(ctx).editor.selection.clear();
            });
            EsUiTest.clickPoint(g, "Filter...", EsUiTest.at("#es_curve_filter"));
            g.waitUntil("the filter window", ctx -> ctx.exists("#es_curve_filter_dialog"))
                    .waitForTextContains("#es_curve_filter_current", "All Visible Curves")
                    .screenshot("curve_asset_06_filter");
            EsUiTest.clickPoint(g, "Apply", EsUiTest.at("#es_curve_filter_apply"));
            g.waitUntil("eleven keys", ctx -> curve(ctx).numKeys() == 11)
                    .check("0, 0.1 … 0.9, 1", ctx -> {
                        RichCurve curve = curve(ctx);
                        for (int i = 0; i < 11; i++) {
                            if (Math.abs(curve.key(i).time - i * 0.1f) > 1e-5f) {
                                return false;
                            }
                        }
                        return true;
                    })
                    .check("read off the triangle", ctx -> Math.abs(curve(ctx).key(3).value - 0.6f) < 1e-5f);
        });

        s.group(
                "clicking into the Value field and out again leaves the key as it is, not as rounded for showing",
                g -> {
                    g.step("close the filter window", ctx -> {
                        if (ctx.exists("#es_curve_filter_dialog")) {
                            ((Dialog) ctx.el("#es_curve_filter_dialog").element()).close();
                        }
                    });
                    g.waitUntil("closed", ctx -> !ctx.exists("#es_curve_filter_dialog"));
                    g.step(
                            "a key the field cannot show exactly: a third",
                            ctx -> curve(ctx).key(3).value = 1f / 3f);
                    EsUiTest.clickPoint(g, "select it", ctx -> keyPoint(ctx, 3));
                    g.waitUntil("the field shows it rounded", ctx -> {
                        String shown = panel(ctx).valueField.getValue();
                        return !shown.isEmpty() && Float.parseFloat(shown) != 1f / 3f;
                    });
                    EsUiTest.clickPoint(g, "click into the Value field", EsUiTest.at("#es_curve_key_value"));
                    g.waitUntil("the field taken", ctx -> panel(ctx).valueField.isFocused());
                    EsUiTest.clickPoint(g, "click an empty spot of the plot", ctx -> viewPoint(ctx, 0.9, 0.3));
                    g.waitUntil(
                                    "the field let go",
                                    ctx -> !panel(ctx).valueField.isFocused())
                            .check(
                                    "the key's value as it was",
                                    ctx -> curve(ctx).key(3).value == 1f / 3f);
                });

        s.group(
                "Ctrl+C copies the selected keys; Ctrl+V pastes them from the time under the mouse, the key in their way "
                        + "replaced, one undo step; Paste Relative from a key's menu lifts them onto that key; Ctrl+X cuts",
                g -> {
                    g.step(
                            "Linear keys (0, 0), (0.5, 1), (1, 0), framed",
                            ctx -> setKeys(ctx, new float[] {0, 0}, new float[] {0.5f, 1}, new float[] {1, 0}));
                    EsUiTest.clickPoint(g, "select the first key", ctx -> keyPoint(ctx, 0));
                    g.keyDown(GLFW.GLFW_KEY_LEFT_SHIFT);
                    EsUiTest.clickPoint(g, "Shift+click the second", ctx -> keyPoint(ctx, 1));
                    g.keyUp(GLFW.GLFW_KEY_LEFT_SHIFT);
                    g.waitUntil(
                                    "both selected",
                                    ctx -> panel(ctx).editor.selection.count() == 2)
                            .step(
                                    "something else on the clipboard",
                                    ctx -> ctx.mc().keyboardHandler.setClipboard("elsewhere"))
                            .key(GLFW.GLFW_KEY_C, GLFW.GLFW_MOD_CONTROL)
                            .waitUntil("the keys on the clipboard", ctx -> ctx.mc()
                                    .keyboardHandler
                                    .getClipboard()
                                    .contains("es_curve_keys"))
                            .step("the mouse over the plot at 0.8 s", ctx -> {
                                float[] at = point(ctx, 0.8, 0.5);
                                ctx.input().moveTo(at[0], at[1]);
                            })
                            .frames(2)
                            .key(GLFW.GLFW_KEY_V, GLFW.GLFW_MOD_CONTROL)
                            .waitUntil("(0, 0) at 0.8 and (0.5, 1) at 1.3, the key at 1 replaced", ctx -> {
                                RichCurve curve = curve(ctx);
                                return curve.numKeys() == 4
                                        && curve.findKey(0.8f) != null
                                        && curve.findKey(0.8f).value == 0f
                                        && curve.findKey(1.3f) != null
                                        && curve.findKey(1.3f).value == 1f
                                        && curve.findKey(1f) == null;
                            })
                            .check("the pasted keys selected", ctx -> panel(ctx)
                                    .editor
                                    .selectedKeys()
                                    .equals(List.of(
                                            curve(ctx).findKey(0.8f), curve(ctx).findKey(1.3f))))
                            .screenshot("curve_asset_10_pasted")
                            .key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                            .waitUntil(
                                    "one undo takes the paste back",
                                    ctx -> curve(ctx).numKeys() == 3
                                            && curve(ctx).findKey(1f) != null)
                            .step("nothing selected, framed again", ctx -> {
                                panel(ctx).editor.selection.clear();
                                panel(ctx).zoomToFit();
                            });
                    EsUiTest.rightClickPoint(g, "right-click the key at (0.5, 1)", ctx -> keyPoint(ctx, 1));
                    g.waitUntil(
                            "its menu",
                            ctx -> ctx.query().select(".__menu_leaf-node__").count() > 0);
                    EsUiTest.clickMenuLeaf(g, "Paste Relative", "Paste Relative");
                    g.waitUntil("lifted by 1 onto it: (0.5, 1) and (1, 2), the keys there replaced", ctx -> {
                        RichCurve curve = curve(ctx);
                        return curve.numKeys() == 3
                                && curve.findKey(0.5f) != null
                                && curve.findKey(0.5f).value == 1f
                                && curve.findKey(1f) != null
                                && curve.findKey(1f).value == 2f;
                    });
                    EsUiTest.clickPoint(
                            g,
                            "click below the keys: the plot has the keyboard again",
                            ctx -> viewPoint(ctx, 0.5, 0.97));
                    g.key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                            .waitUntil(
                                    "undone",
                                    ctx -> curve(ctx).findKey(1f) != null
                                            && curve(ctx).findKey(1f).value == 0f)
                            .step("framed again", ctx -> panel(ctx).zoomToFit());
                    EsUiTest.clickPoint(g, "select the last key", ctx -> keyPoint(ctx, 2));
                    g.waitUntil("it alone selected", ctx -> panel(ctx)
                                    .editor
                                    .selectedKeys()
                                    .equals(List.of(curve(ctx).key(2))))
                            .step(
                                    "something else on the clipboard",
                                    ctx -> ctx.mc().keyboardHandler.setClipboard("elsewhere"))
                            .key(GLFW.GLFW_KEY_X, GLFW.GLFW_MOD_CONTROL)
                            .waitUntil(
                                    "cut: two keys left, it on the clipboard",
                                    ctx -> curve(ctx).numKeys() == 2
                                            && ctx.mc()
                                                    .keyboardHandler
                                                    .getClipboard()
                                                    .contains("es_curve_keys"))
                            .key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                            .waitUntil(
                                    "one undo puts it back", ctx -> curve(ctx).numKeys() == 3);
                });

        s.group("Ctrl+H snaps a selected key off the frames onto the nearest, at the curve's value there", g -> {
            g.step(
                    "Linear keys (0, 0), (0.43, 0.86), (1, 0), framed",
                    ctx -> setKeys(ctx, new float[] {0, 0}, new float[] {0.43f, 0.86f}, new float[] {1, 0}));
            EsUiTest.clickPoint(g, "select the key at 0.43", ctx -> keyPoint(ctx, 1));
            g.waitUntil("it alone selected", ctx -> panel(ctx)
                            .editor
                            .selectedKeys()
                            .equals(List.of(curve(ctx).key(1))))
                    .key(GLFW.GLFW_KEY_H, GLFW.GLFW_MOD_CONTROL)
                    .waitUntil(
                            "at 0.4 of the 10 a second it snaps to, on the line's 0.8 there",
                            ctx -> curve(ctx).key(1).time == 0.4f
                                    && Math.abs(curve(ctx).key(1).value - 0.8f) < 1e-5f)
                    .key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)
                    .waitUntil("one undo puts it back", ctx -> curve(ctx).key(1).time == 0.43f);
        });

        s.group(
                "Filter... lists Smart Snap, which names the rate it snaps to, and Smart Reduce, which on a key every 0.1 s "
                        + "of a rise and fall keeps the ends and the turn with far fewer keys, all Smart Auto",
                g -> {
                    g.step("a key every 0.1 s from 0 to 2, up to 1 and back down", ctx -> {
                        float[][] keys = new float[21][];
                        for (int i = 0; i <= 20; i++) {
                            float time = i * 0.1f;
                            keys[i] = new float[] {time, time <= 1.001f ? time : 2f - time};
                        }
                        setKeys(ctx, keys);
                    });
                    EsUiTest.clickPoint(g, "Filter...", EsUiTest.at("#es_curve_filter"));
                    g.waitUntil("the filter window", ctx -> ctx.exists("#es_curve_filter_dialog"));
                    EsUiTest.clickPoint(g, "Smart Snap", EsUiTest.at("#es_curve_filter_smart_snap"));
                    g.waitForTextContains("#es_curve_filter_smart_snap_about", "10 fps")
                            .waitForTextContains("#es_curve_filter_current", "Smart Snap")
                            .screenshot("curve_asset_11_smart_snap");
                    EsUiTest.clickPoint(g, "Smart Reduce", EsUiTest.at("#es_curve_filter_smart_reduce"));
                    g.waitForTextContains("#es_curve_filter_current", "Smart Reduce")
                            .screenshot("curve_asset_12_smart_reduce");
                    EsUiTest.clickPoint(g, "Apply", EsUiTest.at("#es_curve_filter_apply"));
                    g.waitUntil(
                                    "fewer keys, all cubic Smart Auto",
                                    ctx -> curve(ctx).numKeys() < 21
                                            && curve(ctx).keys().stream()
                                                    .allMatch(key -> key.interpMode == RichCurveInterpMode.CUBIC
                                                            && key.tangentMode == RichCurveTangentMode.SMART_AUTO))
                            .check(
                                    "the ends where they were, a key on the turn",
                                    ctx -> curve(ctx).firstKey().time == 0f
                                            && curve(ctx).lastKey().time == 2f
                                            && curve(ctx).findKey(1f) != null)
                            .step("close the filter window", ctx -> ((Dialog)
                                            ctx.el("#es_curve_filter_dialog").element())
                                    .close())
                            .waitUntil("closed", ctx -> !ctx.exists("#es_curve_filter_dialog"));
                });

        s.group(
                "the Resources panel draws each curve's shape in its cell — the scenario's curve, then the built-in presets",
                g -> g.step(
                                "show the project's curves",
                                ctx -> EsUiTest.openResourceType(
                                        ctx, CurveResource.INSTANCE, EsUiTest.fileProvider(CurveResource.INSTANCE)))
                        .frames(3)
                        .screenshot("curve_asset_13_resources")
                        .step(
                                "show the presets",
                                ctx -> EsUiTest.openResourceType(ctx, CurveResource.INSTANCE, presets()))
                        .frames(3)
                        .screenshot("curve_asset_14_presets"));

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("take the scenario's curve back out", ctx -> {
            var curves = EsUiTest.fileProvider(CurveResource.INSTANCE);
            IResourcePath path = ctx.get(PATH);
            if (curves != null && path != null) {
                if (curves.hasResource(path)) {
                    curves.removeResource(path);
                }
                File file = path instanceof FilePath files ? files.file : null;
                if (file != null && file.isFile()) {
                    file.delete();
                }
            }
        });
    }

    /** The working curve made Linear keys at {@code positions}, nothing selected, framed on them. */
    private static void setKeys(TestContext ctx, float[]... positions) {
        RichCurve keys = new RichCurve();
        for (float[] at : positions) {
            keys.addKey(at[0], at[1]);
        }
        RichCurveCodec.readCurve(RichCurveCodec.writeCurve(keys), curve(ctx));
        panel(ctx).editor.selection.clear();
        panel(ctx).zoomToFit();
    }

    // ---- reading ----

    private static BuiltinResourceProvider<CurveFloat> presets() {
        for (var providers : CurveResource.INSTANCE
                .getResourceInstance()
                .getBuiltinProviders()
                .values()) {
            for (var provider : providers) {
                if (provider instanceof BuiltinResourceProvider<CurveFloat> builtin) {
                    return builtin;
                }
            }
        }
        throw new IllegalStateException("no built-in curve provider");
    }

    private static CurveEditorPanel panel(TestContext ctx) {
        return (CurveEditorPanel) ctx.el("#es_curve_asset_panel").element();
    }

    private static CurveEditorView view(TestContext ctx) {
        return panel(ctx).view;
    }

    /** The tab's working curve — what the editor edits until Save. */
    private static RichCurve curve(TestContext ctx) {
        return panel(ctx).editor.curve();
    }

    private static float[] point(TestContext ctx, double time, double value) {
        var at = view(ctx).screenFor(time, value);
        return new float[] {at.x, at.y};
    }

    private static float[] keyPoint(TestContext ctx, int index) {
        RichCurveKey key = curve(ctx).key(index);
        return point(ctx, key.time, key.value);
    }

    /** A point at fractions of the plot's width and height, from its top left. */
    private static float[] viewPoint(TestContext ctx, double fx, double fy) {
        CurveEditorView view = view(ctx);
        return new float[] {
            (float) (view.getContentX() + fx * view.getContentWidth()),
            (float) (view.getContentY() + fy * view.getContentHeight())
        };
    }

    /** A point {@code dx, dy} pixels from a key. */
    private static float[] handlePoint(TestContext ctx, int index, float dx, float dy) {
        float[] key = keyPoint(ctx, index);
        return new float[] {key[0] + dx, key[1] + dy};
    }

    /** Pixels a unit of value over pixels a second — Unreal's {@code DisplayRatio}. */
    private static double displayRatio(TestContext ctx) {
        CurveEditorView view = view(ctx);
        double pixelsPerInput = view.getContentWidth() / (view.inputMax() - view.inputMin());
        double pixelsPerOutput = view.getContentHeight() / (view.outputMax() - view.outputMin());
        return pixelsPerOutput / pixelsPerInput;
    }
}
