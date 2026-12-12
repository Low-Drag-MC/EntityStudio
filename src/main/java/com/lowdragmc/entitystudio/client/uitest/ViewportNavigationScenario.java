package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.ESEditorActions;
import com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator;
import com.lowdragmc.entitystudio.gui.editor.mesh.MeshViewerView;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.DraggedAsset;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.gui.editor.resource.PhysicsAssetResource;
import com.lowdragmc.entitystudio.gui.editor.resource.RegisteredFolders;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewSceneView;
import com.lowdragmc.entitystudio.gui.editor.view.ViewAxes;
import com.lowdragmc.entitystudio.gui.editor.view.ViewportNavigation;
import com.lowdragmc.entitystudio.gui.editor.view.ViewportSnap;
import com.lowdragmc.entitystudio.runtime.player.PlayerModelAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.lowdraglib2.editor.resource.BuiltinResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Scene;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Selector;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * A preview viewport's camera and the asset panels around it: the read-only mesh viewer a double-click opens, shaded
 * or as a wireframe from its Show menu, the clickable axes in its corner (a view along an axis goes orthographic until
 * the camera turns), F, the wheel, the Alt+H/J/K/G views, the snap steps, and the panels' Import Model... entry where a
 * new file can go.
 */
@LDLRegisterClient(
        name = "es_viewport_navigation",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ViewportNavigationScenario implements UIScenario {

    private static final String MESH = "es.viewport_navigation.mesh";
    private static final String ZOOM = "es.viewport_navigation.zoom";
    private static final String MATERIAL = "es.viewport_navigation.material";
    private static final String DIALOGS = "es.viewport_navigation.dialogs";
    private static final String PANEL = "es.viewport_navigation.panel";
    private static final String DISPLAY = "es.viewport_navigation.display";
    private static final String SHADED_WIRE = "es.viewport_navigation.shaded_wire";
    private static final String WIRE_ONLY = "es.viewport_navigation.wire_only";
    /** How many objects under the prefab's top drew the body before the drop. */
    private static final String PLACED = "es.viewport_navigation.placed";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "viewport")
                .guiScale(2)
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);

        // ---- the mesh viewer, on the built-in player's body from the registered folder ----
        s.step("double-click the player's body in the mesh panel's registered folder", ctx -> {
            var folder = registeredFolder(MeshResource.INSTANCE);
            ctx.require("the mesh panel has a registered folder", folder != null);
            IResourcePath body = folder.createSubPath(PlayerModelAssets.meshRef("body"));
            ctx.require("the body is listed there", folder.hasResource(body));
            ctx.put(MESH, body);
            ctx.require(
                    "the mesh panel shows its registered folder",
                    EsUiTest.openResourceType(ctx, MeshResource.INSTANCE, folder));
            var panel = EsUiTest.providerContainer(ctx, MeshResource.INSTANCE, folder);
            ctx.require("its panel is on screen", panel != null);
            // what a double-click on the tile runs
            panel.editResource(body);
        });
        s.timeoutMs(10_000)
                .waitUntil("a viewer opens on it, laid out", ctx -> {
                    MeshViewerView viewer = viewer(ctx);
                    return viewer != null && viewer.viewport().sceneEditor.scene.getSizeWidth() > 0;
                })
                .check("it draws the body, each slot with the player's own material", ctx -> {
                    MeshViewerView viewer = viewer(ctx);
                    String[] materials = viewer.renderer().materials();
                    boolean resolved = viewer.renderer().mesh() == viewer.mesh();
                    boolean filled = materials.length == viewer.mesh().materialSlotCount() && materials.length > 0;
                    for (int slot = 0; filled && slot < materials.length; slot++) {
                        filled = !materials[slot].isEmpty() && viewer.renderer().materialForSlot(slot) != null;
                    }
                    ctx.log("slots " + List.of(materials) + ", mesh resolved " + resolved);
                    return resolved && filled;
                })
                .check(
                        "a material row per slot, and no snap steps: nothing here is moved",
                        ctx -> rows(viewer(ctx)).size() == viewer(ctx).mesh().materialSlotCount()
                                && viewer(ctx).viewport().sceneEditor.topBar.getChildren().stream()
                                        .noneMatch(child -> child.hasClass(ViewportSnap.BUTTON_CLASS)))
                .step("double-click it again", ctx -> {
                    var folder = registeredFolder(MeshResource.INSTANCE);
                    EsUiTest.providerContainer(ctx, MeshResource.INSTANCE, folder)
                            .editResource(ctx.get(MESH));
                })
                .check(
                        "the same viewer, not a second",
                        ctx -> EsUiTest.editor(ctx).rootWindow.getAllViews().stream()
                                        .filter(view -> view instanceof MeshViewerView)
                                        .count()
                                == 1)
                .settleMs(600)
                .screenshot("01_mesh_viewer");

        // ---- the axes in the corner ----
        s.step("start from perspective", ctx -> scene(ctx).useOrtho(false));
        clickHandle(s, "click the axes' Y", ViewportNavigation.View.TOP);
        s.timeoutMs(3_000)
                .waitUntil(
                        "the camera turns to look down", ctx -> !navigation(ctx).isTurning())
                .check("from straight above, and orthographic as it got there", ctx -> {
                    ctx.log("pitch " + scene(ctx).getRotationPitch() + ", ortho "
                            + scene(ctx).isUseOrtho());
                    return scene(ctx).getRotationPitch() > 89f
                            && scene(ctx).isUseOrtho()
                            && navigation(ctx).isAutoOrtho();
                })
                .check(
                        "the header's projection says so",
                        ctx -> Boolean.TRUE.equals(projection(ctx).getValue()))
                .settleMs(300)
                .screenshot("03_top_orthographic");
        EsUiTest.drag(s, "turn the camera by hand", corner(0.6f, 0.3f), corner(0.8f, 0.35f));
        s.waitUntil(
                        "perspective again",
                        ctx -> !scene(ctx).isUseOrtho() && !navigation(ctx).isAutoOrtho())
                .check(
                        "the header too",
                        ctx -> Boolean.FALSE.equals(projection(ctx).getValue()));

        clickHandle(s, "click the axes' middle", null);
        s.check(
                "orthographic, chosen rather than automatic",
                ctx -> scene(ctx).isUseOrtho() && !navigation(ctx).isAutoOrtho());
        clickHandle(s, "click the axes' X", ViewportNavigation.View.RIGHT);
        s.timeoutMs(3_000)
                .waitUntil("the camera turns to look from +X", ctx -> !navigation(ctx)
                        .isTurning())
                .check(
                        "level, along X",
                        ctx -> Math.abs(scene(ctx).getRotationPitch()) < 0.01f
                                && Math.abs(net.minecraft.util.Mth.wrapDegrees(
                                                scene(ctx).getRotationYaw()))
                                        < 0.01f);
        // looking along X, its end pointing at the viewer sits on the middle: a click there turns round, as Blender's
        clickHandle(s, "click the middle, looking along X", null);
        s.timeoutMs(3_000)
                .waitUntil("the camera turns round", ctx -> !navigation(ctx).isTurning())
                .check("to look from -X, level, still orthographic", ctx -> {
                    ctx.log("yaw " + scene(ctx).getRotationYaw() + ", pitch "
                            + scene(ctx).getRotationPitch());
                    return Math.abs(scene(ctx).getRotationPitch()) < 0.01f
                            && Math.abs(net.minecraft.util.Mth.wrapDegrees(
                                            scene(ctx).getRotationYaw() - 180f))
                                    < 0.01f
                            && scene(ctx).isUseOrtho();
                });
        clickHandle(s, "click the middle, looking from -X", null);
        s.timeoutMs(3_000)
                .waitUntil("the camera turns back", ctx -> !navigation(ctx).isTurning())
                .check(
                        "from +X once more",
                        ctx -> Math.abs(net.minecraft.util.Mth.wrapDegrees(
                                        scene(ctx).getRotationYaw()))
                                < 0.01f);
        EsUiTest.drag(s, "turn it by hand again", corner(0.6f, 0.3f), corner(0.8f, 0.35f));
        s.check("still orthographic: it was chosen", ctx -> scene(ctx).isUseOrtho());
        clickHandle(s, "click the middle again", null);
        s.check("perspective", ctx -> !scene(ctx).isUseOrtho());

        // ---- the keys, on the viewer the focus is in ----
        s.step("look somewhere else, and focus the viewer's viewport", ctx -> {
            scene(ctx).setCenter(new Vector3f(6f, 3f, -4f));
            viewer(ctx).viewport().getViewContainer().focus();
        });
        EsUiTest.pressBound(s, ESEditorActions.VIEW_FOCUS);
        s.timeoutMs(3_000)
                .waitUntil("F moves the camera back onto the mesh", ctx -> !navigation(ctx)
                        .isTurning())
                .check("its middle", ctx -> {
                    float[] box = viewer(ctx).mesh().bounds();
                    Vector3f middle =
                            new Vector3f((box[0] + box[3]) / 2f, (box[1] + box[4]) / 2f, (box[2] + box[5]) / 2f);
                    ctx.log("centre " + scene(ctx).getCenter() + ", mesh middle " + middle);
                    return scene(ctx).getCenter().distance(middle) < 1e-3f;
                });
        EsUiTest.pressBound(s, ESEditorActions.VIEW_TOP);
        s.timeoutMs(3_000)
                .waitUntil("Alt+J: from above", ctx -> !navigation(ctx).isTurning())
                .check(
                        "orthographic",
                        ctx -> scene(ctx).getRotationPitch() > 89f && scene(ctx).isUseOrtho());
        EsUiTest.pressBound(s, ESEditorActions.VIEW_FRONT);
        s.timeoutMs(3_000)
                .waitUntil("Alt+H: from the front", ctx -> !navigation(ctx).isTurning())
                .check(
                        "from -Z, level",
                        ctx -> Math.abs(scene(ctx).getRotationPitch()) < 0.01f
                                && Math.abs(net.minecraft.util.Mth.wrapDegrees(
                                                scene(ctx).getRotationYaw() + 90f))
                                        < 0.01f)
                .settleMs(300)
                .screenshot("04_front");
        EsUiTest.pressBound(s, ESEditorActions.VIEW_PERSPECTIVE);
        s.check("Alt+G: perspective", ctx -> !scene(ctx).isUseOrtho());

        // ---- the wheel: a fraction of the distance a notch ----
        s.step("roll the wheel in once over the viewport", ctx -> {
            ctx.put(ZOOM, scene(ctx).getZoom());
            float[] at = corner(0.5f, 0.5f).apply(ctx);
            ctx.input().moveTo(at[0], at[1]);
            ctx.input().scroll(at[0], at[1], 1);
        });
        s.check("closer by the same fraction whatever the distance", ctx -> {
            float was = ctx.get(ZOOM);
            ctx.log("zoom " + was + " -> " + scene(ctx).getZoom());
            return Math.abs(scene(ctx).getZoom() - was / 1.15f) < 1e-3f;
        });

        // the right button held, the wheel is the fly speed and must not move the camera as well
        s.step("hold the right button over the viewport, as flying does", ctx -> {
            ctx.put(ZOOM, scene(ctx).getZoom());
            float[] at = corner(0.5f, 0.5f).apply(ctx);
            ctx.input().moveTo(at[0], at[1]);
            ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_RIGHT);
        });
        s.step("roll the wheel while flying", ctx -> {
            ctx.require(
                    "the camera is flying", viewer(ctx).viewport().sceneEditor.isCameraMoving());
            float[] at = corner(0.5f, 0.5f).apply(ctx);
            ctx.input().scroll(at[0], at[1], 1);
        });
        s.check("the distance is left alone", ctx -> scene(ctx).getZoom() == ctx.<Float>get(ZOOM))
                .step("let go", ctx -> {
                    float[] at = corner(0.5f, 0.5f).apply(ctx);
                    ctx.input().mouseUp(at[0], at[1], Keys.MOUSE_RIGHT);
                });

        // ---- Show: shaded, its wireframe, or both ----
        // Before the skin layer material goes on the slot below: that one blends over a shader that does not, so it
        // writes no depth (doc 77 §8.15), and a mesh drawn with it hides none of the edges behind it.
        s.step("shaded, the mesh framed", ctx -> {
            ctx.put(DISPLAY, MeshViewerView.Display.current());
            MeshViewerView.Display.set(MeshViewerView.Display.SHADED);
            navigation(ctx).frameFocus();
        });
        s.settleMs(400).step("count the wire's colour", ctx -> ctx.put(SHADED_WIRE, wirePixels(ctx)));
        EsUiTest.clickPoint(s, "open Show", EsUiTest.at("#" + MeshViewerView.SHOW_ID));
        s.settleMs(200);
        EsUiTest.clickMenuLeafExactly(
                s,
                "pick Wireframe",
                Component.translatable("es.mesh_viewer.show.wireframe").getString());
        s.settleMs(300)
                .check(
                        "kept as the editor's setting",
                        ctx -> MeshViewerView.Display.current() == MeshViewerView.Display.WIREFRAME)
                .check("the shaded mesh is off", ctx -> !viewer(ctx).renderer().isEnabled())
                .check("its edges are drawn", ctx -> {
                    int wire = ctx.put(WIRE_ONLY, wirePixels(ctx));
                    ctx.log("wire pixels: shaded " + ctx.get(SHADED_WIRE) + ", wireframe " + wire);
                    return wire > ctx.<Integer>get(SHADED_WIRE) + 1000;
                })
                .screenshot("05b_wireframe");
        EsUiTest.clickMenuLeafExactly(
                s,
                "pick Shaded and Wireframe",
                Component.translatable("es.mesh_viewer.show.shaded_and_wireframe")
                        .getString());
        s.settleMs(300)
                .check("the shaded mesh is back", ctx -> viewer(ctx).renderer().isEnabled())
                .check("with the edges in front of it over it, fewer than all of them", ctx -> {
                    int both = wirePixels(ctx);
                    ctx.log("wire pixels over the shaded mesh " + both);
                    return both > ctx.<Integer>get(SHADED_WIRE) + 300 && both < ctx.<Integer>get(WIRE_ONLY);
                })
                .screenshot("05c_shaded_and_wireframe");
        EsUiTest.clickPoint(s, "close the menu", corner(0.9f, 0.9f));
        s.step("shown as it was", ctx -> MeshViewerView.Display.set(ctx.get(DISPLAY)));

        // ---- a material dragged onto a slot's row, as from its tile in the Resources panel ----
        s.step("arm a drag of the player's skin layer material", ctx -> {
            // registered, so there whatever the library holds; it draws the skin's second layer, which this slot's
            // skin did not
            var folder = registeredFolder(MaterialResource.INSTANCE);
            ctx.require("the material panel has a registered folder", folder != null);
            IResourcePath layer = folder.createSubPath(PlayerModelAssets.LAYER_MATERIAL);
            Object value = folder.getResource(layer);
            ctx.require("the layer material is listed", value != null);
            ctx.put(MATERIAL, value);
            EsUiTest.armObjectDrag(ctx, new DraggedAsset(value, layer), "skin layer");
        });
        EsUiTest.drag(s, "drop it on the first slot's row", EsUiTest.at(EsUiTest.DRAG_SOURCE), ctx -> {
            var box = EsUiTest.descendantsWithIdPrefix(rows(viewer(ctx)).getFirst(), "es_asset_pick");
            ctx.require("the row's name box", !box.isEmpty());
            ElementBounds bounds = ElementBounds.of(box.getFirst());
            return new float[] {bounds.centerX(), bounds.centerY()};
        });
        s.timeoutMs(5_000)
                .waitUntil(
                        "the body draws its first slot with it",
                        ctx -> viewer(ctx).renderer().materialForSlot(0) == ctx.get(MATERIAL))
                .check(
                        "and nothing is written to the mesh",
                        ctx -> viewer(ctx).mesh() == viewer(ctx).renderer().mesh())
                .settleMs(400)
                .screenshot("05_slot_material_changed");

        // ---- the mesh dragged from its tile into the prefab's Hierarchy: an object drawing it ----
        s.step("arm a drag of the body, as its tile in the mesh panel makes it", ctx -> {
            EsUiTest.bringToFront(EsUiTest.prefab(ctx).hierarchyView);
            var panel = EsUiTest.providerContainer(ctx, MeshResource.INSTANCE, registeredFolder(MeshResource.INSTANCE));
            ctx.require("the mesh panel is on screen", panel != null);
            ctx.put(PLACED, placedBodies(ctx).size());
            EsUiTest.armObjectDrag(ctx, panel.getOnDragProvider().apply(ctx.get(MESH)), "body");
        });
        EsUiTest.drag(s, "drop it on the prefab's top row", EsUiTest.at(EsUiTest.DRAG_SOURCE), ctx -> {
            ESObject root = EsUiTest.editor(ctx).prefabRoot();
            for (var row :
                    EsUiTest.prefab(ctx).hierarchyView.treeList.getNodeUIs().entrySet()) {
                if (row.getKey().getKey() == root) {
                    ElementBounds bounds = ElementBounds.of(row.getValue());
                    return new float[] {bounds.centerX(), bounds.centerY()};
                }
            }
            ctx.require("the top row is drawn", false);
            return null;
        });
        s.timeoutMs(5_000)
                .waitUntil(
                        "the prefab's top holds one more object drawing the body",
                        ctx -> placedBodies(ctx).size() == ctx.<Integer>get(PLACED) + 1)
                .check("named as its tile, with a plain renderer and the player's own material in each slot", ctx -> {
                    ESObject placed = placedBodies(ctx).getLast();
                    String[] materials =
                            placed.getComponent(MeshRendererComponent.class).materials();
                    boolean filled = materials.length == viewer(ctx).mesh().materialSlotCount() && materials.length > 0;
                    for (String material : materials) {
                        filled &= !material.isEmpty();
                    }
                    ctx.log(placed.name() + ", slots " + List.of(materials));
                    return filled
                            && placed.getComponent(SkinnedMeshRendererComponent.class) == null
                            && placed.name().equals(AssetLookup.displayName(ctx.<IResourcePath>get(MESH)));
                })
                .check(
                        "and selected",
                        ctx -> EsUiTest.prefab(ctx).selected()
                                == placedBodies(ctx).getLast())
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .check("and it is gone", ctx -> placedBodies(ctx).size() == ctx.<Integer>get(PLACED));

        // ---- the snap steps, in the prefab's Scene, and on its gizmo ----
        s.step("bring the prefab's Scene forward", ctx -> EsUiTest.bringToFront(EsUiTest.prefab(ctx).sceneView));
        s.settleMs(200);
        EsUiTest.clickPoint(s, "open Snap", EsUiTest.at("#" + PreviewSceneView.SNAP_ID));
        s.settleMs(200);
        EsUiTest.hoverMenuBranch(
                s,
                "open Rotate",
                Component.translatable("es.viewport.snap.rotate").getString());
        s.settleMs(200).screenshot("06_snap_menu");
        EsUiTest.clickMenuLeaf(
                s,
                "pick 45°",
                Component.translatable("es.viewport.snap.degrees", "45").getString());
        s.settleMs(200)
                .check("kept as the editor's setting", ctx -> ViewportSnap.angle() == 45f)
                .check(
                        "and the Scene's gizmo steps by it",
                        ctx -> Math.abs(EsUiTest.prefab(ctx)
                                                .sceneView
                                                .sceneEditor
                                                .getTransformGizmo()
                                                .getSnapRotate()
                                        - (float) Math.toRadians(45))
                                < 1e-5f);

        // ---- Import Model... in the panels' menus, only where a new file can go ----
        s.check("each import panel offers it on its library folder, never on a read-only one", ctx -> {
            List<String> wrong = new ArrayList<>();
            for (Resource<?> resource : List.of(
                    MeshResource.INSTANCE,
                    MaterialResource.INSTANCE,
                    SkeletonResource.INSTANCE,
                    ClipResource.INSTANCE,
                    PhysicsAssetResource.INSTANCE,
                    SourceModelResource.INSTANCE)) {
                checkImportEntries(resource, wrong);
            }
            ctx.log("wrong " + wrong);
            return wrong.isEmpty();
        });
        s.step("pick Import Model... on the mesh panel's library folder", ctx -> {
            ctx.put(DIALOGS, dialogs(ctx.requireUI()));
            var panel =
                    MeshResource.INSTANCE.createResourceProviderContainer(EsUiTest.fileProvider(MeshResource.INSTANCE));
            EsUiTest.editor(ctx).getModularUI().ui.rootElement.addChild(panel);
            ctx.put(PANEL, panel);
            TreeBuilder.Menu menu = menuOf(panel);
            Runnable importEntry =
                    entry(menu, Component.translatable("es.import_gltf").getString());
            ctx.require("the entry is there", importEntry != null);
            importEntry.run();
        });
        s.timeoutMs(3_000)
                .waitUntil("a file picker opens", ctx -> dialogs(ctx.requireUI()) > ctx.<Integer>get(DIALOGS))
                .step("close it", ctx -> {
                    for (Dialog dialog : EsUiTest.descendantsOfType(ctx.requireUI().ui.rootElement, Dialog.class)) {
                        dialog.close();
                    }
                    ctx.<ResourceProviderContainer<?>>get(PANEL).removeSelf();
                });
    }

    // ---- the Hierarchy ----

    /** The objects directly under the prefab's top that draw the body, in order. */
    private static List<ESObject> placedBodies(TestContext ctx) {
        String ref = ctx.<IResourcePath>get(MESH).getPathWithType();
        List<ESObject> found = new ArrayList<>();
        for (ESObject child : EsUiTest.editor(ctx).prefabRoot().childObjects()) {
            MeshRendererComponent renderer = child.getComponent(MeshRendererComponent.class);
            if (renderer != null && ref.equals(renderer.meshName())) {
                found.add(child);
            }
        }
        return found;
    }

    // ---- the viewer ----

    @Nullable
    private static MeshViewerView viewer(TestContext ctx) {
        IResourcePath path = ctx.get(MESH) instanceof IResourcePath mesh ? mesh : null;
        return path == null ? null : MeshViewerView.opened(path);
    }

    private static Scene scene(TestContext ctx) {
        return viewer(ctx).viewport().sceneEditor.scene;
    }

    private static ViewportNavigation navigation(TestContext ctx) {
        return ViewportNavigation.of(viewer(ctx).viewport().sceneEditor);
    }

    @SuppressWarnings("unchecked")
    private static Selector<Boolean> projection(TestContext ctx) {
        for (var child : viewer(ctx).viewport().sceneEditor.topBar.getChildren()) {
            if (child instanceof Selector<?> selector) {
                return (Selector<Boolean>) selector;
            }
        }
        throw new IllegalStateException("no projection selector");
    }

    /** Pixels of the viewport in the wireframe's colour. */
    private static int wirePixels(TestContext ctx) {
        return EsUiTest.countPixels(scene(ctx), MeshViewerView.WIRE_COLOR, 24);
    }

    private static List<AssetRefConfigurator> rows(MeshViewerView viewer) {
        return EsUiTest.descendantsOfType(viewer, AssetRefConfigurator.class);
    }

    /** A point in the viewer's viewport, as fractions of its width and height. */
    private static Function<TestContext, float[]> corner(float u, float v) {
        return ctx -> {
            ElementBounds bounds = ElementBounds.of(scene(ctx));
            return new float[] {bounds.x() + bounds.width() * u, bounds.y() + bounds.height() * v};
        };
    }

    /** Clicks one of the triad's handles where it is drawn now; {@code view} null is its middle. */
    private static void clickHandle(ScenarioBuilder s, String label, @Nullable ViewportNavigation.View view) {
        EsUiTest.clickPoint(s, label, ctx -> {
            ViewAxes axes = EsUiTest.descendantsOfType(viewer(ctx).viewport().sceneEditor.scene, ViewAxes.class)
                    .getFirst();
            var middle = axes.middle();
            for (ViewAxes.Handle handle : axes.handles()) {
                if (handle.view() == view) {
                    return new float[] {middle.x + handle.x(), middle.y + handle.y()};
                }
            }
            throw new IllegalStateException("no handle for " + view);
        });
        s.settleMs(100);
    }

    // ---- the import entries ----

    @Nullable
    @SuppressWarnings("unchecked")
    private static <T> RegisteredFolders.Folder<T> registeredFolder(Resource<T> resource) {
        for (var providers :
                resource.getResourceInstance().getBuiltinProviders().values()) {
            for (IResourceProvider<T> provider : providers) {
                if (provider instanceof RegisteredFolders.Folder<?> folder) {
                    return (RegisteredFolders.Folder<T>) folder;
                }
            }
        }
        return null;
    }

    private static <T> void checkImportEntries(Resource<T> resource, List<String> wrong) {
        String name = Component.translatable("es.import_gltf").getString();
        IResourceProvider<T> library = EsUiTest.fileProvider(resource);
        if (library == null || entry(menuOf(resource.createResourceProviderContainer(library)), name) == null) {
            wrong.add(resource.getName() + ": none on its library folder");
        }
        for (var providers :
                resource.getResourceInstance().getBuiltinProviders().values()) {
            for (IResourceProvider<T> provider : providers) {
                if (provider instanceof BuiltinResourceProvider<?>
                        && entry(menuOf(resource.createResourceProviderContainer(provider)), name) != null) {
                    wrong.add(resource.getName() + ": one on " + provider.getName());
                }
            }
        }
    }

    /** What the panel's own menu adds, as a right-click puts it after the toolkit's entries. */
    private static <T> TreeBuilder.Menu menuOf(ResourceProviderContainer<T> container) {
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        if (container.getOnMenu() != null) {
            container.getOnMenu().accept(container, menu);
        }
        return menu;
    }

    @Nullable
    private static Runnable entry(TreeBuilder.Menu menu, String name) {
        for (var node : menu.build().getChildren()) {
            if (TreeBuilder.Menu.getName(node.getKey()).getString().equals(name)) {
                return node.getContent();
            }
        }
        return null;
    }

    private static int dialogs(ModularUI ui) {
        return EsUiTest.descendantsOfType(ui.ui.rootElement, Dialog.class).size();
    }
}
