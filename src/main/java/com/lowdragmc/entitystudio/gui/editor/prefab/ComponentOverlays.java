package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewOptionsMenu;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * <b>Which components put something over the viewport, and which of those the author wants.</b>
 *
 * <p>{@link ComponentGizmos}' twin for {@link IComponentOverlay}, and built the same way: one
 * registration names a <b>kind</b> as well as the overlay, several types may share a kind, and every
 * kind has a switch — Unity's Overlay menu, Unreal's <i>Preview Selected Cameras</i> — listed in the
 * viewport's Overlays menu straight from this registry, so an add-on's overlay appears there without
 * editing the menu.
 *
 * <p>On unless somebody switched it off, as Unreal ships its camera previews
 * ({@code bPreviewSelectedCameras=True}, {@code BaseEditorPerProjectUserSettings.ini}).
 *
 * <p>This only says what exists. What is on screen — the selected object's, and whatever the author
 * pinned — is the viewport's to decide: {@code ViewportOverlays}.
 */
public final class ComponentOverlays {

    /** One registration: what to build, and the switch it hangs off. */
    private record Entry(String kindKey, IComponentOverlay<?> overlay) {
    }

    /**
     * One component's offer of one overlay — what the viewport shows, and the key it knows it by.
     */
    public record Offer(ESComponent component, String kindKey, IComponentOverlay<?> overlay) {

        @SuppressWarnings("unchecked")
        public UIElement create(ESObject owner, OverlayContext context) {
            return ((IComponentOverlay<ESComponent>) overlay).create(component, owner, context);
        }
    }

    /** Indexed by component type, several per type. */
    private static List<Entry>[] byIndex = newTable(0);

    /** Every kind that has ever been registered, in registration order — the menu's order. */
    private static final Set<String> KINDS = new LinkedHashSet<>();

    private ComponentOverlays() {
    }

    @SuppressWarnings("unchecked")
    private static List<Entry>[] newTable(int size) {
        return new List[size];
    }

    /**
     * Registers one overlay for one component type.
     *
     * @param kindKey a lang key, shown in the viewport's Overlays menu and used as the switch's
     *                identity. Share it between types to share the switch.
     */
    public static <T extends ESComponent> void register(ESComponentType type, String kindKey,
                                                        IComponentOverlay<T> overlay) {
        int index = type.localIndex();
        if (index < 0) {
            throw new IllegalArgumentException(
                    "an overlay was registered against the unregistered type '" + type.id()
                            + "' — register the type with ESComponents first, or it can never be shown");
        }
        if (index >= byIndex.length) {
            byIndex = Arrays.copyOf(byIndex, Math.max(index + 1, ESComponents.count()));
        }
        List<Entry> entries = byIndex[index];
        if (entries == null) {
            entries = new ArrayList<>(1);
            byIndex[index] = entries;
        }
        entries.add(new Entry(kindKey, overlay));
        KINDS.add(kindKey);
    }

    /** Every registered kind, in registration order. What the viewport's Overlays menu lists. */
    public static List<String> kinds() {
        return List.copyOf(KINDS);
    }

    /** Whether this kind of overlay comes up at all. */
    public static boolean shown(String kindKey) {
        return EditorPrefs.flag("overlay." + kindKey, true);
    }

    public static void setShown(String kindKey, boolean shown) {
        EditorPrefs.setFlag("overlay." + kindKey, shown);
    }

    /** The switches the overlays of this kind add to its entry in the menu. */
    public static List<PreviewOptionsMenu.Option> options(String kindKey) {
        List<PreviewOptionsMenu.Option> options = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (List<Entry> entries : byIndex) {
            if (entries == null) {
                continue;
            }
            for (Entry entry : entries) {
                if (entry.kindKey().equals(kindKey)) {
                    for (PreviewOptionsMenu.Option option : entry.overlay().options()) {
                        if (seen.add(option.nameKey())) {
                            options.add(option);
                        }
                    }
                }
            }
        }
        return options;
    }

    /**
     * What one component has to offer, switched on or not — the viewport asks {@link #shown} and the
     * component's own {@code isActive()} itself, because a pinned overlay has to be let go by the same
     * rules that would have kept it from coming up.
     */
    public static List<Offer> offers(ESComponent component) {
        int index = component.componentType().localIndex();
        if (index < 0 || index >= byIndex.length || byIndex[index] == null) {
            return List.of();
        }
        List<Entry> entries = byIndex[index];
        List<Offer> offers = new ArrayList<>(entries.size());
        for (Entry entry : entries) {
            offers.add(new Offer(component, entry.kindKey(), entry.overlay()));
        }
        return offers;
    }
}
