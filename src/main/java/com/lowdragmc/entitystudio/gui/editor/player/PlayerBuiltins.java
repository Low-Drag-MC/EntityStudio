package com.lowdragmc.entitystudio.gui.editor.player;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubjects;
import com.lowdragmc.entitystudio.runtime.player.PlayerModelAssets;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.lowdraglib2.editor.resource.BuiltinResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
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
 * skin-layer material and the blueprint, each listed under {@code built-in} on its kind's Resources tab beside the
 * engine's own, where an author picks, opens and copies them like any asset.
 *
 * <p>The same objects {@link PlayerModelAssets} serves the runtime, not copies: a library hands out one instance per
 * asset, and an editor tells "changed under me" by identity.
 *
 * <p>Lazy, unlike LDLib2's built-in provider, which is handed every value as the library is built: every client builds
 * its libraries on its first asset lookup, in every world, and decoding a hundred clips and assembling a blueprint there
 * is a hitch for a player who never uses the model. So the kind's built-in provider is swapped, after LDLib2 has filled
 * it, for one that keeps what it held and adds the player's by name: the names come from the bundle's index, read the
 * first time something lists them, and each asset is made the first time it is asked for.
 */
public final class PlayerBuiltins {

    /** LDLib2's built-in provider's name: a path reads {@code built-in(built-in:es_player_idle)}. */
    public static final String PROVIDER = "built-in";

    static {
        // with the assets, before anything can open one: the skeleton's clips, blend spaces and the skeleton itself
        // preview on the player, which no file or import records for a built-in
        PreviewSubjects.registerBuiltInSkeleton(
                PlayerModelAssets.SKELETON, PreviewSubject.prefab(PlayerPrefab.ID_STRING));
    }

    private PlayerBuiltins() {}

    /** Every asset of {@code kind} the player has, under the name its references use. Call after LDLib2's. */
    public static <T> void install(ResourceInstance<T> instance, ESAssetKind<T> kind) {
        install(
                instance,
                () -> PlayerModelAssets.INSTANCE.refs(kind),
                ref -> PlayerModelAssets.INSTANCE.find(kind, ref));
    }

    /** The blueprint, {@value PlayerModelAssets#BLUEPRINT}, built by {@link PlayerBlueprintAsset}. */
    public static void installBlueprint(ResourceInstance<CompoundTag> instance) {
        install(instance, () -> List.of(PlayerModelAssets.BLUEPRINT), name -> PlayerBlueprintAsset.tag());
    }

    private static <T> void install(
            ResourceInstance<T> instance, Supplier<List<String>> names, Function<String, T> make) {
        Lazy<T> lazy = new Lazy<>(instance, names, make);
        List<IResourceProvider<T>> builtins = instance.getBuiltinProviders().get(BuiltinResourceProvider.TYPE);
        if (builtins != null) {
            for (int i = 0; i < builtins.size(); i++) {
                if (builtins.get(i) instanceof BuiltinResourceProvider<T> plain
                        && !(plain instanceof Lazy)
                        && PROVIDER.equals(plain.getName())) {
                    // what LDLib2 and the Resource put in (the engine's own materials, say) stays, listed first
                    for (Map.Entry<IResourcePath, T> entry : plain) {
                        lazy.keep(entry.getKey(), entry.getValue());
                    }
                    // in its place: built-ins are the first providers a panel lists and a bare name resolves
                    // against, and a remove and an add would put them after the global folder and the import cache
                    builtins.set(i, lazy);
                    instance.clearCache();
                    return;
                }
            }
        }
        instance.addBuiltinProvider(lazy);
    }

    private static final class Lazy<T> extends BuiltinResourceProvider<T> {

        private final Supplier<List<String>> names;
        private final Function<String, T> make;
        /** What was handed over already made, in the order it was listed. */
        private final Set<IResourcePath> kept = new LinkedHashSet<>();

        @Nullable
        private Set<IResourcePath> paths;

        private Lazy(ResourceInstance<T> instance, Supplier<List<String>> names, Function<String, T> make) {
            super(PROVIDER, instance);
            this.names = names;
            this.make = make;
        }

        private synchronized void keep(IResourcePath path, T value) {
            kept.add(path);
            contents.put(path, value);
        }

        /**
         * Read once; a failure lists nothing rather than taking the library down with it, every file of the kind
         * included.
         */
        private synchronized Set<IResourcePath> paths() {
            if (paths == null) {
                Set<IResourcePath> listed = new LinkedHashSet<>(kept);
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
