package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;

/**
 * What a kind of component <b>looks like</b> in a list — the third client-only half of the component
 * registry, beside {@link PrefabDrawers} and {@link PrefabAnimators}.
 *
 * <p><b>Why not a field on {@link ESComponentType}</b>, which is where every other fact about a kind
 * of component now lives: an {@link IGuiTexture} is a screen's idea, and every component type is
 * declared in {@code ESCommonComponents}, which <b>runs on a dedicated server</b>. A type declaring
 * {@code Icons.MESH} would make that registration load the icon atlas on a machine that has none.
 * The same reasoning, and the same shape, as the drawer table — keyed by
 * {@link ESComponentType#localIndex()}.
 *
 * <p>This is what the Hierarchy row and the Add Component library ask instead of asking
 * {@code instanceof}. The Hierarchy used to pick its icon with
 * {@code getComponent(SkinnedMeshRendererComponent.class) != null ? MESH : MODEL} — a hard-coded
 * class check, which is precisely the shape the type object removed from three other registries and
 * happened not to be looked for here.
 */
public final class ComponentIcons {

    /** What a component with nothing to say about itself looks like. */
    public static final IGuiTexture DEFAULT = Icons.WIDGET_BASIC;

    private static IGuiTexture[] byIndex = new IGuiTexture[0];

    private ComponentIcons() {
    }

    public static void register(ESComponentType type, IGuiTexture icon) {
        int index = type.localIndex();
        if (index < 0) {
            throw new IllegalArgumentException(
                    "an icon was registered against the unregistered type '" + type.id()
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
     * The icon for an object: its <b>first</b> component's, or null when it carries none.
     *
     * <p>First rather than "the most interesting one", because {@link ESObject#components()} is an
     * order the author controls now ({@code ESObject.setComponentIndex}) — so "which of my components
     * represents me" is a question they can answer by moving one to the top, rather than one this
     * method answers for them with a list of special cases.
     */
    @Nullable
    public static IGuiTexture ofFirstComponent(
            com.lowdragmc.entitystudio.runtime.prefab.ESObject object) {
        for (ESComponent component : object.components()) {
            return of(component.componentType());
        }
        return null;
    }
}
