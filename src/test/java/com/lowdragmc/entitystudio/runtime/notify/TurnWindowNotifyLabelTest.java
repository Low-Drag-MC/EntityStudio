package com.lowdragmc.entitystudio.runtime.notify;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.core.movement.turn.TurnMode;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.core.notify.NotifyPhase;
import com.lowdragmc.entitystudio.core.notify.NotifyRef;
import com.lowdragmc.entitystudio.testsupport.EsEnglish;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * A Turn Window's two names: the bar shows the mode as its dropdown names it, and a listener filters on the label,
 * which no language changes.
 */
class TurnWindowNotifyLabelTest {

    @BeforeAll
    static void english() {
        EsEnglish.speak();
    }

    @AfterAll
    static void languageBack() {
        EsEnglish.restore();
    }

    @Test
    void theBarShowsTheModesNameAndTheListenerKeepsTheId() {
        TurnWindowNotify steer = new TurnWindowNotify(TurnMode.CONTROL_ROTATION, 45f);
        assertEquals("Control Rotation 45°/s", steer.displayLabel());
        assertEquals("control_rotation 45°/s", steer.label());

        TurnWindowNotify locked = new TurnWindowNotify(TurnMode.LOCKED, 360f);
        assertEquals("Locked", locked.displayLabel());
        assertEquals("locked", locked.label());

        TurnWindowNotify warp = new TurnWindowNotify(TurnMode.WARP_TARGET, -1f).setWarpTarget("Track");
        assertEquals("Warp Target Track ∞", warp.displayLabel());
        assertEquals("warp_target Track ∞", warp.label());
    }

    @Test
    void aListenerHearsTheLabelInWhateverLanguage() {
        NotifyEvent event = NotifyEvent.state(1, 0f, 0.5f, 0, new TurnWindowNotify(TurnMode.MOVEMENT, 90f));
        NotifyRef ref = new NotifyRef(event, "montage", "montage", 1f, 0f, false, 0);
        NotifyFire fire = new NotifyFire(ref, NotifyPhase.BEGIN, 0.5f, 0f, false, 1);
        assertEquals("movement 90°/s", fire.name());
        assertEquals("Movement 90°/s", event.displayLabel());
    }
}
