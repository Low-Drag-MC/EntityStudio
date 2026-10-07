package com.lowdragmc.entitystudio.runtime.collision;

import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * <b>Whether an eye sees a point</b>: no block's collision shape between them — vanilla's
 * {@code LivingEntity.hasLineOfSight}, {@code ClipContext.Block.COLLIDER} without fluids, so glass and leaves hide and
 * water does not. Blocks not loaded are air ({@link LoadedBlocks}).
 *
 * <p>One rule for the attack windows' "the attacker could see what it struck" (doc 32 §7) and for perception's sight
 * (doc 50 §6), so a wall that hides a body from one hides it from the other.
 */
public final class LineOfSight {

    /**
     * How far short of the point a wall may be and still not count — a body standing against a wall is seen on its own
     * surface, a hair in front of the block's.
     */
    public static final double SLACK = 0.1;

    private LineOfSight() {
    }

    /** Whether no block stands between {@code from} and {@code to}, short of the last {@link #SLACK}. */
    public static boolean clear(Level level, Vec3 from, Vec3 to) {
        double length = from.distanceTo(to);
        if (length < 1.0E-6) {
            return true;
        }
        BlockHitResult wall = new LoadedBlocks(level).clip(from, to);
        return wall.getType() != HitResult.Type.BLOCK || from.distanceTo(wall.getLocation()) >= length - SLACK;
    }
}
