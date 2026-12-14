package com.lowdragmc.entitystudio.mixin;

import com.lowdragmc.entitystudio.runtime.collision.BuildableSurfaces;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A block put against a buildable collider goes in front of it (doc 83). The cell clicked is the one behind the
 * surface, and vanilla puts a block into a clicked cell it may replace — air, grass, a layer of snow, a slab of its own
 * kind — instead of beside it.
 *
 * <p>Only the context a click makes ({@code BlockItem.useOn}); {@code BlockPlaceContext.at}, which scaffolding and
 * others make for a cell they mean to fill, is left alone.
 */
@Mixin(BlockPlaceContext.class)
public abstract class BlockPlaceContextMixin {

    @Shadow
    protected boolean replaceClicked;

    @Inject(method = "<init>(Lnet/minecraft/world/item/context/UseOnContext;)V", at = @At("RETURN"))
    private void entitystudio$besideSurface(UseOnContext context, CallbackInfo callback) {
        // this context's cell, not {@code context}'s: one already moved beside a block answers the cell beside
        BlockPlaceContext self = (BlockPlaceContext) (Object) this;
        if (replaceClicked
                && BuildableSurfaces.anywhere()
                && BuildableSurfaces.clicked(
                        self.getLevel(), self.getClickedPos(), self.getClickedFace(), self.getClickLocation())) {
            replaceClicked = false;
        }
    }
}
