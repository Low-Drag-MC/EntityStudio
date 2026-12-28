package com.lowdragmc.entitystudio.runtime.ship;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.minebox3d.mc.LevelThreads;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

/**
 * The level's {@link Ship}s, asked of the mod that has them; none without one. Everything of ours that reads the
 * level's blocks (a body's move, a trace, a line of sight) asks here for the ones that move.
 */
public final class Ships {

    /** The mod that has ships. Asked on the level's own thread. */
    public interface Source {

        /** Every ship whose {@link Ship#bounds} meet {@code box}. */
        void near(Level level, AABB box, Consumer<Ship> out);

        /** The ship whose blocks are kept in this chunk; null for the world's own. */
        @Nullable
        Ship holding(Level level, int chunkX, int chunkZ);
    }

    private static final String SABLE = "sable";

    @Nullable
    private static volatile Source source;

    private Ships() {}

    /** Finds the mod that has ships. Once, both ends, from common setup. */
    public static void install() {
        if (!ModList.get().isLoaded(SABLE)) {
            return;
        }
        try {
            Class.forName("com.lowdragmc.entitystudio.runtime.ship.sable.SableShips")
                    .getMethod("install")
                    .invoke(null);
        } catch (ReflectiveOperationException | LinkageError e) {
            EntityStudio.LOGGER.warn(
                    "Sable is installed and not one this knows: bodies a mover moves do not stand on its ships, and "
                            + "attacks go through them",
                    e);
        }
    }

    /** Has {@code ships} answer from now on; null for none. */
    public static void setSource(@Nullable Source ships) {
        source = ships;
    }

    /** Whether there can be any at all. Without, everything here is this one read. */
    public static boolean any() {
        return source != null;
    }

    /** The mod to ask about {@code level} from here: none off the level's own thread, where its ships are not to be read. */
    @Nullable
    private static Source asked(Level level) {
        Source ships = source;
        return ships != null && LevelThreads.isLevelThread(level) ? ships : null;
    }

    /** Those whose bounds meet {@code box}. */
    public static List<Ship> near(Level level, AABB box) {
        Source ships = asked(level);
        if (ships == null) {
            return List.of();
        }
        List<Ship> found = new ArrayList<>(1);
        ships.near(level, box, found::add);
        return found;
    }

    /** The ship {@code key} names ({@link Ship#key}), or null when it is not there. */
    @Nullable
    public static Ship of(Level level, long key) {
        Source ships = asked(level);
        return ships == null ? null : ships.holding(level, ChunkPos.getX(key), ChunkPos.getZ(key));
    }

    /** The ship {@code at} is among the blocks of; null for a place in the world. */
    @Nullable
    public static Ship holding(Level level, Vec3 at) {
        Source ships = asked(level);
        return ships == null
                ? null
                : ships.holding(level, SectionPos.posToSectionCoord(at.x), SectionPos.posToSectionCoord(at.z));
    }

    /**
     * {@code at}, or where that is in the world when it is among a ship's blocks: Minecraft's own clip, with a ship mod
     * in, answers a ship it met with the place among its blocks.
     */
    public static Vec3 inWorld(Level level, Vec3 at) {
        Ship ship = holding(level, at);
        return ship == null ? at : toWorld(ship.pose(), at);
    }

    /** {@link #inWorld}, for a clip made while a frame is drawn: where that is drawn. */
    public static Vec3 inFrame(Level level, Vec3 at, float partialTick) {
        Ship ship = holding(level, at);
        return ship == null ? at : toWorld(ship.drawnPose(partialTick), at);
    }

    /**
     * Where the block that fills a point of the world stands: the world's own there, or, where that has only air, a
     * ship's among its blocks.
     */
    public static BlockPos blockAt(Level level, double x, double y, double z) {
        BlockPos own = BlockPos.containing(x, y, z);
        BlockPos among = blockAboard(level, x, y, z);
        return among == null ? own : among;
    }

    /** {@link #blockAt}'s, where it is a ship's; null where it is the world's own. */
    @Nullable
    public static BlockPos blockAboard(Level level, double x, double y, double z) {
        if (source == null || !level.getBlockState(BlockPos.containing(x, y, z)).isAir()) {
            return null;
        }
        Vector3d point = new Vector3d();
        for (Ship ship : near(level, new AABB(x, y, z, x, y, z).inflate(1.0E-3))) {
            ship.pose().toBlocks(point.set(x, y, z));
            BlockPos among = BlockPos.containing(point.x, point.y, point.z);
            if (!level.getBlockState(among).isAir()) {
                return among;
            }
        }
        return null;
    }

    public static Vec3 toWorld(Ship.Pose pose, Vec3 among) {
        Vector3d point = pose.toWorld(new Vector3d(among.x, among.y, among.z));
        return new Vec3(point.x, point.y, point.z);
    }

    public static Vec3 toBlocks(Ship.Pose pose, Vec3 world) {
        Vector3d point = pose.toBlocks(new Vector3d(world.x, world.y, world.z));
        return new Vec3(point.x, point.y, point.z);
    }
}
