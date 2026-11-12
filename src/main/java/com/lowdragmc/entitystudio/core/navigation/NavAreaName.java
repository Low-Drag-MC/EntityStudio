package com.lowdragmc.entitystudio.core.navigation;

import com.mojang.serialization.Codec;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The name of an area</b>, as a field type (doc 60 §3.1) — so a field holding one is drawn as a choice among the
 * registered ground areas ({@link NavAreas}), as Unreal's {@code TSubclassOf<UNavArea>} is a choice among the area
 * classes. Blank is none.
 *
 * <p>Persists as the bare string. A name nothing registered is kept and shown rather than rewritten — {@link
 * NavFilterName}'s reason — and resolves to nothing until it is registered again.
 *
 * @param id an area id, {@code namespace:path}, or blank
 */
public record NavAreaName(String id) {

    /** No area. */
    public static final NavAreaName NONE = new NavAreaName("");

    public static final Codec<NavAreaName> CODEC = Codec.STRING.xmap(NavAreaName::of, NavAreaName::id);

    public NavAreaName {
        id = id == null ? "" : id;
    }

    public static NavAreaName of(String id) {
        return id == null || id.isEmpty() ? NONE : new NavAreaName(id);
    }

    public static NavAreaName of(NavArea area) {
        return new NavAreaName(area.id());
    }

    public boolean isBlank() {
        return id.isBlank();
    }

    /** The ground area it names; null when it is blank, nothing registers it, or it names a move. */
    @Nullable
    public NavArea resolve() {
        NavArea area = isBlank() ? null : NavAreas.byId(id);
        return area == null || area.isMove() ? null : area;
    }

    @Override
    public String toString() {
        return id;
    }
}
