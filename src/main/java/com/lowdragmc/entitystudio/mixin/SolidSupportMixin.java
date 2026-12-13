package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.lowdragmc.entitystudio.runtime.collision.BuildableSurfaces;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.BannerBlock;
import net.minecraft.world.level.block.CakeBlock;
import net.minecraft.world.level.block.CandleCakeBlock;
import net.minecraft.world.level.block.CarpetBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.SupportType;
import net.minecraft.world.level.block.WallBannerBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Signs, banners, cakes and carpets on a buildable collider (doc 83). They ask whether what they stand on or hang from
 * is solid ({@code isSolid}) or there at all (a carpet: not air), which knows no place, rather than whether its face
 * is sturdy: asked here as a sturdy middle, as the rest are ({@code BlockStateSurfaceMixin}). A wall one hangs from the
 * cell behind it, a standing one stands on the one below.
 */
@Mixin({
    StandingSignBlock.class,
    WallSignBlock.class,
    BannerBlock.class,
    WallBannerBlock.class,
    CakeBlock.class,
    CandleCakeBlock.class,
    CarpetBlock.class
})
public abstract class SolidSupportMixin {

    @ModifyReturnValue(method = "canSurvive", at = @At("RETURN"))
    private boolean entitystudio$onSurface(
            boolean survives,
            @Local(argsOnly = true) BlockState state,
            @Local(argsOnly = true) LevelReader reader,
            @Local(argsOnly = true) BlockPos pos) {
        if (survives || !BuildableSurfaces.anywhere() || !(reader instanceof Level level)) {
            return survives;
        }
        Direction face = state.hasProperty(HorizontalDirectionalBlock.FACING)
                ? state.getValue(HorizontalDirectionalBlock.FACING)
                : Direction.UP;
        BlockPos support = pos.relative(face.getOpposite());
        return BuildableSurfaces.supports(level, support, face, SupportType.CENTER, level.getBlockState(support));
    }
}
