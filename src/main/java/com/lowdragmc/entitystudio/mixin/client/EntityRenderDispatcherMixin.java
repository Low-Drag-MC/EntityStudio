package com.lowdragmc.entitystudio.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.lowdragmc.entitystudio.client.far.FarCopies;
import com.lowdragmc.entitystudio.client.far.FarDrawing;
import com.lowdragmc.entitystudio.client.fx.surface.BodySurfaces;
import com.lowdragmc.entitystudio.client.prefab.RenderBounds;
import com.lowdragmc.entitystudio.client.render.TurnedShadow;
import com.lowdragmc.entitystudio.client.runtime.ESMountRenderer;
import com.lowdragmc.entitystudio.client.runtime.FirstPersonBody;
import com.lowdragmc.entitystudio.client.runtime.MoverVisualOffset;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.movement.MovementView;
import com.lowdragmc.entitystudio.runtime.prefab.BlobShadowComponent;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelReader;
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
 * Draws a corrected body where it is catching up to, not where it was snapped to: Unreal's
 * {@code EMoverSmoothingMode::VisualComponentOffset}, for every entity rather than one.
 *
 * <p>A mover takes vanilla out of the smoothing loop ({@code EntityMixin} cancels {@code lerpTo}), and a correction
 * snaps the body to the server's answer and puts the difference on a decaying visual offset
 * ({@code MovementComponent.noteVisualDisplacement}): the simulation is where the server says and only the drawing
 * takes its time, as in Unreal. The offset used to be read only by {@code StudioEntityRenderer}, so a prefab on a
 * player, or a mover lent to a vanilla mob, lost vanilla's smoothing with nothing put back and every packet landed as a
 * hard jump; it looked like a movement bug ("every remote mover is stuttering").
 *
 * <p>The position, not the pose stack: the two are the same for the model but not for the shadow, the nameplate or
 * anything else drawn from the passed-in coordinates, and the whole visual should move together, as offsetting a visual
 * component does. {@code Entity.getX()} is not moved, so collision, ray tracing and the next prediction still read the
 * corrected position; Unreal leaves the capsule corrected for the same reason.
 *
 * <p>Three {@code @ModifyVariable}s rather than a pose pushed before the call and popped after it, which would
 * unbalance the stack for the rest of the frame if anything between them threw. The lookup they share is cached for
 * one entity in {@link MoverVisualOffset}, so the three cost one.
 */
@Mixin(EntityRenderDispatcher.class)
public class EntityRenderDispatcherMixin {

    // The handler takes the captured value followed by every parameter of the target, in order, or the injection is
    // refused when it is applied, which is at load time, not compile time. `ordinal` counts within the doubles only:
    // x is 0, y is 1, z is 2.

    @ModifyVariable(method = "render", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private double entitystudio$offsetX(
            double x,
            Entity entity,
            double originalX,
            double originalY,
            double originalZ,
            float rotationYaw,
            float partialTicks,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight) {
        return x + MoverVisualOffset.of(entity, partialTicks).x;
    }

    @ModifyVariable(method = "render", at = @At("HEAD"), argsOnly = true, ordinal = 1)
    private double entitystudio$offsetY(
            double y,
            Entity entity,
            double originalX,
            double originalY,
            double originalZ,
            float rotationYaw,
            float partialTicks,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight) {
        return y + MoverVisualOffset.of(entity, partialTicks).y;
    }

    @ModifyVariable(method = "render", at = @At("HEAD"), argsOnly = true, ordinal = 2)
    private double entitystudio$offsetZ(
            double z,
            Entity entity,
            double originalX,
            double originalY,
            double originalZ,
            float rotationYaw,
            float partialTicks,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight) {
        return z + MoverVisualOffset.of(entity, partialTicks).z;
    }

    /**
     * One drawn from afar, or with something standing in for it, is not drawn by the level too. Some kinds are for more
     * than where they are, whatever {@code EntityRendererMixin} answers: a crystal for its beam.
     */
    @ModifyReturnValue(method = "shouldRender", at = @At("RETURN"))
    private boolean entitystudio$drawnOnce(
            boolean drawn, Entity entity, Frustum frustum, double camX, double camY, double camZ) {
        return drawn && !FarDrawing.hasTaken(entity) && !FarCopies.standsInFor(entity);
    }

    // ---- a body standing in a frame of its own (doc 43, R9.6) ----

    @Shadow
    private boolean shouldRenderShadow;

    /**
     * A turned body is drawn in its frame, whoever draws it: the vanilla model with its layers and held items, and our
     * meshes on top ({@code ESMountRenderer} draws them in the body's own angles for this reason). The angles a
     * renderer turns the body by (vanilla's {@code yBodyRot}, our three) are measured against the body's up, so turning
     * the whole entity by that frame once, here, makes every one of them right.
     *
     * <p>The renderer's own offset goes inside the frame: it is the body's (a crouching player sinks 0.125 toward its
     * feet), and applied in the world a player crouching on a wall would sink sideways. So the translation vanilla
     * makes to {@code position + offset} is split round the turn.
     *
     * <p>Only in the world's pass. {@code shouldRenderShadow} is false exactly while something draws an entity into a
     * screen (the inventory doll), and a doll is drawn upright.
     */
    @WrapOperation(
            method = "render",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(DDD)V", ordinal = 0))
    private void entitystudio$intoTheBodysFrame(
            PoseStack stack,
            double x,
            double y,
            double z,
            Operation<Void> original,
            Entity entity,
            double entityX,
            double entityY,
            double entityZ,
            float rotationYaw,
            float partialTicks,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight,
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
     * What a host carries is drawn with it, or instead of it, where its renderer fires no event
     * ({@link ESMountRenderer#isPlain}).
     *
     * <p>The faces a body's own renderer draws are kept while an effect on it asks where its surface is
     * ({@link BodySurfaces}). The renderer's alone: not the flames, the shadow and the hit box drawn after it.
     */
    @WrapOperation(
            method = "render",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;"
                                    + "render(Lnet/minecraft/world/entity/Entity;FF"
                                    + "Lcom/mojang/blaze3d/vertex/PoseStack;"
                                    + "Lnet/minecraft/client/renderer/MultiBufferSource;I)V"))
    private void entitystudio$withWhatItCarries(
            EntityRenderer<Entity> renderer,
            Entity entity,
            float yaw,
            float partialTicks,
            PoseStack stack,
            MultiBufferSource buffers,
            int light,
            Operation<Void> original,
            @Local(argsOnly = true, ordinal = 0) double x,
            @Local(argsOnly = true, ordinal = 1) double y,
            @Local(argsOnly = true, ordinal = 2) double z) {
        MultiBufferSource into = shouldRenderShadow ? BodySurfaces.keepFaces(entity, buffers) : buffers;
        boolean plain = ESMountRenderer.isPlain(renderer);
        if (!plain || !ESMountRenderer.drawInstead(renderer, entity, partialTicks, stack, into, light)) {
            original.call(renderer, entity, yaw, partialTicks, stack, into, light);
            if (plain) {
                ESMountRenderer.drawOnTop(entity, partialTicks, stack, into, light);
            }
        }
        if (into != buffers) {
            BodySurfaces.kept(entity, x, y, z);
        }
    }

    /**
     * Back out of the frame where vanilla takes the offset back off, so the shadow and the hit box
     * are drawn from where vanilla draws them. In place rather than a push and a pop: the dispatcher
     * has pushed its own pose round all of this, so nothing here can unbalance the stack.
     */
    @WrapOperation(
            method = "render",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(DDD)V", ordinal = 1))
    private void entitystudio$outOfTheBodysFrame(
            PoseStack stack,
            double x,
            double y,
            double z,
            Operation<Void> original,
            @Share("frame") LocalRef<Quaternionf> turned) {
        original.call(stack, x, y, z);
        Quaternionf frame = turned.get();
        if (frame != null) {
            stack.mulPose(frame.conjugate(new Quaternionf()));
        }
    }

    /** A Blob Shadow component of a prefab says what shadow its host has, in the place of the host's renderer. */
    @WrapOperation(
            method = "render",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;"
                                    + "getShadowRadius(Lnet/minecraft/world/entity/Entity;)F"))
    private float entitystudio$shadowRadius(
            EntityRenderer<Entity> renderer,
            Entity entity,
            Operation<Float> original,
            @Share("shadow") LocalRef<BlobShadowComponent> said) {
        BlobShadowComponent shadow = BlobShadowComponent.of(entity);
        said.set(shadow);
        if (shadow == null) {
            return original.call(renderer, entity);
        }
        return RenderBounds.isSeen(entity, shadow.owner()) ? shadow.drawnRadius() : 0f;
    }

    @ModifyExpressionValue(
            method = "render",
            at = @At(value = "FIELD", target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;shadowStrength:F"))
    private float entitystudio$shadowStrength(float own, @Share("shadow") LocalRef<BlobShadowComponent> said) {
        BlobShadowComponent shadow = said.get();
        return shadow == null ? own : shadow.strength;
    }

    /**
     * A turned body's shadow is cast along its down ({@code TurnedShadow}), onto the wall or ceiling it stands on.
     * Vanilla's is cast straight down onto the blocks below the feet: for a body on a wall the ledge under it, for one
     * on a ceiling its own head. A body standing off the world's axes, or part way through turning, casts none; nothing
     * is better than something in the wrong place.
     */
    @WrapOperation(
            method = "render",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;"
                                    + "renderShadow(Lcom/mojang/blaze3d/vertex/PoseStack;"
                                    + "Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/world/entity/Entity;"
                                    + "FFLnet/minecraft/world/level/LevelReader;F)V"))
    private void entitystudio$shadowDownTheBodysDown(
            PoseStack stack,
            MultiBufferSource buffers,
            Entity entity,
            float weight,
            float partialTicks,
            LevelReader level,
            float size,
            Operation<Void> original,
            @Share("frame") LocalRef<Quaternionf> turned) {
        if (FirstPersonBody.passFor(entity).isFirstPerson()) {
            return; // the body looked out of casts no round shadow under its own eyes, as vanilla never draws it there
        }
        Quaternionf frame = turned.get();
        if (frame == null) {
            original.call(stack, buffers, entity, weight, partialTicks, level, size);
        } else {
            TurnedShadow.render(stack, buffers, entity, weight, partialTicks, level, size, frame);
        }
    }

    /**
     * The body looked out of (doc 67) burns without the flames drawn round the camera: Minecraft shows burning in first
     * person with its own overlay on the screen, and draws the flames only on bodies it is outside of.
     */
    @WrapOperation(
            method = "render",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;"
                                    + "renderFlame(Lcom/mojang/blaze3d/vertex/PoseStack;"
                                    + "Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/world/entity/Entity;"
                                    + "Lorg/joml/Quaternionf;)V"))
    private void entitystudio$noFlamesRoundTheEyes(
            EntityRenderDispatcher self,
            PoseStack stack,
            MultiBufferSource buffers,
            Entity entity,
            Quaternionf rotation,
            Operation<Void> original) {
        if (!FirstPersonBody.passFor(entity).isFirstPerson()) {
            original.call(self, stack, buffers, entity, rotation);
        }
    }

    /** …nor its hit box drawn round the camera with F3 + B, as vanilla never draws one there either. */
    @WrapOperation(
            method = "render",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;"
                                    + "renderHitbox(Lcom/mojang/blaze3d/vertex/PoseStack;"
                                    + "Lcom/mojang/blaze3d/vertex/VertexConsumer;Lnet/minecraft/world/entity/Entity;"
                                    + "FFFF)V"))
    private void entitystudio$noHitBoxRoundTheEyes(
            PoseStack stack,
            VertexConsumer lines,
            Entity entity,
            float partialTicks,
            float red,
            float green,
            float blue,
            Operation<Void> original) {
        if (!FirstPersonBody.passFor(entity).isFirstPerson()) {
            original.call(stack, lines, entity, partialTicks, red, green, blue);
        }
    }

    /** Drawn: what it was culled by no longer says where anything is drawn ({@code RenderBounds}). */
    @Inject(method = "render", at = @At("RETURN"))
    private void entitystudio$culledNoLonger(
            Entity entity,
            double x,
            double y,
            double z,
            float rotationYaw,
            float partialTicks,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight,
            CallbackInfo callback) {
        RenderBounds.forget();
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
