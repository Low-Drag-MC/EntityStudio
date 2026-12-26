package com.lowdragmc.entitystudio.client.preload;

import com.lowdragmc.entitystudio.client.fx.PhotonFxPlayerComponent;
import com.lowdragmc.entitystudio.client.material.ShaderPrograms;
import com.lowdragmc.entitystudio.client.notify.PlaysPhotonFx;
import com.lowdragmc.entitystudio.client.render.DrawMaterial;
import com.lowdragmc.entitystudio.client.render.ESTextureCache;
import com.lowdragmc.entitystudio.client.render.iris.GraphSurface;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderCache;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialParamType;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.preload.Preloaded;
import com.lowdragmc.entitystudio.runtime.preload.Preloader;
import com.lowdragmc.entitystudio.runtime.preload.Preloads;
import com.lowdragmc.entitystudio.runtime.sequence.track.PostEffectTrack;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.photon.client.fx.FXHelper;
import com.lowdragmc.photon.client.postfx.PhotonPostFX;
import com.lowdragmc.photon.client.postfx.runtime.CompiledEffect;
import com.lowdragmc.photon.client.postfx.runtime.CustomShaderPass;
import com.lowdragmc.photon.client.postfx.runtime.PostEffectStack;
import com.lowdragmc.photon.client.postfx.shadergraph.runtime.FullscreenGraphRuntime;
import java.util.concurrent.CompletableFuture;
import net.minecraft.resources.ResourceLocation;

/**
 * What only a client preloads (doc 66 §5.4): the Photon effects things name, handed to Photon's own preload; a
 * mesh's buffers uploaded; the shader programs a material draws with compiled, a shader pack's with a graph in them
 * begun; its textures read and decoded off the render thread and uploaded on it. All of it otherwise happens in the
 * first frame that draws them.
 */
public final class ClientPreloads {

    /** A texture a material names, let go of once nothing draws it ({@link ESTextureCache#release}). */
    private record Texture(String name) implements Preloaded {
        @Override
        public void release(ESAssets library) {
            ESTextureCache.release(name);
        }

        @Override
        public void keep(ESAssets library) {
            ESTextureCache.keep(name);
        }
    }

    private ClientPreloads() {}

    public static void register() {
        Preloader.installFx(
                fx -> {
                    ResourceLocation id = ResourceLocation.tryParse(fx);
                    return id == null ? CompletableFuture.completedFuture(null) : FXHelper.preload(id);
                },
                fx -> {
                    ResourceLocation id = ResourceLocation.tryParse(fx);
                    if (id != null) {
                        FXHelper.preloadNow(id);
                    }
                });
        Preloads.object(PlaysPhotonFx.class, (notify, context) -> context.fx(notify.fx()));
        Preloads.object(PhotonFxPlayerComponent.class, (player, context) -> context.fx(player.fx()));
        Preloads.object(PostEffectTrack.class, (track, context) -> {
            if (context.clientSide() && !track.effect().isEmpty()) {
                context.onGameThread(() -> compilePostEffect(track.effect()));
            }
        });

        Preloads.kind(ESAssetKinds.MESH, (mesh, ref, context) -> {
            if (context.clientSide()) {
                context.onGameThread(() -> MeshRenderCache.get(mesh));
            }
        });
        Preloads.kind(ESAssetKinds.MATERIAL, (material, ref, context) -> {
            if (!context.clientSide() || !(material instanceof MaterialData data)) {
                return;
            }
            for (MaterialValue value : data.params().values()) {
                if (value.type() != MaterialParamType.TEXTURE) {
                    continue;
                }
                TextureBinding texture = value.asTexture();
                if (texture.isEmpty() || texture.source() != null) {
                    continue; // a source resolves itself where it draws (a player's skin, an atlas)
                }
                ESTextureCache.Prefetched decoded = ESTextureCache.prefetch(texture.ref());
                if (decoded != null) {
                    context.onGameThread(decoded::upload, decoded::discard);
                }
                context.loaded(new Texture(texture.ref()));
            }
            // the variants a character or a prop draws with, batched or not; the deformed ones need a slot in the
            // deformation pool first, which is the draw's to ask for. The shader is looked up there too: a shader
            // graph is found, and compiled, by the render thread (doc 77 §3.1)
            for (MeshRenderData.Binding binding :
                    new MeshRenderData.Binding[] {MeshRenderData.Binding.RIGID, MeshRenderData.Binding.SKINNED}) {
                for (boolean instanced : new boolean[] {false, true}) {
                    ShaderPrograms.Variant variant = ShaderPrograms.Variant.of(binding, instanced);
                    context.onGameThread(() -> ShaderPrograms.get(data.shader(), variant));
                    if (DrawMaterial.blends(data.blend())) {
                        context.onGameThread(
                                () -> ShaderPrograms.get(data.shader(), ShaderPrograms.Purpose.REFRACTION, variant));
                    }
                    context.onGameThread(() -> {
                        ShaderPrograms.Purpose beside =
                                ShaderPrograms.program(data.shader()).besidePack();
                        if (beside != ShaderPrograms.Purpose.SURFACE && IrisCompat.isUsingShaderPack()) {
                            ShaderPrograms.get(data.shader(), beside, variant);
                        }
                    });
                }
            }
            // a graph under a shader pack is drawn by the pack's programs with it in them: started here, and built over
            // the next frames while whatever wears it is still on its way
            context.onGameThread(() -> {
                GraphSurface surface = IrisCompat.isUsingShaderPack()
                        ? ShaderPrograms.program(data.shader()).packSurface()
                        : null;
                if (surface != null) {
                    surface.prepare(DrawMaterial.blends(data.blend()));
                }
            });
        });
    }

    /** The first one asked for has Photon make its whole library of them, then every pass compiles its shader. */
    private static void compilePostEffect(String name) {
        IResourcePath path;
        try {
            path = PhotonPostFX.parsePath(name);
        } catch (RuntimeException e) {
            return; // the track says so as it starts
        }
        CompiledEffect effect = path == null ? null : PostEffectStack.resolveEffect(path);
        if (effect == null) {
            return;
        }
        for (CompiledEffect.CompiledPass pass : effect.passes()) {
            if (pass.customShader() != null) {
                CustomShaderPass.getShader(pass.customShader());
            } else {
                FullscreenGraphRuntime.Entry graph = FullscreenGraphRuntime.get(pass.graphPath());
                if (graph != null) {
                    graph.shader();
                }
            }
        }
    }
}
