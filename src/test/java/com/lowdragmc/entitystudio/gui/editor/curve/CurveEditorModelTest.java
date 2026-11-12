package com.lowdragmc.entitystudio.gui.editor.curve;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveInterpMode;
import com.lowdragmc.entitystudio.core.curve.RichCurveKey;
import com.lowdragmc.entitystudio.core.curve.RichCurveTangentMode;
import com.lowdragmc.entitystudio.core.curve.RichCurveTangentWeightMode;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Unreal's {@code FRichCurveEditorModel} as {@link CurveEditorModel} ports it (doc 52 research {@code ue-curve-editor.md} §6):
 * which attributes a key reports, what setting each does to it, adding, removing and moving keys, the interpolation a new key
 * takes and the points the curve is drawn through. Every expected value is worked out from Unreal's code, as the comments show.
 */
class CurveEditorModelTest {

    private static final float EPS = 1e-6f;

    private static RichCurveKey key(
            RichCurve curve, float time, float value, RichCurveInterpMode interp, RichCurveTangentMode mode) {
        RichCurveKey key = curve.addKey(time, value);
        key.interpMode = interp;
        key.tangentMode = mode;
        return key;
    }

    private static CurveEditorModel model(RichCurve curve) {
        return new CurveEditorModel(curve, () -> false);
    }

    // ------------------------------------------------------------------------------------------------------ key
    // attributes

    @Test
    void aKeyReportsWhatItsInterpolationHasAndAllAddsWhatAutoWorksOut() {
        RichCurve curve = new RichCurve();
        RichCurveKey auto = key(curve, 0, 0, RichCurveInterpMode.CUBIC, RichCurveTangentMode.AUTO);
        auto.arriveTangent = 0.5f;
        auto.leaveTangent = 0.5f;
        RichCurveKey linear = key(curve, 1, 1, RichCurveInterpMode.LINEAR, RichCurveTangentMode.AUTO);
        linear.arriveTangent = 0.25f;
        RichCurveKey constant = key(curve, 2, 0, RichCurveInterpMode.CONSTANT, RichCurveTangentMode.AUTO);
        RichCurveKey weighted = key(curve, 3, 1, RichCurveInterpMode.CUBIC, RichCurveTangentMode.USER);
        weighted.tangentWeightMode = RichCurveTangentWeightMode.WEIGHTED_BOTH;
        weighted.arriveTangent = 2;
        weighted.leaveTangent = 3;
        weighted.arriveTangentWeight = 0.5f;
        weighted.leaveTangentWeight = 0.25f;
        CurveEditorModel model = model(curve);

        CurveEditorModel.KeyAttributes plain = model.keyAttributes(auto, false);
        assertEquals(RichCurveInterpMode.CUBIC, plain.interpMode);
        assertEquals(RichCurveTangentMode.AUTO, plain.tangentMode);
        assertNull(plain.arriveTangent, "an Auto key's tangents are not its own unless all are asked for");
        assertNull(plain.tangentWeightMode);
        CurveEditorModel.KeyAttributes all = model.keyAttributes(auto, true);
        assertEquals(0.5f, all.arriveTangent);
        assertEquals(0.5f, all.leaveTangent);
        assertEquals(RichCurveTangentWeightMode.WEIGHTED_NONE, all.tangentWeightMode);
        assertNull(all.arriveTangentWeight, "no weights while not weighted");

        CurveEditorModel.KeyAttributes afterCubic = model.keyAttributes(linear, true);
        assertEquals(RichCurveInterpMode.LINEAR, afterCubic.interpMode);
        assertEquals(0.25f, afterCubic.arriveTangent, "the key after a cubic one arrives on a tangent");
        assertNull(afterCubic.tangentMode, "a Linear key has no tangent mode");
        assertNull(afterCubic.leaveTangent);
        assertNull(model.keyAttributes(linear, false).arriveTangent, "only when all are asked for");

        CurveEditorModel.KeyAttributes afterLinear = model.keyAttributes(constant, true);
        assertEquals(RichCurveInterpMode.CONSTANT, afterLinear.interpMode);
        assertNull(afterLinear.arriveTangent, "the key before is not cubic");

        CurveEditorModel.KeyAttributes user = model.keyAttributes(weighted, false);
        assertEquals(2f, user.arriveTangent, "a User key's tangents are its own");
        assertEquals(3f, user.leaveTangent);
        assertEquals(RichCurveTangentWeightMode.WEIGHTED_BOTH, user.tangentWeightMode);
        assertEquals(0.5f, user.arriveTangentWeight);
        assertEquals(0.25f, user.leaveTangentWeight);
    }

    // ------------------------------------------------------------------------------------------------------ setting
    // attributes

    @Test
    void aTangentSetOnAnAutoKeyMakesItUserUnweightedAndTheOtherSideFollows() {
        RichCurve curve = new RichCurve();
        key(curve, 0, 0, RichCurveInterpMode.CUBIC, RichCurveTangentMode.AUTO);
        RichCurveKey middle = key(curve, 1, 1, RichCurveInterpMode.CUBIC, RichCurveTangentMode.AUTO);
        middle.tangentWeightMode = RichCurveTangentWeightMode.WEIGHTED_BOTH;
        key(curve, 2, 0, RichCurveInterpMode.CUBIC, RichCurveTangentMode.AUTO);
        model(curve).setKeyAttributes(List.of(middle), List.of(new CurveEditorModel.KeyAttributes().arrive(5)));
        assertEquals(RichCurveTangentMode.USER, middle.tangentMode);
        assertEquals(RichCurveTangentWeightMode.WEIGHTED_NONE, middle.tangentWeightMode);
        assertEquals(5f, middle.arriveTangent);
        assertEquals(5f, middle.leaveTangent, "cubic and not Break: the other side the same");
    }

    @Test
    void aBreakKeyChangesOnlyTheSideSetAndANonCubicKeyMirrorsNothing() {
        RichCurve curve = new RichCurve();
        RichCurveKey broken = key(curve, 0, 0, RichCurveInterpMode.CUBIC, RichCurveTangentMode.BREAK);
        broken.arriveTangent = 1;
        broken.leaveTangent = 2;
        RichCurveKey linear = key(curve, 1, 1, RichCurveInterpMode.LINEAR, RichCurveTangentMode.AUTO);
        CurveEditorModel model = model(curve);
        model.setKeyAttributes(List.of(broken), List.of(new CurveEditorModel.KeyAttributes().leave(7)));
        assertEquals(1f, broken.arriveTangent);
        assertEquals(7f, broken.leaveTangent);
        assertEquals(RichCurveTangentMode.BREAK, broken.tangentMode);
        model.setKeyAttributes(List.of(linear), List.of(new CurveEditorModel.KeyAttributes().leave(3)));
        assertEquals(RichCurveTangentMode.USER, linear.tangentMode, "Auto made User whatever the interpolation");
        assertEquals(3f, linear.leaveTangent);
        assertEquals(0f, linear.arriveTangent, "not cubic: not mirrored");
    }

    @Test
    void weightingAKeySeedsItsWeightsFromItsTangentsAndMakesAnAutoKeyUser() {
        RichCurve curve = new RichCurve();
        key(curve, 0, 0, RichCurveInterpMode.CUBIC, RichCurveTangentMode.USER);
        RichCurveKey middle = key(curve, 1, 1, RichCurveInterpMode.CUBIC, RichCurveTangentMode.AUTO);
        middle.arriveTangent = 1;
        middle.leaveTangent = 2;
        RichCurveKey last = key(curve, 3, 0, RichCurveInterpMode.CUBIC, RichCurveTangentMode.USER);
        model(curve)
                .setKeyAttributes(
                        List.of(middle, last),
                        List.of(new CurveEditorModel.KeyAttributes()
                                .weightMode(RichCurveTangentWeightMode.WEIGHTED_BOTH)));
        // arrive: √(1² + (1·1)²) / 3; leave: √(2² + (2·2)²) / 3 — the plain cubic's handles
        assertEquals((float) Math.sqrt(2.0) / 3f, middle.arriveTangentWeight, EPS);
        assertEquals((float) Math.sqrt(20.0) / 3f, middle.leaveTangentWeight, EPS);
        assertEquals(RichCurveTangentWeightMode.WEIGHTED_BOTH, middle.tangentWeightMode);
        assertEquals(RichCurveTangentMode.USER, middle.tangentMode, "weighted and not User or Break: User");
        assertEquals(0f, last.leaveTangentWeight, "the last key has no leaving side to seed");
    }

    @Test
    void autoClearsTheWeightsAndAnInterpolationOrModeWorksTheTangentsOut() {
        RichCurve curve = new RichCurve();
        key(curve, 0, 0, RichCurveInterpMode.CUBIC, RichCurveTangentMode.AUTO);
        RichCurveKey middle = key(curve, 1, 1, RichCurveInterpMode.CUBIC, RichCurveTangentMode.USER);
        middle.tangentWeightMode = RichCurveTangentWeightMode.WEIGHTED_BOTH;
        middle.arriveTangent = 9;
        middle.leaveTangent = 9;
        key(curve, 2, 3, RichCurveInterpMode.CUBIC, RichCurveTangentMode.AUTO);
        model(curve)
                .setKeyAttributes(
                        List.of(middle),
                        List.of(new CurveEditorModel.KeyAttributes().tangentMode(RichCurveTangentMode.AUTO)));
        assertEquals(RichCurveTangentWeightMode.WEIGHTED_NONE, middle.tangentWeightMode);
        // ((1 − 0) + (3 − 1)) / (2 − 0)
        assertEquals(1.5f, middle.arriveTangent, EPS);
        assertEquals(1.5f, middle.leaveTangent, EPS);

        RichCurve lines = new RichCurve();
        lines.addKey(0, 0);
        RichCurveKey turned = lines.addKey(1, 2);
        lines.addKey(2, 0);
        model(lines)
                .setKeyAttributes(
                        List.of(turned),
                        List.of(new CurveEditorModel.KeyAttributes().interp(RichCurveInterpMode.CUBIC)));
        assertEquals(0f, turned.leaveTangent, EPS, "made cubic, still Auto: ((2 − 0) + (0 − 2)) / 2");
        lines.key(0).leaveTangent = 7;
        model(lines).setKeyAttributes(List.of(turned), List.of(new CurveEditorModel.KeyAttributes().arrive(4)));
        assertEquals(RichCurveTangentMode.USER, turned.tangentMode);
        assertEquals(4f, turned.leaveTangent);
        assertEquals(
                7f,
                lines.key(0).leaveTangent,
                "no interpolation or mode given: nothing worked out again (a pass would flatten the first key's)");
    }

    @Test
    void oneSetOfAttributesGoesToEveryKeyAndAReadOnlyCurveTakesNone() {
        RichCurve curve = new RichCurve();
        RichCurveKey a = curve.addKey(0, 0);
        RichCurveKey b = curve.addKey(1, 1);
        model(curve)
                .setKeyAttributes(
                        List.of(a, b),
                        List.of(new CurveEditorModel.KeyAttributes().interp(RichCurveInterpMode.CONSTANT)));
        assertEquals(RichCurveInterpMode.CONSTANT, a.interpMode);
        assertEquals(RichCurveInterpMode.CONSTANT, b.interpMode);

        CurveEditorModel locked = new CurveEditorModel(curve, () -> true);
        locked.setKeyAttributes(
                List.of(a), List.of(new CurveEditorModel.KeyAttributes().interp(RichCurveInterpMode.LINEAR)));
        locked.setKeyPositions(List.of(b), List.of(new float[] {5, 5}));
        assertEquals(RichCurveInterpMode.CONSTANT, a.interpMode);
        assertEquals(1f, b.time);
        assertEquals(1f, b.value);
    }

    // ------------------------------------------------------------------------------------------------------ keys

    @Test
    void addingAtExactlyAKeysTimeReusesItAndAHairApartAddsAnother() {
        RichCurve curve = new RichCurve();
        RichCurveKey existing = curve.addKey(1, 1);
        CurveEditorModel model = model(curve);
        List<RichCurveKey> added = model.addKeys(
                List.of(new float[] {1, 5}),
                List.of(new CurveEditorModel.KeyAttributes()
                        .interp(RichCurveInterpMode.CUBIC)
                        .tangentMode(RichCurveTangentMode.AUTO)));
        assertSame(existing, added.getFirst(), "Unreal's UpdateOrAddKey with no tolerance: the same key");
        assertEquals(5f, existing.value);
        assertEquals(RichCurveInterpMode.CUBIC, existing.interpMode);
        List<RichCurveKey> apart =
                model.addKeys(List.of(new float[] {1.00001f, 2}), List.of(new CurveEditorModel.KeyAttributes()));
        assertNotSame(existing, apart.getFirst());
        assertEquals(2, curve.numKeys());
    }

    @Test
    void removingTheLastKeyLeavesTheValueItHadAtTheTimeGivenAsTheDefault() {
        RichCurve curve = new RichCurve();
        RichCurveKey a = curve.addKey(0, 0);
        RichCurveKey b = curve.addKey(2, 2);
        CurveEditorModel model = model(curve);
        model.removeKeys(List.of(b), 1.0f);
        assertEquals(RichCurve.UNSET, curve.defaultValue, "a key left: the default untouched");
        curve.addKey(2, 2);
        model.removeKeys(List.of(a, curve.key(1)), 1.0f);
        assertEquals(0, curve.numKeys());
        assertEquals(1f, curve.defaultValue, EPS, "the value at 1 before the keys went");
    }

    @Test
    void movingAKeyKeepsItSortsItAndWorksTheTangentsOutOnce() {
        RichCurve curve = new RichCurve();
        RichCurveKey first = key(curve, 0, 0, RichCurveInterpMode.CUBIC, RichCurveTangentMode.AUTO);
        RichCurveKey moved = key(curve, 1, 1, RichCurveInterpMode.CUBIC, RichCurveTangentMode.AUTO);
        RichCurveKey other = key(curve, 2, 0, RichCurveInterpMode.CUBIC, RichCurveTangentMode.AUTO);
        model(curve).setKeyPositions(List.of(moved), List.of(new float[] {3, 2}));
        assertEquals(List.of(first, other, moved), curve.keys());
        assertEquals(3f, moved.time);
        assertEquals(2f, moved.value);
        // the middle key now: ((0 − 0) + (2 − 0)) / (3 − 0); the last one arrives flat
        assertEquals(2f / 3f, other.leaveTangent, EPS);
        assertEquals(0f, moved.arriveTangent);
        assertEquals(0f, first.leaveTangent);
    }

    // ------------------------------------------------------------------------------------------------------ a new
    // key's interpolation

    @Test
    void aNewKeyTakesTheInterpolationOfTheKeyBeforeItElseTheFirst() {
        RichCurve curve = new RichCurve();
        CurveEditorModel model = model(curve);
        assertEquals(
                new CurveEditorModel.InterpolationMode(RichCurveInterpMode.LINEAR, RichCurveTangentMode.AUTO),
                model.getInterpolationMode(0, RichCurveInterpMode.LINEAR, RichCurveTangentMode.AUTO),
                "no keys: the defaults");
        key(curve, 1, 0, RichCurveInterpMode.CONSTANT, RichCurveTangentMode.AUTO);
        key(curve, 2, 0, RichCurveInterpMode.CUBIC, RichCurveTangentMode.USER);
        key(curve, 3, 0, RichCurveInterpMode.CUBIC, RichCurveTangentMode.AUTO);
        assertEquals(
                new CurveEditorModel.InterpolationMode(RichCurveInterpMode.CONSTANT, RichCurveTangentMode.SMART_AUTO),
                model.getInterpolationMode(0, RichCurveInterpMode.CUBIC, RichCurveTangentMode.SMART_AUTO),
                "before every key: the first; a Constant key has no mode, so the default's");
        assertEquals(
                new CurveEditorModel.InterpolationMode(RichCurveInterpMode.CUBIC, RichCurveTangentMode.AUTO),
                model.getInterpolationMode(2.5, RichCurveInterpMode.LINEAR, RichCurveTangentMode.AUTO),
                "after a cubic User key: cubic, but User is not carried over");
        assertEquals(
                new CurveEditorModel.InterpolationMode(RichCurveInterpMode.CUBIC, RichCurveTangentMode.SMART_AUTO),
                model.getInterpolationMode(2.5, RichCurveInterpMode.LINEAR, RichCurveTangentMode.SMART_AUTO));
        assertEquals(
                new CurveEditorModel.InterpolationMode(RichCurveInterpMode.CUBIC, RichCurveTangentMode.AUTO),
                model.getInterpolationMode(9, RichCurveInterpMode.LINEAR, RichCurveTangentMode.USER),
                "after a cubic Auto key: its Auto");
        assertEquals(
                new CurveEditorModel.InterpolationMode(RichCurveInterpMode.CONSTANT, RichCurveTangentMode.AUTO),
                model.getInterpolationMode(2, RichCurveInterpMode.LINEAR, RichCurveTangentMode.AUTO),
                "at a key's own time: the key before it");
    }

    // ------------------------------------------------------------------------------------------------------ drawing

    @Test
    void straightLinesAreDrawnThroughTheViewsEdgesAndTheKeysOnly() {
        RichCurve curve = new RichCurve();
        curve.addKey(0, 0);
        curve.addKey(1, 1);
        List<double[]> points = model(curve).drawCurve(-1, 2, 100, 100);
        assertEquals(4, points.size(), "nothing bends: the edges and the two keys");
        assertEquals(-1.0, points.get(0)[0]);
        assertEquals(0.0, points.get(0)[1], "before the first key: its value (Constant)");
        assertEquals(2.0, points.get(3)[0]);
        assertEquals(1.0, points.get(3)[1]);

        RichCurve empty = new RichCurve();
        empty.defaultValue = 0.5f;
        List<double[]> flat = model(empty).drawCurve(0, 1, 100, 100);
        assertEquals(2, flat.size());
        assertEquals(0.5, flat.get(0)[1], "an empty curve is its default all the way");
    }

    @Test
    void aBendingSegmentIsSplitUntilEachPieceIsWithinAPixelOfTheCurve() {
        RichCurve curve = new RichCurve();
        RichCurveKey a = key(curve, 0, 0, RichCurveInterpMode.CUBIC, RichCurveTangentMode.USER);
        a.leaveTangent = 4;
        key(curve, 1, 0, RichCurveInterpMode.CUBIC, RichCurveTangentMode.USER);
        List<double[]> points = model(curve).drawCurve(0, 1, 100, 100);
        assertTrue(points.size() > 4, "a hump is more than its ends");
        for (int i = 1; i < points.size(); i++) {
            assertTrue(points.get(i)[0] >= points.get(i - 1)[0], "in time order");
            assertEquals(curve.eval((float) points.get(i)[0]), points.get(i)[1], 1e-6, "each point is on the curve");
        }
        for (int i = 0; i < points.size() - 1; i++) {
            double[] lower = points.get(i);
            double[] upper = points.get(i + 1);
            if (upper[0] - lower[0] < 0.01) {
                continue;
            }
            for (double alpha : new double[] {0.25, 0.5, 0.6}) {
                double time = lower[0] + alpha * (upper[0] - lower[0]);
                double straight = lower[1] + alpha * (upper[1] - lower[1]);
                assertTrue(
                        Math.abs(curve.eval((float) time) - straight) <= 0.01 + 1e-6,
                        "no piece wider than a pixel is more than a pixel off the curve");
            }
        }
    }
}
