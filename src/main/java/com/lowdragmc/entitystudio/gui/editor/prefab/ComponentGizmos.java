package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * <b>What the viewport draws on top of the scene, and which of it the author wants to see.</b>
 *
 * <p>Unity's Gizmos dropdown: every kind of helper geometry the editor knows how to draw is named,
 * listed and individually switchable, and everything is on until somebody turns it off. This holds
 * the list; {@link com.lowdragmc.entitystudio.gui.editor.view.GizmoOptions} turns it into the menu.
 *
 * <h2>A kind, not a component type</h2>
 *
 * <p>Registration carries a <b>name</b> as well as a drawing, and one component type may register
 * several. That is the difference between "draw the collider" and "draw the collider <i>and</i> its
 * channel label": two things an author switches separately, from one component. A kind's name is a
 * lang key and it is what appears in the menu, so two component types that draw the same idea can
 * share one switch by sharing one key.
 *
 * <h2>⚠️ A hidden gizmo is not clickable either</h2>
 *
 * <p>{@link #pickShape} honours the same switches {@link #draw} does. The alternative — drawing
 * nothing but still selecting — is a viewport that answers a click with something the author cannot
 * see, which is worse than either. Unity does the same: gizmo picking follows gizmo visibility.
 *
 * <p>This only exists when there is an editor. See {@link IComponentGizmo} for why the in-game
 * drawer and this are separate interfaces at all.
 */
public final class ComponentGizmos {

    /** One registration: what to draw, and the switch it hangs off. */
    private record Entry(String kindKey, IComponentGizmo<?> gizmo) {
    }

    /** Indexed by component type, several per type. */
    private static List<Entry>[] byIndex = newTable(0);

    /** Every kind that has ever been registered, in registration order — the menu's order. */
    private static final Set<String> KINDS = new LinkedHashSet<>();

    private ComponentGizmos() {
    }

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
    public static <T extends ESComponent> void register(ESComponentType type, String kindKey,
                                                        IComponentGizmo<T> gizmo) {
        int index = type.localIndex();
        if (index < 0) {
            throw new IllegalArgumentException(
                    "a gizmo was registered against the unregistered type '" + type.id()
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
     * Whether this kind is being drawn. On unless somebody said otherwise — an author who adds a
     * component should see what it does without going looking for a switch first.
     */
    public static boolean shown(String kindKey) {
        return EditorPrefs.flag(prefKey(kindKey), true);
    }

    public static void setShown(String kindKey, boolean shown) {
        EditorPrefs.setFlag(prefKey(kindKey), shown);
    }

    private static String prefKey(String kindKey) {
        return "gizmo." + kindKey;
    }

    /**
     * Draws every gizmo an object's components ask for and the author has left switched on.
     *
     * <p>⚠️ <b>Every component, not the first.</b> One object may carry a camera and a collider and
     * want both drawn; this is not the "which component describes this entity" question that
     * {@code ESEntityRuntime.find} answers.
     */
    @SuppressWarnings("unchecked")
    public static void draw(ESObject object, GizmoContext context) {
        for (ESComponent component : object.components()) {
            for (Entry entry : entriesFor(component)) {
                if (shown(entry.kindKey())) {
                    ((IComponentGizmo<ESComponent>) entry.gizmo()).draw(component, object, context);
                }
            }
        }
    }

    /**
     * The union of what an object's components can be clicked on, in the object's local space.
     *
     * <p>{@link Shapes#empty()} when none of them has anything to point at — an object with only a
     * mover on it is still selectable from the Hierarchy, and it would be worse for the viewport to
     * claim a hit where nothing is drawn.
     */
    @SuppressWarnings("unchecked")
    public static VoxelShape pickShape(ESObject object) {
        VoxelShape shape = Shapes.empty();
        for (ESComponent component : object.components()) {
            for (Entry entry : entriesFor(component)) {
                if (shown(entry.kindKey())) {
                    shape = Shapes.or(shape,
                            ((IComponentGizmo<ESComponent>) entry.gizmo()).pickShape(component));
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
