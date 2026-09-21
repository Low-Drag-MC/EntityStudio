package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * <b>The editor's picker for each asset kind</b>, registered by kind on the client — the half of
 * an asset kind the runtime cannot know: which {@link Resource} browses it, what the values are,
 * how to draw one.
 *
 * <p>This is where an add-on plugs its own resource type in: register the kind with
 * {@code ESAssetKinds.register} on both sides, then the picker here on the client. A kind with no
 * picker still gets a row — a plain text box holding the reference — rather than nothing.
 */
public final class AssetPickers {

    private record Picker<T>(Resource<T> resource, Class<T> valueClass, Function<String, IGuiTexture> preview) {

        Configurator row(String name, Supplier<String> getter, Consumer<String> setter) {
            return new AssetRefConfigurator<>(name, getter, setter, resource, valueClass, preview);
        }
    }

    private static final Map<ESAssetKind, Picker<?>> PICKERS = new HashMap<>();
    /**
     * Kinds whose row is not the plain asset picker — because not every value of that kind comes
     * from the library.
     *
     * <p>Beside {@link #PICKERS} rather than a field on {@code Picker} so a kind that needs one
     * still declares its resource, preview and value class the ordinary way: the custom row is an
     * addition to the picker, not a replacement for the registration.
     */
    private static final Map<ESAssetKind, RowFactory> CUSTOM_ROWS = new HashMap<>();

    /** Builds the Inspector row for one reference field. */
    @FunctionalInterface
    public interface RowFactory {
        Configurator row(String name, Supplier<String> getter, Consumer<String> setter);
    }

    /**
     * Overrides the row a kind draws, keeping its {@link #register} entry for everything else.
     *
     * <p>What this is for: a kind some of whose values are not assets at all. An Animation
     * Blueprint may be one registered in Java, which has no file to browse to and no asset value —
     * so the row has to offer it beside the library rather than inside it.
     */
    public static void registerRow(ESAssetKind kind, RowFactory factory) {
        CUSTOM_ROWS.put(kind, factory);
    }

    private AssetPickers() {
    }

    public static <T> void register(ESAssetKind kind, Resource<T> resource, Class<T> valueClass,
                                    Function<String, IGuiTexture> preview) {
        PICKERS.put(kind, new Picker<>(resource, valueClass, preview));
    }

    /** The kind's picker row, or a text box for a kind nobody registered a picker for. */
    public static Configurator row(String name, @Nullable ESAssetKind kind,
                                   Supplier<String> getter, Consumer<String> setter) {
        RowFactory custom = kind == null ? null : CUSTOM_ROWS.get(kind);
        if (custom != null) {
            return custom.row(name, getter, setter);
        }
        Picker<?> picker = kind == null ? null : PICKERS.get(kind);
        if (picker == null) {
            return new StringConfigurator(name, getter, setter, "", true);
        }
        return picker.row(name, getter, setter);
    }
}
