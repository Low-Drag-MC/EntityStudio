package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.lowdragmc.entitystudio.runtime.collision.BuildableSurfaces;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * An item's own look stops at a buildable collider (doc 83): a bucket, a boat, a lily pad, a bottle look for themselves
 * ({@code getPlayerPOVHitResult}) rather than at the crosshair, and would reach through the surface to the ground
 * behind it. Stopped as a miss, not met as a face: water poured on a surface runs through it, which no collider stops.
 */
@Mixin(Item.class)
public abstract class ItemLookMixin {

    @ModifyReturnValue(method = "getPlayerPOVHitResult", at = @At("RETURN"))
    private static BlockHitResult entitystudio$stopAtSurface(
            BlockHitResult vanilla, @Local(argsOnly = true) Player player) {
        if (!BuildableSurfaces.anywhere()) {
            return vanilla;
        }
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getViewVector(1f).scale(player.blockInteractionRange()));
        return (BlockHitResult) BuildableSurfaces.aim(player, eye, end, vanilla, false);
    }
}
