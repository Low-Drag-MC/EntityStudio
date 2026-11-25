package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.cloth.ClothMask;
import com.lowdragmc.entitystudio.core.cloth.ClothTarget;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.gui.editor.cloth.ClothContainer;
import com.lowdragmc.entitystudio.gui.editor.cloth.ClothEditorState;
import com.lowdragmc.entitystudio.gui.editor.cloth.ClothEditorView;
import com.lowdragmc.entitystudio.gui.editor.cloth.ClothRefConfigurator;
import com.lowdragmc.entitystudio.gui.editor.cloth.ClothViewOptions;
import com.lowdragmc.entitystudio.gui.editor.cloth.NewClothDialog;
import com.lowdragmc.entitystudio.gui.editor.example.ClothExample;
import com.lowdragmc.entitystudio.gui.editor.preview.EditorMeta;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClothResource;
import com.lowdragmc.entitystudio.gui.editor.resource.DraggedAsset;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.runtime.prefab.ClothInstance;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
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
import net.minecraft.client.resources.language.I18n;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

/**
 * <b>The cloth editor</b> (doc 72 §5), as a first-time author uses it to make a cape, all from code-built assets — no
 * dev assets: the cloth example's cape mesh picked in New Cloth…, its cape part found on its own; the new cloth opened
 * pinned all over and saying so; a stroke painted, undone and redone; Clear, Fill, the top row erased to pin it; a second
 * layer with a gradient and a smoothing on it, renamed and the rename undone; a Max Distance layer turned on in another's
 * place and saying which it turned off; Simulate, the cape hanging from its pinned row and lower with Max Distance
 * narrowed; the renderer's cloth picker offering only this mesh's cloths; the example's own cape opened simulating.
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
    private static final String PREFS = "cloth_editor.prefs";

    private static final int COLUMNS = ClothExample.CAPE_COLUMNS;
    private static final int ROWS = ClothExample.CAPE_ROWS;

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
        s.teardown("take the cloth this made out of the library", ctx -> {
            IResourcePath path = ctx.get(PATH);
            IResourceProvider<ClothAsset> provider = EsUiTest.fileProvider(ClothResource.INSTANCE);
            if (path != null && provider != null && provider.hasResource(path)) {
                provider.removeResource(path);
                EditorMeta.forget(path);
            }
        });
        s.step("the brush as it comes, whatever an earlier run left", ctx -> {
            ClothViewOptions.setRadius(ClothViewOptions.DEFAULT_RADIUS);
            ClothViewOptions.setStrength(1);
            ClothViewOptions.setHardness(0.5f);
            ClothViewOptions.setAutoRange(false);
            for (ClothViewOptions.Debug view : ClothViewOptions.Debug.values()) {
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
        simulate(s);
        picker(s);
        stale(s);
        example(s);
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
                .check("the cloth part found: the cape, the part on bones after the body", ctx -> EsUiTest.textOf(
                                ctx.el("#es_cloth_new_part").element())
                        .contains("2"))
                .settleMs(300)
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
                .check(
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
                .step("the mouse off the viewport", ClothEditorScenario::parkMouse)
                .settleMs(600)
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
                .settleMs(300)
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
                .check(
                        "the status bar reads the value under the cursor",
                        ctx -> view(ctx).statusText().getString().contains("1.000"))
                .settleMs(300)
                .screenshot("cloth_editor_pinned_top");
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
        s.settleMs(300).screenshot("cloth_editor_gradient");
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
                .check("and the status bar says which it turned off", ctx -> view(ctx)
                        .statusText()
                        .getString()
                        .contains(asset(ctx).masks.get(0).name))
                .settleMs(300)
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
    }

    // ------------------------------------------------------------------ simulating

    private static void simulate(ScenarioBuilder s) {
        s.step(
                        "the preview animation playing again: the body walks",
                        ctx -> view(ctx).preview().animPreview().transport().play())
                .click("#es_cloth_mode_simulate")
                .check("Simulate", ctx -> state(ctx).mode() == ClothEditorState.Mode.SIMULATE)
                .timeoutMs(20_000)
                .waitUntil("the cape running on the preview, as in the game", ctx -> {
                    ClothInstance instance = view(ctx).preview().instance();
                    return instance != null
                            && instance.hasResult()
                            && view(ctx).preview().wearing();
                })
                // what the Preview tab's Wind Speed does: the solver's wind, blowing towards +Z
                .step("a preview wind", ctx -> state(ctx).setWindSpeed(8))
                .hold(1500)
                .check("it blows from its pinned row: the top still, the rest swung out", ctx -> {
                    float[] drift = drift(ctx);
                    ctx.log("top row drifts at most " + drift[0] + ", the rest up to " + drift[1]);
                    return drift[0] < 1e-3f && drift[1] > 0.05f;
                })
                .step("the debug views: the simulated surface and how far each vertex may move", ctx -> {
                    ClothViewOptions.setDebug(ClothViewOptions.Debug.SIMULATION_MESH, true);
                    ClothViewOptions.setDebug(ClothViewOptions.Debug.MAX_DISTANCES, true);
                    parkMouse(ctx);
                })
                .check("the status bar counts what moves and what is pinned", ctx -> {
                    String stats = view(ctx).statsText().getString();
                    ctx.log("stats: " + stats);
                    return stats.contains(String.valueOf(COLUMNS)) && stats.contains("ms");
                })
                .settleMs(800)
                .screenshot("cloth_editor_simulate_default");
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
                .hold(1000)
                .check("no vertex more than a tenth of a block from where the animation has it", ctx -> {
                    float[] drift = drift(ctx);
                    ctx.log("with Max Distance 0.1 the rest drifts up to " + drift[1]);
                    return drift[1] <= 0.1f + 0.01f;
                })
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .check("Max Distance High back to 1", ctx -> asset(ctx).config.maxDistance.high == 1f)
                .step("the wind still", ctx -> state(ctx).setWindSpeed(0))
                .step("debug views off", ctx -> {
                    for (ClothViewOptions.Debug view : ClothViewOptions.Debug.values()) {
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
        s.step("the cloth's record of its mesh one off, as after the mesh was imported again", ctx -> {
            asset(ctx).simPositionHash++;
            state(ctx).document.changed();
        });
        s.waitUntil(
                "the status bar says the paint no longer lines up, and offers to carry it over",
                ctx -> view(ctx).stale()
                        && view(ctx).statusText().getString().equals(I18n.get("es.cloth.status.stale"))
                        && ctx.el("#es_cloth_remap").element().isDisplayed());
        // pressed and let go in one step: the button goes as soon as it has done its work
        EsUiTest.clickPoint(s, "Remap Paint", EsUiTest.at("#es_cloth_remap"));
        s.waitUntil("Remap Paint: the cloth fits its mesh again", ctx -> !view(ctx)
                        .stale())
                .check(
                        "and its paint is where it was: nothing moved",
                        ctx -> view(ctx).statusText().getString().contains("0.000"));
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
                .waitUntil("it opens simulating — its top row is pinned and the rest is not — and runs", ctx -> {
                    ClothEditorView view = exampleView(ctx);
                    ClothInstance instance =
                            view == null ? null : view.preview().instance();
                    return view != null
                            && view.state().mode() == ClothEditorState.Mode.SIMULATE
                            && instance != null
                            && instance.hasResult();
                })
                .timeoutMs(5_000)
                .waitUntil("framed from the side the cape faces, behind the body, all of it in view", ctx -> {
                    var camera = exampleView(ctx).preview().sceneEditor().scene.getRenderer();
                    Vector3f eye = camera.getEyePos(), at = camera.getLookAt();
                    return eye.z - at.z > 0.8f * eye.distance(at) && eye.distance(at) > 2f;
                })
                .step("the mouse off the viewport", ClothEditorScenario::parkMouse)
                .settleMs(800)
                .screenshot("cloth_editor_example_cape");
    }

    // ------------------------------------------------------------------ gestures and readings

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
            ctx.mc().options.guiScale().set(4);
            ctx.mc().resizeDisplay();
            parkMouse(ctx);
        });
        s.settleMs(800)
                .check(
                        "every pane of the editor still has room",
                        ctx -> view(ctx).getSizeWidth() > 200
                                && view(ctx).preview().getSizeWidth() > 100)
                .screenshot(screenshot)
                .step("the window as it was", ctx -> {
                    ctx.mc().options.guiScale().set(ctx.<Integer>get(GUI_SCALE));
                    ctx.mc().resizeDisplay();
                });
        s.settleMs(600);
    }

    /**
     * How far the running cloth's vertices are from where the animation has them, the top row and the rest: {@code
     * [top, rest]}, the most of each.
     */
    private static float[] drift(TestContext ctx) {
        ClothInstance instance = view(ctx).preview().instance();
        ctx.require("the cloth runs", instance != null && instance.simulation() != null);
        var simulation = instance.simulation();
        float[] x = simulation.positions(), anim = simulation.animatedPositions();
        float top = 0, rest = 0;
        for (int i = 0; i < simulation.particleCount(); i++) {
            float dx = x[3 * i] - anim[3 * i], dy = x[3 * i + 1] - anim[3 * i + 1], dz = x[3 * i + 2] - anim[3 * i + 2];
            float d = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (i < COLUMNS) {
                top = Math.max(top, d);
            } else {
                rest = Math.max(rest, d);
            }
        }
        return new float[] {top, rest};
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
