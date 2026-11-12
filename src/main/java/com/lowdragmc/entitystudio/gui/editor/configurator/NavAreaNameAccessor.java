package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.core.navigation.NavArea;
import com.lowdragmc.entitystudio.core.navigation.NavAreaName;
import com.lowdragmc.entitystudio.core.navigation.NavAreas;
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
 * Makes a {@link NavAreaName} field render as a dropdown of the registered <b>ground</b> areas — a move is never what a
 * cell is — blank first; built when the row is drawn, since areas are a registry an add-on adds to. A name nothing
 * registered stays a candidate of its own, for {@link NavFilterNameAccessor}'s reason.
 */
@LDLRegisterClient(name = "es_nav_area_name", registry = "ldlib2:configurator_accessor")
public class NavAreaNameAccessor extends TypesAccessor<NavAreaName> {

    /** What the blank choice is called. */
    public static final String NONE_KEY = "es.nav_area.none";

    public NavAreaNameAccessor() {
        super(NavAreaName.class);
    }

    @Override
    public NavAreaName defaultValue(@Nullable Field field, @Nullable Class<?> type) {
        return NavAreaName.NONE;
    }

    @Override
    public Configurator create(
            String name,
            Supplier<NavAreaName> supplier,
            Consumer<NavAreaName> consumer,
            boolean forceUpdate,
            @Nullable Field field,
            @Nullable Object owner) {
        NavAreaName current = supplier.get();
        String id = current == null ? "" : current.id();
        List<String> candidates = new ArrayList<>();
        candidates.add("");
        for (NavArea area : NavAreas.all()) {
            if (!area.isMove()) {
                candidates.add(area.id());
            }
        }
        if (!candidates.contains(id)) {
            candidates.add(id);
        }
        return new SelectorConfigurator<>(
                name,
                () -> {
                    NavAreaName value = supplier.get();
                    return value == null ? id : value.id();
                },
                chosen -> consumer.accept(NavAreaName.of(chosen)),
                id,
                forceUpdate,
                candidates,
                chosen -> chosen.isEmpty() ? NONE_KEY : chosen);
    }
}
