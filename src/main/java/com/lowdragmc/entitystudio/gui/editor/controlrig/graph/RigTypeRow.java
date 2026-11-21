package com.lowdragmc.entitystudio.gui.editor.controlrig.graph;

import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;

/**
 * The row a rig type is chosen on, wherever one is: a variable's, a function parameter's, a node's. A box to type part
 * of a type's name into, as the type of a blueprint's variable is chosen, and not a list: the list is every type the
 * node library has, each enum among them and anything a mod adds, which is not one to scroll down; and a list is made
 * whole when its row is, where the box makes only what a search finds, which on a graph of a few hundred nodes is
 * the difference between a few rows and tens of thousands.
 */
public final class RigTypeRow {

    private RigTypeRow() {}

    /** What a type is called where it is read, in the language being read. */
    public static String name(String typeId) {
        return Component.translatable(RigTypeHandles.labelKey(typeId)).getString();
    }

    /**
     * @param get     the id of the type as it is now
     * @param set     told the id of the one chosen
     * @param offered the ids that may be chosen, asked for when a search is made
     */
    public static SearchComponentConfigurator<String> of(
            String name, Supplier<String> get, Consumer<String> set, Supplier<List<String>> offered) {
        return new SearchComponentConfigurator<>(
                name,
                () -> {
                    String id = get.get();
                    return id == null ? "" : id;
                },
                id -> {
                    if (id != null) {
                        set.accept(id);
                    }
                },
                "",
                true,
                (word, found) -> {
                    String search = word.toLowerCase(Locale.ROOT);
                    List<String> ids = new ArrayList<>(offered.get());
                    // in the order of what they are called, which is what is read
                    ids.sort(Comparator.comparing(RigTypeRow::name, String.CASE_INSENSITIVE_ORDER));
                    for (String id : ids) {
                        if (Thread.currentThread().isInterrupted()) {
                            return; // searched off the thread that draws, and given up as the word changes
                        }
                        if (name(id).toLowerCase(Locale.ROOT).contains(search)) {
                            found.accept(id);
                        }
                    }
                },
                RigTypeRow::name,
                UIElementProvider.text(id -> Component.translatable(RigTypeHandles.labelKey(id == null ? "" : id))));
    }
}
