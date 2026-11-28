package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.render.RenderPath;
import com.lowdragmc.entitystudio.client.render.RenderPaths;
import com.lowdragmc.entitystudio.client.render.iris.IrisBatch;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.runtime.StudioProfiler;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Fox;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * <b>A crowd of our characters against a crowd of vanilla's, under whatever this client runs</b>: no pack, or a shader
 * pack (doc 37 §8). The same grid in the same window, once of fox prefabs walking a blueprint and once of vanilla
 * foxes, so what a subject of ours costs is read against what the game's own costs on the same machine, the same pack
 * and the same minute.
 *
 * <p>A tool, as {@code es_bench} is: it logs numbers and asserts only that it measured. Run it on the Iris client once
 * per configuration (pack off, then each pack in {@code iris.properties}) and compare the logs.
 */
@LDLRegisterClient(
        name = "es_iris_bench",
        group = "entitystudio_tools",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class IrisBenchScenario implements UIScenario {

    private static final int[] TIERS = {100, 300};

    private static final String CAMERA_HOME = "es.iris_bench_camera_home";
    private static final String FPS_LIMIT = "es.iris_bench_fps_limit";
    private static final String VSYNC = "es.iris_bench_vsync";
    private static final String MEASURED = "es.iris_bench_measured";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "bench", "perf", "tool", "iris")
                .guiScale(2)
                .scenarioTimeoutMs(900_000)
                .defaultTimeoutMs(30_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.step(
                "say what this client draws with",
                ctx -> ctx.log("pack = '" + IrisCompat.packName() + "', in use = " + IrisCompat.isUsingShaderPack()));
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(1200)
                .step(
                        "author the locomotion blueprint",
                        ctx -> ctx.put(EsFixtures.LOCOMOTION_ABP, EsFixtures.createWalkRunBlueprint()))
                .settleMs(1200)
                .step(
                        "author the subject prefab",
                        ctx -> ctx.put(EsFixtures.SUBJECT_PREFAB, EsFixtures.createSubjectPrefab()))
                .step("close the editor", ctx -> ctx.mc().setScreen(null));

        // as es_bench, and for its reason: with the cap on, both crowds report the cap
        s.step("take the frame cap off", ctx -> {
            var options = ctx.mc().options;
            ctx.put(FPS_LIMIT, options.framerateLimit().get());
            ctx.put(VSYNC, options.enableVsync().get());
            options.framerateLimit().set(260);
            options.enableVsync().set(false);
        });
        s.setGameMode(GameType.SPECTATOR).server("lift the camera off the ground", sc -> {
            var player = sc.player();
            sc.put(CAMERA_HOME, player.position());
            player.connection.teleport(player.getX(), player.getY() + 30, player.getZ(), 0f, 0f);
        });
        clear(s);
        s.settleMs(4000).step("let the empty scene settle", ctx -> {});
        measure(s, "empty", 0);

        for (int count : TIERS) {
            s.group("N = " + count, g -> {
                clear(g);
                g.server(
                        "spawn " + count + " of ours",
                        sc -> command(
                                sc.server(),
                                sc.player(),
                                "es bench " + sc.get(EsFixtures.SUBJECT_PREFAB) + " \""
                                        + sc.<String>get(EsFixtures.LOCOMOTION_ABP) + "\" " + count));
                // trees are built on the entity tick: at a few hundred the spawn is still resolving seconds later
                g.settleMs(6000).step("warm up", ctx -> {});
                measure(g, "ours", count);
                clear(g);
                g.server("spawn " + count + " of vanilla's, in the same grid", sc -> {
                    var player = sc.player();
                    Vec3 at = player.position();
                    Vec3 facing = Vec3.directionFromRotation(0f, player.getYRot());
                    int side = (int) Math.ceil(Math.sqrt(count));
                    for (int i = 0; i < count; i++) {
                        Fox fox = EntityType.FOX.create(sc.level());
                        if (fox == null) {
                            continue;
                        }
                        // the layout `es bench` uses, held still as its subjects are
                        double x = (i % side - side / 2.0) * 1.5;
                        double z = (i / side) * 1.5 + 4.0;
                        fox.moveTo(
                                at.x + facing.x * z - facing.z * x,
                                at.y,
                                at.z + facing.z * z + facing.x * x,
                                player.getYRot(),
                                0f);
                        fox.setNoAi(true);
                        fox.setNoGravity(true);
                        fox.setPersistenceRequired();
                        sc.level().addFreshEntity(fox);
                    }
                });
                g.settleMs(4000).step("warm up", ctx -> {});
                measure(g, "vanilla", count);
            });
        }
        clear(s);

        s.check("it measured", ctx -> ctx.get(MEASURED) != null);
        s.teardownServer("clear the bench", sc -> {
                    command(sc.server(), sc.player(), "es clear");
                    command(sc.server(), sc.player(), "kill @e[type=fox]");
                })
                .teardownServer("put the player back", sc -> {
                    sc.player().setGameMode(GameType.CREATIVE);
                    Vec3 home = sc.get(CAMERA_HOME);
                    if (home != null) {
                        sc.player().connection.teleport(home.x, home.y, home.z, 0f, 0f);
                    }
                })
                .teardown("put the frame cap back", ctx -> {
                    Integer limit = ctx.get(FPS_LIMIT);
                    Boolean vsync = ctx.get(VSYNC);
                    if (limit != null) {
                        ctx.mc().options.framerateLimit().set(limit);
                    }
                    if (vsync != null) {
                        ctx.mc().options.enableVsync().set(vsync);
                    }
                });
    }

    private static void clear(ScenarioBuilder s) {
        s.server("clear the crowd", sc -> {
            command(sc.server(), sc.player(), "es clear");
            command(sc.server(), sc.player(), "kill @e[type=fox]");
        });
    }

    /**
     * Two windows of three seconds, both logged: the first after a change of crowd is the one a hitch lands in, and
     * two that disagree say so.
     */
    private static void measure(ScenarioBuilder s, String what, int count) {
        for (int window = 1; window <= 2; window++) {
            int n = window;
            s.settleMs(1000).step("start the profiler (" + what + " #" + n + ")", ctx -> StudioProfiler.start());
            s.settleMs(3000).step("read the window (" + what + " #" + n + ")", ctx -> {
                StudioProfiler.Sample sample = StudioProfiler.sampleAndReset();
                StudioProfiler.stop();
                ctx.put(MEASURED, sample);
                log(ctx, what, count, n, sample);
            });
        }
    }

    private static void log(TestContext ctx, String what, int count, int window, StudioProfiler.Sample sample) {
        double frameMs = sample.fps() <= 0 ? 0 : 1000.0 / sample.fps();
        ctx.log(String.format(
                "[%s] N=%d %s #%d: %.1f fps (%.2f ms a frame), ours %.3f ms (pass %.3f, skin %.3f, submit %.3f),"
                        + " draws %.1f | last frame: GL draws=%d, pack=%d rigid=%d deformed=%d vsh=%d cpu=%d,"
                        + " batch pool %d subjects %d KB",
                IrisCompat.isUsingShaderPack() ? IrisCompat.packName() : "no pack",
                count,
                what,
                window,
                sample.fps(),
                frameMs,
                sample.totalMsPerFrame(),
                sample.passMsPerFrame(),
                sample.skinMsPerFrame(),
                sample.submitMsPerFrame(),
                sample.drawCallsPerFrame(),
                RenderPaths.drawCallsLastFrame(),
                RenderPaths.lastFrame(RenderPath.SHADER_PACK),
                RenderPaths.lastFrame(RenderPath.RIGID),
                RenderPaths.lastFrame(RenderPath.COMPUTE_DEFORMED),
                RenderPaths.lastFrame(RenderPath.VERTEX_SKINNED),
                RenderPaths.lastFrame(RenderPath.CPU),
                IrisBatch.residentSubjects(),
                IrisBatch.gpuBytes() / 1024));
    }

    private static void command(MinecraftServer server, ServerPlayer player, String line) {
        server.getCommands()
                .performPrefixedCommand(
                        player.createCommandSourceStack().withPermission(4).withSuppressedOutput(), line);
    }
}
