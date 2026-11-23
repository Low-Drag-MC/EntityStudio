package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.util.IdentityWeakCache;
import com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.locale.Language;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * The editor's half of each asset kind, registered by kind on the client: the {@link Resource} that holds it (where
 * the client loads it from) and how its picker draws a value.
 *
 * <p>This is where an add-on plugs its own resource type in: register the kind with {@code ESAssetKinds.register} on
 * both sides, then its resource here on the client. A kind with no picker still gets a row (a plain text box holding
 * the reference) rather than nothing.
 */
public final class AssetPickers {

    private record Picker<R, T>(
            Resource<R> resource,
            Class<R> storedClass,
            BiFunction<String, R, ? extends T> load,
            Function<String, IGuiTexture> preview,
            @Nullable IdentityWeakCache<R, Map<String, T>> loaded) {

        Configurator row(String name, Supplier<String> getter, Consumer<String> setter) {
            return new AssetRefConfigurator<>(name, getter, setter, resource, storedClass, preview);
        }

        @Nullable
        T find(String ref, boolean rescan) {
            R stored = rescan ? AssetLookup.findByRef(resource, ref) : AssetLookup.findKnown(resource, ref);
            if (stored == null) {
                return null;
            }
            if (loaded == null) {
                return load.apply(ref, stored);
            }
            // an editor tab edits a copy and a save puts a new object in the library (InputAssetContainer), so the
            // object asked for is never changed under what was made of it
            Map<String, T> byRef = loaded.get(stored, key -> new ConcurrentHashMap<>());
            T made = byRef.get(ref);
            if (made == null) {
                made = load.apply(ref, stored);
                if (made != null) {
                    T won = byRef.putIfAbsent(ref, made);
                    made = won != null ? won : made;
                }
            }
            return made;
        }
    }

    private static final Map<ESAssetKind<?>, Picker<?, ?>> PICKERS = new LinkedHashMap<>();
    /**
     * Kinds whose row is not the plain asset picker, because not every value of that kind comes from the library. An
     * addition to the {@link #register} entry, not a replacement for it.
     */
    private static final Map<ESAssetKind<?>, RowFactory> CUSTOM_ROWS = new HashMap<>();

    /** Builds the Inspector row for one reference field. */
    @FunctionalInterface
    public interface RowFactory {
        Configurator row(String name, Supplier<String> getter, Consumer<String> setter);
    }

    private AssetPickers() {}

    /**
     * A kind whose resource holds the kind's own values. Its {@code registered} folder ({@link RegisteredFolders})
     * lists what Java registered as it is; an id registered as code, not as a value of the kind, is listed as a stand-in
     * tag for a kind of tags, and not at all for any other — see the next overload.
     */
    public static <T> void register(ESAssetKind<T> kind, Resource<T> resource, Function<String, IGuiTexture> preview) {
        register(kind, resource, preview, null);
    }

    /**
     * As above, with what the {@code registered} folder lists for an id registered as code rather than a value of the
     * kind — an interface built in Java, for a kind whose values are templates.
     */
    public static <T> void register(
            ESAssetKind<T> kind,
            Resource<T> resource,
            Function<String, IGuiTexture> preview,
            @Nullable Function<String, T> standIn) {
        PICKERS.put(kind, new Picker<>(resource, kind.valueClass(), (ref, stored) -> stored, preview, null));
        RegisteredFolders.add(
                resource,
                kind,
                id -> {
                    T registered = ESAssets.registeredAsset(kind, id);
                    if (registered != null) {
                        return RegisteredFolders.Listed.value(registered);
                    }
                    T code = standIn != null ? standIn.apply(id) : standInTag(kind.valueClass(), id);
                    return code == null ? null : RegisteredFolders.Listed.standIn(code);
                },
                // a stand-in of a kind's own is a page in the language it was made in, and the folder is first
                // listed during client setup, before the mods' languages are loaded: made again on each (re)load
                standIn != null ? Language::getInstance : () -> null);
    }

    /**
     * For a resource that holds the editor's form of an asset rather than the kind's (an effect's document):
     * {@code load} turns what the library holds into what the kind's callers get, and {@code libraryForm} what Java
     * registered into what the {@code registered} folder lists — null where it is code (a rig whose logic is Java),
     * listed then as a stand-in tag for a resource of tags.
     *
     * <p>{@code load} is called once per object the library holds and reference asked by, and the result kept while
     * that object is: the same asset unchanged is the same instance ({@code AssetSource}'s contract), and a save — a
     * new object — is made afresh.
     */
    public static <R, T> void register(
            ESAssetKind<T> kind,
            Resource<R> resource,
            Class<R> storedClass,
            BiFunction<String, R, ? extends T> load,
            Function<? super T, ? extends R> libraryForm,
            Function<String, IGuiTexture> preview) {
        PICKERS.put(kind, new Picker<>(resource, storedClass, load, preview, new IdentityWeakCache<>()));
        RegisteredFolders.add(
                resource,
                kind,
                id -> {
                    T registered = ESAssets.registeredAsset(kind, id);
                    R form = registered == null ? null : libraryForm.apply(registered);
                    if (form != null) {
                        return RegisteredFolders.Listed.value(form);
                    }
                    R code = standInTag(storedClass, id);
                    return code == null ? null : RegisteredFolders.Listed.standIn(code);
                },
                () -> null);
    }

    /** A stand-in tag for a resource of tags, or null for any other. */
    @Nullable
    private static <R> R standInTag(Class<R> storedClass, String id) {
        return storedClass == CompoundTag.class ? storedClass.cast(RegisteredFolders.standInTag(id)) : null;
    }

    /**
     * Overrides the row a kind draws, keeping its {@link #register} entry for everything else: for a kind whose values
     * are ids rather than library resources (a prefab, a scene), so the row searches them.
     */
    public static void registerRow(ESAssetKind<?> kind, RowFactory factory) {
        CUSTOM_ROWS.put(kind, factory);
    }

    /** The resource holding the kind, or null for a kind no resource was registered for. */
    @Nullable
    public static Resource<?> resourceOf(ESAssetKind<?> kind) {
        Picker<?, ?> picker = PICKERS.get(kind);
        return picker == null ? null : picker.resource();
    }

    /**
     * The asset {@code ref} names in the editor's library, as the kind's value; null when no resource holds the kind.
     */
    @Nullable
    public static <T> T find(ESAssetKind<T> kind, String ref) {
        Picker<?, ?> picker = PICKERS.get(kind);
        return picker == null ? null : kind.cast(picker.find(ref, true));
    }

    /** {@link #find} without rescanning the library's folders ({@link AssetLookup#findKnown}). */
    @Nullable
    public static <T> T findKnown(ESAssetKind<T> kind, String ref) {
        Picker<?, ?> picker = PICKERS.get(kind);
        return picker == null ? null : kind.cast(picker.find(ref, false));
    }

    /**
     * The library stops holding, or holds again, what {@code ref} names ({@code ResourceInstance.release}). What was
     * made of it ({@link Picker#loaded}) goes with it: kept by the stored object, which is all it holds.
     */
    public static void hold(ESAssetKind<?> kind, String ref, boolean held) {
        Picker<?, ?> picker = PICKERS.get(kind);
        IResourcePath path = picker == null ? null : AssetLookup.pathOf(picker.resource(), ref);
        if (path == null) {
            return;
        }
        if (held) {
            picker.resource().getResourceInstance().keep(path);
        } else {
            picker.resource().getResourceInstance().release(path);
        }
    }

    /** Every registered resource, in registration order: the Resources panel shows each. */
    public static List<Resource<?>> resources() {
        List<Resource<?>> resources = new ArrayList<>();
        for (Picker<?, ?> picker : PICKERS.values()) {
            if (!resources.contains(picker.resource())) {
                resources.add(picker.resource());
            }
        }
        return resources;
    }

    /** The kind's picker row, or a text box for a kind nobody registered a picker for. */
    public static Configurator row(
            String name, @Nullable ESAssetKind<?> kind, Supplier<String> getter, Consumer<String> setter) {
        RowFactory custom = kind == null ? null : CUSTOM_ROWS.get(kind);
        if (custom != null) {
            return custom.row(name, getter, setter);
        }
        Picker<?, ?> picker = kind == null ? null : PICKERS.get(kind);
        if (picker == null) {
            return new StringConfigurator(name, getter, setter, "", true);
        }
        return picker.row(name, getter, setter);
    }
}
