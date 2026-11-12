package com.lowdragmc.entitystudio.runtime.navigation;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.navigation.NavArea;
import com.lowdragmc.entitystudio.core.navigation.NavAreas;
import com.lowdragmc.entitystudio.core.navigation.NavBlockInfo;
import com.lowdragmc.entitystudio.core.navigation.NavEntryProfiles;
import com.lowdragmc.entitystudio.mixin.TrapDoorBlockAccessor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.BambooSaplingBlock;
import net.minecraft.world.level.block.BambooStalkBlock;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CactusBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.HoneyBlock;
import net.minecraft.world.level.block.LadderBlock;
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
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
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
import net.neoforged.neoforge.common.extensions.IBlockExtension;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
import org.jetbrains.annotations.Nullable;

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
 * <h2>⚠️ All or nothing</h2>
 *
 * <p>Every state is worked out first, into an array, each in its own try — a mod's hook that throws
 * gives its own state a conservative answer and nothing else. Only then are the states' fields written,
 * by a loop that calls nothing, and only then is the table published. A rebuild that failed half way
 * through would otherwise leave half the states new and half old under the old generation number, and
 * sections built from that mixture would pass every staleness check there is.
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
    /** What a state that could not be worked out is: solid, which never sends anybody through it. */
    private static final long CONSERVATIVE =
            NavBlockInfo.of(NavBlockInfo.SOLID, 16, 0) | NavBlockInfo.COLLIDES | NavBlockInfo.FULL;

    private final int generation;
    private final NavEntryProfiles profiles;
    private final Rules rules;
    private final int states;
    private final int colliding;
    private final int dynamic;
    private final int failed;
    private final long buildNanos;

    private NavBlockTable(
            int generation,
            NavEntryProfiles profiles,
            Rules rules,
            int states,
            int colliding,
            int dynamic,
            int failed,
            long buildNanos) {
        this.generation = generation;
        this.profiles = profiles;
        this.rules = rules;
        this.states = states;
        this.colliding = colliding;
        this.dynamic = dynamic;
        this.failed = failed;
        this.buildNanos = buildNanos;
    }

    /** A ground area and the block tag that gives it — {@link #tagOf}. */
    private record AreaTag(int area, TagKey<Block> tag) {}

    /**
     * What a table was built by, besides the blocks: the area tags and the openables registered then — kept, so a
     * block a dynamic shape makes worked out later ({@link #computeAt}), and a door path following opens
     * ({@link #openableOf}), are read by the same as the table was.
     */
    private record Rules(AreaTag[] areaTags, List<NavOpenables.Registered> openables) {}

    /**
     * <b>What opens {@code state}</b>, as the table in use has it (doc 50 §5.10) — the registry as it was when the table
     * was built, so path following opens a door by the same openable the search planned it with; the registry now,
     * before there is a table.
     */
    @Nullable
    public static NavOpenable openableOf(BlockState state) {
        NavBlockTable table = current;
        return table == null ? NavOpenables.find(state) : NavOpenables.find(table.rules.openables(), state);
    }

    /**
     * <b>The block tag that makes a block {@code area}</b>, where a body stands in it or on it (doc 50 §5.10):
     * {@code <namespace>:nav_area/<path>} — {@code entitystudio:nav_area/water}. A data pack fills it; read when the
     * table is built. Only ground is read this way: a move's or a situation's tag ({@link NavArea#isMove}), and the
     * default ground's, which every other area beats, are not.
     */
    public static TagKey<Block> tagOf(NavArea area) {
        return TagKey.create(Registries.BLOCK, ResourceLocation.parse(area.id()).withPrefix("nav_area/"));
    }

    /** Every ground area's tag, the highest {@link NavArea#priority} first — the first a state is in is its area. */
    private static AreaTag[] areaTags() {
        List<NavArea> ground = new ArrayList<>();
        for (NavArea area : NavAreas.all()) {
            if (!area.isMove() && area != NavAreas.DEFAULT) {
                ground.add(area);
            }
        }
        ground.sort(Comparator.comparingInt(NavArea::priority).reversed());
        AreaTag[] tags = new AreaTag[ground.size()];
        for (int i = 0; i < tags.length; i++) {
            tags[i] = new AreaTag(ground.get(i).index(), tagOf(ground.get(i)));
        }
        return tags;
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

    /** States whose classification threw and were made solid instead. */
    public int failed() {
        return failed;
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
     * <b>Works out every state again</b> and tells every level's navigation that its sections are stale. On
     * the server thread (or, before the first server tick, the thread loading the data).
     */
    public static synchronized NavBlockTable rebuild() {
        long start = System.nanoTime();
        NavEntryProfiles.Interner interner = new NavEntryProfiles.Interner();
        Rules rules = new Rules(areaTags(), NavOpenables.registered());
        Probe probe = new Probe();
        PathTypeCache pathTypes = new PathTypeCache();
        List<BlockState> states = new ArrayList<>();
        for (BlockState state : Block.BLOCK_STATE_REGISTRY) {
            states.add(state);
        }
        long[] infos = new long[states.size()];
        int colliding = 0;
        int dynamic = 0;
        int failed = 0;
        for (int i = 0; i < infos.length; i++) {
            BlockState state = states.get(i);
            long info;
            try {
                probe.state = state;
                info = compute(state, probe, BlockPos.ZERO, pathTypes, interner, rules);
                if (isDynamic(state)) {
                    info |= NavBlockInfo.DYNAMIC;
                }
            } catch (Throwable t) {
                // a mod's hook or state definition that cannot answer: its own state is solid, and that is all
                failed++;
                if (failed <= 5) {
                    EntityStudio.LOGGER.warn("[es] navigation could not classify {}: {}", state, t.toString());
                }
                info = CONSERVATIVE;
            }
            infos[i] = info;
            if (NavBlockInfo.has(info, NavBlockInfo.DYNAMIC)) {
                dynamic++;
            }
            if (NavBlockInfo.has(info, NavBlockInfo.COLLIDES)) {
                colliding++;
            }
        }
        // nothing below here calls out of this class: the states change together, or not at all
        for (int i = 0; i < infos.length; i++) {
            ((NavStateInfo) states.get(i)).entitystudio$setNavInfo(infos[i]);
        }
        int generation = ++lastGeneration;
        NavBlockTable table = new NavBlockTable(
                generation,
                interner.build(),
                rules,
                infos.length,
                colliding,
                dynamic,
                failed,
                System.nanoTime() - start);
        current = table;
        EntityStudio.LOGGER.info(
                "[es] navigation block table: {} states, {} collide, {} dynamic, {} failed,"
                        + " {} entry profiles, built in {} ms",
                infos.length,
                colliding,
                dynamic,
                failed,
                table.profiles.size(),
                table.buildNanos / 1_000_000);
        NavigationSystem.blockTableChanged();
        return table;
    }

    /**
     * <b>A {@link NavBlockInfo#DYNAMIC} block's info at its position</b> — on the server thread, when its
     * section is copied. {@code level} must answer only from what is loaded (a {@link LoadedLevelReader}): a
     * hook that reads a neighbour in a chunk that is not loaded must not load it.
     * Profiles are not worked out for these (they would need a new table); such a block's top counts as
     * flat.
     */
    public static long computeAt(BlockGetter level, BlockPos pos, BlockState state) {
        NavBlockTable table = current;
        long info;
        try {
            info = compute(
                    state,
                    level,
                    pos,
                    AT_POSITION,
                    null,
                    table == null ? new Rules(new AreaTag[0], NavOpenables.registered()) : table.rules);
        } catch (Throwable t) {
            info = CONSERVATIVE;
        }
        return info & ~NavBlockInfo.DYNAMIC;
    }

    static long compute(
            BlockState state,
            BlockGetter level,
            BlockPos pos,
            PathTypeCache pathTypes,
            @Nullable NavEntryProfiles.Interner interner,
            Rules rules) {
        AreaTag[] areaTags = rules.areaTags();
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
        // and the block's own hook alone, to tell "the hook says keep out" from vanilla's default reasoning
        PathType hook;
        try {
            hook = state.getBlockPathType(level, pos, null);
        } catch (RuntimeException e) {
            hook = null;
        }

        int kind;
        long info = 0;
        NavOpenable openable = state.isAir() ? null : NavOpenables.find(rules.openables(), state);
        if (state.isAir()) {
            kind = NavBlockInfo.AIR;
        } else if (openable != null) {
            // a door, a gate, an add-on's: what it is to a body going through it (doc 50 §5.10)
            kind = openable.passage() == NavOpenable.Passage.DOOR ? NavBlockInfo.DOOR : NavBlockInfo.GATE;
            // Minecraft's 2D data values: east (3) faces along x, south (0) along z — the axis is what is read
            info = NavBlockInfo.withFacing(info, openable.axis(state) == Direction.Axis.X ? 3 : 0);
            if (openable.isOpen(state)) {
                info |= NavBlockInfo.OPEN;
            }
            if (openable.isUpper(state)) {
                info |= NavBlockInfo.UPPER;
            }
            if (state.getOptionalValue(DoorBlock.HINGE).orElse(DoorHingeSide.LEFT) == DoorHingeSide.RIGHT) {
                info |= NavBlockInfo.HINGE_RIGHT;
            }
            if (openable.opensByHand(state)) {
                info |= NavBlockInfo.BY_HAND;
            }
            NavArea builtIn = openable.passage() == NavOpenable.Passage.DOOR ? NavAreas.DOOR : NavAreas.GATE;
            if (openable.area() != builtIn) {
                // the area of opening it, an add-on's: kept where a block's own area goes (NavSectionBuilder)
                info = NavBlockInfo.withArea(info, openable.area().index());
            }
        } else if (block instanceof TrapDoorBlock) {
            kind = NavBlockInfo.TRAPDOOR;
            info = facing(info, state);
            if (state.getOptionalValue(TrapDoorBlock.OPEN).orElse(false)) {
                info |= NavBlockInfo.OPEN;
            }
            if (state.getOptionalValue(TrapDoorBlock.HALF).orElse(Half.BOTTOM) == Half.TOP) {
                info |= NavBlockInfo.UPPER;
            }
            if (((TrapDoorBlockAccessor) block).entitystudio$type().canOpenByHand()) {
                info |= NavBlockInfo.BY_HAND;
            }
        } else if (block instanceof ScaffoldingBlock) {
            kind = NavBlockInfo.SCAFFOLDING;
        } else if (block instanceof LadderBlock) {
            kind = NavBlockInfo.CLIMBABLE;
            info = facing(info, state) | NavBlockInfo.LADDER;
        } else if (state.is(BlockTags.CLIMBABLE) || isLadderAt(state, level, pos)) {
            kind = NavBlockInfo.CLIMBABLE;
        } else if (block instanceof PowderSnowBlock || raw == PathType.POWDER_SNOW) {
            kind = NavBlockInfo.POWDER_SNOW;
        } else if (block instanceof WebBlock) {
            kind = NavBlockInfo.COBWEB;
        } else if (block instanceof HoneyBlock || raw == PathType.STICKY_HONEY) {
            kind = NavBlockInfo.HONEY;
        } else if (NodeEvaluator.isBurningBlock(state) || raw == PathType.DAMAGE_FIRE) {
            kind = NavBlockInfo.BURNING;
        } else if (block instanceof CactusBlock
                || block instanceof SweetBerryBushBlock
                || raw == PathType.DAMAGE_OTHER) {
            kind = NavBlockInfo.DAMAGING;
        } else if (block instanceof WitherRoseBlock
                || block instanceof PointedDripstoneBlock
                || raw == PathType.DAMAGE_CAUTIOUS) {
            kind = NavBlockInfo.CAUTIOUS;
        } else if (block instanceof BaseRailBlock || raw == PathType.RAIL || raw == PathType.UNPASSABLE_RAIL) {
            kind = NavBlockInfo.RAIL;
        } else if (block instanceof LeavesBlock || raw == PathType.LEAVES) {
            kind = NavBlockInfo.LEAVES;
        } else if (state.is(BlockTags.FENCES) || state.is(BlockTags.WALLS) || raw == PathType.FENCE) {
            kind = NavBlockInfo.FENCE;
        } else if (!collides && (hook == PathType.BLOCKED || hook == PathType.FENCE)) {
            // nothing to collide with, and its own hook says keep out all the same
            kind = NavBlockInfo.AVOID;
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
                    ? NavBlockInfo.FLUID_LAVA
                    : NavBlockInfo.FLUID_WATER;
            info = NavBlockInfo.withFluid(info, fluidKind, Math.round(fluid.getOwnHeight() * 16f));
        }

        info = NavBlockInfo.withDanger(info, dangerOf(state, level, pos, kind, fluidKind, raw));
        info = NavBlockInfo.withSpeed(info, speedOf(block));
        if (collides && interner != null) {
            info = NavBlockInfo.withProfile(info, interner.intern(NavEntryProfiles.profileOf(topsOf(shape))));
        }
        // a door's or gate's own area is the area of opening it: no ground for a tag to give
        for (int i = 0; openable == null && i < areaTags.length; i++) {
            if (state.is(areaTags[i].tag())) {
                info = NavBlockInfo.withArea(info, areaTags[i].area());
                break;
            }
        }
        return info;
    }

    /**
     * A mod's own ladder hook, asked where the block is. Only at a position — the hook takes a whole
     * {@link LevelReader}, which a state on its own has none of; a class with the hook is
     * {@link NavBlockInfo#DYNAMIC} for that reason, and its table value is what the default hook says.
     */
    private static boolean isLadderAt(BlockState state, BlockGetter level, BlockPos pos) {
        if ((HOOKS.get(state.getBlock().getClass()) & HOOK_LADDER) == 0 || !(level instanceof LevelReader reader)) {
            return false;
        }
        try {
            return state.isLadder(reader, pos, null);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** A horizontal facing, if the state has one; a state from a mod that dropped the property has none. */
    private static long facing(long info, BlockState state) {
        return state.getOptionalValue(BlockStateProperties.HORIZONTAL_FACING)
                .map(direction -> NavBlockInfo.withFacing(info, direction.get2DDataValue()))
                .orElse(info);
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

    /** How bad it is to be next to this, vanilla's {@code checkNeighbourBlocks} plus the hook. */
    private static int dangerOf(
            BlockState state, BlockGetter level, BlockPos pos, int kind, int fluidKind, PathType raw) {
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
            int hooked =
                    switch (adjacent) {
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
    private static float speedOf(Block block) {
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
    /**
     * Whether a block class answers one of the position-taking hooks itself, so its states are worked out
     * where they are. Vanilla has no such class (the trapdoor's ladder hook is the hatch rule); a test asks
     * this of classes that do.
     */
    public static boolean answersHooksItself(Class<? extends Block> type) {
        return HOOKS.get(type) != 0;
    }

    private static boolean isDynamic(BlockState state) {
        Block block = state.getBlock();
        if (block.hasDynamicShape()
                && !(block instanceof ScaffoldingBlock
                        || block instanceof PowderSnowBlock
                        || block instanceof PointedDripstoneBlock
                        || block instanceof BambooStalkBlock
                        || block instanceof BambooSaplingBlock
                        || block instanceof MovingPistonBlock
                        || block instanceof ShulkerBoxBlock)) {
            return true;
        }
        return HOOKS.get(block.getClass()) != 0;
    }

    private static final int HOOK_PATH_TYPE = 1;
    private static final int HOOK_ADJACENT = 1 << 1;
    private static final int HOOK_BURNING = 1 << 2;
    private static final int HOOK_LADDER = 1 << 3;

    /**
     * <b>Which of the position-taking hooks a block class answers itself</b>, worked out once per class.
     *
     * <p>A hook counts when the method a call would reach is not the extension's own default — a class
     * anywhere between the block and {@link IBlockExtension}, or a mod's interface with a default of its
     * own. Exact signatures, so a mod's unrelated overload of the same name does not count. The one
     * vanilla override, the trapdoor's ladder hook, is the hatch rule the section builder already knows.
     *
     * <p>⚠️ Looking a method up resolves every type in the class's method signatures; a mod class naming
     * a class its side does not have throws here though it works in play. Such a class counts as
     * answering nothing itself — its table value stands.
     */
    private static final ClassValue<Integer> HOOKS = new ClassValue<>() {
        @Override
        protected Integer computeValue(Class<?> type) {
            try {
                int hooks = 0;
                if (answers(type.getMethod(
                        "getBlockPathType", BlockState.class, BlockGetter.class, BlockPos.class, Mob.class))) {
                    hooks |= HOOK_PATH_TYPE;
                }
                if (answers(type.getMethod(
                        "getAdjacentBlockPathType",
                        BlockState.class,
                        BlockGetter.class,
                        BlockPos.class,
                        Mob.class,
                        PathType.class))) {
                    hooks |= HOOK_ADJACENT;
                }
                if (answers(type.getMethod("isBurning", BlockState.class, BlockGetter.class, BlockPos.class))) {
                    hooks |= HOOK_BURNING;
                }
                Method ladder = type.getMethod(
                        "isLadder", BlockState.class, LevelReader.class, BlockPos.class, LivingEntity.class);
                if (answers(ladder) && ladder.getDeclaringClass() != TrapDoorBlock.class) {
                    hooks |= HOOK_LADDER;
                }
                return hooks;
            } catch (NoSuchMethodException | LinkageError | SecurityException e) {
                EntityStudio.LOGGER.warn("[es] navigation could not inspect {}: {}", type.getName(), e.toString());
                return 0;
            }
        }

        private static boolean answers(Method method) {
            return method.getDeclaringClass() != IBlockExtension.class;
        }
    };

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
