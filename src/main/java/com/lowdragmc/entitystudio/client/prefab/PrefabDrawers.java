package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/**
 * Which drawer draws which component type — the client-only half of the component registry.
 *
 * <p>{@code ESComponents} says what a type <i>is</i> and exists on both sides; this says how it is
 * <i>drawn</i> and exists only where there is a screen. Keyed by the same type string, so the two
 * registries cannot disagree about what a component is called.
 *
 * <p>A type with no drawer simply is not drawn, which is the correct answer for a movement component
 * and for anything a future version adds that this client does not know how to render.
 */
public final class PrefabDrawers {

    private static final Map<String, IPrefabDrawer<?>> DRAWERS = new HashMap<>();

    private PrefabDrawers() {
    }

    public static <T extends ESComponent> void register(String type, IPrefabDrawer<T> drawer) {
        DRAWERS.put(type, drawer);
    }

    /** The drawer for a component, or null when its type has none. */
    @Nullable
    public static IPrefabDrawer<?> of(ESComponent component) {
        return DRAWERS.get(component.type());
    }

    /**
     * Draws a component if its type has a drawer.
     *
     * <p>The unchecked cast is confined here and is safe by construction: a drawer is registered
     * against the type string its component reports, and {@code ESComponents} maps that string to
     * exactly one class.
     */
    @SuppressWarnings("unchecked")
    public static void draw(ESComponent component, PrefabRenderContext context) {
        IPrefabDrawer<ESComponent> drawer = (IPrefabDrawer<ESComponent>) DRAWERS.get(component.type());
        if (drawer != null) {
            drawer.draw(component, context);
        }
    }

    public static boolean hasDrawer(String type) {
        return DRAWERS.containsKey(type);
    }
}
