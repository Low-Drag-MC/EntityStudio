package com.lowdragmc.entitystudio.runtime.debug;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/** {@link DebugReceiver}: which readings the client keeps. */
class DebugReceiverTest {

    @AfterEach
    void forget() {
        DebugReceiver.reset();
    }

    private static DebugReading reading(int entityId) {
        return new DebugReading(entityId, Map.of());
    }

    /**
     * ⚠️ <b>A reading still in flight when the overlay closed does not bring the stale one back.</b>
     * {@code es_attribute_debug} (now {@code es_debugger}) caught it under a loaded sweep: the server
     * sent one more reading before it heard the subscription dropped, it landed after the readings
     * were cleared, and it stayed.
     */
    @Test
    void aReadingThatArrivesAfterTheSubscriptionWasDroppedIsNotKept() {
        DebugReceiver.want(7);
        assertEquals(List.of(7), DebugReceiver.drainWanted());
        DebugReceiver.accept(reading(7));
        assertNotNull(DebugReceiver.latest(7), "a reading of a body being watched is kept");

        List<Integer> dropped = null;
        for (int tick = 0; tick < 20 && dropped == null; tick++) {
            dropped = DebugReceiver.drainWanted();
        }
        assertEquals(List.of(), dropped, "nobody looking: the subscription is given up");
        assertNull(DebugReceiver.latest(7));

        DebugReceiver.accept(reading(7));
        assertNull(DebugReceiver.latest(7), "and the reading sent before the server heard is not kept");
    }
}
