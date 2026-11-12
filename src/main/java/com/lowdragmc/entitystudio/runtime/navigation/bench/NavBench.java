package com.lowdragmc.entitystudio.runtime.navigation.bench;

import com.lowdragmc.entitystudio.ESServerConfig;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.navigation.NavAgent;
import com.lowdragmc.entitystudio.core.navigation.NavLink;
import com.lowdragmc.entitystudio.core.navigation.NavPathQuery;
import com.lowdragmc.entitystudio.core.navigation.NavPathfinder;
import com.lowdragmc.entitystudio.core.navigation.NavQueryFilter;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingResult;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingStatus;
import com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.navigation.NavInvoker;
import com.lowdragmc.entitystudio.runtime.navigation.NavMoverComponent;
import com.lowdragmc.entitystudio.runtime.navigation.NavWorkers;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationSystem;
import com.lowdragmc.entitystudio.runtime.navigation.PathFollowingComponent;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.SplittableRandom;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.ModConfigSpec;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The navigation bench</b> (doc 50 §5.16): a crowd of walkers ({@link NavBenchWalker}) spread over an area of a real
 * world, each sent again and again to places a distance band away, while the bench times the server's ticks, the
 * navigation's own share of them, the searches on the workers — and counts what answered each search: cell by cell alone,
 * the region graph, a corridor through it and its levels, or a guess through ground not built yet.
 *
 * <p>A session is a queue of steps, one ticked at a time on the server thread: spawn the crowd up to a count, wait for
 * navigation to be built round it, time the server with it standing, then run each band with the region graph on and
 * off. The crowd is kept from one count to the next — the next count only adds to it — and goes when the session ends.
 */
public final class NavBench {

    /** How far from a walker the places it is sent to are, blocks along the ground. */
    public enum Band {
        NEAR(8, 32),
        MID(32, 128),
        FAR(128, 512),
        VERY_FAR(512, 2000);

        final int min;
        final int max;

        Band(int min, int max) {
            this.min = min;
            this.max = max;
        }

        String label() {
            return name().toLowerCase(Locale.ROOT) + " " + min + "–" + max;
        }
    }

    /**
     * One run: the band the crowd is sent across, with the region graph on or off and ground built ahead of a body or
     * not ({@code navigation.buildAhead}, doc 50 §5.14), {@code churnSites} places changing their blocks over and over
     * round the crowd ({@link NavBenchChanges}; at 0 only its probes), warmed up then measured.
     */
    public record Run(
            Band band, boolean regionGraph, boolean buildAhead, int warmupSeconds, int measureSeconds, int churnSites) {

        Run(Band band, boolean regionGraph, int warmupSeconds, int measureSeconds) {
            this(band, regionGraph, true, warmupSeconds, measureSeconds, NO_CHANGES);
        }

        Run(Band band, boolean regionGraph, boolean buildAhead, int warmupSeconds, int measureSeconds) {
            this(band, regionGraph, buildAhead, warmupSeconds, measureSeconds, NO_CHANGES);
        }

        /** {@link #churnSites} for a run with nothing changed round the crowd, not even its probes. */
        static final int NO_CHANGES = -1;

        String label() {
            return (regionGraph ? "on" : "off")
                    + (buildAhead ? "" : ", not built ahead")
                    + (churnSites > 0 ? ", churn " + churnSites : churnSites == 0 ? ", no churn" : "");
        }
    }

    /**
     * A session's plan: the crowd sizes in order, and the runs made at each. {@code force}: keep the whole area loaded
     * (forced chunks) and wait until it is, first — a dedicated bench server's; off, only the chunks loaded already are
     * walked in.
     */
    public record Plan(
            int[] counts,
            List<Run> runs,
            int settleSeconds,
            int baselineSeconds,
            boolean force,
            Band[] longBands,
            int longPairs) {

        public static Plan matrix(int[] counts, int warmupSeconds, int measureSeconds, boolean force) {
            return matrix(counts, Band.values(), warmupSeconds, measureSeconds, force);
        }

        /** These bands, the region graph on and off, at each count. */
        public static Plan matrix(int[] counts, Band[] bands, int warmupSeconds, int measureSeconds, boolean force) {
            List<Run> runs = new ArrayList<>();
            for (Band band : bands) {
                runs.add(new Run(band, true, warmupSeconds, measureSeconds));
                runs.add(new Run(band, false, warmupSeconds, measureSeconds));
            }
            return new Plan(counts, runs, 120, 5, force, new Band[0], 0);
        }

        /** These bands with ground built ahead of the bodies and not — the region graph on — at each count. */
        public static Plan ahead(int[] counts, Band[] bands, int warmupSeconds, int measureSeconds, boolean force) {
            List<Run> runs = new ArrayList<>();
            for (Band band : bands) {
                runs.add(new Run(band, true, true, warmupSeconds, measureSeconds));
                runs.add(new Run(band, true, false, warmupSeconds, measureSeconds));
            }
            return new Plan(counts, runs, 120, 5, force, new Band[0], 0);
        }

        /**
         * These bands without changes round the crowd and with {@code sites} changing over and over, in turn twice — the
         * first run of a session is dearer, and a move goes on from one run into the next — at each count.
         */
        public static Plan churn(
                int[] counts, Band[] bands, int sites, int warmupSeconds, int measureSeconds, boolean force) {
            List<Run> runs = new ArrayList<>();
            for (Band band : bands) {
                for (int i = 0; i < 2; i++) {
                    runs.add(new Run(band, true, true, warmupSeconds, measureSeconds, 0));
                    runs.add(new Run(band, true, true, warmupSeconds, measureSeconds, sites));
                }
            }
            return new Plan(counts, runs, 120, 5, force, new Band[0], 0);
        }

        public static Plan one(int count, Band band, int warmupSeconds, int measureSeconds) {
            return new Plan(
                    new int[] {count},
                    List.of(
                            new Run(band, true, warmupSeconds, measureSeconds),
                            new Run(band, false, warmupSeconds, measureSeconds)),
                    120,
                    5,
                    false,
                    new Band[0],
                    0);
        }

        /**
         * No crowd: navigation built over the whole area, then {@code pairs} long ways a band, each one there is, asked
         * for with the region graph on and off ({@link LongWays}).
         */
        public static Plan longWays(Band[] bands, int pairs, boolean force) {
            return new Plan(new int[0], List.of(), 600, 0, force, bands, pairs);
        }
    }

    private static final double ACCEPT = 2.0;
    /**
     * The crowd flies ({@code -Dentitystudio.navBench.fly}, doc 59): started in the air over its ground, sent to places on
     * the ground and in the air.
     */
    static final boolean FLIES = Boolean.getBoolean("entitystudio.navBench.fly");
    /** How many links are put down over the area first ({@code -Dentitystudio.navBench.links}, doc 60); 0 for none. */
    static final int LINKS = Integer.getInteger("entitystudio.navBench.links", 0);
    /** How high over the ground a flyer starts, and the most a place it is sent to is up. */
    private static final int FLY_LIFT = 12;

    private static final int FLY_UP_TO = 40;
    /** Walkers made a tick, at most: the level adds them, and each starts building navigation round itself. */
    private static final int SPAWNS_PER_TICK = 100;

    @Nullable
    private static NavBench running;

    private final ServerLevel level;
    private final int centerX;
    private final int centerZ;
    private final int radius;
    private final Plan plan;
    private final Path out;
    private final Consumer<String> say;
    private final SplittableRandom random;
    private final ArrayDeque<Step> steps = new ArrayDeque<>();
    private final List<Walker> crowd = new ArrayList<>();

    @Nullable
    private final Runnable onDone;

    private long tickStart;
    private boolean regionGraphBefore;
    private boolean buildAheadBefore;
    /** Lines written under the tables when the session ends. */
    private final List<String> notes = new ArrayList<>();

    /**
     * What the coarser levels hold after a run — made where searches asked for them ({@link
     * com.lowdragmc.entitystudio.core.navigation.NavRegionHierarchy}), and kept a while — and what all of navigation does.
     */
    private void noteCoarse(NavigationSystem system, String run) {
        NavigationSystem.HeapAccount account = system.heapAccount();
        long coarse = 0;
        for (long level : account.coarse()) {
            coarse += level;
        }
        NavigationSystem.Stats stats = system.stats();
        notes.add(String.format(
                Locale.ROOT,
                "- after %s: coarser levels %d MiB (%d groups), navigation %d MiB; %d coarse"
                        + " cells made so far, %.1f s",
                run,
                coarse >> 20,
                account.coarseGroups(),
                account.total() >> 20,
                stats.regionCellsMade(),
                stats.regionMakeNanos() / 1e9));
    }

    /** {@link BuildAll}'s invoker, gone with the session. */
    @Nullable
    private NavInvoker wholeArea;
    /** The run's changes round the crowd, put back if the session ends in the middle of it. */
    @Nullable
    private NavBenchChanges activeChanges;

    private NavBench(
            ServerLevel level,
            int centerX,
            int centerZ,
            int radius,
            Plan plan,
            Path out,
            Consumer<String> say,
            long seed,
            @Nullable Runnable onDone) {
        this.level = level;
        this.centerX = centerX;
        this.centerZ = centerZ;
        this.radius = radius;
        this.plan = plan;
        this.out = out;
        this.say = say;
        this.random = new SplittableRandom(seed);
        this.onDone = onDone;
    }

    /**
     * Starts a session over the square {@code radius} blocks round the centre — only its loaded chunks are walked in —
     * writing its report under {@code out}. False when one is running already.
     */
    public static boolean start(
            ServerLevel level,
            int centerX,
            int centerZ,
            int radius,
            Plan plan,
            Path out,
            Consumer<String> say,
            long seed,
            @Nullable Runnable onDone) {
        if (running != null) {
            return false;
        }
        NavBench bench = new NavBench(level, centerX, centerZ, radius, plan, out, say, seed, onDone);
        bench.regionGraphBefore = ESServerConfig.navigationRegionGraph();
        bench.buildAheadBefore = ESServerConfig.navigationBuildAhead();
        bench.plan();
        running = bench;
        bench.header();
        return true;
    }

    /** Stops the session running, its walkers gone. False when none was. */
    public static boolean stop() {
        NavBench bench = running;
        if (bench == null) {
            return false;
        }
        bench.finish("stopped");
        return true;
    }

    public static boolean isRunning() {
        return running != null;
    }

    /**
     * Whether the bench is there at all — its walker, its hooks, its command: in a development run, or a server started
     * to run it ({@code -Dentitystudio.navBench}); never in a game as it ships, where its command could fill a world
     * with thousands of bodies (review).
     */
    public static boolean enabled() {
        return !net.neoforged.fml.loading.FMLEnvironment.production
                || System.getProperty("entitystudio.navBench") != null;
    }

    // ---- the server's ticks, timed from outside everything that runs in them ----

    static void tickStarted() {
        NavBench bench = running;
        if (bench != null) {
            bench.tickStart = System.nanoTime();
        }
    }

    static void tickEnded() {
        NavBench bench = running;
        if (bench == null || bench.tickStart == 0L) {
            return;
        }
        long nanos = System.nanoTime() - bench.tickStart;
        bench.tickStart = 0L;
        try {
            bench.step(nanos);
        } catch (RuntimeException e) {
            EntityStudio.LOGGER.error("[es] nav bench failed", e);
            bench.say.accept("nav bench failed: " + e);
            bench.finish("failed");
        }
    }

    private void step(long lastTickNanos) {
        Step step = steps.peek();
        if (step == null) {
            finish("done");
            return;
        }
        if (step.tick(lastTickNanos)) {
            steps.poll();
        }
    }

    private void plan() {
        if (plan.force) {
            steps.add(new Force());
        }
        // ⚠️ only on the bench's own server (a forced plan is its autorun's): run in someone's superflat world, it
        // would
        // build mazes and villages over whatever they built there (review)
        if (plan.force && level.getChunkSource().getGenerator() instanceof FlatLevelSource) {
            steps.add(new Furnish());
        }
        if (LINKS > 0) {
            steps.add(new Links(LINKS));
        }
        for (int count : plan.counts) {
            steps.add(new Grow(count, plan.settleSeconds));
            steps.add(new Baseline(plan.baselineSeconds));
            for (Run run : plan.runs) {
                steps.add(new Measure(run));
            }
        }
        if (plan.longPairs > 0) {
            steps.add(new BuildAll(plan.settleSeconds));
            for (Band band : plan.longBands) {
                steps.add(new LongWays(band, plan.longPairs));
            }
        }
    }

    private void finish(String how) {
        if (running != this) {
            return;
        }
        running = null;
        NavigationSystem.of(level).setQueryRecorder(null);
        NavigationSystem.of(level).removeLinks(this);
        if (wholeArea != null) {
            NavigationSystem.of(level).removeInvoker(wholeArea);
            wholeArea = null;
        }
        regionGraph(regionGraphBefore);
        flag("navigation.buildAhead", buildAheadBefore);
        if (activeChanges != null) {
            activeChanges.restore();
            activeChanges = null;
        }
        for (Walker walker : crowd) {
            walker.body.discard();
        }
        crowd.clear();
        if (!notes.isEmpty()) {
            write("\n" + String.join("\n", notes) + "\n");
        }
        write("\n_session " + how + " " + now() + "_\n");
        say.accept("nav bench " + how + "; report in " + out.toAbsolutePath());
        if (onDone != null) {
            onDone.run();
        }
    }

    // ---- the steps ----

    private interface Step {
        /** One tick of it; true when it is done. */
        boolean tick(long lastTickNanos);
    }

    /**
     * Keeps every chunk of the area loaded — forced, so entities in it tick — and waits until they all are: generated, on
     * a bench server's first run. The chunks stay forced in the world's save, so the next run loads them as it starts.
     */
    private final class Force implements Step {
        private static final int FORCED_PER_TICK = 512;
        private static final int CHECKED_PER_TICK = 2048;
        private final int minX = (centerX - radius) >> 4;
        private final int maxX = (centerX + radius) >> 4;
        private final int minZ = (centerZ - radius) >> 4;
        private final int maxZ = (centerZ + radius) >> 4;
        private final int total = (maxX - minX + 1) * (maxZ - minZ + 1);
        private int forced;
        private int checked;
        private int ticks;
        private long began;

        @Override
        public boolean tick(long lastTickNanos) {
            if (began == 0L) {
                began = System.nanoTime();
                // forced chunks stay in the save: a run over a smaller square would carry a larger one's, its server's
                // ticks not to be compared (review)
                for (long chunk : level.getForcedChunks().toLongArray()) {
                    int x = ChunkPos.getX(chunk);
                    int z = ChunkPos.getZ(chunk);
                    if (x < minX || x > maxX || z < minZ || z > maxZ) {
                        level.setChunkForced(x, z, false);
                    }
                }
            }
            ticks++;
            int width = maxX - minX + 1;
            for (int i = 0; i < FORCED_PER_TICK && forced < total; i++, forced++) {
                level.setChunkForced(minX + forced % width, minZ + forced / width, true);
            }
            if (forced < total) {
                return false;
            }
            for (int i = 0; i < CHECKED_PER_TICK && checked < total; i++) {
                if (level.getChunkSource().getChunkNow(minX + checked % width, minZ + checked / width) == null) {
                    break;
                }
                checked++;
            }
            if (ticks % 200 == 0) {
                say.accept("nav bench: " + checked + " / " + total + " chunks loaded");
            }
            if (checked < total) {
                return false;
            }
            write(String.format(
                    Locale.ROOT,
                    "%n%d chunks forced and loaded in %.1f s%n",
                    total,
                    (System.nanoTime() - began) / 1e9));
            write(heap());
            return true;
        }
    }

    /**
     * <b>A superflat world furnished</b> ({@link NavBenchFurnish}) over the area, a plot or two a tick — once: the world
     * keeps it, and a file in its directory says round where and how far it was done.
     */
    private final class Furnish implements Step {
        private final Path marker =
                level.getServer().getWorldPath(LevelResource.ROOT).resolve("es_nav_bench_furnished");
        private final int first = Math.floorDiv(-radius, NavBenchFurnish.PLOT);
        private final int last = Math.floorDiv(radius - 1, NavBenchFurnish.PLOT);
        private final int across = last - first + 1;

        @Nullable
        private NavBenchFurnish furnish;

        private int done;

        @Override
        public boolean tick(long lastTickNanos) {
            if (furnish == null) {
                try {
                    String[] done = Files.exists(marker)
                            ? Files.readString(marker).trim().split(" ")
                            : new String[0];
                    if (done.length == 3
                            && Integer.parseInt(done[0]) == centerX
                            && Integer.parseInt(done[1]) == centerZ
                            && Integer.parseInt(done[2]) >= radius) {
                        write(String.format(Locale.ROOT, "%nsuperflat, furnished already%n"));
                        return true;
                    }
                } catch (IOException | NumberFormatException e) {
                    // furnished again
                }
                furnish = new NavBenchFurnish(
                        level, level.getHeight(Heightmap.Types.WORLD_SURFACE, centerX, centerZ) - 1);
            }
            for (int n = 0; n < 2 && done < across * across; n++, done++) {
                int px = centerX + (first + done % across) * NavBenchFurnish.PLOT;
                int pz = centerZ + (first + done / across) * NavBenchFurnish.PLOT;
                furnish.plot(px, pz, new SplittableRandom(level.getSeed() ^ (31L * px + pz) * 0x9E3779B97F4A7C15L));
            }
            if (done < across * across) {
                return false;
            }
            int[] c = furnish.counts;
            write(String.format(
                    Locale.ROOT,
                    "%nsuperflat furnished: %d plots %d a side — %d mazes, %d villages, %d lakes,"
                            + " %d hills, %d woods, %d ruins%n",
                    done,
                    NavBenchFurnish.PLOT,
                    c[0],
                    c[1],
                    c[2],
                    c[3],
                    c[4],
                    c[5]));
            try {
                Files.writeString(marker, centerX + " " + centerZ + " " + radius);
            } catch (IOException e) {
                EntityStudio.LOGGER.warn("[es] nav bench could not write {}: {}", marker, e.toString());
            }
            return true;
        }
    }

    /**
     * <b>Links over the area</b> ({@code -Dentitystudio.navBench.links}, doc 60 N6-3): {@code count} simple links both
     * ways, each between two places on open ground 4 to 24 blocks apart — what every search and every region question
     * then has to look at wherever it goes. Taken away with the session.
     */
    private final class Links implements Step {
        private final int count;

        Links(int count) {
            this.count = count;
        }

        @Override
        public boolean tick(long lastTickNanos) {
            List<NavLink> links = new ArrayList<>();
            for (int tries = 0; links.size() < count && tries < count * 20; tries++) {
                int x = centerX - radius + random.nextInt(radius * 2);
                int z = centerZ - radius + random.nextInt(radius * 2);
                double angle = random.nextDouble() * Math.PI * 2;
                double length = 4 + random.nextDouble() * 20;
                int tx = x + (int) Math.round(Math.cos(angle) * length);
                int tz = z + (int) Math.round(Math.sin(angle) * length);
                int y = ground(x, z);
                int ty = ground(tx, tz);
                if (y != Integer.MIN_VALUE && ty != Integer.MIN_VALUE) {
                    links.add(NavLink.between(x + 0.5, y, z + 0.5, tx + 0.5, ty, tz + 0.5)
                            .build());
                }
            }
            NavigationSystem.of(level).setLinks(NavBench.this, links);
            write(String.format(Locale.ROOT, "%n%d links over the area, both ways%n", links.size()));
            return true;
        }
    }

    /**
     * <b>The crowd up to {@code count}</b>: walkers added on open ground at random over the area; navigation round them
     * waited for; then each new one asked whether it can get anywhere — a search from where it stands toward a place
     * {@link #MOBILE_TOWARD} blocks off has to go through {@link #MOBILE_NODES} cells at least — and one that cannot
     * (a pocket of the amplified hills walled and dropped off on every side) taken away and another put down, a few
     * rounds at most. What the bench measures is walkers walking, not walkers that never will.
     */
    private final class Grow implements Step {
        private static final int MOBILE_TOWARD = 24;
        private static final int MOBILE_NODES = 20;
        private static final int ROUNDS = 6;
        private final int count;
        private final int settleTicks;
        private int phase;
        private int round;
        private int tries;
        private int waited;
        private int rejected;
        private int totalWaited;
        private long buildsBefore = -1;
        private long buildNanosBefore;

        Grow(int count, int settleSeconds) {
            this.count = count;
            this.settleTicks = settleSeconds * 20;
        }

        @Override
        public boolean tick(long lastTickNanos) {
            NavigationSystem system = NavigationSystem.of(level);
            if (buildsBefore < 0) {
                buildsBefore = system.stats().builds();
                buildNanosBefore = system.buildNanosTotal();
            }
            switch (phase) {
                case 0 -> {
                    int made = 0;
                    while (crowd.size() < count && made < SPAWNS_PER_TICK && tries < count * 50) {
                        tries++;
                        int x = centerX + random.nextInt(-radius, radius + 1);
                        int z = centerZ + random.nextInt(-radius, radius + 1);
                        int y = ground(x, z);
                        if (y == Integer.MIN_VALUE) {
                            continue;
                        }
                        StudioLivingEntity body =
                                NavBenchWalker.spawn(level, x + 0.5, FLIES ? y + FLY_LIFT : y, z + 0.5, FLIES);
                        if (body != null) {
                            crowd.add(new Walker(body));
                            made++;
                        }
                    }
                    if (crowd.size() >= count || tries >= count * 50) {
                        phase = 1;
                        waited = 0;
                    }
                }
                case 1 -> {
                    waited++;
                    totalWaited++;
                    boolean up = true;
                    for (Walker walker : crowd) {
                        up &= walker.ready();
                    }
                    // ⚠️ a few ticks in at least: a walker added this tick has not asked for its navigation yet
                    if (up && waited > 40 && system.buildsOwed() == 0 || waited >= settleTicks) {
                        phase = 2;
                    }
                }
                default -> {
                    int before = crowd.size();
                    crowd.removeIf(walker -> {
                        if (walker.checked) {
                            return false;
                        }
                        walker.checked = true;
                        if (mobile(system, walker)) {
                            return false;
                        }
                        walker.body.discard();
                        return true;
                    });
                    rejected += before - crowd.size();
                    if (crowd.size() < count && round++ < ROUNDS && tries < count * 50) {
                        phase = 0;
                        return false;
                    }
                    NavigationSystem.Stats stats = system.stats();
                    write(heap());
                    write(account(system.heapAccount()));
                    write(splits(system.regionSplitReasons()));
                    write(String.format(
                            Locale.ROOT,
                            "%n### %d walkers%n%n%d places tried, %d walkers taken away"
                                    + " again for getting nowhere; navigation round them %s in %.1f s: %d sections built"
                                    + " (%.1f s of the workers' time), %d with cells, %d cells, %d KiB; %d still owed%n",
                            crowd.size(),
                            tries,
                            rejected,
                            system.buildsOwed() == 0 ? "built" : "NOT all built",
                            totalWaited / 20.0,
                            stats.builds() - buildsBefore,
                            (system.buildNanosTotal() - buildNanosBefore) / 1e9,
                            stats.withCells(),
                            stats.cells(),
                            stats.memoryBytes() / 1024,
                            system.buildsOwed()));
                    return true;
                }
            }
            return false;
        }

        private boolean mobile(NavigationSystem system, Walker walker) {
            NavMoverComponent mover = ESEntityRuntime.find(walker.body, NavMoverComponent.class);
            NavAgent agent = mover == null ? null : mover.agent();
            if (agent == null) {
                return false;
            }
            Vec3 at = walker.body.position();
            NavPathfinder.Result result =
                    system.findPathSync(NavPathQuery.of(agent, at.x, at.y, at.z, at.x + MOBILE_TOWARD, at.y, at.z));
            return result.path() != null
                    && (result.path().explored() >= MOBILE_NODES || result.status() == NavPathfinder.Status.SUCCESS);
        }
    }

    /** The server's tick with the crowd standing. */
    private final class Baseline implements Step {
        private final int seconds;
        private final LongArrayList ticks = new LongArrayList();
        private long navBefore = -1;

        Baseline(int seconds) {
            this.seconds = seconds;
        }

        @Override
        public boolean tick(long lastTickNanos) {
            NavigationSystem system = NavigationSystem.of(level);
            if (navBefore < 0) {
                navBefore = system.tickNanosTotal();
                return false;
            }
            ticks.add(lastTickNanos);
            if (ticks.size() < seconds * 20) {
                return false;
            }
            long[] sorted = sorted(ticks);
            write(String.format(
                    Locale.ROOT,
                    "%nstanding: server tick mean %.2f ms, p50 %.2f, p99 %.2f; navigation's" + " own %.3f ms a tick%n%n"
                            + Measure.HEAD,
                    mean(sorted) / 1e6,
                    at(sorted, 0.5) / 1e6,
                    at(sorted, 0.99) / 1e6,
                    (system.tickNanosTotal() - navBefore) / 1e6 / ticks.size()));
            return true;
        }
    }

    /** One run: the crowd sent across the band again and again, warmed up, then measured. */
    private final class Measure implements Step {
        static final String HEAD =
                "| band | region graph | moves asked /s | searches /s | wait (ticks) p50/p99 | search"
                        + " p50/p99/max (ms) | nodes p50/p99 | answered by (plain / out of reach / nearest / corridor / coarse /"
                        + " unbuilt) | p50 ms by way (plain / corridor / coarse / unbuilt) | found / partial / failed |"
                        + " server tick mean/p50/p99/max (ms) | nav own (ms/tick) | workers busy | moves done (ok / blocked /"
                        + " other / of which went nowhere) | approach b/s p50 | waiting at end |\n|---|---|---|---|---|---|---|---|"
                        + "---|---|---|---|---|---|---|---|\n";

        private final Run run;
        private int tick;
        private final LongArrayList serverTicks = new LongArrayList();
        private final LongArrayList searchNanos = new LongArrayList();
        private final LongArrayList nodes = new LongArrayList();
        private final LongArrayList waited = new LongArrayList();
        private final LongArrayList[] byWay = {
            new LongArrayList(), new LongArrayList(), new LongArrayList(), new LongArrayList()
        };
        private final long[] ways = new long[6];
        private final long[] statuses = new long[3];
        private final long[] done = new long[3];
        private final DoubleList approach = new DoubleList();
        private long asked;
        /** Moves that ended where they began. */
        private long stuckMoves;

        private long navBefore;
        private long buildBefore;
        private long wallBefore;
        private long buildsAtStart;

        @Nullable
        private NavBenchChanges changes;

        private NavigationSystem.Stats statsBefore;
        private long owedSum;
        private int owedMax;

        Measure(Run run) {
            this.run = run;
        }

        private int warm() {
            return run.warmupSeconds() * 20;
        }

        private int measured() {
            return run.measureSeconds() * 20;
        }

        @Override
        public boolean tick(long lastTickNanos) {
            NavigationSystem system = NavigationSystem.of(level);
            if (tick == 0) {
                regionGraph(run.regionGraph());
                flag("navigation.buildAhead", run.buildAhead());
                buildsAtStart = system.stats().builds();
                for (Walker walker : crowd) {
                    walker.listening = null;
                }
                if (run.churnSites() >= 0) {
                    changes = new NavBenchChanges(level, siteSpots(run.churnSites()), NavBench.this::probeSpot);
                    activeChanges = changes;
                }
            }
            boolean measuring = tick >= warm();
            if (tick == warm()) {
                navBefore = system.tickNanosTotal();
                buildBefore = system.buildNanosTotal();
                wallBefore = System.nanoTime();
                statsBefore = system.stats();
                system.setQueryRecorder(this::answered);
            } else if (measuring) {
                serverTicks.add(lastTickNanos);
                int owed = system.buildsOwed();
                owedSum += owed;
                owedMax = Math.max(owedMax, owed);
            }
            if (changes != null) {
                changes.tick(measuring && tick > warm());
            }
            for (Walker walker : crowd) {
                walker.listening = measuring ? this : null;
                if (walker.idle()) {
                    Vec3 target = target(walker.body, run.band());
                    if (target != null && walker.send(target, level.getGameTime())) {
                        asked += measuring ? 1 : 0;
                    }
                }
            }
            if (tick++ < warm() + measured()) {
                return false;
            }
            system.setQueryRecorder(null);
            long wall = System.nanoTime() - wallBefore;
            int waitingAtEnd = 0;
            long nowTick = level.getGameTime();
            for (Walker walker : crowd) {
                walker.listening = null;
                if (walker.following != null && walker.following.status() == PathFollowingStatus.WAITING) {
                    waitingAtEnd++;
                }
                // a long move still under way: how fast it has come nearer, from far enough back to say
                double took = (nowTick - walker.sentAt) / 20.0;
                if (walker.target != null && took >= 2.0 && walker.sentAt >= 0) {
                    double nearer = walker.startDistance - walker.distanceLeft();
                    approach.add(nearer / took);
                }
                walker.stop();
            }
            report(system, wall, waitingAtEnd);
            if (changes != null) {
                noteChanges(system);
                changes.restore();
                changes = null;
                activeChanges = null;
            }
            return true;
        }

        /** What the changes round the crowd cost, and how long an ordinary one waited to be built (doc 50 §5.16.10). */
        private void noteChanges(NavigationSystem system) {
            NavBenchChanges made = changes;
            NavigationSystem.Stats after = system.stats();
            double seconds = run.measureSeconds();
            long[] waitedTicks = made.latencies();
            notes.add(String.format(
                    Locale.ROOT,
                    "- changes, %d walkers, %s, %s: %d sites; %.0f block changes seen /s,"
                            + " %.0f sections built /s; owed to build mean %.1f / max %d; an ordinary change built after"
                            + " p50 %d / p99 %d / max %d ticks (%d measured, %d not within 20 s, %d where nothing is"
                            + " built); coarse cells made %.2f s; searches a move %.2f",
                    crowd.size(),
                    run.band().label(),
                    run.label(),
                    made.siteCount(),
                    (after.changesSeen() - statsBefore.changesSeen()) / seconds,
                    (after.builds() - statsBefore.builds()) / seconds,
                    owedSum / Math.max(1.0, serverTicks.size()),
                    owedMax,
                    at(waitedTicks, 0.5),
                    at(waitedTicks, 0.99),
                    waitedTicks.length == 0 ? 0 : waitedTicks[waitedTicks.length - 1],
                    waitedTicks.length,
                    made.gaveUp(),
                    made.untracked(),
                    (after.regionMakeNanos() - statsBefore.regionMakeNanos()) / 1e9,
                    searchNanos.size() / Math.max(1.0, asked)));
        }

        private void answered(NavPathQuery query, NavPathfinder.Result result, long nanos, int waitedTicks) {
            searchNanos.add(nanos);
            waited.add(waitedTicks);
            nodes.add(result.path() == null ? 0 : result.path().explored());
            switch (result.status()) {
                case SUCCESS -> statuses[0]++;
                case PARTIAL -> statuses[1]++;
                default -> statuses[2]++;
            }
            int uses = result.uses();
            int way;
            if ((uses & NavPathfinder.USED_UNBUILT) != 0) {
                way = 5;
                byWay[3].add(nanos);
            } else if ((uses & NavPathfinder.USED_COARSE) != 0) {
                way = 4;
                byWay[2].add(nanos);
            } else if ((uses & NavPathfinder.USED_CORRIDOR) != 0) {
                way = 3;
                byWay[1].add(nanos);
            } else if ((uses & NavPathfinder.USED_NEAREST) != 0) {
                way = 2;
            } else if ((uses & NavPathfinder.USED_PROVEN_UNREACHABLE) != 0) {
                way = 1;
            } else {
                way = 0;
                byWay[0].add(nanos);
            }
            ways[way]++;
        }

        void moveDone(Walker walker, PathFollowingResult result, long nowTick, boolean stuck) {
            stuckMoves += stuck ? 1 : 0;
            switch (result.code()) {
                case SUCCESS -> {
                    done[0]++;
                    double took = (nowTick - walker.sentAt) / 20.0;
                    if (took > 0) {
                        approach.add(walker.startDistance / took);
                    }
                }
                case BLOCKED -> done[1]++;
                default -> done[2]++;
            }
        }

        private void report(NavigationSystem system, long wall, int waitingAtEnd) {
            double seconds = run.measureSeconds();
            long searches = searchNanos.size();
            long[] search = sorted(searchNanos);
            long[] node = sorted(nodes);
            long[] wait = sorted(waited);
            long[] server = sorted(serverTicks);
            long workerNanos = Arrays.stream(search).sum() + system.buildNanosTotal() - buildBefore;
            int threads = Math.max(1, NavWorkers.threads());
            double busy = workerNanos / (double) (wall * threads);
            String row = String.format(
                    Locale.ROOT,
                    "| %s | %s | %.1f | %.1f | %d / %d | %.2f / %.2f / %.1f | %d / %d"
                            + " | %s | %s | %d / %d / %d | %.1f / %.1f / %.1f / %.1f | %.2f | %.0f%% of %d | %d / %d / %d"
                            + " / %d | %.2f | %d |\n",
                    run.band().label(),
                    run.label(),
                    asked / seconds,
                    searches / seconds,
                    at(wait, 0.5),
                    at(wait, 0.99),
                    at(search, 0.5) / 1e6,
                    at(search, 0.99) / 1e6,
                    (search.length == 0 ? 0 : search[search.length - 1]) / 1e6,
                    at(node, 0.5),
                    at(node, 0.99),
                    shares(ways, searches),
                    wayTimes(),
                    statuses[0],
                    statuses[1],
                    statuses[2],
                    mean(server) / 1e6,
                    at(server, 0.5) / 1e6,
                    at(server, 0.99) / 1e6,
                    (server.length == 0 ? 0 : server[server.length - 1]) / 1e6,
                    (system.tickNanosTotal() - navBefore) / 1e6 / Math.max(1, server.length),
                    busy * 100,
                    threads,
                    done[0],
                    done[1],
                    done[2],
                    stuckMoves,
                    approach.median(),
                    waitingAtEnd);
            write(row);
            noteCoarse(
                    system,
                    crowd.size() + " walkers, " + run.band().label() + ", region graph "
                            + run.label()
                            + String.format(
                                    Locale.ROOT,
                                    ", %d sections built over the run",
                                    system.stats().builds() - buildsAtStart));
            say.accept("nav bench " + crowd.size() + " × " + run.band().label()
                    + (run.regionGraph() ? "" : " (no region" + " graph)") + ": "
                    + String.format(
                            Locale.ROOT,
                            "%.0f searches/s, p50 %.2f ms, tick %.1f ms",
                            searches / seconds,
                            at(search, 0.5) / 1e6,
                            mean(server) / 1e6));
        }

        private String wayTimes() {
            StringBuilder s = new StringBuilder();
            for (int i = 0; i < byWay.length; i++) {
                long[] sorted = sorted(byWay[i]);
                s.append(i == 0 ? "" : " / ")
                        .append(sorted.length == 0 ? "–" : String.format(Locale.ROOT, "%.2f", at(sorted, 0.5) / 1e6));
            }
            return s.toString();
        }
    }

    /**
     * <b>Navigation over the whole area</b>, for {@link LongWays}: an invoker at its middle reaching its corners from the
     * world's floor to its top, waited for until every section is built and the hierarchy made over them all — then what
     * it takes, as {@link Grow} reports it.
     */
    private final class BuildAll implements Step {
        private final int settleTicks;
        private int waited;
        private long began;

        BuildAll(int settleSeconds) {
            this.settleTicks = settleSeconds * 20;
        }

        @Override
        public boolean tick(long lastTickNanos) {
            NavigationSystem system = NavigationSystem.of(level);
            if (wholeArea == null) {
                double half = (level.getMaxBuildHeight() - level.getMinBuildHeight()) / 2.0;
                double reach = Math.sqrt(2.0 * radius * radius + half * half) + 16;
                wholeArea = NavInvoker.at(
                        new Vec3(centerX + 0.5, level.getMinBuildHeight() + half, centerZ + 0.5), reach, reach);
                system.addInvoker(wholeArea);
                began = System.nanoTime();
                return false;
            }
            waited++;
            boolean built = waited > 100 && system.buildsOwed() == 0 && system.isHierarchySettled();
            if (waited % 200 == 0) {
                say.accept("nav bench: building the area, " + system.buildsOwed() + " sections owed");
            }
            if (!built && waited < settleTicks) {
                return false;
            }
            NavigationSystem.Stats stats = system.stats();
            write(heap());
            write(account(system.heapAccount()));
            write(splits(system.regionSplitReasons()));
            write(String.format(
                    Locale.ROOT,
                    "%n### the whole area%n%nnavigation over it %s in %.1f s: %d sections with"
                            + " cells, %d cells (%.1f s of the workers' time); coarser levels: %d cells made, %.1f s,"
                            + " %.0f µs each%n",
                    built ? "built" : "NOT all built",
                    (System.nanoTime() - began) / 1e9,
                    stats.withCells(),
                    stats.cells(),
                    system.buildNanosTotal() / 1e9,
                    stats.regionCellsMade(),
                    stats.regionMakeNanos() / 1e9,
                    stats.regionMakeNanos() / 1e3 / Math.max(1, stats.regionCellsMade())));
            write(String.format(Locale.ROOT, "%n%s%n%s%n", LongWays.HEAD, LongWays.RULE));
            return true;
        }
    }

    /**
     * <b>Long ways through built ground</b> ({@link BuildAll}), a band at a time: pairs of places on open ground a band
     * apart, each a way there is — the search alone found it, nodes enough — asked for again as a move asks, with the
     * default budget, the region graph on and off; each twice round, the second timed. Found whole, how long a search
     * took and how many nodes, how much dearer the way than the cheapest, and what answered.
     */
    private final class LongWays implements Step {
        static final String HEAD =
                "| band | ways (places tried) | region graph | found whole | search p50/p90/p99/max (ms)"
                        + " | nodes p50/p99 | dearer than the cheapest, mean/worst | corridor / of it coarse / legs / had again |"
                        + " shown out of reach or gone for the nearest (each wrong) |";
        static final String RULE = "|---|---|---|---|---|---|---|---|---|";
        /** Finding ways is the search alone with nodes enough: this long of a tick at most, then the next. */
        private static final long FINDING_NANOS = 250_000_000L;

        private static final NavQueryFilter ENOUGH =
                NavQueryFilter.defaults().toBuilder().maxSearchNodes(1 << 22).build();
        private final Band band;
        private final int pairs;
        private final List<NavPathQuery> ways = new ArrayList<>();
        private final DoubleList cheapest = new DoubleList();
        private int tries;

        LongWays(Band band, int pairs) {
            this.band = band;
            this.pairs = pairs;
        }

        @Override
        public boolean tick(long lastTickNanos) {
            NavigationSystem system = NavigationSystem.of(level);
            long begin = System.nanoTime();
            regionGraph(false);
            while (ways.size() < pairs && tries < pairs * 40 && System.nanoTime() - begin < FINDING_NANOS) {
                tries++;
                int x = centerX - radius + random.nextInt(2 * radius + 1);
                int z = centerZ - radius + random.nextInt(2 * radius + 1);
                int y = ground(x, z);
                if (y == Integer.MIN_VALUE) {
                    continue;
                }
                Vec3 to = target(x + 0.5, z + 0.5, band);
                if (to == null) {
                    continue;
                }
                NavPathQuery query = NavPathQuery.of(NavAgent.HUMANOID, x + 0.5, y, z + 0.5, to.x, to.y, to.z);
                NavPathfinder.Result truth = system.findPathSync(query.withFilter(ENOUGH));
                if (truth.status() == NavPathfinder.Status.SUCCESS) {
                    ways.add(query);
                    cheapest.add(truth.path().cost());
                }
            }
            if (ways.size() < pairs && tries < pairs * 40) {
                return false;
            }
            // the rounds, each asked of the workers as a move asks and waited for: the region graph on, first and again
            // once what the first asked for is made (the coarser levels are made where searches ask); then off, a
            // round to warm and one measured
            if (round == null) {
                round = new Round(true, "on, asked first");
                round.ask(system);
                return false;
            }
            if (!round.done()) {
                return false;
            }
            if (round.label.endsWith("first")) {
                round.write();
                if (!system.isHierarchySettled()) {
                    return false;
                }
                round = new Round(true, "on, asked again");
                round.ask(system);
                return false;
            }
            if (round.label.endsWith("again")) {
                round.write();
                noteCoarse(system, "long ways, " + band.label());
                round = new Round(false, "off, warming");
                round.ask(system);
                return false;
            }
            if (round.label.endsWith("warming")) {
                round = new Round(false, "off");
                round.ask(system);
                return false;
            }
            round.write();
            system.setQueryRecorder(null);
            return true;
        }

        @Nullable
        private Round round;

        /** One round of the ways, asked of the workers at once, answered over the next ticks. */
        private final class Round {
            final boolean graph;
            final String label;
            private final java.util.Map<NavPathQuery, Integer> index = new java.util.IdentityHashMap<>();
            private final LongArrayList nanos = new LongArrayList();
            private final LongArrayList nodes = new LongArrayList();
            private final long[] uses = new long[4];
            private int answered;
            private int found;
            private double dearer;
            private double worst;
            private boolean written;

            Round(boolean graph, String label) {
                this.graph = graph;
                this.label = label;
            }

            private long buildsAtAsk;
            private long tickAtAsk;
            private long buildsAtDone = -1;
            private long tickAtDone;

            void ask(NavigationSystem system) {
                buildsAtAsk = system.stats().builds();
                tickAtAsk = level.getGameTime();
                regionGraph(graph);
                system.setQueryRecorder(this::answered);
                for (int i = 0; i < ways.size(); i++) {
                    index.put(ways.get(i), i);
                    system.findPathAsync(ways.get(i), (id, result) -> {});
                }
            }

            boolean done() {
                if (answered >= ways.size() && buildsAtDone < 0) {
                    NavigationSystem system = NavigationSystem.of(level);
                    buildsAtDone = system.stats().builds();
                    tickAtDone = level.getGameTime();
                }
                return answered >= ways.size();
            }

            private void answered(NavPathQuery query, NavPathfinder.Result result, long took, int waited) {
                Integer i = index.get(query);
                if (i == null) {
                    return;
                }
                answered++;
                nanos.add(took);
                nodes.add(result.path() == null ? 0 : result.path().explored());
                if (result.status() == NavPathfinder.Status.SUCCESS) {
                    found++;
                    double ratio = result.path().cost() / cheapest.get(i);
                    dearer += ratio;
                    worst = Math.max(worst, ratio);
                }
                int used = result.uses();
                uses[0] += (used & NavPathfinder.USED_CORRIDOR) != 0 ? 1 : 0;
                uses[1] += (used & NavPathfinder.USED_COARSE) != 0 ? 1 : 0;
                uses[2] += (used & NavPathfinder.USED_LEGS) != 0 ? 1 : 0;
                uses[3] += (used & NavPathfinder.USED_AGAIN) != 0 ? 1 : 0;
                // every way here is one there is: shown out of reach, or gone for the nearest, is the graph wrong
                wrong += (used & (NavPathfinder.USED_PROVEN_UNREACHABLE | NavPathfinder.USED_NEAREST)) != 0 ? 1 : 0;
            }

            private int wrong;

            void write() {
                if (written) {
                    return;
                }
                written = true;
                long[] time = sorted(nanos);
                long[] count = sorted(nodes);
                int n = Math.max(1, ways.size());
                NavBench.this.write(String.format(
                        Locale.ROOT,
                        "| %s | %d (%d) | %s | %d (%.0f%%) | %.2f / %.2f / %.2f /"
                                + " %.2f | %d / %d | %.3f / %.3f | %.0f%% / %.0f%% / %.0f%% / %.0f%% | %d |%n",
                        band.label(),
                        ways.size(),
                        tries,
                        label,
                        found,
                        100.0 * found / n,
                        at(time, 0.5) / 1e6,
                        at(time, 0.9) / 1e6,
                        at(time, 0.99) / 1e6,
                        at(time, 1.0) / 1e6,
                        at(count, 0.5),
                        at(count, 0.99),
                        found == 0 ? 0 : dearer / found,
                        worst,
                        100.0 * uses[0] / n,
                        100.0 * uses[1] / n,
                        100.0 * uses[2] / n,
                        100.0 * uses[3] / n,
                        wrong));
                notes.add(String.format(
                        Locale.ROOT,
                        "- %s, %s: %d sections built while it was answered, over %d ticks",
                        band.label(),
                        label,
                        buildsAtDone - buildsAtAsk,
                        tickAtDone - tickAtAsk));
            }
        }
    }

    // ---- the walkers ----

    private final class Walker {
        final StudioLivingEntity body;

        @Nullable
        AIControllerComponent ai;

        @Nullable
        PathFollowingComponent following;

        @Nullable
        Vec3 target;

        double startDistance;
        long sentAt = -1;

        @Nullable
        Vec3 sentFrom;

        boolean moving;
        /** Whether it was asked yet if it can get anywhere ({@link Grow}). */
        boolean checked;
        /** A move that ended where it began: not sent again before this tick — else it asks for a search a tick. */
        long restUntil;

        @Nullable
        Measure listening;

        Walker(StudioLivingEntity body) {
            this.body = body;
        }

        boolean ready() {
            if (ai == null) {
                ai = NavBenchWalker.ai(body);
                following = NavBenchWalker.following(body);
                if (ai != null) {
                    ai.addMoveCompletedListener((id, result) -> {
                        moving = false;
                        long now = level.getGameTime();
                        boolean stuck = result.code() != PathFollowingResult.Code.SUCCESS
                                && sentFrom != null
                                && body.position().distanceTo(sentFrom) < 1.0;
                        if (stuck) {
                            restUntil = now + 40;
                        }
                        Measure measure = listening;
                        if (measure != null) {
                            measure.moveDone(this, result, now, stuck);
                        }
                    });
                }
            }
            return ai != null && following != null;
        }

        /** Free to be sent on — on the ground, a walker: one sent on in the air has no ground to search from. */
        boolean idle() {
            return ready()
                    && !moving
                    && body.isAlive()
                    && (FLIES || body.onGround())
                    && level.getGameTime() >= restUntil;
        }

        boolean send(Vec3 to, long nowTick) {
            AIControllerComponent controller = ai;
            if (controller == null) {
                return false;
            }
            target = to;
            startDistance = body.position().distanceTo(to);
            sentFrom = body.position();
            sentAt = nowTick;
            moving = true;
            if (!controller.moveToLocation(to, (float) ACCEPT).isSuccessful()) {
                moving = false;
                return false;
            }
            return true;
        }

        double distanceLeft() {
            return target == null ? 0 : body.position().distanceTo(target);
        }

        void stop() {
            if (ai != null && moving) {
                ai.stopMovement();
            }
            moving = false;
            target = null;
            sentAt = -1;
        }
    }

    // ---- places ----

    /** A place on open ground {@code band} away from the body, inside the area and loaded; null when none was found. */
    @Nullable
    private Vec3 target(StudioLivingEntity body, Band band) {
        return target(body.getX(), body.getZ(), band);
    }

    @Nullable
    private BlockPos probeSpot() {
        if (crowd.isEmpty()) {
            return null;
        }
        Walker walker = crowd.get(random.nextInt(crowd.size()));
        int x = (int) Math.floor(walker.body.getX()) + (4 + random.nextInt(9)) * (random.nextBoolean() ? 1 : -1);
        int z = (int) Math.floor(walker.body.getZ()) + (4 + random.nextInt(9)) * (random.nextBoolean() ? 1 : -1);
        int y = ground(x, z);
        return y == Integer.MIN_VALUE ? null : new BlockPos(x, y, z);
    }

    private List<BlockPos> siteSpots(int count) {
        List<BlockPos> spots = new ArrayList<>();
        for (int attempt = 0; attempt < count * 8 && spots.size() < count; attempt++) {
            BlockPos at = probeSpot();
            if (at != null && spots.stream().noneMatch(spot -> spot.closerThan(at, 24))) {
                spots.add(at);
            }
        }
        return spots;
    }

    /** {@link #target(StudioLivingEntity, Band)} from the column at ({@code bx}, {@code bz}). */
    @Nullable
    private Vec3 target(double bx, double bz, Band band) {
        for (int attempt = 0; attempt < 12; attempt++) {
            double distance = band.min + random.nextDouble() * (band.max - band.min);
            double angle = random.nextDouble() * Math.PI * 2;
            // shrink toward the band's near end until it lies inside the area
            for (int shrink = 0; shrink < 4; shrink++) {
                int x = (int) Math.floor(bx + Math.cos(angle) * distance);
                int z = (int) Math.floor(bz + Math.sin(angle) * distance);
                if (Math.abs(x - centerX) <= radius && Math.abs(z - centerZ) <= radius) {
                    int y = ground(x, z);
                    if (y != Integer.MIN_VALUE) {
                        // a flyer: half its places on the ground, half up in the air over it
                        int up = FLIES && random.nextBoolean() ? 2 + random.nextInt(FLY_UP_TO - 1) : 0;
                        return new Vec3(x + 0.5, y + up, z + 0.5);
                    }
                    break;
                }
                distance = band.min + (distance - band.min) * 0.5;
            }
        }
        return null;
    }

    /**
     * The height a body stands at on the column's ground — under any tree on it, a solid block under its feet, two blocks
     * of room over them, no fluid — or MIN_VALUE. ⚠️ Not the heightmap's top as it is: that leaves out the leaves but
     * not the logs, and stood on a log a walker is up a tree, or under the leaves in a gap it does not fit.
     */
    private int ground(int x, int z) {
        if (!level.hasChunk(x >> 4, z >> 4)) {
            return Integer.MIN_VALUE;
        }
        BlockPos.MutableBlockPos floor = new BlockPos.MutableBlockPos(
                x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1, z);
        while (floor.getY() > level.getMinBuildHeight()) {
            BlockState state = level.getBlockState(floor);
            if (!state.is(BlockTags.LOGS)
                    && !state.is(BlockTags.LEAVES)
                    && !state.getCollisionShape(level, floor).isEmpty()) {
                break;
            }
            floor.move(Direction.DOWN);
        }
        BlockState state = level.getBlockState(floor);
        if (floor.getY() <= level.getMinBuildHeight()
                || !state.getFluidState().isEmpty()
                || !state.isFaceSturdy(level, floor, Direction.UP)) {
            return Integer.MIN_VALUE;
        }
        for (int up = 1; up <= 2; up++) {
            BlockPos room = floor.above(up);
            BlockState there = level.getBlockState(room);
            if (!there.getCollisionShape(level, room).isEmpty()
                    || !there.getFluidState().isEmpty()) {
                return Integer.MIN_VALUE;
            }
        }
        return floor.getY() + 1;
    }

    // ---- the report ----

    private void header() {
        write(String.format(
                Locale.ROOT,
                "%n## nav bench %s%s%n%narea: %d blocks round (%d, %d) in %s, seed %d; %d"
                        + " worker thread(s); counts %s; %d runs a count%n",
                now(),
                FLIES ? " (flying)" : "",
                radius,
                centerX,
                centerZ,
                level.dimension().location(),
                level.getSeed(),
                NavWorkers.threads(),
                Arrays.toString(plan.counts),
                plan.runs.size()));
    }

    private void write(String text) {
        try {
            Files.createDirectories(out.getParent());
            Files.writeString(out, text, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            EntityStudio.LOGGER.warn("[es] nav bench could not write {}: {}", out, e.toString());
        }
        EntityStudio.LOGGER.info("[es] nav bench: {}", text.strip());
    }

    /** Navigation's heap, by part, and how many regions and edges make it. */
    private static String account(NavigationSystem.HeapAccount account) {
        long sections = Math.max(1, account.sectionsWithCells());
        StringBuilder coarse = new StringBuilder();
        for (int level = 2; level < account.coarse().length; level++) {
            coarse.append(level == 2 ? "" : " / ").append(account.coarse()[level] >> 20);
        }
        return String.format(
                Locale.ROOT,
                "%nnavigation on the heap: %d MiB — cells %d, regions %d, edges inside sections"
                        + " %d, edges between sections %d, coarser levels %s (levels 2–5) MiB; %d sections with cells: %.0f"
                        + " regions, %.0f edges inside and %.0f between a section (%.1f side tables), %.0f KiB a"
                        + " section; coarse: %d groups (%d of one group a level down), %d edges%n",
                account.total() >> 20,
                account.cells() >> 20,
                account.regions() >> 20,
                account.regionLinks() >> 20,
                account.sideLinks() >> 20,
                coarse,
                account.sectionsWithCells(),
                account.regionCount() / (double) sections,
                account.innerEdges() / (double) sections,
                account.sideEdges() / (double) sections,
                account.sideTables() / (double) sections,
                account.total() / 1024.0 / sections,
                account.coarseGroups(),
                account.coarseSingles(),
                account.coarseEdges());
    }

    /** {@link com.lowdragmc.entitystudio.core.navigation.NavRegionBuilder#splitReasons}, as shares. */
    private static String splits(long[] counts) {
        long pairs = Math.max(1, counts[0] + counts[1] + counts[2] + counts[3] + counts[4] + counts[5]);
        long regions = Math.max(1, counts[6] + counts[7] + counts[8] + counts[9]);
        return String.format(
                Locale.ROOT,
                "%nneighbouring cells (a column apart, floors within a block and a half): %d"
                        + " pairs — joined %.1f%%; apart by kind %.1f%%, area %.1f%%, headroom band %.1f%%, rise %.1f%%,"
                        + " otherwise %.1f%%; regions of one cell %.1f%%, 2–4 %.1f%%, 5–16 %.1f%%, more %.1f%%; the"
                        + " regions of one cell: something over the floor %.1f%%, a door or gate %.1f%%, a rung %.1f%%,"
                        + " no floor %.1f%%, deep water %.1f%%, ground under two blocks %.1f%%, ground with two %.1f%%%n",
                pairs,
                100.0 * counts[5] / pairs,
                100.0 * counts[0] / pairs,
                100.0 * counts[1] / pairs,
                100.0 * counts[2] / pairs,
                100.0 * counts[3] / pairs,
                100.0 * counts[4] / pairs,
                100.0 * counts[6] / regions,
                100.0 * counts[7] / regions,
                100.0 * counts[8] / regions,
                100.0 * counts[9] / regions,
                share(counts, 10),
                share(counts, 11),
                share(counts, 12),
                share(counts, 13),
                share(counts, 14),
                share(counts, 15),
                share(counts, 16));
    }

    /** Count {@code i}'s share of the regions of one cell, {@link #splits}' [10..16]. */
    private static double share(long[] counts, int i) {
        return 100.0 * counts[i] / Math.max(1, counts[6]);
    }

    /**
     * What the heap holds now, after a full collection: its size, and the classes taking the most of it — the JVM's own
     * class histogram ({@code jcmd GC.class_histogram}), asked of its diagnostic command bean, on this machine.
     */
    private static String heap() {
        StringBuilder s = new StringBuilder();
        try {
            javax.management.MBeanServer server = java.lang.management.ManagementFactory.getPlatformMBeanServer();
            String histogram = (String) server.invoke(
                    new javax.management.ObjectName("com.sun.management:type=DiagnosticCommand"),
                    "gcClassHistogram",
                    new Object[] {new String[0]},
                    new String[] {String[].class.getName()});
            Runtime runtime = Runtime.getRuntime();
            s.append(String.format(
                    Locale.ROOT,
                    "%nheap after a full collection: %d MiB used of %d MiB%n%n```%n",
                    (runtime.totalMemory() - runtime.freeMemory()) >> 20,
                    runtime.maxMemory() >> 20));
            String[] lines = histogram.split("\\R");
            for (int i = 0; i < Math.min(lines.length, 33); i++) {
                s.append(lines[i]).append('\n');
            }
            s.append("```\n");
        } catch (Exception e) {
            s.append("\n(no class histogram: ").append(e).append(")\n");
        }
        return s.toString();
    }

    private static String now() {
        return LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
    }

    private static void regionGraph(boolean on) {
        flag("navigation.useRegionGraph", on);
    }

    /** Sets server setting {@code path}, a switch, for the runs that follow. */
    private static void flag(String path, boolean on) {
        Object value = ESServerConfig.SPEC.getValues().get(path);
        if (value instanceof ModConfigSpec.BooleanValue flag) {
            flag.set(on);
        }
    }

    private static String shares(long[] counts, long total) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < counts.length; i++) {
            s.append(i == 0 ? "" : " / ")
                    .append(total == 0 ? "–" : String.format(Locale.ROOT, "%.0f%%", counts[i] * 100.0 / total));
        }
        return s.toString();
    }

    private static long[] sorted(LongArrayList values) {
        long[] array = values.toLongArray();
        Arrays.sort(array);
        return array;
    }

    private static long at(long[] sorted, double fraction) {
        return sorted.length == 0 ? 0 : sorted[Math.min(sorted.length - 1, (int) (sorted.length * fraction))];
    }

    private static double mean(long[] values) {
        return values.length == 0 ? 0 : Arrays.stream(values).average().orElse(0);
    }

    private static final class DoubleList {
        private double[] values = new double[64];
        private int size;

        void add(double value) {
            if (size == values.length) {
                values = Arrays.copyOf(values, size * 2);
            }
            values[size++] = value;
        }

        double get(int i) {
            return values[i];
        }

        double median() {
            if (size == 0) {
                return 0;
            }
            double[] sorted = Arrays.copyOf(values, size);
            Arrays.sort(sorted);
            return sorted[size / 2];
        }
    }
}
