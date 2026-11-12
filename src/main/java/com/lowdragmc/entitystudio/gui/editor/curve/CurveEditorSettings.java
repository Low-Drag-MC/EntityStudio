package com.lowdragmc.entitystudio.gui.editor.curve;

import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;

/**
 * <b>The curve asset editor's per-user settings</b> — Unreal's {@code UCurveEditorSettings} ({@code CurveEditorSettings.cpp:9-32}),
 * the ones that apply to one curve: auto framing, the hover text, the value indicators, which tangent handles show and the
 * axis a key drag is locked to. Kept in the editor's preferences, one set for every curve editor, as Unreal keeps them per user;
 * the snapping toggles, the time-snap rate and the grid spacing are each editor's own and start afresh (Unreal's
 * {@code FCurveEditor} attributes, {@code CurveEditor.cpp:93-95}).
 */
public final class CurveEditorSettings {

    /** Unreal's {@code ECurveEditorTangentVisibility}. */
    public enum TangentVisibility {
        ALL_TANGENTS,
        USER_TANGENTS,
        SELECTED_KEYS,
        NO_TANGENTS
    }

    /** Unreal's {@code ECurveEditorSnapAxis}: none ("Both"), X or Y. */
    public enum AxisSnap {
        NONE,
        X,
        Y
    }

    public static final String AUTO_FRAME = "curve_editor.auto_frame";
    public static final String TOOL_TIPS = "curve_editor.tool_tips";
    public static final String VALUE_INDICATORS = "curve_editor.value_indicators";
    public static final String TANGENT_VISIBILITY = "curve_editor.tangent_visibility";
    public static final String AXIS_SNAP = "curve_editor.axis_snap";

    private CurveEditorSettings() {}

    /** "Auto Frame Curves" — on: the curve is framed when the editor opens. */
    public static boolean autoFrame() {
        return EditorPrefs.flag(AUTO_FRAME, true);
    }

    public static void setAutoFrame(boolean on) {
        EditorPrefs.setFlag(AUTO_FRAME, on);
    }

    /** "Curve Tool Tips" — on: hovering the curve names it and reads it under the mouse. */
    public static boolean toolTips() {
        return EditorPrefs.flag(TOOL_TIPS, true);
    }

    public static void setToolTips(boolean on) {
        EditorPrefs.setFlag(TOOL_TIPS, on);
    }

    /** "Value Indicators" — on: dashed lines at the lowest and highest selected key. */
    public static boolean valueIndicators() {
        return EditorPrefs.flag(VALUE_INDICATORS, true);
    }

    public static void setValueIndicators(boolean on) {
        EditorPrefs.setFlag(VALUE_INDICATORS, on);
    }

    /** Unreal's default: Selected Keys. */
    public static TangentVisibility tangentVisibility() {
        TangentVisibility[] values = TangentVisibility.values();
        int index = (int) EditorPrefs.number(TANGENT_VISIBILITY, TangentVisibility.SELECTED_KEYS.ordinal());
        return index >= 0 && index < values.length ? values[index] : TangentVisibility.SELECTED_KEYS;
    }

    public static void setTangentVisibility(TangentVisibility visibility) {
        EditorPrefs.setNumber(TANGENT_VISIBILITY, visibility.ordinal());
    }

    /** Unreal's default: none — a key drag moves both ways unless Shift locks it. */
    public static AxisSnap axisSnap() {
        AxisSnap[] values = AxisSnap.values();
        int index = (int) EditorPrefs.number(AXIS_SNAP, AxisSnap.NONE.ordinal());
        return index >= 0 && index < values.length ? values[index] : AxisSnap.NONE;
    }

    public static void setAxisSnap(AxisSnap snap) {
        EditorPrefs.setNumber(AXIS_SNAP, snap.ordinal());
    }
}
