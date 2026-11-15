package com.lowdragmc.entitystudio.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.lowdragmc.entitystudio.client.camera.ESCameraDriver;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The hurt tilt, as the struck body's camera says ({@link CameraComponent#hurtTilt}). Minecraft tilts the camera of
 * whoever is looked through as they are struck, by anything, scaled by the player's own Damage Tilt option; the camera
 * scales it once more. Read each frame of the tilt, so a script that changes it takes hold at once.
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {

    @Shadow
    @Final
    private Minecraft minecraft;

    /** The player's Damage Tilt, as {@code bobHurt} reads it, times the camera body's hurt tilt. */
    @ModifyExpressionValue(method = "bobHurt", at = @At(value = "INVOKE", target = "Ljava/lang/Double;doubleValue()D"))
    private double entitystudio$tiltAsTheCameraSays(double tilt) {
        return tilt * CameraComponent.hurtTiltOf(minecraft.getCameraEntity(), ESCameraDriver.perspective());
    }
}
