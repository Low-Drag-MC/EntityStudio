package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.ESClientConfig;
import com.lowdragmc.entitystudio.client.prefab.MeshDrawing;
import com.lowdragmc.entitystudio.client.render.RenderPath;
import com.lowdragmc.entitystudio.client.render.RenderPaths;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.example.CharacterExample;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.runtime.StudioProfiler;
import com.lowdragmc.entitystudio.runtime.material.AtlasSpriteSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * <b>A scene of many different meshes</b>, the other half of what {@link BenchScenario} measures: there, a crowd of
 * one model, which instancing turns into a draw; here, a level made of props that are each their own mesh, which no
 * amount of instancing merges. An imported environment is this shape — the one that prompted it had 1731 meshes, each
 * used once, in 2686 sections over 29 materials, and only 55 thousand triangles.
 *
 * <p>So the cost here is per draw, not per vertex, and the numbers to read are the frame rate, the time spent
 * submitting and the draw calls, in the editor's viewport and in the level.
 *
 * <p>Built in code rather than imported, so every run measures the same scene: a fixed seed lays out the same boxes
 * with the same materials, which are block sprites so that a material change is a texture change, as it is in a real
 * scene. A tool, not a check, in the tools group with the other bench: {@code -PldTest=es_bench_scene}.
 */
@LDLRegisterClient(
        name = "es_bench_scene",
        group = "entitystudio_tools",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class SceneBenchScenario implements UIScenario {

    /** Objects in the scene; every other one has a second section, in a material drawn at random as the first is. */
    private static final int OBJECTS = 1800;

    private static final float SPACING = 1.5f;
    /** What every asset written is named from, so the teardown takes back exactly these. */
    private static final String NAME = "BenchScene";

    private static final String[] SPRITES = {
        "stone",
        "granite",
        "diorite",
        "andesite",
        "cobblestone",
        "oak_planks",
        "spruce_planks",
        "birch_planks",
        "jungle_planks",
        "acacia_planks",
        "dark_oak_planks",
        "mangrove_planks",
        "cherry_planks",
        "bricks",
        "mossy_cobblestone",
        "sandstone",
        "red_sandstone",
        "terracotta",
        "white_wool",
        "black_wool",
        "oak_log",
        "spruce_log",
        "birch_log",
        "gold_block",
        "iron_block",
        "diamond_block",
        "emerald_block",
        "lapis_block",
        "obsidian",
        "prismarine"
    };

    private static final String PREFAB = "es.bench_scene_prefab";
    private static final String HOME = "es.bench_scene_home";
    private static final String DAY_TIME = "es.bench_scene_day_time";
    private static final String FPS_LIMIT = "es.bench_scene_fps_limit";
    private static final String VSYNC = "es.bench_scene_vsync";
    private static final String LAST_SAMPLE = "es.bench_scene_last_sample";
    private static final String CACHES_WERE = "es.bench_scene_caches_were";
    private static final String GAME_MODE = "es.bench_scene_game_mode";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "bench", "perf", "tool")
                .guiScale(2)
                .scenarioTimeoutMs(900_000)
                // writing two thousand assets is one step
                .defaultTimeoutMs(120_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.settleMs(1200).step("author the scene", ctx -> ctx.put(PREFAB, author(ctx)));

        // the cap off first, or this measures the cap (BenchScenario says how that went)
        s.step("take the frame cap off", ctx -> {
            var options = ctx.mc().options;
            ctx.put(FPS_LIMIT, options.framerateLimit().get());
            ctx.put(VSYNC, options.enableVsync().get());
            ctx.put(CACHES_WERE, new boolean[] {ESClientConfig.materialCache(), ESClientConfig.staticBoundsCache()});
            options.framerateLimit().set(260);
            options.enableVsync().set(false);
        });

        s.step("open the scene in the editor", ctx -> ESEditor.current().openPrefab(ctx.get(PREFAB)));
        s.settleMs(6000).step("let the editor load it", ctx -> {});
        for (int pass = 1; pass <= 2; pass++) {
            measure(s, "editor", pass);
        }
        withCachesOff(s, "editor");
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));

        s.server(
                "remember the game mode",
                sc -> sc.put(GAME_MODE, sc.player().gameMode.getGameModeForPlayer()));
        s.setGameMode(GameType.SPECTATOR).server("stand at the mark, facing +z", sc -> {
            var player = sc.player();
            sc.put(HOME, player.position());
            player.connection.teleport(player.getX(), player.getY() + 5, player.getZ(), 0f, 0f);
        });
        // one entity, four blocks ahead (DevCommands.bench), carrying the whole scene
        s.server("spawn the scene", sc -> sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es bench " + sc.get(PREFAB) + " \"\" 1"));
        // straight down onto it, high enough for the whole square to be in view
        s.server("look down on the whole scene", sc -> {
            Vec3 home = sc.get(HOME);
            sc.player().connection.teleport(home.x, home.y + 60, home.z + 4, 0f, 90f);
        });
        s.settleMs(6000).step("let the level load it", ctx -> {});
        for (int pass = 1; pass <= 2; pass++) {
            measure(s, "level", pass);
        }
        withCachesOff(s, "level");
        // standing in it at noon, looking across: half of it behind the camera, as walking through a level is. From
        // above, all of it is in view and casts into view, and a pack's shadow pass has nothing to leave out
        // (doc 79 §6.8)
        s.server("stand in the middle of it at noon, looking across", sc -> {
            Vec3 home = sc.get(HOME);
            sc.put(DAY_TIME, sc.level().getDayTime());
            sc.server()
                    .getCommands()
                    .performPrefixedCommand(
                            sc.player()
                                    .createCommandSourceStack()
                                    .withPermission(4)
                                    .withSuppressedOutput(),
                            "time set 6000");
            sc.player().connection.teleport(home.x, home.y + 5.4, home.z + 4, 0f, 10f);
        });
        s.settleMs(3000).step("let the view settle", ctx -> {});
        for (int pass = 1; pass <= 2; pass++) {
            measure(s, "standing", pass);
        }
        withCachesOff(s, "standing");

        s.check("the bench produced measurements", ctx -> {
            StudioProfiler.Sample sample = ctx.get(LAST_SAMPLE);
            return sample != null && sample.frames() > 0;
        });

        s.teardownServer("clear the scene", sc -> sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(), "es clear"));
        s.teardownServer("give the day its time back", sc -> {
            Long time = sc.get(DAY_TIME);
            if (time != null) {
                sc.level().setDayTime(time);
            }
        });
        s.teardownServer("put the player back", sc -> {
            Vec3 home = sc.get(HOME);
            if (home != null) {
                sc.player().connection.teleport(home.x, home.y, home.z, 0f, 0f);
            }
            GameType mode = sc.get(GAME_MODE);
            sc.player().setGameMode(mode == null ? GameType.CREATIVE : mode);
        });
        s.teardown("both render caches as they were", ctx -> {
            boolean[] were = ctx.get(CACHES_WERE);
            ESClientConfig.setMaterialCache(were == null || were[0]);
            ESClientConfig.setStaticBoundsCache(were == null || were[1]);
        });
        s.teardown("put the frame cap back", ctx -> {
            Integer limit = ctx.get(FPS_LIMIT);
            Boolean vsync = ctx.get(VSYNC);
            if (limit != null) {
                ctx.mc().options.framerateLimit().set(limit);
            }
            if (vsync != null) {
                ctx.mc().options.enableVsync().set(vsync);
            }
        });
        // two thousand assets left in the library would be every later scenario's to browse
        s.teardown("take the scene back out of the library", ctx -> {
            EsFixtures.deletePrefab(ctx, ctx.get(PREFAB));
            removeAssets(ctx, MeshResource.INSTANCE);
            removeAssets(ctx, MaterialResource.INSTANCE);
        });
    }

    /** One window more with the passes and the boxes worked out every frame, as without their caches (doc 79 §6.9). */
    private static void withCachesOff(ScenarioBuilder s, String where) {
        s.step("the material and bounds caches off", ctx -> {
            ESClientConfig.setMaterialCache(false);
            ESClientConfig.setStaticBoundsCache(false);
        });
        measure(s, where + ", caches off", 1);
        s.step("and back as they were", ctx -> {
            boolean[] were = ctx.get(CACHES_WERE);
            ESClientConfig.setMaterialCache(were[0]);
            ESClientConfig.setStaticBoundsCache(were[1]);
        });
    }

    /** One window: the frame rate, what submitting cost, and how many calls it took. */
    private static void measure(ScenarioBuilder s, String where, int pass) {
        String label = where + " #" + pass;
        // settleMs waits after the step it is chained to, so the window is the wait after starting
        s.settleMs(4000).step("start the profiler (" + label + ")", ctx -> StudioProfiler.start());
        s.step("read the window (" + label + ")", ctx -> {
            StudioProfiler.Sample sample = ctx.put(LAST_SAMPLE, StudioProfiler.sampleAndReset());
            StudioProfiler.stop();
            ctx.log(String.format(
                    "%s -> fps=%.1f frames=%d submit=%.3fms draws=%.1f | last frame: calls=%d rigid sections=%d"
                            + " renderers drawn from what was kept=%d",
                    label,
                    sample.fps(),
                    sample.frames(),
                    sample.submitMsPerFrame(),
                    sample.drawCallsPerFrame(),
                    RenderPaths.drawCallsLastFrame(),
                    RenderPaths.lastFrame(RenderPath.RIGID),
                    MeshDrawing.keptDrawnLastFrame()));
            ctx.attach("sample:" + label, String.valueOf(sample));
        });
    }

    private static ResourceLocation author(TestContext ctx) {
        String[] materials = new String[SPRITES.length];
        for (int m = 0; m < SPRITES.length; m++) {
            var sprite = new AtlasSpriteSource(
                    TextureAtlas.LOCATION_BLOCKS, ResourceLocation.withDefaultNamespace("block/" + SPRITES[m]));
            materials[m] = CharacterExample.writeAsset(
                    MaterialResource.INSTANCE,
                    NAME + "Material" + m,
                    MaterialData.defaultMaterial(NAME + "Material" + m)
                            .withParam(BuiltinShaders.BASE_COLOR, MaterialValue.texture(TextureBinding.of(sprite))));
        }
        // a fixed seed: the same scene every run, or two runs would compare two scenes
        Random random = new Random(1);
        ESObject root = new ESObject(NAME);
        int side = (int) Math.ceil(Math.sqrt(OBJECTS));
        int sections = 0;
        int vertices = 0;
        for (int i = 0; i < OBJECTS; i++) {
            boolean twoParts = i % 2 == 1;
            float w = 0.3f + random.nextFloat() * 0.9f;
            float h = 0.3f + random.nextFloat() * 1.5f;
            float d = 0.3f + random.nextFloat() * 0.9f;
            SubMesh body = box(0, w, h, d, 0f);
            SubMesh[] parts =
                    twoParts ? new SubMesh[] {body, box(1, w * 0.6f, 0.3f, d * 0.6f, h)} : new SubMesh[] {body};
            Mesh mesh = new Mesh(NAME + "Mesh" + i, new String[0], new Matrix4f[0], parts);
            for (SubMesh part : parts) {
                sections++;
                vertices += part.vertexCount();
            }
            ESObject part = new ESObject("Part" + i);
            part.transform().localPosition((i % side - side / 2f) * SPACING, 0f, (i / side - side / 2f) * SPACING);
            var renderer = part.addComponent(new MeshRendererComponent());
            renderer.setMeshName(CharacterExample.writeAsset(MeshResource.INSTANCE, NAME + "Mesh" + i, mesh));
            renderer.setMaterials(new String[] {
                materials[random.nextInt(materials.length)], materials[random.nextInt(materials.length)]
            });
            root.addChild(part);
        }
        ctx.log("scene: " + OBJECTS + " meshes, each used once, " + sections + " sections, " + vertices + " vertices, "
                + materials.length + " materials");
        return EsFixtures.writePrefab(NAME, root);
    }

    /** A box standing on {@code lift}, its own four vertices a face. */
    private static SubMesh box(int slot, float w, float h, float d, float lift) {
        float[][] normalsOf = {{0, 0, 1}, {0, 0, -1}, {1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}};
        float[] positions = new float[6 * 4 * 3];
        float[] normals = new float[6 * 4 * 3];
        float[] uv0 = new float[6 * 4 * 2];
        int[] indices = new int[6 * 6];
        for (int f = 0; f < 6; f++) {
            float[] n = normalsOf[f];
            float[] u = Math.abs(n[1]) > 0.5f ? new float[] {1, 0, 0} : new float[] {0, 1, 0};
            float[] v = {n[1] * u[2] - n[2] * u[1], n[2] * u[0] - n[0] * u[2], n[0] * u[1] - n[1] * u[0]};
            for (int corner = 0; corner < 4; corner++) {
                float su = (corner == 1 || corner == 2) ? 0.5f : -0.5f;
                float sv = (corner >= 2) ? 0.5f : -0.5f;
                int p = (f * 4 + corner) * 3;
                positions[p] = (n[0] * 0.5f + u[0] * su + v[0] * sv) * w;
                positions[p + 1] = (n[1] * 0.5f + u[1] * su + v[1] * sv + 0.5f) * h + lift;
                positions[p + 2] = (n[2] * 0.5f + u[2] * su + v[2] * sv) * d;
                normals[p] = n[0];
                normals[p + 1] = n[1];
                normals[p + 2] = n[2];
                int t = (f * 4 + corner) * 2;
                uv0[t] = su + 0.5f;
                uv0[t + 1] = sv + 0.5f;
            }
            int base = f * 4;
            int i = f * 6;
            indices[i] = base;
            indices[i + 1] = base + 1;
            indices[i + 2] = base + 2;
            indices[i + 3] = base + 2;
            indices[i + 4] = base + 3;
            indices[i + 5] = base;
        }
        return new SubMesh(slot, positions, normals, uv0, null, null, null, indices);
    }

    private static void removeAssets(TestContext ctx, Resource<?> resource) {
        var provider = EsUiTest.fileProvider(resource);
        if (provider == null) {
            return;
        }
        List<IResourcePath> doomed = new ArrayList<>();
        for (var entry : provider) {
            if (provider.getResourceName(entry.getKey()).startsWith(NAME)) {
                doomed.add(entry.getKey());
            }
        }
        ctx.log("removing " + doomed.size() + " " + resource.getName() + " assets");
        doomed.forEach(provider::removeResource);
    }
}
