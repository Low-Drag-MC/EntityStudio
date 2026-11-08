package com.lowdragmc.entitystudio.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.lowdragmc.entitystudio.client.runtime.MoverVisualOffset;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.movement.MovementView;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * <b>Draws a corrected body where it is catching up to, not where it has been snapped to</b> —
 * Unreal's {@code EMoverSmoothingMode::VisualComponentOffset}, for every entity rather than one.
 *
 * <h2>⚠️⚠️⚠️ What this fixes, and why it looked like a movement bug</h2>
 *
 * <p>A mover takes vanilla out of the smoothing loop ({@code EntityMixin} cancels {@code lerpTo}), and
 * a correction <b>snaps</b> the body to the server's answer and puts the difference on a decaying
 * visual offset ({@code MovementComponent.noteVisualDisplacement}). That is the right shape — the
 * simulation should be where the server says it is and only the drawing should take its time — and
 * it is what Unreal does.
 *
 * <p>But the offset was read by exactly one renderer, {@code StudioEntityRenderer}. So a prefab on a
 * <b>player</b>, or a mover lent to a <b>vanilla mob</b>, got vanilla's smoothing removed and nothing
 * put back: every packet landed as a hard jump. Reported as "every remote mover, montage or layered
 * move, is stuttering" — which is what it was, and it had nothing to do with either.
 *
 * <p>⚠️ The position and not the pose stack. These two are the same for the model, and they are not
 * the same for the shadow, the nameplate or anything else drawn from the passed-in coordinates —
 * which is the point: the whole visual moves together, exactly as offsetting a visual component
 * does. What is <b>not</b> moved is {@code Entity.getX()}, so collision, ray tracing and the next
 * prediction all still read the corrected position. Unreal leaves the capsule corrected for the same
 * reason.
 *
 * <p>⚠️ Three separate injections rather than one wrapper around the call, because a
 * {@code @ModifyVariable} carries no state between them — an injection that pushed a pose in one
 * place and popped it in another would unbalance the stack for the rest of the frame if anything
 * between them threw. The lookup they share is cached for one entity in {@link MoverVisualOffset},
 * so the three of them cost one.
 */
@Mixin(EntityRenderDispatcher.class)
public class EntityRenderDispatcherMixin {

    // ⚠️ The handler takes the captured value followed by EVERY parameter of the target, in order,
    // or the injection is refused when it is applied — which is at load time, not at compile time.
    // `ordinal` counts within the doubles only: x is 0, y is 1, z is 2.

    @ModifyVariable(method = "render", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private double entitystudio$offsetX(double x, Entity entity, double originalX, double originalY,
                                        double originalZ, float rotationYaw, float partialTicks,
                                        PoseStack poseStack, MultiBufferSource bufferSource,
                                        int packedLight) {
        return x + MoverVisualOffset.of(entity, partialTicks).x;
    }

    @ModifyVariable(method = "render", at = @At("HEAD"), argsOnly = true, ordinal = 1)
    private double entitystudio$offsetY(double y, Entity entity, double originalX, double originalY,
                                        double originalZ, float rotationYaw, float partialTicks,
                                        PoseStack poseStack, MultiBufferSource bufferSource,
                                        int packedLight) {
        return y + MoverVisualOffset.of(entity, partialTicks).y;
    }

    @ModifyVariable(method = "render", at = @At("HEAD"), argsOnly = true, ordinal = 2)
    private double entitystudio$offsetZ(double z, Entity entity, double originalX, double originalY,
                                        double originalZ, float rotationYaw, float partialTicks,
                                        PoseStack poseStack, MultiBufferSource bufferSource,
                                        int packedLight) {
        return z + MoverVisualOffset.of(entity, partialTicks).z;
    }

    // ---- a body standing in a frame of its own (doc 43, R9.6) ----

    @Shadow
    private boolean shouldRenderShadow;

    /**
     * <b>A turned body is drawn in its frame</b>, whoever draws it — the vanilla model with its
     * layers and held items, and our meshes on top ({@code ESMountRenderer} draws them in the body's
     * own angles for exactly this reason). The angles a renderer turns the body by — vanilla's
     * {@code yBodyRot}, our three — are measured against the body's up, so turning the whole entity
     * by that frame once, here, is what makes every one of them right.
     *
     * <p>⚠️ <b>The renderer's own offset goes inside the frame</b>: it is the body's — a crouching
     * player sinks 0.125 toward its feet — and applied in the world a player crouching on a wall
     * would sink sideways. So the translation vanilla makes to {@code position + offset} is split
     * round the turn.
     *
     * <p>⚠️ Only in the world's pass. {@code shouldRenderShadow} is false exactly while something
     * draws an entity into a screen — the inventory doll — and a doll is drawn upright.
     */
    @WrapOperation(method = "render",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(DDD)V",
                    ordinal = 0))
    private void entitystudio$intoTheBodysFrame(PoseStack stack, double x, double y, double z,
                                                Operation<Void> original, Entity entity, double entityX,
                                                double entityY, double entityZ, float rotationYaw,
                                                float partialTicks, PoseStack poseStack,
                                                MultiBufferSource bufferSource, int packedLight,
                                                @Local(ordinal = 0) Vec3 offset,
                                                @Share("frame") LocalRef<Quaternionf> turned) {
        Quaternionf frame = shouldRenderShadow ? entitystudio$frameOf(entity, partialTicks) : null;
        if (frame == null) {
            original.call(stack, x, y, z);
            return;
        }
        original.call(stack, x - offset.x, y - offset.y, z - offset.z);
        stack.mulPose(frame);
        stack.translate(offset.x, offset.y, offset.z);
        turned.set(frame);
    }

    /**
     * Back out of the frame where vanilla takes the offset back off, so the shadow and the hit box
     * are drawn from where vanilla draws them. In place rather than a push and a pop: the dispatcher
     * has pushed its own pose round all of this, so nothing here can unbalance the stack.
     */
    @WrapOperation(method = "render",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(DDD)V",
                    ordinal = 1))
    private void entitystudio$outOfTheBodysFrame(PoseStack stack, double x, double y, double z,
                                                 Operation<Void> original,
                                                 @Share("frame") LocalRef<Quaternionf> turned) {
        original.call(stack, x, y, z);
        Quaternionf frame = turned.get();
        if (frame != null) {
            stack.mulPose(frame.conjugate(new Quaternionf()));
        }
    }

    /**
     * <b>A turned body's shadow is cast along its down</b> ({@code TurnedShadow}), onto the wall or
     * the ceiling it stands on. Vanilla's is cast straight down onto the blocks below the feet, which
     * for a body on a wall is the ledge under it and for a body on a ceiling is its own head; and a
     * body standing off the world's axes, or part way through turning, casts none — nothing is better
     * than something in the wrong place.
     */
    @WrapOperation(method = "render",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;"
                    + "renderShadow(Lcom/mojang/blaze3d/vertex/PoseStack;"
                    + "Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/world/entity/Entity;"
                    + "FFLnet/minecraft/world/level/LevelReader;F)V"))
    private void entitystudio$shadowDownTheBodysDown(PoseStack stack, MultiBufferSource buffers, Entity entity,
                                                     float weight, float partialTicks,
                                                     net.minecraft.world.level.LevelReader level, float size,
                                                     Operation<Void> original,
                                                     @Share("frame") LocalRef<Quaternionf> turned) {
        Quaternionf frame = turned.get();
        if (frame == null) {
            original.call(stack, buffers, entity, weight, partialTicks, level, size);
        } else {
            com.lowdragmc.entitystudio.client.render.TurnedShadow.render(stack, buffers, entity, weight,
                    partialTicks, level, size, frame);
        }
    }

    /** Drawn: what it was culled by no longer says where anything is drawn ({@code RenderBounds}). */
    @Inject(method = "render", at = @At("RETURN"))
    private void entitystudio$culledNoLonger(Entity entity, double x, double y, double z, float rotationYaw,
                                            float partialTicks, PoseStack poseStack, MultiBufferSource bufferSource,
                                            int packedLight, CallbackInfo callback) {
        com.lowdragmc.entitystudio.client.prefab.RenderBounds.forget();
    }

    /** The frame {@code entity} is drawn in, or null for the world's — the ordinary case. */
    @Unique
    @Nullable
    private static Quaternionf entitystudio$frameOf(Entity entity, float partialTicks) {
        MovementView frame = IESEntity.of(entity).esBodyFrame();
        if (frame == null || frame.isDrawnUpright(partialTicks)) {
            return null;
        }
        return frame.renderGravityFrame(partialTicks, new Quaternionf());
    }
}
