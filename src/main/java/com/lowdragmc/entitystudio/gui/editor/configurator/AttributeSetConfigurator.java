package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.AttributeSetResource;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.utils.search.IResultHandler;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>The attribute-set picker</b> — every group of attributes a body can be granted, from either
 * route.
 *
 * <p>⚠️⚠️⚠️ <b>Why this is not the plain asset picker.</b> A set is either registered from Java
 * ({@link AttributeSets#define}, which is how {@code es:vitals}, {@code es:combat} and
 * {@code es:vanilla} arrive) or authored as an {@code es_attribute_set} asset. The library picker
 * browses assets and only assets — so on the one field in the game that grants sets, it would have
 * offered the authored ones and <b>silently hidden the three that every body starts with</b>,
 * including the defaults already sitting in the field.
 *
 * <p>⚠️ Same shape as {@link CalculationConfigurator} and for the same reason, which is also the
 * rule this project has now been taught three times: <b>the field holds the value, the list
 * explains it</b>. Where a set comes from belongs in the row, not in the box.
 *
 * <p>⚠️ A name nothing answers to yet is still offered as itself — a prefab may be wired before the
 * set it grants is written, and an author can do the two in either order.
 */
public class AttributeSetConfigurator extends SearchComponentConfigurator<String> {

    public AttributeSetConfigurator(String name, Supplier<String> supplier, Consumer<String> onUpdate) {
        super(name, supplier, onUpdate, new Search(), true);
    }

    /** What a <b>list row</b> reads: the name and where it comes from. */
    public static Component describe(String id) {
        if (id.isEmpty()) {
            return Component.literal("<none>");
        }
        if (AttributeSets.has(id)) {
            return Component.literal(id + "  — built in");
        }
        return Component.literal(id + "  — es_attribute_set");
    }

    /** Every set on offer: the registered ones first, then the authored ones. */
    public static List<String> allIds() {
        List<String> ids = new ArrayList<>(AttributeSets.allSetIds());
        for (var entry : AssetLookup.listRefs(AttributeSetResource.INSTANCE)) {
            if (!ids.contains(entry.getKey())) {
                ids.add(entry.getKey());
            }
        }
        return ids;
    }

    private record Search() implements ISearchConfigurator<String> {

        @Override
        public String defaultValue() {
            return "";
        }

        @Override
        public String resultText(@NotNull String value) {
            return value;
        }

        @Override
        public Component mapping(@NotNull String value) {
            return describe(value);
        }

        @Override
        public void search(String word, IResultHandler<String> handler) {
            String wanted = word == null ? "" : word.trim().toLowerCase(Locale.ROOT);
            boolean exact = false;
            for (String id : allIds()) {
                if (Thread.currentThread().isInterrupted()) {
                    return;
                }
                if (wanted.isEmpty() || id.toLowerCase(Locale.ROOT).contains(wanted)) {
                    handler.acceptResult(id);
                    exact |= id.equalsIgnoreCase(wanted);
                }
            }
            if (!exact && !wanted.isEmpty()) {
                handler.acceptResult(wanted);
            }
        }
    }
}
