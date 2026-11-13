package com.lowdragmc.entitystudio.runtime.navigation.bench;

import com.lowdragmc.entitystudio.core.navigation.NavSection;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationSystem;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;

/**
 * Blocks changed round the crowd during a run, for the bench's churn runs (doc 50 §5.16.10): what a world does to the
 * ground that a bench of standing ground leaves out.
 *
 * <ul>
 *   <li>Sites (runs with sites only), one kind each in turn: a piston's two blocks there and gone every two ticks, as a
 *       redstone clock drives one; a door opened and shut every ten; a water source set down and taken up, its water
 *       running out and back; and a 12 × 3 × 12 block of stone filled and cleared, as an explosion or an edit does.</li>
 *   <li>Probes (every run of a churn plan, with sites or none): one block set down and taken up again, away from the
 *       sites, every two seconds a probe — how long an ordinary change waits to be built, with the sites and
 *       without.</li>
 * </ul>
 *
 * <p>Only ever on air, and put back when the run ends. Server thread.
 */
final class NavBenchChanges {

    enum Kind {
        PISTON,
        DOOR,
        WATER,
        MASS
    }

    private record Site(Kind kind, BlockPos at, List<BlockPos> blocks, int phase) {}

    /** A probe's change, waiting for its section to be published at least as new as the change. */
    private record Waiting(long key, long stamped, long since, boolean measured) {}

    private static final int PROBES = 16;
    private static final int PROBE_PERIOD = 40;
    private static final int PROBE_HELD = 20;
    /** How near a site a probe is not set, blocks: past the sections a site's changes touch. */
    private static final int PROBE_CLEAR = 32;

    private static final int GIVE_UP = 400;
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private final ServerLevel level;
    private final NavigationSystem system;
    private final List<Site> sites = new ArrayList<>();
    private final Supplier<BlockPos> probeSpot;
    /** Everything changed, and what it was. */
    private final Map<BlockPos, BlockState> before = new LinkedHashMap<>();

    private final List<BlockPos> probesUp = new ArrayList<>();
    private final List<Waiting> waiting = new ArrayList<>();
    private final LongArrayList latencies = new LongArrayList();
    private int ticks;
    private int gaveUp;
    private int untracked;

    NavBenchChanges(ServerLevel level, List<BlockPos> siteSpots, Supplier<BlockPos> probeSpot) {
        this.level = level;
        this.system = NavigationSystem.of(level);
        this.probeSpot = probeSpot;
        Kind[] kinds = Kind.values();
        for (BlockPos at : siteSpots) {
            Kind kind = kinds[sites.size() % kinds.length];
            List<BlockPos> blocks = blocksOf(kind, at);
            if (!blocks.isEmpty()) {
                sites.add(new Site(kind, at, blocks, sites.size() * 13));
            }
        }
    }

    int siteCount() {
        return sites.size();
    }

    /** One tick: the sites, and the probes — their latencies counted only while {@code measuring}. */
    void tick(boolean measuring) {
        ticks++;
        for (Site site : sites) {
            tickSite(site);
        }
        long now = level.getGameTime();
        if (ticks % PROBE_PERIOD == 0) {
            for (int i = 0; i < PROBES; i++) {
                BlockPos at = probeSpot.get();
                if (at != null && level.getBlockState(at).isAir() && !nearSite(at) && !occupied(List.of(at))) {
                    change(at, Blocks.COBBLESTONE.defaultBlockState(), measuring, now);
                    probesUp.add(at);
                }
            }
        } else if (ticks % PROBE_PERIOD == PROBE_HELD) {
            for (BlockPos at : probesUp) {
                change(at, before.getOrDefault(at, Blocks.AIR.defaultBlockState()), measuring, now);
            }
            probesUp.clear();
        }
        for (Iterator<Waiting> it = waiting.iterator(); it.hasNext(); ) {
            Waiting probe = it.next();
            NavSection published = system.section(probe.key);
            if (published != null && published.version() >= probe.stamped) {
                if (probe.measured) {
                    latencies.add(now - probe.since);
                }
                it.remove();
            } else if (now - probe.since > GIVE_UP) {
                gaveUp += probe.measured ? 1 : 0;
                it.remove();
            }
        }
    }

    private void change(BlockPos at, BlockState to, boolean measuring, long now) {
        before.putIfAbsent(at.immutable(), level.getBlockState(at));
        level.setBlock(at, to, FLAGS);
        long key = NavSection.key(at.getX() >> 4, at.getY() >> 4, at.getZ() >> 4);
        long stamped = system.version(key);
        if (stamped < 0) {
            untracked += measuring ? 1 : 0;
            return;
        }
        waiting.add(new Waiting(key, stamped, now, measuring));
    }

    /** Ticks each measured probe change waited until its section was published with it, sorted. */
    long[] latencies() {
        long[] sorted = latencies.toLongArray();
        Arrays.sort(sorted);
        return sorted;
    }

    /** Measured probe changes not published within {@link #GIVE_UP} ticks. */
    int gaveUp() {
        return gaveUp;
    }

    /** Measured probe changes where no section is tracked, so nothing to wait for. */
    int untracked() {
        return untracked;
    }

    void restore() {
        for (Map.Entry<BlockPos, BlockState> entry : before.entrySet()) {
            boolean fluid = !level.getBlockState(entry.getKey()).getFluidState().isEmpty();
            level.setBlock(entry.getKey(), entry.getValue(), fluid ? Block.UPDATE_ALL : FLAGS);
        }
        before.clear();
        probesUp.clear();
        waiting.clear();
    }

    private boolean nearSite(BlockPos at) {
        for (Site site : sites) {
            if (site.at.closerThan(at, PROBE_CLEAR)) {
                return true;
            }
        }
        return false;
    }

    // ---- the sites ----

    /** The blocks site {@code kind} at feet height {@code at} changes — air all of them — or none, when there is no room. */
    private List<BlockPos> blocksOf(Kind kind, BlockPos at) {
        List<BlockPos> blocks = new ArrayList<>();
        switch (kind) {
            case PISTON, DOOR -> {
                blocks.add(at);
                blocks.add(at.above());
            }
            case WATER -> blocks.add(at);
            case MASS -> {
                for (int dx = 0; dx < 12; dx++) {
                    for (int dz = 0; dz < 12; dz++) {
                        for (int dy = 0; dy < 3; dy++) {
                            BlockPos pos = at.offset(dx, dy, dz);
                            if (level.getBlockState(pos).isAir()) {
                                blocks.add(pos);
                            }
                        }
                    }
                }
                return blocks;
            }
        }
        for (BlockPos pos : blocks) {
            if (!level.getBlockState(pos).isAir()) {
                return List.of();
            }
        }
        return blocks;
    }

    private void tickSite(Site site) {
        int t = ticks + site.phase;
        switch (site.kind) {
            case PISTON -> {
                if (t % 2 == 0) {
                    boolean up = (t / 2) % 2 == 0;
                    if (up && occupied(site.blocks)) {
                        return;
                    }
                    BlockState to = up ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState();
                    for (BlockPos pos : site.blocks) {
                        set(pos, to, FLAGS);
                    }
                }
            }
            case DOOR -> {
                if (t % 10 == 0) {
                    boolean open = (t / 10) % 2 == 1;
                    BlockState lower = Blocks.OAK_DOOR
                            .defaultBlockState()
                            .setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER)
                            .setValue(DoorBlock.OPEN, open);
                    set(site.blocks.get(0), lower, FLAGS);
                    set(site.blocks.get(1), lower.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), FLAGS);
                }
            }
            case WATER -> {
                // set down, the water runs out by itself; taken up, it runs back
                if (t % 100 == 0) {
                    set(site.blocks.get(0), Blocks.WATER.defaultBlockState(), Block.UPDATE_ALL);
                } else if (t % 100 == 60) {
                    set(site.blocks.get(0), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                }
            }
            case MASS -> {
                if (t % 200 == 0 && !occupied(site.blocks) || t % 200 == 100) {
                    BlockState to = t % 200 == 0 ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState();
                    for (BlockPos pos : site.blocks) {
                        if (to.isAir() == level.getBlockState(pos).isAir()) {
                            continue;
                        }
                        set(pos, to, FLAGS);
                    }
                }
            }
        }
    }

    private void set(BlockPos at, BlockState to, int flags) {
        before.putIfAbsent(at, level.getBlockState(at));
        level.setBlock(at, to, flags);
    }

    /** Whether a living body is in {@code blocks}' box: stone set round one would smother it. */
    private boolean occupied(List<BlockPos> blocks) {
        AABB box = new AABB(blocks.getFirst());
        for (BlockPos pos : blocks) {
            box = box.minmax(new AABB(pos));
        }
        return !level.getEntitiesOfClass(LivingEntity.class, box, LivingEntity::isAlive)
                .isEmpty();
    }
}
