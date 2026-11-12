package com.lowdragmc.entitystudio.runtime.navigation;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.navigation.NavAgent;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * <b>Doors and gates, as a body going through them uses them</b> (doc 50 §5.3, §5.5, §5.10): whatever opens as the
 * block table in use has it ({@link NavBlockTable#openableOf}, the openables the search planned with) — opened as its
 * {@link NavOpenable} opens it, closed behind as a villager closes them — and the clear middle of an open doorway
 * found from the block itself.
 *
 * <p>An openable that throws — an add-on's mistake, or a class its optional dependency did not bring — is said in the
 * log once, with where it threw, and taken as shut: its own blocks are, not the server's tick.
 */
public final class NavDoors {

    private NavDoors() {}

    /** Whether {@code state} is something a body opens and goes through — what a path's door points are. */
    public static boolean isDoorway(BlockState state) {
        return NavBlockTable.openableOf(state) != null;
    }

    /** Whether {@code state} is one gone through past a panel — a door, whose clear middle is off its column's. */
    public static boolean isDoor(BlockState state) {
        NavOpenable openable = NavBlockTable.openableOf(state);
        if (openable == null) {
            return false;
        }
        try {
            return openable.passage() == NavOpenable.Passage.DOOR;
        } catch (Exception | LinkageError e) {
            threw(openable, e);
            return false;
        }
    }

    /**
     * <b>Opens the door or gate at {@code pos}</b> for {@code opener}, if it opens by hand and {@code agent} can do
     * what opening it needs ({@link NavOpenable#area}'s {@link com.lowdragmc.entitystudio.core.navigation.NavArea#requires
     * requires}): as its {@link NavOpenable} opens one. True when it is open now.
     */
    public static boolean open(Level level, BlockPos pos, Entity opener, NavAgent agent) {
        BlockState state = level.getBlockState(pos);
        NavOpenable openable = NavBlockTable.openableOf(state);
        if (openable == null) {
            return false;
        }
        try {
            if (openable.isOpen(state)) {
                return true;
            }
            return openable.opensByHand(state)
                    && agent.canAll(openable.area().requires())
                    && openable.open(level, pos, state, opener);
        } catch (Exception | LinkageError e) {
            threw(openable, e);
            return false;
        }
    }

    /** <b>Closes the door or gate at {@code pos}</b> — one a hand opens; an iron door is left alone. */
    public static void close(Level level, BlockPos pos, Entity closer) {
        BlockState state = level.getBlockState(pos);
        NavOpenable openable = NavBlockTable.openableOf(state);
        if (openable == null) {
            return;
        }
        try {
            if (openable.isOpen(state) && openable.opensByHand(state)) {
                openable.close(level, pos, state, closer);
            }
        } catch (Exception | LinkageError e) {
            threw(openable, e);
        }
    }

    /** An openable that threw, said once per class and exception, with where it threw. */
    private static void threw(NavOpenable openable, Throwable e) {
        String key = "nav-openable-" + openable.getClass().getName() + "-"
                + e.getClass().getName();
        if (!WarnOnce.said(key)) {
            WarnOnce.warn(
                    key,
                    "navigation openable {} threw; what it is to open is taken as shut",
                    openable.getClass().getName());
            EntityStudio.LOGGER.warn("[es] where it threw", e);
        }
    }

    /**
     * Whether a living body other than {@code self} is in the doorway at {@code pos}, or about to be — vanilla's
     * {@code areOtherMobsComingThroughDoor}, by where they are rather than where their paths go.
     */
    public static boolean othersInDoorway(Level level, BlockPos pos, Entity self) {
        AABB doorway = new AABB(pos).inflate(0.5, 0, 0.5).expandTowards(0, 1, 0);
        List<LivingEntity> near = level.getEntitiesOfClass(
                LivingEntity.class, doorway, other -> other != self && other.isAlive() && !other.isSpectator());
        return !near.isEmpty();
    }

    /**
     * <b>How far the clear middle of the doorway at {@code pos} is from its column's middle</b>, across a body going
     * through it along {@code along} — read from the block's collision shape as it is now (doc 50 §5.3: an open door's
     * panel lies along one side, and the 13/16 left is 3/32 off the middle). The widest stretch across the column that
     * nothing collides with; 0 when nothing does (an open gate) or everything does (a shut door).
     */
    public static double gapOffset(Level level, BlockPos pos, Entity body, Direction.Axis along) {
        BlockState state = level.getBlockState(pos);
        VoxelShape shape = state.getCollisionShape(level, pos, CollisionContext.of(body));
        if (shape.isEmpty()) {
            return 0.0;
        }
        Direction.Axis across = along == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X;
        // the parts of [0, 1] across that some box covers, and the widest stretch left between them
        List<AABB> boxes = shape.toAabbs();
        double bestFrom = 0.0;
        double bestTo = 0.0;
        double from = 0.0;
        while (from < 1.0) {
            double blockedTo = -1.0;
            double nextBlock = 1.0;
            for (AABB box : boxes) {
                double min = across == Direction.Axis.X ? box.minX : box.minZ;
                double max = across == Direction.Axis.X ? box.maxX : box.maxZ;
                if (min <= from + 1.0E-7 && max > from) {
                    blockedTo = Math.max(blockedTo, max);
                } else if (min > from) {
                    nextBlock = Math.min(nextBlock, min);
                }
            }
            if (blockedTo > from) {
                from = blockedTo;
                continue;
            }
            if (nextBlock - from > bestTo - bestFrom) {
                bestFrom = from;
                bestTo = nextBlock;
            }
            from = nextBlock;
        }
        if (bestTo - bestFrom <= 1.0E-6) {
            return 0.0;
        }
        return (bestFrom + bestTo) / 2.0 - 0.5;
    }
}
