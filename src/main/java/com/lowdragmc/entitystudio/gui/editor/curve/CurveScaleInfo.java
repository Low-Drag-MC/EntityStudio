package com.lowdragmc.entitystudio.gui.editor.curve;

/**
 * <b>A curve view's range on a widget</b> — Unreal's {@code FTrackScaleInfo} ({@code SCurveEditor.h:43-111}): time to local x
 * and value to local y (up is more), and back. A range with no width maps everything to the left (or top) edge.
 */
final class CurveScaleInfo {

    final float viewMinInput;
    final float viewMaxInput;
    final float viewInputRange;
    final float pixelsPerInput;
    final float viewMinOutput;
    final float viewMaxOutput;
    final float viewOutputRange;
    final float pixelsPerOutput;
    final float width;
    final float height;

    CurveScaleInfo(
            float viewMinInput,
            float viewMaxInput,
            float viewMinOutput,
            float viewMaxOutput,
            float width,
            float height) {
        this.width = width;
        this.height = height;
        this.viewMinInput = viewMinInput;
        this.viewMaxInput = viewMaxInput;
        this.viewInputRange = viewMaxInput - viewMinInput;
        this.pixelsPerInput = viewInputRange > 0.f ? (width / viewInputRange) : 0.f;
        this.viewMinOutput = viewMinOutput;
        this.viewMaxOutput = viewMaxOutput;
        this.viewOutputRange = viewMaxOutput - viewMinOutput;
        this.pixelsPerOutput = viewOutputRange > 0.f ? (height / viewOutputRange) : 0.f;
    }

    float localXToInput(float screenX) {
        return pixelsPerInput != 0.0f ? (screenX / pixelsPerInput) + viewMinInput : 0.0f;
    }

    float inputToLocalX(float input) {
        return (input - viewMinInput) * pixelsPerInput;
    }

    float localYToOutput(float screenY) {
        return pixelsPerOutput != 0.0f ? (viewOutputRange + viewMinOutput) - (screenY / pixelsPerOutput) : 0.0f;
    }

    float outputToLocalY(float output) {
        return (viewOutputRange - (output - viewMinOutput)) * pixelsPerOutput;
    }
}
