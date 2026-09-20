package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * <b>What the Hierarchy's eye is hiding right now.</b> Not part of the asset, and that is the point.
 *
 * <p>The eye used to write {@code ESObject.visible}, which is saved. So turning a mesh off to look
 * at what was behind it wrote that into the {@code .esprefab} — and the thing stayed invisible in
 * the game, for everyone, until somebody worked out why. Three questions were wearing one flag: is
 * this object <i>running</i>, is it <i>drawn</i>, and can <i>I</i> see it while I work. The first
 * two are the asset's ({@code ESObject.isEnabled} / {@code isVisible}); this is the third, and it
 * belongs to the session.
 *
 * <p>Unity does the same — its {@code SceneVisibilityManager} is explicitly editor-only and separate
 * from {@code GameObject.SetActive} and the renderer's own enabled flag — and Unreal separates
 * {@code bVisible} from the level editor's per-actor hide.
 *
 * <p>Hiding an object hides its subtree, like the flags it sits beside: the render walk prunes on
 * this at the same point it prunes on those, so a hidden parent costs one lookup and its descendants
 * cost nothing.
 *
 * <p><b>Identity-keyed and weak in spirit rather than in type.</b> Two objects with the same name
 * and transform are two objects, so this is an identity set; and it is cleared with the document,
 * which is what stops it holding a closed project's tree alive.
 */
public final class EditorVisibility {

    private static final Set<ESObject> HIDDEN =
            Collections.newSetFromMap(new IdentityHashMap<>());

    private EditorVisibility() {
    }

    /** Whether the eye is off for this object — its own state, ignoring its ancestors. */
    public static boolean isHidden(ESObject object) {
        return !HIDDEN.isEmpty() && HIDDEN.contains(object);
    }

    public static void setHidden(ESObject object, boolean hidden) {
        if (hidden) {
            HIDDEN.add(object);
        } else {
            HIDDEN.remove(object);
        }
    }

    public static void toggle(ESObject object) {
        setHidden(object, !isHidden(object));
    }

    /**
     * Whether this object or any ancestor has its eye off — what the Hierarchy greys out.
     *
     * <p>The render walk does <b>not</b> use this: it descends, so it has already passed every
     * ancestor and asks only about the object in front of it. This is for the callers that hold one
     * object and no path.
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
     * Forgets the eye state of {@code root}'s tree — the document being closed, and nobody else's.
     *
     * <p>⚠️ This used to be a {@code clear()}. The set is a process-wide static while a window can
     * hold several open documents at once, so closing one — or merely opening a second project,
     * which is where {@code loadNewProject} calls this — took the other editor's hides with it and
     * everything it had turned off came back on.
     */
    public static void forget(@Nullable ESObject root) {
        if (root == null || HIDDEN.isEmpty()) {
            return;
        }
        HIDDEN.remove(root);
        for (ESObject child : root.childObjects()) {
            forget(child);
        }
    }
}
