package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;

import java.util.Arrays;

/**
 * Which drawer draws which kind of component — the client-only half of the component registry.
 *
 * <p>{@link ESComponentType} says what a kind of component <i>is</i> and exists on both sides; this
 * says how it is <b>drawn</b> and exists only where there is a screen. A kind with no drawer simply
 * is not drawn, which is the correct answer for a movement component and for anything a future
 * version adds that this client does not know how to render.
 *
 * <p><b>Why this is not a field on {@link ESComponentType}</b>, which is where it belongs by every
 * other measure: {@link IComponentDrawer} names {@code PoseStack}, and
 * {@code ArchitectureGuardTest.runtimeDoesNotDependOnSceneEditorOrRendering} exists to stop
 * {@code runtime} naming {@code blaze3d} — a dedicated server has to load every component class.
 * So the association lives on this side and is keyed by {@link ESComponentType#localIndex()}: an array
 * subscript, which is what a per-component-per-frame lookup should cost. It used to hash the type
 * string, once per component, once per frame, per entity.
 */
public final class ComponentDrawers {

    private static IComponentDrawer<?>[] byIndex = new IComponentDrawer<?>[0];

    private ComponentDrawers() {
    }

    public static <T extends ESComponent> void register(ESComponentType type, IComponentDrawer<T> drawer) {
        int index = type.localIndex();
        if (index < 0) {
            throw new IllegalArgumentException(
                    "a drawer was registered against the unregistered type '" + type.id()
                            + "' — register the type with ESComponents first, or it can never be drawn");
        }
        if (index >= byIndex.length) {
            // grown to the registry's size rather than to this index, because the next registration
            // is almost always for another type and would otherwise copy the array again
            byIndex = Arrays.copyOf(byIndex, Math.max(index + 1, ESComponents.count()));
        }
        byIndex[index] = drawer;
    }

    /**
     * Draws a component if its kind has a drawer.
     *
     * <p>The unchecked cast is confined here and is safe by construction: a drawer is registered
     * against the type its component reports, and a type maps to exactly one class.
     */
    @SuppressWarnings("unchecked")
    public static void draw(ESComponent component, PrefabRenderContext context) {
        int index = component.componentType().localIndex();
        if (index < 0 || index >= byIndex.length) {
            return;   // unregistered, or registered after this array was last grown
        }
        IComponentDrawer<ESComponent> drawer = (IComponentDrawer<ESComponent>) byIndex[index];
        if (drawer != null) {
            drawer.draw(component, context);
        }
    }

    /** The kinds drawn some other way than by a drawer — an effect Photon draws — whose bounds nothing here knows. */
    private static final java.util.Set<ESComponentType> DRAWN_ELSEWHERE = new java.util.HashSet<>();

    /** A kind drawn some other way than by a drawer: where it draws, nobody here can say ({@link #bounds}). */
    public static void drawnElsewhere(ESComponentType type) {
        DRAWN_ELSEWHERE.add(type);
    }

    /**
     * Where a component draws, into {@code out} ({@link IComponentDrawer#bounds}). One with no drawer draws nothing — a
     * mover, a script, a camera — unless its kind is {@link #drawnElsewhere}: that one cannot say.
     *
     * @return false when it cannot say
     */
    @SuppressWarnings("unchecked")
    public static boolean bounds(ESComponent component, RenderBox out) {
        ESComponentType type = component.componentType();
        int index = type.localIndex();
        IComponentDrawer<ESComponent> drawer = index < 0 || index >= byIndex.length ? null
                : (IComponentDrawer<ESComponent>) byIndex[index];
        if (drawer == null) {
            return !DRAWN_ELSEWHERE.contains(type);
        }
        return drawer.bounds(component, out);
    }
}
