package com.lowdragmc.entitystudio.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.client.camera.ESCameraDriver;
import com.lowdragmc.entitystudio.client.camera.GravityView;
import com.lowdragmc.entitystudio.client.camera.ViewPoint;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * <b>Slides the third-person camera off the shoulder</b> — and turns the camera over with a body
 * whose up is not the world's (doc 43, {@link GravityView}): its rotation, and the eyes it starts
 * from.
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

    /**
     * <b>Moves the arm's anchor before anything is measured from it.</b>
     *
     * <pre>
     * Camera.setup:57:
     *     this.setPosition(lerp(entity.xo, entity.getX()), ... + eyeHeight, ...);
     * Camera.setup:68:
     *     this.move(-this.getMaxZoom(...), 0, 0);      &lt;- sweeps FROM the position above
     * </pre>
     *
     * <p>⭐ <b>Here and not in the {@code move} wrap below</b>, and the difference matters:
     * {@code getMaxZoom} is an <i>argument</i> to {@code move}, so by the time that wrap runs the
     * collision sweep has already happened — from wherever the anchor was. Unreal's order is the
     * same and for the same reason ({@code SpringArmComponent.cpp:130-197}: origin, then lag, then
     * arm, then sweep), so a camera trailing behind a moving body still shortens against the wall it
     * is genuinely behind rather than the one its body is.
     *
     * <p>This also runs in first person, where {@code move} is never called — an eye placed by a
     * transform is a thing worth being able to author.
     *
     * <p>⚠️ <b>{@code ordinal = 0}</b>: {@code setup} contains exactly one call to this overload
     * today, and pinning it says so. Without it a version that grew a second would be wrapped twice,
     * quietly, and the offset would be applied twice with it.
     */
    @WrapOperation(method = "setup",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;setPosition(DDD)V",
                    ordinal = 0))
    private void entitystudio$armOrigin(Camera self, double x, double y, double z,
                                        Operation<Void> original, BlockGetter level, Entity entity,
                                        boolean detached, boolean thirdPersonReverse, float partialTick) {
        // ⭐ the eyes are up the body's up (doc 43): vanilla lifts them along the world's y by its own
        // smoothed eye height, which is what is left of y once the feet are taken off it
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
        ViewPoint pose = ESCameraDriver.viewPointFor(self);
        if (pose == null) {
            original.call(self, x, y, z);
            return;
        }
        Vec3 origin = pose.armOrigin(x, y, z);
        original.call(self, origin.x, origin.y, origin.z);
    }

    @Shadow
    @Final
    private Quaternionf rotation;

    /**
     * <b>The camera turns over with the body it is behind</b> (doc 43, R9.6) — the one place a
     * camera's rotation is made, so the one place it needs turning: the view matrix
     * ({@code GameRenderer.renderLevel}: {@code camera.rotation().conjugate()}), the frustum, the
     * third-person arm and its collision pull-in, the look/up/left vectors the audio listener and
     * the fog read, and every billboard all come from here. After {@code rotationYXZ} and before
     * the three vectors are taken from it; the angles it was made from are the body's frame's
     * ({@link GravityView}), so the frame goes on the outside.
     *
     * <p>⚠️ NeoForge's three-argument overload — the two-argument one only forwards to it.
     */
    @Inject(method = "setRotation(FFF)V",
            at = @At(value = "INVOKE",
                    target = "Lorg/joml/Quaternionf;rotationYXZ(FFF)Lorg/joml/Quaternionf;",
                    shift = At.Shift.AFTER, remap = false))
    private void entitystudio$turnWithTheBody(float yRot, float xRot, float roll, CallbackInfo callback) {
        if ((Object) this != Minecraft.getInstance().gameRenderer.getMainCamera()) {
            return;
        }
        Quaternionf frame = GravityView.frame(((Camera) (Object) this).getPartialTickTime(),
                new Quaternionf());
        if (frame != null) {
            rotation.premul(frame);
        }
    }

    @WrapOperation(method = "setup",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;move(FFF)V",
                    ordinal = 0))
    private void entitystudio$shoulderOffset(Camera self, float zoom, float dy, float dx,
                                             Operation<Void> original) {
        ViewPoint pose = ESCameraDriver.viewPointFor(self);
        if (pose == null) {
            original.call(self, zoom, dy, dx);
            return;
        }
        // added rather than replaced: vanilla passes zero here today, and a future version that
        // passed something would be saying something we have no reason to discard
        original.call(self, zoom, dy + pose.heightOffset(), dx + pose.sideOffset());
    }
}
