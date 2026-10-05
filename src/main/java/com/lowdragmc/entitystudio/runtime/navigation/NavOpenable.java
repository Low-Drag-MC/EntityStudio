package com.lowdragmc.entitystudio.runtime.navigation;

import com.lowdragmc.entitystudio.core.navigation.NavArea;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * <b>A kind of block a body opens and goes through</b> — a door, a fence gate, an add-on's (doc 50 §5.10): which blocks
 * it is, whether one is open, whether a body opens it at all, which way it is gone through, how it opens and shuts,
 * and the area of opening it — what a body needs to, what it costs. Registered with {@link NavOpenables}.
 *
 * <p>Unreal has no doors: a smart link, a door area and a filter make one. This is what such a link would read — the
 * search plans the opening as a move of {@link #area}, and path following opens it with {@link #open}.
 */
public interface NavOpenable {

    /**
     * How a body goes through one: {@link #DOOR}, past a panel that takes 3/16 of the block across, open or shut, and
     * only by a body that passes doors; {@link #GATE}, through nothing at all once it is open, by anyone.
     */
    enum Passage {
        DOOR,
        GATE
    }

    /** Whether {@code state} is one of these. */
    boolean matches(BlockState state);

    Passage passage();

    boolean isOpen(BlockState state);

    /** Whether a body opens it at all — an iron door is opened by redstone, never by hand. */
    boolean opensByHand(BlockState state);

    /** The axis a body goes through it along. */
    Direction.Axis axis(BlockState state);

    /** Whether {@code state} is the upper half of one two blocks high — no body's feet are in it. */
    default boolean isUpper(BlockState state) {
        return false;
    }

    /**
     * The area of opening it — what a body needs to ({@link NavArea#requires}), what it costs; a kind of move walked
     * ({@link com.lowdragmc.entitystudio.core.navigation.NavAreas#isOpening}). The same one every time it is asked.
     */
    NavArea area();

    /** Opens the one at {@code pos} for {@code opener}; true when it is open now. */
    boolean open(Level level, BlockPos pos, BlockState state, Entity opener);

    /** Shuts the one at {@code pos} behind {@code closer}. */
    void close(Level level, BlockPos pos, BlockState state, Entity closer);
}
