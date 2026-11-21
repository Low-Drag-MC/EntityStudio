package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.gui.editor.resource.DraggedFiles;
import com.lowdragmc.entitystudio.runtime.prefab.BuiltInPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.prefab.SpawnParameters;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * A prefab, picked from every prefab installed — the row a prefab reference draws (a target actor's reticle class, a
 * spawning node's class, doc 41 §17.10), where Unreal draws a class picker: the built-ins, which are the native
 * classes, then the library's.
 *
 * <p>A prefab is an id rather than a library resource (doc 17 §3.1), so there is no resource dialog to open; this
 * searches the installed ids instead, as the preview's chooser does ({@code PreviewRows.prefabRow}) without its "has a
 * rig" filter (a reticle is a circle on the ground). A prefab's file dragged from the asset browser is taken too, as
 * the Hierarchy and the Game view take one.
 */
public final class PrefabRefRow {

    private PrefabRefRow() {}

    public static SearchComponentConfigurator<String> row(
            String name, Supplier<String> getter, Consumer<String> setter) {
        return classRow(name, null, getter, setter);
    }

    /**
     * Only the prefabs whose template {@code accepts} — Unreal's {@code TSubclassOf}: a target actor class
     * lists what has a target actor at its root.
     */
    public static SearchComponentConfigurator<String> classRow(
            String name, @Nullable Predicate<ESObject> accepts, Supplier<String> getter, Consumer<String> setter) {
        List<ResourceLocation> ids = new ArrayList<>(BuiltInPrefabs.ids());
        for (ResourceLocation id : PrefabLoader.list()) {
            if (!ids.contains(id)) {
                ids.add(id);
            }
        }
        List<String> candidates = new ArrayList<>();
        ESAssets assets = ESAssets.installed(true);
        for (ResourceLocation id : ids) {
            ESObject template = accepts == null ? null : SpawnParameters.classTemplate(id, assets);
            if (accepts == null || (template != null && accepts.test(template))) {
                candidates.add(id.toString());
            }
        }
        return IdRefRow.row(name, candidates, object -> dropped(object, accepts), getter, setter);
    }

    @Nullable
    private static String dropped(@Nullable Object object, @Nullable Predicate<ESObject> accepts) {
        ResourceLocation id = DraggedFiles.single(object, PrefabLoader::idFor);
        if (id == null) {
            return null;
        }
        if (accepts != null) {
            ESObject template = SpawnParameters.classTemplate(id, ESAssets.installed(true));
            if (template == null || !accepts.test(template)) {
                return null;
            }
        }
        return id.toString();
    }
}
