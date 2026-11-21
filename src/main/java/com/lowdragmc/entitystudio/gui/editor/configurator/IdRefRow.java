package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * An id picked from a list — searched, or the id of a file dragged onto the row from the asset browser — for what is
 * an id rather than a library resource: a prefab ({@link PrefabRefRow}), a scene ({@link SceneRefRow}).
 *
 * <p>The list is given once, when the row is built; the search runs off-thread and only filters strings.
 */
final class IdRefRow {

    private IdRefRow() {}

    /**
     * @param dropped the id a drag carries that the row takes, or null for one it does not — what the row took before,
     *                then, as it was
     */
    static SearchComponentConfigurator<String> row(
            String name,
            List<String> ids,
            Function<Object, String> dropped,
            Supplier<String> getter,
            Consumer<String> setter) {
        List<String> candidates = new ArrayList<>(ids);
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

            @Override
            protected boolean canDropObject(@Nullable Object object) {
                return dropped.apply(object) != null || super.canDropObject(object);
            }

            @Override
            protected void onDropObject(@Nullable Object object) {
                String id = dropped.apply(object);
                if (id != null) {
                    setValue(id, true);
                } else {
                    super.onDropObject(object);
                }
            }
        };
    }
}
