package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.lowdragmc.entitystudio.runtime.collision.WeatherRoofs;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * A model's roof to the weather that falls on a column ({@link WeatherRoofs}, doc 83 §13): snow settles and water
 * freezes over it, not under it, and lightning strikes it rather than the ground under it. A lightning rod or a body
 * under it is not what the strike looks for, as under a block's roof: found, the strike under the roof would be called
 * off, and with it every strike that rod is the nearest to.
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelWeatherMixin {

    @ModifyExpressionValue(
            method = {"tickPrecipitation", "findLightningTargetAround"},
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;getHeightmapPos(Lnet/minecraft/world/level/levelgen/Heightmap$Types;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/BlockPos;"),
            require = 2)
    private BlockPos entitystudio$overTheRoof(BlockPos top) {
        return WeatherRoofs.raise((ServerLevel) (Object) this, top);
    }

    // the two tests below are lambdas; wrapped where they are handed over, as a lambda's name is only its number

    /** {@code findLightningRod}'s test that a rod is the top of its column. */
    @ModifyArg(
            method = "findLightningRod",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/ai/village/poi/PoiManager;findClosest(Ljava/util/function/Predicate;Ljava/util/function/Predicate;Lnet/minecraft/core/BlockPos;ILnet/minecraft/world/entity/ai/village/poi/PoiManager$Occupancy;)Ljava/util/Optional;"),
            index = 1)
    private Predicate<BlockPos> entitystudio$noRodUnderARoof(Predicate<BlockPos> onTop) {
        ServerLevel level = (ServerLevel) (Object) this;
        return rod -> onTop.test(rod) && !WeatherRoofs.covers(level, rod.above());
    }

    /** {@code findLightningTargetAround}'s test that a body is out under the sky. */
    @ModifyArg(
            method = "findLightningTargetAround",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;getEntitiesOfClass(Ljava/lang/Class;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;"),
            index = 2)
    private Predicate<LivingEntity> entitystudio$noBodyUnderARoof(Predicate<LivingEntity> outside) {
        ServerLevel level = (ServerLevel) (Object) this;
        return body -> outside.test(body) && !WeatherRoofs.covers(level, body.blockPosition());
    }
}
