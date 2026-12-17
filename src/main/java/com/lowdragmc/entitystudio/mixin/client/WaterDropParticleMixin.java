package com.lowdragmc.entitystudio.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.runtime.collision.WeatherRoofs;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.particle.WaterDropParticle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A rain drop or splash meets a model's roof as a block ({@link WeatherRoofs}, doc 83 §13): a particle meets only
 * blocks, so one splashed on a roof would fall through it into the dry under it. Landed, vanilla's rule takes it: gone
 * half the time, slowed the rest. Unlike on a block it is not stopped dead, so it slides on a little.
 */
@Mixin(WaterDropParticle.class)
public abstract class WaterDropParticleMixin extends TextureSheetParticle {

    /**
     * How far over where it was a roof's top may be for a drop to land on it: a slope it slid up, a roof that rose a
     * little. A roof higher than this it is under, or ran into the side of.
     */
    @Unique
    private static final double CLIMB = 0.25;

    private WaterDropParticleMixin(ClientLevel level, double x, double y, double z) {
        super(level, x, y, z);
    }

    /**
     * Looks down from a little over where it was, so that what passes over it is no roof: under a top there, it lands
     * on it; in a roof there, having moved sideways, it ran into its side and is stopped as by a block's.
     */
    @WrapOperation(
            method = "tick",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/particle/WaterDropParticle;move(DDD)V"))
    private void entitystudio$meetTheRoof(
            WaterDropParticle self, double dx, double dy, double dz, Operation<Void> original) {
        original.call(self, dx, dy, dz);
        if (x == xo && y == yo && z == zo) {
            return;
        }
        double roof = WeatherRoofs.under(level, x, z, yo + CLIMB, y);
        if (roof != WeatherRoofs.INSIDE) {
            if (y < roof) {
                setPos(x, roof, z);
                onGround = true;
            }
            return;
        }
        if (x == xo && z == zo) {
            return;
        }
        xd = 0;
        zd = 0;
        double was = WeatherRoofs.under(level, xo, zo, yo + CLIMB, y);
        if (was != WeatherRoofs.INSIDE && y < was) {
            setPos(xo, was, zo);
            onGround = true;
        } else {
            setPos(xo, y, zo);
        }
    }
}
