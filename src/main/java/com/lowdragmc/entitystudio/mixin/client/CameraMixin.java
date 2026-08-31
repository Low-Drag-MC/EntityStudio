package com.lowdragmc.entitystudio.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.client.camera.ESCameraDriver;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * <b>Slides the third-person camera off the shoulder.</b>
 *
 * <p>The angle and the arm length are both NeoForge events
 * ({@code ViewportEvent.ComputeCameraAngles}, {@code CalculateDetachedCameraDistanceEvent}) and the
 * camera layer uses them — see {@link ESCameraDriver}. This is the one part of a spring arm the game
 * offers no hook for:
 *
 * <pre>
 * Camera.setup:
 *     this.move(-this.getMaxZoom(...), 0.0F, 0.0F);
 *                                      ^^^^  ^^^^   dy and dx, hard-coded
 *
 * Camera.move(zoom, dy, dx):
 *     new Vector3f(dx, dy, -zoom).rotate(this.rotation)
 * </pre>
 *
 * <p>{@code move} already takes exactly the two numbers wanted, already applies them in camera
 * space, and is already called after the collision trace has shortened the arm — which is the
 * behaviour Unreal's {@code SocketOffset} documents as the reason to use it rather than moving the
 * camera component. All that is missing is a way to pass anything but zero.
 *
 * <p>⚠️ <b>{@code ordinal = 0}: the detached call, not the sleeping one.</b> {@code setup} calls
 * {@code move} twice — once to pull the third-person camera back, once to lift a sleeping player's
 * view by 0.3. Wrapping both would apply a shoulder offset to somebody in a bed, which is neither
 * asked for nor undoable from the prefab.
 *
 * <p>{@code @WrapOperation} rather than {@code @Redirect} for the reason {@code MouseHandlerMixin}
 * records: a redirect owns the call site outright and the second mod to want it fails to load.
 */
@Mixin(Camera.class)
public abstract class CameraMixin {

    @WrapOperation(method = "setup",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;move(FFF)V",
                    ordinal = 0))
    private void entitystudio$shoulderOffset(Camera self, float zoom, float dy, float dx,
                                             Operation<Void> original) {
        CameraComponent camera = ESCameraDriver.activeCamera();
        if (camera == null) {
            original.call(self, zoom, dy, dx);
            return;
        }
        // added rather than replaced: vanilla passes zero here today, and a future version that
        // passed something would be saying something we have no reason to discard
        original.call(self, zoom, dy + camera.heightOffset, dx + camera.sideOffset);
    }
}
