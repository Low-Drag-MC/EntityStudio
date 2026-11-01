package com.lowdragmc.entitystudio.runtime.navigation;

import com.lowdragmc.entitystudio.core.navigation.NavLink;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

import java.util.function.Consumer;

/**
 * <b>The links a kind of block makes</b> (doc 60 §3.2, §6 ③) — a mod's lift, teleporter or launch pad: put down, it has
 * its links; taken away, they go. Registered with {@link NavBlockLinks}, as a door is with {@link NavOpenables}. Asked
 * again whenever such a block is put down, changes or is taken away, as its chunk comes and goes — and whenever its mod
 * says ({@link NavigationSystem#refreshBlockLinks}), for links that follow something else: where a teleporter's pair is.
 */
public interface NavBlockLink {

    /** Whether blocks of {@code state} make links. Asked of every block that changes, and of loading chunks: be quick. */
    boolean matches(BlockState state);

    /**
     * The links the block of {@code state} at {@code pos} makes, in world coordinates, each to {@code out}. Server
     * thread; its block entity, if any, is in place.
     */
    void links(ServerLevel level, BlockPos pos, BlockState state, Consumer<NavLink> out);
}
