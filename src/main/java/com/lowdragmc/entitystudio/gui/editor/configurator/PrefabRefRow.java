package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.gui.editor.resource.DraggedFiles;
import com.lowdragmc.entitystudio.runtime.prefab.BuiltInPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.prefab.SpawnParameters;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * A prefab, picked from every prefab installed — the row a prefab reference draws (a target actor's reticle class, a
 * spawning node's class, doc 41 §17.10), where Unreal draws a class picker: the built-ins, which are the native
 * classes, then the library's.
 *
 * <p>A prefab is an id rather than a library resource (doc 17 §3.1), so there is no resource dialog to open; this
 * searches the installed ids instead, as the preview's chooser does ({@code PreviewRows.prefabRow}) without its "has a
 * rig" filter (a reticle is a circle on the ground).
 *
 * <p>The list is built once, when the row is; the search runs off-thread and only filters strings, for the reason
 * {@code PreviewRows.prefabRow} gives.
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
        String now = getter.get();
        if (now != null && !now.isEmpty() && !candidates.contains(now)) {
            candidates.add(now); // one that is gone still shows what was chosen, not a blank
        }
        return new SearchComponentConfigurator<>(
                name,
                getter,
                id -> setter.accept(id == null ? "" : id),
                "",
                true,
                (word, handler) -> {
                    String search = word.toLowerCase(Locale.ROOT);
                    for (String id : candidates) {
                        if (Thread.currentThread().isInterrupted()) {
                            return;
                        }
                        if (id.toLowerCase(Locale.ROOT).contains(search)) {
                            handler.accept(id);
                        }
                    }
                },
                id -> id,
                UIElementProvider.text(id ->
                        Component.literal(id == null || id.isEmpty() ? I18n.get("es.preview.prefab.none") : id))) {

            // a prefab's file dragged from the asset browser, as the Hierarchy and the Game view take one; what the row
            // took before as it was
            @Override
            protected boolean canDropObject(@Nullable Object object) {
                return dropped(object) != null || super.canDropObject(object);
            }

            @Override
            protected void onDropObject(@Nullable Object object) {
                String id = dropped(object);
                if (id != null) {
                    setValue(id, true);
                } else {
                    super.onDropObject(object);
                }
            }

            @Nullable
            private String dropped(@Nullable Object object) {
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
        };
    }
}
