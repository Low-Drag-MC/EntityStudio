package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import org.jetbrains.annotations.Nullable;

/**
 * Which drawer draws which kind of component — the client-only half of the component registry.
 * {@link ESComponentType} says what a kind of component is and exists on both sides; this says how it is drawn and
 * exists only where there is a screen. A kind with no drawer is not drawn: right for a movement component, and for
 * anything a future version adds that this client cannot render.
 *
 * <p>Not a field on {@link ESComponentType}, where it would otherwise belong: {@link IComponentDrawer} names
 * {@code PoseStack}, and {@code ArchitectureGuardTest.runtimeDoesNotDependOnSceneEditorOrRendering} stops
 * {@code runtime} naming {@code blaze3d} — a dedicated server has to load every component class. Keyed by
 * {@link ESComponentType#localIndex()}: an array subscript, what a per-component-per-frame lookup should cost (it used
 * to hash the type string).
 */
public final class ComponentDrawers {

    private static IComponentDrawer<?>[] byIndex = new IComponentDrawer<?>[0];

    private ComponentDrawers() {}

    public static <T extends ESComponent> void register(ESComponentType type, IComponentDrawer<T> drawer) {
        int index = type.localIndex();
        if (index < 0) {
            throw new IllegalArgumentException("a drawer was registered against the unregistered type '" + type.id()
                    + "' — register the type with ESComponents first, or it can never be drawn");
        }
        if (index >= byIndex.length) {
            // grown to the registry's size, not this index: the next registration is almost always for another type
            byIndex = Arrays.copyOf(byIndex, Math.max(index + 1, ESComponents.count()));
        }
        byIndex[index] = drawer;
    }

    /**
     * Draws a component if its kind has a drawer. The unchecked cast is safe: a drawer is registered against the type
     * its component reports, and a type maps to exactly one class.
     */
    @SuppressWarnings("unchecked")
    public static void draw(ESComponent component, PrefabRenderContext context) {
        int index = component.componentType().localIndex();
        if (index < 0 || index >= byIndex.length) {
            return; // unregistered, or registered after this array was last grown
        }
        IComponentDrawer<ESComponent> drawer = (IComponentDrawer<ESComponent>) byIndex[index];
        if (drawer != null) {
            drawer.draw(component, context);
        }
    }

    /** The drawer a component's kind has, or null. */
    @Nullable
    static IComponentDrawer<?> drawerOf(ESComponent component) {
        int index = component.componentType().localIndex();
        return index >= 0 && index < byIndex.length ? byIndex[index] : null;
    }

    /** Whether a component draws anything: its kind has a drawer, or draws some other way ({@link #drawnElsewhere}). */
    public static boolean draws(ESComponent component) {
        ESComponentType type = component.componentType();
        int index = type.localIndex();
        return (index >= 0 && index < byIndex.length && byIndex[index] != null) || DRAWN_ELSEWHERE.contains(type);
    }

    /** The kinds drawn some other way than by a drawer — an effect Photon draws — whose bounds nothing here knows. */
    private static final Set<ESComponentType> DRAWN_ELSEWHERE = new HashSet<>();

    /** A kind drawn some other way than by a drawer: where it draws, nobody here can say ({@link #bounds}). */
    public static void drawnElsewhere(ESComponentType type) {
        DRAWN_ELSEWHERE.add(type);
    }

    /**
     * Where a component draws, into {@code out} ({@link IComponentDrawer#bounds}). One with no drawer draws nothing —
     * a mover, a script, a camera — unless its kind is {@link #drawnElsewhere}: that one cannot say.
     *
     * @return false when it cannot say
     */
    @SuppressWarnings("unchecked")
    public static boolean bounds(ESComponent component, RenderBox out) {
        ESComponentType type = component.componentType();
        int index = type.localIndex();
        IComponentDrawer<ESComponent> drawer =
                index < 0 || index >= byIndex.length ? null : (IComponentDrawer<ESComponent>) byIndex[index];
        if (drawer == null) {
            return !DRAWN_ELSEWHERE.contains(type);
        }
        return drawer.bounds(component, out);
    }

    /**
     * What {@link #bounds} answers from besides the component's object and switches ({@link
     * IComponentDrawer#boundsInputs}). One with no drawer answers by its kind alone.
     */
    @SuppressWarnings("unchecked")
    public static Object boundsInputs(ESComponent component) {
        ESComponentType type = component.componentType();
        int index = type.localIndex();
        IComponentDrawer<ESComponent> drawer =
                index < 0 || index >= byIndex.length ? null : (IComponentDrawer<ESComponent>) byIndex[index];
        return drawer == null ? type : drawer.boundsInputs(component);
    }
}
