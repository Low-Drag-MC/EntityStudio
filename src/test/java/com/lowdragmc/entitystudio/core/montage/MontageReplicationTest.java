package com.lowdragmc.entitystudio.core.montage;

import static com.lowdragmc.entitystudio.core.montage.MontagePlayerTest.Library;
import static com.lowdragmc.entitystudio.core.montage.MontagePlayerTest.Recorder;
import static com.lowdragmc.entitystudio.core.montage.MontagePlayerTest.clip;
import static com.lowdragmc.entitystudio.core.montage.MontagePlayerTest.player;
import static com.lowdragmc.entitystudio.core.montage.MontagePlayerTest.simple;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
        assertFalse(record.paused());
        assertEquals(0, record.section());
        assertEquals(2, record.next().length);
        assertEquals(1, record.next()[0], "A leads to B");
        assertEquals(0, record.next()[1], "B leads to A: the link the authority added after the asset");

        authority.setPaused(true, montage);
        record = records().get(0);
        assertTrue(record.paused());
        assertFalse(record.stopped(), "the two flags share a byte and keep apart");
        authority.setPaused(false, montage);
        authority.stopInstance(id, 0.2f);
        record = records().get(0);
        assertTrue(record.stopped());
        assertFalse(record.paused(), "a stop is not a pause");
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

    /**
     * On the copy that steers the body, a record under a prediction key is about a play this copy makes itself, and
     * none of it is applied — Unreal's owner applies none. The copy is a round trip ahead of a record a round trip old.
     */
    @Test
    void theOwnersOwnPlayTakesNothingFromTheAuthoritysRecords() {
        int key = MontagePlayer.nextPredictionKey();
        int predicted = copy.play(montage, REF, 1f, 0f, true, key);
        int there = authority.play(montage, REF, 1f, 0f, true, key);
        MontageInstance mine = copy.instance(predicted);
        assertNotNull(mine);
        copy.advance(0.25f);
        authority.advance(0.1f);
        // A loops on itself there: a link that does not lead back to where this copy is, so the section check below is
        // not excused as "this copy has moved on as the record expects"
        authority.setNextSection("A", "A", montage);
        authority.setPlayRate(0.5f, montage);
        replicate(true);
        assertEquals(1, copy.instances().size(), "not played a second time");
        assertTrue(mapping.isEmpty(), "nor taken for a play of the authority's: " + mapping);
        assertEquals(0.25f, mine.position(), EPS, "not dragged back to the authority's playhead");
        assertEquals(1, mine.nextSectionIndex(0), "not relinked");
        assertEquals(1f, mine.playRate(), EPS, "not re-rated");

        // the control: a watcher takes every one of them from the same record
        MontagePlayer watcher = player(library, new Recorder());
        Map<Integer, Integer> watched = new HashMap<>();
        Function<String, Montage> resolve = ref -> REF.equals(ref) ? montage : null;
        MontageReplication.apply(records(), watcher, resolve, watched, missing::add, false);
        MontageInstance follows = watcher.instances().get(0);
        assertEquals(0.1f, follows.position(), 1e-3f);
        assertEquals(0, follows.nextSectionIndex(0));
        assertEquals(0.5f, follows.playRate(), EPS);

        // the authority choosing another section: this copy keeps its own until the play ends, as Unreal's does
        assertTrue(authority.jumpToSection("B", montage));
        replicate(true);
        assertEquals("A", mine.currentSection(), "not jumped to the authority's section");
        assertEquals(0.25f, mine.position(), EPS);
        MontageReplication.apply(records(), watcher, resolve, watched, missing::add, false);
        assertEquals("B", follows.currentSection(), "the control: the watcher is");
        authority.setPaused(true, montage);
        replicate(true);
        assertTrue(mine.isPlaying(), "nor paused");
        MontageReplication.apply(records(), watcher, resolve, watched, missing::add, false);
        assertFalse(follows.isPlaying(), "the control: the watcher is");
        authority.stopInstance(there, 0.2f);
        replicate(true);
        assertFalse(mine.isStopped(), "nor stopped: the authority's stop is not this copy's rejection");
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

    /**
     * A section of a sequence on a body this copy steers, begun by the authority itself: this copy began it too, ahead
     * of the record that says so.
     */
    @Test
    void aPlayOfTheAuthoritysOwnTakesThePlaceOfThisCopysOfTheSame() {
        int mine = copy.play(montage, REF, 1f, 0f, false, MontagePlayer.nextPredictionKey());
        authority.play(montage, REF, 1f, 0.1f, false);
        replicate(true);
        assertTrue(copy.instance(mine).isStopped(), "this copy's gives way");
        List<MontageInstance> left =
                copy.instances().stream().filter(MontageInstance::isActive).toList();
        assertEquals(1, left.size(), "one plays: " + copy.instances());
        assertEquals(0, left.getFirst().predictionKey(), "the authority's");
        replicate(true);
        assertTrue(left.getFirst().isActive(), "followed from then on");
        assertEquals(
                1, copy.instances().stream().filter(MontageInstance::isActive).count());
    }

    @Test
    void aPlayOfTheAuthoritysOwnArrivesBesideThisCopysPrediction() {
        int predicted = copy.play(montage, REF, 1f, 0f, true, MontagePlayer.nextPredictionKey());
        // the authority lists a DIFFERENT montage of its own, under no key (a server-only ability's), so apply() really
        // runs. With an empty record list the whole body of apply() is unreachable and an empty method would pass this
        // test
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
                true);
        assertEquals(2, copy.instances().size(), "the authority's arrived beside the prediction");
        MontageInstance mine = copy.instance(predicted);
        assertNotNull(mine);
        assertTrue(mine.isPlaying(), "and the unconfirmed prediction was left running");
        assertFalse(mine.isStopped());
    }

    /**
     * The authority's play under no key — a stagger a server-only ability played — which the owning client jumps to
     * another section of the frame it is pressed (the ability system's current-montage call), sending the request.
     * Records the authority wrote before it served the request still name the section the jump left — and this
     * montage's sections are not linked, so the guard for a copy that followed an authored link does not apply. Without
     * the prediction mark, the copy was pulled back to the start of the section it had just left, and jumped forward
     * again a record later.
     */
    @Test
    void aSectionThisCopyJumpedToAheadOfTheAuthorityIsNotPulledBackByAnOlderRecord() {
        Montage unlinked = simple(
                clip,
                List.of(new MontageSection("A", 0f), new MontageSection("B", 0.5f)),
                TestNotifies.point(0.3f, "Hit"));
        Function<String, Montage> resolve = ref -> REF.equals(ref) ? unlinked : null;
        MontageInstance mine = playedHereByItsRecord(unlinked, resolve);
        assertEquals("A", mine.currentSection(), "in the first section on both");

        // the press: this copy goes on ahead of the authority
        assertTrue(copy.jumpToSection("B", unlinked, true));
        assertTrue(mine.isSectionPredicted());
        assertEquals("B", mine.currentSection());
        // a record written before the request was served
        authority.advance(0.1f);
        MontageReplication.apply(records(), copy, resolve, mapping, missing::add, true);
        assertEquals("B", mine.currentSection(), "not dragged back to the section the jump left");
        // exactly where the jump left it, not merely ">= 0.5": the jump set the position to B's start and `apply` skips
        // a copy whose section is still predicted, so any other number is the older record having moved it — the whole
        // bug. A one-sided bound is equally happy with a copy flung to the end of the montage
        assertEquals(0.5f, mine.position(), EPS, "nor rewound, nor dragged anywhere else");
        assertTrue(mine.isSectionPredicted(), "and still waiting for the authority to get there");

        // the authority serves the request; its next record names B and the copy is under its rule again
        assertTrue(authority.jumpToSection("B", unlinked));
        authority.advance(0.1f);
        MontageReplication.apply(records(), copy, resolve, mapping, missing::add, true);
        assertFalse(mine.isSectionPredicted(), "confirmed");
        assertEquals("B", mine.currentSection());
        // and the authority ending its own play is heard mid-jump: it is not a play this copy made
        assertTrue(copy.jumpToSection("A", unlinked, true));
        authority.stop(0f, null);
        MontageReplication.apply(records(), copy, resolve, mapping, missing::add, true);
        assertTrue(mine.isStopped(), "the authority's stop of its own play");
    }

    /** The authority's play of {@code played} under no key, made here by its record on the copy that steers the body. */
    private MontageInstance playedHereByItsRecord(Montage played, Function<String, Montage> resolve) {
        authority.play(played, REF, 1f, 0f, true);
        MontageReplication.apply(records(), copy, resolve, mapping, missing::add, true);
        assertEquals(1, copy.instances().size(), "set up: the authority's play reached this copy");
        return copy.instances().get(0);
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

    /** Onward is the way the montage plays: down, for one playing backwards. */
    @Test
    void aCorrectionOfAMontagePlayingBackwardsFiresWhatLiesOnItsWayDown() {
        authority.play(montage, REF, -1f, 0.48f, true);
        replicate();
        MontageInstance local = copy.instances().get(0);
        copy.advance(0.2f); // at 0.28, ahead, past the notify at 0.3
        assertEquals(List.of("Hit"), queued(copy));
        copy.notifyQueue().reset();
        replicate();
        assertEquals(0.48f, local.position(), 1e-3f, "pulled back up to the authority");
        assertTrue(queued(copy).isEmpty(), "and nothing fired on the way back");
        authority.advance(0.2f);
        replicate();
        assertEquals(0.28f, local.position(), 1e-3f);
        assertEquals(List.of("Hit"), queued(copy));
    }

    private static List<String> queued(MontagePlayer player) {
        return player.notifyQueue().refs().stream()
                .map(ref -> ref.event().label())
                .toList();
    }

    /** A blow with a notify at its very start, one a tick in, and some later ones. */
    private final Montage swing = simple(
            clip,
            List.of(new MontageSection("A", 0f, "B"), new MontageSection("B", 0.5f)),
            TestNotifies.point(0f, "Swing"),
            TestNotifies.point(0.02f, "Burst"),
            TestNotifies.point(0.3f, "Hit"),
            TestNotifies.point(0.5f, "Again"),
            TestNotifies.point(0.6f, "Land"));

    /**
     * A record is written at the end of the authority's tick, so a watcher never hears of a play at its start. What
     * the authority crossed before that fires with the play, once: a swing's sound sits at 0.
     */
    @Test
    void aPlayFirstHeardOfUnderwayFiresWhatTheAuthorityHasCrossed() {
        authority.play(swing, BLOW_REF, 1f, 0f, true, MontagePlayer.nextPredictionKey());
        authority.advance(0.05f);
        replicateWith(swing, false);
        MontageInstance local = copy.instances().get(0);
        assertEquals(0.05f, local.position(), 1e-3f, "in step from its first frame");
        assertEquals(List.of("Swing", "Burst"), queued(copy));
        copy.notifyQueue().reset();
        copy.advance(0.05f);
        assertTrue(queued(copy).isEmpty(), "and not a second time");
        authority.advance(0.05f);
        replicateWith(swing, false);
        assertTrue(queued(copy).isEmpty(), "nor for the next record");
        copy.advance(0.25f);
        assertEquals(List.of("Hit"), queued(copy));
    }

    /** One that sits exactly where the record finds the play was crossed by the authority, and is crossed once here. */
    @Test
    void aNotifyExactlyWhereAPlayIsFirstHeardOfFiresOnce() {
        authority.play(swing, BLOW_REF, 1f, 0f, true);
        authority.advance(0.02f);
        replicateWith(swing, false);
        assertEquals(List.of("Swing", "Burst"), queued(copy));
        copy.notifyQueue().reset();
        copy.advance(0.05f);
        assertTrue(queued(copy).isEmpty());
    }

    /** Come into range of, say: what it passed is over, and is not heard all at once. */
    @Test
    void aPlayFirstHeardOfLongUnderwayFiresNothingItHasPassed() {
        authority.play(swing, BLOW_REF, 1f, 0f, true);
        authority.advance(0.35f);
        replicateWith(swing, false);
        assertEquals(0.35f, copy.instances().get(0).position(), 1e-3f);
        assertTrue(queued(copy).isEmpty());
        copy.advance(0.1f);
        assertTrue(queued(copy).isEmpty());
        copy.advance(0.1f);
        assertEquals(List.of("Again"), queued(copy), "and what it comes to from there does");
    }

    /** Playing backwards it came from the end of its section, and heard what lies between there and where it is. */
    @Test
    void aBackwardsPlayFirstHeardOfUnderwayFiresWhatTheAuthorityHasCrossed() {
        Montage falling = simple(
                clip,
                List.of(new MontageSection("A", 0f)),
                TestNotifies.point(0.5f, "Yet to come"),
                TestNotifies.point(0.95f, "Crossed"));
        authority.play(falling, BLOW_REF, -1f, 1f, true);
        authority.advance(0.1f);
        replicateWith(falling, false);
        assertEquals(0.9f, copy.instances().get(0).position(), 1e-3f);
        assertEquals(List.of("Crossed"), queued(copy));
    }

    /** How long ago it began is what counts, so a fast play may be further in. */
    @Test
    void howFarInAPlayHasOnlyJustBegunGoesByItsRate() {
        authority.play(swing, BLOW_REF, 2f, 0f, true);
        authority.advance(0.2f);
        replicateWith(swing, false);
        assertEquals(0.4f, copy.instances().get(0).position(), 1e-3f);
        assertEquals(List.of("Swing", "Burst", "Hit"), queued(copy));
    }

    /** A play that ended here ahead of the authority's (its animator made anew) is played again, not heard again. */
    @Test
    void aPlayThatEndedHereAheadOfTheAuthoritysFiresNothingAgain() {
        authority.play(swing, BLOW_REF, 1f, 0f, true);
        authority.advance(0.05f);
        replicateWith(swing, false);
        copy.terminateAll();
        authority.advance(0.05f);
        replicateWith(swing, false);
        assertEquals(1, copy.instances().size());
        assertEquals(0.1f, copy.instances().get(0).position(), 1e-3f);
        assertTrue(queued(copy).isEmpty());
    }

    /** Positions travel in thousandths: 16 thirtieths arrives just below itself, which is in the section before. */
    @Test
    void aPlayAtASectionsStartIsPlayedInThatSectionHoweverItsPositionWasRounded() {
        float start = 16f / 30f;
        Montage frames = simple(
                clip,
                List.of(new MontageSection("A", 0f, "B"), new MontageSection("B", start)),
                TestNotifies.point(0.2f, "Before"),
                TestNotifies.point(start, "Start"));
        authority.play(frames, BLOW_REF, 1f, 0f, true);
        authority.jumpToSection("B", frames);
        assertTrue(records().get(0).position() < start, "control: rounded down");
        replicateWith(frames, false);
        MontageInstance local = copy.instances().get(0);
        assertEquals("B", local.currentSection());
        assertEquals(List.of("Start"), queued(copy));
        copy.notifyQueue().reset();
        copy.advance(0.05f);
        assertTrue(queued(copy).isEmpty());
    }

    /** The slot's node last said it was empty, which it was: that is no reason to drop the clip's own notifies. */
    @Test
    void aClipsOwnNotifiesFireForAPlayFirstHeardOfOnAnIdleBody() {
        Clip whoosh = clip("whoosh", 1f, TestNotifies.point(0.02f, "Whoosh"), TestNotifies.point(0.07f, "Next"));
        library.with(whoosh);
        Montage swung = simple(whoosh, Montage.defaultSections());
        authority.play(swung, BLOW_REF, 1f, 0f, true);
        authority.advance(0.05f);
        copy.noteSlotRelevance("DefaultSlot", false);
        replicateWith(swung, false);
        copy.advance(0.05f);
        assertEquals(List.of("Whoosh", "Next"), queued(copy));
    }

    /** A play held still is where it holds: one playing backwards has further down to go, and none of the way back. */
    @Test
    void aBackwardsPlayPausedAtItsAuthorityOnlyGoesOnToWhereItHolds() {
        authority.play(montage, REF, -1f, 0.48f, true);
        replicate();
        MontageInstance local = copy.instances().get(0);
        copy.advance(0.2f); // at 0.28, past the notify at 0.3
        copy.notifyQueue().reset();
        authority.advance(0.13f); // at 0.35, behind
        authority.setPaused(true, montage);
        replicate();
        assertEquals(0.28f, local.position(), 1e-3f, "not walked back up");
        assertTrue(queued(copy).isEmpty());

        authority.setPaused(false, montage);
        authority.advance(0.09f); // at 0.26, ahead, and not yet blending out
        authority.setPaused(true, montage);
        replicate();
        assertEquals(0.26f, local.position(), 1e-3f);
    }

    /** From the start of the section the authority is in: the time before it may never have been played. */
    @Test
    void aPlayFirstHeardOfInALaterSectionFiresFromThatSectionsStart() {
        authority.play(swing, BLOW_REF, 1f, 0f, true);
        authority.jumpToSection("B", swing);
        authority.advance(0.15f);
        replicateWith(swing, false);
        assertEquals(0.65f, copy.instances().get(0).position(), 1e-3f);
        assertEquals(List.of("Again", "Land"), queued(copy));
    }

    /** The copy that gave the controls up fired its own play's notifies as it played it. */
    @Test
    void aPlayThisCopyMadeItselfFiresNothingAgainWhenItsRecordTakesOver() {
        int key = MontagePlayer.nextPredictionKey();
        copy.play(swing, BLOW_REF, 1f, 0f, true, key);
        authority.play(swing, BLOW_REF, 1f, 0f, true, key);
        copy.advance(0.05f);
        authority.advance(0.05f);
        assertEquals(List.of("Swing", "Burst"), queued(copy));
        copy.notifyQueue().reset();
        replicateWith(swing, false);
        assertEquals(1, mapping.size(), "the record's play has taken over");
        assertTrue(queued(copy).isEmpty());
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

    /**
     * A pause is said in the record, so a copy holds still with its authority rather than running on and being pulled
     * back each time it gets {@link MontageReplication#POSITION_ERROR} ahead; and it goes on when the authority does.
     */
    @Test
    void aPauseReachesTheCopyAndSoDoesTheResume() {
        authority.play(montage, REF, 1f, 0f, true);
        replicate();
        MontageInstance local = copy.instances().get(0);
        authority.advance(0.1f);
        copy.advance(0.1f);
        authority.setPaused(true, montage);
        replicate();
        assertFalse(local.isPlaying(), "paused with the authority");
        float held = local.position();
        copy.advance(0.3f);
        assertEquals(held, local.position(), EPS, "and holding still");

        authority.setPaused(false, montage);
        replicate();
        assertTrue(local.isPlaying(), "resumed with it");
        copy.advance(0.1f);
        assertEquals(held + 0.1f, local.position(), 1e-3f);
    }

    @Test
    void aPlayFirstHeardOfWhilePausedStartsPaused() {
        authority.play(montage, REF, 1f, 0f, true);
        authority.advance(0.2f);
        authority.setPaused(true, montage);
        replicate();
        MontageInstance local = copy.instances().get(0);
        assertFalse(local.isPlaying());
        copy.advance(0.3f);
        assertEquals(0.2f, local.position(), 1e-3f, "where the authority holds it");
    }

    /**
     * Where a paused authority holds is exact, not a round trip old: a copy a frame short of it — inside
     * {@link MontageReplication#POSITION_ERROR}, never corrected while both run — is put on that frame, through what
     * lies between, rather than holding its own for as long as the pause lasts (a hit-stop frozen on the wind-up).
     */
    @Test
    void aCopyAFrameShortIsHeldOnTheFrameTheAuthorityPausedOn() {
        authority.play(montage, REF, 1f, 0f, true);
        replicate();
        MontageInstance local = copy.instances().get(0);
        copy.advance(0.25f);
        authority.advance(0.32f); // past the notify at 0.3, which the copy has not reached
        authority.setPaused(true, montage);
        replicate();
        assertFalse(local.isPlaying());
        assertEquals(0.32f, local.position(), 1e-3f, "on the authority's frame");
        assertEquals(1, copy.notifyQueue().size(), "crossing the notify on the way");
        assertEquals("Hit", copy.notifyQueue().refs().get(0).event().label());
    }

    /**
     * Only forward: a copy a frame past the paused frame, inside the tolerance, is left there — pulled back, it would
     * cross that frame's notifies again on the resume. Nor out of a section it has gone on into as the record says.
     */
    @Test
    void aCopyAFramePastThePausedFrameIsLeftWhereItIs() {
        authority.play(montage, REF, 1f, 0f, true);
        replicate();
        MontageInstance local = copy.instances().get(0);
        copy.advance(0.35f);
        authority.advance(0.32f);
        authority.setPaused(true, montage);
        replicate();
        assertFalse(local.isPlaying());
        assertEquals(0.35f, local.position(), 1e-3f, "not pulled back");

        authority.setPaused(false, montage);
        replicate();
        copy.advance(0.17f); // just over the boundary into B
        authority.advance(0.17f); // a frame short of it, in A
        authority.setPaused(true, montage);
        replicate();
        assertEquals("B", local.currentSection(), "not pulled back out of the section the record says comes next");
        assertEquals(0.52f, local.position(), 1e-3f);
    }

    /**
     * A paused authority in another section is gone to as any other section is — its start, through nothing: walking
     * the montage's time forward would cross a section a link skips.
     */
    @Test
    void aPauseInASectionALinkLeadsToCrossesNothingOnTheWay() {
        Clip longer = clip("skip", 1f);
        library.with(longer);
        Montage skipping = simple(
                longer,
                List.of(
                        new MontageSection("A", 0f, "C"),
                        new MontageSection("B", 0.33f),
                        new MontageSection("C", 0.66f)),
                TestNotifies.point(0.5f, "InB"));
        authority.play(skipping, BLOW_REF, 1f, 0f, true);
        replicateWith(skipping, false);
        MontageInstance local = copy.instances().get(0);
        copy.advance(0.3f);
        authority.advance(0.4f); // A's end at 0.33 goes on to C at 0.66: 0.07 into it
        authority.setPaused(true, skipping);
        replicateWith(skipping, false);
        replicateWith(skipping, false); // the keyframe after: now in the authority's section, on to its frame
        assertEquals("C", local.currentSection());
        assertEquals(authority.instances().get(0).position(), local.position(), 1e-3f);
        assertTrue(copy.notifyQueue().refs().stream()
                .noneMatch(ref -> "InB".equals(ref.event().label())));
    }

    /**
     * Resumed as it blends out, it fades out moving: the resume is applied before the stop, which would otherwise end
     * the record's say and leave the copy fading out frozen.
     */
    @Test
    void aPlayResumedAsItIsStoppedFadesOutMoving() {
        int id = authority.play(montage, REF, 1f, 0f, true);
        replicate();
        MontageInstance local = copy.instances().get(0);
        authority.setPaused(true, montage);
        replicate();
        authority.setPaused(false, montage);
        authority.stopInstance(id, 0.5f);
        replicate();
        assertTrue(local.isStopped());
        assertTrue(local.isPlaying(), "moving as it fades");
    }

    /** The copy that steers the body follows a pause like any other copy, on a play that is not its own. */
    @Test
    void theSteeringCopyFollowsThePauseOfAPlayUnderNoKey() {
        authority.play(montage, REF, 1f, 0f, true); // a server script's play: no key
        replicate(true);
        MontageInstance local = copy.instances().get(0);
        authority.setPaused(true, montage);
        replicate(true);
        assertFalse(local.isPlaying());
        authority.setPaused(false, montage);
        replicate(true);
        assertTrue(local.isPlaying());
    }

    /** A held pose: no auto blend-out, so a play that reaches its end parks there rather than ending. */
    private Montage held() {
        Clip heldClip = clip("held", 1f);
        library.with(heldClip);
        MontageBlend instant = new MontageBlend(0f, AlphaBlendOption.LINEAR, "");
        return MontagePlayerTest.montage(
                "held_m",
                Montage.DEFAULT_GROUP,
                List.of(MontagePlayerTest.slot("DefaultSlot", heldClip)),
                Montage.defaultSections(),
                instant,
                instant,
                Montage.BLEND_OUT_TRIGGER_DEFAULT,
                false,
                TestNotifies.point(0.98f, "Last"));
    }

    /**
     * Parked at its end is not paused. A copy a frame behind runs on to the end by itself and crosses what lies before
     * it, rather than being held a frame short of it for as long as the pose is held.
     */
    @Test
    void aCopyBehindAnAuthorityParkedAtItsEndRunsOnToItByItself() {
        Montage held = held();
        authority.play(held, BLOW_REF, 1f, 0f, true);
        replicateWith(held, false);
        MontageInstance local = copy.instances().get(0);
        authority.advance(1.2f);
        assertFalse(authority.instances().get(0).isPlaying(), "parked at its end");
        copy.advance(0.95f);
        replicateWith(held, false);
        assertTrue(local.isPlaying(), "not paused: it runs on");
        copy.advance(0.1f);
        assertFalse(local.isPlaying(), "and parks at the end by itself");
        assertEquals(1, copy.notifyQueue().size(), "crossing what lies before it");
    }

    /** And a copy that parked first is not set going again by a record still a frame short of the end. */
    @Test
    void aCopyParkedAheadIsLeftParked() {
        Montage held = held();
        authority.play(held, BLOW_REF, 1f, 0f, true);
        replicateWith(held, false);
        MontageInstance local = copy.instances().get(0);
        copy.advance(1.2f);
        assertFalse(local.isPlaying(), "parked first");
        authority.advance(0.95f);
        replicateWith(held, false);
        assertFalse(local.isPlaying(), "left parked");
        copy.advance(0.1f);
        assertEquals(1, copy.notifyQueue().size(), "what lies before the end crossed once");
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
        ahead.add(id);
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
        ahead.add(id);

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

    private void replicateWith(Montage blow, boolean predictedHere) {
        MontageReplication.apply(
                records(),
                copy,
                ref -> REF.equals(ref) ? montage : BLOW_REF.equals(ref) ? blow : null,
                mapping,
                missing::add,
                predictedHere);
    }

    /**
     * Two plays of one ability run under one key — a charge, then the blow its release plays after a delay, both filed
     * under the run's activation key. The authority's record of the blow, arriving while this copy still plays the
     * charge (the authority a tick ahead), rewrote the charge's links when a record was matched to a play here by its
     * key — which ended the charge where its first section did, cut to nothing. Neither record touches this copy now,
     * and neither plays anything here: the blow is this copy's to play.
     */
    @Test
    void aRunsPlaysUnderItsKeyAreAllLeftToThisCopy() {
        Montage blow = blow();
        int key = MontagePlayer.nextPredictionKey();
        int charge = copy.play(montage, REF, 1f, 0f, true, key);
        authority.play(montage, REF, 1f, 0f, true, key);
        copy.advance(0.2f);
        authority.advance(0.2f);
        authority.play(blow, BLOW_REF, 1f, 0f, true, key);

        replicateWith(blow, true);
        MontageInstance mine = copy.instance(charge);
        assertNotNull(mine);
        assertTrue(mine.isActive(), "the charge still plays here");
        assertEquals(1, mine.nextSectionIndex(0), "and still leads on to its second section");
        assertEquals(
                1, copy.instances().size(), "the blow is this copy's to play, not the record's: " + copy.instances());

        copy.play(blow, BLOW_REF, 1f, 0f, true, key);
        replicateWith(blow, true);
        assertEquals(
                1,
                copy.instances().stream()
                        .filter(i -> BLOW_REF.equals(i.assetRef()))
                        .count(),
                "the blow is not played a second time");
        assertTrue(mapping.isEmpty(), mapping.toString());
    }

    /**
     * A watcher names each of the authority's plays by the authority's instance id alone — two plays of one montage under
     * one key, the second cutting the first, are two plays here, each following its own record.
     */
    @Test
    void aWatcherFollowsEachPlayUnderOneKeyByItsOwnRecord() {
        int key = MontagePlayer.nextPredictionKey();
        int firstThere = authority.play(montage, REF, 1f, 0f, true, key);
        replicate(false);
        int first = mapping.get(firstThere);
        authority.advance(0.2f);
        int secondThere = authority.play(montage, REF, 1f, 0f, true, key);
        replicate(false);
        int second = mapping.get(secondThere);
        assertTrue(second != first, "a play of its own");
        MontageInstance cut = copy.instance(first);
        assertTrue(cut == null || cut.isStopped(), "the first, cut there, is cut here");
        assertTrue(copy.instance(second).isActive());
        assertEquals(0f, copy.instance(second).position(), 1e-3f, "at the second play's own position");
    }

    /**
     * A play a record made here, before this copy took the controls — a seat taken mid-play — is still the authority's:
     * this copy did not make it, and it goes on following its records.
     */
    @Test
    void aPlayARecordMadeHereIsStillFollowedOnceThisCopyTakesTheControls() {
        int key = MontagePlayer.nextPredictionKey();
        int there = authority.play(montage, REF, 1f, 0f, true, key);
        replicate(false);
        MontageInstance watched = copy.instance(mapping.get(there));
        assertNotNull(watched);
        authority.advance(0.1f);
        authority.setPlayRate(0.5f, montage);
        replicate(true);
        assertEquals(0.5f, watched.playRate(), EPS, "the authority's rate reached it");

        // and once it has ended here, the record of it — still listed, under its key — is not played again
        copy.stopInstance(watched.instanceId(), 0f);
        for (int step = 0; step < 4 && !copy.instances().isEmpty(); step++) {
            copy.advance(0.05f);
        }
        assertTrue(copy.instances().isEmpty());
        replicate(true);
        assertTrue(copy.instances().isEmpty(), "played again: " + copy.instances());
        assertTrue(mapping.isEmpty(), "and forgotten");
    }

    /**
     * A copy that gave the controls up mid-play is told of its own last play as any watcher is: played from the record
     * over its own, so that it follows the authority from then on.
     */
    @Test
    void aCopyThatGaveUpTheControlsIsToldOfItsLastPlayAsAWatcherIs() {
        int key = MontagePlayer.nextPredictionKey();
        int own = copy.play(montage, REF, 1f, 0f, true, key);
        int there = authority.play(montage, REF, 1f, 0f, true, key);
        replicate(true);
        assertTrue(mapping.isEmpty());
        replicate(false);
        assertTrue(copy.instance(own).isStopped(), "its own was cut by the record's play, in the same group");
        MontageInstance followed = copy.instance(mapping.get(there));
        assertNotNull(followed);
        assertTrue(followed.isActive());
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
        MontageInstance mine = playedHereByItsRecord(three, resolve);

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
        MontageInstance mine = playedHereByItsRecord(three, resolve);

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
        MontageInstance mine = playedHereByItsRecord(three, resolve);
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
        MontageInstance mine = playedHereByItsRecord(linked, resolve);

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
        int secondThere = authority.play(linked, REF, 1f, 0f, true);
        MontageReplication.apply(records(), copy, resolve, mapping, missing::add, true);
        MontageInstance next = copy.instance(mapping.get(secondThere));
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
        MontageInstance mine = playedHereByItsRecord(three, resolve);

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
        MontageInstance mine = playedHereByItsRecord(montage, ref -> REF.equals(ref) ? montage : null);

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
        MontageInstance mine = playedHereByItsRecord(montage, ref -> REF.equals(ref) ? montage : null);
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
        authority.setPaused(true, montage);
        assertTrue(authority.version() > before, "a pause");
        before = authority.version();
        authority.setPaused(false, montage);
        assertTrue(authority.version() > before, "a resume");
        before = authority.version();
        authority.stopInstance(id, 0.1f);
        assertTrue(authority.version() > before, "a stop");
        before = authority.version();
        authority.advance(0.2f); // the blend finished and the instance is gone
        assertTrue(authority.version() > before, "an instance ending");
    }
}
