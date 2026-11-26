package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.render.ClothDebugLines;
import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.cloth.ClothBuild;
import com.lowdragmc.entitystudio.core.cloth.ClothMask;
import com.lowdragmc.entitystudio.core.cloth.ClothTarget;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.gui.editor.cloth.ClothContainer;
import com.lowdragmc.entitystudio.gui.editor.cloth.ClothEditorState;
import com.lowdragmc.entitystudio.gui.editor.cloth.ClothEditorView;
import com.lowdragmc.entitystudio.gui.editor.cloth.ClothParts;
import com.lowdragmc.entitystudio.gui.editor.cloth.ClothRefConfigurator;
import com.lowdragmc.entitystudio.gui.editor.cloth.ClothViewOptions;
import com.lowdragmc.entitystudio.gui.editor.cloth.NewClothDialog;
import com.lowdragmc.entitystudio.gui.editor.example.CharacterExample;
import com.lowdragmc.entitystudio.gui.editor.example.ClothExample;
import com.lowdragmc.entitystudio.gui.editor.prefab.ESObjectInspector;
import com.lowdragmc.entitystudio.gui.editor.preview.EditorMeta;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClothResource;
import com.lowdragmc.entitystudio.gui.editor.resource.DraggedAsset;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.runtime.prefab.ClothInstance;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;
import java.util.regex.Pattern;
import net.minecraft.client.resources.language.I18n;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

/**
 * <b>The cloth editor</b> (doc 72 §5), as a first-time author uses it to make a cape, all from code-built assets — no
 * dev assets: the cloth example's cape mesh picked in New Cloth…, a name no file can have refused, its cape part found on
 * its own; the new cloth opened pinned all over and saying so; a stroke painted, undone and redone; Clear, Fill, the top
 * row erased to pin it; a second layer with a gradient and a smoothing on it, renamed and the rename undone; a Max
 * Distance layer turned on in another's place and saying which it turned off; the skin blend painted along the shoulders,
 * undone to none and redone; Simulate bringing the Preview tab forward, the cloth built with the skin blend, blown out by
 * the preview's wind against still air and the other way, held within a narrowed Max Distance; the renderer's cloth
 * picker offering only this mesh's cloths, and Create Copy asking where it can be seen; the example's own cape opened
 * simulating; last, the meshes imported again changed — the cape's parts reordered, the flag's pole gone — and Remap
 * Paint putting the paint back on the right part.
 *
 * <p>Every assertion reads the tab's cloth, its state, the running cloth or the library — never a widget back. The
 * screenshots, at the default size and at a narrow one, are taken where a step has just asserted what they show.
 */
@LDLRegisterClient(
        name = "es_cloth_editor",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ClothEditorScenario implements UIScenario {

    private static final String NAME = "ClothEditorTest";
    private static final String BUILT = "cloth_editor.built";
    private static final String MESH = "cloth_editor.mesh";
    private static final String PATH = "cloth_editor.path";
    private static final String BEFORE = "cloth_editor.before";
    private static final String AFTER = "cloth_editor.after";
    private static final String FROM = "cloth_editor.from";
    private static final String TO = "cloth_editor.to";
    private static final String GUI_SCALE = "cloth_editor.gui_scale";
    private static final String WIDE = "cloth_editor.wide";
    private static final String MASKS = "cloth_editor.masks";
    private static final String CAPE_MESH = "cloth_editor.cape_mesh";
    private static final String FLAG_MESH = "cloth_editor.flag_mesh";
    private static final String STILL = "cloth_editor.still";
    private static final String DOWNWIND = "cloth_editor.downwind";
    private static final String PICKED = "cloth_editor.picked";
    private static final String DEBUG_OFF = "cloth_editor.debug_off";
    private static final String WEARER = "cloth_editor.wearer";
    private static final String ROW_PATH = "cloth_editor.row_path";

    private static final int COLUMNS = ClothExample.CAPE_COLUMNS;
    private static final int ROWS = ClothExample.CAPE_ROWS;
    private static final int FLAG_COLUMNS = ClothExample.FLAG_COLUMNS;
    private static final int FLAG_ROWS = ClothExample.FLAG_ROWS;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "cloth", "editor")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.teardown("put the gui scale back", ctx -> {
            Integer scale = ctx.get(GUI_SCALE);
            if (scale != null && !scale.equals(ctx.mc().options.guiScale().get())) {
                ctx.mc().options.guiScale().set(scale);
                ctx.mc().resizeDisplay();
            }
        });
        s.teardown("the meshes as the example wrote them, if a step imported them again changed", ctx -> {
            for (String key : new String[] {CAPE_MESH, FLAG_MESH}) {
                Mesh original = ctx.get(key);
                if (original != null) {
                    writeMesh(original);
                }
            }
        });
        s.teardown("take the cloths this made out of the library", ctx -> {
            IResourceProvider<ClothAsset> provider = EsUiTest.fileProvider(ClothResource.INSTANCE);
            for (String key : new String[] {PATH, ROW_PATH}) {
                IResourcePath path = ctx.get(key);
                if (path != null && provider != null && provider.hasResource(path)) {
                    provider.removeResource(path);
                    EditorMeta.forget(path);
                }
            }
        });
        s.step("the brush as it comes, whatever an earlier run left", ctx -> {
            ClothViewOptions.setRadius(ClothViewOptions.DEFAULT_RADIUS);
            ClothViewOptions.setStrength(1);
            ClothViewOptions.setHardness(0.5f);
            ClothViewOptions.setAutoRange(false);
            for (ClothDebugLines.View view : ClothDebugLines.View.values()) {
                ClothViewOptions.setDebug(view, false);
            }
        });
        s.settleMs(400).step("build the cloth example: a flag and a cape, their meshes, skeletons and cloths", ctx -> {
            ClothExample.Built built = ClothExample.install(NAME);
            ctx.put(BUILT, built);
            ClothAsset cape = AssetLookup.findByRef(ClothResource.INSTANCE, built.capeCloth());
            ctx.require("the example's cape is in the library", cape != null);
            ctx.put(MESH, cape.mesh);
            removeLeftovers(ctx);
        });

        create(s);
        paint(s);
        layers(s);
        skinBlend(s);
        parts(s);
        simulate(s);
        picker(s);
        rendererRow(s);
        example(s);
        // last: it imports the cape's mesh again, changed, which every cloth on it notices
        stale(s);
    }

    // ------------------------------------------------------------------ New Cloth…

    private static void create(ScenarioBuilder s) {
        s.step(
                "the Cloth resources, the library's folder",
                ctx -> ctx.require(
                        "the cloth panel is there",
                        EsUiTest.openResourceType(
                                ctx, ClothResource.INSTANCE, EsUiTest.fileProvider(ClothResource.INSTANCE))));
        s.settleMs(400);
        EsUiTest.rightClickPoint(s, "right-click the panel", ctx -> {
            ResourceProviderContainer<?> panel = EsUiTest.providerContainer(
                    ctx, ClothResource.INSTANCE, EsUiTest.fileProvider(ClothResource.INSTANCE));
            ctx.require("the library's cloth panel", panel != null);
            return new float[] {
                panel.getPositionX() + panel.getSizeWidth() * 0.5f, panel.getPositionY() + panel.getSizeHeight() * 0.9f
            };
        });
        EsUiTest.clickMenuLeaf(s, "New Cloth…", I18n.get("es.cloth.new"));
        s.waitUntil("the New Cloth dialog", ctx -> NewClothDialog.open() != null)
                .check(
                        "with no mesh it cannot be made, and says why",
                        ctx -> !ctx.el("#es_cloth_new_create").element().isActive()
                                && EsUiTest.textOf(ctx.el("#es_cloth_new_why").element())
                                        .contains(I18n.get("es.cloth.new.why.no_mesh")))
                .step("arm a drag of the cape's mesh, as from the Mesh panel", ctx -> {
                    String ref = ctx.get(MESH);
                    Mesh mesh = AssetLookup.findByRef(MeshResource.INSTANCE, ref);
                    EsUiTest.armObjectDrag(ctx, new DraggedAsset(mesh, IResourcePath.parse(ref)), "cape mesh");
                });
        EsUiTest.drag(
                s, "drop it on the Mesh row", EsUiTest.at(EsUiTest.DRAG_SOURCE), EsUiTest.at("#es_cloth_new_mesh"));
        s.waitUntil(
                        "the mesh picked; Create can be pressed",
                        ctx -> ctx.el("#es_cloth_new_create").element().isActive())
                .check("the cloth part found: the cape, the part on bones after the body", ctx -> {
                    @SuppressWarnings("unchecked")
                    SelectorConfigurator<Integer> part = (SelectorConfigurator<Integer>)
                            ctx.el("#es_cloth_new_part").element();
                    String ref = ctx.get(MESH);
                    Mesh mesh = AssetLookup.findByRef(MeshResource.INSTANCE, ref);
                    String cape = ClothParts.label(ref, mesh, ClothExample.CLOTH_SUBMESH)
                            .getString();
                    ctx.log("the part picked: " + part.getValue() + ", shown as " + EsUiTest.textOf(part.selector));
                    return Integer.valueOf(ClothExample.CLOTH_SUBMESH).equals(part.getValue())
                            && EsUiTest.textOf(part.selector).contains(cape);
                })
                .step("a name no file can have", ctx -> {
                    ctx.put(BEFORE, nameField(ctx).getValue());
                    nameField(ctx).setText("cape/one", true);
                })
                .waitUntil(
                        "refused, and the red line says why",
                        ctx -> !ctx.el("#es_cloth_new_create").element().isActive()
                                && EsUiTest.textOf(ctx.el("#es_cloth_new_why").element())
                                        .equals(I18n.get("es.cloth.new.why.bad_name")))
                .step("the name it suggested, back", ctx -> nameField(ctx).setText(ctx.get(BEFORE), true))
                .waitUntil(
                        "Create can be pressed again",
                        ctx -> ctx.el("#es_cloth_new_create").element().isActive())
                .screenshot("cloth_new_dialog");
        // pressed and let go in one step: the press makes it and closes the dialog
        EsUiTest.clickPoint(s, "Create", EsUiTest.at("#es_cloth_new_create"));
        s.waitUntil("the new cloth opens in its own tab", ctx -> view(ctx) != null);
        EsUiTest.collapseScene(s, ClothEditorScenario::view);
        s.timeoutMs(20_000)
                .waitUntil(
                        "the cape on its skeleton, posed to paint on",
                        ctx -> view(ctx).preview().painter().posed())
                .check("it opened to be painted: everything is pinned", ctx -> {
                    ClothAsset asset = asset(ctx);
                    ClothMask distance = asset.enabledMask(ClothTarget.MAX_DISTANCE);
                    ctx.log("parts " + asset.renderSubmesh + "/" + asset.simSubmesh + ", " + asset.particleCount()
                            + " vertices");
                    return state(ctx).mode() == ClothEditorState.Mode.PAINT
                            && asset.renderSubmesh == ClothExample.CLOTH_SUBMESH
                            && asset.particleCount() == COLUMNS * ROWS
                            && distance != null
                            && ClothEditorState.allPinned(asset);
                })
                // where Create was pressed may be over the cloth now, which the bar would read the value under
                .step("the mouse off the viewport", ClothEditorScenario::parkMouse)
                .timeoutMs(2_000)
                .waitUntil(
                        "and the status bar says nothing moves until Max Distance is painted",
                        ctx -> view(ctx).statusText().getString().equals(I18n.get("es.cloth.status.all_pinned")))
                .check(
                        "shown on the prefab that wears the mesh, playing its clip",
                        ctx -> state(ctx).document.previewSubject().isPrefab()
                                && !state(ctx).document.previewAnimation().isEmpty())
                // the strokes below are aimed at vertices worked out a frame before the press: on a body bobbing
                // as it walks they would land a little off
                .step(
                        "pause the preview animation while painting",
                        ctx -> view(ctx).preview().animPreview().transport().pause())
                .screenshot("cloth_editor_paint_default");
        narrow(s, "cloth_editor_paint_narrow");
    }

    // ------------------------------------------------------------------ painting

    private static void paint(ScenarioBuilder s) {
        s.step(
                "remember the layer before the stroke",
                ctx -> ctx.put(BEFORE, layer(ctx).clone()));
        stroke(s, "a stroke of 1 across the middle", 6, 2, 6, 6, false);
        s.waitUntil("the stroke is one undo step", ctx -> !Arrays.equals(layer(ctx), ctx.get(BEFORE)))
                .check("only what the brush passed over changed, and to 1", ctx -> {
                    float[] now = layer(ctx), before = ctx.get(BEFORE);
                    float radius = view(ctx).preview().painter().radius();
                    float[] p = view(ctx).preview().painter().points();
                    Vector3f a = point(ctx, 6, 2), b = point(ctx, 6, 6);
                    int changed = 0;
                    for (int i = 0; i < now.length; i++) {
                        if (now[i] == before[i]) {
                            continue;
                        }
                        changed++;
                        float d = distanceToSegment(new Vector3f(p[3 * i], p[3 * i + 1], p[3 * i + 2]), a, b);
                        if (d > radius + 1e-3f || now[i] <= 0 || now[i] > 1) {
                            ctx.log("vertex " + i + " changed to " + now[i] + " at " + d + " from the stroke");
                            return false;
                        }
                    }
                    ctx.log(changed + " vertices changed, brush radius " + radius);
                    return changed >= 5 && now[index(6, 4)] == 1;
                })
                .step("keep what it made", ctx -> ctx.put(AFTER, layer(ctx).clone()))
                .screenshot("cloth_editor_painted_stroke")
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .check("undone: the layer exactly as before", ctx -> Arrays.equals(layer(ctx), ctx.get(BEFORE)))
                .step("redo", ctx -> EsUiTest.editor(ctx).historyView.redo())
                .check("redone: exactly as the stroke left it", ctx -> Arrays.equals(layer(ctx), ctx.get(AFTER)));

        reveal(s, "#es_cloth_clear");
        s.click("#es_cloth_clear").check("Clear: every vertex 0", ctx -> allEqual(layer(ctx), 0));
        reveal(s, "#es_cloth_tool_fill");
        s.click("#es_cloth_tool_fill").check("the Fill tool", ctx -> state(ctx).tool() == ClothEditorState.Tool.FILL);
        EsUiTest.clickPoint(s, "click the cloth with Fill", ctx -> project(ctx, point(ctx, 8, 4)));
        s.check("Fill: the value spread over all of it (one piece, all 0 before)", ctx -> allEqual(layer(ctx), 1));

        s.click("#es_cloth_tool_paint")
                .step(
                        "remember the filled layer",
                        ctx -> ctx.put(BEFORE, layer(ctx).clone()));
        // just under the top row, as a hand drags along it: a ray right on the cloth's edge can graze past it
        stroke(
                s,
                "Shift: erase along the top row",
                ctx -> inside(ctx, 0, 0, 0.5f),
                ctx -> inside(ctx, 0, COLUMNS - 1, 0.5f),
                true);
        s.check("the top row erased to 0 — pinned — and the lower rows as they were", ctx -> {
            float[] now = layer(ctx);
            for (int c = 0; c < COLUMNS; c++) {
                if (now[index(0, c)] != 0) {
                    ctx.log("top row vertex " + c + " is " + now[index(0, c)]);
                    return false;
                }
            }
            for (int r = 4; r < ROWS; r++) {
                for (int c = 0; c < COLUMNS; c++) {
                    if (now[index(r, c)] != 1) {
                        return false;
                    }
                }
            }
            return !ClothEditorState.allPinned(asset(ctx));
        });
        s.step("the mouse on the cloth, for the value under it", ctx -> {
            float[] at = project(ctx, point(ctx, 9, 4));
            ctx.input().moveTo(at[0], at[1]);
        });
        s.frames(3)
                .check("the status bar reads the value under the cursor, and what it is the value of", ctx -> {
                    String said = view(ctx).statusText().getString();
                    ctx.log("said: " + said);
                    return said.equals(I18n.get("es.cloth.status.value", "1.000", layerMask(ctx).name));
                })
                .screenshot("cloth_editor_pinned_top");

        // Pick stays pressed until the cloth is clicked or it is pressed again; Shift+G off the cloth presses it too
        s.click("#es_cloth_pick")
                .waitUntil("Pick pressed", ClothEditorScenario::picking)
                .check(
                        "and the status bar asks for a click on the cloth",
                        ctx -> view(ctx).statusText().getString().equals(I18n.get("es.cloth.status.picking")))
                .click("#es_cloth_pick")
                .waitUntil("pressed again, let go", ctx -> !picking(ctx))
                .key(GLFW.GLFW_KEY_G, GLFW.GLFW_MOD_SHIFT)
                .waitUntil("Shift+G off the cloth pressed it", ClothEditorScenario::picking)
                .step("the mouse on the erased top row", ctx -> {
                    float[] at = project(ctx, inside(ctx, 0, 4, 0.15f));
                    ctx.input().moveTo(at[0], at[1]);
                })
                .frames(3)
                .step(
                        "what is there",
                        ctx -> ctx.put(PICKED, view(ctx).preview().painter().valueUnderCursor()));
        EsUiTest.clickPoint(s, "click it", ctx -> project(ctx, inside(ctx, 0, 4, 0.15f)));
        s.waitUntil("the value taken from there", ctx -> {
                    float taken = state(ctx).value(), there = ctx.<Float>get(PICKED);
                    ctx.log("took " + taken + " where the cursor read " + there);
                    return taken < 0.5f && Math.abs(taken - there) < 1e-3f;
                })
                .check("and Pick let go", ctx -> !picking(ctx))
                .step("the value back to 1", ctx -> state(ctx).setValue(1))
                .step("the mouse off the viewport", ClothEditorScenario::parkMouse);

        // Pick waits for a click on the cloth with the tool it was pressed for: another tool, or simulating, lets go
        s.click("#es_cloth_pick")
                .waitUntil("Pick pressed again", ClothEditorScenario::picking)
                .click("#es_cloth_tool_smooth")
                .waitUntil("another tool: Smooth", ctx -> state(ctx).tool() == ClothEditorState.Tool.SMOOTH)
                .timeoutMs(2_000)
                .waitUntil(
                        "⭐ another tool let go of Pick, and it is not shown pressed",
                        ctx -> !picking(ctx) && !pickShownPressed(ctx))
                .click("#es_cloth_tool_paint")
                .click("#es_cloth_pick")
                .waitUntil("Pick pressed once more", ctx -> picking(ctx) && pickShownPressed(ctx))
                .click("#es_cloth_mode_simulate")
                .waitUntil("simulating", ctx -> state(ctx).mode() == ClothEditorState.Mode.SIMULATE)
                .timeoutMs(2_000)
                .waitUntil("⭐ simulating let go of Pick", ctx -> !picking(ctx))
                .click("#es_cloth_mode_paint")
                .waitUntil("painting again", ctx -> state(ctx).mode() == ClothEditorState.Mode.PAINT)
                .check("and Pick stays let go", ctx -> !picking(ctx))
                // H swaps painting and simulating, from anywhere in the tab but a field being typed in
                .key(GLFW.GLFW_KEY_H)
                .waitUntil("⭐ H: simulating", ctx -> state(ctx).mode() == ClothEditorState.Mode.SIMULATE)
                .key(GLFW.GLFW_KEY_H)
                .waitUntil("⭐ H again: painting", ctx -> state(ctx).mode() == ClothEditorState.Mode.PAINT)
                .timeoutMs(10_000)
                .waitUntil(
                        "posed to paint on again",
                        ctx -> view(ctx).preview().painter().posed());
    }

    private static boolean picking(TestContext ctx) {
        return view(ctx).preview().painter().picking();
    }

    /** Whether Pick is drawn as the button in use. */
    private static boolean pickShownPressed(TestContext ctx) {
        UIElement pick = byId(view(ctx), "es_cloth_pick");
        return pick != null && pick.getClasses().contains("es-cloth-on");
    }

    // ------------------------------------------------------------------ layers

    private static void layers(ScenarioBuilder s) {
        s.click("#es_cloth_layer_add")
                .waitUntil(
                        "a second layer, selected",
                        ctx -> asset(ctx).masks.size() == 2 && state(ctx).layerIndex() == 1)
                .check(
                        "for a use none had, and on, since none of that use was",
                        ctx -> layerMask(ctx).target != ClothTarget.MAX_DISTANCE && layerMask(ctx).enabled);
        s.click("#es_cloth_tool_gradient")
                .step("a small brush: each click one vertex", ctx -> ClothViewOptions.setRadius(0.02f));
        for (int c : new int[] {0, 4, 8}) {
            EsUiTest.clickPoint(
                    s, "a low end on the top row, column " + c, ctx -> project(ctx, inside(ctx, 0, c, 0.15f)));
        }
        s.step("hold Ctrl", ctx -> ctx.input().keyDown(GLFW.GLFW_KEY_LEFT_CONTROL, GLFW.GLFW_MOD_CONTROL));
        for (int c : new int[] {0, 4, 8}) {
            EsUiTest.clickPoint(
                    s,
                    "Ctrl: a high end on the bottom row, column " + c,
                    ctx -> project(ctx, inside(ctx, ROWS - 1, c, 0.15f)));
        }
        s.step("let go of Ctrl", ctx -> ctx.input().keyUp(GLFW.GLFW_KEY_LEFT_CONTROL, 0));
        s.check("the gradient: 0 at the top, 1 at the bottom, rising down the cloth", ctx -> {
            float[] v = layer(ctx);
            if (v[index(0, 4)] != 0 || v[index(ROWS - 1, 4)] != 1) {
                ctx.log("ends " + v[index(0, 4)] + " / " + v[index(ROWS - 1, 4)]);
                return false;
            }
            for (int r = 1; r < ROWS; r++) {
                if (!(v[index(r, 4)] > v[index(r - 1, 4)])) {
                    ctx.log("row " + r + ": " + v[index(r, 4)] + " after " + v[index(r - 1, 4)]);
                    return false;
                }
            }
            return true;
        });
        s.screenshot("cloth_editor_gradient");
        s.step("a sharp edge to smooth: the left half 0, the right 1", ctx -> {
            float[] v = layerMask(ctx).values;
            for (int r = 0; r < ROWS; r++) {
                for (int c = 0; c < COLUMNS; c++) {
                    v[index(r, c)] = c < 4 ? 0 : 1;
                }
            }
            ctx.put(BEFORE, v.clone());
        });
        s.click("#es_cloth_tool_smooth").step("the brush back to its size", ctx -> ClothViewOptions.setRadius(0.12f));
        stroke(s, "smooth along the edge", 4, 4, 9, 4, false);
        s.check("smoothed: the edge softer, nothing outside 0..1", ctx -> {
            float[] v = layer(ctx), before = ctx.get(BEFORE);
            boolean softer = v[index(6, 3)] > 0 && v[index(6, 4)] < 1;
            boolean bounded = true;
            for (float x : v) {
                bounded &= x >= 0 && x <= 1;
            }
            ctx.log("edge now " + v[index(6, 3)] + " | " + v[index(6, 4)] + " (was " + before[index(6, 3)] + " | "
                    + before[index(6, 4)] + ")");
            return softer && bounded;
        });

        // rename, and the rename undone and redone
        s.focus("#es_cloth_layer_name_1")
                .key(GLFW.GLFW_KEY_A, GLFW.GLFW_MOD_CONTROL)
                .type("Hem Backstop")
                .key(GLFW.GLFW_KEY_ENTER)
                .waitUntil("renamed", ctx -> layerMask(ctx).name.equals("Hem Backstop"))
                .step("click off the field", ClothEditorScenario::parkMouseAndBlur)
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .check(
                        "the rename undone in one step",
                        ctx -> !asset(ctx).masks.get(1).name.equals("Hem Backstop")
                                && !asset(ctx).masks.get(1).name.startsWith("Hem"))
                .step("redo", ctx -> EsUiTest.editor(ctx).historyView.redo())
                .check("and redone", ctx -> asset(ctx).masks.get(1).name.equals("Hem Backstop"));

        // a second Max Distance layer turned on in the first one's place
        s.step("the Max Distance layer selected", ctx -> state(ctx).selectLayer(0))
                .click("#es_cloth_layer_duplicate")
                .waitUntil(
                        "its copy, off",
                        ctx -> asset(ctx).masks.size() == 3
                                && asset(ctx).masks.get(1).target == ClothTarget.MAX_DISTANCE
                                && !asset(ctx).masks.get(1).enabled)
                .click("#es_cloth_layer_enabled_1")
                .waitUntil(
                        "the copy on and the first one off",
                        ctx -> asset(ctx).masks.get(1).enabled
                                && !asset(ctx).masks.get(0).enabled)
                .check("and the status bar says which it turned off, by its name", ctx -> {
                    String said = view(ctx).statusText().getString();
                    String expected = I18n.get(
                            "es.cloth.status.turned_off",
                            asset(ctx).masks.get(0).name,
                            I18n.get("es.cloth.target.max_distance"));
                    ctx.log("said: " + said);
                    // the copy's own name starts with the original's: only the whole sentence tells them apart
                    return said.equals(expected)
                            && !said.contains(asset(ctx).masks.get(1).name);
                })
                .screenshot("cloth_editor_layer_turned_off")
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .check(
                        "the first one back on",
                        ctx -> asset(ctx).masks.get(0).enabled
                                && !asset(ctx).masks.get(1).enabled)
                .step(
                        "undo the copy too",
                        ctx -> EsUiTest.editor(ctx).historyView.undo())
                .check("two layers again", ctx -> asset(ctx).masks.size() == 2);

        // Copy From: another layer's values into the selected one, as one undo step
        s.step("the second layer selected; the cloth as it is", ctx -> {
                    state(ctx).selectLayer(1);
                    ctx.put(BEFORE, asset(ctx).copy());
                })
                .check(
                        "the two layers hold different values, so a copy shows",
                        ctx -> !Arrays.equals(
                                asset(ctx).masks.get(0).values, asset(ctx).masks.get(1).values));
        EsUiTest.clickPoint(s, "Copy From…", EsUiTest.at("#es_cloth_layer_copy_from"));
        s.waitUntil("its menu", ctx -> ctx.exists(".__menu_branch-node__"));
        EsUiTest.hoverMenuBranch(s, "open Another Layer", I18n.get("es.cloth.layers.copy_from.layer"));
        s.frames(2);
        clickMenuLeaf(s, "the first layer, by its name", ctx -> asset(ctx).masks.get(0).name);
        s.waitUntil(
                        "⭐ the second layer holds the first one's values",
                        ctx -> Arrays.equals(
                                asset(ctx).masks.get(1).values, asset(ctx).masks.get(0).values))
                .check("and nothing else of the cloth changed", ctx -> {
                    ClothAsset expected = ctx.<ClothAsset>get(BEFORE).copy();
                    expected.masks.get(1).values = expected.masks.get(0).values.clone();
                    return asset(ctx).equals(expected);
                })
                .waitUntil("the menu closed", ctx -> !ctx.exists(".__menu_branch-node__"))
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .check("undone in one step: the cloth exactly as before", ctx -> asset(ctx)
                        .equals(ctx.get(BEFORE)));

        // a layer deleted while the gradient has points on it: the points were numbers on that layer, and go with it
        s.step("the Max Distance layer selected, the gradient tool's small brush; the cloth as it is", ctx -> {
            state(ctx).selectLayer(0);
            ClothViewOptions.setRadius(0.02f);
            ctx.put(BEFORE, asset(ctx).copy());
        });
        s.click("#es_cloth_tool_gradient");
        EsUiTest.clickPoint(s, "a low end on the top row, column 4", ctx -> project(ctx, inside(ctx, 0, 4, 0.15f)));
        s.waitUntil("a gradient point on it", ctx -> !state(ctx).gradientLows().isEmpty())
                .check("one end only: nothing painted by it", ctx -> asset(ctx).equals(ctx.get(BEFORE)))
                .click("#es_cloth_layer_delete")
                .waitUntil(
                        "the layer deleted, the other one in its place",
                        ctx -> asset(ctx).masks.size() == 1 && state(ctx).layerIndex() == 0)
                .timeoutMs(2_000)
                .waitUntil(
                        "⭐ its gradient points gone with it",
                        ctx -> state(ctx).gradientLows().isEmpty()
                                && state(ctx).gradientHighs().isEmpty())
                .timeoutMs(5_000)
                .waitUntil(
                        "and the tab goes on: the cloth posed to paint on",
                        ctx -> view(ctx).preview().painter().posed())
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .waitUntil(
                        "the layer back, the cloth exactly as before",
                        ctx -> asset(ctx).masks.size() == 2 && asset(ctx).equals(ctx.get(BEFORE)));
    }

    /** Clicks the open menu's entry that says exactly what {@code text} gives, worked out when the step runs. */
    private static void clickMenuLeaf(ScenarioBuilder s, String label, Function<TestContext, String> text) {
        float[] at = new float[2];
        s.step(label + " :aim", ctx -> {
            String wanted = text.apply(ctx);
            List<UIElement> hit = new ArrayList<>();
            List<String> said = new ArrayList<>();
            for (var ref : ctx.query().select(".__menu_leaf-node__").list()) {
                String entry = EsUiTest.textOf(ref.element());
                said.add(entry);
                if (entry.trim().equals(wanted)) {
                    hit.add(ref.element());
                }
            }
            ctx.log("menu says " + said);
            ctx.require("exactly one entry says '" + wanted + "' (menu: " + said + ")", hit.size() == 1);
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

    // ------------------------------------------------------------------ the skin blend

    private static void skinBlend(ScenarioBuilder s) {
        s.click("#es_cloth_layer_skin_blend")
                .waitUntil("Skin Blend is what is painted", ctx -> state(ctx).paintingSkinBlend())
                .check("nothing painted on it yet: all cloth, kept as none", ctx -> asset(ctx).skinBlend.length == 0)
                .click("#es_cloth_tool_paint")
                .step("paint 1 with a smaller brush, the cloth part as it is", ctx -> {
                    state(ctx).setValue(1);
                    ClothViewOptions.setRadius(0.08f);
                    ctx.put(BEFORE, asset(ctx).copy());
                });
        // along the shoulders, where a cape meets the body
        stroke(s, "a stroke of skin blend along the third row", 2, 1, 2, 7, false);
        s.waitUntil("the stroke is one undo step", ctx -> asset(ctx).skinBlend.length > 0)
                .check("a value for every vertex of the cloth part, changed only under the brush", ctx -> {
                    float[] blend = asset(ctx).skinBlend;
                    float radius = view(ctx).preview().painter().radius();
                    float[] p = view(ctx).preview().painter().points();
                    Vector3f a = point(ctx, 2, 1), b = point(ctx, 2, 7);
                    if (blend.length != asset(ctx).renderVertexCount || blend.length != COLUMNS * ROWS) {
                        ctx.log("the blend is " + blend.length + " long");
                        return false;
                    }
                    // the cape is drawn on its own simulated part, a sheet: vertex i is point i
                    int changed = 0;
                    for (int v = 0; v < blend.length; v++) {
                        if (blend[v] == 0) {
                            continue;
                        }
                        changed++;
                        float d = distanceToSegment(new Vector3f(p[3 * v], p[3 * v + 1], p[3 * v + 2]), a, b);
                        if (d > radius + 1e-3f || blend[v] > 1) {
                            ctx.log("vertex " + v + " is " + blend[v] + " at " + d + " from the stroke");
                            return false;
                        }
                    }
                    ctx.log(changed + " vertices painted, brush radius " + radius);
                    return changed >= 5 && blend[index(2, 4)] == 1 && blend[index(6, 4)] == 0;
                })
                .check(
                        "and nothing else of the cloth changed",
                        ctx -> asset(ctx).masks.equals(ctx.<ClothAsset>get(BEFORE).masks))
                .step(
                        "keep what it made",
                        ctx -> ctx.put(AFTER, asset(ctx).skinBlend.clone()))
                .step("the mouse on the paint", ctx -> {
                    float[] at = project(ctx, point(ctx, 2, 4));
                    ctx.input().moveTo(at[0], at[1]);
                })
                .frames(3)
                // what an action said (the layer turned off a few steps back) keeps the bar for six seconds
                .timeoutMs(10_000)
                .waitUntil("the status bar reads the skin blend under the cursor", ctx -> {
                    float value = view(ctx).preview().painter().valueUnderCursor();
                    return !Float.isNaN(value)
                            && view(ctx)
                                    .statusText()
                                    .getString()
                                    .equals(I18n.get(
                                            "es.cloth.status.value",
                                            String.format("%.3f", value),
                                            I18n.get("es.cloth.layers.skin_blend")));
                })
                .check(
                        "and it is the paint there: the third row painted 1",
                        ctx -> view(ctx).preview().painter().valueUnderCursor() > 0.5f)
                .screenshot("cloth_editor_skin_blend")
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .check(
                        "undone to none painted, the cloth exactly as before the stroke",
                        ctx -> asset(ctx).skinBlend.length == 0 && asset(ctx).equals(ctx.get(BEFORE)))
                .step("redo", ctx -> EsUiTest.editor(ctx).historyView.redo())
                .check("redone exactly", ctx -> Arrays.equals(asset(ctx).skinBlend, ctx.get(AFTER)))
                .step("the brush back to its size, the Max Distance layer painted again", ctx -> {
                    ClothViewOptions.setRadius(ClothViewOptions.DEFAULT_RADIUS);
                    state(ctx).selectLayer(asset(ctx).masks.indexOf(asset(ctx).enabledMask(ClothTarget.MAX_DISTANCE)));
                    parkMouse(ctx);
                });
    }

    // ------------------------------------------------------------------ the parts

    /**
     * Another part simulated, picked in the Parts pane: the paint carried over onto its points by where they are, and
     * the row for hiding a separate simulated part shown, as one undo step.
     */
    private static void parts(ScenarioBuilder s) {
        s.step("the cloth as it is", ctx -> {
                    ctx.put(BEFORE, asset(ctx).copy());
                    ctx.require("simulated on the part it is drawn on", asset(ctx).simSubmesh < 0);
                })
                .check("the row for hiding a separate simulated part is not shown while there is none", ctx -> {
                    UIElement hide = partsRow(ctx, "es.cloth.parts.hide_sim");
                    return hide != null && !shown(hide);
                })
                .step("Simulated Part: the body, in the Parts pane", ctx -> {
                    @SuppressWarnings("unchecked")
                    SelectorConfigurator<Integer> sim =
                            (SelectorConfigurator<Integer>) partsRow(ctx, "es.cloth.parts.sim");
                    ctx.require("the Parts pane has its Simulated Part row", sim != null);
                    sim.selector.setSelected(0, true);
                })
                .waitUntil("simulated on the body now", ctx -> asset(ctx).simSubmesh == 0)
                .check(
                        "⭐ every layer carried onto the body's points: each the value of the cape's point nearest it",
                        ctx -> {
                            ClothAsset before = ctx.get(BEFORE), now = asset(ctx);
                            float[] from = before.particlePositions, to = now.particlePositions;
                            if (now.particleCount() == before.particleCount() || to.length != 3 * now.particleCount()) {
                                ctx.log(now.particleCount() + " points, " + before.particleCount() + " before");
                                return false;
                            }
                            for (int m = 0; m < now.masks.size(); m++) {
                                float[] was = before.masks.get(m).values, is = now.masks.get(m).values;
                                if (is.length != now.particleCount()) {
                                    ctx.log("layer " + m + " has " + is.length + " values");
                                    return false;
                                }
                                for (int i = 0; i < is.length; i++) {
                                    float best = Float.MAX_VALUE;
                                    for (int j = 0; j < was.length; j++) {
                                        best = Math.min(best, distanceSquared(to, i, from, j));
                                    }
                                    // a point as near as the nearest may be the one taken: either value will do
                                    boolean found = false;
                                    for (int j = 0; j < was.length && !found; j++) {
                                        found = distanceSquared(to, i, from, j) <= best + 1e-9f && was[j] == is[i];
                                    }
                                    if (!found) {
                                        ctx.log("layer " + m + ", point " + i + ": " + is[i]
                                                + ", no nearest point has it");
                                        return false;
                                    }
                                }
                            }
                            return true;
                        })
                .waitUntil("and the row for hiding it shown", ctx -> shown(partsRow(ctx, "es.cloth.parts.hide_sim")))
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .waitUntil("undone in one step: the cloth exactly as before", ctx -> asset(ctx)
                        .equals(ctx.get(BEFORE)))
                .timeoutMs(5_000)
                .waitUntil(
                        "posed on its own part to paint on again",
                        ctx -> view(ctx).preview().painter().posed());
    }

    /** The Parts pane's row named by {@code key}, as it is now: the pane builds its rows again on every change. */
    @Nullable
    private static UIElement partsRow(TestContext ctx, String key) {
        UIElement pane = byClass(view(ctx), "es-cloth-parts");
        if (pane == null) {
            return null;
        }
        String name = I18n.get(key);
        for (Configurator row : EsUiTest.descendantsOfType(pane, Configurator.class)) {
            if (row.getLabel() != null && name.equals(row.getLabel().getString())) {
                return row;
            }
        }
        return null;
    }

    private static float distanceSquared(float[] a, int i, float[] b, int j) {
        float x = a[3 * i] - b[3 * j], y = a[3 * i + 1] - b[3 * j + 1], z = a[3 * i + 2] - b[3 * j + 2];
        return x * x + y * y + z * z;
    }

    // ------------------------------------------------------------------ simulating

    private static void simulate(ScenarioBuilder s) {
        s.step(
                        "the preview animation playing again: the body walks",
                        ctx -> view(ctx).preview().animPreview().transport().play())
                .click("#es_cloth_mode_simulate")
                .check("Simulate", ctx -> state(ctx).mode() == ClothEditorState.Mode.SIMULATE)
                .waitUntil(
                        "its Preview tab comes to the front, wind and gravity in reach; the Paint tab behind it",
                        ctx -> shown(byClass(view(ctx), "es-cloth-preview-settings"))
                                && !shown(byClass(view(ctx), "es-cloth-brush")))
                .timeoutMs(20_000)
                .waitUntil("the cape running on the preview, as in the game", ctx -> {
                    ClothInstance instance = view(ctx).preview().instance();
                    return instance != null
                            && instance.hasResult()
                            && view(ctx).preview().wearing();
                })
                .check("built with the skin blend as painted: each vertex as much on the body as painted", ctx -> {
                    ClothInstance instance = view(ctx).preview().instance();
                    float[] skinned = instance.build().renderMapping().skinned();
                    float[] blend = asset(ctx).skinBlend;
                    if (skinned.length != blend.length) {
                        return false;
                    }
                    // from the third row down every triangle has a free corner: no smooth transition, one influence,
                    // so only the painted share stays with the body (the two rows above are pinned, and held anyway)
                    boolean part = false;
                    for (int v = index(2, 0); v < blend.length; v++) {
                        if (Math.abs(skinned[v] - blend[v]) > 1e-6f) {
                            ctx.log("vertex " + v + " drawn " + skinned[v] + " skinned, painted " + blend[v]);
                            return false;
                        }
                        part |= blend[v] > 0 && blend[v] < 1;
                    }
                    return blend[index(2, 4)] == 1 && part && skinned[index(6, 4)] == 0;
                })
                // the wind is the Preview tab's Wind Speed and Direction: the solver's own wind input
                .step("still air", ctx -> state(ctx).setWindSpeed(0))
                .waitMs(1500)
                .step("how it hangs in still air on the walking body", ctx -> ctx.put(STILL, drift(ctx)))
                .step("a wind towards +Z, the way the cape hangs out behind", ctx -> {
                    state(ctx).setWindYaw(0);
                    state(ctx).setWindSpeed(8);
                })
                .waitMs(1500)
                .check(
                        "blown out along the wind from its pinned row: the top row still, the rest out along +Z",
                        ctx -> {
                            float[] still = ctx.get(STILL), blown = drift(ctx);
                            ctx.log("top row " + blown[0] + "; the rest out along +Z " + blown[2] + " (still air "
                                    + still[2] + "), furthest " + blown[1]);
                            ctx.put(DOWNWIND, blown);
                            // further than the 0.1 Max Distance narrows it to below: what that check then proves
                            return blown[0] < 1e-3f && blown[2] - still[2] > 0.05f && blown[1] > 0.11f;
                        })
                .step("the wind turned round, against the body", ctx -> state(ctx)
                        .setWindYaw(180))
                .waitMs(1500)
                .check("blown the other way: it hangs less far out along +Z than downwind", ctx -> {
                    float[] downwind = ctx.get(DOWNWIND), against = drift(ctx);
                    ctx.log("out along +Z " + against[2] + " against the wind, " + downwind[2] + " with it");
                    return against[2] < downwind[2] - 0.05f;
                })
                .step("the wind behind it again", ctx -> state(ctx).setWindYaw(0))
                .step(
                        "how many of the pinned rows' lines are drawn with no debug view on",
                        ctx -> ctx.put(DEBUG_OFF, EsUiTest.countPixelsOnScreen(ClothDebugLines.PINNED, 12)));
        // the viewport's Debug menu, as an author turns a view on
        s.click("#es_cloth_show");
        EsUiTest.hoverMenuBranch(s, "open Debug Views", I18n.get("es.cloth.show.debug"));
        s.frames(2);
        EsUiTest.clickMenuLeaf(s, "Simulated Surface", I18n.get("es.cloth.show.debug.simulation_mesh"));
        EsUiTest.clickPoint(s, "the status bar, off the menu", EsUiTest.at("#es_cloth_status"));
        s.waitUntil("the menu is gone", ctx -> !ctx.exists(".__menu_branch-node__"))
                .check(
                        "⭐ the menu turned the simulated surface on",
                        ctx -> ClothViewOptions.debug(ClothDebugLines.View.SIMULATION_MESH))
                .timeoutMs(5_000)
                .waitUntil("⭐ and its pinned rows are drawn", ctx -> {
                    int pinned = EsUiTest.countPixelsOnScreen(ClothDebugLines.PINNED, 12);
                    ctx.log("pinned rows' pixels " + pinned + ", " + ctx.get(DEBUG_OFF) + " with no view on");
                    return pinned > ctx.<Integer>get(DEBUG_OFF) + 20;
                })
                .step("and how far each vertex may move", ctx -> {
                    ClothViewOptions.setDebug(ClothDebugLines.View.MAX_DISTANCES, true);
                    parkMouse(ctx);
                })
                .waitMs(1000)
                .check("the status bar counts what moves and what is pinned, as painted", ctx -> {
                    ClothInstance instance = view(ctx).preview().instance();
                    ClothAsset asset = asset(ctx);
                    ClothMask distance = asset.enabledMask(ClothTarget.MAX_DISTANCE);
                    float low = asset.config.maxDistance.low, high = asset.config.maxDistance.high;
                    int pinned = 0;
                    for (int i = 0; i < asset.particleCount(); i++) {
                        // allowed less than a thousandth of a block: pinned, as the build decides
                        float allowed = low + (high - low) * distance.values[i];
                        pinned += allowed < ClothBuild.KINEMATIC_DISTANCE ? 1 : 0;
                    }
                    String stats = view(ctx).statsText().getString();
                    // the passes and the milliseconds are the last frame's, which the worker may have moved on from
                    // by the time they are asked again: numbers, in their places
                    String[] around = I18n.get(
                                    "es.cloth.stats.simulation",
                                    asset.particleCount() - pinned,
                                    pinned,
                                    "\u0001",
                                    "\u0002")
                            .split("[\u0001\u0002]", -1);
                    String expected = Pattern.quote(around[0]) + "[0-9]+" + Pattern.quote(around[1])
                            + "[0-9]+\\.[0-9]{2}" + Pattern.quote(around[2]);
                    ctx.log("stats: " + stats + " (pinned as painted: " + pinned + ")");
                    return stats.matches(expected) && pinned >= COLUMNS && pinned < asset.particleCount();
                })
                .screenshot("cloth_editor_simulate_default");

        // Show › All but the Cloth hides the cloth's parts, not its renderer: the cloth runs on, its debug lines drawn
        // where it hangs, as a section a script hides leaves its cloth running
        int[] before = new int[2];
        s.step("how many of the pinned rows' lines are drawn, and how far it has stepped", ctx -> {
                    before[0] = EsUiTest.countPixelsOnScreen(ClothDebugLines.PINNED, 12);
                    before[1] = view(ctx).preview().instance().simulation().framesSimulated();
                })
                .step("Show: All but the Cloth", ctx -> state(ctx).setSections(ClothViewOptions.Sections.HIDE_CLOTH))
                .waitMs(1500)
                .check("the cloth still runs with its parts hidden", ctx -> {
                    ClothInstance instance = view(ctx).preview().instance();
                    int stepped = instance.simulation().framesSimulated();
                    ctx.log("stepped " + before[1] + " then " + stepped);
                    return instance.hasResult() && stepped > before[1] + 30;
                })
                .check("and its debug lines are drawn as before", ctx -> {
                    int pinned = EsUiTest.countPixelsOnScreen(ClothDebugLines.PINNED, 12);
                    ctx.log("pinned rows' pixels " + before[0] + " shown, " + pinned + " hidden");
                    return before[0] > 20 && pinned > before[0] / 2;
                })
                .step("Show: everything", ctx -> state(ctx).setSections(ClothViewOptions.Sections.ALL));
        narrow(s, "cloth_editor_simulate_narrow");

        // a parameter typed in reaches the running cloth
        reveal(s, "#es_cloth_param_max_distance_high");
        s.click("#es_cloth_param_max_distance_high")
                .key(GLFW.GLFW_KEY_A, GLFW.GLFW_MOD_CONTROL)
                .type("0.1")
                .key(GLFW.GLFW_KEY_ENTER)
                .waitUntil("Max Distance High is 0.1", ctx -> asset(ctx).config.maxDistance.high == 0.1f)
                .step("click off the field", ClothEditorScenario::parkMouseAndBlur)
                .timeoutMs(20_000)
                .waitUntil("the cloth built again and running", ctx -> {
                    ClothInstance instance = view(ctx).preview().instance();
                    return instance != null
                            && instance.hasResult()
                            && instance.simulation() != null
                            && instance.simulation().config().maxDistance.high == 0.1f;
                })
                // a new simulation starts on the animation's pose: real frames of wind first, pressing it out
                .waitMs(1500)
                .check(
                        "still downwind, no vertex more than a tenth of a block from where the animation has it",
                        ctx -> {
                            float[] drift = drift(ctx);
                            ctx.log("with Max Distance 0.1 the rest drifts up to " + drift[1] + ", out along +Z "
                                    + drift[2]);
                            // the collision pass comes after the distance one in each solver pass and may push a vertex
                            // out
                            // by up to the collision thickness, 0.01; ten times less than the 0.11 measured with High
                            // at 1
                            return drift[1] <= 0.1f + 0.01f && drift[1] > 0.05f;
                        })
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .check("Max Distance High back to 1", ctx -> asset(ctx).config.maxDistance.high == 1f);

        // self collision: its own rows only while it is on, the spheres' switch only while it is off
        reveal(s, "#es_cloth_param_self_collision");
        s.check(
                        "off as it comes: its thickness, friction and intersections hidden, the spheres' switch there",
                        ctx -> !asset(ctx).config.useSelfCollisions
                                && !shown(byId(view(ctx), "es_cloth_param_self_collision_thickness"))
                                && !shown(byId(view(ctx), "es_cloth_param_self_collision_friction"))
                                && !shown(byId(view(ctx), "es_cloth_param_self_intersections"))
                                && shown(byId(view(ctx), "es_cloth_param_self_collision_spheres")))
                .click("#es_cloth_param_self_collision")
                .waitUntil("on", ctx -> asset(ctx).config.useSelfCollisions)
                .step("click off the switch", ClothEditorScenario::parkMouseAndBlur)
                .frames(3)
                .check(
                        "its thickness, friction and intersections shown, the spheres' switch gone",
                        ctx -> shown(byId(view(ctx), "es_cloth_param_self_collision_thickness"))
                                && shown(byId(view(ctx), "es_cloth_param_self_collision_friction"))
                                && shown(byId(view(ctx), "es_cloth_param_self_intersections"))
                                && !shown(byId(view(ctx), "es_cloth_param_self_collision_spheres")))
                .timeoutMs(20_000)
                .waitUntil("the cloth built again, colliding with itself", ctx -> {
                    ClothInstance instance = view(ctx).preview().instance();
                    return instance != null
                            && instance.hasResult()
                            && instance.simulation() != null
                            && instance.simulation().build().selfCollisionPoints() != null;
                })
                .waitMs(500)
                .check("and running, every vertex a number", ctx -> {
                    float[] at = view(ctx).preview().instance().positions();
                    for (float value : at) {
                        if (!Float.isFinite(value)) {
                            return false;
                        }
                    }
                    return at.length > 0;
                })
                .screenshot("cloth_editor_self_collision");
        // its intersection repair: a switch under it, which builds the cloth again with the analysis
        reveal(s, "#es_cloth_param_self_intersections");
        s.check("the intersection repair off as it comes", ctx -> !asset(ctx).config.useSelfIntersections)
                .click("#es_cloth_param_self_intersections")
                .waitUntil("on", ctx -> asset(ctx).config.useSelfIntersections)
                .step("click off the switch", ClothEditorScenario::parkMouseAndBlur)
                .timeoutMs(20_000)
                .waitUntil("the cloth built again, repairing its intersections", ctx -> {
                    ClothInstance instance = view(ctx).preview().instance();
                    return instance != null
                            && instance.hasResult()
                            && instance.simulation() != null
                            && instance.simulation().build().selfIntersections();
                })
                .waitMs(500)
                .check("and running, every vertex a number", ctx -> {
                    float[] at = view(ctx).preview().instance().positions();
                    for (float value : at) {
                        if (!Float.isFinite(value)) {
                            return false;
                        }
                    }
                    return at.length > 0;
                })
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .waitUntil("the repair off again", ctx -> !asset(ctx).config.useSelfIntersections)
                .waitUntil("and built again without it", ctx -> {
                    ClothInstance instance = view(ctx).preview().instance();
                    return instance != null
                            && instance.simulation() != null
                            && !instance.simulation().build().selfIntersections()
                            && instance.simulation().build().selfCollisionPoints() != null;
                })
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .waitUntil("off again", ctx -> !asset(ctx).config.useSelfCollisions)
                .step("the wind still", ctx -> state(ctx).setWindSpeed(0))
                .step("debug views off", ctx -> {
                    for (ClothDebugLines.View view : ClothDebugLines.View.values()) {
                        ClothViewOptions.setDebug(view, false);
                    }
                })
                .key(GLFW.GLFW_KEY_S, GLFW.GLFW_MOD_CONTROL)
                .waitUntil("Ctrl+S saved it", ctx -> !state(ctx).document.isDirty())
                .check("and the library holds what the tab holds", ctx -> {
                    ClothAsset saved = AssetLookup.findByRef(
                            ClothResource.INSTANCE, ctx.<IResourcePath>get(PATH).getPathWithType());
                    return saved != null && saved.equals(asset(ctx));
                });
    }

    // ------------------------------------------------------------------ a renderer's cloth row

    private static void picker(ScenarioBuilder s) {
        s.check("a renderer of the cape's mesh is offered the cape's cloths only, a flag's the flag's", ctx -> {
            ClothExample.Built built = ctx.get(BUILT);
            ClothAsset flag = AssetLookup.findByRef(ClothResource.INSTANCE, built.flagCloth());
            List<IResourcePath> forCape = offered(ctx.get(MESH));
            List<IResourcePath> forFlag = offered(flag.mesh);
            ctx.log("for the cape " + forCape + ", for the flag " + forFlag);
            return forCape.contains(ctx.<IResourcePath>get(PATH))
                    && forCape.contains(IResourcePath.parse(built.capeCloth()))
                    && !forCape.contains(IResourcePath.parse(built.flagCloth()))
                    && forFlag.equals(List.of(IResourcePath.parse(built.flagCloth())));
        });
        // the Cloth row's New Cloth for This Mesh… writes through the library's page and opens from it: the panel's
        // own, so a tab opened that way has a working Create Copy
        s.check(
                "the library's cloth folder, for a cloth made from a renderer's row, is the Resources panel's page",
                ctx -> {
                    ClothContainer library = ClothContainer.library(EsUiTest.editor(ctx));
                    return library != null
                            && library.getModularUI() != null
                            && EsUiTest.providerContainer(
                                            ctx, ClothResource.INSTANCE, EsUiTest.fileProvider(ClothResource.INSTANCE))
                                    == library;
                });
        s.step(
                "the Resources panel on another type, the cloth page behind it",
                ctx -> ctx.require(
                        "the mesh panel is there",
                        EsUiTest.openResourceType(
                                ctx, MeshResource.INSTANCE, EsUiTest.fileProvider(MeshResource.INSTANCE))));
        s.frames(3);
        EsUiTest.clickPoint(s, "Create Copy in the tab", ctx -> centreOf(byId(view(ctx), "es_cloth_make_copy")));
        s.waitUntil("the copy dialog, where it can be seen: the cloth page brought forward", ctx -> {
                    UIElement field = copyNameField(ctx);
                    return field != null && shown(field);
                })
                .step("cancel it", ctx -> {
                    for (UIElement at = copyNameField(ctx); at != null; at = at.getParent()) {
                        if (at instanceof Dialog dialog) {
                            dialog.close();
                            return;
                        }
                    }
                })
                .waitUntil("closed", ctx -> copyNameField(ctx) == null);
    }

    // ------------------------------------------------------------------ a renderer's cloth, in the Inspector

    /** The rows a skinned renderer has only for its cloth's sake, by the fields they edit. */
    private static final List<String> CLOTH_ONLY_ROWS =
            List.of("clothSizeThreshold", "clothCollidesWithBlocks", "allowClothActors", "disableClothSimulation");

    /**
     * A skinned renderer in the prefab, in the Inspector as an author sees it: wearing no cloth it shows its Cloth row
     * and none of the rows only a cloth uses; the Cloth row's New Cloth for This Mesh… makes a cloth for the mesh, puts
     * it on and opens it, and those rows show; taken off again with None, they go.
     */
    private static void rendererRow(ScenarioBuilder s) {
        s.teardown("the renderer this put in the prefab taken out again", ctx -> {
            ESObject wearer = ctx.get(WEARER);
            if (wearer != null && wearer.parent() != null) {
                wearer.setParent(null, false);
            }
        });
        s.step("a renderer of the cape's mesh in the prefab, wearing no cloth, selected", ctx -> {
            ESObject wearer = new ESObject("ClothEditorRenderer");
            SkinnedMeshRendererComponent renderer = new SkinnedMeshRendererComponent();
            renderer.setMeshName(ctx.get(MESH));
            // its group open, as a click on its bar leaves it
            ESObjectInspector.unfold(wearer.addComponent(renderer));
            EsUiTest.editor(ctx).prefabRoot().addChild(wearer);
            ctx.put(WEARER, wearer);
            EsUiTest.prefab(ctx).select(wearer);
            EsUiTest.bringToFront(EsUiTest.editor(ctx).inspectorView);
        });
        s.timeoutMs(5_000).waitUntil("the Inspector shows its Cloth row", ctx -> shown(clothRow(ctx)));
        s.timeoutMs(2_000)
                .waitUntil(
                        "⭐ wearing none: none of the rows only a cloth uses is shown",
                        ctx -> clothOnlyRowsShown(ctx, false));
        pickerOfClothRow(s);
        EsUiTest.clickPoint(s, "New Cloth for This Mesh…", EsUiTest.at("#es_cloth_picker_create"));
        s.waitUntil(
                        "the New Cloth dialog, ready to make one",
                        ctx -> NewClothDialog.open() != null
                                && ctx.el("#es_cloth_new_create").element().isActive())
                .check("for the renderer's mesh, its cloth part found", ctx -> {
                    @SuppressWarnings("unchecked")
                    SelectorConfigurator<Integer> part = (SelectorConfigurator<Integer>)
                            ctx.el("#es_cloth_new_part").element();
                    return Integer.valueOf(ClothExample.CLOTH_SUBMESH).equals(part.getValue());
                });
        EsUiTest.clickPoint(s, "Create", EsUiTest.at("#es_cloth_new_create"));
        s.timeoutMs(10_000)
                .waitUntil("⭐ the renderer wears a new cloth, made for its mesh, open in a tab of its own", ctx -> {
                    String ref = renderer(ctx).clothRef();
                    IResourcePath path = ref.isEmpty() ? null : IResourcePath.parse(ref);
                    if (path == null || path.equals(ctx.get(PATH))) {
                        return false;
                    }
                    ctx.put(ROW_PATH, path);
                    ClothAsset made = AssetLookup.findByRef(ClothResource.INSTANCE, ref);
                    return made != null && made.mesh.equals(ctx.get(MESH)) && ClothContainer.openOn(path) != null;
                })
                .step("the renderer selected again, the Inspector in front", ctx -> {
                    EsUiTest.prefab(ctx).select(ctx.get(WEARER));
                    EsUiTest.bringToFront(EsUiTest.editor(ctx).inspectorView);
                })
                .timeoutMs(5_000)
                .waitUntil("⭐ wearing one, the rows a cloth uses are shown", ctx -> clothOnlyRowsShown(ctx, true));
        pickerOfClothRow(s);
        EsUiTest.clickPoint(s, "None", EsUiTest.at("#es_asset_none"));
        s.waitUntil("the cloth taken off", ctx -> renderer(ctx).clothRef().isEmpty())
                .timeoutMs(5_000)
                .waitUntil("⭐ and the rows only a cloth uses gone again", ctx -> clothOnlyRowsShown(ctx, false));
    }

    /** Opens the Cloth row's picker in the Inspector, the row scrolled into view first as an author would. */
    private static void pickerOfClothRow(ScenarioBuilder s) {
        s.step("its Cloth row into view", ctx -> {
            ClothRefConfigurator row = clothRow(ctx);
            ctx.require("the Inspector has the Cloth row", row != null);
            for (UIElement at = row.getParent(); at != null; at = at.getParent()) {
                if (at instanceof com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView scroller
                        && scroller.scrollToChild(row)) {
                    return;
                }
            }
        });
        s.frames(3);
        EsUiTest.clickPoint(s, "the Cloth row's picker", ctx -> centreOf(byId(clothRow(ctx), "es_asset_pick")));
        s.waitUntil("the cloth picker, for this mesh", ctx -> ctx.exists("#es_cloth_picker_create"));
    }

    private static SkinnedMeshRendererComponent renderer(TestContext ctx) {
        return ctx.<ESObject>get(WEARER).getComponent(SkinnedMeshRendererComponent.class);
    }

    /** The Inspector's group for the renderer, as it is now: an edit can build it again. */
    @Nullable
    private static ConfiguratorGroup rendererGroup(TestContext ctx) {
        var shown = EsUiTest.editor(ctx).inspectorView.inspector.getInspectedConfigurable();
        return shown instanceof ESObjectInspector inspector ? inspector.groupOf(renderer(ctx)) : null;
    }

    @Nullable
    private static ClothRefConfigurator clothRow(TestContext ctx) {
        ConfiguratorGroup group = rendererGroup(ctx);
        List<ClothRefConfigurator> rows =
                group == null ? List.of() : EsUiTest.descendantsOfType(group, ClothRefConfigurator.class);
        return rows.size() == 1 ? rows.getFirst() : null;
    }

    /** Whether the Cloth row is shown, and each of the rows only a cloth uses is there and shown as {@code shown}. */
    private static boolean clothOnlyRowsShown(TestContext ctx, boolean expected) {
        ConfiguratorGroup group = rendererGroup(ctx);
        if (group == null || !shown(clothRow(ctx))) {
            ctx.log("the Cloth row is not shown");
            return false;
        }
        List<String> found = new ArrayList<>();
        for (Configurator row : EsUiTest.descendantsOfType(group, Configurator.class)) {
            var field = row.getSourceField();
            if (field != null && CLOTH_ONLY_ROWS.contains(field.getName())) {
                if (shown(row) != expected) {
                    ctx.log(field.getName() + (expected ? " is hidden" : " is shown"));
                    return false;
                }
                found.add(field.getName());
            }
        }
        ctx.log("the rows only a cloth uses, " + (expected ? "shown" : "hidden") + ": " + found);
        return found.size() == CLOTH_ONLY_ROWS.size();
    }

    /** LDLib2's copy dialog's name field, wherever it was put; null when none is open. */
    @Nullable
    private static UIElement copyNameField(TestContext ctx) {
        return byClass(EsUiTest.editor(ctx).getModularUI().ui.rootElement, "__copy-name-field__");
    }

    private static float[] centreOf(@Nullable UIElement element) {
        if (element == null) {
            throw new IllegalStateException("no such element");
        }
        return new float[] {
            element.getPositionX() + element.getSizeWidth() / 2, element.getPositionY() + element.getSizeHeight() / 2
        };
    }

    /** What a skinned renderer drawing {@code mesh} offers on its Cloth row — the row its Inspector builds. */
    private static List<IResourcePath> offered(String mesh) {
        SkinnedMeshRendererComponent renderer = new SkinnedMeshRendererComponent();
        renderer.setMeshName(mesh);
        List<ClothRefConfigurator> rows = new ArrayList<>();
        ConfiguratorGroup group = new ConfiguratorGroup();
        renderer.buildConfigurator(group);
        collect(group, rows);
        return rows.size() == 1 ? rows.getFirst().offered() : List.of();
    }

    private static void collect(UIElement element, List<ClothRefConfigurator> out) {
        if (element instanceof ClothRefConfigurator row) {
            out.add(row);
        }
        for (UIElement child : element.getChildren()) {
            collect(child, out);
        }
    }

    // ------------------------------------------------------------------ a mesh that changed

    private static void stale(ScenarioBuilder s) {
        // ---- the cape's mesh imported again with its parts the other way round: the cloth's part 2 is the body now
        s.step("back to this test's cloth", ctx -> EsUiTest.bringToFront(view(ctx)))
                .step("the cape's mesh imported again, its parts the other way round", ctx -> {
                    List<ClothMask> masks = new ArrayList<>();
                    for (ClothMask mask : asset(ctx).masks) {
                        masks.add(mask.copy());
                    }
                    ctx.put(MASKS, masks);
                    ctx.put(AFTER, asset(ctx).skinBlend.clone());
                    Mesh original = AssetLookup.findByRef(MeshResource.INSTANCE, ctx.get(MESH));
                    ctx.require("the cape's mesh", original != null && original.submeshCount() == 2);
                    ctx.put(CAPE_MESH, original);
                    writeMesh(withParts(original, original.submesh(1), original.submesh(0)));
                })
                .timeoutMs(5_000)
                .waitUntil(
                        "the tab sees it: the paint no longer lines up, and Remap Paint is offered",
                        ctx -> view(ctx).stale()
                                && view(ctx).statusText().getString().equals(I18n.get("es.cloth.status.stale"))
                                && shown(byId(view(ctx), "es_cloth_remap")));
        // pressed and let go in one step: the button goes as soon as it has done its work
        EsUiTest.clickPoint(s, "Remap Paint", ctx -> centreOf(byId(view(ctx), "es_cloth_remap")));
        s.waitUntil("Remap Paint: the cloth fits its mesh again", ctx -> !view(ctx)
                        .stale())
                .check(
                        "on the cape where it went, part 1 — not the body, which has the cape's old number",
                        ctx -> asset(ctx).renderSubmesh == 0 && asset(ctx).simSubmesh == -1)
                .check(
                        "every layer and the skin blend exactly as painted: only the order of the parts changed",
                        ctx -> asset(ctx).masks.equals(ctx.get(MASKS))
                                && Arrays.equals(asset(ctx).skinBlend, ctx.get(AFTER)))
                .check("the status bar says which part, and that nothing moved", ctx -> {
                    Mesh mesh = AssetLookup.findByRef(MeshResource.INSTANCE, ctx.get(MESH));
                    String said = view(ctx).statusText().getString();
                    ctx.log("said: " + said);
                    return said.equals(I18n.get(
                            "es.cloth.status.remapped",
                            ClothParts.label(ctx.get(MESH), mesh, 0).getString(),
                            "0.000"));
                });

        // ---- the flag's mesh imported again without its pole, the flag a little further out: its part 2 is gone
        s.step("the flag's mesh imported again: the pole gone, the flag 0.03 further out", ctx -> {
                    ClothAsset flag = AssetLookup.findByRef(
                            ClothResource.INSTANCE,
                            ctx.<ClothExample.Built>get(BUILT).flagCloth());
                    Mesh original = AssetLookup.findByRef(MeshResource.INSTANCE, flag.mesh);
                    ctx.require("the flag's mesh", original != null && original.submeshCount() == 2);
                    ctx.put(FLAG_MESH, original);
                    writeMesh(withParts(original, moved(original.submesh(1), 0.03f)));
                })
                .step(
                        "open the flag's cloth",
                        ctx -> EsUiTest.openByRef(
                                ctx,
                                ClothResource.INSTANCE,
                                ctx.<ClothExample.Built>get(BUILT).flagCloth()));
        s.timeoutMs(20_000)
                .waitUntil(
                        "it opens all the same, and says the part it was painted on is gone",
                        ctx -> flagView(ctx) != null
                                && flagView(ctx)
                                        .statusText()
                                        .getString()
                                        .equals(I18n.get("es.cloth.status.part_missing", 2))
                                && shown(byId(flagView(ctx), "es_cloth_remap")))
                .waitMs(500)
                .check("and stays open, its panes drawn", ctx -> flagView(ctx) != null && shown(flagView(ctx)));
        EsUiTest.clickPoint(s, "Remap Paint in the flag's tab", ctx -> centreOf(byId(flagView(ctx), "es_cloth_remap")));
        s.waitUntil("Remap Paint: the flag's cloth fits its mesh again", ctx -> !flagView(ctx)
                        .stale())
                .check("on the flag, part 1 now, its paint gone with it: the column by the pole pinned", ctx -> {
                    ClothAsset asset = flagView(ctx).state().asset();
                    float[] values = asset.enabledMask(ClothTarget.MAX_DISTANCE).values;
                    if (asset.renderSubmesh != 0 || values.length != FLAG_COLUMNS * FLAG_ROWS) {
                        ctx.log("on part " + asset.renderSubmesh + ", " + values.length + " values");
                        return false;
                    }
                    for (int r = 0; r < FLAG_ROWS; r++) {
                        for (int c = 0; c < FLAG_COLUMNS; c++) {
                            if (values[r * FLAG_COLUMNS + c] != (c == 0 ? 0 : 1)) {
                                ctx.log("row " + r + " column " + c + " is " + values[r * FLAG_COLUMNS + c]);
                                return false;
                            }
                        }
                    }
                    return true;
                })
                .check("the status bar says which part, and how far the paint moved", ctx -> {
                    ClothAsset asset = flagView(ctx).state().asset();
                    Mesh mesh = AssetLookup.findByRef(MeshResource.INSTANCE, asset.mesh);
                    String said = flagView(ctx).statusText().getString();
                    ctx.log("said: " + said);
                    return said.equals(I18n.get(
                            "es.cloth.status.remapped",
                            ClothParts.label(asset.mesh, mesh, 0).getString(),
                            "0.030"));
                })
                .screenshot("cloth_editor_remapped_flag");
    }

    /** {@code mesh} as an import would write it again with other parts: its name, joints and binds, these parts. */
    private static Mesh withParts(Mesh mesh, SubMesh... parts) {
        String[] joints = new String[mesh.skinJointCount()];
        Matrix4f[] binds = new Matrix4f[joints.length];
        for (int j = 0; j < joints.length; j++) {
            joints[j] = mesh.skinJointName(j);
            binds[j] = new Matrix4f(mesh.inverseBind(j));
        }
        return new Mesh(mesh.name(), joints, binds, parts);
    }

    /** A part moved {@code dz} along Z, everything else as it was. */
    private static SubMesh moved(SubMesh part, float dz) {
        float[] positions = part.positions().clone();
        for (int v = 0; v < part.vertexCount(); v++) {
            positions[3 * v + 2] += dz;
        }
        return new SubMesh(
                part.materialSlot(),
                positions,
                part.normals(),
                part.uv0(),
                part.colors(),
                part.joints(),
                part.weights(),
                part.indices());
    }

    /** Writes a mesh over the library's one of its name: what importing it again does. */
    private static void writeMesh(Mesh mesh) {
        CharacterExample.writeAsset(MeshResource.INSTANCE, mesh.name(), mesh);
    }

    @Nullable
    private static ClothEditorView flagView(TestContext ctx) {
        return ClothContainer.openOn(
                IResourcePath.parse(ctx.<ClothExample.Built>get(BUILT).flagCloth()));
    }

    // ------------------------------------------------------------------ the example's cape

    private static void example(ScenarioBuilder s) {
        s.step(
                "open the example's cape",
                ctx -> EsUiTest.openByRef(
                        ctx,
                        ClothResource.INSTANCE,
                        ctx.<ClothExample.Built>get(BUILT).capeCloth()));
        s.timeoutMs(20_000)
                .waitUntil("it opens simulating, and runs", ctx -> {
                    ClothEditorView view = exampleView(ctx);
                    ClothInstance instance =
                            view == null ? null : view.preview().instance();
                    return view != null
                            && view.state().mode() == ClothEditorState.Mode.SIMULATE
                            && instance != null
                            && instance.hasResult();
                })
                .timeoutMs(5_000)
                .waitUntil("⭐ its top row is pinned, on the animation, and the rest is not", ctx -> {
                    ClothInstance instance = exampleView(ctx).preview().instance();
                    var simulation = instance.simulation();
                    float[] x = simulation.positions(), anim = simulation.animatedPositions();
                    float top = 0, rest = 0;
                    for (int i = 0; i < simulation.particleCount(); i++) {
                        float d = new Vector3f(x[3 * i], x[3 * i + 1], x[3 * i + 2])
                                .distance(anim[3 * i], anim[3 * i + 1], anim[3 * i + 2]);
                        if (i < COLUMNS) {
                            top = Math.max(top, d);
                        } else {
                            rest = Math.max(rest, d);
                        }
                    }
                    int pinned = instance.build().kinematicCount();
                    ctx.log(pinned + " pinned of " + simulation.particleCount() + "; the top row off the animation by "
                            + top + ", the rest by up to " + rest);
                    return pinned == COLUMNS && top < 1e-3f && rest > 1e-3f;
                })
                .timeoutMs(5_000)
                .waitUntil("framed from the side the cape faces, behind the body, all of it in view", ctx -> {
                    var camera = exampleView(ctx).preview().sceneEditor().scene.getRenderer();
                    Vector3f eye = camera.getEyePos(), at = camera.getLookAt();
                    return eye.z - at.z > 0.8f * eye.distance(at) && eye.distance(at) > 2f;
                })
                .screenshot("cloth_editor_example_cape");
    }

    // ------------------------------------------------------------------ gestures and readings

    /** The New Cloth dialog's name field. */
    private static TextField nameField(TestContext ctx) {
        UIElement field = find(ctx.el("#es_cloth_new_name").element(), TextField.class);
        ctx.require("the name row has its field", field != null);
        return (TextField) field;
    }

    /** The first element of a kind under {@code root}, itself included. */
    @Nullable
    private static UIElement find(UIElement root, Class<?> kind) {
        if (kind.isInstance(root)) {
            return root;
        }
        for (UIElement child : root.getChildren()) {
            UIElement found = find(child, kind);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** The first element with a style class under {@code root}. */
    @Nullable
    private static UIElement byClass(UIElement root, String styleClass) {
        if (root.getClasses().contains(styleClass)) {
            return root;
        }
        for (UIElement child : root.getChildren()) {
            UIElement found = byClass(child, styleClass);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** The element of an id under {@code root} — one tab's own, where two tabs have one each. */
    @Nullable
    private static UIElement byId(UIElement root, String id) {
        if (id.equals(root.getId())) {
            return root;
        }
        for (UIElement child : root.getChildren()) {
            UIElement found = byId(child, id);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** Whether an element and everything it is in are shown: what a viewer can see, not only what is laid out. */
    private static boolean shown(@Nullable UIElement element) {
        for (UIElement at = element; at != null; at = at.getParent()) {
            if (!at.isDisplayed()) {
                return false;
            }
        }
        return element != null && element.getModularUI() != null;
    }

    /** Scrolls the pane a control is in until it is in view, as the author would before pressing it. */
    private static void reveal(ScenarioBuilder s, String selector) {
        s.step("scroll " + selector + " into view", ctx -> {
            UIElement element = ctx.el(selector).element();
            for (UIElement at = element.getParent(); at != null; at = at.getParent()) {
                if (at instanceof com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView scroller
                        && scroller.scrollToChild(element)) {
                    return;
                }
            }
        });
        s.frames(3);
    }

    /** A press on one vertex, a drag to another, a release: one stroke, Shift held for an erase. */
    private static void stroke(ScenarioBuilder s, String label, int r0, int c0, int r1, int c1, boolean shift) {
        stroke(s, label, ctx -> point(ctx, r0, c0), ctx -> point(ctx, r1, c1), shift);
    }

    private static void stroke(
            ScenarioBuilder s,
            String label,
            java.util.function.Function<TestContext, Vector3f> start,
            java.util.function.Function<TestContext, Vector3f> end,
            boolean shift) {
        if (shift) {
            s.step(label + ": hold Shift", ctx -> ctx.input().keyDown(GLFW.GLFW_KEY_LEFT_SHIFT, GLFW.GLFW_MOD_SHIFT));
        }
        s.step(label + ": aim", ctx -> {
            ctx.put(FROM, project(ctx, start.apply(ctx)));
            ctx.put(TO, project(ctx, end.apply(ctx)));
            float[] from = ctx.get(FROM);
            ctx.input().moveTo(from[0], from[1]);
        });
        s.frames(2);
        s.step(label + ": press", ctx -> {
            float[] from = ctx.get(FROM);
            ctx.input().mouseDown(from[0], from[1], Keys.MOUSE_LEFT);
        });
        for (float t : new float[] {0.25f, 0.5f, 0.75f, 1f}) {
            s.step(label + ": drag " + t, ctx -> {
                float[] from = ctx.get(FROM), to = ctx.get(TO);
                ctx.input().dragTo(from[0] + (to[0] - from[0]) * t, from[1] + (to[1] - from[1]) * t, Keys.MOUSE_LEFT);
            });
            s.frames(2);
        }
        s.step(label + ": release", ctx -> {
            float[] to = ctx.get(TO);
            ctx.input().mouseUp(to[0], to[1], Keys.MOUSE_LEFT);
        });
        if (shift) {
            s.step(label + ": let go of Shift", ctx -> ctx.input().keyUp(GLFW.GLFW_KEY_LEFT_SHIFT, 0));
        }
        s.frames(2);
    }

    /** A narrow editor: the window at a quarter of its width in GUI pixels, then back. */
    private static void narrow(ScenarioBuilder s, String screenshot) {
        s.step("a narrow window", ctx -> {
            if (ctx.get(GUI_SCALE) == null) {
                ctx.put(GUI_SCALE, ctx.mc().options.guiScale().get());
            }
            ctx.put(WIDE, view(ctx).getSizeWidth());
            ctx.mc().options.guiScale().set(4);
            ctx.mc().resizeDisplay();
            parkMouse(ctx);
        });
        // twice the scale is half the width: laid out again at the new size before anything is measured
        s.waitUntil(
                        "the editor laid out again at the narrow size",
                        ctx -> view(ctx).getSizeWidth() < 0.75f * ctx.<Float>get(WIDE))
                .waitMs(800)
                .check("every pane of the editor still has room", ctx -> {
                    ctx.log("the tab " + view(ctx).getSizeWidth() + " wide, its viewport "
                            + view(ctx).preview().getSizeWidth());
                    return view(ctx).getSizeWidth() > 200 && view(ctx).preview().getSizeWidth() > 100;
                })
                .check(
                        "every field shown still wide enough to read and type a number in, every button its word",
                        ctx -> {
                            for (String id : new String[] {
                                "es_cloth_param_edge_stiffness_low",
                                "es_cloth_param_edge_stiffness_high",
                                "es_cloth_param_density",
                                "es_cloth_brush_value",
                                "es_cloth_preview_wind_speed"
                            }) {
                                UIElement field = byId(view(ctx), id);
                                // a field in the tab behind keeps the size it last had: only what is shown counts
                                if (field != null && shown(field) && field.getSizeWidth() < 28) {
                                    ctx.log(id + " is " + field.getSizeWidth() + " wide");
                                    return false;
                                }
                            }
                            UIElement pick = byId(view(ctx), "es_cloth_pick");
                            float words = ctx.mc().font.width(I18n.get("es.cloth.brush.pick"));
                            if (pick != null && shown(pick) && pick.getSizeWidth() < words) {
                                ctx.log("Pick is " + pick.getSizeWidth() + " wide for " + words + " of words");
                                return false;
                            }
                            return true;
                        })
                .screenshot(screenshot)
                .step("the window as it was", ctx -> {
                    ctx.mc().options.guiScale().set(ctx.<Integer>get(GUI_SCALE));
                    ctx.mc().resizeDisplay();
                })
                .waitUntil(
                        "laid out again at the size it was",
                        ctx -> view(ctx).getSizeWidth() > 0.9f * ctx.<Float>get(WIDE))
                .waitMs(400);
    }

    /**
     * How far the running cloth's vertices are from where the animation has them: {@code [top, rest, along]} — the most
     * any vertex of the top row is, the most any other is, and how far the others are on average along +Z, the way the
     * preview's wind at a direction of 0 blows. The simulation's space has the level's axes, as the wind has.
     */
    private static float[] drift(TestContext ctx) {
        ClothInstance instance = view(ctx).preview().instance();
        ctx.require("the cloth runs", instance != null && instance.simulation() != null);
        var simulation = instance.simulation();
        float[] x = simulation.positions(), anim = simulation.animatedPositions();
        float top = 0, rest = 0, along = 0;
        int count = simulation.particleCount();
        for (int i = 0; i < count; i++) {
            float dx = x[3 * i] - anim[3 * i], dy = x[3 * i + 1] - anim[3 * i + 1], dz = x[3 * i + 2] - anim[3 * i + 2];
            float d = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (i < COLUMNS) {
                top = Math.max(top, d);
            } else {
                rest = Math.max(rest, d);
                along += dz;
            }
        }
        return new float[] {top, rest, count > COLUMNS ? along / (count - COLUMNS) : 0};
    }

    private static void parkMouse(TestContext ctx) {
        var window = ctx.mc().getWindow();
        ctx.input().moveTo(window.getGuiScaledWidth() * 0.5f, window.getGuiScaledHeight() * 0.995f);
    }

    private static void parkMouseAndBlur(TestContext ctx) {
        ClothEditorView view = view(ctx);
        if (view != null) {
            view.focus();
        }
        parkMouse(ctx);
    }

    /** Clothes a run left behind (one stopped half way): the dialog's name must be free, for the path it is read at. */
    private static void removeLeftovers(TestContext ctx) {
        IResourceProvider<ClothAsset> provider = EsUiTest.fileProvider(ClothResource.INSTANCE);
        if (provider == null) {
            return;
        }
        for (var entry :
                new ArrayList<>(ClothResource.INSTANCE.getResourceInstance().listAllResourceEntries())) {
            if (entry.provider() == provider && entry.getResourceName().startsWith(NAME + "Cape_cloth")) {
                provider.removeResource(entry.path());
                EditorMeta.forget(entry.path());
            }
        }
    }

    @Nullable
    private static ClothEditorView view(TestContext ctx) {
        IResourcePath path = ctx.get(PATH);
        if (path == null) {
            IResourceProvider<ClothAsset> provider = EsUiTest.fileProvider(ClothResource.INSTANCE);
            if (provider == null) {
                return null;
            }
            for (var entry : ClothResource.INSTANCE.getResourceInstance().listAllResourceEntries()) {
                if (entry.provider() == provider && entry.getResourceName().startsWith(NAME + "Cape_cloth")) {
                    path = entry.path();
                }
            }
            if (path == null) {
                return null;
            }
            ctx.put(PATH, path);
        }
        return ClothContainer.openOn(path);
    }

    @Nullable
    private static ClothEditorView exampleView(TestContext ctx) {
        return ClothContainer.openOn(
                IResourcePath.parse(ctx.<ClothExample.Built>get(BUILT).capeCloth()));
    }

    private static ClothEditorState state(TestContext ctx) {
        return view(ctx).state();
    }

    private static ClothAsset asset(TestContext ctx) {
        return state(ctx).asset();
    }

    private static ClothMask layerMask(TestContext ctx) {
        return state(ctx).layer();
    }

    private static float[] layer(TestContext ctx) {
        return layerMask(ctx).values;
    }

    private static int index(int row, int column) {
        return row * COLUMNS + column;
    }

    /**
     * A point on the cloth next to a vertex, a share {@code t} of the way towards the vertex one step inwards: a ray at a
     * vertex on the cloth's edge can graze past both its triangles, where a hand aims a little inside.
     */
    private static Vector3f inside(TestContext ctx, int row, int column, float t) {
        int r = row == 0 ? 1 : row == ROWS - 1 ? ROWS - 2 : row;
        int c = column == 0 ? 1 : column == COLUMNS - 1 ? COLUMNS - 2 : column;
        return point(ctx, row, column).lerp(point(ctx, r, c), t);
    }

    /** Where a vertex of the cape is drawn now, posed. */
    private static Vector3f point(TestContext ctx, int row, int column) {
        float[] p = view(ctx).preview().painter().points();
        int i = index(row, column);
        ctx.require("the cloth is posed", p.length >= 3 * (i + 1));
        return new Vector3f(p[3 * i], p[3 * i + 1], p[3 * i + 2]);
    }

    private static boolean allEqual(float[] values, float value) {
        for (float v : values) {
            if (v != value) {
                return false;
            }
        }
        return true;
    }

    private static float distanceToSegment(Vector3f p, Vector3f a, Vector3f b) {
        Vector3f ab = new Vector3f(b).sub(a);
        float t = ab.lengthSquared() < 1e-12f
                ? 0
                : Math.clamp(new Vector3f(p).sub(a).dot(ab) / ab.lengthSquared(), 0f, 1f);
        return new Vector3f(a).fma(t, ab).distance(p);
    }

    /** A point of the scene on screen, from the camera, as the physics asset editor's scenario works it out. */
    private static float[] project(TestContext ctx, Vector3f world) {
        var scene = view(ctx).preview().sceneEditor().scene;
        var renderer = scene.getRenderer();
        ctx.require("the viewport has a renderer", renderer != null);
        Vector3f eye = renderer.getEyePos();
        Vector3f forward = new Vector3f(renderer.getLookAt()).sub(eye).normalize();
        Vector3f right = new Vector3f(forward).cross(renderer.getWorldUp()).normalize();
        Vector3f up = new Vector3f(right).cross(forward).normalize();
        Vector3f offset = new Vector3f(world).sub(eye);
        float width = scene.getContentWidth(), height = scene.getPaddingHeight();
        float depth = offset.dot(forward);
        ctx.require("the point is in front of the camera", depth > 1e-4f);
        float tan = (float) Math.tan(Math.toRadians(renderer.getFov() * 0.5));
        float x = offset.dot(right) / (depth * tan * (width / height));
        float y = offset.dot(up) / (depth * tan);
        ctx.require("the point is inside the viewport", Math.abs(x) <= 1 && Math.abs(y) <= 1);
        return new float[] {
            scene.getContentX() + (x * 0.5f + 0.5f) * width, scene.getContentY() + (0.5f - y * 0.5f) * height
        };
    }
}
