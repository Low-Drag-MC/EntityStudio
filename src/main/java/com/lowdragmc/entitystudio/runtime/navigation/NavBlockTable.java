package com.lowdragmc.entitystudio.runtime.navigation;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.navigation.NavBlockInfo;
import com.lowdragmc.entitystudio.core.navigation.NavEntryProfiles;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.BambooSaplingBlock;
import net.minecraft.world.level.block.BambooStalkBlock;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CactusBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.HoneyBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.PointedDripstoneBlock;
import net.minecraft.world.level.block.PowderSnowBlock;
import net.minecraft.world.level.block.ScaffoldingBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.WebBlock;
import net.minecraft.world.level.block.WitherRoseBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.piston.MovingPistonBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.PathTypeCache;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * <b>Every block state's {@link NavBlockInfo}</b> — layer L0 of doc 50 §4.2, worked out once and kept
 * on the states themselves ({@link NavStateInfo}).
 *
 * <h2>When</h2>
 *
 * <p>On every server data load ({@link TagsUpdatedEvent}), never at bootstrap: several kinds are tag
 * questions (climbable, fences, walls, fire), and tags are bound only once data is loaded. Lithium
 * 1.21.1 ships its own per-state pathing cache switched off for exactly this — it is built before the
 * tags are. A reload ({@code /reload}) builds a new table with a new {@link #generation()}, and every
 * section built from the old one is rebuilt.
 *
 * <h2>Vanilla's semantics, a mod's blocks for free</h2>
 *
 * <p>Classes and tags decide the vanilla blocks. For the rest the table asks what vanilla itself asks:
 * the NeoForge path type hooks, through the same classification vanilla's pathfinder runs
 * ({@code WalkNodeEvaluator.getPathTypeFromState}, reached through {@link PathTypeCache} so no access
 * transformer is needed), with no mob — vanilla passes none either. A mod that tells vanilla its block
 * burns, or hurts, or is a fence, has told us too.
 *
 * <p>⚠️ A block that answers differently in different places cannot be in a per-state table. Its
 * class overriding a hook, or a dynamic shape this table does not special-case, marks it
 * {@link NavBlockInfo#DYNAMIC}; its positions are worked out where they are ({@link #computeAt}),
 * on the server thread, when their section is copied. The vanilla dynamic shapes are all special-cased
 * here — none of them needs that.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class NavBlockTable {

    private static volatile NavBlockTable current;
    private static int lastGeneration;
    /**
     * What {@link #computeAt} classifies through — one, since it only ever runs on the server thread, and a
     * {@link PathTypeCache} is 48 KiB of arrays. Invalidated at the position before every use.
     */
    private static final PathTypeCache AT_POSITION = new PathTypeCache();

    private final int generation;
    private final NavEntryProfiles profiles;
    private final int states;
    private final int colliding;
    private final int dynamic;
    private final long buildNanos;

    private NavBlockTable(int generation, NavEntryProfiles profiles, int states, int colliding, int dynamic,
                          long buildNanos) {
        this.generation = generation;
        this.profiles = profiles;
        this.states = states;
        this.colliding = colliding;
        this.dynamic = dynamic;
        this.buildNanos = buildNanos;
    }

    /** The table in use, or null before the first data load. */
    @Nullable
    public static NavBlockTable current() {
        return current;
    }

    /** {@code state}'s info, as the current table worked it out. */
    public static long info(BlockState state) {
        return ((NavStateInfo) state).entitystudio$navInfo();
    }

    public int generation() {
        return generation;
    }

    public NavEntryProfiles profiles() {
        return profiles;
    }

    public int states() {
        return states;
    }

    public int colliding() {
        return colliding;
    }

    public int dynamic() {
        return dynamic;
    }

    public long buildNanos() {
        return buildNanos;
    }

    @SubscribeEvent
    public static void onTagsUpdated(TagsUpdatedEvent event) {
        if (event.getUpdateCause() == TagsUpdatedEvent.UpdateCause.SERVER_DATA_LOAD) {
            rebuild();
        }
    }

    /**
     * <b>Works out every state again</b> and tells every level's navigation that its sections are stale.
     *
     * <p>On the server thread. A state's field is written before the new table is published, and a
     * build is handed to a worker only after that, so a worker never reads a field the table it carries
     * did not write — and a build that was already running carries the old generation and is thrown away.
     */
    public static synchronized NavBlockTable rebuild() {
        long start = System.nanoTime();
        NavEntryProfiles.Interner interner = new NavEntryProfiles.Interner();
        Probe probe = new Probe();
        PathTypeCache pathTypes = new PathTypeCache();
        Map<Class<?>, Boolean> hooked = new HashMap<>();
        int count = 0;
        int colliding = 0;
        int dynamic = 0;
        for (BlockState state : Block.BLOCK_STATE_REGISTRY) {
            probe.state = state;
            long info = compute(state, probe, BlockPos.ZERO, pathTypes, interner);
            if (isDynamic(state, hooked)) {
                info |= NavBlockInfo.DYNAMIC;
                dynamic++;
            }
            ((NavStateInfo) state).entitystudio$setNavInfo(info);
            count++;
            if (NavBlockInfo.has(info, NavBlockInfo.COLLIDES)) {
                colliding++;
            }
        }
        int generation = ++lastGeneration;
        NavBlockTable table = new NavBlockTable(generation, interner.build(), count, colliding, dynamic,
                System.nanoTime() - start);
        current = table;
        EntityStudio.LOGGER.info("[es] navigation block table: {} states, {} collide, {} dynamic, {} entry profiles,"
                        + " built in {} ms", count, colliding, dynamic, table.profiles.size(),
                table.buildNanos / 1_000_000);
        NavigationSystem.blockTableChanged();
        return table;
    }

    /**
     * <b>A {@link NavBlockInfo#DYNAMIC} block's info at its position</b> — on the server thread, from the
     * live level, when its section is copied. Profiles are not worked out for these (they would need a
     * new table); such a block's top counts as flat.
     */
    public static long computeAt(BlockGetter level, BlockPos pos, BlockState state) {
        long info;
        try {
            info = compute(state, level, pos, AT_POSITION, null);
        } catch (RuntimeException e) {
            // a hook that cannot answer here: solid is the answer that never sends anyone through it
            info = NavBlockInfo.of(NavBlockInfo.SOLID, 16, 0) | NavBlockInfo.COLLIDES | NavBlockInfo.FULL;
        }
        return info & ~NavBlockInfo.DYNAMIC;
    }

    static long compute(BlockState state, BlockGetter level, BlockPos pos, PathTypeCache pathTypes,
                        @Nullable NavEntryProfiles.Interner interner) {
        Block block = state.getBlock();
        VoxelShape shape = shapeOf(state, level, pos);
        boolean collides = !shape.isEmpty();
        int top = 0;
        int bottom = 0;
        if (collides) {
            top = (int) Math.ceil(shape.max(Direction.Axis.Y) * 16 - 1.0E-4);
            bottom = (int) Math.floor(shape.min(Direction.Axis.Y) * 16 + 1.0E-4);
        }
        // what vanilla's pathfinder makes of it, hooks included and no mob — as vanilla asks
        pathTypes.invalidate(pos);
        PathType raw;
        try {
            raw = pathTypes.getOrCompute(level, pos);
        } catch (RuntimeException e) {
            raw = collides ? PathType.BLOCKED : PathType.OPEN;
        }

        int kind;
        long info = 0;
        if (state.isAir()) {
            kind = NavBlockInfo.AIR;
        } else if (block instanceof DoorBlock door) {
            kind = NavBlockInfo.DOOR;
            info = NavBlockInfo.withFacing(info, state.getValue(DoorBlock.FACING).get2DDataValue());
            if (state.getValue(DoorBlock.OPEN)) {
                info |= NavBlockInfo.OPEN;
            }
            if (state.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER) {
                info |= NavBlockInfo.UPPER;
            }
            if (state.getValue(DoorBlock.HINGE) == DoorHingeSide.RIGHT) {
                info |= NavBlockInfo.HINGE_RIGHT;
            }
            if (door.type().canOpenByHand()) {
                info |= NavBlockInfo.BY_HAND;
            }
        } else if (block instanceof FenceGateBlock) {
            kind = NavBlockInfo.GATE;
            info = NavBlockInfo.withFacing(info, state.getValue(FenceGateBlock.FACING).get2DDataValue());
            if (state.getValue(FenceGateBlock.OPEN)) {
                info |= NavBlockInfo.OPEN;
            }
        } else if (block instanceof TrapDoorBlock) {
            kind = NavBlockInfo.TRAPDOOR;
            info = NavBlockInfo.withFacing(info, state.getValue(TrapDoorBlock.FACING).get2DDataValue());
            if (state.getValue(TrapDoorBlock.OPEN)) {
                info |= NavBlockInfo.OPEN;
            }
            if (state.getValue(TrapDoorBlock.HALF) == Half.TOP) {
                info |= NavBlockInfo.UPPER;
            }
        } else if (block instanceof ScaffoldingBlock) {
            kind = NavBlockInfo.SCAFFOLDING;
        } else if (state.is(BlockTags.CLIMBABLE) || isLadder(state, level, pos)) {
            kind = NavBlockInfo.CLIMBABLE;
        } else if (block instanceof PowderSnowBlock || raw == PathType.POWDER_SNOW) {
            kind = NavBlockInfo.POWDER_SNOW;
        } else if (block instanceof WebBlock) {
            kind = NavBlockInfo.COBWEB;
        } else if (block instanceof HoneyBlock || raw == PathType.STICKY_HONEY) {
            kind = NavBlockInfo.HONEY;
        } else if (NodeEvaluator.isBurningBlock(state) || raw == PathType.DAMAGE_FIRE) {
            kind = NavBlockInfo.BURNING;
        } else if (block instanceof CactusBlock || block instanceof SweetBerryBushBlock
                || raw == PathType.DAMAGE_OTHER) {
            kind = NavBlockInfo.DAMAGING;
        } else if (block instanceof WitherRoseBlock || block instanceof PointedDripstoneBlock
                || raw == PathType.DAMAGE_CAUTIOUS) {
            kind = NavBlockInfo.CAUTIOUS;
        } else if (block instanceof BaseRailBlock || raw == PathType.RAIL || raw == PathType.UNPASSABLE_RAIL) {
            kind = NavBlockInfo.RAIL;
        } else if (block instanceof LeavesBlock || raw == PathType.LEAVES) {
            kind = NavBlockInfo.LEAVES;
        } else if (state.is(BlockTags.FENCES) || state.is(BlockTags.WALLS) || raw == PathType.FENCE) {
            kind = NavBlockInfo.FENCE;
        } else {
            kind = collides ? NavBlockInfo.SOLID : NavBlockInfo.PLANT;
        }
        info |= NavBlockInfo.of(kind, top, bottom);
        if (collides) {
            info |= NavBlockInfo.COLLIDES;
            if (Block.isShapeFullBlock(shape)) {
                info |= NavBlockInfo.FULL;
            }
        }

        FluidState fluid = state.getFluidState();
        int fluidKind = NavBlockInfo.FLUID_NONE;
        if (!fluid.isEmpty()) {
            fluidKind = fluid.is(FluidTags.LAVA) || raw == PathType.LAVA
                    ? NavBlockInfo.FLUID_LAVA : NavBlockInfo.FLUID_WATER;
            info = NavBlockInfo.withFluid(info, fluidKind, Math.round(fluid.getOwnHeight() * 16f));
        }

        info = NavBlockInfo.withDanger(info, dangerOf(state, level, pos, kind, fluidKind, raw));
        info = NavBlockInfo.withSpeed(info, speedOf(state, block));
        if (collides && interner != null) {
            info = NavBlockInfo.withProfile(info, interner.intern(NavEntryProfiles.profileOf(topsOf(shape))));
        }
        return info;
    }

    /**
     * The collision shape a body meets here, with nothing standing in it — and the special cases.
     *
     * <p>⚠️ A moving piston's shape lives in its block entity, which a table has none of: it is solid
     * here, which is what it is for the tick or two it exists. Scaffolding answers its stable top
     * (Minecraft's empty collision context counts as "above"), which is the floor a body stands on;
     * powder snow answers nothing, which is right — a body sinks into it.
     */
    private static VoxelShape shapeOf(BlockState state, BlockGetter level, BlockPos pos) {
        if (state.getBlock() instanceof MovingPistonBlock) {
            return Shapes.block();
        }
        try {
            return state.getCollisionShape(level, pos);
        } catch (RuntimeException e) {
            return Shapes.block();
        }
    }

    private static boolean isLadder(BlockState state, BlockGetter level, BlockPos pos) {
        if (!(level instanceof net.minecraft.world.level.LevelReader reader)) {
            return false;
        }
        try {
            return state.isLadder(reader, pos, null);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** How bad it is to be next to this, vanilla's {@code checkNeighbourBlocks} plus the hook. */
    private static int dangerOf(BlockState state, BlockGetter level, BlockPos pos, int kind, int fluidKind,
                                PathType raw) {
        int danger = NavBlockInfo.DANGER_NONE;
        if (kind == NavBlockInfo.BURNING || fluidKind == NavBlockInfo.FLUID_LAVA) {
            danger = NavBlockInfo.DANGER_FIRE;
        } else if (kind == NavBlockInfo.DAMAGING) {
            danger = NavBlockInfo.DANGER_OTHER;
        } else if (kind == NavBlockInfo.CAUTIOUS) {
            danger = NavBlockInfo.DANGER_CAUTIOUS;
        } else if (fluidKind == NavBlockInfo.FLUID_WATER) {
            danger = NavBlockInfo.DANGER_WATER;
        }
        PathType adjacent;
        try {
            adjacent = state.getAdjacentBlockPathType(level, pos, null, raw);
        } catch (RuntimeException e) {
            adjacent = null;
        }
        if (adjacent != null) {
            int hooked = switch (adjacent) {
                case DANGER_FIRE, DAMAGE_FIRE, LAVA -> NavBlockInfo.DANGER_FIRE;
                case DANGER_OTHER, DAMAGE_OTHER -> NavBlockInfo.DANGER_OTHER;
                case DAMAGE_CAUTIOUS -> NavBlockInfo.DANGER_CAUTIOUS;
                case WATER_BORDER, WATER -> NavBlockInfo.DANGER_WATER;
                default -> NavBlockInfo.DANGER_NONE;
            };
            danger = Math.max(danger, hooked);
        }
        return danger;
    }

    /**
     * What standing in or on this does to a body's speed: the block's own factor (soul sand, honey),
     * and what getting stuck in it does (a cobweb's 0.25, a berry bush's 0.8, powder snow's 0.9 —
     * {@code makeStuckInBlock} in their {@code entityInside}).
     */
    private static float speedOf(BlockState state, Block block) {
        if (block instanceof WebBlock) {
            return 0.25f;
        }
        if (block instanceof SweetBerryBushBlock) {
            return 0.8f;
        }
        if (block instanceof PowderSnowBlock) {
            return 0.9f;
        }
        return block.getSpeedFactor();
    }

    /** The shape's top height over each of 16 × 16 pixel columns, in sixteenths; −1 where it has none. */
    private static int[] topsOf(VoxelShape shape) {
        int[] tops = new int[256];
        Arrays.fill(tops, -1);
        for (AABB box : shape.toAabbs()) {
            int x0 = clamp((int) Math.floor(box.minX * 16 + 1.0E-4));
            int x1 = clamp((int) Math.ceil(box.maxX * 16 - 1.0E-4) - 1);
            int z0 = clamp((int) Math.floor(box.minZ * 16 + 1.0E-4));
            int z1 = clamp((int) Math.ceil(box.maxZ * 16 - 1.0E-4) - 1);
            int t = Math.max(0, (int) Math.ceil(box.maxY * 16 - 1.0E-4));
            for (int z = z0; z <= z1; z++) {
                for (int x = x0; x <= x1; x++) {
                    tops[z * 16 + x] = Math.max(tops[z * 16 + x], t);
                }
            }
        }
        return tops;
    }

    private static int clamp(int pixel) {
        return pixel < 0 ? 0 : Math.min(pixel, 15);
    }

    /**
     * Whether this state has to be worked out at its position.
     *
     * <p>A class that overrides one of the path type hooks may answer by position; so may a dynamic
     * shape. The vanilla dynamic shapes are all handled by state ({@link #shapeOf}); bamboo and pointed
     * dripstone only move sideways by a hash of their position, which changes nothing a 16³ table
     * records about them.
     */
    private static boolean isDynamic(BlockState state, Map<Class<?>, Boolean> hooked) {
        Block block = state.getBlock();
        if (block.hasDynamicShape() && !(block instanceof ScaffoldingBlock || block instanceof PowderSnowBlock
                || block instanceof PointedDripstoneBlock || block instanceof BambooStalkBlock
                || block instanceof BambooSaplingBlock || block instanceof MovingPistonBlock
                || block instanceof ShulkerBoxBlock)) {
            return true;
        }
        return hooked.computeIfAbsent(block.getClass(), NavBlockTable::overridesPathHooks);
    }

    private static boolean overridesPathHooks(Class<?> type) {
        try {
            return declaredBelowExtension(type.getMethod("getBlockPathType", BlockState.class, BlockGetter.class,
                    BlockPos.class, net.minecraft.world.entity.Mob.class))
                    || declaredBelowExtension(type.getMethod("getAdjacentBlockPathType", BlockState.class,
                    BlockGetter.class, BlockPos.class, net.minecraft.world.entity.Mob.class, PathType.class))
                    || declaredBelowExtension(type.getMethod("isBurning", BlockState.class, BlockGetter.class,
                    BlockPos.class));
        } catch (NoSuchMethodException e) {
            return false;
        }
    }

    private static boolean declaredBelowExtension(java.lang.reflect.Method method) {
        return !method.getDeclaringClass().isInterface();
    }

    /** One block at the origin and air everywhere else: what a state is on its own. */
    private static final class Probe implements BlockGetter {
        BlockState state = Blocks.AIR.defaultBlockState();

        @Nullable
        @Override
        public BlockEntity getBlockEntity(BlockPos pos) {
            return null;
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            return pos.equals(BlockPos.ZERO) ? state : Blocks.AIR.defaultBlockState();
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            return getBlockState(pos).getFluidState();
        }

        @Override
        public int getHeight() {
            return 384;
        }

        @Override
        public int getMinBuildHeight() {
            return -64;
        }
    }
}
