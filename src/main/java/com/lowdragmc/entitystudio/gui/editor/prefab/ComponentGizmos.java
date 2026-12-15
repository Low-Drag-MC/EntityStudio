package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * What the viewport draws on top of the scene, and which of it the author wants to see: Unity's Gizmos dropdown.
 * Every kind of helper geometry the editor can draw is named, listed and individually switchable, and on until
 * somebody turns it off. This holds the list; {@link com.lowdragmc.entitystudio.gui.editor.view.GizmoOptions} turns
 * it into the menu.
 *
 * <p>A kind, not a component type: a registration carries a name as well as a drawing, and one component type may
 * register several ("draw the collider" and "draw its channel label" are switched separately). A kind's name is a
 * lang key shown in the menu, so two component types that draw the same idea share one switch by sharing one key.
 *
 * <p>Each kind has two switches: whether it is drawn at all, and {@link #showAll}, whether for every object or only
 * the selected one, off to begin with. That is Unity's behaviour (a collider's wireframe appears when you select the
 * object that carries it), and it keeps a rig with a volume on every bone from being a ball of lines.
 *
 * <p>A hidden gizmo is not clickable either: {@link #pickShape} honours the same switches as {@link #draw},
 * {@link #showAll} included, as Unity's gizmo picking follows gizmo visibility; a viewport that answers a click with
 * something the author cannot see is worse. The consequence is deliberate: with {@code showAll} off, an object that
 * draws nothing but gizmos is reached through the Hierarchy; the kind's Show All puts click-to-select back. A model
 * is clickable regardless, by the pixels it is drawn on ({@code ViewportSelection#pick}).
 *
 * <p>A disabled component draws nothing ({@link ESComponent#isActive()}: its own switch and its object's place in the
 * tree). A gizmo pictures what a component is doing, and an outline left by a collider that was switched off lies
 * about where the volume is.
 *
 * <p>Editor only; {@link IComponentGizmo} says why the in-game drawer is a separate interface.
 */
public final class ComponentGizmos {

    /** One registration: what to draw, and the switch it hangs off. */
    private record Entry(String kindKey, IComponentGizmo<?> gizmo) {}

    /** Indexed by component type, several per type. */
    private static List<Entry>[] byIndex = newTable(0);

    /** Every kind that has ever been registered, in registration order — the menu's order. */
    private static final Set<String> KINDS = new LinkedHashSet<>();

    private ComponentGizmos() {}

    @SuppressWarnings("unchecked")
    private static List<Entry>[] newTable(int size) {
        return new List[size];
    }

    /**
     * Registers one kind of helper geometry for one component type.
     *
     * @param kindKey a lang key, shown in the viewport's gizmo menu and used as the switch's
     *                identity. Share it between types to share the switch.
     */
    public static <T extends ESComponent> void register(
            ESComponentType type, String kindKey, IComponentGizmo<T> gizmo) {
        int index = type.localIndex();
        if (index < 0) {
            throw new IllegalArgumentException("a gizmo was registered against the unregistered type '" + type.id()
                    + "' — register the type with ESComponents first, or it can never be drawn");
        }
        if (index >= byIndex.length) {
            byIndex = Arrays.copyOf(byIndex, Math.max(index + 1, ESComponents.count()));
        }
        List<Entry> entries = byIndex[index];
        if (entries == null) {
            entries = new ArrayList<>(1);
            byIndex[index] = entries;
        }
        entries.add(new Entry(kindKey, gizmo));
        KINDS.add(kindKey);
    }

    /** Every registered kind, in registration order. What the viewport's gizmo menu lists. */
    public static List<String> kinds() {
        return List.copyOf(KINDS);
    }

    /**
     * Whether this kind is being drawn at all. On unless somebody said otherwise: an author who adds a component
     * should see what it does without looking for a switch first.
     */
    public static boolean shown(String kindKey) {
        return EditorPrefs.flag(prefKey(kindKey), true);
    }

    public static void setShown(String kindKey, boolean shown) {
        EditorPrefs.setFlag(prefKey(kindKey), shown);
    }

    /**
     * Whether this kind is drawn for every object rather than only the selected one. Off by default: a rig's volumes
     * on a dozen bones and its Anim Dynamics chains, all at once, are a ball of lines hiding the model they are placed
     * against.
     */
    public static boolean showAll(String kindKey) {
        return EditorPrefs.flag(allKey(kindKey), false);
    }

    public static void setShowAll(String kindKey, boolean all) {
        EditorPrefs.setFlag(allKey(kindKey), all);
    }

    /** Whether a kind is drawn for an object, given whether that object is the selected one. */
    public static boolean draws(String kindKey, boolean selected) {
        return shown(kindKey) && (selected || showAll(kindKey));
    }

    /** Whether any kind is drawn for objects that are not selected: when none is, they draw no gizmo at all. */
    public static boolean anyDrawnUnselected() {
        for (String kind : KINDS) {
            if (draws(kind, false)) {
                return true;
            }
        }
        return false;
    }

    private static String prefKey(String kindKey) {
        return "gizmo." + kindKey;
    }

    private static String allKey(String kindKey) {
        return "gizmo." + kindKey + ".all";
    }

    /**
     * Draws every gizmo an object's components ask for and the author has left switched on: every component, not the
     * first, since one object may carry a camera and a collider and want both drawn.
     */
    @SuppressWarnings("unchecked")
    public static void draw(ESObject object, GizmoContext context) {
        for (ESComponent component : object.components()) {
            if (!component.isActive()) {
                continue; // see the class javadoc: a component that is not running has no picture
            }
            for (Entry entry : entriesFor(component)) {
                if (!draws(entry.kindKey(), context.selected())) {
                    continue;
                }
                // The object's whole transform, scale included: every gizmo here describes something that scales
                // with its object. A collider too: its volume is built at the object's world scale
                // (ColliderComponent.worldScale), as a Unity collider follows its Transform's lossy scale.
                context.poseStack().pushPose();
                context.poseStack().mulPose(object.transform().localToWorld());
                ((IComponentGizmo<ESComponent>) entry.gizmo()).draw(component, object, context);
                context.poseStack().popPose();
            }
        }
    }

    /**
     * The union of what an object's components can be clicked on, in the object's local space.
     *
     * <p>{@link Shapes#empty()} when none of them has anything to point at: an object with only a mover is still
     * selectable from the Hierarchy, and the viewport should not claim a hit where nothing is drawn.
     *
     * @param selected whether this is the selected object, for the same rule {@link #draw} follows
     */
    @SuppressWarnings("unchecked")
    public static VoxelShape pickShape(ESObject object, boolean selected) {
        VoxelShape shape = Shapes.empty();
        for (ESComponent component : object.components()) {
            if (!component.isActive()) {
                continue;
            }
            for (Entry entry : entriesFor(component)) {
                if (draws(entry.kindKey(), selected)) {
                    shape = Shapes.or(shape, ((IComponentGizmo<ESComponent>) entry.gizmo()).pickShape(component));
                }
            }
        }
        return shape;
    }

    private static List<Entry> entriesFor(ESComponent component) {
        int index = component.componentType().localIndex();
        if (index < 0 || index >= byIndex.length) {
            return List.of();
        }
        List<Entry> entries = byIndex[index];
        return entries == null ? List.of() : entries;
    }
}
