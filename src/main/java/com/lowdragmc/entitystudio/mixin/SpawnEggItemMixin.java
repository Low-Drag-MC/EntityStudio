package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import com.lowdragmc.entitystudio.runtime.collision.BuildableSurfaces;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.context.UseOnContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * A spawn egg used on a buildable collider puts its creature in front of it (doc 83), as on a block. The cell clicked
 * is the empty one behind the surface, and vanilla spawns into a clicked cell nothing stands in.
 */
@Mixin(SpawnEggItem.class)
public abstract class SpawnEggItemMixin {

    @ModifyExpressionValue(
            method = "useOn",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/phys/shapes/VoxelShape;isEmpty()Z"))
    private boolean entitystudio$besideSurface(
            boolean empty,
            @Local(argsOnly = true) UseOnContext context,
            @Share("onSurface") LocalBooleanRef onSurface) {
        boolean clicked = empty
                && BuildableSurfaces.anywhere()
                && BuildableSurfaces.clicked(
                        context.getLevel(),
                        context.getClickedPos(),
                        context.getClickedFace(),
                        context.getClickLocation());
        onSurface.set(clicked);
        return empty && !clicked;
    }

    /**
     * Not moved down onto what is under it: vanilla drops a creature put on a block's top onto the collision below, and
     * a surface is not one, so it would sink into the model. It stands on the grid line the surface is nearest.
     */
    @ModifyArg(
            method = "useOn",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/EntityType;spawn(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/MobSpawnType;ZZ)Lnet/minecraft/world/entity/Entity;"),
            index = 5)
    private boolean entitystudio$standOnSurface(boolean offset, @Share("onSurface") LocalBooleanRef onSurface) {
        return offset && !onSurface.get();
    }
}
