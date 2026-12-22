package com.lowdragmc.entitystudio.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.client.camera.ESCameraDriver;
import com.lowdragmc.entitystudio.client.camera.GravityView;
import com.lowdragmc.entitystudio.client.camera.ViewOverlays;
import com.lowdragmc.entitystudio.client.camera.ViewPoint;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Puts the camera where a prefab's rig placed it, and turns the camera over with a body whose up is not the world's
 * (doc 43, {@link GravityView}).
 *
 * <p>The angles are a NeoForge event ({@code ViewportEvent.ComputeCameraAngles}), and that is where
 * {@link ESCameraDriver} places the whole rig. The rest of {@code Camera.setup} has no event:
 *
 * <pre>
 * Camera.setup:
 *     this.setRotation(event angles)                        ours, through the event
 *     this.setPosition(eyes)                                ours: the rig's lens
 *     if (detached) {
 *         if (reverse) this.setRotation(yRot + 180, ...)    skipped when placed in full: an arm turned round
 *         this.move(-this.getMaxZoom(distance), 0, 0)       skipped when placed in full: an arm reached back
 *     }
 * </pre>
 *
 * <p>Vanilla's pull-back cannot be kept under an arm: it moves along the lens, and a lens tilted on the end of an arm
 * does not look along the arm. The rig sweeps its own arm, as vanilla sweeps its own. A camera with no arm keeps both,
 * so its third person is vanilla's, the distance event and whatever listens to it included — except while the view
 * blends between two cameras, which places both ends in full ({@link ViewPoint#placedInFull}).
 *
 * <p>{@code @WrapOperation} rather than {@code @Redirect}: a redirect owns the call site outright and the second mod
 * to want it fails to load.
 */
@Mixin(Camera.class)
public abstract class CameraMixin {

    /**
     * The lens, where the rig put it; or, with no prefab in charge, vanilla's eyes turned over with the body (doc 43):
     * vanilla lifts them along the world's y by its eased eye height.
     *
     * <p>{@code ordinal = 0}: {@code setup} has exactly one call to this overload, and pinning it says so.
     */
    @WrapOperation(
            method = "setup",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;setPosition(DDD)V", ordinal = 0))
    private void entitystudio$lens(
            Camera self,
            double x,
            double y,
            double z,
            Operation<Void> original,
            BlockGetter level,
            Entity entity,
            boolean detached,
            boolean thirdPersonReverse,
            float partialTick) {
        ViewPoint pose = ESCameraDriver.viewPointFor(self);
        if (pose != null) {
            original.call(self, pose.x(), pose.y(), pose.z());
            return;
        }
        if (self == Minecraft.getInstance().gameRenderer.getMainCamera()) {
            Quaternionf frame = GravityView.frame(partialTick, new Quaternionf());
            if (frame != null) {
                double feetY = Mth.lerp(partialTick, entity.yo, entity.getY());
                Vector3f eye = frame.transform(new Vector3f(0f, (float) (y - feetY), 0f));
                x += eye.x;
                z += eye.z;
                y = feetY + eye.y;
            }
        }
        original.call(self, x, y, z);
    }

    /**
     * Third person from the front: an arm of the rig's, or a blend placing both ends, turned round already, so vanilla's
     * turn-round is not repeated. A camera with no arm keeps it; its third person is vanilla's.
     *
     * <p>{@code ordinal = 1}: the event's angles are ordinal 0, and the bed's {@code setRotation} is the two-argument
     * overload, which is not this one.
     */
    @WrapOperation(
            method = "setup",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;setRotation(FFF)V", ordinal = 1))
    private void entitystudio$turnRound(Camera self, float yRot, float xRot, float roll, Operation<Void> original) {
        if (!entitystudio$placedInFull(self)) {
            original.call(self, yRot, xRot, roll);
        }
    }

    /**
     * Third person: an arm of the rig's, or a blend placing both ends, reached back already, swept against the level.
     *
     * <p>{@code ordinal = 0}: ordinal 1 is the bed's {@code move(0, 0.3, 0)}, which a sleeping body keeps.
     */
    @WrapOperation(
            method = "setup",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;move(FFF)V", ordinal = 0))
    private void entitystudio$pullBack(Camera self, float zoom, float dy, float dx, Operation<Void> original) {
        if (!entitystudio$placedInFull(self)) {
            original.call(self, zoom, dy, dx);
        }
    }

    /**
     * …and nothing is swept for a pull-back that is not happening: eight raycasts a frame, saved. One that is stops at
     * a model's collider as at a block.
     */
    @WrapOperation(method = "setup", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;getMaxZoom(F)F"))
    private float entitystudio$sweep(Camera self, float maxZoom, Operation<Float> original) {
        return entitystudio$placedInFull(self) ? 0f : ESCameraDriver.clearOfModels(self, original.call(self, maxZoom));
    }

    @Unique
    private static boolean entitystudio$placedInFull(Camera self) {
        ViewPoint pose = ESCameraDriver.viewPointFor(self);
        return pose != null && pose.placedInFull();
    }

    /** Once the camera is placed, overlays (a shake, a move on top of the game's camera) move and turn it further. */
    @Inject(method = "setup", at = @At("TAIL"))
    private void entitystudio$overlays(
            BlockGetter level,
            Entity entity,
            boolean detached,
            boolean thirdPersonReverse,
            float partialTick,
            CallbackInfo callback) {
        ViewOverlays.apply((Camera) (Object) this, partialTick);
    }

    @Shadow
    @Final
    private Quaternionf rotation;

    /**
     * The camera turns over with the body it is behind (doc 43, R9.6). This is the one place a camera's rotation is
     * made, so the one place it needs turning: the view matrix, the frustum, the look/up/left vectors the audio
     * listener and the fog read, and every billboard all come from here. The angles were made in the body's frame
     * ({@link GravityView}), so the frame goes on the outside.
     *
     * <p>NeoForge's three-argument overload; the two-argument one only forwards to it.
     */
    @Inject(
            method = "setRotation(FFF)V",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lorg/joml/Quaternionf;rotationYXZ(FFF)Lorg/joml/Quaternionf;",
                            shift = At.Shift.AFTER,
                            remap = false))
    private void entitystudio$turnWithTheBody(float yRot, float xRot, float roll, CallbackInfo callback) {
        if ((Object) this != Minecraft.getInstance().gameRenderer.getMainCamera()) {
            return;
        }
        Quaternionf frame = GravityView.frame(((Camera) (Object) this).getPartialTickTime(), new Quaternionf());
        if (frame != null) {
            rotation.premul(frame);
        }
    }
}
