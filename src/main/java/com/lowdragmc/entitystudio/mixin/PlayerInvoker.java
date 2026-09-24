package com.lowdragmc.entitystudio.mixin;

import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * The part of {@code Player.maybeBackOffFromEdge} a turned body's sweep asks itself (doc 43, R9.5):
 * whether the player is keeping to the ground — sneaking, for vanilla's players.
 */
@Mixin(Player.class)
public interface PlayerInvoker {

    @Invoker("isStayingOnGroundSurface")
    boolean entitystudio$isStayingOnGroundSurface();
}
