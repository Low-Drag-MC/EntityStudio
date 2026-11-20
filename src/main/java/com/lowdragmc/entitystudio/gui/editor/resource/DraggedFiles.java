package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.lowdraglib2.editor.ui.browser.AssetBrowser;
import java.io.File;
import java.util.function.Function;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/** Files dragged from the asset browser, as the id a field takes. */
public final class DraggedFiles {

    private DraggedFiles() {}

    /**
     * The one id the dragged files give by {@code idFor} — a prefab's, a scene's — or null when they give none, or
     * several: which of them the field would take is not for it to guess.
     */
    @Nullable
    public static ResourceLocation single(@Nullable Object dragged, Function<File, ResourceLocation> idFor) {
        if (!(dragged instanceof AssetBrowser.DraggedAssets assets)) {
            return null;
        }
        ResourceLocation found = null;
        for (File file : assets.files()) {
            ResourceLocation id = idFor.apply(file);
            if (id != null) {
                if (found != null && !found.equals(id)) {
                    return null;
                }
                found = id;
            }
        }
        return found;
    }
}
