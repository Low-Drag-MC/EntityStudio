package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.animgraph.AnimBlueprintSource;
import com.lowdragmc.entitystudio.core.util.RegistryRefs;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Animation Blueprints the mod builds in Java, addressed like any other — what {@link BuiltInPrefabs} does for
 * prefabs: one lookup in front of the asset library, for a blueprint code owns that has to exist on a fresh install, a
 * dedicated server with no assets and in a GameTest world.
 *
 * <p>Registered ids shadow a file of the same name, deliberately: the id is a name something relies on, and a file that
 * took it would break that rather than override it.
 *
 * <p>Registered eagerly on both dists ({@link #bootstrap()}, from common setup), not on class load: a component
 * resolves its blueprint before anything has touched the class, and a client that missed it renders the bind pose
 * while the server thinks the character is animating. See {@link BuiltInPrefabs}.
 *
 * <p>Code rather than a value of {@link ESAssetKinds#BLUEPRINT} (a blueprint file), so {@link #SOURCE} lists the ids
 * and hands nothing over: the editor shows each in the Animation Blueprints page's {@code registered} folder as an
 * entry that opens a description, and a component asks {@link #get} before the library.
 */
public final class BuiltInBlueprints {

    private static final Map<ResourceLocation, AnimBlueprintSource> BY_ID = new LinkedHashMap<>();

    /** The registered ids, for whoever lists what Java registered ({@link ESAssets#registeredRefs}). */
    public static final AssetSource SOURCE = new AssetSource() {
        @Nullable
        @Override
        public <T> T find(ESAssetKind<T> kind, String ref) {
            return null;
        }

        @Override
        public List<String> refs(ESAssetKind<?> kind) {
            return kind == ESAssetKinds.BLUEPRINT ? idStrings() : List.of();
        }
    };

    private BuiltInBlueprints() {}

    /**
     * Every built-in this mod ships, so that both ends of a connection have the same set. Idempotent. Named rather than
     * scanned, like {@code BuiltInPrefabs.bootstrap}: an annotation scan needs the mod list.
     *
     * <p>Empty today: the places that build a graph in code (the montage editor's preview, a host handing a component
     * a graph) pass it through {@code AnimationBlueprintComponent.setBlueprintSource} rather than by reference. This is
     * for a mod writing a character's blueprint in Java and naming it from a prefab.
     */
    public static synchronized void bootstrap() {}

    /**
     * Declares a built-in. The source is asked for a graph per rebuild, not once: a host may ask again with a
     * different root motion mode, which is a different graph. Registering twice under one id keeps the first, so a
     * class initialiser that runs twice cannot leave two blueprints under one name.
     */
    public static synchronized void register(ResourceLocation id, AnimBlueprintSource source) {
        BY_ID.putIfAbsent(id, source);
    }

    /**
     * The source registered under this reference — the bare id, or the panel's spelling of it — or null, in which case
     * the caller falls through to the asset library. Parsed as a {@link ResourceLocation} rather than matched as a
     * string, so a file reference ({@code file(./ldlib2/assets/…)}, whose brackets a resource location cannot hold)
     * can never be found here.
     */
    @Nullable
    public static synchronized AnimBlueprintSource get(@Nullable String ref) {
        if (ref == null || ref.isEmpty()) {
            return null;
        }
        ResourceLocation id = ResourceLocation.tryParse(RegistryRefs.bareId(ref));
        return id == null ? null : BY_ID.get(id);
    }

    /** Every registered id, in registration order. */
    public static synchronized List<ResourceLocation> ids() {
        return List.copyOf(BY_ID.keySet());
    }

    private static synchronized List<String> idStrings() {
        return BY_ID.keySet().stream().map(ResourceLocation::toString).toList();
    }
}
