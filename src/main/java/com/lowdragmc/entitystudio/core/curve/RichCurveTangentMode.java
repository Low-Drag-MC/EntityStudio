package com.lowdragmc.entitystudio.core.curve;

/**
 * <b>How a cubic key's tangents are set</b> — Unreal's {@code ERichCurveTangentMode} ({@code RichCurve.h:13-27}), in its
 * order (the ordinals are what is saved).
 */
public enum RichCurveTangentMode {
    /** Worked out from the neighbours by {@link RichCurve#autoSetTangents}; arrive and leave the same. */
    AUTO,
    /** Set by hand, arrive and leave locked together. */
    USER,
    /** Set by hand, arrive and leave apart. */
    BREAK,
    /** Hidden in Unreal's editors; nothing reads it apart from as "not Auto". */
    NONE,
    /**
     * Unreal's "Smart Auto": a rich curve keeps it but never works it out — {@code AutoSetTangents} tests only Auto
     * ({@code RichCurve.cpp:698, 709, 728}), and Unreal's curve editor leaves it out ("FRichCurve doesn't support it",
     * {@code CurveEditor.cpp:156-165}); only Sequencer's channels do. So a Smart Auto key keeps the tangents it has, as User.
     */
    SMART_AUTO
}
