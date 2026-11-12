package com.lowdragmc.entitystudio.runtime.navigation;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.navigation.NavArea;
import com.lowdragmc.entitystudio.core.navigation.NavAreas;
import com.lowdragmc.entitystudio.core.navigation.NavIds;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.gameevent.GameEvent;
import org.jetbrains.annotations.Nullable;

/**
 * The registry of {@link NavOpenable}s (doc 50 §5.10): the built-in doors and fence gates — every block of their
 * classes, a mod's included — then whatever an add-on registers. A block is the last registered one that matches it,
 * so an add-on's own openable wins over a built-in one for a block of a built-in's class.
 *
 * <p>A block table keeps the registry as it was when it was built ({@link NavBlockTable#openableOf}), and navigation —
 * the search, and path following opening doors — reads that: one registered later counts from the next data load
 * ({@code /reload}), for both at once. Registering an id twice gives back the first.
 */
public final class NavOpenables {

    private static final Map<String, NavOpenable> BY_ID = new ConcurrentHashMap<>();
    private static final List<Registered> ORDERED = new CopyOnWriteArrayList<>();
    /** The ids whose matcher threw, said in the log once each. */
    private static final Set<String> FAILED = ConcurrentHashMap.newKeySet();

    /**
     * Doors: opened by hand unless their block set says not (an iron door), with {@code DoorBlock.setOpen} — the
     * sound and the game event included — and shut the same way; vanilla's {@code canOpenDoors}.
     */
    public static final NavOpenable DOORS = register("entitystudio:doors", new NavOpenable() {
        @Override
        public boolean matches(BlockState state) {
            return state.getBlock() instanceof DoorBlock;
        }

        @Override
        public Passage passage() {
            return Passage.DOOR;
        }

        // a mod's door class missing a property is still a door, with the property's usual value
        @Override
        public boolean isOpen(BlockState state) {
            return state.getOptionalValue(DoorBlock.OPEN).orElse(false);
        }

        @Override
        public boolean opensByHand(BlockState state) {
            return ((DoorBlock) state.getBlock()).type().canOpenByHand();
        }

        @Override
        public Direction.Axis axis(BlockState state) {
            return state.getOptionalValue(DoorBlock.FACING)
                    .orElse(Direction.EAST)
                    .getAxis();
        }

        @Override
        public boolean isUpper(BlockState state) {
            return state.getOptionalValue(DoorBlock.HALF).orElse(DoubleBlockHalf.LOWER) == DoubleBlockHalf.UPPER;
        }

        @Override
        public NavArea area() {
            return NavAreas.DOOR;
        }

        @Override
        public boolean open(Level level, BlockPos pos, BlockState state, Entity opener) {
            ((DoorBlock) state.getBlock()).setOpen(opener, level, state, pos, true);
            return true;
        }

        @Override
        public void close(Level level, BlockPos pos, BlockState state, Entity closer) {
            ((DoorBlock) state.getBlock()).setOpen(closer, level, state, pos, false);
        }
    });

    /** Fence gates: opened as their {@code useWithoutItem} opens one, swung away from the body, and shut again. */
    public static final NavOpenable GATES = register("entitystudio:fence_gates", new NavOpenable() {
        @Override
        public boolean matches(BlockState state) {
            return state.getBlock() instanceof FenceGateBlock;
        }

        @Override
        public Passage passage() {
            return Passage.GATE;
        }

        @Override
        public boolean isOpen(BlockState state) {
            return state.getOptionalValue(FenceGateBlock.OPEN).orElse(false);
        }

        @Override
        public boolean opensByHand(BlockState state) {
            return true;
        }

        @Override
        public Direction.Axis axis(BlockState state) {
            return state.getOptionalValue(FenceGateBlock.FACING)
                    .orElse(Direction.EAST)
                    .getAxis();
        }

        @Override
        public NavArea area() {
            return NavAreas.GATE;
        }

        @Override
        public boolean open(Level level, BlockPos pos, BlockState state, Entity opener) {
            Direction facing = opener.getDirection();
            if (state.getValue(FenceGateBlock.FACING) == facing.getOpposite()) {
                state = state.setValue(FenceGateBlock.FACING, facing);
            }
            level.setBlock(pos, state.setValue(FenceGateBlock.OPEN, true), 10);
            level.playSound(
                    null,
                    pos,
                    ((FenceGateBlock) state.getBlock()).openSound,
                    SoundSource.BLOCKS,
                    1f,
                    level.getRandom().nextFloat() * 0.1f + 0.9f);
            level.gameEvent(opener, GameEvent.BLOCK_OPEN, pos);
            return true;
        }

        @Override
        public void close(Level level, BlockPos pos, BlockState state, Entity closer) {
            level.setBlock(pos, state.setValue(FenceGateBlock.OPEN, false), 10);
            level.playSound(
                    null,
                    pos,
                    ((FenceGateBlock) state.getBlock()).closeSound,
                    SoundSource.BLOCKS,
                    1f,
                    level.getRandom().nextFloat() * 0.1f + 0.9f);
            level.gameEvent(closer, GameEvent.BLOCK_CLOSE, pos);
        }
    });

    private NavOpenables() {}

    /**
     * Registers {@code openable} under {@code id}, or gives back the one already there. Match only your own blocks,
     * and register from common setup's {@code enqueueWork}: between two add-ons matching the same block, the later one
     * wins, and setup runs mods in parallel.
     *
     * @throws IllegalArgumentException for an id that is not {@code namespace:path}, or an area that opening one may
     *                                  not be ({@link NavAreas#isOpening}): ground, swimming, or one of the two
     *                                  situations
     */
    public static synchronized NavOpenable register(String id, NavOpenable openable) {
        NavOpenable existing = BY_ID.get(id);
        if (existing != null) {
            return existing;
        }
        if (!NavIds.valid(id)) {
            throw new IllegalArgumentException("navigation openable '" + id + "': not a namespace:path id");
        }
        NavArea area = openable.area();
        if (!NavAreas.isOpening(area)) {
            throw new IllegalArgumentException("navigation openable '" + id + "': its area " + area.id()
                    + " is not a kind of move walked through a door");
        }
        ORDERED.add(new Registered(id, openable));
        BY_ID.put(id, openable);
        return openable;
    }

    /** What {@code state} is, among every one registered now — see {@link #find(List, BlockState)}. */
    @Nullable
    public static NavOpenable find(BlockState state) {
        return find(ORDERED, state);
    }

    /**
     * What {@code state} is among {@code registered}: the last that matches it — or null for a block nobody opens.
     * A matcher that throws — a mistake, or a class an optional dependency did not bring ({@link LinkageError}) — is
     * taken not to match, said in the log once with where it threw: one add-on's mistake must not make every block
     * state it is asked about solid.
     */
    @Nullable
    static NavOpenable find(List<Registered> registered, BlockState state) {
        for (int i = registered.size() - 1; i >= 0; i--) {
            Registered entry = registered.get(i);
            try {
                if (entry.openable().matches(state)) {
                    return entry.openable();
                }
            } catch (Exception | LinkageError e) {
                if (FAILED.add(entry.id())) {
                    EntityStudio.LOGGER.warn(
                            "[es] navigation openable '{}' could not say whether {} is one; taken"
                                    + " as not, and said no more",
                            entry.id(),
                            state,
                            e);
                }
            }
        }
        return null;
    }

    /** Every one registered now, with its id, in registration order — what a block table keeps ({@link NavBlockTable}). */
    static List<Registered> registered() {
        return List.copyOf(ORDERED);
    }

    /** An openable and the id it was registered under. */
    record Registered(String id, NavOpenable openable) {}

    @Nullable
    public static NavOpenable byId(String id) {
        return BY_ID.get(id);
    }

    /** Every openable, in registration order — the built-in ones first. */
    public static List<NavOpenable> all() {
        return ORDERED.stream().map(Registered::openable).toList();
    }
}
