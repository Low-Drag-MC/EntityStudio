package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.client.prefab.EditorHidden;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import org.jetbrains.annotations.Nullable;

/**
 * What the Hierarchy's eye is hiding right now. Not part of the asset, and that is the point: the eye used to write
 * {@code ESObject.visible}, which is saved, so turning a mesh off to look behind it left it invisible in the game for
 * everyone. Three questions were wearing one flag: is this object running, is it drawn, and can I see it while I
 * work. The first two are the asset's ({@code ESObject.isEnabled} / {@code isVisible}); the third is this, and
 * belongs to the session.
 *
 * <p>Unity does the same (its {@code SceneVisibilityManager} is editor-only and separate from
 * {@code GameObject.SetActive} and the renderer's enabled flag), and Unreal separates {@code bVisible} from the level
 * editor's per-actor hide.
 *
 * <p>Hiding an object hides its subtree, like the flags it sits beside: the render walk prunes on this at the same
 * point it prunes on those, so a hidden parent costs one lookup and its descendants nothing.
 *
 * <p>Identity-keyed and weak in spirit rather than in type: two objects with the same name and transform are two
 * objects, and the document's entries are forgotten when it closes, which stops this holding a closed project's
 * tree alive.
 */
public final class EditorVisibility {

    private static final Set<ESObject> HIDDEN = Collections.newSetFromMap(new IdentityHashMap<>());

    private EditorVisibility() {}

    /** Whether the eye is off for this object — its own state, ignoring its ancestors. */
    public static boolean isHidden(ESObject object) {
        return !HIDDEN.isEmpty() && HIDDEN.contains(object);
    }

    public static void setHidden(ESObject object, boolean hidden) {
        if (hidden ? HIDDEN.add(object) : HIDDEN.remove(object)) {
            version++;
        }
    }

    public static void toggle(ESObject object) {
        setHidden(object, !isHidden(object));
    }

    /**
     * Whether this object or any ancestor has its eye off: what the Hierarchy greys out. The render walk does not use
     * this: it descends, so it has already passed every ancestor. This is for callers that hold one object and no
     * path.
     */
    public static boolean isHiddenInTree(ESObject object) {
        if (HIDDEN.isEmpty()) {
            return false;
        }
        for (ESObject current = object; current != null; current = current.parent()) {
            if (HIDDEN.contains(current)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Forgets the eye state of {@code root}'s tree: the document being closed, and nobody else's. Not a
     * {@code clear()}: the set is process-wide while a window can hold several open documents, so closing one (or
     * opening a second project, where {@code loadNewProject} calls this) brought back everything the other editor had
     * hidden.
     */
    public static void forget(@Nullable ESObject root) {
        if (root == null || HIDDEN.isEmpty()) {
            return;
        }
        if (HIDDEN.remove(root)) {
            version++;
        }
        for (ESObject child : root.childObjects()) {
            forget(child);
        }
    }

    private static int version;

    /** What the render walk is told is hidden, with a count of the changes to it ({@link EditorHidden}). */
    public static final EditorHidden NOW = new EditorHidden() {
        @Override
        public boolean test(ESObject object) {
            return isHidden(object);
        }

        @Override
        public int version() {
            return version;
        }
    };
}
