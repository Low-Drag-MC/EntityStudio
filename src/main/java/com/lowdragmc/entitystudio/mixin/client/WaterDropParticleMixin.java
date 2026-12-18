package com.lowdragmc.entitystudio.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.client.render.RoofSplashes;
import com.lowdragmc.entitystudio.runtime.collision.WeatherRoofs;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.particle.WaterDropParticle;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A rain splash's drop put on a model's roof comes back down on it as on a block ({@link RoofSplashes}, doc 83 §14.6):
 * a particle meets only blocks, so it would fall through into the dry under it. It lands on the plane of the roof's
 * face where it was put, and vanilla's rule takes it: gone half the time, slowed the rest. Off the roof it falls as
 * vanilla's.
 */
@Mixin(WaterDropParticle.class)
public abstract class WaterDropParticleMixin extends TextureSheetParticle {

    @Unique
    @Nullable
    private RoofSplashes.Face entitystudio$roof;

    private WaterDropParticleMixin(ClientLevel level, double x, double y, double z) {
        super(level, x, y, z);
    }

    @Inject(method = "<init>", at = @At("TAIL"))
    private void entitystudio$takeTheRoof(ClientLevel level, double x, double y, double z, CallbackInfo ci) {
        entitystudio$roof = RoofSplashes.take(x, y, z);
    }

    /**
     * How far a column's roof may be off the plane carried into it for it to be the same face's: past a ridge, off a
     * step or into a valley the plane would hang the drop in the air or sink it in.
     */
    @Unique
    private static final double ANOTHER_FACE = 0.1;

    /**
     * Into a column no roof is over, it is off the roof and falls as vanilla's; into one whose roof is another face's, or
     * by an eave where it may be on the roof or off it, it is gone: falling there, it would pass through the roof's edge
     * into the dry under it. All read the columns' cache, which casts a ray only the first time a column is asked.
     */
    @WrapOperation(
            method = "tick",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/particle/WaterDropParticle;move(DDD)V"))
    private void entitystudio$landOnTheRoof(
            WaterDropParticle self, double dx, double dy, double dz, Operation<Void> original) {
        original.call(self, dx, dy, dz);
        RoofSplashes.Face roof = entitystudio$roof;
        if (roof == null) {
            return;
        }
        int blockX = Mth.floor(x);
        int blockZ = Mth.floor(z);
        if (blockX != Mth.floor(xo) || blockZ != Mth.floor(zo)) {
            double column = WeatherRoofs.roofAt(level, blockX, blockZ);
            if (!(column > Double.NEGATIVE_INFINITY)) {
                if (WeatherRoofs.edgeAt(level, blockX, blockZ)) {
                    remove();
                } else {
                    entitystudio$roof = null;
                }
                return;
            }
            if (Math.abs(column - roof.heightAt(blockX + 0.5, blockZ + 0.5)) > ANOTHER_FACE) {
                remove();
                return;
            }
        }
        double height = roof.heightAt(x, z);
        if (y < height) {
            if (roof.steep()) {
                remove();
                return;
            }
            setPos(x, height, z);
            onGround = true;
        }
    }
}
