package com.lowdragmc.entitystudio.gui.editor.player;

import com.lowdragmc.entitystudio.core.util.RegistryRefs;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubjects;
import com.lowdragmc.entitystudio.runtime.player.PlayerModelAssets;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * The built-in player's assets as the editor lists them (doc 71 §12): in each kind's {@code registered} folder, as
 * everything Java registers is. {@link PlayerModelAssets} serves the model, skeleton, clips and blend spaces on both
 * sides; the blueprint, which only editor code can assemble, is served here, to the client's library alone.
 */
public final class PlayerBuiltins {

    private PlayerBuiltins() {}

    /** At client setup, before the editor's libraries are built. */
    public static void register() {
        // no file or import records a built-in's preview subject, so it is set here, before anything can open one
        PreviewSubject player = PreviewSubject.prefab(PlayerPrefab.ID_STRING);
        PreviewSubjects.registerBuiltInSkeleton(PlayerModelAssets.SKELETON, player);
        PreviewSubjects.registerBuiltInAsset(PlayerModelAssets.CLOAK_COLLISION, player);
        ESAssets.registerSource(new BlueprintSource());
    }

    /** {@value PlayerModelAssets#BLUEPRINT}, built the first time it is asked for. */
    private static final class BlueprintSource implements AssetSource {

        @Nullable
        @Override
        public <T> T find(ESAssetKind<T> kind, String ref) {
            // the panel's spelling too: a registered source is asked with it directly (ESAssets.registeredAsset)
            String id = RegistryRefs.isPickerRef(ref) ? RegistryRefs.bareId(ref) : ref;
            return kind == ESAssetKinds.BLUEPRINT && PlayerModelAssets.BLUEPRINT.equals(id)
                    ? kind.cast(PlayerBlueprintAsset.tag())
                    : null;
        }

        @Override
        public List<String> refs(ESAssetKind<?> kind) {
            return kind == ESAssetKinds.BLUEPRINT ? List.of(PlayerModelAssets.BLUEPRINT) : List.of();
        }

        /** A server, an integrated one included, runs no pose graph, and the editor's graph models are not its to build. */
        @Override
        public boolean isClientOnly() {
            return true;
        }
    }
}
