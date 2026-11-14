package com.lowdragmc.entitystudio.gui.editor.curve;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveInterpMode;
import com.lowdragmc.entitystudio.core.curve.RichCurveKey;
import com.lowdragmc.entitystudio.core.curve.RichCurveTangentMode;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Unreal's filters as the curve asset editor runs them ({@link CurveEditorFilters}, doc 52 research
 * {@code ue-curve-editor.md} §4.9): Bake's ends rounded to Unreal's default display rate of 60000 frames a second, its new keys
 * Smart Auto, the two-key quirk; Simplify's two ways of deciding a key adds nothing; Smart Reduce's ends, turns and kept keys;
 * Smart Snap's ties. Expected values worked out by hand.
 */
class CurveEditorFiltersTest {

    private static CurveEditorModel model(RichCurve curve) {
        return new CurveEditorModel(curve, () -> false);
    }

    private static CurveEditorFilters.BakeSettings bakeEvery(float interval) {
        CurveEditorFilters.BakeSettings settings = new CurveEditorFilters.BakeSettings();
        settings.bakeIntervalInSeconds = interval;
        return settings;
    }

    @Test
    void bakingTwoKeysOnWholeFramesKeepsTheFirstAndMakesTheLastAgain() {
        RichCurve curve = new RichCurve();
        RichCurveKey first = curve.addKey(0, 0);
        RichCurveKey last = curve.addKey(1, 1);
        List<RichCurveKey> out = CurveEditorFilters.bake(model(curve), List.of(first, last), bakeEvery(0.25f));
        assertEquals(5, curve.numKeys(), "0 kept, then 0.25, 0.5, 0.75 and 1 made");
        for (int i = 0; i < 5; i++) {
            assertEquals(i * 0.25f, curve.key(i).time, 1e-7f);
            assertEquals(i * 0.25f, curve.key(i).value, 1e-6f);
        }
        assertSame(first, curve.key(0));
        assertFalse(curve.contains(last), "Unreal's quirk: with two keys in range the last one is deleted too");
        assertEquals(RichCurveInterpMode.LINEAR, curve.key(1).interpMode, "the key before the range is Linear");
        assertEquals(RichCurveTangentMode.SMART_AUTO, curve.key(1).tangentMode, "and a non-cubic key carries no mode");
        assertSame(first, out.getFirst(), "what to select: the kept ends, then the new keys");
        assertEquals(6, out.size(), "the deleted last key among them, as Unreal leaves it");
    }

    @Test
    void anEndOffTheDisplayFramesIsMadeAgainFromItsRoundedFrame() {
        RichCurve curve = new RichCurve();
        RichCurveKey first = curve.addKey(0.1f, 1);
        RichCurveKey last = curve.addKey(0.6f, 2);
        List<RichCurveKey> out = CurveEditorFilters.bake(model(curve), List.of(first, last), bakeEvery(0.25f));
        // 0.1f and 0.6f are not whole frames at 60000/s: both deleted, the samples from 0.1 and 0.6 exactly,
        // 2 intervals
        assertEquals(3, curve.numKeys());
        assertFalse(curve.contains(first));
        assertFalse(curve.contains(last));
        assertEquals(0.1f, curve.key(0).time);
        assertEquals(0.35f, curve.key(1).time);
        assertEquals(0.6f, curve.key(2).time);
        assertEquals(1f, curve.key(0).value);
        assertEquals(1.5f, curve.key(1).value, 1e-6f, "read off the curve as it was");
        assertEquals(2f, curve.key(2).value);
        assertEquals(1f, curve.defaultValue, "every key went for a moment: Unreal's RemoveKeys kept the value at 0");
        assertEquals(3, out.size(), "no end kept: only the new keys");
    }

    @Test
    void aCustomRangeReplacesEveryKeyInsideIt() {
        RichCurve curve = new RichCurve();
        RichCurveKey a = curve.addKey(0, 0);
        RichCurveKey b = curve.addKey(1, 1);
        RichCurveKey c = curve.addKey(2, 0);
        CurveEditorFilters.BakeSettings settings = bakeEvery(0.5f);
        settings.customRangeOverride = true;
        settings.customRangeMinInSeconds = 1.5f;
        settings.customRangeMaxInSeconds = 0.5f;
        CurveEditorFilters.bake(model(curve), List.of(), settings);
        assertEquals(5, curve.numKeys(), "the range swapped round: 0.5 … 1.5, the key at 1 made again");
        assertSame(a, curve.key(0));
        assertSame(c, curve.key(4));
        assertFalse(curve.contains(b));
        assertEquals(0.5f, curve.key(1).value);
        assertEquals(1f, curve.key(2).value);
        assertEquals(0.5f, curve.key(3).value);
    }

    @Test
    void simplifyDropsAnAutomaticKeyTheLineWithoutItPassesThrough() {
        RichCurve curve = new RichCurve();
        RichCurveKey a = curve.addKey(0, 0);
        RichCurveKey onTheLine = curve.addKey(1, 1);
        RichCurveKey c = curve.addKey(2, 2);
        RichCurveKey turn = curve.addKey(3, 0);
        List<RichCurveKey> left = CurveEditorFilters.simplify(
                model(curve), List.of(a, onTheLine, c, turn), new CurveEditorFilters.SimplifySettings());
        assertEquals(
                List.of(a, c, turn), curve.keys(), "the line 0 → 2 reads 1 at 1; the line 0 → 0 reads 0 at 2, not 2");
        assertEquals(List.of(a, c, turn), left, "what is selected afterwards: what is left of the keys given");
    }

    @Test
    void simplifyKeepsAUserKeyUnlessToldToSampleBetweenTheKeys() {
        RichCurve curve = new RichCurve();
        for (int i = 0; i < 3; i++) {
            RichCurveKey key = curve.addKey(i, i);
            key.interpMode = RichCurveInterpMode.CUBIC;
            key.tangentMode = RichCurveTangentMode.USER;
            key.arriveTangent = 1;
            key.leaveTangent = 1;
        }
        CurveEditorFilters.SimplifySettings settings = new CurveEditorFilters.SimplifySettings();
        CurveEditorFilters.simplify(model(curve), List.copyOf(curve.keys()), settings);
        assertEquals(3, curve.numKeys(), "a User key is kept: its tangents are the author's");
        settings.tryRemoveUserSetTangentKeys = true;
        CurveEditorFilters.simplify(model(curve), List.copyOf(curve.keys()), settings);
        assertEquals(2, curve.numKeys(), "sampled at 120/s, the straight line reads the same without it");
    }

    /** A key for every sample of a rise and a fall: Smart Reduce keeps the ends and the turn, and far fewer keys. */
    @Test
    void smartReduceKeepsTheEndsAndTheTurnOfADenseCurve() {
        RichCurve curve = new RichCurve();
        for (int i = 0; i <= 20; i++) {
            float time = i * 0.1f;
            curve.addKey(time, time <= 1.001f ? time : 2f - time);
        }
        CurveEditorFilters.SmartReduceSettings settings = new CurveEditorFilters.SmartReduceSettings();
        settings.sampleRate = 10;
        List<RichCurveKey> out = CurveEditorFilters.smartReduce(model(curve), List.copyOf(curve.keys()), settings);

        assertTrue(curve.numKeys() < 21, "reduced: " + curve.numKeys());
        assertEquals(0f, curve.firstKey().time, 1e-6f);
        assertEquals(2f, curve.lastKey().time, 1e-6f);
        assertNotNull(curve.findKey(1f), "the sampled slope turns at 1");
        assertEquals(1f, curve.findKey(1f).value, 1e-6f);
        for (RichCurveKey key : curve.keys()) {
            assertEquals(RichCurveInterpMode.CUBIC, key.interpMode);
            assertEquals(RichCurveTangentMode.SMART_AUTO, key.tangentMode);
            assertTrue(out.contains(key), "what is selected afterwards: every new key");
        }
        assertEquals(curve.numKeys(), out.size());
    }

    /** A key with tangents of its own is kept as it is — one in the last sample step too, which Unreal's loop never reaches. */
    @Test
    void smartReduceKeepsTheKeysWithTangentsOfTheirOwn() {
        RichCurve curve = new RichCurve();
        curve.addKey(0, 0);
        RichCurveKey middle = curve.addKey(0.5f, 1);
        middle.interpMode = RichCurveInterpMode.CUBIC;
        middle.tangentMode = RichCurveTangentMode.USER;
        middle.arriveTangent = 2;
        middle.leaveTangent = 2;
        RichCurveKey late = curve.addKey(0.98f, 0.5f);
        late.interpMode = RichCurveInterpMode.CUBIC;
        late.tangentMode = RichCurveTangentMode.BREAK;
        late.arriveTangent = -1;
        late.leaveTangent = 3;
        curve.addKey(1, 0);
        CurveEditorFilters.SmartReduceSettings settings = new CurveEditorFilters.SmartReduceSettings();
        settings.sampleRate = 10;
        CurveEditorFilters.smartReduce(model(curve), List.copyOf(curve.keys()), settings);

        RichCurveKey keptMiddle = curve.findKey(0.5f);
        assertNotNull(keptMiddle);
        assertEquals(RichCurveTangentMode.USER, keptMiddle.tangentMode);
        assertEquals(2f, keptMiddle.leaveTangent, 1e-6f);
        RichCurveKey keptLate = curve.findKey(0.98f);
        assertNotNull(keptLate, "past the last whole sample before the end");
        assertEquals(RichCurveTangentMode.BREAK, keptLate.tangentMode);
        assertEquals(-1f, keptLate.arriveTangent, 1e-6f);
        assertEquals(3f, keptLate.leaveTangent, 1e-6f);
        assertEquals(1f, curve.lastKey().time, 1e-6f);
    }

    /** Samples counted, not summed, and the last on the last key: the range keeps its end where the steps fall short. */
    @Test
    void smartReduceKeepsTheEndOffTheSampleSteps() {
        for (float end : new float[] {0.95f, 1f}) {
            RichCurve curve = new RichCurve();
            curve.addKey(0, 0);
            curve.addKey(end * 0.5f, 1);
            curve.addKey(end, 0);
            CurveEditorFilters.smartReduce(
                    model(curve), List.copyOf(curve.keys()), new CurveEditorFilters.SmartReduceSettings());
            assertEquals(0f, curve.firstKey().time, 1e-6f);
            assertEquals(end, curve.lastKey().time, 1e-6f, "at 30 a second the steps stop at 0.9333 before 0.95");
        }
    }

    @Test
    void smartReduceOnStaticChannelsOnlyOrDeletingThem() {
        RichCurve changing = new RichCurve();
        for (int i = 0; i < 5; i++) {
            changing.addKey(i * 0.25f, i % 2);
        }
        CurveEditorFilters.SmartReduceSettings onlyStatic = new CurveEditorFilters.SmartReduceSettings();
        onlyStatic.onlyReduceStaticChannels = true;
        assertEquals(
                List.of(), CurveEditorFilters.smartReduce(model(changing), List.copyOf(changing.keys()), onlyStatic));
        assertEquals(5, changing.numKeys(), "a curve whose value changes is left alone");

        RichCurve flat = new RichCurve();
        for (int i = 0; i < 5; i++) {
            flat.addKey(i * 0.25f, 3);
        }
        CurveEditorFilters.SmartReduceSettings deleting = new CurveEditorFilters.SmartReduceSettings();
        deleting.deleteStaticChannels = true;
        assertEquals(List.of(), CurveEditorFilters.smartReduce(model(flat), List.copyOf(flat.keys()), deleting));
        assertTrue(flat.isEmpty(), "two keys of one value left: deleted");
        assertEquals(3f, flat.defaultValue, 1e-6f, "and that value the curve's default");
    }

    /** Ranges it cannot sample: one instant, or more samples than it will hold — nothing done. */
    @Test
    void smartReduceLeavesAlonePlacesItCannotSample() {
        RichCurve stacked = new RichCurve();
        for (int i = 0; i < 3; i++) {
            stacked.addKey(1, i);
        }
        assertEquals(
                List.of(),
                CurveEditorFilters.smartReduce(
                        model(stacked), List.copyOf(stacked.keys()), new CurveEditorFilters.SmartReduceSettings()));
        assertEquals(3, stacked.numKeys());

        RichCurve huge = new RichCurve();
        huge.addKey(0, 0);
        huge.addKey(1, 1);
        huge.addKey(1e6f, 0);
        assertEquals(
                List.of(),
                CurveEditorFilters.smartReduce(
                        model(huge), List.copyOf(huge.keys()), new CurveEditorFilters.SmartReduceSettings()));
        assertEquals(3, huge.numKeys(), "30 million samples");
    }

    /** Equally near a frame, the first key given wins it. */
    @Test
    void smartSnapGivesAFrameToTheFirstOfEquallyNearKeys() {
        RichCurve curve = new RichCurve();
        RichCurveKey before = curve.addKey(0.21875f, 0);
        RichCurveKey after = curve.addKey(0.28125f, 1);
        List<RichCurveKey> moved = CurveEditorFilters.smartSnap(model(curve), List.of(after, before), 4);
        assertEquals(List.of(after), moved, "both are an eighth of a frame from frame 1 at 4 a second");
        assertEquals(List.of(after), curve.keys());
        assertEquals(0.25f, after.time, 1e-6f);
        assertEquals(0.5f, after.value, 1e-6f, "the curve's value at 0.25 before the snap");
    }

    @Test
    void simplifyLeavesTwoKeysAlone() {
        RichCurve curve = new RichCurve();
        RichCurveKey a = curve.addKey(0, 0);
        RichCurveKey b = curve.addKey(1, 5);
        CurveEditorFilters.SimplifySettings settings = new CurveEditorFilters.SimplifySettings();
        settings.tolerance = 100;
        assertEquals(List.of(a, b), CurveEditorFilters.simplify(model(curve), List.of(a, b), settings));
        assertTrue(curve.contains(a) && curve.contains(b));
    }
}
