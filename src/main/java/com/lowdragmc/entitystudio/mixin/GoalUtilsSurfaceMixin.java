package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.lowdragmc.entitystudio.runtime.collision.BuildableSurfaces;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.util.GoalUtils;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A place a wandering creature picked inside a buildable collider is moved up out of it, as out of a block (doc 83
 * §17): {@code LandRandomPos} and the hovering and swimming ones ask this of each cell on the way up.
 */
@Mixin(GoalUtils.class)
public abstract class GoalUtilsSurfaceMixin {

    @ModifyReturnValue(method = "isSolid", at = @At("RETURN"))
    private static boolean entitystudio$surfaceIsSolid(
            boolean solid, @Local(argsOnly = true) PathfinderMob mob, @Local(argsOnly = true) BlockPos pos) {
        return solid || BuildableSurfaces.anywhere() && BuildableSurfaces.navSolid(mob.level(), pos);
    }
}
