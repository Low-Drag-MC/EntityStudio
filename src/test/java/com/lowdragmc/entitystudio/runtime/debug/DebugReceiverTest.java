package com.lowdragmc.entitystudio.runtime.debug;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/** {@link DebugReceiver}: which readings the client keeps, and what it tells the server. */
class DebugReceiverTest {

    private static final UUID OBJECT = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID MOVER = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID ABILITIES = UUID.fromString("00000000-0000-0000-0000-000000000003");

    @AfterEach
    void forget() {
        DebugReceiver.reset();
    }

    private static ComponentAddress at(int entity, String mount, UUID component) {
        return new ComponentAddress(entity, mount, OBJECT, component);
    }

    private static DebugReadings reading(ComponentAddress address) {
        return new DebugReadings(address, true, Map.of());
    }

    /**
     * ⚠️ <b>A reading still in flight when the overlay closed does not bring the stale one back.</b>
     * {@code es_debugger} caught it under a loaded sweep: the server sent one more reading before it heard
     * the subscription dropped, it landed after the readings were cleared, and it stayed.
     */
    @Test
    void aReadingThatArrivesAfterTheSubscriptionWasDroppedIsNotKept() {
        ComponentAddress mover = at(7, "body", MOVER);
        DebugReceiver.want(mover);
        assertEquals(List.of(mover), DebugReceiver.drainWanted());
        DebugReceiver.accept(reading(mover));
        assertNotNull(DebugReceiver.latest(mover), "a reading of a component being watched is kept");

        List<ComponentAddress> dropped = null;
        for (int tick = 0; tick < 20 && dropped == null; tick++) {
            dropped = DebugReceiver.drainWanted();
        }
        assertEquals(List.of(), dropped, "nobody looking: the subscription is given up");
        assertNull(DebugReceiver.latest(mover));

        DebugReceiver.accept(reading(mover));
        assertNull(DebugReceiver.latest(mover), "and the reading sent before the server heard is not kept");
    }

    /**
     * ⭐ Readings are kept <b>per component</b>: two on one body, and the same place on two mounts, are
     * different answers — the old receiver kept one reading per body.
     */
    @Test
    void readingsAreKeptPerComponent() {
        ComponentAddress mover = at(7, "body", MOVER);
        ComponentAddress abilities = at(7, "body", ABILITIES);
        ComponentAddress wingsMover = at(7, "wings", MOVER);
        DebugReceiver.want(mover);
        DebugReceiver.want(abilities);
        DebugReceiver.want(wingsMover);
        assertEquals(List.of(mover, abilities, wingsMover), DebugReceiver.drainWanted());

        DebugReadings fromBody = new DebugReadings(mover, true, Map.of());
        DebugReadings fromWings = new DebugReadings(wingsMover, false, Map.of());
        DebugReceiver.accept(fromBody);
        DebugReceiver.accept(fromWings);
        assertEquals(fromBody, DebugReceiver.latest(mover));
        assertEquals(fromWings, DebugReceiver.latest(wingsMover), "the same place on another mount is its own");
        assertNull(DebugReceiver.latest(abilities), "and one nothing has arrived for is still waiting");
    }

    /**
     * The server is told only when the set <b>changes</b>, and a component that stops being wanted takes
     * its reading with it straight away.
     */
    @Test
    void theServerIsToldOnlyWhatChanged() {
        ComponentAddress mover = at(7, "body", MOVER);
        ComponentAddress abilities = at(7, "body", ABILITIES);
        DebugReceiver.want(mover);
        DebugReceiver.want(abilities);
        assertEquals(List.of(mover, abilities), DebugReceiver.drainWanted());
        DebugReceiver.accept(reading(mover));
        DebugReceiver.accept(reading(abilities));

        DebugReceiver.want(mover);
        DebugReceiver.want(abilities);
        assertNull(DebugReceiver.drainWanted(), "the same set again says nothing");

        DebugReceiver.want(mover);
        assertEquals(List.of(mover), DebugReceiver.drainWanted(), "one fewer is a new set");
        assertNotNull(DebugReceiver.latest(mover));
        assertNull(DebugReceiver.latest(abilities), "and the one let go of is forgotten");
    }

    /** ⚠️ The cap is the codec's: more than it may send are cut to it, not sent and refused. */
    @Test
    void moreThanTheCapAreCutToIt() {
        for (int i = 0; i < DebugPayloads.MAX_WATCHED + 10; i++) {
            DebugReceiver.want(at(i + 1, "body", MOVER));
        }
        assertEquals(DebugPayloads.MAX_WATCHED, DebugReceiver.drainWanted().size());
    }
}
