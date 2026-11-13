package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import java.util.Arrays;
import org.jetbrains.annotations.Nullable;

/**
 * What a kind of component looks like in a list — a client-only half of the component registry, beside
 * {@link ComponentDrawers}.
 *
 * <p>Not a field on {@link ESComponentType}, where every other fact about a kind of component lives: an
 * {@link IGuiTexture} is a screen's idea, and every component type is declared in {@code ESCommonComponents}, which
 * runs on a dedicated server; a type declaring {@code Icons.MESH} would load the icon atlas on a machine that has
 * none. The same reasoning and shape as the drawer table, keyed by {@link ESComponentType#localIndex()}.
 *
 * <p>The Hierarchy row and the Add Component library ask this rather than checking {@code instanceof}.
 */
public final class ComponentIcons {

    /** What a component with nothing to say about itself looks like. */
    public static final IGuiTexture DEFAULT = Icons.WIDGET_BASIC;

    private static IGuiTexture[] byIndex = new IGuiTexture[0];

    private ComponentIcons() {}

    public static void register(ESComponentType type, IGuiTexture icon) {
        int index = type.localIndex();
        if (index < 0) {
            throw new IllegalArgumentException("an icon was registered against the unregistered type '" + type.id()
                    + "' — register the type with ESComponents first");
        }
        if (index >= byIndex.length) {
            byIndex = Arrays.copyOf(byIndex, Math.max(index + 1, ESComponents.count()));
        }
        byIndex[index] = icon;
    }

    /** The icon for a kind of component — {@link #DEFAULT} for one that declared none. */
    public static IGuiTexture of(ESComponentType type) {
        int index = type.localIndex();
        IGuiTexture icon = index < 0 || index >= byIndex.length ? null : byIndex[index];
        return icon == null ? DEFAULT : icon;
    }

    /**
     * The icon for an object: its first component's, or null when it carries none. First rather than "the most
     * interesting one": the author controls the order ({@code ESObject.setComponentIndex}), so they choose which
     * component represents the object by moving it to the top, instead of this method deciding with special cases.
     */
    @Nullable
    public static IGuiTexture ofFirstComponent(com.lowdragmc.entitystudio.runtime.prefab.ESObject object) {
        for (ESComponent component : object.components()) {
            return of(component.componentType());
        }
        return null;
    }
}
