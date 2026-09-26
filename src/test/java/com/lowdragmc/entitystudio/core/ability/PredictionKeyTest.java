package com.lowdragmc.entitystudio.core.ability;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link PredictionKey} and {@link PredictionKeyDelegates}: Unreal's rules, in the order a client meets them. */
class PredictionKeyTest {

    @BeforeEach
    @AfterEach
    void forget() {
        PredictionKeyDelegates.clear();
    }

    @Test
    void aClientMakesKeysAndTheAuthorityDoesNot() {
        assertSame(PredictionKey.NONE, PredictionKey.createNewPredictionKey(true),
                "the authority never makes a prediction key");
        PredictionKey key = PredictionKey.createNewPredictionKey(false);
        assertTrue(key.isValidKey());
        assertTrue(key.isValidForMorePrediction(), "a client's own key is one to predict under");
    }

    @Test
    void aServerKeyIsNoKeyToPredictUnderAndHasNoChain() {
        assertSame(PredictionKey.NONE, PredictionKey.createNewServerInitiatedKey(false));
        PredictionKey key = PredictionKey.createNewServerInitiatedKey(true);
        assertTrue(key.isValidKey());
        assertFalse(key.isLocalClientKey(), "nothing is acknowledged for it");
        assertFalse(key.isValidForMorePrediction());
        assertSame(key, key.generateDependentPredictionKey(), "a server key has no dependents");
    }

    @Test
    void equalityIsTheKeyAndItsKindButNotItsBase() {
        assertEquals(new PredictionKey(7, 0, false), new PredictionKey(7, 3, false));
        assertNotEquals(new PredictionKey(7, 0, false), new PredictionKey(7, 0, true));
    }

    @Test
    void aDependentKeyRemembersItsChainAndIsTiedToTheKeyBeforeIt() {
        PredictionKey first = PredictionKey.createNewPredictionKey(false);
        PredictionKey second = first.generateDependentPredictionKey();
        PredictionKey third = second.generateDependentPredictionKey();
        assertEquals(first.current(), second.base(), "the chain's first key is the base");
        assertEquals(first.current(), third.base(), "all the way down");

        List<String> heard = new ArrayList<>();
        PredictionKeyDelegates.newRejectedDelegate(third.current(), () -> heard.add("third rejected"));
        PredictionKeyDelegates.reject(first.current());
        assertEquals(List.of("third rejected"), heard, "rejecting an earlier key rejects every later one");
    }

    @Test
    void aLaterKeyAcknowledgedAcknowledgesTheOneBeforeIt() {
        PredictionKey first = PredictionKey.createNewPredictionKey(false);
        PredictionKey second = first.generateDependentPredictionKey();
        List<String> heard = new ArrayList<>();
        PredictionKeyDelegates.newCaughtUpDelegate(first.current(), () -> heard.add("first caught up"));
        PredictionKeyDelegates.catchUpTo(second.current());
        assertEquals(List.of("first caught up"), heard);
        assertFalse(PredictionKeyDelegates.isPending(first.current()));
    }

    /** The legacy half Unreal still has on by default: an earlier key acknowledged acknowledges the later ones. */
    @Test
    void anEarlierKeyAcknowledgedAcknowledgesTheOnesAfterIt() {
        PredictionKey first = PredictionKey.createNewPredictionKey(false);
        PredictionKey second = first.generateDependentPredictionKey();
        List<String> heard = new ArrayList<>();
        PredictionKeyDelegates.newCaughtUpDelegate(second.current(), () -> heard.add("second caught up"));
        PredictionKeyDelegates.catchUpTo(first.current());
        assertEquals(List.of("second caught up"), heard);
    }

    @Test
    void settlingRunsOnceAndForgetsButARejectionBroadcastDoesNot() {
        int key = PredictionKey.createNewPredictionKey(false).current();
        List<String> heard = new ArrayList<>();
        PredictionKeyDelegates.newRejectedDelegate(key, () -> heard.add("rejected"));
        PredictionKeyDelegates.broadcastRejectedDelegate(key);
        assertTrue(PredictionKeyDelegates.isPending(key), "a failed activation's broadcast leaves the key to be settled");
        PredictionKeyDelegates.reject(key);
        PredictionKeyDelegates.reject(key);
        assertEquals(List.of("rejected", "rejected"), heard, "one broadcast, then one settling — not a third");
        assertFalse(PredictionKeyDelegates.isPending(key));
    }

    @Test
    void rejectOrCaughtUpRunsOnWhicheverComesFirstAndOnlyOnce() {
        int key = PredictionKey.createNewPredictionKey(false).current();
        List<String> heard = new ArrayList<>();
        PredictionKeyDelegates.newRejectOrCaughtUpDelegate(key, () -> heard.add("undone"));
        PredictionKeyDelegates.catchUpTo(key);
        PredictionKeyDelegates.reject(key);
        assertEquals(List.of("undone"), heard);
    }

    @Test
    void aStaleKeyIsDroppedWithoutRunningAnything() {
        List<String> heard = new ArrayList<>();
        PredictionKeyDelegates.newCaughtUpDelegate(5, () -> heard.add("5"));
        PredictionKeyDelegates.newCaughtUpDelegate(300, () -> heard.add("300"));
        PredictionKeyDelegates.dropStale(290, 128);
        assertFalse(PredictionKeyDelegates.isPending(5), "far behind the acknowledged key: never sent, forgotten");
        assertTrue(PredictionKeyDelegates.isPending(300), "near it: still waiting");
        assertTrue(heard.isEmpty(), "dropped, not caught up — Unreal's default since 5.5");
    }
}
