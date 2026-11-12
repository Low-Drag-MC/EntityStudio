package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.core.navigation.NavFilterName;
import com.lowdragmc.entitystudio.core.navigation.NavQueryFilters;
import com.lowdragmc.lowdraglib2.configurator.accessors.TypesAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * Makes a {@link NavFilterName} field render as a dropdown of the <b>registered</b> query filters, blank — the default
 * one where it is used — first; built when the row is drawn, since filters are a registry an add-on adds to.
 *
 * <p>⚠️ A name nothing registered stays a candidate of its own, for {@link ChannelNameAccessor}'s reason: otherwise the
 * selector would write its first entry back into the asset the moment the row appeared.
 */
@LDLRegisterClient(name = "es_nav_filter_name", registry = "ldlib2:configurator_accessor")
public class NavFilterNameAccessor extends TypesAccessor<NavFilterName> {

    /** What the blank choice is called. */
    public static final String NONE_KEY = "es.nav_filter.none";

    public NavFilterNameAccessor() {
        super(NavFilterName.class);
    }

    @Override
    public NavFilterName defaultValue(@Nullable Field field, @Nullable Class<?> type) {
        return NavFilterName.NONE;
    }

    @Override
    public Configurator create(
            String name,
            Supplier<NavFilterName> supplier,
            Consumer<NavFilterName> consumer,
            boolean forceUpdate,
            @Nullable Field field,
            @Nullable Object owner) {
        NavFilterName current = supplier.get();
        String id = current == null ? "" : current.id();
        List<String> candidates = new ArrayList<>();
        candidates.add("");
        candidates.addAll(NavQueryFilters.ids());
        if (!candidates.contains(id)) {
            candidates.add(id);
        }
        return new SelectorConfigurator<>(
                name,
                () -> {
                    NavFilterName value = supplier.get();
                    return value == null ? id : value.id();
                },
                chosen -> consumer.accept(NavFilterName.of(chosen)),
                id,
                forceUpdate,
                candidates,
                chosen -> chosen.isEmpty() ? NONE_KEY : chosen);
    }
}
