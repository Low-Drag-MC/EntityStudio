package com.lowdragmc.entitystudio.client.render.iris.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.lowdragmc.entitystudio.client.render.FarUnderPack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Around the passes a shader pack lights and fogs what is opaque with, which only its pipeline knows: what they are told
 * of the bodies seen from afar ({@link FarUnderPack}), before the pack keeps a copy of its depth for them, and taken
 * back after them, from that copy too.
 *
 * <p>As {@link ShadowRendererMixin}: with Iris alone, and requiring nothing. An Iris it misses hides those bodies past
 * the render distance, which {@code es_iris_far_visibility} fails for.
 */
@Mixin(targets = "net.irisshaders.iris.pipeline.IrisRenderingPipeline", remap = false)
public abstract class IrisRenderingPipelineMixin {

    @WrapOperation(
            method = "beginTranslucents",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/irisshaders/iris/targets/RenderTargets;copyPreTranslucentDepth()V"),
            require = 0)
    private void entitystudio$tellOfFarBodies(
            @Coerce Object targets, Operation<Void> copyDepth, @Share("copyAgain") LocalRef<Runnable> copyAgain) {
        if (FarUnderPack.tell()) {
            copyAgain.set(() -> copyDepth.call(targets));
        }
        copyDepth.call(targets);
    }

    @Inject(
            method = "beginTranslucents",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/irisshaders/iris/pipeline/CompositeRenderer;renderAll()V",
                            shift = At.Shift.AFTER),
            require = 0)
    private void entitystudio$takeFarBodiesBack(
            CallbackInfo callback, @Share("copyAgain") LocalRef<Runnable> copyAgain) {
        if (copyAgain.get() != null) {
            FarUnderPack.takeBack();
            copyAgain.get().run();
        }
    }
}
