package com.lowdragmc.entitystudio.runtime.ship;

import java.util.UUID;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/**
 * Blocks that move and turn as one: another mod's ship.
 *
 * <p>They stand in the level like any others, somewhere far off that the mod keeps for them, and are drawn and met
 * where the ship is. Its {@link Pose} takes a point among its blocks to where that is in the world, and back.
 */
public interface Ship {

    /**
     * Which one it is, the same number on both ends: {@link ChunkPos#asLong} of a chunk its blocks are kept in. More
     * than one number may name a ship ({@link Ships#of} finds it by any), so compare the ships, not these.
     */
    long key();

    /** Which one it is for good: kept when the level is saved, where {@link #key} may be another after. */
    UUID id();

    boolean isThere();

    /** Where it is, now. */
    Pose pose();

    /** Where it was a tick ago. */
    Pose lastPose();

    /** Where it is drawn {@code partialTick} of the way through a tick, on a client. */
    Pose drawnPose(float partialTick);

    /** The box round it in the world. */
    AABB bounds();

    interface Pose {

        /** Where in the world the point {@code among} its blocks is, written into it. */
        Vector3d toWorld(Vector3d among);

        /** Which point among its blocks is at {@code world}, written into it. */
        Vector3d toBlocks(Vector3d world);

        /** How it is turned. */
        Quaterniond rotation(Quaterniond dest);
    }
}
