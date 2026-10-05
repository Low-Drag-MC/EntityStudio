package com.lowdragmc.entitystudio.runtime.navigation;

import com.lowdragmc.entitystudio.core.navigation.NavAgent;
import com.lowdragmc.entitystudio.core.navigation.NavCapabilities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.List;

/**
 * <b>Doors and gates, as a body going through them uses them</b> (doc 50 §5.3, §5.5): opened the way a hand opens
 * them, closed behind as a villager closes them, and the clear middle of an open doorway found from the door itself.
 */
public final class NavDoors {

    private NavDoors() {
    }

    /** Whether {@code state} is a door or a gate — what a path's door points are. */
    public static boolean isDoorway(BlockState state) {
        return state.getBlock() instanceof DoorBlock || state.getBlock() instanceof FenceGateBlock;
    }

    /** Whether the door or gate is open; anything else is open as far as this goes. */
    public static boolean isOpen(BlockState state) {
        if (state.getBlock() instanceof DoorBlock door) {
            return door.isOpen(state);
        }
        if (state.getBlock() instanceof FenceGateBlock) {
            return state.getValue(FenceGateBlock.OPEN);
        }
        return true;
    }

    /**
     * <b>Opens the door or gate at {@code pos}</b> for {@code opener}, if a body that can do {@code agent}'s opening
     * may: a wooden door ({@code canOpenByHand}) with {@link NavCapabilities#OPEN_DOORS}, a gate with
     * {@link NavCapabilities#OPEN_GATES}. A door with {@code DoorBlock.setOpen} — sound and game event included; a gate as
     * its {@code useWithoutItem} opens one, swung away from the body. True when it is open now.
     */
    public static boolean open(Level level, BlockPos pos, Entity opener, NavAgent agent) {
        BlockState state = level.getBlockState(pos);
        if (isOpen(state)) {
            return true;
        }
        if (state.getBlock() instanceof DoorBlock door) {
            if (!door.type().canOpenByHand() || !agent.can(NavCapabilities.OPEN_DOORS)) {
                return false;
            }
            door.setOpen(opener, level, state, pos, true);
            return true;
        }
        if (state.getBlock() instanceof FenceGateBlock gate) {
            if (!agent.can(NavCapabilities.OPEN_GATES)) {
                return false;
            }
            Direction facing = opener.getDirection();
            if (state.getValue(FenceGateBlock.FACING) == facing.getOpposite()) {
                state = state.setValue(FenceGateBlock.FACING, facing);
            }
            level.setBlock(pos, state.setValue(FenceGateBlock.OPEN, true), 10);
            level.playSound(null, pos, gate.openSound, SoundSource.BLOCKS, 1f, level.getRandom().nextFloat() * 0.1f + 0.9f);
            level.gameEvent(opener, GameEvent.BLOCK_OPEN, pos);
            return true;
        }
        return false;
    }

    /** <b>Closes the door or gate at {@code pos}</b> — a wooden door or any gate; an iron door is left alone. */
    public static void close(Level level, BlockPos pos, Entity closer) {
        BlockState state = level.getBlockState(pos);
        if (!isOpen(state)) {
            return;
        }
        if (state.getBlock() instanceof DoorBlock door) {
            if (door.type().canOpenByHand()) {
                door.setOpen(closer, level, state, pos, false);
            }
        } else if (state.getBlock() instanceof FenceGateBlock gate) {
            level.setBlock(pos, state.setValue(FenceGateBlock.OPEN, false), 10);
            level.playSound(null, pos, gate.closeSound, SoundSource.BLOCKS, 1f, level.getRandom().nextFloat() * 0.1f + 0.9f);
            level.gameEvent(closer, GameEvent.BLOCK_CLOSE, pos);
        }
    }

    /**
     * Whether a living body other than {@code self} is in the doorway at {@code pos}, or about to be — vanilla's
     * {@code areOtherMobsComingThroughDoor}, by where they are rather than where their paths go.
     */
    public static boolean othersInDoorway(Level level, BlockPos pos, Entity self) {
        AABB doorway = new AABB(pos).inflate(0.5, 0, 0.5).expandTowards(0, 1, 0);
        List<LivingEntity> near = level.getEntitiesOfClass(LivingEntity.class, doorway, other -> other != self
                && other.isAlive() && !other.isSpectator());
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
