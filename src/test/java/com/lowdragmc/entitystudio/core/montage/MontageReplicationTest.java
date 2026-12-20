package com.lowdragmc.entitystudio.core.montage;

import static com.lowdragmc.entitystudio.core.montage.MontagePlayerTest.Library;
import static com.lowdragmc.entitystudio.core.montage.MontagePlayerTest.Recorder;
import static com.lowdragmc.entitystudio.core.montage.MontagePlayerTest.clip;
import static com.lowdragmc.entitystudio.core.montage.MontagePlayerTest.player;
import static com.lowdragmc.entitystudio.core.montage.MontagePlayerTest.simple;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.ability.PredictionKeyDelegates;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.notify.TestNotifies;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

/**
 * An authority's montages arriving at another copy (doc 24 §4.5): the records round-trip, and
 * {@link MontageReplication#apply} does what {@code OnRep_ReplicatedAnimMontage} does.
 */
class MontageReplicationTest {

    private static final float EPS = 1e-4f;
    private static final String REF = "lib:swing";

    private final Clip clip = clip("swing", 1f);
    /** The notify is on the montage's own track, so it queues without a slot node to be relevant. */
    private final Montage montage = simple(
            clip,
            List.of(new MontageSection("A", 0f, "B"), new MontageSection("B", 0.5f)),
            TestNotifies.point(0.3f, "Hit"));

    private final Library library = new Library().with(clip);
    private final Recorder authorityEvents = new Recorder();
    private final Recorder copyEvents = new Recorder();
    private final MontagePlayer authority = player(library, authorityEvents);
    private final MontagePlayer copy = player(library, copyEvents);
    private final Map<Integer, Integer> mapping = new HashMap<>();
    private final List<String> missing = new ArrayList<>();

    /** What the authority would send, decoded — through the wire form, never handed over directly. */
    private List<MontageReplication.Record> records() {
        ESStateBytes bytes = new ESStateBytes(64);
        MontageReplication.write(authority, bytes);
        return MontageReplication.read(ESStateBytes.reading(bytes.toByteArray()));
    }

    /** A copy being told about somebody else's play — a watcher, or a server. */
    private void replicate() {
        replicate(false);
    }

    /**
     * @param predictedHere true for the copy that holds the controls, whose own prediction keys the
     *                      authority is echoing back — see {@link MontageReplication#apply}
     */
    private void replicate(boolean predictedHere) {
        MontageReplication.apply(
                records(), copy, ref -> REF.equals(ref) ? montage : null, mapping, missing::add, predictedHere);
    }

    @Test
    void theRecordsRoundTripEverythingACopyNeeds() {
        int id = authority.play(montage, REF, 1.5f, 0.2f, true, 7);
        authority.setNextSection("B", "A", montage);
        List<MontageReplication.Record> records = records();
        assertEquals(1, records.size());
        MontageReplication.Record record = records.get(0);
        assertEquals(REF, record.ref());
        assertEquals(id, record.instanceId());
        assertEquals(7, record.predictionKey());
        assertEquals(0.2f, record.position(), EPS);
        assertEquals(1.5f, record.playRate(), EPS);
        assertFalse(record.stopped());
        assertEquals(0, record.section());
        assertEquals(2, record.next().length);
        assertEquals(1, record.next()[0], "A leads to B");
        assertEquals(0, record.next()[1], "B leads to A: the link the authority added after the asset");
    }

    @Test
    void anInstancePlayedByObjectCannotBeNamedAndIsNotReplicated() {
        authority.play(montage);
        assertTrue(records().isEmpty());
    }

    @Test
    void anUnknownInstancePlaysAtTheAuthoritysPositionWithItsLinks() {
        authority.play(montage, REF, 1f, 0f, true);
        authority.setNextSection("B", "A", montage);
        authority.advance(0.3f);
        replicate();
        assertEquals(1, copy.instances().size());
        MontageInstance local = copy.instances().get(0);
        assertEquals(0.3f, local.position(), 1e-3f);
        assertEquals(0, local.nextSectionIndex(1), "the authority's extra link came with it");
        assertEquals(List.of("started:swing_m"), copyEvents.events.subList(0, 1));
        assertTrue(missing.isEmpty());
    }

    @Test
    void aPredictedPlayIsConfirmedByItsKeyRatherThanPlayedAgain() {
        int key = MontagePlayer.nextPredictionKey();
        int predicted = copy.play(montage, REF, 1f, 0f, true, key);
        authority.play(montage, REF, 1f, 0f, true, key);
        authority.advance(0.05f);
        copy.advance(0.05f);
        replicate();
        assertEquals(1, copy.instances().size(), "confirmed, not duplicated");
        assertEquals(predicted, copy.instances().get(0).instanceId());
        assertEquals(1, mapping.size());
    }

    /**
     * A record about a play this copy already finished is old news, not a new montage.
     *
     * <p>The copy that holds the controls plays under a prediction key and the authority echoes that key back. In a
     * chain whose stages cut each other the predicted instance is routinely gone before its record arrives — and
     * treating that record as an unknown montage plays the whole thing again.
     *
     * <p>Which is worse than a duplicated animation. The second play carries no prediction key, so the travel it
     * installs is queued from the montage rather than from the owner's request stream and the server never hears about
     * it: first that desynchronised the body, and once that was refused, an attack played with no root motion at all.
     */
    @Test
    void aRecordForAPlayThisCopyAlreadyFinishedIsNotPlayedAgain() {
        int key = MontagePlayer.nextPredictionKey();
        copy.play(montage, REF, 1f, 0f, true, key);
        authority.play(montage, REF, 1f, 0f, true, key);
        // the chain moved on here: the predicted instance is gone while the record still names it
        copy.stop(0f, montage);
        for (int step = 0; step < 4 && !copy.instances().isEmpty(); step++) {
            copy.advance(0.05f);
        }
        assertTrue(copy.instances().isEmpty(), "the prediction has gone");

        replicate(true);
        assertTrue(
                copy.instances().isEmpty(),
                "the authority's record replayed a montage this copy had already finished: " + copy.instances());

        // the control, in the same fixture: a copy that did NOT predict it — a watcher — is being told about somebody
        // else's montage and must play it
        mapping.clear();
        replicate(false);
        assertEquals(1, copy.instances().size(), "a watcher still gets told about it");
    }

    @Test
    void aPredictedPlayTheAuthorityHasNotConfirmedIsLeftAlone() {
        int predicted = copy.play(montage, REF, 1f, 0f, true, MontagePlayer.nextPredictionKey());
        // the authority lists a DIFFERENT montage of its own, so apply() really runs. With an empty record list the
        // whole body of apply() is unreachable and an empty method would pass this test
        Clip other = clip("other", 1f);
        library.with(other);
        // a different group: in the same group the authority's play legitimately stops the prediction, and this test
        // would be measuring that rule instead of the one it names
        Montage otherMontage = MontagePlayerTest.montage(
                "other_m",
                "Upper",
                List.of(MontagePlayerTest.slot("UpperBody", other)),
                Montage.defaultSections(),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""),
                -1f,
                true);
        authority.play(otherMontage, "lib:other", 1f, 0f, true);
        MontageReplication.apply(
                records(),
                copy,
                ref -> "lib:other".equals(ref) ? otherMontage : REF.equals(ref) ? montage : null,
                mapping,
                missing::add,
                false);
        assertEquals(2, copy.instances().size(), "the authority's arrived beside the prediction");
        MontageInstance mine = copy.instance(predicted);
        assertNotNull(mine);
        assertTrue(mine.isPlaying(), "and the unconfirmed prediction was left running");
        assertFalse(mine.isStopped());
    }

    /**
     * A combo: the owning client jumps to the next stage the frame it is pressed and sends the
     * request. Records the authority wrote before it served the request still name the stage the
     * jump left — and this montage's sections are not linked, so the guard for a copy that
     * followed an authored link does not apply. Without the prediction mark, the copy was pulled
     * back to the start of the stage it had just left, and jumped forward again a record later.
     */
    @Test
    void aSectionThisCopyJumpedToAheadOfTheAuthorityIsNotPulledBackByAnOlderRecord() {
        Montage unlinked = simple(
                clip,
                List.of(new MontageSection("A", 0f), new MontageSection("B", 0.5f)),
                TestNotifies.point(0.3f, "Hit"));
        Function<String, Montage> resolve = ref -> REF.equals(ref) ? unlinked : null;
        int key = MontagePlayer.nextPredictionKey();
        int predicted = copy.play(unlinked, REF, 1f, 0f, true, key);
        authority.play(unlinked, REF, 1f, 0f, true, key);
        MontageReplication.apply(records(), copy, resolve, mapping, missing::add, false);
        MontageInstance mine = copy.instance(predicted);
        assertNotNull(mine);
        assertEquals("A", mine.currentSection(), "confirmed, in the first stage on both");

        // the press: this copy continues ahead of the authority
        assertTrue(copy.jumpToSection("B", unlinked, true));
        assertTrue(mine.isSectionPredicted());
        assertEquals("B", mine.currentSection());
        // a record written before the request was served
        authority.advance(0.1f);
        MontageReplication.apply(records(), copy, resolve, mapping, missing::add, false);
        assertEquals("B", mine.currentSection(), "not dragged back to the stage the jump left");
        // exactly where the jump left it, not merely ">= 0.5": the jump set the position to B's start and `apply` skips
        // a copy whose section is still predicted, so any other number is the older record having moved it — the whole
        // bug. A one-sided bound is equally happy with a copy flung to the end of the montage
        assertEquals(0.5f, mine.position(), EPS, "nor rewound, nor dragged anywhere else");
        assertTrue(mine.isSectionPredicted(), "and still waiting for the authority to get there");

        // the authority serves the request; its next record names B and the copy is under its rule again
        assertTrue(authority.jumpToSection("B", unlinked));
        authority.advance(0.1f);
        MontageReplication.apply(records(), copy, resolve, mapping, missing::add, false);
        assertFalse(mine.isSectionPredicted(), "confirmed");
        assertEquals("B", mine.currentSection());
        // and the authority ending it does not stop the copy that predicted it, mid-jump or not:
        // what takes a prediction back is its rejection (theCopyThatPredictedAMontageIsNotStoppedBy…)
        assertTrue(copy.jumpToSection("A", unlinked, true));
        authority.stop(0f, null);
        MontageReplication.apply(records(), copy, resolve, mapping, missing::add, false);
        assertFalse(mine.isStopped(), "the authority's stop is not this copy's rejection");
    }

    @Test
    void driftWithinTheThresholdIsToleratedAndBeyondItIsCorrectedThroughTheNotifies() {
        authority.play(montage, REF, 1f, 0f, true);
        replicate();
        // the copy runs its own clock, which is what makes it drift at all — and what gives its
        // instance a weight, without which nothing it crosses would be queued anyway
        copy.advance(0.05f);
        authority.advance(0.08f);
        replicate();
        assertEquals(
                0.05f,
                copy.instances().get(0).position(),
                EPS,
                "0.03 s apart is inside MONTAGE_REP_POS_ERR_THRESH: left where it is");

        // 0.35 s: still inside section A, so this is the drift branch rather than a section jump,
        // and it is past the notify at 0.3, which this copy never crossed
        authority.advance(0.27f);
        replicate();
        MontageInstance local = copy.instances().get(0);
        assertEquals(0.35f, local.position(), 1e-3f);
        assertEquals(1, copy.notifyQueue().size(), "the correction crossed the notify on the way");
        assertEquals("Hit", copy.notifyQueue().refs().get(0).event().label());
    }

    /**
     * The copy that predicted a montage keeps its own playhead.
     *
     * <p>Drift correction is for a watcher: it has no clock of its own worth trusting, so the authority's is the only
     * truth it has. The copy that predicted the montage is the opposite case — it is deliberately ahead, by exactly the
     * round trip its prediction exists to hide, and a record is written one round trip ago. Correcting it against that
     * record drags the animation backwards on the one copy a player is looking at, and does it again every time the
     * gap reopens, which it does immediately because the gap is the prediction.
     *
     * <p>{@link MontageReplication#POSITION_ERROR} is 0.1 s and a round trip is about two ticks — 0.1 s. So this fires
     * intermittently rather than never or always: a jump or a drift, sometimes, with no pattern a player could name.
     *
     * <p>Unreal draws the same line: {@code OnRep_ReplicatedAnimMontage} applies the record, position correction
     * included, only where the montage is not locally controlled — the spectator path. What an owner gets instead is
     * rejection: the authority refusing the ability stops the predicted montage through the prediction key, not the
     * record.
     */
    @Test
    void theCopyThatPredictedAMontageIsNotDraggedBackToTheAuthoritysPlayhead() {
        int key = MontagePlayer.nextPredictionKey();
        int predicted = copy.play(montage, REF, 1f, 0f, true, key);
        authority.play(montage, REF, 1f, 0f, true, key);
        replicate();
        MontageInstance mine = copy.instance(predicted);
        assertNotNull(mine);

        // the prediction does what a prediction does: this copy runs a round trip ahead
        copy.advance(0.25f);
        authority.advance(0.1f);
        replicate();
        assertEquals(0.25f, mine.position(), EPS, "the copy that predicted it stays where its own clock put it");

        // nor stopped by it — see theCopyThatPredictedAMontageIsNotStoppedByTheAuthoritysRecord
        authority.stop(0f, null);
        replicate();
        assertFalse(mine.isStopped(), "the authority's stop is not this copy's rejection");
    }

    @Test
    void aDifferentSectionJumpsToThatSectionsStartRatherThanToTheAuthoritysPosition() {
        authority.play(montage, REF, 1f, 0f, true);
        replicate();
        authority.jumpToSection("B", montage);
        // the authority runs on past the section's start before the record is written. Without this the two branches
        // are indistinguishable: both would land on 0.5, and deleting the section branch would leave the test green
        authority.advance(0.1f);
        replicate();
        assertEquals(0.5f, copy.instances().get(0).position(), EPS, "the section's start, not the authority's 0.6");
        assertEquals("B", copy.instances().get(0).currentSection());
    }

    @Test
    void aCopyThatHasAlreadyMovedOnToTheNextSectionIsLeftWhereItIs() {
        // the record is a round trip old. Near a boundary it names the section the playhead has just left, and
        // rewinding to that section's start replays the whole of it — a stutter at every boundary, on a copy that was
        // exactly right. Unreal guards the same way
        authority.play(montage, REF, 1f, 0f, true);
        replicate();
        copy.advance(0.52f); // this copy has crossed into B
        assertEquals("B", copy.instances().get(0).currentSection());
        authority.advance(0.48f); // the authority is still in A, at 0.48
        replicate();
        MontageInstance local = copy.instances().get(0);
        assertEquals("B", local.currentSection(), "not dragged back into A");
        assertEquals(0.52f, local.position(), EPS, "and not moved at all");
    }

    @Test
    void aCorrectionBackwardsMovesThePlayheadWithoutFiringWhatItPassesAgain() {
        // notifies fire on a backwards step, so walking the events on a backwards correction would fire everything in
        // the overlap a second time — a damage window that opens twice
        authority.play(montage, REF, 1f, 0f, true);
        replicate();
        // both stay inside section A: a copy that has crossed into the next section is left alone
        // entirely (see the test above), so that would not exercise this branch at all
        copy.advance(0.45f); // this copy is ahead, past the notify at 0.3
        assertEquals(1, copy.notifyQueue().size());
        copy.notifyQueue().reset();
        authority.advance(0.1f); // the authority is at 0.1, behind by 0.35
        replicate();
        assertEquals(0.1f, copy.instances().get(0).position(), EPS, "pulled back to the authority");
        assertTrue(copy.notifyQueue().isEmpty(), "and nothing fired on the way back");
    }

    /**
     * The rate branch of {@code apply} — {@code if (record.playRate() != local.playRate())} — is reached by nothing
     * else here: every other test plays at 1 on both sides, where the comparison is false and deleting the branch
     * changes nothing. The rate is the one thing a copy cannot infer from the position it is corrected to, because it
     * decides where the copy goes between two records.
     */
    @Test
    void theAuthoritysPlayRateReachesTheCopyOnTheFirstRecordAndOnAChange() {
        authority.play(montage, REF, 2f, 0f, true);
        replicate();
        MontageInstance local = copy.instances().get(0);
        assertEquals(2f, local.playRate(), EPS, "a play this copy has never seen starts at the authority's rate");
        copy.advance(0.1f);
        assertEquals(0.2f, local.position(), 1e-3f, "and runs at it");

        // and now on an instance the copy already has — the branch itself
        authority.advance(0.1f);
        authority.setPlayRate(0.5f, montage);
        replicate();
        assertEquals(0.5f, local.playRate(), EPS);
        float before = local.position();
        copy.advance(0.1f);
        assertEquals(before + 0.05f, local.position(), 1e-3f, "at the new rate, not the old one");
    }

    @Test
    void aStoppedRecordDoesNotBlendTheMontageBackInOnItsWayToStoppingIt() {
        // writing a section link calls onPositionChanged, which blends a stopping montage back IN. Applying the links
        // before the stopped branch made a fading montage bump back to full weight and then restart its blend out
        int id = authority.play(montage, REF, 1f, 0f, true);
        replicate();
        authority.advance(0.1f);
        authority.setNextSection("B", "A", montage); // a link this copy does not have yet
        authority.stopInstance(id, 0.3f);
        replicate();
        MontageInstance local = copy.instances().get(0);
        assertTrue(local.isStopped());
        assertEquals(0.3f, local.blend().blendTime(), EPS);
        assertEquals(
                0f,
                local.blend().desiredValue(),
                EPS,
                "blending out, not back in: the weight it is heading for is zero");
    }

    @Test
    void thePositionOnTheWireKeepsAThousandthOfASecond() {
        // every other test here uses hundredths, which a coarser unit would round to just as well. POSITION_ERROR is
        // 0.1 s, so a copy can legitimately sit 0.099 s away — a wire that rounded to hundredths would move the
        // difference around by up to half a hundredth
        authority.play(montage, REF, 1f, 0.1234f, true);
        MontageReplication.Record record = records().get(0);
        assertEquals(0.123f, record.position(), 1e-6f);
    }

    /**
     * The authority's stop is not a stop for the copy that predicted the montage — Unreal applies none of the record
     * on the owner. The authority is often ahead in position, so its blend-out at the end, or the next stage of a chain
     * cutting in, arrives while this copy is still playing its own. Taken as a stop, it cut the copy as interrupted and
     * the ability playing it ended early: a parry whose block waited on the key came up half-way through.
     */
    @Test
    void theCopyThatPredictedAMontageIsNotStoppedByTheAuthoritysRecord() {
        int key = MontagePlayer.nextPredictionKey();
        int predicted = copy.play(montage, REF, 1f, 0f, true, key);
        authority.play(montage, REF, 1f, 0f, true, key);
        replicate(true);
        MontageInstance mine = copy.instance(predicted);
        assertNotNull(mine);

        // the authority into its own blend out (the last quarter second), this copy not yet
        authority.advance(0.85f);
        copy.advance(0.7f);
        assertTrue(authority.instances().get(0).isStopped(), "the authority is blending out at its end");
        replicate(true);
        assertFalse(mine.isStopped(), "this copy plays its own tail out");
        // and once the authority has let go of it altogether
        authority.advance(0.5f);
        assertTrue(authority.instances().isEmpty());
        replicate(true);
        assertFalse(mine.isStopped(), "an instance the authority stopped listing is not cut either");

        // it ends on its own, and not as interrupted
        copy.advance(0.3f);
        assertTrue(mine.isStopped());
        assertFalse(mine.isInterrupted());
        assertTrue(copyEvents.events.contains("blendOut:swing_m:false"), copyEvents.events.toString());

        // nor the authority cutting it — the next stage of a chain did that there, and does it here
        int again = MontagePlayer.nextPredictionKey();
        int second = copy.play(montage, REF, 1f, 0f, true, again);
        authority.play(montage, REF, 1f, 0f, true, again);
        replicate(true);
        authority.stop(0.2f, montage);
        replicate(true);
        MontageInstance cut = copy.instance(second);
        assertNotNull(cut);
        assertFalse(cut.isStopped(), "the authority's cut is its own, not a rejection");

        // the control: a copy that did not predict it — a watcher — is stopped by the same record
        mapping.clear();
        MontageInstance watched = copy.instance(copy.play(montage, REF, 1f, 0f, true));
        assertNotNull(watched);
        int authorityId = authority.play(montage, REF, 1f, 0f, true);
        mapping.put(authorityId, watched.instanceId());
        authority.stopInstance(authorityId, 0.2f);
        replicate(false);
        assertTrue(watched.isStopped(), "a watcher follows the authority's stop");
    }

    /**
     * A play the authority started that this copy — the one holding the controls — stopped ahead of it (a walk ended
     * it, and the authority was told) is kept from the records the authority wrote before it heard: once gone it is not
     * played again. The authority's own stop lets it go.
     */
    @Test
    void aPlayStoppedHereAheadOfTheAuthorityIsNotPlayedAgainByItsOlderRecords() {
        int id = authority.play(montage, REF, 1f, 0f, true);
        replicate(true);
        assertEquals(1, copy.instances().size(), "set up: the authority's play reached this copy");
        copy.stop(0f, montage);
        for (int step = 0; step < 4 && !copy.instances().isEmpty(); step++) {
            copy.advance(0.05f);
        }
        assertTrue(copy.instances().isEmpty(), "set up: stopped here, and gone");

        MontageReplication.StoppedAhead ahead = new MontageReplication.StoppedAhead();
        ahead.add(id, 0, REF);
        authority.advance(0.05f);
        replicateHolding(ahead);
        assertTrue(copy.instances().isEmpty(), "the authority's older record played it again: " + copy.instances());
        assertFalse(ahead.isEmpty(), "and it is still held: the authority has not stopped it yet");

        // the control: without the hold, the same record plays it again
        replicateHolding(null);
        assertEquals(1, copy.instances().size(), "control: without the hold the older record plays it again");

        authority.stopInstance(id, 0f);
        replicateHolding(ahead);
        assertTrue(ahead.isEmpty(), "let go once the authority stopped it too");
    }

    /** One that is still fading out here is not blended back in by an older record's links either. */
    @Test
    void aPlayFadingHereAheadOfTheAuthorityIsNotBlendedBackIn() {
        int id = authority.play(montage, REF, 1f, 0f, true);
        replicate(true);
        MontageInstance local = copy.instances().get(0);
        copy.stopInstance(local.instanceId(), 0.3f);
        MontageReplication.StoppedAhead ahead = new MontageReplication.StoppedAhead();
        ahead.add(id, 0, REF);

        authority.advance(0.1f);
        authority.setNextSection("B", "A", montage); // a link this copy does not have yet
        replicateHolding(ahead);
        assertEquals(0f, local.blend().desiredValue(), EPS, "still fading out");
        assertEquals(-1, local.nextSectionIndex(1), "and the older record's link was not taken");

        // the control: without the hold, the record's link blends it back in
        replicateHolding(null);
        assertEquals(1f, local.blend().desiredValue(), EPS, "control: without the hold it is blended back in");
    }

    private static final String BLOW_REF = "lib:blow";

    /** A second montage in the same group, for two plays of one run. */
    private Montage blow() {
        Clip blowClip = clip("blow", 1f);
        library.with(blowClip);
        return simple(blowClip, Montage.defaultSections());
    }

    private void replicateWith(Montage blow, MontageReplication.StoppedAhead ahead) {
        MontageReplication.apply(
                records(),
                copy,
                ref -> REF.equals(ref) ? montage : BLOW_REF.equals(ref) ? blow : null,
                mapping,
                missing::add,
                true,
                ahead);
    }

    /**
     * Two plays of one ability run under one key — a charge, then the blow its release plays after a delay, both filed
     * under the run's activation key. The authority's record of the blow, arriving while this copy still plays the
     * charge (the authority a tick ahead), is not the charge's: it does not rewrite the charge's links — which ended the
     * charge where its first section did, cut to nothing — nor play the blow here; the blow this copy then plays is the
     * one it confirms.
     */
    @Test
    void twoPlaysOfOneRunUnderOneKeyAreEachConfirmedByTheirOwnRecord() {
        Montage blow = blow();
        int key = MontagePlayer.nextPredictionKey();
        int charge = copy.play(montage, REF, 1f, 0f, true, key);
        authority.play(montage, REF, 1f, 0f, true, key);
        copy.advance(0.2f);
        authority.advance(0.2f);
        authority.play(blow, BLOW_REF, 1f, 0f, true, key);

        replicateWith(blow, null);
        MontageInstance mine = copy.instance(charge);
        assertNotNull(mine);
        assertTrue(mine.isActive(), "the charge still plays here");
        assertEquals(1, mine.nextSectionIndex(0), "and still leads on to its second section");
        assertEquals(
                1, copy.instances().size(), "the blow is this copy's to play, not the record's: " + copy.instances());

        int blowHere = copy.play(blow, BLOW_REF, 1f, 0f, true, key);
        replicateWith(blow, null);
        assertTrue(mapping.containsValue(blowHere), "the authority's blow confirms this copy's");
        assertEquals(
                1,
                copy.instances().stream()
                        .filter(i -> BLOW_REF.equals(i.assetRef()))
                        .count(),
                "and is not played a second time");
    }

    /** A play held off by its key after it was stopped here holds off only its own montage's records. */
    @Test
    void aPlayStoppedAheadByItsKeyDoesNotHoldOffAnotherMontageUnderThatKey() {
        Montage blow = blow();
        int key = MontagePlayer.nextPredictionKey();
        int blowHere = copy.play(blow, BLOW_REF, 1f, 0f, true, key);
        MontageReplication.StoppedAhead ahead = new MontageReplication.StoppedAhead();
        ahead.add(0, key, REF); // the charge, stopped here before the authority's id for it was known
        authority.play(blow, BLOW_REF, 1f, 0f, true, key);

        replicateWith(blow, ahead);
        assertTrue(mapping.containsValue(blowHere), "the blow's record was held off as the charge's");
        assertFalse(ahead.isEmpty(), "and the charge is still held");
    }

    /**
     * One run playing the same montage twice under its key: the first play's record, still listed after that play has
     * ended here, does not take the second for its own — which left the second play's record nothing to confirm.
     */
    @Test
    void aRecordWhosePlayEndedHereDoesNotTakeTheNextPlayOfItsMontage() {
        int key = MontagePlayer.nextPredictionKey();
        int first = copy.play(montage, REF, 1f, 0f, true, key);
        int firstThere = authority.play(montage, REF, 1f, 0f, true, key);
        replicate(true);
        assertEquals(first, mapping.get(firstThere));

        int second = copy.play(montage, REF, 1f, 0f, true, key);
        for (int step = 0; step < 4 && copy.instance(first) != null; step++) {
            copy.advance(0.05f);
        }
        assertNull(copy.instance(first), "the first play has ended here");
        replicate(true); // the authority still lists its first play
        assertFalse(mapping.containsValue(second), "the first play's record took the second: " + mapping);

        int secondThere = authority.play(montage, REF, 1f, 0f, true, key);
        replicate(true);
        assertEquals(second, mapping.get(secondThere), "the second play's record confirms the second play");
        assertEquals(1, copy.instances().size(), "and nothing is played again: " + copy.instances());
    }

    /**
     * A stopped record of a play never matched here — over before any of its records came — confirms nothing: taken for
     * the next play of its montage under the key, it left that play's own record nothing to confirm.
     */
    @Test
    void aStoppedRecordDoesNotTakeAPlayForItsOwn() {
        int key = MontagePlayer.nextPredictionKey();
        int firstThere = authority.play(montage, REF, 1f, 0f, true, key);
        authority.stopInstance(firstThere, 0.4f);
        int second = copy.play(montage, REF, 1f, 0f, true, key);
        replicate(true);
        assertFalse(mapping.containsValue(second), "the stopped record took the play: " + mapping);

        int secondThere = authority.play(montage, REF, 1f, 0f, true, key);
        replicate(true);
        assertEquals(second, mapping.get(secondThere));
    }

    private void replicateHolding(MontageReplication.StoppedAhead ahead) {
        MontageReplication.apply(
                records(), copy, ref -> REF.equals(ref) ? montage : null, mapping, missing::add, true, ahead);
    }

    @Test
    void aStoppedRecordStopsOverTheAuthoritysBlendAndAnUnlistedInstanceOverItsOwn() {
        int first = authority.play(montage, REF, 1f, 0f, true);
        replicate();
        authority.stopInstance(first, 0.4f);
        replicate();
        MontageInstance local = copy.instances().get(0);
        assertTrue(local.isStopped());
        assertEquals(0.4f, local.blend().blendTime(), EPS);

        // and one the authority has stopped listing entirely — a stop that finished between records
        authority.advance(1f);
        assertTrue(authority.instances().isEmpty());
        int second = copy.play(montage, REF, 1f, 0f, true);
        mapping.put(99, second); // as if an earlier record had played it here
        replicate();
        MontageInstance unlisted = copy.instance(second);
        assertNotNull(unlisted);
        assertTrue(unlisted.isStopped());
        assertEquals(montage.blendOut().time(), unlisted.blend().blendTime(), EPS);
        assertTrue(mapping.isEmpty());
    }

    @Test
    void aRecordNamingAMontageThisSideLacksIsReportedAndSkipped() {
        authority.play(montage, "lib:elsewhere", 1f, 0f, true);
        replicate();
        assertTrue(copy.instances().isEmpty());
        assertEquals(List.of("lib:elsewhere"), missing);
    }

    /**
     * A count is a varInt, and a varInt carries no sign: five bytes with the high bit set decode to a negative number,
     * which {@code Math.min(count, remaining)} passes straight through. {@code new ArrayList<>(-1)} and
     * {@code new int[-1]} then throw out of the client's packet handling — a frame from anywhere (a truncated one, a
     * mismatched build) killing the connection rather than being ignored.
     */
    @Test
    void aFrameWhoseCountsDecodeNegativeIsReadAsEmptyRatherThanThrowing() {
        ESStateBytes broken = new ESStateBytes(16);
        broken.varInt(-1);
        assertTrue(
                MontageReplication.read(ESStateBytes.reading(broken.toByteArray()))
                        .isEmpty(),
                "a negative record count reads as no records");

        // and the same for the per-record section count, which sizes an int[]
        ESStateBytes frame = new ESStateBytes(64);
        frame.varInt(1); // one record
        frame.utf(REF);
        frame.varInt(3); // instance id
        frame.varInt(0); // prediction key
        frame.varInt(120); // position, in thousandths
        frame.f32(1f); // play rate
        frame.bool(false); // stopped
        frame.f32(0.25f); // blend time
        frame.varInt(1); // section + 1
        frame.varInt(-1); // section count
        List<MontageReplication.Record> records = MontageReplication.read(ESStateBytes.reading(frame.toByteArray()));
        assertEquals(1, records.size());
        assertEquals(REF, records.get(0).ref());
        assertEquals(0.12f, records.get(0).position(), EPS, "the fields before the broken count survived");
        assertEquals(0, records.get(0).next().length, "and the negative section count read as no links");
    }

    /**
     * A link the owner changed ahead of the authority it asked is not undone by a record written before the authority
     * was asked (doc 33 §35.31 F) — an ability's {@code Montage Set Next Section Name} on the copy that
     * predicts: the relink goes up under a key of its own, and until the authority is heard to have answered it, an
     * older record still carrying the authored link is not a correction. Once the key is settled the records rule again,
     * a relink the authority makes on its own included.
     */
    @Test
    void aLinkChangedAheadOfTheAuthorityIsHeldUntilItsKeyIsSettled() {
        Montage three = simple(
                clip,
                List.of(new MontageSection("A", 0f, "B"), new MontageSection("B", 0.4f), new MontageSection("C", 0.7f)),
                TestNotifies.point(0.3f, "Hit"));
        Function<String, Montage> resolve = ref -> REF.equals(ref) ? three : null;
        int key = MontagePlayer.nextPredictionKey();
        int predicted = copy.play(three, REF, 1f, 0f, true, key);
        authority.play(three, REF, 1f, 0f, true, key);
        MontageReplication.apply(records(), copy, resolve, mapping, missing::add, true);
        MontageInstance mine = copy.instance(predicted);
        assertNotNull(mine);

        // the control: a relink made with nothing to hold it is undone by the very next record
        assertTrue(copy.setNextSection("A", "C", three));
        assertFalse(mine.isLinkHeld(0));
        MontageReplication.apply(records(), copy, resolve, mapping, missing::add, true);
        assertEquals(1, mine.nextSectionIndex(0), "an unheld relink is the authority's again");

        // the press: relinked here under a key of its own, the authority not yet asked
        int edit = MontagePlayer.nextPredictionKey();
        assertTrue(copy.setNextSection("A", "C", three, edit));
        assertTrue(mine.isLinkHeld(0));
        assertFalse(mine.isLinkHeld(1), "only the section relinked");
        MontageReplication.apply(records(), copy, resolve, mapping, missing::add, true);
        assertEquals(2, mine.nextSectionIndex(0), "⭐ the older record does not undo it");

        // the authority serves it, and acknowledges the key
        assertTrue(authority.setNextSection("A", "C", three));
        PredictionKeyDelegates.catchUpTo(edit);
        assertFalse(mine.isLinkHeld(0), "settled");
        MontageReplication.apply(records(), copy, resolve, mapping, missing::add, true);
        assertEquals(2, mine.nextSectionIndex(0));

        // and from here the authority's word is the link again: a relink it makes on its own arrives
        assertTrue(authority.setNextSection("A", "B", three));
        MontageReplication.apply(records(), copy, resolve, mapping, missing::add, true);
        assertEquals(1, mine.nextSectionIndex(0), "the records rule once the key is settled");
    }

    /**
     * A copy that followed its own held link out of a section is not pulled back into it — the relink made late in the
     * section: this copy crosses the boundary through its new link before the authority has served the request, and a
     * record written before then still names the section it left, with the link it replaced. Taken at its word, the
     * copy replayed the whole of that section (and its travel was re-anchored there, which the server never bore out).
     */
    @Test
    void aCopyThatFollowedItsOwnHeldLinkIsNotPulledBack() {
        Montage three = simple(
                clip,
                List.of(new MontageSection("A", 0f), new MontageSection("B", 0.4f), new MontageSection("C", 0.7f)),
                TestNotifies.point(0.3f, "Hit"));
        Function<String, Montage> resolve = ref -> REF.equals(ref) ? three : null;
        int key = MontagePlayer.nextPredictionKey();
        int predicted = copy.play(three, REF, 1f, 0f, true, key);
        authority.play(three, REF, 1f, 0f, true, key);
        MontageReplication.apply(records(), copy, resolve, mapping, missing::add, true);
        MontageInstance mine = copy.instance(predicted);
        assertNotNull(mine);

        // relinked to C here — before A's unlinked end set its blend-out going — and this copy runs on through its own
        // link before the authority has served the request
        copy.advance(0.1f);
        int edit = MontagePlayer.nextPredictionKey();
        assertTrue(copy.setNextSection("A", "C", three, edit));
        copy.advance(0.35f);
        assertEquals("C", mine.currentSection(), "followed its own link");
        float there = mine.position();

        // a record from before the request was served: A, A unlinked there, and not yet blending out
        authority.advance(0.1f);
        MontageReplication.apply(records(), copy, resolve, mapping, missing::add, true);
        assertEquals("C", mine.currentSection(), "⭐⭐ not pulled back into the section it left");
        assertEquals(there, mine.position(), EPS, "nor moved at all");

        // the control: with the key settled, the same record is the authority's word again
        PredictionKeyDelegates.catchUpTo(edit);
        MontageReplication.apply(records(), copy, resolve, mapping, missing::add, true);
        assertEquals(
                "A", mine.currentSection(), "an unheld link that disagrees with the record is the authority's to undo");
    }

    /**
     * Only the copy's own held link says it moved on — a copy that holds A's relink to B but is somewhere else for
     * another reason (a jump of its own to C) is still put back by a record naming A.
     */
    @Test
    void aHeldLinkCoversOnlyTheSectionItLeadsTo() {
        Montage three = simple(
                clip,
                List.of(new MontageSection("A", 0f), new MontageSection("B", 0.4f), new MontageSection("C", 0.7f)),
                TestNotifies.point(0.3f, "Hit"));
        Function<String, Montage> resolve = ref -> REF.equals(ref) ? three : null;
        int key = MontagePlayer.nextPredictionKey();
        int predicted = copy.play(three, REF, 1f, 0f, true, key);
        authority.play(three, REF, 1f, 0f, true, key);
        MontageReplication.apply(records(), copy, resolve, mapping, missing::add, true);
        MontageInstance mine = copy.instance(predicted);
        assertNotNull(mine);
        copy.advance(0.05f);
        assertTrue(copy.setNextSection("A", "B", three, MontagePlayer.nextPredictionKey()));
        assertTrue(copy.jumpToSection("C", three));
        authority.advance(0.05f);
        MontageReplication.apply(records(), copy, resolve, mapping, missing::add, true);
        assertEquals("A", mine.currentSection(), "held A→B says nothing about being in C");
    }

    /**
     * Nor is it moved by an authority that went on through the link it replaced — the relink made just before
     * the section's end with the authority a little ahead: the authority crosses by the old link before the request
     * reaches it, and its record names where that link leads. This copy — still in its own section, or already where its
     * own link took it — was put into that section; and when the request then moved the authority back to where this copy
     * had been, pulled back out again to replay its own section.
     */
    @Test
    void aRecordFromAnAuthorityThatWentOnByTheReplacedLinkIsHeldOff() {
        // A leads to B, which is long and leads nowhere; C is short, at the end
        Montage linked = simple(
                clip,
                List.of(new MontageSection("A", 0f, "B"), new MontageSection("B", 0.4f), new MontageSection("C", 0.9f)),
                TestNotifies.point(0.3f, "Hit"));
        Function<String, Montage> resolve = ref -> REF.equals(ref) ? linked : null;
        int key = MontagePlayer.nextPredictionKey();
        int predicted = copy.play(linked, REF, 1f, 0f, true, key);
        authority.play(linked, REF, 1f, 0f, true, key);
        MontageReplication.apply(records(), copy, resolve, mapping, missing::add, true);
        MontageInstance mine = copy.instance(predicted);
        assertNotNull(mine);

        // still in the section it relinked
        copy.advance(0.3f);
        int edit = MontagePlayer.nextPredictionKey();
        assertTrue(copy.setNextSection("A", "C", linked, edit));
        authority.advance(0.5f);
        assertEquals("B", authority.instances().getLast().currentSection(), "the authority went on by the old link");
        MontageReplication.apply(records(), copy, resolve, mapping, missing::add, true);
        assertEquals("A", mine.currentSection(), "⭐ not put into the section the replaced link led to");
        PredictionKeyDelegates.catchUpTo(edit);
        MontageReplication.apply(records(), copy, resolve, mapping, missing::add, true);
        assertEquals(
                "B", mine.currentSection(), "the control: with the key settled, the same record is the authority's");

        // already through its own link
        int again = MontagePlayer.nextPredictionKey();
        int second = copy.play(linked, REF, 1f, 0f, true, again);
        authority.play(linked, REF, 1f, 0f, true, again);
        MontageReplication.apply(records(), copy, resolve, mapping, missing::add, true);
        MontageInstance next = copy.instance(second);
        assertNotNull(next);
        copy.advance(0.3f);
        assertTrue(copy.setNextSection("A", "C", linked, MontagePlayer.nextPredictionKey()));
        copy.advance(0.12f);
        assertEquals("C", next.currentSection(), "through its own link");
        authority.advance(0.5f);
        MontageReplication.apply(records(), copy, resolve, mapping, missing::add, true);
        assertEquals("C", next.currentSection(), "⭐ nor taken out of where its own link led");
    }

    /**
     * Two rate changes inside one round trip are not frozen a second time by the authority's echo of the first — a
     * hit-stop: slowed to 0.05, restored to 1, before any answer. Released by a record that agrees, the
     * restore would be "confirmed" by an older record that happens to say 1 too, and the authority's record of the 0.05
     * would then freeze this copy again. Held by the key of the last change, it is not.
     */
    /**
     * A link and a rate the copy steering the body changed with no key — a script's Montage Set Next Section and Set
     * Play Rate on the owner's client — are held as a predicted jump is: older records do not undo them, and a record
     * that agrees hands them back to the authority. They used to be undone by the next record.
     */
    @Test
    void aLinkAndARatePredictedWithNoKeyAreHeldUntilARecordAgrees() {
        Montage three = simple(
                clip,
                List.of(new MontageSection("A", 0f, "B"), new MontageSection("B", 0.4f), new MontageSection("C", 0.7f)),
                TestNotifies.point(0.3f, "Hit"));
        Function<String, Montage> resolve = ref -> REF.equals(ref) ? three : null;
        int key = MontagePlayer.nextPredictionKey();
        int predicted = copy.play(three, REF, 1f, 0f, true, key);
        authority.play(three, REF, 1f, 0f, true, key);
        MontageReplication.apply(records(), copy, resolve, mapping, missing::add, true);
        MontageInstance mine = copy.instance(predicted);
        assertNotNull(mine);

        assertTrue(copy.setNextSection("A", "C", three, REF, true));
        assertTrue(copy.setPlayRate(0.5f, three, REF, true));
        assertTrue(mine.isLinkHeld(0) && mine.isRateHeld());
        MontageReplication.apply(records(), copy, resolve, mapping, missing::add, true);
        assertEquals(2, mine.nextSectionIndex(0), "an older record does not undo the link");
        assertEquals(0.5f, mine.playRate(), EPS, "nor the rate");

        // the authority does the same (the script ran there too, or was asked): agreeing records let go of the holds
        assertTrue(authority.setNextSection("A", "C", three));
        assertTrue(authority.setPlayRate(0.5f, three));
        MontageReplication.apply(records(), copy, resolve, mapping, missing::add, true);
        assertFalse(mine.isLinkHeld(0));
        assertFalse(mine.isRateHeld());

        // and from then on the authority's word rules again
        assertTrue(authority.setNextSection("A", "B", three));
        assertTrue(authority.setPlayRate(1f, three));
        MontageReplication.apply(records(), copy, resolve, mapping, missing::add, true);
        assertEquals(1, mine.nextSectionIndex(0));
        assertEquals(1f, mine.playRate(), EPS);
    }

    @Test
    void aRateSlowedAndRestoredWithinOneRoundTripIsNotFrozenAgainByTheAuthoritysEcho() {
        int key = MontagePlayer.nextPredictionKey();
        int predicted = copy.play(montage, REF, 1f, 0f, true, key);
        authority.play(montage, REF, 1f, 0f, true, key);
        replicate(true);
        MontageInstance mine = copy.instance(predicted);
        assertNotNull(mine);

        int slow = MontagePlayer.nextPredictionKey();
        assertTrue(copy.setPlayRate(0.05f, montage, slow));
        int restore = MontagePlayer.nextPredictionKey();
        assertTrue(copy.setPlayRate(1f, montage, restore));
        assertTrue(mine.isRateHeld());
        // a record from before either was asked: it says 1, as this copy does
        replicate(true);
        assertEquals(1f, mine.playRate(), EPS);

        // the authority serves the slow-down and acknowledges it; the restore is still on its way
        assertTrue(authority.setPlayRate(0.05f, montage));
        PredictionKeyDelegates.catchUpTo(slow);
        assertTrue(mine.isRateHeld(), "held by the last change, not by the first");
        replicate(true);
        assertEquals(1f, mine.playRate(), EPS, "⭐⭐ not frozen again by the echo of the slow-down");

        // the restore served: the records rule again
        assertTrue(authority.setPlayRate(1f, montage));
        PredictionKeyDelegates.catchUpTo(restore);
        assertFalse(mine.isRateHeld());
        assertTrue(authority.setPlayRate(0.5f, montage));
        replicate(true);
        assertEquals(0.5f, mine.playRate(), EPS, "a rate the authority sets on its own arrives");
    }

    /**
     * A key given up on is a hold let go of. The stale sweep forgets a key without running anything
     * ({@code PredictionKeyDelegates.dropStale}, Unreal's default); a hold that waited for a callback would then wait for
     * ever and the copy would never take the authority's rate again.
     */
    @Test
    void aHoldWhoseKeyIsGivenUpOnIsLetGo() {
        int key = MontagePlayer.nextPredictionKey();
        int predicted = copy.play(montage, REF, 1f, 0f, true, key);
        authority.play(montage, REF, 1f, 0f, true, key);
        replicate(true);
        MontageInstance mine = copy.instance(predicted);
        assertNotNull(mine);
        int edit = MontagePlayer.nextPredictionKey();
        assertTrue(copy.setPlayRate(2f, montage, edit));
        replicate(true);
        assertEquals(2f, mine.playRate(), EPS, "held");

        // acknowledged far enough past it that the sweep gives it up
        PredictionKeyDelegates.dropStale(edit + 129, 128);
        assertFalse(PredictionKeyDelegates.isPending(edit));
        assertFalse(mine.isRateHeld(), "⚠️ let go with the key, no callback needed");
        replicate(true);
        assertEquals(1f, mine.playRate(), EPS, "the authority's rate again");
    }

    @Test
    void theVersionMovesWithEverythingARecordWouldSay() {
        int before = authority.version();
        int id = authority.play(montage, REF, 1f, 0f, true);
        assertTrue(authority.version() > before, "a play");
        before = authority.version();
        authority.advance(0.1f);
        assertEquals(before, authority.version(), "plain progress is not a change: the keyframe carries it");
        authority.setNextSection("B", "A", montage);
        assertTrue(authority.version() > before, "a link");
        before = authority.version();
        authority.advance(0.5f); // crosses into B
        assertTrue(authority.version() > before, "a section boundary");
        before = authority.version();
        authority.stopInstance(id, 0.1f);
        assertTrue(authority.version() > before, "a stop");
        before = authority.version();
        authority.advance(0.2f); // the blend finished and the instance is gone
        assertTrue(authority.version() > before, "an instance ending");
    }
}
