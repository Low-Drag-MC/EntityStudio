package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>A prefab, picked from every prefab installed</b> — the row a prefab reference draws (a target actor's
 * reticle class, doc 41 §17.10), where Unreal draws a class picker.
 *
 * <p>A prefab is an id rather than a library resource (doc 17 §3.1), so there is no resource dialog to open;
 * this searches the installed ids instead, as the preview's chooser does ({@code PreviewRows.prefabRow}) without
 * its "has a rig" filter — a reticle is a circle on the ground.
 *
 * <p>⚠️ The list is built once, when the row is — the search runs off-thread and only filters strings, for the
 * reason {@code PreviewRows.prefabRow} gives.
 */
public final class PrefabRefRow {

    private PrefabRefRow() {
    }

    public static Configurator row(String name, Supplier<String> getter, Consumer<String> setter) {
        List<String> candidates = new ArrayList<>();
        for (ResourceLocation id : PrefabLoader.list()) {
            candidates.add(id.toString());
        }
        String now = getter.get();
        if (now != null && !now.isEmpty() && !candidates.contains(now)) {
            candidates.add(now);   // one that is gone still shows what was chosen, not a blank
        }
        return new SearchComponentConfigurator<>(name, getter, id -> setter.accept(id == null ? "" : id), "", true,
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
                UIElementProvider.text(id -> Component.literal(
                        id == null || id.isEmpty() ? I18n.get("es.preview.prefab.none") : id)));
    }
}
