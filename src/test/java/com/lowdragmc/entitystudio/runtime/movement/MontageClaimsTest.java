package com.lowdragmc.entitystudio.runtime.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.MontageMoveIntentBlock;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionMix;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The server's check on the montage travel a client asks for, on its own: which START it runs and at
 * what rate, how long one the server's play does not bear out is run on the client's word, and when
 * a claimed travel is taken back.
 */
class MontageClaimsTest {

    private static final String REF = "montage/attack.es_montage.nbt";
    private static final float TICK = 1f / 20f;

    /** The server's plays, as a test sets them. */
    private final Map<Integer, MontageClaims.Play> plays = new HashMap<>();
    /** Plays of another montage under a key {@link #plays} may use too: another play of the same run. */
    private final Map<Integer, MontageClaims.Play> others = new HashMap<>();

    private final MontageClaims claims = new MontageClaims();
    /** Whether the body still carries the claimed travel — the mover's answer, stood in for. */
    private boolean running = true;

    private static MontageMoveIntentBlock start(String ref, float position, float rate, int key) {
        return new MontageMoveIntentBlock().start(ref, position, rate, key);
    }

    private MontageClaims.Play find(int key, String ref) {
        for (Map<Integer, MontageClaims.Play> each : List.of(plays, others)) {
            MontageClaims.Play play = each.get(key);
            if (play != null && play.ref().equals(ref)) {
                return play;
            }
        }
        return null;
    }

    private float admit(MontageMoveIntentBlock claim) {
        return claims.admit(claim, this::find);
    }

    private MontageClaims.Action review() {
        return claims.review(this::find, ref -> running);
    }

    /** Ticks {@link #review} {@code n} times, advancing every play by a tick, and returns the last answer. */
    private MontageClaims.Action reviewTicks(int n) {
        MontageClaims.Action last = null;
        for (int i = 0; i < n; i++) {
            plays.replaceAll((key, play) ->
                    new MontageClaims.Play(play.ref(), play.position() + TICK * play.rate(), play.rate(), play.mix()));
            last = review();
            if (last != null) {
                return last;
            }
        }
        return last;
    }

    @Test
    void aStartTheServersPlayBearsOutRunsAtThePlaysRateNotTheClaimedOne() {
        plays.put(7, new MontageClaims.Play(REF, 0.15f, 1.5f));

        float rate = admit(start(REF, 0f, 3f, 7));

        assertEquals(1.5f, rate, 0f, "the rate is the server's play's, whatever the request said");
        assertEquals(1, claims.confirmed());
        assertEquals(0, claims.rejected());
        assertNull(reviewTicks(40), "borne out on arrival: nothing to do while the play goes on");
    }

    @Test
    void aStartUnderNoKeyIsRefused() {
        plays.put(7, new MontageClaims.Play(REF, 0f, 1f));

        assertTrue(Float.isNaN(admit(start(REF, 0f, 1f, 0))), "no predicted play has key 0");
        assertEquals(1, claims.rejected());
        assertEquals(0, claims.confirmed());
        assertEquals(MontageClaims.Refusal.NO_KEY, claims.refusal());
    }

    /**
     * Another montage under the claim's key is another play of the same run — a charge, then the blow its release
     * plays after a delay, both under the run's key — not the claim's: it neither refuses the claim nor bears it out,
     * and the claim's own play does when it comes.
     */
    @Test
    void anotherMontageUnderTheKeyIsAnotherPlayNotARefusal() {
        others.put(7, new MontageClaims.Play("montage/charge.es_montage.nbt", 1.5f, 1f));

        assertEquals(1f, admit(start(REF, 0f, 1f, 7)), 0f, "its own play is not here yet: run on the client's word");
        assertEquals(0, claims.rejected());
        assertEquals(0, claims.confirmed());

        plays.put(7, new MontageClaims.Play(REF, 0f, 1f));
        assertNull(reviewTicks(2), "borne out by its own play");
        assertEquals(1, claims.confirmed());
    }

    /**
     * The tolerance is real time: a play at twice the pace is allowed twice the montage seconds, since the two are
     * apart by however long the request waited in the server's queue.
     */
    @Test
    void thePositionIsHeldToHalfASecondOfRealTime() {
        plays.put(1, new MontageClaims.Play(REF, 1.4f, 1f));
        assertEquals(1f, admit(start(REF, 1f, 1f, 1)), 0f, "0.4 s apart at real time: borne out");
        assertEquals(1, claims.confirmed());

        plays.put(2, new MontageClaims.Play(REF, 1.9f, 2f));
        assertEquals(2f, admit(start(REF, 1f, 2f, 2)), 0f, "0.9 montage seconds at twice the pace is 0.45 s");
        assertEquals(2, claims.confirmed());

        plays.put(3, new MontageClaims.Play(REF, 1.7f, 1f));
        assertEquals(1f, admit(start(REF, 1f, 1f, 3)), 0f, "0.7 s apart runs, but only provisionally");
        assertEquals(2, claims.confirmed(), "and is not counted as borne out");
    }

    /**
     * The RPC that makes the server's play has not run yet: the travel runs on the client's word, no
     * faster than real time, and is borne out when the play turns up where the claim says it is.
     */
    @Test
    void aStartWhosePlayArrivesLaterRunsProvisionallyAndIsBorneOut() {
        float rate = admit(start(REF, 0.2f, 3f, 9));

        assertEquals(1f, rate, 0f, "on the client's word, no faster than the montage's own pace");
        assertEquals(0, claims.confirmed());
        assertNull(reviewTicks(3), "waiting");

        // the play arrives, started where the claim was three ticks ago
        plays.put(9, new MontageClaims.Play(REF, 0.2f + 3 * TICK, 1f));
        assertNull(reviewTicks(1), "borne out at the pace it ran at: nothing to change");
        assertEquals(1, claims.confirmed());
        assertNull(reviewTicks(40), "and it stands");
        assertEquals(0, claims.cancelled());
    }

    /**
     * Borne out, but the play goes at another pace than the provisional one (a play faster than the montage's own,
     * which the provisional run is held below): re-anchored at the play's pace, on from where the travel has got to,
     * which is where the client's travel is. Not where the server's play is: that started when its RPC was read, here
     * a tick after the request, and anchored there the server's travel ran a tick behind the client's for the rest of
     * the montage (doc 54 §10).
     */
    @Test
    void aProvisionalStartBorneOutAtAnotherPaceIsReanchoredOnTheTravelsOwnClock() {
        admit(start(REF, 0f, 1.5f, 9));
        reviewTicks(2);
        // the play turns up a tick behind the travel
        plays.put(9, new MontageClaims.Play(REF, TICK * 1.5f, 1.5f));

        MontageClaims.Action action = reviewTicks(1);

        assertNotNull(action);
        assertFalse(action.takeBack());
        assertEquals(REF, action.ref());
        assertEquals(1.5f, action.rate(), 0f, "the play's pace");
        assertEquals(
                3 * TICK * 1.5f,
                action.position(),
                1e-5f,
                "three ticks at the play's pace from where the travel started, not the play's 2 ticks' worth");
        assertEquals(1, claims.confirmed());
    }

    /**
     * A client may lock its own turning, as an aimed move does on the copy that aimed it — the turn is the
     * stricter of the claim's and the play's. The server's play of an aimed move is made by a copy that does not aim,
     * so it locks nothing (doc 54 §10); taken as the play has it, the server's travel turned freely under the client's
     * locked one, and restarted to do so.
     */
    @Test
    void aClaimLockingItsTurnKeepsItWhereThePlayWouldLetItTurn() {
        RootMotionMix locked = new RootMotionMix(MoveMixMode.OVERRIDE_ALL, RootMotionTurn.LOCKED);
        plays.put(
                7,
                new MontageClaims.Play(
                        REF, 0f, 1f, new RootMotionMix(MoveMixMode.OVERRIDE_ALL, RootMotionTurn.MOVER_SETTING)));
        admit(new MontageMoveIntentBlock().start(REF, 0f, 1f, 7, locked));
        assertEquals(locked, claims.admittedMix(), "borne out on arrival: locked as the client locked it");
        assertNull(reviewTicks(40), "and nothing to restart");

        // the same, its play arriving after it: borne out without a restart
        admit(new MontageMoveIntentBlock().start(REF, 0f, 1f, 9, locked));
        reviewTicks(2);
        plays.put(
                9,
                new MontageClaims.Play(
                        REF, 2 * TICK, 1f, new RootMotionMix(MoveMixMode.OVERRIDE_ALL, RootMotionTurn.ALLOWED)));
        assertNull(reviewTicks(1), "a play that lets it turn does not unlock it");
        assertEquals(2, claims.confirmed());
    }

    /** How the travel mixes in is the play's too — a client cannot unlock a finisher by saying so. */
    @Test
    void aStartMixesInAsTheServersPlayDoesNotAsTheRequestSays() {
        RootMotionMix locked = new RootMotionMix(MoveMixMode.OVERRIDE_ALL, RootMotionTurn.LOCKED);
        plays.put(7, new MontageClaims.Play(REF, 0f, 1f, locked));

        admit(new MontageMoveIntentBlock()
                .start(REF, 0f, 1f, 7, new RootMotionMix(MoveMixMode.ADDITIVE_VELOCITY, RootMotionTurn.ALLOWED)));

        assertEquals(locked, claims.admittedMix());
        assertNull(reviewTicks(40), "borne out on arrival, mixed in as the play is: nothing to change");
    }

    /** Run on the client's word while the play is on its way, and restarted as the play has it when that differs. */
    @Test
    void aProvisionalStartBorneOutMixedInAnotherWayIsRestartedAsThePlayHasIt() {
        RootMotionMix claimed = new RootMotionMix(MoveMixMode.OVERRIDE_ALL, RootMotionTurn.ALLOWED);
        admit(new MontageMoveIntentBlock().start(REF, 0f, 1f, 9, claimed));
        assertEquals(claimed, claims.admittedMix(), "the client's word, while there is nothing else");
        reviewTicks(2);

        RootMotionMix played = new RootMotionMix(MoveMixMode.OVERRIDE_ALL, RootMotionTurn.LOCKED);
        plays.put(9, new MontageClaims.Play(REF, 2 * TICK, 1f, played));
        MontageClaims.Action action = reviewTicks(1);

        assertNotNull(action, "the same pace, but not the same play");
        assertFalse(action.takeBack());
        assertEquals(played, action.mix());
        assertEquals(1f, action.rate(), 0f);
        assertNull(reviewTicks(40), "and from then on it stands");
    }

    /**
     * Never borne out: taken back once the grace runs out, and from then on the client's word runs
     * nothing — a START is only run again once one is borne out on arrival.
     */
    @Test
    void aStartNeverBorneOutIsTakenBackAndTheClientsWordStopsCounting() {
        assertEquals(1f, admit(start(REF, 0f, 1f, 11)), 0f);

        for (int i = 0; i < MontageClaims.GRACE_TICKS; i++) {
            assertNull(reviewTicks(1), "still within the grace on tick " + i);
        }
        MontageClaims.Action action = reviewTicks(1);

        assertNotNull(action, "taken back after the grace");
        assertTrue(action.takeBack());
        assertEquals(REF, action.ref());
        assertEquals(1, claims.cancelled());
        assertEquals(MontageClaims.Refusal.NOT_PLAYED, action.reason(), "nothing played it under its key");
        assertEquals(11, action.key(), "the key it was claimed under, for the warning to name");

        assertTrue(Float.isNaN(admit(start(REF, 0f, 1f, 12))), "nothing the server plays bears this out either");
        assertEquals(1, claims.rejected());
        assertEquals(MontageClaims.Refusal.UNPROVEN, claims.refusal());

        plays.put(13, new MontageClaims.Play(REF, 0.05f, 1f));
        assertEquals(1f, admit(start(REF, 0f, 1f, 13)), 0f, "borne out on arrival still runs");
        assertEquals(
                1f,
                admit(start(REF, 0f, 1f, 14)),
                0f,
                "and puts the client's word back in credit: a play not there yet runs provisionally again");
    }

    /** Another montage turning up under the key does not bear the claim out: it is still taken back after the grace. */
    @Test
    void aProvisionalStartIsNotBorneOutByAnotherMontageUnderItsKey() {
        admit(start(REF, 0f, 1f, 5));
        others.put(5, new MontageClaims.Play("montage/dodge.es_montage.nbt", 0f, 1f));

        MontageClaims.Action action = reviewTicks(MontageClaims.GRACE_TICKS + 1);

        assertNotNull(action);
        assertTrue(action.takeBack());
        assertEquals(MontageClaims.Refusal.NOT_PLAYED, action.reason());
        assertEquals(0, claims.confirmed());
    }

    /**
     * The server's play has gone and the travel it claimed is still running: the client's CANCEL has
     * {@link MontageClaims#END_GRACE_TICKS} to arrive, and the server takes the travel back itself if
     * it does not.
     */
    @Test
    void aClaimedTravelMayNotOutliveItsPlayByMoreThanTheGrace() {
        plays.put(3, new MontageClaims.Play(REF, 0f, 1f));
        admit(start(REF, 0f, 1f, 3));
        reviewTicks(10);

        plays.remove(3);
        for (int i = 0; i < MontageClaims.END_GRACE_TICKS; i++) {
            assertNull(reviewTicks(1), "the CANCEL may still be on its way on tick " + i);
        }
        MontageClaims.Action action = reviewTicks(1);

        assertNotNull(action);
        assertTrue(action.takeBack());
        assertEquals(1, claims.cancelled());
        assertEquals(MontageClaims.Refusal.OUTLIVED, action.reason());
    }

    @Test
    void theClientsCancelWithinTheGraceIsAllItTakes() {
        plays.put(3, new MontageClaims.Play(REF, 0f, 1f));
        admit(start(REF, 0f, 1f, 3));
        plays.remove(3);
        reviewTicks(MontageClaims.END_GRACE_TICKS - 1);

        claims.forget(REF);

        assertNull(reviewTicks(3 * MontageClaims.END_GRACE_TICKS), "ended by the client: nothing to hold to account");
        assertEquals(0, claims.cancelled());
    }

    /** A CANCEL for another montage — an exit arriving late — does not end the claim on this one. */
    @Test
    void aCancelNamingAnotherMontageLeavesTheClaimStanding() {
        plays.put(3, new MontageClaims.Play(REF, 0f, 1f));
        admit(start(REF, 0f, 1f, 3));
        plays.remove(3);

        claims.forget("montage/dodge.es_montage.nbt");

        assertNotNull(reviewTicks(MontageClaims.END_GRACE_TICKS + 1), "still held to its play");
        assertEquals(1, claims.cancelled());
    }

    /** A travel that ran out on its own, or was ended some other way, is let go — not taken back. */
    @Test
    void aTravelThatEndedByItselfIsLetGo() {
        plays.put(3, new MontageClaims.Play(REF, 0f, 1f));
        admit(start(REF, 0f, 1f, 3));
        plays.remove(3);
        running = false;

        assertNull(reviewTicks(1));
        running = true;
        assertNull(reviewTicks(3 * MontageClaims.END_GRACE_TICKS), "let go for good, not merely skipped");
        assertEquals(0, claims.cancelled());
    }
}
