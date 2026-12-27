package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.CurveRowEditor.CurveRef;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.CurveRowEditor.CurveRowUIState;
import java.util.List;
import net.minecraft.network.chat.Component;
import org.joml.Vector2f;
import org.junit.jupiter.api.Test;

/** The value range a curve row's graph shows: zoomed about the cursor, fitted to the curve shown alone. */
class CurveRowRangeTest {

    private static final float EPS = 1e-4f;

    private final ClipDocument document =
            ClipDocument.fromAsset(new Clip("walk", 2f, true, new Track[0], new NotifyEvent[0], null));
    private final CurveRef up = curve("Up", 2f, 2.2f);
    private final CurveRef forward = curve("Forward", -3f, -1f);
    private final CurveRef empty = curve("Empty");
    private final List<CurveRef> curves = List.of(up, forward, empty);

    private CurveRef curve(String name, float... values) {
        ClipDocument.Curve curve = document.addCurve(name, Interpolation.LINEAR);
        for (int i = 0; i < values.length; i++) {
            document.insertKey(curve, i, new float[] {values[i]});
        }
        return new CurveRef(curve, 0, Component.literal(name), CurveRowEditor.FLOAT_COLOR);
    }

    private CurveRowUIState opened() {
        CurveRowUIState state = new CurveRowUIState();
        state.fitRangeOnce(curves);
        return state;
    }

    private static void assertRange(float min, float max, CurveRowUIState state) {
        assertEquals(min, state.rangeMin, EPS, "min");
        assertEquals(max, state.rangeMax, EPS, "max");
    }

    @Test
    void zoomingKeepsTheValueUnderTheCursorInPlace() {
        CurveRowUIState state = new CurveRowUIState();
        state.rangeMin = -4f;
        state.rangeMax = 4f;

        state.zoomRange(2f, 0.5f);
        assertRange(-1f, 3f, state); // 2 was three quarters of the way up, and still is

        state.zoomRange(2f, 2f);
        assertRange(-4f, 4f, state);
    }

    @Test
    void zoomingInStopsBeforeTheRangeCollapses() {
        CurveRowUIState state = new CurveRowUIState();
        for (int i = 0; i < 500; i++) {
            state.zoomRange(0.5f, 1f / 1.1f);
        }
        assertEquals(2e-3f, state.rangeMax - state.rangeMin, 1e-5f);
        assertEquals(0.75f, (0.5f - state.rangeMin) / (state.rangeMax - state.rangeMin), 1e-2f);
    }

    @Test
    void showingOneCurveFitsItAloneAndShowingAllFitsThemAgain() {
        CurveRowUIState state = opened();
        assertRange(-3.52f, 2.72f, state);

        state.solo(0, curves);
        assertRange(1.95f, 2.25f, state);
        state.solo(1, curves);
        assertRange(-3.3f, -0.7f, state);

        state.solo(-1, curves);
        assertRange(-3.52f, 2.72f, state);
    }

    @Test
    void theCollapsedLaneKeepsEveryCurveInRangeWhileOneIsShownAlone() {
        CurveRowUIState state = opened();
        Vector2f all = state.laneRange(curves);
        assertEquals(-3.52f, all.x, EPS);
        assertEquals(2.72f, all.y, EPS);

        state.solo(0, curves);
        assertEquals(all, state.laneRange(curves));

        state.solo(-1, curves);
        state.zoomRange(0f, 0.5f);
        assertEquals(new Vector2f(state.rangeMin, state.rangeMax), state.laneRange(curves));
    }

    @Test
    void showingWhatIsAlreadyShownKeepsTheAuthorsZoom() {
        CurveRowUIState state = opened();
        state.zoomRange(0f, 0.5f);
        state.solo(-1, curves);
        assertRange(-1.76f, 1.36f, state);
    }

    @Test
    void aCurveWithNoKeysLeavesTheRangeAlone() {
        CurveRowUIState state = opened();
        state.solo(2, curves);
        assertEquals(2, state.soloCurve);
        assertRange(-3.52f, 2.72f, state);
    }
}
