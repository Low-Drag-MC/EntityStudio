package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.prefab.WorldUIProviders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIGeometry;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.util.Arrays;

/**
 * <b>A World UI shown on a mesh</b> — Unreal's widget render target on a material: the World UI
 * draws no surface of its own ({@code none}) and a mesh on the same object shows its picture through
 * the built-in {@code es_world_ui} material.
 *
 * <h2>⚠️ What it pins</h2>
 *
 * <ul>
 *   <li><b>The mesh shows the interface the right way up.</b> The picture is a framebuffer, upside
 *       down next to every texture a mesh samples; {@code renderTarget()} hands out a flipped copy.
 *       The interface here is red over green, so a copy that was not flipped puts the green on top.</li>
 *   <li>The control: the same mesh with no material shows none of it — which also says the World
 *       UI, on geometry {@code none}, drew nothing of its own.</li>
 * </ul>
 */
@LDLRegisterClient(name = "es_world_ui_mesh", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class WorldUIOnMeshScenario implements UIScenario {

    private static final String SCREEN = "es.world_ui_mesh.screen";
    private static final String MESH_PATH = "es.world_ui_mesh.mesh_path";
    private static final ResourceLocation RED_OVER_GREEN =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "uitest_red_over_green");
    private static final int RED = 0xFFC00000;
    private static final int GREEN = 0xFF00C000;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "ui").guiScale(2).scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);

        s.settleMs(600).step("put a screen in the document: a World UI with no surface, and a mesh that shows it", ctx -> {
                    WorldUIProviders.register(RED_OVER_GREEN, component -> redOverGreen());
                    var provider = EsUiTest.fileProvider(MeshResource.INSTANCE);
                    ctx.require("the library can take a mesh", provider != null);
                    IResourcePath mesh = provider.createSubPath("uitest_screen");
                    provider.addResource(mesh, screenMesh());
                    ctx.put(MESH_PATH, mesh);

                    ESObject root = EsUiTest.editor(ctx).prefabRoot();
                    ctx.require("the project has a root", root != null);
                    ESObject screen = new ESObject("Screen");
                    screen.transform().localPosition().set(0f, 1f, 0f);
                    WorldUIComponent ui = new WorldUIComponent();
                    ui.setTemplate(AssetRef.of(RED_OVER_GREEN.toString()));
                    ui.setDrawSize(64, 16);
                    ui.setGeometry(new WorldUIGeometry.None());
                    MeshRendererComponent renderer = new MeshRendererComponent();
                    renderer.setMesh(AssetRef.of(mesh.getPathWithType()));
                    renderer.setMaterials(new String[]{MaterialData.WORLD_UI});
                    screen.addComponent(ui);
                    screen.addComponent(renderer);
                    root.addChild(screen);
                    ctx.put(SCREEN, screen);
                })
                .settleMs(1500)
                .step("let it draw", ctx -> {})
                .screenshot("world_ui_mesh")
                // ⚠️ By where each colour's middle is, not by their boxes: the preview sees the quad at
                // an angle, so the edge between the halves slants and the two boxes overlap.
                .check("the mesh shows the interface, the right way up", ctx -> {
                    int[][] rows = EsUiTest.pixelRows(EsUiTest.editor(ctx).sceneView);
                    int[] red = bounds(rows, true);
                    int[] green = bounds(rows, false);
                    ctx.log("red " + Arrays.toString(red) + ", green " + Arrays.toString(green));
                    return red != null && green != null && red[1] + red[3] < green[1] + green[3];
                })
                .check("and renderTarget() answers with a texture", ctx -> {
                    ESObject screen = ctx.get(SCREEN);
                    WorldUIComponent ui = screen == null ? null : screen.getComponent(WorldUIComponent.class);
                    ResourceLocation target = ui == null ? null : ui.renderTarget();
                    ctx.log("render target: " + target);
                    return target != null;
                });

        // The control: the red has to have come through the material, not from anywhere else.
        s.step("take the material off the mesh", ctx -> {
                    ESObject screen = ctx.get(SCREEN);
                    MeshRendererComponent renderer = screen == null ? null : screen.getComponent(MeshRendererComponent.class);
                    ctx.require("the screen still has its mesh", renderer != null);
                    renderer.setMaterials(new String[]{""});
                })
                .settleMs(800)
                .step("let it draw", ctx -> {})
                .check("and the interface is gone with it", ctx -> {
                    int[] red = bounds(EsUiTest.pixelRows(EsUiTest.editor(ctx).sceneView), true);
                    ctx.log("red without the material: " + Arrays.toString(red));
                    return red == null;
                });

        s.teardown("take the screen back out", ctx -> {
            ESObject screen = ctx.get(SCREEN);
            if (screen != null) {
                screen.setParent(null, false);
            }
        });
        // ⚠️ A fixture that writes an asset and leaves it is a later run's input — the parallel
        // shards keep their library between runs.
        s.teardown("take the mesh out of the library", ctx -> {
            IResourcePath mesh = ctx.get(MESH_PATH);
            var provider = EsUiTest.fileProvider(MeshResource.INSTANCE);
            if (mesh != null && provider != null) {
                provider.removeResource(mesh);
            }
        });
        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
    }

    /** Red over green, half each: which one ends up on top says whether the picture is the right way up. */
    private static UI redOverGreen() {
        UIElement root = new UIElement();
        root.layout(layout -> {
            layout.widthPercent(100);
            layout.heightPercent(100);
            layout.flexDirection(FlexDirection.COLUMN);
        });
        root.addChildren(half(RED), half(GREEN));
        return UI.of(root);
    }

    private static UIElement half(int color) {
        UIElement half = new UIElement();
        half.layout(layout -> {
            layout.widthPercent(100);
            layout.heightPercent(50);
        });
        half.style(style -> style.backgroundTexture(new ColorRectTexture(color)));
        return half;
    }

    /**
     * A 2 × 1 block quad standing on its bottom edge, both sides, UVs the way every texture is
     * sampled: {@code v = 0} at the top.
     */
    private static Mesh screenMesh() {
        float[] positions = {
                -1f, 0f, 0f, 1f, 0f, 0f, 1f, 1f, 0f, -1f, 1f, 0f,
                -1f, 0f, 0f, 1f, 0f, 0f, 1f, 1f, 0f, -1f, 1f, 0f};
        float[] normals = {
                0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f,
                0f, 0f, -1f, 0f, 0f, -1f, 0f, 0f, -1f, 0f, 0f, -1f};
        float[] uv = {0f, 1f, 1f, 1f, 1f, 0f, 0f, 0f, 0f, 1f, 1f, 1f, 1f, 0f, 0f, 0f};
        int[] indices = {0, 1, 2, 0, 2, 3, 4, 6, 5, 4, 7, 6};
        SubMesh quad = new SubMesh(0, positions, normals, uv, null, null, null, indices);
        return new Mesh("uitest_screen", new String[0], new Matrix4f[0], new SubMesh[]{quad});
    }

    /** Where the strongly red (or green) pixels of the preview are, or null — by hue, so shading cannot hide them. */
    @Nullable
    private static int[] bounds(int[][] rows, boolean red) {
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, maxX = -1, maxY = -1;
        for (int y = 0; y < rows.length; y++) {
            for (int x = 0; x < rows[y].length; x++) {
                int abgr = rows[y][x];
                int r = abgr & 0xFF;
                int g = (abgr >> 8) & 0xFF;
                int b = (abgr >> 16) & 0xFF;
                // the mesh is shaded, so the halves come out near half their brightness
                boolean hit = red ? r > 60 && g < 30 && b < 30 : g > 60 && r < 30 && b < 30;
                if (hit) {
                    minX = Math.min(minX, x);
                    minY = Math.min(minY, y);
                    maxX = Math.max(maxX, x);
                    maxY = Math.max(maxY, y);
                }
            }
        }
        return maxX < 0 ? null : new int[]{minX, minY, maxX, maxY};
    }
}
