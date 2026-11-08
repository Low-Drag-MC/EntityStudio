package com.lowdragmc.entitystudio.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.client.prefab.RenderBounds;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.movement.MovementView;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * <b>A turned body's name still faces the camera</b> (doc 43, R9.6).
 *
 * <p>{@code EntityRenderDispatcherMixin} draws a turned body inside its frame, and the name tag is
 * drawn there too — which is right for where it goes (above the head, along the body's up) and
 * wrong for which way it faces: {@code renderNameTag} turns it by the camera's orientation, a world
 * rotation, and inside the frame that is turned once more. So the frame is taken back out of it
 * here, and the tag faces the camera from above the body's head.
 */
@Mixin(EntityRenderer.class)
public abstract class EntityRendererMixin {

    /**
     * <b>An entity carrying prefabs is culled by where they draw</b> (doc 62): its own box grown by its renderers' bounds —
     * a prop with no box of its own culled at all, a sword held past its holder's box not culled with the box. Vanilla's
     * answer for everyone else.
     */
    @Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true)
    private void entitystudio$culledByWhereItDraws(Entity entity, Frustum frustum, double camX, double camY, double camZ,
                                                  CallbackInfoReturnable<Boolean> callback) {
        Boolean drawn = RenderBounds.shouldRender(entity, frustum, camX, camY, camZ);
        if (drawn != null) {
            callback.setReturnValue(drawn);
        }
    }

    @WrapOperation(method = "renderNameTag",
            at = @At(value = "INVOKE",
                    target = "Lcom/mojang/blaze3d/vertex/PoseStack;mulPose(Lorg/joml/Quaternionf;)V",
                    ordinal = 0))
    private void entitystudio$faceTheCameraFromTheBodysFrame(PoseStack stack, Quaternionf cameraOrientation,
                                                             Operation<Void> original, Entity entity,
                                                             Component displayName, PoseStack poseStack,
                                                             MultiBufferSource bufferSource, int packedLight,
                                                             float partialTick) {
        MovementView frame = IESEntity.of(entity).esBodyFrame();
        if (frame == null || frame.isDrawnUpright(partialTick)) {
            original.call(stack, cameraOrientation);
            return;
        }
        Quaternionf undone = frame.renderGravityFrame(partialTick, new Quaternionf()).conjugate();
        original.call(stack, undone.mul(cameraOrientation));
    }
}
