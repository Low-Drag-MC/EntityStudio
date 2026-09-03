package com.lowdragmc.entitystudio.core.montage;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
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
            NotifyEvent.point(0.3f, "Hit"));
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

    private void replicate() {
        MontageReplication.apply(records(), copy, ref -> REF.equals(ref) ? montage : null, mapping, missing::add);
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

    @Test
    void aPredictedPlayTheAuthorityHasNotConfirmedIsLeftAlone() {
        copy.play(montage, REF, 1f, 0f, true, MontagePlayer.nextPredictionKey());
        replicate();   // the authority lists nothing yet: the request is still in flight
        assertEquals(1, copy.instances().size());
        assertTrue(copy.instances().get(0).isPlaying());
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
        assertEquals("Hit", copy.notifyQueue().refs().get(0).event().name());
    }

    @Test
    void aDifferentSectionJumpsToThatSectionsStart() {
        authority.play(montage, REF, 1f, 0f, true);
        replicate();
        authority.jumpToSection("B", montage);
        replicate();
        assertEquals(0.5f, copy.instances().get(0).position(), EPS);
        assertEquals("B", copy.instances().get(0).currentSection());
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
