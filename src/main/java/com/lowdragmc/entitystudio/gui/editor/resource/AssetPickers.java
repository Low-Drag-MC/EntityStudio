package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * <b>The editor's half of each asset kind</b>, registered by kind on the client: the {@link Resource}
 * that holds it — which is where the client loads it from — and how its picker draws a value.
 *
 * <p>This is where an add-on plugs its own resource type in: register the kind with
 * {@code ESAssetKinds.register} on both sides, then its resource here on the client. A kind with no
 * picker still gets a row — a plain text box holding the reference — rather than nothing.
 */
public final class AssetPickers {

    private record Picker<R, T>(Resource<R> resource, Class<R> storedClass,
                                BiFunction<String, R, ? extends T> load, Function<String, IGuiTexture> preview) {

        Configurator row(String name, Supplier<String> getter, Consumer<String> setter) {
            return new AssetRefConfigurator<>(name, getter, setter, resource, storedClass, preview);
        }

        @Nullable
        T find(String ref) {
            R stored = AssetLookup.findByRef(resource, ref);
            return stored == null ? null : load.apply(ref, stored);
        }
    }

    private static final Map<ESAssetKind<?>, Picker<?, ?>> PICKERS = new LinkedHashMap<>();
    /**
     * Kinds whose row is not the plain asset picker — because not every value of that kind comes
     * from the library. An addition to the {@link #register} entry, not a replacement for it.
     */
    private static final Map<ESAssetKind<?>, RowFactory> CUSTOM_ROWS = new HashMap<>();

    /** Builds the Inspector row for one reference field. */
    @FunctionalInterface
    public interface RowFactory {
        Configurator row(String name, Supplier<String> getter, Consumer<String> setter);
    }

    private AssetPickers() {
    }

    public static <T> void register(ESAssetKind<T> kind, Resource<T> resource, Function<String, IGuiTexture> preview) {
        register(kind, resource, kind.valueClass(), (ref, stored) -> stored, preview);
    }

    /**
     * For a resource that holds the editor's form of an asset rather than the kind's — an effect's
     * document: {@code load} turns what the library holds into what the kind's callers get.
     *
     * <p>⚠️ Called on every ask, so what an author edits in place is seen at once; the result is a new
     * instance each time, which is an edit on every call to a caller that watches identity.
     */
    public static <R, T> void register(ESAssetKind<T> kind, Resource<R> resource, Class<R> storedClass,
                                       BiFunction<String, R, ? extends T> load,
                                       Function<String, IGuiTexture> preview) {
        PICKERS.put(kind, new Picker<>(resource, storedClass, load, preview));
    }

    /**
     * Overrides the row a kind draws, keeping its {@link #register} entry for everything else — for a
     * kind some of whose values are not assets at all: an Animation Blueprint registered in Java has
     * no file to browse to, so the row offers it beside the library.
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

    /** The asset {@code ref} names in the editor's library, as the kind's value; null when no resource holds the kind. */
    @Nullable
    public static <T> T find(ESAssetKind<T> kind, String ref) {
        Picker<?, ?> picker = PICKERS.get(kind);
        return picker == null ? null : kind.cast(picker.find(ref));
    }

    /** Every registered resource, in registration order — the Resources panel shows each. */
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
    public static Configurator row(String name, @Nullable ESAssetKind<?> kind,
                                   Supplier<String> getter, Consumer<String> setter) {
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
