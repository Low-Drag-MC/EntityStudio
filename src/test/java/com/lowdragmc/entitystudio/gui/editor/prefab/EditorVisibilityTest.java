package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>The Hierarchy's eye belongs to a document, and the set it is kept in does not.</b>
 *
 * <p>A window can hold several editors at once (LDLib2 opens a second one when a second project is
 * loaded into it), and this set is a process-wide static. Closing a document used to {@code clear()}
 * it, so opening a second project turned every object the <i>other</i> editor had hidden back on,
 * with nothing on screen to say why.
 */
class EditorVisibilityTest {

    private final ESObject a = tree("A");
    private final ESObject b = tree("B");

    /** root -> child -> grandchild, so "forgets the whole tree" is distinguishable from "forgets the root". */
    private static ESObject tree(String name) {
        ESObject root = new ESObject(name);
        ESObject child = new ESObject(name + ".child");
        ESObject grandchild = new ESObject(name + ".grandchild");
        child.addChild(grandchild);
        root.addChild(child);
        return root;
    }

    private static ESObject grandchildOf(ESObject root) {
        return root.childObjects().get(0).childObjects().get(0);
    }

    @AfterEach
    void forgetBoth() {
        EditorVisibility.forget(a);
        EditorVisibility.forget(b);
    }

    @Test
    void closingOneDocumentLeavesTheOtherEditorsHidesAlone() {
        EditorVisibility.setHidden(a.childObjects().get(0), true);
        EditorVisibility.setHidden(b.childObjects().get(0), true);

        EditorVisibility.forget(a);

        assertFalse(EditorVisibility.isHidden(a.childObjects().get(0)),
                "the document being closed is forgotten");
        assertTrue(EditorVisibility.isHidden(b.childObjects().get(0)),
                "and the one still open keeps what its author hid");
    }

    /** Every object of the tree, not just the root — the eye is per object. */
    @Test
    void itForgetsTheWholeTree() {
        EditorVisibility.setHidden(a, true);
        EditorVisibility.setHidden(grandchildOf(a), true);

        EditorVisibility.forget(a);

        assertFalse(EditorVisibility.isHidden(a));
        assertFalse(EditorVisibility.isHidden(grandchildOf(a)));
    }

    /** Closing with nothing open is the ordinary case at startup. */
    @Test
    void forgettingNothingIsHarmless() {
        EditorVisibility.setHidden(b, true);

        EditorVisibility.forget(null);

        assertTrue(EditorVisibility.isHidden(b));
    }
}
