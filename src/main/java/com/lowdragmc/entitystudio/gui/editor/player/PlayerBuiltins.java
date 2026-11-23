package com.lowdragmc.entitystudio.gui.editor.player;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.player.PlayerModelAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.lowdraglib2.editor.resource.BuiltinResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceInstance;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * The built-in player's assets as the editor's built-ins (doc 71 §12): its skeleton, meshes, clips, blend spaces, the
 * skin-layer material and the blueprint, each listed under {@code built-in › player} on its kind's Resources tab, where
 * an author picks, opens and copies them like any asset.
 *
 * <p>The same objects {@link PlayerModelAssets} serves the runtime, not copies: a library hands out one instance per
 * asset, and an editor tells "changed under me" by identity.
 *
 * <p>Lazy, unlike a plain built-in provider, which is handed every value as the library is built: every client builds
 * its libraries on its first asset lookup, in every world, and decoding a hundred clips and assembling a blueprint there
 * is a hitch for a player who never uses the model. Here the names come from the bundle's index, read the first time
 * something lists them, and each asset is made the first time it is asked for.
 */
public final class PlayerBuiltins {

    /** The provider's name: a path reads {@code built-in(player:es_player_idle)}. */
    public static final String PROVIDER = "player";

    private PlayerBuiltins() {}

    /** Every asset of {@code kind} the player has, under the name its references use. */
    public static <T> BuiltinResourceProvider<T> provider(ResourceInstance<T> instance, ESAssetKind<T> kind) {
        return new Lazy<>(
                instance,
                () -> PlayerModelAssets.INSTANCE.refs(kind),
                ref -> PlayerModelAssets.INSTANCE.find(kind, ref));
    }

    /** The blueprint, {@value PlayerModelAssets#BLUEPRINT}, built by {@link PlayerBlueprintAsset}. */
    public static BuiltinResourceProvider<CompoundTag> blueprint(ResourceInstance<CompoundTag> instance) {
        return new Lazy<>(instance, () -> List.of(PlayerModelAssets.BLUEPRINT), name -> PlayerBlueprintAsset.tag());
    }

    private static final class Lazy<T> extends BuiltinResourceProvider<T> {

        private final Supplier<List<String>> names;
        private final Function<String, T> make;

        @Nullable
        private Set<IResourcePath> paths;

        private Lazy(ResourceInstance<T> instance, Supplier<List<String>> names, Function<String, T> make) {
            super(PROVIDER, instance);
            this.names = names;
            this.make = make;
        }

        /**
         * Read once; a failure lists nothing rather than taking the library down with it, every file of the kind
         * included.
         */
        private synchronized Set<IResourcePath> paths() {
            if (paths == null) {
                Set<IResourcePath> listed = new LinkedHashSet<>();
                try {
                    for (String name : names.get()) {
                        listed.add(createSubPath(name));
                    }
                } catch (RuntimeException e) {
                    EntityStudio.LOGGER.error("the built-in player's assets could not be listed", e);
                }
                paths = listed;
            }
            return paths;
        }

        @Override
        public boolean hasResource(IResourcePath path) {
            return paths().contains(path);
        }

        @Nullable
        @Override
        public synchronized T getResource(IResourcePath path) {
            T made = contents.get(path);
            if (made != null || !hasResource(path)) {
                return made;
            }
            try {
                made = make.apply(getResourceName(path));
            } catch (RuntimeException e) {
                EntityStudio.LOGGER.error("the built-in player's {} could not be made", getResourceName(path), e);
                return null;
            }
            if (made != null) {
                contents.put(path, made);
            }
            return made;
        }

        @Nullable
        @Override
        public synchronized T getLoadedResource(IResourcePath path) {
            return contents.get(path);
        }

        /** The names, each value made only when it is read. */
        @Override
        public Iterator<Map.Entry<IResourcePath, T>> iterator() {
            return paths().stream()
                    .map(path -> (Map.Entry<IResourcePath, T>) new Entry(path))
                    .iterator();
        }

        private final class Entry implements Map.Entry<IResourcePath, T> {
            private final IResourcePath path;

            private Entry(IResourcePath path) {
                this.path = path;
            }

            @Override
            public IResourcePath getKey() {
                return path;
            }

            @Override
            public T getValue() {
                return getResource(path);
            }

            @Override
            public T setValue(T value) {
                throw new UnsupportedOperationException("a built-in is not written to");
            }
        }
    }
}
