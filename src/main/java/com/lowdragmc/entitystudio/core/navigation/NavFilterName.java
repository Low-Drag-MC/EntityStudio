package com.lowdragmc.entitystudio.core.navigation;

import com.mojang.serialization.Codec;

/**
 * <b>The name of a query filter</b>, as a field type (doc 50 §5.11) — so a field holding one is drawn as a choice among
 * the registered filters ({@link NavQueryFilters}), as Unreal's {@code TSubclassOf<UNavigationQueryFilter>} is a choice
 * among the filter classes. Blank is "the default one where it is used".
 *
 * <p>Persists as the bare string. A name nothing registered is kept and shown rather than rewritten — an asset outliving
 * the mod that registered its filter should go quiet, not be edited by the editor that opened it — and finds the
 * default filter until it is registered again.
 *
 * @param id a filter id, {@code namespace:path}, or blank
 */
public record NavFilterName(String id) {

    /** No filter named: the default one where it is used. */
    public static final NavFilterName NONE = new NavFilterName("");

    public static final Codec<NavFilterName> CODEC = Codec.STRING.xmap(NavFilterName::of, NavFilterName::id);

    public NavFilterName {
        id = id == null ? "" : id;
    }

    public static NavFilterName of(String id) {
        return id == null || id.isEmpty() ? NONE : new NavFilterName(id);
    }

    public boolean isBlank() {
        return id.isBlank();
    }

    /** The filter it names, or {@code fallback} when it is blank or nothing registers it. */
    public NavQueryFilter resolve(NavQueryFilter fallback) {
        NavQueryFilter named = isBlank() ? null : NavQueryFilters.byId(id);
        return named == null ? fallback : named;
    }

    @Override
    public String toString() {
        return id;
    }
}
