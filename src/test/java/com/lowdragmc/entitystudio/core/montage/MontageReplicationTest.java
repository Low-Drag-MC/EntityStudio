package com.lowdragmc.entitystudio.core.montage;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.notify.TestNotifies;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.lowdragmc.entitystudio.core.montage.MontagePlayerTest.Library;
import static com.lowdragmc.entitystudio.core.montage.MontagePlayerTest.Recorder;
import static com.lowdragmc.entitystudio.core.montage.MontagePlayerTest.clip;
import static com.lowdragmc.entitystudio.core.montage.MontagePlayerTest.player;
import static com.lowdragmc.entitystudio.core.montage.MontagePlayerTest.simple;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * An authority's montages arriving at another copy (doc 24 §4.5): the records round-trip, and
 * {@link MontageReplication#apply} does what {@code OnRep_ReplicatedAnimMontage} does
 * ({@code ASC_Abilities.cpp:3279-3502}).
 */
class MontageReplicationTest {

    private static final float EPS = 1e-4f;
    private static final String REF = "lib:swing";

    private final Clip clip = clip("swing", 1f);
    /** The notify is on the montage's own track, so it queues without a slot node to be relevant. */
    private final Montage montage = simple(clip, List.of(
            new MontageSection("A", 0f, "B"), new MontageSection("B", 0.5f)),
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
        MontageReplication.apply(records(), copy, ref -> REF.equals(ref) ? montage : null, mapping,
                missing::add, predictedHere);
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
     * ⭐⭐⭐ <b>A record about a play this copy already finished is old news, not a new montage.</b>
     *
     * <p>The copy that holds the controls plays under a prediction key and the authority echoes
     * that key back. In a chain whose stages cut each other the predicted instance is routinely
     * gone before its record arrives — and treating that record as an unknown montage plays the
     * whole thing again.
     *
     * <p>⚠️⚠️⚠️ Which is worse than a duplicated animation. The second play carries <b>no
     * prediction key</b>, so the travel it installs is queued from the montage rather than from the
     * owner's request stream and the server never hears about it: first that desynchronised the
     * body, and once that was refused, what a player saw instead was an attack playing with no root
     * motion at all. Reported as "withered 第三段 light 有时只有动画、原地不动".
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
        assertTrue(copy.instances().isEmpty(),
                "the authority's record replayed a montage this copy had already finished: "
                        + copy.instances());

        // ⚠️ The control, in the same fixture: a copy that did NOT predict it — a watcher — is
        // being told about somebody else's montage and must play it.
        mapping.clear();
        replicate(false);
        assertEquals(1, copy.instances().size(), "a watcher still gets told about it");
    }

    @Test
    void aPredictedPlayTheAuthorityHasNotConfirmedIsLeftAlone() {
        int predicted = copy.play(montage, REF, 1f, 0f, true, MontagePlayer.nextPredictionKey());
        // ⚠️ The authority lists a DIFFERENT montage of its own, so apply() really runs. With an
        // empty record list the whole body of apply() is unreachable and an empty method would
        // pass this test.
        Clip other = clip("other", 1f);
        library.with(other);
        // ⚠️ A different group. In the same group the authority's play legitimately stops the
        // prediction, and this test would be measuring that rule instead of the one it names.
        Montage otherMontage = MontagePlayerTest.montage("other_m", "Upper",
                List.of(MontagePlayerTest.slot("UpperBody", other)), Montage.defaultSections(),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""), -1f, true);
        authority.play(otherMontage, "lib:other", 1f, 0f, true);
        MontageReplication.apply(records(), copy,
                ref -> "lib:other".equals(ref) ? otherMontage : REF.equals(ref) ? montage : null,
                mapping, missing::add, false);
        assertEquals(2, copy.instances().size(), "the authority's arrived beside the prediction");
        MontageInstance mine = copy.instance(predicted);
        assertNotNull(mine);
        assertTrue(mine.isPlaying(), "and the unconfirmed prediction was left running");
        assertFalse(mine.isStopped());
    }

    /**
     * A combo: the owning client jumps to the next stage the frame it is pressed and sends the
     * request. Records the authority wrote before it served the request still name the stage the
     * jump left — and this montage's sections are <b>not</b> linked, so the guard for a copy that
     * followed an authored link does not apply. Without the prediction mark, the copy was pulled
     * back to the start of the stage it had just left, and jumped forward again a record later.
     */
    @Test
    void aSectionThisCopyJumpedToAheadOfTheAuthorityIsNotPulledBackByAnOlderRecord() {
        Montage unlinked = simple(clip, List.of(new MontageSection("A", 0f), new MontageSection("B", 0.5f)),
                TestNotifies.point(0.3f, "Hit"));
        java.util.function.Function<String, Montage> resolve = ref -> REF.equals(ref) ? unlinked : null;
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
        // ⚠️ Exactly where the jump left it, not merely ">= 0.5": the jump set the position to B's
        // start and `apply` skips a copy whose section is still predicted, so any other number is
        // the older record having moved it — which is the whole bug. A one-sided bound was equally
        // happy with a copy flung to the end of the montage.
        assertEquals(0.5f, mine.position(), EPS, "nor rewound, nor dragged anywhere else");
        assertTrue(mine.isSectionPredicted(), "and still waiting for the authority to get there");

        // the authority serves the request; its next record names B and the copy is under its rule again
        assertTrue(authority.jumpToSection("B", unlinked));
        authority.advance(0.1f);
        MontageReplication.apply(records(), copy, resolve, mapping, missing::add, false);
        assertFalse(mine.isSectionPredicted(), "confirmed");
        assertEquals("B", mine.currentSection());
        // ⚠️ and the authority ending it does not stop the copy that predicted it, mid-jump or not:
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
        assertEquals(0.05f, copy.instances().get(0).position(), EPS,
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
     * <b>The copy that predicted a montage keeps its own playhead.</b>
     *
     * <p>⚠️⚠️⚠️ Drift correction is for a <i>watcher</i>: it has no clock of its own worth trusting,
     * so the authority's is the only truth it has. The copy that <b>predicted</b> the montage is the
     * opposite case — it is deliberately ahead, by exactly the round trip its prediction exists to
     * hide, and a record is written one round trip ago. Correcting it against that record drags the
     * animation backwards on the one copy a player is looking at, and does it again every time the
     * gap reopens, which it does immediately because the gap <i>is</i> the prediction.
     *
     * <p>⚠️ {@link MontageReplication#POSITION_ERROR} is 0.1 s and a round trip is about two ticks —
     * 0.1 s. So this fires intermittently rather than never or always, which is exactly how it was
     * reported: 瞬移、漂移, sometimes, with no pattern a player could name.
     *
     * <p>Unreal draws the same line: the position correction lives in {@code
     * OnRep_ReplicatedAnimMontage}, which is the spectator path, and GAS does not even put the
     * position on the wire unless a game opts in ({@code bRepPosition} defaults false, and the
     * plugin itself never writes it). What an owner gets instead is rejection — the authority
     * refusing the ability stops the predicted montage through the prediction key, not the record.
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
        assertEquals(0.25f, mine.position(), EPS,
                "the copy that predicted it stays where its own clock put it");

        // ⚠️ nor stopped by it — see theCopyThatPredictedAMontageIsNotStoppedByTheAuthoritysRecord
        authority.stop(0f, null);
        replicate();
        assertFalse(mine.isStopped(), "the authority's stop is not this copy's rejection");
    }

    @Test
    void aDifferentSectionJumpsToThatSectionsStartRatherThanToTheAuthoritysPosition() {
        authority.play(montage, REF, 1f, 0f, true);
        replicate();
        authority.jumpToSection("B", montage);
        // ⚠️ The authority runs on past the section's start before the record is written. Without
        // this the two branches below are indistinguishable: both would land on 0.5, and deleting
        // the section branch entirely would leave the test green.
        authority.advance(0.1f);
        replicate();
        assertEquals(0.5f, copy.instances().get(0).position(), EPS,
                "the section's start, not the authority's 0.6");
        assertEquals("B", copy.instances().get(0).currentSection());
    }

    @Test
    void aCopyThatHasAlreadyMovedOnToTheNextSectionIsLeftWhereItIs() {
        // ⚠️ The record is a round trip old. Near a boundary it names the section the playhead has
        // just left, and rewinding to that section's start replays the whole of it — a stutter at
        // every boundary, on a copy that was exactly right. Unreal guards the same way.
        authority.play(montage, REF, 1f, 0f, true);
        replicate();
        copy.advance(0.52f);                     // this copy has crossed into B
        assertEquals("B", copy.instances().get(0).currentSection());
        authority.advance(0.48f);                // the authority is still in A, at 0.48
        replicate();
        MontageInstance local = copy.instances().get(0);
        assertEquals("B", local.currentSection(), "not dragged back into A");
        assertEquals(0.52f, local.position(), EPS, "and not moved at all");
    }

    @Test
    void aCorrectionBackwardsMovesThePlayheadWithoutFiringWhatItPassesAgain() {
        // ⚠️ Since notifies fire on a backwards step, walking the events on a backwards correction
        // would fire everything in the overlap a second time — a damage window that opens twice.
        authority.play(montage, REF, 1f, 0f, true);
        replicate();
        // both stay inside section A: a copy that has crossed into the next section is left alone
        // entirely (see the test above), so that would not exercise this branch at all
        copy.advance(0.45f);                     // this copy is ahead, past the notify at 0.3
        assertEquals(1, copy.notifyQueue().size());
        copy.notifyQueue().reset();
        authority.advance(0.1f);                 // the authority is at 0.1, behind by 0.35
        replicate();
        assertEquals(0.1f, copy.instances().get(0).position(), EPS, "pulled back to the authority");
        assertTrue(copy.notifyQueue().isEmpty(), "and nothing fired on the way back");
    }

    /**
     * ⚠️ The rate branch of {@code apply} — {@code if (record.playRate() != local.playRate())} — is
     * reached by nothing else here: every other test plays at 1 on both sides, where the comparison
     * is false and deleting the branch changes nothing. The rate is the one thing a copy cannot
     * infer from the position it is corrected to, because it is what decides where the copy goes
     * <i>between</i> two records.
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
        // ⚠️ Writing a section link calls onPositionChanged, which blends a stopping montage back
        // IN. Applying the links before the stopped branch made a fading montage bump back to full
        // weight and then restart its blend out.
        int id = authority.play(montage, REF, 1f, 0f, true);
        replicate();
        authority.advance(0.1f);
        authority.setNextSection("B", "A", montage);   // a link this copy does not have yet
        authority.stopInstance(id, 0.3f);
        replicate();
        MontageInstance local = copy.instances().get(0);
        assertTrue(local.isStopped());
        assertEquals(0.3f, local.blend().blendTime(), EPS);
        assertEquals(0f, local.blend().desiredValue(), EPS,
                "blending out, not back in: the weight it is heading for is zero");
    }

    @Test
    void thePositionOnTheWireKeepsAThousandthOfASecond() {
        // ⚠️ Every other test here uses hundredths, which a coarser unit would round to just as
        // well. POSITION_ERROR is 0.1 s, so a copy can legitimately sit 0.099 s away — a wire that
        // rounded to hundredths would move the difference around by up to half a hundredth.
        authority.play(montage, REF, 1f, 0.1234f, true);
        MontageReplication.Record record = records().get(0);
        assertEquals(0.123f, record.position(), 1e-6f);
    }

    /**
     * ⚠️⚠️ <b>The authority's stop is not a stop for the copy that predicted the montage</b> — Unreal
     * applies none of the record on the owner. The authority is often ahead in position, so its
     * blend-out at the end, or the next stage of a chain cutting in, arrives while this copy is still
     * playing its own. Taken as a stop, it cut the copy as interrupted and the ability playing it
     * ended early: the Wither Queen's parry with the block waiting on the key coming up half-way
     * through, and her third attack out of the big laser before its window was over.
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

        // ⚠️ the control: a copy that did not predict it — a watcher — is stopped by the same record
        mapping.clear();
        MontageInstance watched = copy.instance(copy.play(montage, REF, 1f, 0f, true));
        assertNotNull(watched);
        int authorityId = authority.play(montage, REF, 1f, 0f, true);
        mapping.put(authorityId, watched.instanceId());
        authority.stopInstance(authorityId, 0.2f);
        replicate(false);
        assertTrue(watched.isStopped(), "a watcher follows the authority's stop");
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
        mapping.put(99, second);   // as if an earlier record had played it here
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
     * ⚠️ A count is a varInt, and a varInt carries no sign: five bytes with the high bit set decode
     * to a negative number, which {@code Math.min(count, remaining)} passes straight through.
     * {@code new ArrayList<>(-1)} and {@code new int[-1]} then throw out of the client's packet
     * handling — a frame from anywhere (a truncated one, a mismatched build) killing the
     * connection rather than being ignored.
     */
    @Test
    void aFrameWhoseCountsDecodeNegativeIsReadAsEmptyRatherThanThrowing() {
        ESStateBytes broken = new ESStateBytes(16);
        broken.varInt(-1);
        assertTrue(MontageReplication.read(ESStateBytes.reading(broken.toByteArray())).isEmpty(),
                "a negative record count reads as no records");

        // and the same for the per-record section count, which sizes an int[]
        ESStateBytes frame = new ESStateBytes(64);
        frame.varInt(1);          // one record
        frame.utf(REF);
        frame.varInt(3);          // instance id
        frame.varInt(0);          // prediction key
        frame.varInt(120);        // position, in thousandths
        frame.f32(1f);            // play rate
        frame.bool(false);        // stopped
        frame.f32(0.25f);         // blend time
        frame.varInt(1);          // section + 1
        frame.varInt(-1);         // section count
        List<MontageReplication.Record> records =
                MontageReplication.read(ESStateBytes.reading(frame.toByteArray()));
        assertEquals(1, records.size());
        assertEquals(REF, records.get(0).ref());
        assertEquals(0.12f, records.get(0).position(), EPS, "the fields before the broken count survived");
        assertEquals(0, records.get(0).next().length, "and the negative section count read as no links");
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
        authority.advance(0.5f);   // crosses into B
        assertTrue(authority.version() > before, "a section boundary");
        before = authority.version();
        authority.stopInstance(id, 0.1f);
        assertTrue(authority.version() > before, "a stop");
        before = authority.version();
        authority.advance(0.2f);   // the blend finished and the instance is gone
        assertTrue(authority.version() > before, "an instance ending");
    }
}
