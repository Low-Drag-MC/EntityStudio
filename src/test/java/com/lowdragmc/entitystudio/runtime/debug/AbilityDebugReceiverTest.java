package com.lowdragmc.entitystudio.runtime.debug;

import com.lowdragmc.entitystudio.core.debug.AbilityDebugSnapshot;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/** {@link AbilityDebugReceiver}: which readings the client keeps. */
class AbilityDebugReceiverTest {

    @AfterEach
    void forget() {
        AbilityDebugReceiver.reset();
    }

    private static AbilityDebugSnapshot reading(int entityId) {
        return new AbilityDebugSnapshot(entityId, "body", List.of(), List.of(), List.of(), List.of());
    }

    /**
     * ⚠️ <b>A reading still in flight when the overlay closed does not bring the stale one back.</b>
     * {@code es_attribute_debug} caught it under a loaded sweep: the server sent one more reading
     * before it heard the subscription dropped, it landed after the readings were cleared, and it
     * stayed.
     */
    @Test
    void aReadingThatArrivesAfterTheSubscriptionWasDroppedIsNotKept() {
        AbilityDebugReceiver.want(7);
        assertEquals(List.of(7), AbilityDebugReceiver.drainWanted());
        AbilityDebugReceiver.accept(reading(7));
        assertNotNull(AbilityDebugReceiver.latest(7), "a reading of a body being watched is kept");

        List<Integer> dropped = null;
        for (int tick = 0; tick < 20 && dropped == null; tick++) {
            dropped = AbilityDebugReceiver.drainWanted();
        }
        assertEquals(List.of(), dropped, "nobody looking: the subscription is given up");
        assertNull(AbilityDebugReceiver.latest(7));

        AbilityDebugReceiver.accept(reading(7));
        assertNull(AbilityDebugReceiver.latest(7), "and the reading sent before the server heard is not kept");
    }
}
