package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;

/**
 * <b>The angle maths an author works in degrees</b> — the part of Unreal's {@code UKismetMathLibrary} KilaGraph's own
 * math nodes, which take radians, leave out: every angle an animation or a script touches — a yaw, a lean, an aim — is
 * in degrees, and a node that silently wanted radians is a bug report that reads "my character turns the wrong
 * amount". Filed beside KilaGraph's math nodes.
 */
@ScriptClass(category = "math", threadSafe = true)
public final class MathLibrary {

    private MathLibrary() {
    }

    /**
     * The sine of an angle in degrees — Unreal's {@code Sin (Degrees)}.
     *
     * @param degrees the angle
     */
    @ScriptCallable(pure = true, keywords = {"sin", "sine", "deg sin"})
    public static float degSin(float degrees) {
        return (float) Math.sin(Math.toRadians(degrees));
    }

    /**
     * The cosine of an angle in degrees — Unreal's {@code Cos (Degrees)}.
     *
     * @param degrees the angle
     */
    @ScriptCallable(pure = true, keywords = {"cos", "cosine", "deg cos"})
    public static float degCos(float degrees) {
        return (float) Math.cos(Math.toRadians(degrees));
    }

    /**
     * The tangent of an angle in degrees — Unreal's {@code Tan (Degrees)}.
     *
     * @param degrees the angle
     */
    @ScriptCallable(pure = true, keywords = {"tan", "tangent", "deg tan"})
    public static float degTan(float degrees) {
        return (float) Math.tan(Math.toRadians(degrees));
    }

    /**
     * The angle, in degrees, whose sine this is — Unreal's {@code Asin (Degrees)}: from -90 to 90.
     *
     * @param value the sine, from -1 to 1
     */
    @ScriptCallable(pure = true, keywords = {"asin", "arcsine", "deg asin"})
    public static float degAsin(float value) {
        return (float) Math.toDegrees(Math.asin(Math.max(-1f, Math.min(1f, value))));
    }

    /**
     * The angle, in degrees, whose cosine this is — Unreal's {@code Acos (Degrees)}: from 0 to 180.
     *
     * @param value the cosine, from -1 to 1
     */
    @ScriptCallable(pure = true, keywords = {"acos", "arccosine", "deg acos"})
    public static float degAcos(float value) {
        return (float) Math.toDegrees(Math.acos(Math.max(-1f, Math.min(1f, value))));
    }

    /**
     * The angle, in degrees, whose tangent this is — Unreal's {@code Atan (Degrees)}: from -90 to 90.
     *
     * @param value the tangent
     */
    @ScriptCallable(pure = true, keywords = {"atan", "arctangent", "deg atan"})
    public static float degAtan(float value) {
        return (float) Math.toDegrees(Math.atan(value));
    }

    /**
     * The angle, in degrees, of the point (x, y) about the origin — Unreal's {@code Atan2 (Degrees)}: from -180 to 180,
     * the whole circle Atan cannot tell apart.
     *
     * @param y the point's y
     * @param x the point's x
     */
    @ScriptCallable(pure = true, keywords = {"atan2", "angle of", "deg atan2"})
    public static float degAtan2(float y, float x) {
        return (float) Math.toDegrees(Math.atan2(y, x));
    }

    /**
     * An angle folded into (-180, 180] — Unreal's {@code NormalizeAxis}: the only way a difference of two yaws stays
     * meaningful, however many turns apart they were.
     *
     * @param angle degrees
     */
    @ScriptCallable(pure = true, keywords = {"wrap degrees", "wrap angle", "normalize angle"})
    public static float normalizeAxis(float angle) {
        float folded = clampAxis(angle);
        return folded > 180f ? folded - 360f : folded;
    }

    /**
     * An angle folded into [0, 360) — Unreal's {@code ClampAxis}.
     *
     * @param angle degrees
     */
    @ScriptCallable(pure = true, keywords = {"wrap degrees", "wrap angle"})
    public static float clampAxis(float angle) {
        float folded = angle % 360f;
        return folded < 0f ? folded + 360f : folded;
    }
}
