package com.lowdragmc.entitystudio.mixin.client;

import com.lowdragmc.entitystudio.client.runtime.MoverVisualOffset;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * <b>Draws a corrected body where it is catching up to, not where it has been snapped to</b> —
 * Unreal's {@code EMoverSmoothingMode::VisualComponentOffset}, for every entity rather than one.
 *
 * <h2>⚠️⚠️⚠️ What this fixes, and why it looked like a movement bug</h2>
 *
 * <p>A mover takes vanilla out of the smoothing loop: {@code EntityMixin} cancels {@code lerpTo} and
 * hands the packet to {@code MovementComponent.absorbReplicatedPosition}, which <b>snaps</b> the
 * body to the server's answer and puts the difference on a decaying visual offset. That is the right
 * shape — the simulation should be where the server says it is and only the drawing should take its
 * time — and it is what Unreal does.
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
}
