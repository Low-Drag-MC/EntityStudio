package com.lowdragmc.entitystudio.runtime.navigation.bench;

import com.lowdragmc.entitystudio.EntityStudio;
import java.util.Arrays;
import java.util.Locale;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameRules;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Where the navigation bench is driven from: the server's ticks, timed from the first listener to the last; and,
 * on a server started with {@code -Dentitystudio.navBench=matrix} ({@code ./gradlew runNavBench}), the whole matrix over
 * the area round the world's spawn, kept loaded, then the server stopped (doc 50 §5.16); with {@code =long}, the long
 * ways through the area built whole instead ({@link NavBench.Plan#longWays}); {@code =ahead}, ground built ahead and
 * not; {@code =churn}, blocks changing round the crowd and not ({@link NavBench.Plan#churn}).
 *
 * <p>Other properties: {@code entitystudio.navBench.radius} (1024), {@code .counts} ("100,500,1000,2000"),
 * {@code .warmup} (10 s), {@code .measure} (30 s), {@code .bands} (all), {@code .pairs} (100, long ways a band),
 * {@code .churn} (40 changing places); read by {@link NavBench} itself, {@code .fly} (a crowd that flies) and
 * {@code .links} (0, links put down over the area first).
 */
public final class NavBenchHooks {

    private NavBenchHooks() {}

    public static void register() {
        NeoForge.EVENT_BUS.addListener(
                EventPriority.HIGHEST, ServerTickEvent.Pre.class, event -> NavBench.tickStarted());
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, ServerTickEvent.Post.class, event -> NavBench.tickEnded());
        NeoForge.EVENT_BUS.addListener(ServerStoppingEvent.class, event -> NavBench.stop());
        NeoForge.EVENT_BUS.addListener(ServerStartedEvent.class, event -> autorun(event.getServer()));
        NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent.class, NavBenchHooks::dropLeftBehind);
    }

    /**
     * A walker a bench left behind, loaded back with its chunk, never let in: an autosave in a run that was then ended, or
     * ran out of memory, kept its walkers, and every later run had them standing round as invokers. Entities load after
     * their chunk, so a clean-up when the area is loaded misses them.
     */
    private static void dropLeftBehind(EntityJoinLevelEvent event) {
        if (event.loadedFromDisk() && event.getEntity().getTags().contains(NavBenchWalker.TAG)) {
            event.setCanceled(true);
        }
    }

    private static void autorun(MinecraftServer server) {
        String mode = System.getProperty("entitystudio.navBench");
        if (mode == null || mode.isBlank()) {
            return;
        }
        ServerLevel level = server.overworld();
        GameRules rules = level.getGameRules();
        rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
        rules.getRule(GameRules.RULE_DAYLIGHT).set(false, server);
        rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, server);
        int radius = Integer.getInteger("entitystudio.navBench.radius", 1024);
        int[] counts = Arrays.stream(System.getProperty("entitystudio.navBench.counts", "100,500,1000,2000")
                        .split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .mapToInt(Integer::parseInt)
                .toArray();
        int warmup = Integer.getInteger("entitystudio.navBench.warmup", 10);
        int measure = Integer.getInteger("entitystudio.navBench.measure", 30);
        NavBench.Band[] bands = Arrays.stream(System.getProperty("entitystudio.navBench.bands", "near,mid,far,very_far")
                        .split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(s -> NavBench.Band.valueOf(s.toUpperCase(Locale.ROOT)))
                .toArray(NavBench.Band[]::new);
        var spawn = level.getSharedSpawnPos();
        NavBench.Plan plan =
                switch (mode) {
                    case "long" ->
                        NavBench.Plan.longWays(bands, Integer.getInteger("entitystudio.navBench.pairs", 100), true);
                    case "ahead" -> NavBench.Plan.ahead(counts, bands, warmup, measure, true);
                    case "churn" ->
                        NavBench.Plan.churn(
                                counts,
                                bands,
                                Integer.getInteger("entitystudio.navBench.churn", 40),
                                warmup,
                                measure,
                                true);
                    default -> NavBench.Plan.matrix(counts, bands, warmup, measure, true);
                };
        NavBench.start(
                level,
                spawn.getX(),
                spawn.getZ(),
                radius,
                plan,
                NavBenchCommands.reportFile(server.getServerDirectory()),
                text -> EntityStudio.LOGGER.info("[es] {}", text),
                level.getSeed(),
                () -> server.halt(false));
    }
}
