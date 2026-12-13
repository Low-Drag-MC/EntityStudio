package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.gui.editor.example.CharacterExample;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.runtime.StudioProfiler;
import com.lowdragmc.entitystudio.runtime.material.AtlasSpriteSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.Random;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * <b>What ordering what blends costs</b> (doc 77 §8.15.2): {@link SceneBenchScenario}'s level with every fourth prop
 * see-through and two-sided, and a crowd of one see-through box over it, which is one group whose instances are put in
 * order. Measured with the eye still and with it moving, which changes every distance every frame. A tool, run against
 * a build without the ordering to compare: {@code -PldTest=es_bench_see_through}.
 */
@LDLRegisterClient(
        name = "es_bench_see_through",
        group = "entitystudio_tools",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class SeeThroughBenchScenario implements UIScenario {

    private static final int OBJECTS = 1800;
    private static final int CROWD = 400;
    private static final float SPACING = 1.5f;
    /** What every asset written is named from, so the teardown takes back exactly these. */
    private static final String NAME = "BenchSeeThrough";

    private static final String SCENE = "es.bench_see_through_scene";
    private static final String CROWD_PREFAB = "es.bench_see_through_crowd";
    private static final String HOME = "es.bench_see_through_home";
    private static final String DAY_TIME = "es.bench_see_through_day_time";
    private static final String FPS_LIMIT = "es.bench_see_through_fps_limit";
    private static final String VSYNC = "es.bench_see_through_vsync";
    private static final String GAME_MODE = "es.bench_see_through_game_mode";

    /** The centre of the circle the eye goes round while moving, or null while it stands. */
    @Nullable
    private static Vec3 circling;

    private static int circlingTicks;
    private static boolean listening;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "bench", "perf", "tool")
                .guiScale(2)
                .scenarioTimeoutMs(900_000)
                .defaultTimeoutMs(120_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        if (!listening) {
            listening = true;
            NeoForge.EVENT_BUS.addListener(SeeThroughBenchScenario::circle);
        }
        EsUiTest.openEditorWithProject(s);
        s.settleMs(1200).step("author the scene and the crowd", ctx -> {
            ctx.put(SCENE, author(ctx));
            ctx.put(CROWD_PREFAB, authorCrowd());
        });
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));
        s.step("take the frame cap off", ctx -> {
            var options = ctx.mc().options;
            ctx.put(FPS_LIMIT, options.framerateLimit().get());
            ctx.put(VSYNC, options.enableVsync().get());
            options.framerateLimit().set(260);
            options.enableVsync().set(false);
        });

        s.server(
                "remember the game mode",
                sc -> sc.put(GAME_MODE, sc.player().gameMode.getGameModeForPlayer()));
        s.setGameMode(GameType.SPECTATOR).server("stand at the mark, facing +z", sc -> {
            var player = sc.player();
            sc.put(HOME, player.position());
            sc.put(DAY_TIME, sc.level().getDayTime());
            player.connection.teleport(player.getX(), player.getY() + 5, player.getZ(), 0f, 0f);
            command(sc, "time set 6000");
        });
        s.server("spawn the scene", sc -> command(sc, "es bench " + sc.get(SCENE) + " \"\" 1"));
        s.server("spawn the crowd over it", sc -> {
            Vec3 home = sc.get(HOME);
            sc.player().connection.teleport(home.x, home.y + 8, home.z - 10, 0f, 0f);
            command(sc, "es bench " + sc.get(CROWD_PREFAB) + " \"\" " + CROWD);
        });

        s.server("look down on all of it", sc -> {
            Vec3 home = sc.get(HOME);
            sc.player().connection.teleport(home.x, home.y + 60, home.z + 4, 0f, 90f);
        });
        s.settleMs(6000).step("let the level load it", ctx -> {});
        measureTwice(s, "above, still");
        s.step("circle over it", ctx -> circleAround(ctx, 60));
        s.settleMs(1000).step("let the circling start", ctx -> {});
        measureTwice(s, "above, moving");
        s.step("stop circling", ctx -> circling = null);

        s.server("stand in the middle of it, looking across", sc -> {
            Vec3 home = sc.get(HOME);
            sc.player().connection.teleport(home.x, home.y + 5.4, home.z + 4, 0f, 10f);
        });
        s.settleMs(3000).step("let the view settle", ctx -> {});
        measureTwice(s, "standing, still");
        s.step("circle through it", ctx -> circleAround(ctx, 5.4));
        s.settleMs(1000).step("let the circling start", ctx -> {});
        measureTwice(s, "standing, moving");
        s.step("stop circling", ctx -> circling = null);

        s.check("the bench produced measurements", ctx -> {
            StudioProfiler.Sample sample = ctx.get(SceneBenchScenario.LAST_SAMPLE);
            return sample != null && sample.frames() > 0;
        });

        s.teardown("stop circling", ctx -> circling = null);
        s.teardownServer("clear the scene", sc -> command(sc, "es clear"));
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
        s.teardown("take the scene back out of the library", ctx -> {
            EsFixtures.deletePrefab(ctx, ctx.get(SCENE));
            EsFixtures.deletePrefab(ctx, ctx.get(CROWD_PREFAB));
            SceneBenchScenario.removeAssets(ctx, MeshResource.INSTANCE, NAME);
            SceneBenchScenario.removeAssets(ctx, MaterialResource.INSTANCE, NAME);
        });
    }

    private static void measureTwice(ScenarioBuilder s, String where) {
        for (int pass = 1; pass <= 2; pass++) {
            SceneBenchScenario.measure(s, where, pass);
        }
    }

    private static void command(ServerContext sc, String command) {
        sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(), command);
    }

    /** Sets the eye going round the scene's middle at {@code height} over the mark, at about a running pace. */
    private static void circleAround(TestContext ctx, double height) {
        Vec3 home = ctx.get(HOME);
        circlingTicks = 0;
        circling = new Vec3(home.x, home.y + height, home.z + 4);
    }

    private static void circle(ClientTickEvent.Post event) {
        Vec3 centre = circling;
        var player = Minecraft.getInstance().player;
        if (centre == null || player == null) {
            return;
        }
        double angle = circlingTicks++ * 0.03;
        player.setPos(centre.x + 10 * Math.cos(angle), centre.y, centre.z + 10 * Math.sin(angle));
    }

    private static ResourceLocation author(TestContext ctx) {
        String[] solid = new String[SceneBenchScenario.SPRITES.length];
        String[] seeThrough = new String[solid.length];
        for (int m = 0; m < solid.length; m++) {
            MaterialData material = block(NAME + "Material" + m, SceneBenchScenario.SPRITES[m]);
            solid[m] = CharacterExample.writeAsset(MaterialResource.INSTANCE, material.name(), material);
            MaterialData glass = seeThrough(block(NAME + "Glass" + m, SceneBenchScenario.SPRITES[m]));
            seeThrough[m] = CharacterExample.writeAsset(MaterialResource.INSTANCE, glass.name(), glass);
        }
        // a fixed seed: the same scene every run, or two runs would compare two scenes
        Random random = new Random(1);
        ESObject root = new ESObject(NAME);
        int side = (int) Math.ceil(Math.sqrt(OBJECTS));
        for (int i = 0; i < OBJECTS; i++) {
            float w = 0.3f + random.nextFloat() * 0.9f;
            float h = 0.3f + random.nextFloat() * 1.5f;
            float d = 0.3f + random.nextFloat() * 0.9f;
            SubMesh body = SceneBenchScenario.box(0, w, h, d, 0f);
            SubMesh[] parts = i % 2 == 1
                    ? new SubMesh[] {body, SceneBenchScenario.box(1, w * 0.6f, 0.3f, d * 0.6f, h)}
                    : new SubMesh[] {body};
            Mesh mesh = new Mesh(NAME + "Mesh" + i, new String[0], new Matrix4f[0], parts);
            ESObject part = new ESObject("Part" + i);
            part.transform().localPosition((i % side - side / 2f) * SPACING, 0f, (i / side - side / 2f) * SPACING);
            var renderer = part.addComponent(new MeshRendererComponent());
            renderer.setMeshName(CharacterExample.writeAsset(MeshResource.INSTANCE, NAME + "Mesh" + i, mesh));
            String[] from = i % 4 == 0 ? seeThrough : solid;
            renderer.setMaterials(new String[] {from[random.nextInt(from.length)], from[random.nextInt(from.length)]});
            root.addChild(part);
        }
        ctx.log("scene: " + OBJECTS + " meshes, every fourth see-through; crowd: " + CROWD + " see-through boxes");
        return EsFixtures.writePrefab(NAME, root);
    }

    private static ResourceLocation authorCrowd() {
        Mesh mesh = new Mesh(NAME + "CrowdBox", new String[0], new Matrix4f[0], new SubMesh[] {
            SceneBenchScenario.box(0, 1f, 1f, 1f, 0f)
        });
        MaterialData glass = seeThrough(block(NAME + "CrowdGlass", "light_blue_stained_glass"));
        ESObject root = new ESObject(NAME + "Crowd");
        var renderer = root.addComponent(new MeshRendererComponent());
        renderer.setMeshName(CharacterExample.writeAsset(MeshResource.INSTANCE, mesh.name(), mesh));
        renderer.setMaterials(
                new String[] {CharacterExample.writeAsset(MaterialResource.INSTANCE, glass.name(), glass)});
        return EsFixtures.writePrefab(NAME + "Crowd", root);
    }

    private static MaterialData block(String name, String sprite) {
        var source = new AtlasSpriteSource(
                TextureAtlas.LOCATION_BLOCKS, ResourceLocation.withDefaultNamespace("block/" + sprite));
        return MaterialData.defaultMaterial(name)
                .withParam(BuiltinShaders.BASE_COLOR, MaterialValue.texture(TextureBinding.of(source)));
    }

    private static MaterialData seeThrough(MaterialData material) {
        return material.withBlend(BlendMode.TRANSLUCENT)
                .withTwoSided(true)
                .withCutoff(0f)
                .withParam(BuiltinShaders.TINT, MaterialValue.color(1f, 1f, 1f, 0.5f));
    }
}
