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

    private AssetPickers() {
    }

    public static <T> void register(ESAssetKind kind, Resource<T> resource, Class<T> valueClass,
                                    Function<String, IGuiTexture> preview) {
        PICKERS.put(kind, new Picker<>(resource, valueClass, preview));
    }

    /** Whether a picker is registered for the kind. */
    public static boolean has(@Nullable ESAssetKind kind) {
        return kind != null && PICKERS.containsKey(kind);
    }

    /** The kind's picker row, or a text box for a kind nobody registered a picker for. */
    public static Configurator row(String name, @Nullable ESAssetKind kind,
                                   Supplier<String> getter, Consumer<String> setter) {
        Picker<?> picker = kind == null ? null : PICKERS.get(kind);
        if (picker == null) {
            return new StringConfigurator(name, getter, setter, "", true);
        }
        return picker.row(name, getter, setter);
    }
}
