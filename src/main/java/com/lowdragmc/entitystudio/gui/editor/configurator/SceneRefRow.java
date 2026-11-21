package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.gui.editor.resource.DraggedFiles;
import com.lowdragmc.entitystudio.runtime.scene.SceneLoader;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.resources.ResourceLocation;

/**
 * A scene, picked from every scene saved — the row a scene reference draws (Place Scene's Scene, doc 65 §10.26): an id
 * rather than a library resource, as a prefab is, so searched, or a scene's file dragged from the asset browser.
 */
public final class SceneRefRow {

    private SceneRefRow() {}

    public static SearchComponentConfigurator<String> row(
            String name, Supplier<String> getter, Consumer<String> setter) {
        return IdRefRow.row(
                name,
                SceneLoader.list().stream().map(ResourceLocation::toString).toList(),
                object -> {
                    ResourceLocation id = DraggedFiles.single(object, SceneLoader::idFor);
                    return id == null ? null : id.toString();
                },
                getter,
                setter);
    }
}
