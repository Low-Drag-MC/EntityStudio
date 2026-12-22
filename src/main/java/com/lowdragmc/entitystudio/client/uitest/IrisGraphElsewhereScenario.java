package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.gui.editor.ESPrefabProject;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.GameType;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Shader graphs where a shader pack is on and does not draw</b> (doc 85): the doll an inventory shows, and the
 * editor's viewport. Our own programs draw them there, lit as without a pack, so a graph looks as the {@code es:}
 * shader it repeats.
 *
 * <pre>
 *   ./gradlew runClientIris -PesIris -PldTest=es_iris_graph_elsewhere verifyUiTest
 * </pre>
 */
@LDLRegisterClient(
        name = "es_iris_graph_elsewhere",
        group = "entitystudio_iris",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class IrisGraphElsewhereScenario implements UIScenario {

    private static final String MOUNT = "elsewhere";
    private static final String REFERENCES = "References";
    private static final String GRAPHS = "Graphs";

    /** Those of {@link IrisGraphSurfaceScenario#looks} our own es:lit shows whole: it has no metals and no normal map. */
    private static final List<String> SHOWN = List.of("Lit", "Glowing", "Unlit", "Glass");

    private static final String PREFAB = "es.iris_elsewhere.prefab";
    private static final String NONE = "es.iris_elsewhere.none";
    private static final String REFERENCE = "es.iris_elsewhere.reference";
    private static final String GRAPH = "es.iris_elsewhere.graph";

    /** What the spheres cover between them at the least, at the smallest window a run uses. */
    private static final int SEEN = 3000;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render", "iris", "shader_graph", "editor")
                .guiScale(2)
                .scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
        ShaderGraphScenario.takeBackWhatWasWritten(s);
        s.teardown("the screen closed, the graphs and the prefab gone", ctx -> {
            ctx.mc().setScreen(null);
            IrisGraphSurfaceScenario.uninstall();
            EsFixtures.deletePrefab(ctx, ctx.get(PREFAB));
        });
        s.teardownServer("take it off", sc -> PackScenes.command(sc, "es unmount @s " + MOUNT));
        PackScenes.requirePack(s);
        EsUiTest.clearSubjects(s);

        s.step("four spheres, and the same on graphs", ctx -> {
            IrisGraphSurfaceScenario.install();
            ctx.put(PREFAB, spheres(ctx));
        });
        s.setGameMode(GameType.CREATIVE)
                .server(
                        "worn",
                        sc -> PackScenes.command(
                                sc, "es mount @s " + MOUNT + " " + sc.<ResourceLocation>get(PREFAB) + " replace"))
                .timeoutMs(15_000)
                .waitUntil("the spheres reach this client", ctx -> worn(ctx) != null)
                .step("the doll of an inventory, large", ctx -> ctx.mc().setScreen(new Doll()));
        compare(s, "the doll", "10_doll", IrisGraphElsewhereScenario::worn, ctx -> EsUiTest.screenSnapshot());
        s.step("close it", ctx -> ctx.mc().setScreen(null));

        EsUiTest.openEditor(s);
        s.settleMs(800)
                .step("the prefab in the editor", ctx -> {
                    var file = PrefabLoader.fileFor(ctx.<ResourceLocation>get(PREFAB));
                    try {
                        EsUiTest.editor(ctx).loadProject(ESPrefabProject.TYPE.loadProjectFromFile(file), file);
                    } catch (Exception e) {
                        ctx.require("the prefab opened: " + e, false);
                    }
                })
                .timeoutMs(10_000)
                .waitUntil("its meshes are resolved", ctx -> {
                    ESObject root = EsUiTest.editor(ctx).prefabRoot();
                    ESObject graphs = root == null ? null : root.findByName(GRAPHS);
                    var renderer = graphs == null ? null : EsUiTest.findRenderer(graphs);
                    return renderer != null && renderer.mesh() != null;
                });
        compare(
                s,
                "the editor",
                "20_editor",
                ctx -> EsUiTest.editor(ctx).prefabRoot(),
                IrisGraphElsewhereScenario::viewport);
    }

    /** Without its left third, where the figures in the corner change on their own. */
    private static int[] viewport(TestContext ctx) {
        ElementBounds all = ElementBounds.of(EsUiTest.prefab(ctx).sceneView.sceneEditor.scene);
        return EsUiTest.pixelSnapshot(new ElementBounds(
                all.x() + all.width() / 3, all.y(), all.width() * 2 / 3, all.height(), all.center(), all.corners()));
    }

    private static void compare(
            ScenarioBuilder s,
            String where,
            String shot,
            Function<TestContext, ESObject> root,
            Function<TestContext, int[]> picture) {
        s.step("neither in " + where, ctx -> show(root.apply(ctx), false, false))
                .settleMs(600)
                .step("photograph it", ctx -> ctx.put(NONE, picture.apply(ctx)))
                .step("the references in " + where, ctx -> show(root.apply(ctx), true, false))
                .settleMs(600)
                .step("photograph them", ctx -> ctx.put(REFERENCE, picture.apply(ctx)))
                .screenshot(shot + "_references")
                .step("the graphs in " + where, ctx -> show(root.apply(ctx), false, true))
                .settleMs(600)
                .step("photograph them", ctx -> ctx.put(GRAPH, picture.apply(ctx)))
                .screenshot(shot + "_graphs")
                .check("the graphs look as what they repeat in " + where, ctx -> {
                    int[] reference = ctx.get(REFERENCE);
                    int covered = PackScenes.count(PackScenes.mask(reference, ctx.get(NONE)));
                    int changed = PackScenes.count(PackScenes.mask(ctx.<int[]>get(GRAPH), reference));
                    ctx.log("the spheres cover " + covered + " px, " + changed + " px differ");
                    return covered > SEEN && changed <= covered / 50;
                });
    }

    private static void show(ESObject root, boolean references, boolean graphs) {
        root.findByName(REFERENCES).setVisible(references);
        root.findByName(GRAPHS).setVisible(graphs);
    }

    @Nullable
    private static ESObject worn(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        ESEntityRuntime runtime = player == null ? null : ESEntityRuntime.of(player);
        PrefabInstance instance = runtime == null ? null : runtime.instance(MOUNT);
        return instance == null ? null : instance.root();
    }

    /** Before the chest of whoever wears it. */
    private static ResourceLocation spheres(TestContext ctx) {
        String sphere = IrisGraphSurfaceScenario.mesh(
                ctx, "PackElsewhereSphere", IrisPbrScenario.uvSphere("PackElsewhereSphere", 0.25f, 32, 20));
        ESObject root = new ESObject("PackElsewhere");
        ESObject references = new ESObject(REFERENCES);
        ESObject graphs = new ESObject(GRAPHS);
        root.addChild(references);
        root.addChild(graphs);
        Map<String, IrisGraphSurfaceScenario.Look> looks = IrisGraphSurfaceScenario.looks();
        for (int i = 0; i < SHOWN.size(); i++) {
            String name = SHOWN.get(i);
            sphere(
                    ctx,
                    references,
                    name + "Reference",
                    i,
                    sphere,
                    looks.get(name).reference());
            sphere(ctx, graphs, name, i, sphere, looks.get(name).graph());
        }
        return EsFixtures.writePrefab("PackElsewhere", root);
    }

    private static void sphere(
            TestContext ctx, ESObject parent, String name, int at, String mesh, MaterialData material) {
        ESObject child = new ESObject(name);
        // a tree faces -z
        child.transform().localPosition((at % 2 - 0.5f) * 0.6f, 1.4f - at / 2 * 0.6f, -0.6f);
        MeshRendererComponent renderer = child.addComponent(new MeshRendererComponent());
        renderer.setMeshName(mesh);
        renderer.setMaterials(new String[] {IrisGraphSurfaceScenario.material(ctx, "PackElsewhere" + name, material)});
        parent.addChild(child);
    }

    /** The player as an inventory draws them, across the whole screen, looking straight out of it. */
    private static final class Doll extends Screen {

        private Doll() {
            super(Component.empty());
        }

        @Override
        public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            super.render(graphics, mouseX, mouseY, partialTick);
            InventoryScreen.renderEntityInInventoryFollowsMouse(
                    graphics, 0, 0, width, height, height / 3, 0f, width / 2f, height / 2f, minecraft.player);
        }

        @Override
        public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            graphics.fill(0, 0, width, height, 0xFF404040);
        }

        @Override
        public boolean isPauseScreen() {
            return false;
        }
    }
}
