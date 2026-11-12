package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.EntityStudio;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * <b>What one collision world did</b> — {@code /es collision stats} (doc 41 §13.3): its volumes by
 * state, and the last whole tick's work.
 *
 * <p>Counted where the work happens — a transform written, a query into the world, a scan of the
 * level's entities for bodies, an overlap begun or ended — and rolled over at the start of the
 * level's tick, so a reading is always one complete tick rather than whatever part of the current
 * one has run.
 *
 * <p>⚠️ Written by the level's own thread, read by whoever runs the command: in single player the
 * server thread reads the client's. A number a tick stale is the price, and it is a debug readout.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class CollisionStats {

    int transforms;
    int queries;
    long queryNanos;
    int bodyScans;
    int overlapsBegun;
    int overlapsEnded;

    private volatile Tick last = Tick.NONE;

    /** One whole tick of a world's work. */
    public record Tick(
            int transforms, int queries, long queryNanos, int bodyScans, int overlapsBegun, int overlapsEnded) {
        static final Tick NONE = new Tick(0, 0, 0L, 0, 0, 0);
    }

    /** The last whole tick. */
    public Tick last() {
        return last;
    }

    /** A level's last whole tick; nothing, for a level nothing has placed a volume in. */
    public static Tick last(Level level) {
        CollisionWorld world = CollisionWorld.existing(level);
        return world == null ? Tick.NONE : world.stats().last();
    }

    void roll() {
        last = new Tick(transforms, queries, queryNanos, bodyScans, overlapsBegun, overlapsEnded);
        transforms = 0;
        queries = 0;
        queryNanos = 0L;
        bodyScans = 0;
        overlapsBegun = 0;
        overlapsEnded = 0;
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Pre event) {
        CollisionWorld world = CollisionWorld.existing(event.getLevel());
        if (world != null) {
            world.stats().roll();
        }
    }

    /** One line per world this machine holds — both sides in single player, the server's alone on a dedicated one. */
    public static List<String> report() {
        List<String> lines = new ArrayList<>();
        for (CollisionWorld world : CollisionWorld.all()) {
            CollisionWorld.Census census = world.census();
            Tick tick = world.stats().last();
            lines.add(String.format(
                    Locale.ROOT,
                    "[%s] %s: %d volumes — %d in the world (%d with overlap events), %d off | last tick: "
                            + "%d transforms, %d queries (%.3f ms), %d body scans, %d overlaps begun, %d ended",
                    world.level().isClientSide() ? "client" : "server",
                    world.level().dimension().location(),
                    census.volumes(),
                    census.inWorld(),
                    census.withOverlapEvents(),
                    census.off(),
                    tick.transforms(),
                    tick.queries(),
                    tick.queryNanos() / 1.0E6,
                    tick.bodyScans(),
                    tick.overlapsBegun(),
                    tick.overlapsEnded()));
        }
        return lines;
    }
}
