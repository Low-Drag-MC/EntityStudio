package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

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
 * <h2>Drawn for the selected object, or for all of them</h2>
 *
 * <p>Each kind has <b>two</b> switches. The first is whether it is drawn at all; the second,
 * {@link #showAll}, is whether it is drawn for every object or only for the one that is selected,
 * and it is <b>off</b> to begin with. That is Unity's behaviour — a collider's wireframe appears
 * when you select the object that carries it, and the Gizmos dropdown is where you ask for all of
 * them at once — and it is what keeps a rig with a volume on every bone from being a ball of lines.
 *
 * <h2>⚠️ A hidden gizmo is not clickable either</h2>
 *
 * <p>{@link #pickShape} honours the same switches {@link #draw} does, {@link #showAll} included. The
 * alternative — drawing nothing but still selecting — is a viewport that answers a click with
 * something the author cannot see, which is worse than either. Unity does the same: gizmo picking
 * follows gizmo visibility. ⚠️ The consequence is real and deliberate: with {@code showAll} off, a
 * click in the viewport selects nothing, and the Hierarchy is how an object is reached. Turning the
 * kind's <i>Show All</i> on is what puts click-to-select back.
 *
 * <h2>⚠️ A disabled component draws nothing</h2>
 *
 * <p>{@link ESComponent#isActive()}, which is the component's own switch <i>and</i> its object's
 * place in the tree. A gizmo is a picture of what a component is doing, so one that is not running
 * has no picture to show — and an outline left behind by a collider that was switched off is a lie
 * about where the volume is, not a leftover.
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
     * Whether this kind is being drawn at all. On unless somebody said otherwise — an author who
     * adds a component should see what it does without going looking for a switch first.
     */
    public static boolean shown(String kindKey) {
        return EditorPrefs.flag(prefKey(kindKey), true);
    }

    public static void setShown(String kindKey, boolean shown) {
        EditorPrefs.setFlag(prefKey(kindKey), shown);
    }

    /**
     * Whether this kind is drawn for <b>every</b> object rather than only the selected one.
     *
     * <p>Off by default. A character rig carries a volume on a dozen bones and a physics bone on
     * several chains, and all of them at once is a ball of lines that hides the model they are
     * supposed to be placed against.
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

    private static String prefKey(String kindKey) {
        return "gizmo." + kindKey;
    }

    private static String allKey(String kindKey) {
        return "gizmo." + kindKey + ".all";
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
            if (!component.isActive()) {
                continue;   // see the class javadoc: a component that is not running has no picture
            }
            for (Entry entry : entriesFor(component)) {
                if (!draws(entry.kindKey(), context.selected())) {
                    continue;
                }
                IComponentGizmo<ESComponent> gizmo = (IComponentGizmo<ESComponent>) entry.gizmo();
                // ⚠️ The transform is pushed HERE, per gizmo, because which matrix is the right one
                // is the gizmo's own answer — see IComponentGizmo.drawsUnscaled.
                context.poseStack().pushPose();
                context.poseStack().mulPose(gizmo.drawsUnscaled()
                        ? unscaled(object) : object.transform().localToWorld());
                gizmo.draw(component, object, context);
                context.poseStack().popPose();
            }
        }
    }

    /** ⚠️ Render thread only, like everything here; one scratch rather than a matrix per gizmo. */
    private static final Matrix4f UNSCALED = new Matrix4f();
    private static final Vector3f AT = new Vector3f();
    private static final Quaternionf TURN = new Quaternionf();

    /**
     * An object's place and heading with its scale taken out — the matrix
     * {@code ColliderComponent.writeTransform} effectively works in.
     *
     * <p>{@code getUnnormalizedRotation} then {@code normalize}, and not {@code getNormalizedRotation},
     * for the reason the collider itself documents: the latter is only correct for a matrix whose
     * upper 3×3 is already orthonormal, and one with a scale in it is not.
     */
    private static Matrix4f unscaled(ESObject object) {
        Matrix4f world = object.transform().localToWorld();
        world.getTranslation(AT);
        world.getUnnormalizedRotation(TURN);
        if (TURN.lengthSquared() > 1e-12f) {
            TURN.normalize();
        } else {
            TURN.identity();
        }
        return UNSCALED.translationRotate(AT.x, AT.y, AT.z, TURN);
    }

    /**
     * The union of what an object's components can be clicked on, in the object's local space.
     *
     * <p>{@link Shapes#empty()} when none of them has anything to point at — an object with only a
     * mover on it is still selectable from the Hierarchy, and it would be worse for the viewport to
     * claim a hit where nothing is drawn.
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
