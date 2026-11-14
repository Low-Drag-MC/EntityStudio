package com.lowdragmc.entitystudio.runtime.notify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.notify.Notify;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifySource;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Six of the built-in types — named, montage and script notifies, each as an instant and a window: registered on both
 * sides, placed where Unreal places them, and every one of them named — which the editor leans on three times over:
 * the double-click on the bar, the names offered again under "Add Notify...", and the name a "Replace with..."
 * carries across. A type whose {@code canRelabel} says no is invisible to all three.
 */
class RuntimeNotifyTypesTest {

    private static final List<String> BUILT_IN = List.of(
            NamedNotify.ID,
            NamedNotifyState.ID,
            MontageNotify.ID,
            MontageNotifyWindow.ID,
            ScriptNotify.ID,
            ScriptNotifyState.ID);

    @BeforeAll
    static void bootstrap() {
        // copy() goes through LDLib2's persisted-field walk, which needs the String accessor —
        // registered by whichever test ran first in a full run, and by nobody in a subset
        HeadlessAccessors.registerAll();
        RuntimeNotifyTypes.bootstrap();
    }

    @Test
    void theSixBuiltInTypesAreRegistered() {
        for (String id : BUILT_IN) {
            assertTrue(NotifyTypes.has(id), id);
        }
    }

    @Test
    void montageNotifiesAreMontageOnlyAndBranchingPointsByNature() {
        for (String id : List.of(MontageNotify.ID, MontageNotifyWindow.ID)) {
            NotifyType<?> type = NotifyTypes.byId(id);
            assertFalse(type.canBePlaced(NotifySource.CLIP), id + " on a clip");
            assertTrue(type.canBePlaced(NotifySource.MONTAGE), id + " on a montage");
            assertTrue(type.isNativeBranchingPoint(), id);
        }
        for (String id : List.of(NamedNotify.ID, NamedNotifyState.ID, ScriptNotify.ID, ScriptNotifyState.ID)) {
            NotifyType<?> type = NotifyTypes.byId(id);
            assertTrue(type.canBePlaced(NotifySource.CLIP), id + " on a clip");
            assertTrue(type.canBePlaced(NotifySource.MONTAGE), id + " on a montage");
            assertFalse(type.isNativeBranchingPoint(), id);
        }
        assertEquals(NotifyKind.INSTANT, NotifyTypes.byId(MontageNotify.ID).kind());
        assertEquals(NotifyKind.STATE, NotifyTypes.byId(MontageNotifyWindow.ID).kind());
    }

    /** Caught by the notify-track uitest: "Replace with Script" lost the name because nothing said it could take one. */
    @Test
    void everyBuiltInTypeCarriesANameTheEditorCanRetype() {
        for (String id : BUILT_IN) {
            Notify notify = NotifyTypes.byId(id).create();
            assertTrue(notify.canRelabel(), id + " can be renamed");
            assertTrue(notify.relabel("Swing"), id + " took the name");
            assertEquals("Swing", notify.label(), id + " says it");
            assertFalse(notify.relabel("Swing"), id + " reports no change for the same name");
            assertEquals("Swing", notify.copy().label(), id + "'s copy keeps it");
        }
    }

    /** A script with no name says its script; with one, the name — and the name is what a replace carries. */
    @Test
    void aScriptNotifyIsLabelledByItsNameOrElseItsScript() {
        ScriptNotify script = new ScriptNotify("entitystudio:scripts/footstep");
        assertEquals("footstep", script.label());
        script.relabel("left");
        assertEquals("left", script.label());
        script.relabel("");
        assertEquals("footstep", script.label(), "an empty name falls back to the script");
    }
}
