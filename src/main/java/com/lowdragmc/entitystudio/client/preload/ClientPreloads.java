package com.lowdragmc.entitystudio.client.preload;

import com.lowdragmc.entitystudio.client.fx.PhotonFxPlayerComponent;
import com.lowdragmc.entitystudio.client.material.ShaderPrograms;
import com.lowdragmc.entitystudio.client.notify.PlaysPhotonFx;
import com.lowdragmc.entitystudio.client.render.ESTextureCache;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderCache;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialParamType;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.ShaderDescription;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.preload.Preloaded;
import com.lowdragmc.entitystudio.runtime.preload.Preloader;
import com.lowdragmc.entitystudio.runtime.preload.Preloads;
import com.lowdragmc.photon.client.fx.FXHelper;
import java.util.concurrent.CompletableFuture;
import net.minecraft.resources.ResourceLocation;

/**
 * What only a client preloads (doc 66 §5.4): the Photon effects things name, handed to Photon's own preload; a
 * mesh's buffers uploaded; the shader programs a material draws with compiled; its textures read and decoded off the
 * render thread and uploaded on it. All of it otherwise happens in the first frame that draws them.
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
            ShaderDescription shader = data.shader();
            if (shader != null) {
                // the variants a character or a prop draws with, batched or not; the deformed ones need a slot in
                // the deformation pool first, which is the draw's to ask for
                for (MeshRenderData.Binding binding :
                        new MeshRenderData.Binding[] {MeshRenderData.Binding.RIGID, MeshRenderData.Binding.SKINNED}) {
                    for (boolean instanced : new boolean[] {false, true}) {
                        context.onGameThread(
                                () -> ShaderPrograms.get(shader, ShaderPrograms.Variant.of(binding, instanced)));
                    }
                }
            }
        });
    }
}
