package com.lowdragmc.entitystudio.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.client.camera.ESCameraDriver;
import com.lowdragmc.entitystudio.client.far.FarDrawing;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.collision.BuildableSurfaces;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The hurt tilt, as the struck body's camera says ({@link CameraComponent#hurtTilt}). Minecraft tilts the camera of
 * whoever is looked through as they are struck, by anything, scaled by the player's own Damage Tilt option; the camera
 * scales it once more. Read each frame of the tilt, so a script that changes it takes hold at once.
 *
 * <p>And the crosshair on a buildable collider ({@link BuildableSurfaces}).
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

    /**
     * The projection reaches as far as the furthest body seen from afar ({@link FarDrawing}), and no further than it
     * did without one. Depth is no coarser for it: how fine that is far away is up to the near plane.
     */
    @ModifyExpressionValue(
            method = "getProjectionMatrix",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;getDepthFar()F"))
    private float entitystudio$asFarAsTheFurthestBody(float far) {
        return Math.max(far, FarDrawing.depthFar());
    }

    /**
     * The crosshair's block, a buildable collider's face when one is nearer (doc 83). Where the block look is made,
     * before the entities are: the look then stops there for them too, so a creature behind the surface is not hit
     * through it, and the surface's own entity is not met (it steps aside for it, {@code VanillaHits.nearest}).
     */
    @WrapOperation(
            method = "pick(Lnet/minecraft/world/entity/Entity;DDF)Lnet/minecraft/world/phys/HitResult;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/Entity;pick(DFZ)Lnet/minecraft/world/phys/HitResult;"))
    private HitResult entitystudio$buildableSurfaces(
            Entity viewer, double range, float partialTick, boolean fluids, Operation<HitResult> original) {
        HitResult vanilla = original.call(viewer, range, partialTick, fluids);
        if (!BuildableSurfaces.anywhere()) {
            return vanilla;
        }
        Vec3 eye = viewer.getEyePosition(partialTick);
        return BuildableSurfaces.aim(
                viewer, eye, eye.add(viewer.getViewVector(partialTick).scale(range)), vanilla);
    }
}
