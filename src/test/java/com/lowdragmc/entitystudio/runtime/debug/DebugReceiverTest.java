package com.lowdragmc.entitystudio.runtime.debug;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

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

    private static ComponentReport reading(ComponentAddress address) {
        return new ComponentReport(address, true, Map.of());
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

        ComponentReport fromBody = new ComponentReport(mover, true, Map.of());
        ComponentReport fromWings = new ComponentReport(wingsMover, false, Map.of());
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

    /**
     * ⚠️ <b>Not on the first quiet tick</b>, nor the ninth: a tick with no draw is ordinary (focus lost, a screen
     * over the window), and dropping on it made the panel flicker. Pinned to the tick, where the first version
     * of this looped up to twenty and would have passed on any number.
     */
    @Test
    void theSubscriptionIsGivenUpOnTheTenthQuietTickAndNotBefore() {
        ComponentAddress mover = at(7, "body", MOVER);
        DebugReceiver.want(mover);
        assertEquals(List.of(mover), DebugReceiver.drainWanted());
        for (int tick = 1; tick < DebugReceiver.IDLE_TICKS_BEFORE_DROP; tick++) {
            assertNull(DebugReceiver.drainWanted(), "still subscribed after " + tick + " quiet ticks");
        }
        assertEquals(List.of(), DebugReceiver.drainWanted(), "given up on the tenth");
    }

    /**
     * ⭐ <b>Refused mid-session</b> (an operator deopped while watching): the readings kept are dropped, so
     * nothing goes on being drawn as live; and the same subscription is asked again every two seconds, not
     * every tick and not never — so being made an operator again recovers on its own.
     */
    @Test
    void aRefusalDropsWhatWasKeptAndIsAskedAgainEveryTwoSeconds() {
        ComponentAddress mover = at(7, "body", MOVER);
        DebugReceiver.want(mover);
        assertEquals(List.of(mover), DebugReceiver.drainWanted());
        DebugReceiver.take(new DebugPayloads.Readings(List.of(reading(mover)), false));
        assertNotNull(DebugReceiver.latest(mover));

        DebugReceiver.take(DebugPayloads.Readings.refusal());
        assertTrue(DebugReceiver.refused());
        assertNull(DebugReceiver.latest(mover), "a refusal drops the reading it had");

        for (int tick = 1; tick < DebugReceiver.REFUSED_RETRY_TICKS; tick++) {
            DebugReceiver.want(mover);
            assertNull(DebugReceiver.drainWanted(), "not asked again on tick " + tick);
        }
        DebugReceiver.want(mover);
        assertEquals(List.of(mover), DebugReceiver.drainWanted(), "asked again after two seconds");

        DebugReceiver.take(new DebugPayloads.Readings(List.of(reading(mover)), false));
        assertFalse(DebugReceiver.refused(), "and an answer that is not a refusal ends it");
        assertNotNull(DebugReceiver.latest(mover));
        DebugReceiver.want(mover);
        assertNull(DebugReceiver.drainWanted(), "after which an unchanged set is quiet again");
    }

    /** ⚠️ The cap is the codec's: more than it may send are cut to it, not sent and refused. */
    @Test
    void moreThanTheCapAreCutToIt() {
        for (int i = 0; i < DebugPayloads.MAX_WATCHED + 10; i++) {
            DebugReceiver.want(at(i + 1, "body", MOVER));
        }
        assertEquals(DebugPayloads.MAX_WATCHED, DebugReceiver.drainWanted().size());
    }

    /**
     * ⭐ Every reading is numbered, and a surface keeping a history takes each once — several at a time after a frame this
     * client did not draw, where the newest alone would leave the ones before it unseen — the last few dozen of them.
     */
    @Test
    void everyReadingThatArrivedIsTakenOnceInOrder() {
        ComponentAddress mover = at(7, "body", MOVER);
        DebugReceiver.want(mover);
        DebugReceiver.drainWanted();
        ComponentReport first = new ComponentReport(mover, true, Map.of());
        ComponentReport second = new ComponentReport(mover, false, Map.of());
        DebugReceiver.accept(first);
        DebugReceiver.accept(second);
        List<DebugReceiver.NumberedReport> taken = DebugReceiver.since(mover, 0);
        assertEquals(
                List.of(first, second),
                taken.stream().map(DebugReceiver.NumberedReport::report).toList());
        long last = taken.getLast().number();
        assertEquals(List.of(), DebugReceiver.since(mover, last), "nothing new since the last taken");

        for (int i = 0; i < DebugReceiver.RECENT_KEPT + 5; i++) {
            DebugReceiver.accept(reading(mover));
        }
        assertEquals(DebugReceiver.RECENT_KEPT, DebugReceiver.since(mover, last).size(), "the oldest let go");
        DebugReceiver.take(DebugPayloads.Readings.refusal());
        assertEquals(List.of(), DebugReceiver.since(mover, 0), "and a refusal drops them all, as it does the newest");
    }
}
