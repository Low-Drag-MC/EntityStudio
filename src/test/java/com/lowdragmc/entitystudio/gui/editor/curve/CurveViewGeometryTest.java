package com.lowdragmc.entitystudio.gui.editor.curve;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveInterpMode;
import com.lowdragmc.entitystudio.core.curve.RichCurveKey;
import com.lowdragmc.entitystudio.core.curve.RichCurveTangentMode;
import com.lowdragmc.entitystudio.core.curve.RichCurveTangentWeightMode;
import java.util.List;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;

/**
 * The curve asset editor's plot without its widget ({@link CurveViewGeometry}, doc 52 research {@code ue-curve-editor.md} §1.2,
 * §2, §3): Unreal's screen space, where handles are drawn, how a dragged handle becomes a tangent and a weight, the axis lock,
 * hit testing, the marquee's search, fitting and the colours. Expected values worked out from Unreal's code.
 */
class CurveViewGeometryTest {

    private static final double EPS = 1e-6;

    /** 100 pixels a second and 100 a unit, 0 … 2 by 0 … 2 on 200 × 200. */
    private static CurveViewGeometry.Space square() {
        return new CurveViewGeometry.Space(0, 2, 0, 2, 200, 200);
    }

    private static CurveEditor editor(RichCurve curve) {
        return new CurveEditor(curve, new CurveEditor.Host() {
            @Override
            public String curveName() {
                return "Curve";
            }

            @Override
            public boolean canEdit() {
                return true;
            }

            @Override
            public void beginChange() {}

            @Override
            public void endChange(Component name) {}
        });
    }

    // ------------------------------------------------------------------------------------------------------ screen
    // space

    @Test
    void screenSpaceMapsTimeRightAndValueUpAndRepairsAnEmptyRange() {
        CurveViewGeometry.Space space = square();
        assertEquals(100, space.pixelsPerInput(), EPS);
        assertEquals(50, space.secondsToScreen(0.5), EPS);
        assertEquals(150, space.valueToScreen(0.5), EPS, "value up, pixels down");
        assertEquals(0.5, space.screenToValue(150), EPS);
        assertEquals(1.25, space.screenToSeconds(125), EPS);
        CurveViewGeometry.Space empty = new CurveViewGeometry.Space(3, 3, 1, 0, 0, 0);
        assertEquals(3 + 1e-4, empty.inputMax, 1e-12, "an empty time range: a ten-thousandth");
        assertEquals(2, empty.outputMax, 1e-12, "an empty or upside-down value range: one");
        assertEquals(1, empty.width, "never under a pixel");
    }

    @Test
    void fittingPadsByFiftyPixelsOfTheHeightAndCentresASingleValue() {
        double[] padded = CurveViewGeometry.framedRange(0, 1, 2.1, 200);
        assertEquals(-0.25, padded[0], EPS, "50 / 200 of the range each side");
        assertEquals(1.25, padded[1], EPS);
        double[] capped = CurveViewGeometry.framedRange(0, 1, 2.1, 50);
        assertEquals(-0.5, capped[0], EPS, "never more than half");
        double[] single = CurveViewGeometry.framedRange(3, 3, 2.1, 200);
        assertEquals(1.95, single[0], EPS, "one value: the zoom kept, centred on it");
        assertEquals(4.05, single[1], EPS);
        double[] unknownHeight = CurveViewGeometry.framedRange(0, 1, 2.1, 0);
        assertEquals(-0.1, unknownHeight[0], EPS, "no height yet: a tenth");
    }

    // ------------------------------------------------------------------------------------------------------ handles

    @Test
    void aPlainHandleIsSixtyPixelsAlongTheTangentAndAWeightedOneAtItsControlPoint() {
        double[] leave = CurveViewGeometry.vectorFromSlopeAndLength(-1, 60);
        assertEquals(60 / Math.sqrt(2), leave[0], 1e-4);
        assertEquals(-60 / Math.sqrt(2), leave[1], 1e-4, "a climbing tangent points up the screen");
        double[] arrive = CurveViewGeometry.vectorFromSlopeAndLength(-1, -60);
        assertEquals(-60 / Math.sqrt(2), arrive[0], 1e-4);
        assertEquals(60 / Math.sqrt(2), arrive[1], 1e-4);

        CurveViewGeometry.Space space = square();
        double[] control = CurveViewGeometry.tangentOffset(space, 1, 0.5f);
        assertEquals(0.5 / Math.sqrt(2) * 100, control[0], 1e-4, "half a unit along 45°, 100 px a unit");
        assertEquals(-0.5 / Math.sqrt(2) * 100, control[1], 1e-4);
        float[] back = CurveViewGeometry.tangentAndWeightFromOffset(space, control[0], control[1]);
        assertEquals(1f, back[0], 1e-5f);
        assertEquals(0.5f, back[1], 1e-5f);
    }

    @Test
    void handlesAreDrawnForSelectedKeysOnlyByDefaultAndOnlyTheSidesAKeyHas() {
        RichCurve curve = new RichCurve();
        RichCurveKey linear = curve.addKey(0, 0);
        RichCurveKey cubic = curve.addKey(1, 1);
        cubic.interpMode = RichCurveInterpMode.CUBIC;
        cubic.tangentMode = RichCurveTangentMode.USER;
        cubic.leaveTangent = 1;
        RichCurveKey after = curve.addKey(2, 0);
        RichCurveKey weighted = curve.addKey(3, 1);
        weighted.interpMode = RichCurveInterpMode.CUBIC;
        weighted.tangentMode = RichCurveTangentMode.USER;
        weighted.tangentWeightMode = RichCurveTangentWeightMode.WEIGHTED_ARRIVE;
        weighted.arriveTangent = 0;
        weighted.arriveTangentWeight = 0.5f;
        CurveEditor editor = editor(curve);
        CurveViewGeometry.Space space = new CurveViewGeometry.Space(0, 4, 0, 4, 400, 400);
        CurveViewGeometry.DrawParams none =
                CurveViewGeometry.drawParams(editor, space, CurveEditorSettings.TangentVisibility.SELECTED_KEYS);
        assertEquals(4, none.points().size(), "nothing selected: keys only");

        CurveViewGeometry.DrawParams all =
                CurveViewGeometry.drawParams(editor, space, CurveEditorSettings.TangentVisibility.ALL_TANGENTS);
        assertEquals(1, count(all, linear), "a Linear key after nothing cubic: no handle");
        assertEquals(3, count(all, cubic), "a cubic key: both handles");
        assertEquals(2, count(all, after), "the key after a cubic one: an arriving handle");
        assertEquals(3, count(all, weighted));
        CurveViewGeometry.Point leave = point(all, cubic, CurveEditorSelection.LEAVE);
        assertEquals(100 + 60 / Math.sqrt(2), leave.x(), 1e-3, "60 px out at 45°");
        assertEquals(300 - 60 / Math.sqrt(2), leave.y(), 1e-3);
        assertEquals(-60 / Math.sqrt(2), leave.lineX(), 1e-3, "the line runs back to the key");
        CurveViewGeometry.Point arrive = point(all, weighted, CurveEditorSelection.ARRIVE);
        assertEquals(300 - 50, arrive.x(), 1e-3, "weighted: half a second back, flat");
        CurveViewGeometry.Point plainLeave = point(all, weighted, CurveEditorSelection.LEAVE);
        assertEquals(300 + 60, plainLeave.x(), 1e-3, "the leaving side is not weighted: 60 px");

        editor.selectAdd(after, CurveEditorSelection.KEY);
        assertEquals(
                5,
                CurveViewGeometry.drawParams(editor, space, CurveEditorSettings.TangentVisibility.SELECTED_KEYS)
                        .points()
                        .size(),
                "a selected key's handles shown");
        assertEquals(
                8,
                CurveViewGeometry.drawParams(editor, space, CurveEditorSettings.TangentVisibility.USER_TANGENTS)
                        .points()
                        .size(),
                "the two User keys' handles shown, not the selected Linear one's");
    }

    private static long count(CurveViewGeometry.DrawParams params, RichCurveKey key) {
        return params.points().stream().filter(point -> point.key() == key).count();
    }

    private static CurveViewGeometry.Point point(CurveViewGeometry.DrawParams params, RichCurveKey key, int type) {
        return params.points().stream()
                .filter(point -> point.key() == key && point.type() == type)
                .findFirst()
                .orElseThrow();
    }

    // ------------------------------------------------------------------------------------------------------ tangent
    // drags

    @Test
    void draggingAPlainHandleTurnsItAndNeverPastTheKey() {
        RichCurveKey key = new RichCurveKey(1, 1);
        CurveEditorModel.KeyAttributes initial =
                new CurveEditorModel.KeyAttributes().arrive(0).leave(0);
        CurveViewGeometry.Space space = square();
        CurveViewGeometry.TangentSolver leave =
                new CurveViewGeometry.TangentSolver(key, CurveEditorSelection.LEAVE, initial);
        leave.process(space, 0, -60, false, false);
        assertEquals(1f, leave.result.leaveTangent, 1e-6f, "(60, 0) dragged 60 up: 45°");
        assertNull(leave.result.arriveTangent, "only the selected side");
        leave.process(space, -100, -60, false, false);
        assertEquals(60f, leave.result.leaveTangent, 1e-4f, "dragged past the key: held a pixel this side, 60 up");

        CurveViewGeometry.TangentSolver arrive =
                new CurveViewGeometry.TangentSolver(key, CurveEditorSelection.ARRIVE, initial);
        arrive.process(space, 0, 60, false, false);
        assertEquals(1f, arrive.result.arriveTangent, 1e-6f, "(-60, 0) dragged 60 down: climbing into the key");
    }

    @Test
    void draggingAWeightedHandleMovesItsControlPointShiftOnlyItsLengthCtrlShiftOnlyItsAngle() {
        RichCurveKey key = new RichCurveKey(1, 1);
        CurveEditorModel.KeyAttributes initial = new CurveEditorModel.KeyAttributes()
                .leave(0)
                .leaveWeight(0.5f)
                .weightMode(RichCurveTangentWeightMode.WEIGHTED_BOTH);
        CurveViewGeometry.Space space = square();
        CurveViewGeometry.TangentSolver free =
                new CurveViewGeometry.TangentSolver(key, CurveEditorSelection.LEAVE, initial);
        free.process(space, 0, -50, false, false);
        // (50, 0) moved 50 up: (50, -50) px = (0.5, 0.5) units
        assertEquals(1f, free.result.leaveTangent, 1e-5f);
        assertEquals((float) Math.sqrt(0.5), free.result.leaveTangentWeight, 1e-5f);

        CurveViewGeometry.TangentSolver length =
                new CurveViewGeometry.TangentSolver(key, CurveEditorSelection.LEAVE, initial);
        length.process(space, 30, -40, true, false);
        assertEquals(0f, length.result.leaveTangent, 1e-6f, "Shift: the direction kept");
        assertEquals(0.8f, length.result.leaveTangentWeight, 1e-5f, "projected: 50 + 30 px");

        CurveViewGeometry.TangentSolver angle =
                new CurveViewGeometry.TangentSolver(key, CurveEditorSelection.LEAVE, initial);
        angle.process(space, 0, -50, true, true);
        assertEquals(1f, angle.result.leaveTangent, 1e-5f, "Ctrl+Shift: turned to 45°");
        assertEquals(0.5f, angle.result.leaveTangentWeight, 1e-5f, "its length kept");
    }

    // ------------------------------------------------------------------------------------------------------ axis lock

    @Test
    void shiftLocksTheDragToTheAxisItFirstMovesAlongAndTheSettingLocksItOtherwise() {
        CurveViewGeometry.AxisSnapState state = new CurveViewGeometry.AxisSnapState();
        double[] free = state.snappedPosition(0, 0, 0, 0, 10, 4, false, CurveEditorSettings.AxisSnap.NONE);
        assertEquals(10, free[0]);
        assertEquals(4, free[1]);
        double[] locked = state.snappedPosition(0, 0, 10, 4, 15, 6, true, CurveEditorSettings.AxisSnap.NONE);
        assertEquals(15, locked[0]);
        assertEquals(0, locked[1], "moved more across than up since Shift: the time axis, the whole travel");
        double[] still = state.snappedPosition(0, 0, 15, 6, 16, 40, true, CurveEditorSettings.AxisSnap.NONE);
        assertEquals(0, still[1], "the lock holds while Shift is down");
        double[] released = state.snappedPosition(0, 0, 16, 40, 16, 40, false, CurveEditorSettings.AxisSnap.Y);
        assertEquals(0, released[0], "Y Only from the setting");
        assertEquals(40, released[1]);
    }

    // ------------------------------------------------------------------------------------------------------ hit tests

    @Test
    void aPointIsHitWithinItsSizeAndFourPixelsTheNearestWinning() {
        RichCurveKey a = new RichCurveKey(0, 0);
        RichCurveKey b = new RichCurveKey(1, 0);
        CurveViewGeometry.DrawParams params = new CurveViewGeometry.DrawParams(
                List.of(),
                List.of(
                        new CurveViewGeometry.Point(a, CurveEditorSelection.KEY, 100, 100, 11, 0, 0),
                        new CurveViewGeometry.Point(b, CurveEditorSelection.KEY, 110, 100, 11, 0, 0)));
        assertSame(a, CurveViewGeometry.hitPoint(params, 103, 100).key());
        assertSame(b, CurveViewGeometry.hitPoint(params, 106, 100).key());
        assertSame(b, CurveViewGeometry.hitPoint(params, 105, 100).key(), "as near both: the later");
        assertNotNull(CurveViewGeometry.hitPoint(params, 100, 107.5), "half of 11 + 4");
        assertNull(CurveViewGeometry.hitPoint(params, 100, 107.6));
    }

    @Test
    void theCurveIsNearWithinFivePixelsOfItsLineThroughTheMouse() {
        RichCurve curve = new RichCurve();
        curve.addKey(0, 0);
        curve.addKey(2, 2);
        CurveViewGeometry.Space space = square();
        CurveViewGeometry.DrawParams params = new CurveViewGeometry.DrawParams(List.of(), List.of());
        assertTrue(CurveViewGeometry.isCurveNear(curve, space, params, 100, 100), "on the diagonal");
        assertTrue(CurveViewGeometry.isCurveNear(curve, space, params, 103, 100), "3/√2 px off it");
        assertFalse(CurveViewGeometry.isCurveNear(curve, space, params, 108, 100), "8/√2 px off it");
    }

    @Test
    void aMarqueeTakesThePointsItMeetsElseEveryKeyOfACurveItCrosses() {
        RichCurve curve = new RichCurve();
        RichCurveKey a = curve.addKey(0, 0);
        RichCurveKey b = curve.addKey(2, 2);
        CurveViewGeometry.DrawParams params = new CurveViewGeometry.DrawParams(
                List.of(new double[] {0, 200}, new double[] {200, 0}),
                List.of(
                        new CurveViewGeometry.Point(a, CurveEditorSelection.KEY, 0, 200, 11, 0, 0),
                        new CurveViewGeometry.Point(b, CurveEditorSelection.KEY, 200, 0, 11, 0, 0),
                        new CurveViewGeometry.Point(b, CurveEditorSelection.ARRIVE, 160, 0, 9, 40, 0)));
        List<CurveEditorSelection.Handle> points =
                CurveViewGeometry.pointsThenCurveWithin(curve, params, 195, -5, 205, 5);
        assertEquals(
                List.of(
                        new CurveEditorSelection.Handle(b, CurveEditorSelection.KEY),
                        new CurveEditorSelection.Handle(b, CurveEditorSelection.ARRIVE)),
                points,
                "the key, and its handle whose line ends in it");
        assertEquals(
                List.of(new CurveEditorSelection.Handle(b, CurveEditorSelection.ARRIVE)),
                CurveViewGeometry.pointsThenCurveWithin(curve, params, 175, -3, 185, 3),
                "a handle's line counts");
        assertEquals(
                List.of(
                        new CurveEditorSelection.Handle(a, CurveEditorSelection.KEY),
                        new CurveEditorSelection.Handle(b, CurveEditorSelection.KEY)),
                CurveViewGeometry.pointsThenCurveWithin(curve, params, 90, 90, 110, 110),
                "only the line: all its keys");
        assertTrue(CurveViewGeometry.pointsThenCurveWithin(curve, params, 10, 10, 20, 20)
                .isEmpty());
    }

    @Test
    void aSegmentMeetsARectangleCrossingItEndingInItOrTouchingItsEdge() {
        assertTrue(CurveViewGeometry.segmentHitsRect(-10, 5, 30, 5, 0, 0, 10, 10), "straight through");
        assertTrue(CurveViewGeometry.segmentHitsRect(5, 5, 6, 6, 0, 0, 10, 10), "inside");
        assertTrue(CurveViewGeometry.segmentHitsRect(10, -5, 10, 15, 0, 0, 10, 10), "along an edge");
        assertFalse(CurveViewGeometry.segmentHitsRect(11, -5, 11, 15, 0, 0, 10, 10));
        assertFalse(CurveViewGeometry.segmentHitsRect(-10, 30, 30, 11, 0, 0, 10, 10), "past a corner");
    }

    // ------------------------------------------------------------------------------------------------------ colours

    @Test
    void theCurveIsUnrealsGreyItsKeysTwiceAsBrightAndALockedCurveFaded() {
        float[] grey = CurveViewGeometry.curveColor("My Curve", true);
        assertEquals(0xFF7C7C7C, CurveViewGeometry.toSrgb(grey), "(0.2, 0.2, 0.2) linear");
        assertEquals(0xFFAAAAAA, CurveViewGeometry.pointColor(grey), "(0.4, 0.4, 0.4) linear");
        assertEquals(
                0x667C7C7C,
                CurveViewGeometry.toSrgb(CurveViewGeometry.curveColor("My Curve", false)),
                "desaturated 0.6: the grey stays, alpha 0.4");
        assertEquals(0xFFFF3F3F, CurveViewGeometry.toSrgb(CurveViewGeometry.curveColor("X", true)), "(1, 0.05, 0.05)");
        assertEquals(
                0xFFFF0000,
                CurveViewGeometry.pointColor(CurveViewGeometry.curveColor("R", true)),
                "saturated past 1 and twice as bright: clamped red");
    }
}
