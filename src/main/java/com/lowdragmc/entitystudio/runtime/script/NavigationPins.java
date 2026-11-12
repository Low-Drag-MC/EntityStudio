package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.navigation.NavArea;
import com.lowdragmc.entitystudio.core.navigation.NavAreas;
import com.lowdragmc.entitystudio.core.navigation.NavCapabilities;
import com.lowdragmc.entitystudio.core.navigation.NavCapability;
import com.lowdragmc.entitystudio.core.navigation.NavQueryFilters;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers;
import java.util.List;

/**
 * <b>A navigation name, as a pin of its own type</b> (doc 50 §5.11) — what Unreal passes as a class, a filter's
 * {@code TSubclassOf<UNavigationQueryFilter>}, and we register by id: a query filter ({@link NavQueryFilters}), a
 * capability ({@link NavCapabilities}). A member says which with {@code @ScriptPin(kind = "nav_filter" |
 * "nav_capability")} on a {@code String}, so the pin offers the ones registered — searched, as an add-on registers
 * more — rather than a text box to spell an id into.
 *
 * <p>Both carry a string, so a wire from anything that makes one still works. A filter left blank is the default one
 * where it is used: the controller's, or the navigation's.
 */
public final class NavigationPins {

    /** A query filter, by id — searched among the registered ones. */
    public static final TypeHandle FILTER =
            TypeHandleHelpers.customType(String.class, "ES_NAV_FILTER", "Navigation Filter");
    /** A capability, by id — searched among the registered ones. */
    public static final TypeHandle CAPABILITY =
            TypeHandleHelpers.customType(String.class, "ES_NAV_CAPABILITY", "Navigation Capability");
    /** A ground area, by id — searched among the registered ones; blank for none (doc 60 §3.1). */
    public static final TypeHandle AREA = TypeHandleHelpers.customType(String.class, "ES_NAV_AREA", "Navigation Area");

    static {
        for (TypeHandle handle : List.of(FILTER, CAPABILITY, AREA)) {
            TypeHandleHelpers.setCustomColor(handle, 0xFF5FB8A8);
            TypeHandleHelpers.setCustomDefaultValue(handle, () -> "");
        }
        // Unlabelled, as every inline editor here is: the pin draws its own name beside it
        // blank first, named as the field's dropdown names it: the default where it is used, put back once a filter
        // was picked (G3c review M4)
        TypeHandleHelpers.setCustomConfigurable(
                FILTER,
                (value, type) -> IConfigurable.create(group -> group.addConfigurator(CollisionFilterPins.search(
                        value, () -> List.copyOf(NavQueryFilters.ids()), "es.nav_filter.none"))));
        TypeHandleHelpers.setCustomConfigurable(
                CAPABILITY,
                (value, type) -> IConfigurable.create(group ->
                        group.addConfigurator(CollisionFilterPins.search(value, () -> NavCapabilities.all().stream()
                                .map(NavCapability::id)
                                .toList()))));
        TypeHandleHelpers.setCustomConfigurable(
                AREA,
                (value, type) -> IConfigurable.create(group -> group.addConfigurator(CollisionFilterPins.search(
                        value,
                        () -> NavAreas.all().stream()
                                .filter(area -> !area.isMove())
                                .map(NavArea::id)
                                .toList(),
                        "es.nav_area.none"))));
    }

    private NavigationPins() {}

    /** Forces the class to load, so the editors are registered before the first graph is drawn. */
    public static void init() {}
}
