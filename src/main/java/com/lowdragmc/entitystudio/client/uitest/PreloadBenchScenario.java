package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.gui.editor.example.AresMoves;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioBodied;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponent;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import jdk.jfr.Configuration;
import jdk.jfr.Recording;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * The bench of doc 66 (§3.1, §10.3): how long the first spawn, the first cast and a later cast of the Wither Queen boss
 * hold up a frame and a server tick — as it is ({@code es_preload_bench}, only the automatic preload on spawn), and
 * preloaded on both sides first ({@code es_preload_bench_explicit}). Reads the boss from the seeded library and builds
 * nothing, so every asset starts cold; a JFR recording of each phase lands in {@code tmp-preload-bench/}.
 *
 * <p>A tool, not a check: numbers only, in the report's step log. Each in a process of its own, or the second starts
 * warm: {@code gradlew runClient -PldTest=es_preload_bench -PldTestHeadless}.
 */
@LDLRegisterClient(
        name = "es_preload_bench",
        group = "entitystudio_tools",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class PreloadBenchScenario implements UIScenario {

    private static final ResourceLocation BOSS_PREFAB =
            ResourceLocation.parse("es:ares_wither_queen/ares_wither_queen_boss");
    private static final AresMoves.Move LASER = AresMoves.MOVES.stream()
            .filter(move -> "BigLaser".equals(move.name()))
            .findFirst()
            .orElseThrow();
    private static final int WINDOW = 240;
    private static final Path OUT = Path.of("tmp-preload-bench");

    private static final List<Long> FRAMES = new ArrayList<>();
    private static final List<Long> TICKS = new ArrayList<>();
    private static volatile boolean recording;
    private static long lastFrame;
    private static long tickStart;
    private static Recording jfr;

    private static final Consumer<RenderFrameEvent.Post> ON_FRAME = event -> {
        long now = System.nanoTime();
        if (recording && lastFrame != 0) {
            synchronized (FRAMES) {
                FRAMES.add(now - lastFrame);
            }
        }
        lastFrame = now;
    };
    private static final Consumer<ServerTickEvent.Pre> ON_TICK_START = event -> tickStart = System.nanoTime();
    private static final Consumer<ServerTickEvent.Post> ON_TICK_END = event -> {
        if (recording && tickStart != 0) {
            synchronized (TICKS) {
                TICKS.add(System.nanoTime() - tickStart);
            }
        }
    };

    /** Whether the boss is preloaded on both sides before it is spawned. */
    protected boolean preloadFirst() {
        return false;
    }

    @LDLRegisterClient(
            name = "es_preload_bench_explicit",
            group = "entitystudio_tools",
            registry = UIScenario.REGISTRY,
            environment = RegistrationEnvironment.DEV_ONLY)
    public static class Explicit extends PreloadBenchScenario {
        @Override
        protected boolean preloadFirst() {
            return true;
        }
    }

    @Override
    public void configure(ScenarioOptions options) {
        options.skipUnless(DevAssets.present(), DevAssets.MISSING);
        options.tags("entitystudio", "world", "bench")
                .scenarioTimeoutMs(600_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
        s.teardown("stop listening", ctx -> {
            NeoForge.EVENT_BUS.unregister(ON_FRAME);
            NeoForge.EVENT_BUS.unregister(ON_TICK_START);
            NeoForge.EVENT_BUS.unregister(ON_TICK_END);
            recording = false;
        });
        s.teardownServer("bosses away", sc -> {
            for (String key : List.of("a", "b")) {
                Entity boss = boss(sc, key);
                if (boss != null) {
                    boss.discard();
                }
            }
        });
        s.step("listen", ctx -> {
            NeoForge.EVENT_BUS.addListener(ON_FRAME);
            NeoForge.EVENT_BUS.addListener(ON_TICK_START);
            NeoForge.EVENT_BUS.addListener(ON_TICK_END);
        });
        s.setGameMode(GameType.CREATIVE).server("open ground, looking south", sc -> {
            var player = sc.player();
            double x = player.getX() + 400, z = player.getZ() + 400;
            int bx = Mth.floor(x), bz = Mth.floor(z);
            sc.level().getChunk(bx >> 4, bz >> 4);
            int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
            player.connection.teleport(x, y, z, 0f, 10f);
        });
        s.settleMs(3000).step("settled", ctx -> {});

        phase(s, "idle", null);
        if (preloadFirst()) {
            s.step("preload on both sides", ctx -> {
                ctx.put("bench.preload.started", System.nanoTime());
                ctx.put(
                        "bench.preload.client",
                        com.lowdragmc.entitystudio.runtime.preload.ESPreload.client()
                                .preload(BOSS_PREFAB));
                ctx.put(
                        "bench.preload.server",
                        com.lowdragmc.entitystudio.runtime.preload.ESPreload.server()
                                .preload(BOSS_PREFAB));
            });
            phase(s, "preloading", null, ctx -> {
                com.lowdragmc.entitystudio.runtime.preload.PreloadHandle client = ctx.get("bench.preload.client");
                com.lowdragmc.entitystudio.runtime.preload.PreloadHandle server = ctx.get("bench.preload.server");
                return client.isDone() && server.isDone();
            });
            s.step("report preload", ctx -> {
                long started = ctx.get("bench.preload.started");
                com.lowdragmc.entitystudio.runtime.preload.PreloadHandle client = ctx.get("bench.preload.client");
                com.lowdragmc.entitystudio.runtime.preload.PreloadHandle server = ctx.get("bench.preload.server");
                ctx.log(String.format(
                        "[bench] preload done in %.0f ms: client %d assets, server %d assets",
                        (System.nanoTime() - started) / 1e6, client.loaded(), server.loaded()));
            });
            phase(s, "after preload (frames while it finished)", null);
        }
        phase(s, preloadFirst() ? "spawn A (preloaded)" : "spawn A (cold)", sc -> spawn(sc, "a", new Vec3(-3, 0, 9)));
        s.server("A's brain stopped", sc -> brain(boss(sc, "a")).stopLogic("bench"));
        phase(s, "spawn B (same prefab)", sc -> spawn(sc, "b", new Vec3(3, 0, 9)));
        s.server("B's brain stopped", sc -> brain(boss(sc, "b")).stopLogic("bench"));
        s.timeoutMs(30_000).waitUntilServer("both idle", sc -> !acting(sc, "a") && !acting(sc, "b"));
        phase(s, "laser A (first cast)", sc -> laser(sc, "a"));
        s.timeoutMs(30_000).waitUntilServer("A done", sc -> !acting(sc, "a"));
        phase(s, "laser B (second boss, first cast)", sc -> laser(sc, "b"));
        s.timeoutMs(30_000).waitUntilServer("B done", sc -> !acting(sc, "b"));
        phase(s, "laser A (again)", sc -> laser(sc, "a"));
        s.timeoutMs(30_000).waitUntilServer("A done again", sc -> !acting(sc, "a"));
        s.server("per-use costs on the server", sc -> {
            var template = com.lowdragmc.entitystudio.runtime.prefab.ESAssets.server()
                    .get(com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds.PREFAB, BOSS_PREFAB.toString());
            long t0 = System.nanoTime();
            for (int i = 0; i < 20; i++) {
                template.copy();
            }
            double copyMs = (System.nanoTime() - t0) / 1e6 / 20;
            template.copyTemplate();
            long c0 = System.nanoTime();
            for (int i = 0; i < 20; i++) {
                template.copyTemplate();
            }
            sc.log(String.format(
                    "[bench] per-use | template copy (serialized once) %.2f ms", (System.nanoTime() - c0) / 1e6 / 20));
            double fresh = 0, shared = 0;
            int graphs = 0;
            for (var spec : AbilitySystems.of(boss(sc, "a")).abilities()) {
                var tag = spec.def().graph();
                if (tag == null || tag.isEmpty()) {
                    continue;
                }
                graphs++;
                long f0 = System.nanoTime();
                for (int i = 0; i < 10; i++) {
                    var graph = new com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph();
                    graph.graphModel.deserializeNBT(com.lowdragmc.lowdraglib2.Platform.getFrozenRegistry(), tag);
                }
                fresh += (System.nanoTime() - f0) / 1e6 / 10;
                long s0 = System.nanoTime();
                for (int i = 0; i < 10; i++) {
                    com.lowdragmc.entitystudio.runtime.script.EsScriptRunner.of(
                            tag, com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph::new);
                }
                shared += (System.nanoTime() - s0) / 1e6 / 10;
            }
            sc.log(String.format(
                    "[bench] per-use | prefab copy %.2f ms | %d ability graphs: deserialize %.2f ms total,"
                            + " shared runner %.3f ms total",
                    copyMs, graphs, fresh, shared));
        });
    }

    private static void phase(ScenarioBuilder s, String name, Consumer<ServerContext> action) {
        phase(s, name, action, null);
    }

    private static void phase(
            ScenarioBuilder s,
            String name,
            Consumer<ServerContext> action,
            java.util.function.Predicate<com.lowdragmc.lowdraglib2.uitest.TestContext> until) {
        s.step("start " + name, ctx -> {
            synchronized (FRAMES) {
                FRAMES.clear();
            }
            synchronized (TICKS) {
                TICKS.clear();
            }
            try {
                Files.createDirectories(OUT);
                jfr = new Recording(Configuration.getConfiguration("profile"));
                jfr.enable("jdk.ExecutionSample").withPeriod(java.time.Duration.ofMillis(1));
                jfr.enable("jdk.NativeMethodSample").withPeriod(java.time.Duration.ofMillis(1));
                jfr.start();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            recording = true;
        });
        if (action != null) {
            s.server(name, action::accept);
        }
        if (until != null) {
            s.timeoutMs(120_000).waitUntil(name + " over", until::test);
        } else {
            s.timeoutMs(120_000).waitUntil(WINDOW + " frames", ctx -> {
                synchronized (FRAMES) {
                    return FRAMES.size() >= WINDOW;
                }
            });
        }
        s.step("report " + name, ctx -> {
            recording = false;
            try {
                jfr.stop();
                jfr.dump(OUT.resolve(name.replaceAll("[^a-zA-Z0-9]+", "_") + ".jfr"));
                jfr.close();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            ctx.log("[bench] " + name + " | client " + summary(FRAMES) + " | server " + summary(TICKS));
        });
    }

    private static String summary(List<Long> nanos) {
        List<Long> copy;
        synchronized (nanos) {
            copy = new ArrayList<>(nanos);
        }
        if (copy.isEmpty()) {
            return "none";
        }
        long max = 0, total = 0, over50 = 0;
        List<String> worst = new ArrayList<>();
        for (long n : copy) {
            max = Math.max(max, n);
            total += n;
            if (n > 50_000_000L) {
                over50++;
            }
        }
        copy.sort((a, b) -> Long.compare(b, a));
        for (int i = 0; i < Math.min(5, copy.size()); i++) {
            worst.add(String.format("%.1f", copy.get(i) / 1e6));
        }
        return String.format(
                "n=%d max=%.1fms mean=%.2fms >50ms=%d worst=%s",
                copy.size(), max / 1e6, total / 1e6 / copy.size(), over50, worst);
    }

    private static void spawn(ServerContext sc, String key, Vec3 offset) {
        StudioBodied body = ESEntities.STUDIO_LIVING.get().create(sc.level());
        Entity self = body.esSelf();
        Vec3 at = sc.player().position().add(offset);
        sc.level().getChunk(Mth.floor(at.x) >> 4, Mth.floor(at.z) >> 4);
        int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(at.x), Mth.floor(at.z));
        self.moveTo(at.x, y, at.z, 180f, 0f);
        ((LivingEntity) self).setYBodyRot(180f);
        self.setYHeadRot(180f);
        sc.level().addFreshEntity(self);
        body.setPrefabRef(BOSS_PREFAB);
        sc.put("bench.boss." + key, self.getId());
    }

    private static void laser(ServerContext sc, String key) {
        Entity boss = boss(sc, key);
        AbilitySystems.of(boss)
                .removeActiveEffectsWithGrantedTags(GameplayTagContainer.ofNames(List.of(LASER.cooldownTag())));
        AbilitySystems.of(boss).tryActivateComboAt(null, LASER.name());
    }

    private static boolean acting(ServerContext sc, String key) {
        var system = AbilitySystems.of(boss(sc, key));
        return system != null && system.hasTag(com.lowdragmc.entitystudio.core.tags.GameplayTag.of(AresMoves.ACTING));
    }

    private static StateTreeComponent brain(Entity boss) {
        return ESEntityRuntime.find(boss, StateTreeComponent.class);
    }

    private static Entity boss(ServerContext sc, String key) {
        Integer id = sc.get("bench.boss." + key);
        return id == null ? null : sc.level().getEntity(id);
    }
}
