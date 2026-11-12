package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.ik.IkMath;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.lowdraglib2.math.HDRColor;
import org.joml.Vector2f;
import org.joml.Vector2fc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * <b>The parts of Unreal's {@code UKismetMathLibrary} KilaGraph's own math nodes leave out</b>, filed beside them:
 * <ul>
 *   <li>the angle maths an author works in degrees — every angle an animation or a script touches, a yaw, a lean, an
 *   aim, is in degrees, and a node that silently wanted radians is a bug report that reads "my character turns the
 *   wrong amount";</li>
 *   <li>the Interp To family ({@code Math|Interpolation}): one step toward a target, from where the caller keeps the
 *   value — stateless, as Unreal's are, so the value lives in a variable the script owns. The ABP's
 *   {@code Interp To} node keeps its own instead (doc 47 §13.5).</li>
 * </ul>
 *
 * <p>The Interp To's target is {@code targetValue}, labelled Target: {@code target} is the pin a member's object comes
 * in on.
 */
@ScriptClass(category = "math", threadSafe = true)
public final class MathLibrary {

    private MathLibrary() {}

    /**
     * The sine of an angle in degrees — Unreal's {@code Sin (Degrees)}.
     *
     * @param degrees the angle
     */
    @ScriptCallable(
            pure = true,
            displayName = "Sin (Degrees)",
            keywords = {"sine", "deg sin"})
    public static float degSin(float degrees) {
        return (float) Math.sin(Math.toRadians(degrees));
    }

    /**
     * The cosine of an angle in degrees — Unreal's {@code Cos (Degrees)}.
     *
     * @param degrees the angle
     */
    @ScriptCallable(
            pure = true,
            displayName = "Cos (Degrees)",
            keywords = {"cosine", "deg cos"})
    public static float degCos(float degrees) {
        return (float) Math.cos(Math.toRadians(degrees));
    }

    /**
     * The tangent of an angle in degrees — Unreal's {@code Tan (Degrees)}.
     *
     * @param degrees the angle
     */
    @ScriptCallable(
            pure = true,
            displayName = "Tan (Degrees)",
            keywords = {"tangent", "deg tan"})
    public static float degTan(float degrees) {
        return (float) Math.tan(Math.toRadians(degrees));
    }

    /**
     * The angle, in degrees, whose sine this is — Unreal's {@code Asin (Degrees)}: from -90 to 90.
     *
     * @param value the sine, from -1 to 1
     */
    @ScriptCallable(
            pure = true,
            displayName = "Asin (Degrees)",
            keywords = {"arcsine", "deg asin"})
    public static float degAsin(float value) {
        return (float) Math.toDegrees(Math.asin(Math.max(-1f, Math.min(1f, value))));
    }

    /**
     * The angle, in degrees, whose cosine this is — Unreal's {@code Acos (Degrees)}: from 0 to 180.
     *
     * @param value the cosine, from -1 to 1
     */
    @ScriptCallable(
            pure = true,
            displayName = "Acos (Degrees)",
            keywords = {"arccosine", "deg acos"})
    public static float degAcos(float value) {
        return (float) Math.toDegrees(Math.acos(Math.max(-1f, Math.min(1f, value))));
    }

    /**
     * The angle, in degrees, whose tangent this is — Unreal's {@code Atan (Degrees)}: from -90 to 90.
     *
     * @param value the tangent
     */
    @ScriptCallable(
            pure = true,
            displayName = "Atan (Degrees)",
            keywords = {"arctangent", "deg atan"})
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
    @ScriptCallable(
            pure = true,
            displayName = "Atan2 (Degrees)",
            keywords = {"angle of", "deg atan2"})
    public static float degAtan2(float y, float x) {
        return (float) Math.toDegrees(Math.atan2(y, x));
    }

    /**
     * An angle folded into (-180, 180] — Unreal's {@code NormalizeAxis}: the only way a difference of two yaws stays
     * meaningful, however many turns apart they were.
     *
     * @param angle degrees
     */
    @ScriptCallable(
            pure = true,
            keywords = {"wrap degrees", "wrap angle", "normalize angle"})
    public static float normalizeAxis(float angle) {
        float folded = clampAxis(angle);
        return folded > 180f ? folded - 360f : folded;
    }

    /**
     * An angle folded into [0, 360) — Unreal's {@code ClampAxis}.
     *
     * @param angle degrees
     */
    @ScriptCallable(
            pure = true,
            keywords = {"wrap degrees", "wrap angle"})
    public static float clampAxis(float angle) {
        float folded = angle % 360f;
        return folded < 0f ? folded + 360f : folded;
    }

    // ---- Interp To: KismetMathLibrary.h:4074-4110, :1161-1174, :1748-1761, :3174 over FMath, UnrealMath.cpp:2562-2722

    /**
     * One step of a number toward a target, a part of the way that is left — Unreal's {@code FInterp To}: it starts
     * fast and eases out. Feed the result back in as Current next time. A speed at or below zero jumps to the target.
     *
     * @param current     the value now
     * @param targetValue the value it is heading for
     * @param deltaTime   seconds since the last step — a Tick's Delta Seconds
     * @param interpSpeed how fast; at or below zero, at once
     * @return the value after this step
     */
    @ScriptCallable(
            pure = true,
            displayName = "FInterp To",
            keywords = {"interp", "ease", "smooth", "approach"})
    public static float fInterpTo(
            float current, @ScriptPin(name = "Target") float targetValue, float deltaTime, float interpSpeed) {
        return IkMath.interpTo(current, targetValue, deltaTime, interpSpeed);
    }

    /**
     * One step of a number toward a target at a constant rate — Unreal's {@code FInterp To Constant}: Interp Speed
     * units a second, arriving without slowing down.
     *
     * @param current     the value now
     * @param targetValue the value it is heading for
     * @param deltaTime   seconds since the last step — a Tick's Delta Seconds
     * @param interpSpeed units a second
     * @return the value after this step
     */
    @ScriptCallable(
            pure = true,
            displayName = "FInterp to Constant",
            keywords = {"interp", "constant", "approach", "move towards"})
    public static float fInterpToConstant(
            float current, @ScriptPin(name = "Target") float targetValue, float deltaTime, float interpSpeed) {
        float distance = targetValue - current;
        if (distance * distance < IkMath.SMALL) {
            return targetValue;
        }
        float step = interpSpeed * deltaTime;
        return current + ueClamp(distance, -step, step);
    }

    /**
     * One step of a vector toward a target, a part of the way that is left — Unreal's {@code VInterp To}: smooth
     * tracking of a position. A speed at or below zero jumps to the target.
     *
     * @param current     the vector now
     * @param targetValue the vector it is heading for
     * @param deltaTime   seconds since the last step — a Tick's Delta Seconds
     * @param interpSpeed how fast; at or below zero, at once
     * @return the vector after this step
     */
    @ScriptCallable(
            pure = true,
            displayName = "VInterp To",
            keywords = {"interp", "ease", "smooth", "position"})
    public static Vector3f vInterpTo(
            Vector3fc current, @ScriptPin(name = "Target") Vector3fc targetValue, float deltaTime, float interpSpeed) {
        if (interpSpeed <= 0f || targetValue.distanceSquared(current) < IkMath.KINDA_SMALL) {
            return new Vector3f(targetValue);
        }
        return current.lerp(targetValue, clamp01(deltaTime * interpSpeed), new Vector3f());
    }

    /**
     * One step of a vector toward a target at a constant rate — Unreal's {@code VInterp To Constant}: Interp Speed
     * blocks a second along the straight line, arriving without slowing down.
     *
     * @param current     the vector now
     * @param targetValue the vector it is heading for
     * @param deltaTime   seconds since the last step — a Tick's Delta Seconds
     * @param interpSpeed blocks a second
     * @return the vector after this step
     */
    @ScriptCallable(
            pure = true,
            displayName = "VInterp to Constant",
            keywords = {"interp", "constant", "position", "move towards"})
    public static Vector3f vInterpToConstant(
            Vector3fc current, @ScriptPin(name = "Target") Vector3fc targetValue, float deltaTime, float interpSpeed) {
        Vector3f delta = targetValue.sub(current, new Vector3f());
        float distance = delta.length();
        float maxStep = interpSpeed * deltaTime;
        if (distance > maxStep) {
            return maxStep > 0f ? delta.div(distance).mul(maxStep).add(current) : new Vector3f(current);
        }
        return new Vector3f(targetValue);
    }

    /**
     * One step of a 2D vector toward a target, a part of the way that is left — Unreal's {@code Vector2D Interp To}.
     *
     * @param current     the vector now
     * @param targetValue the vector it is heading for
     * @param deltaTime   seconds since the last step — a Tick's Delta Seconds
     * @param interpSpeed how fast; at or below zero, at once
     * @return the vector after this step
     */
    @ScriptCallable(
            pure = true,
            displayName = "Vector2D Interp To",
            keywords = {"interp", "ease", "smooth", "2d"})
    public static Vector2f vector2DInterpTo(
            Vector2fc current, @ScriptPin(name = "Target") Vector2fc targetValue, float deltaTime, float interpSpeed) {
        if (interpSpeed <= 0f || targetValue.distanceSquared(current) < IkMath.KINDA_SMALL) {
            return new Vector2f(targetValue);
        }
        return current.lerp(targetValue, clamp01(deltaTime * interpSpeed), new Vector2f());
    }

    /**
     * One step of a 2D vector toward a target at a constant rate — Unreal's {@code Vector2D Interp To Constant}.
     *
     * @param current     the vector now
     * @param targetValue the vector it is heading for
     * @param deltaTime   seconds since the last step — a Tick's Delta Seconds
     * @param interpSpeed units a second
     * @return the vector after this step
     */
    @ScriptCallable(
            pure = true,
            displayName = "Vector2D Interp to Constant",
            keywords = {"interp", "constant", "2d", "move towards"})
    public static Vector2f vector2DInterpToConstant(
            Vector2fc current, @ScriptPin(name = "Target") Vector2fc targetValue, float deltaTime, float interpSpeed) {
        Vector2f delta = targetValue.sub(current, new Vector2f());
        float distance = delta.length();
        float maxStep = interpSpeed * deltaTime;
        if (distance > maxStep) {
            return maxStep > 0f ? delta.div(distance).mul(maxStep).add(current) : new Vector2f(current);
        }
        return new Vector2f(targetValue);
    }

    /**
     * One step of a rotation toward a target, a part of the way that is left — Unreal's {@code RInterp To}: each of
     * pitch, yaw and roll (degrees, x y z) the short way round, the result folded into (-180, 180]. No time passed, or
     * already there: Current as it is; a speed at or below zero jumps to the target.
     *
     * @param current     the rotation now
     * @param targetValue the rotation it is heading for
     * @param deltaTime   seconds since the last step — a Tick's Delta Seconds
     * @param interpSpeed how fast; at or below zero, at once
     * @return the rotation after this step
     */
    @ScriptCallable(
            pure = true,
            displayName = "RInterp To",
            keywords = {"interp", "ease", "smooth", "rotation", "rotate"})
    public static Vector3f rInterpTo(
            Vector3fc current, @ScriptPin(name = "Target") Vector3fc targetValue, float deltaTime, float interpSpeed) {
        if (deltaTime == 0f || same(current, targetValue)) {
            return new Vector3f(current);
        }
        if (interpSpeed <= 0f) {
            return new Vector3f(targetValue);
        }
        Vector3f delta = shortWay(current, targetValue);
        // FRotator::IsNearlyZero (Rotator.h:618-630): each axis within KINDA_SMALL_NUMBER
        if (Math.abs(delta.x) <= IkMath.KINDA_SMALL
                && Math.abs(delta.y) <= IkMath.KINDA_SMALL
                && Math.abs(delta.z) <= IkMath.KINDA_SMALL) {
            return new Vector3f(targetValue);
        }
        return folded(delta.mul(clamp01(interpSpeed * deltaTime)).add(current));
    }

    /**
     * One step of a rotation toward a target at a constant rate — Unreal's {@code RInterp To Constant}: each of pitch,
     * yaw and roll at most Interp Speed degrees a second, the short way round, the result folded into (-180, 180].
     *
     * @param current     the rotation now
     * @param targetValue the rotation it is heading for
     * @param deltaTime   seconds since the last step — a Tick's Delta Seconds
     * @param interpSpeed degrees a second, on each axis; at or below zero, at once
     * @return the rotation after this step
     */
    @ScriptCallable(
            pure = true,
            displayName = "RInterp to Constant",
            keywords = {"interp", "constant", "rotation", "rotate", "turn towards"})
    public static Vector3f rInterpToConstant(
            Vector3fc current, @ScriptPin(name = "Target") Vector3fc targetValue, float deltaTime, float interpSpeed) {
        if (deltaTime == 0f || same(current, targetValue)) {
            return new Vector3f(current);
        }
        if (interpSpeed <= 0f) {
            return new Vector3f(targetValue);
        }
        float step = interpSpeed * deltaTime;
        Vector3f delta = shortWay(current, targetValue);
        return folded(new Vector3f(
                current.x() + ueClamp(delta.x, -step, step),
                current.y() + ueClamp(delta.y, -step, step),
                current.z() + ueClamp(delta.z, -step, step)));
    }

    /**
     * One step of a colour toward a target, a part of the way that is left — Unreal's {@code Interpolate
     * (LinearColor)}, alpha included. A speed at or below zero jumps to the target.
     *
     * @implNote {@code FMath::CInterpTo}, {@code UnrealMath.cpp:2701-2722}.
     *
     * @param current     the colour now
     * @param targetValue the colour it is heading for
     * @param deltaTime   seconds since the last step — a Tick's Delta Seconds
     * @param interpSpeed how fast; at or below zero, at once
     * @return the colour after this step
     */
    @ScriptCallable(
            pure = true,
            displayName = "Interpolate (LinearColor)",
            keywords = {"cinterp", "interp", "ease", "smooth", "color", "colour", "fade"})
    public static HDRColor cInterpTo(
            HDRColor current, @ScriptPin(name = "Target") HDRColor targetValue, float deltaTime, float interpSpeed) {
        float[] from = ColorLibrary.channels(current);
        float[] to = ColorLibrary.channels(targetValue);
        // FLinearColor::Dist (Color.h:377-380): all four channels
        float dr = to[0] - from[0], dg = to[1] - from[1], db = to[2] - from[2], da = to[3] - from[3];
        if (interpSpeed <= 0f || Math.sqrt(dr * dr + dg * dg + db * db + da * da) < IkMath.KINDA_SMALL) {
            return new HDRColor(targetValue);
        }
        float alpha = clamp01(deltaTime * interpSpeed);
        return ColorLibrary.make(
                from[0] + dr * alpha, from[1] + dg * alpha, from[2] + db * alpha, from[3] + da * alpha);
    }

    /** Unreal's {@code FMath::Clamp} as written — {@code X < Min ? Min : X < Max ? X : Max} — a negative speed and all. */
    private static float ueClamp(float value, float min, float max) {
        return value < min ? min : value < max ? value : max;
    }

    private static float clamp01(float value) {
        return ueClamp(value, 0f, 1f);
    }

    /** {@code FRotator ==}: each axis equal as a number — so -0 is 0, which JOML's {@code equals} does not say. */
    private static boolean same(Vector3fc a, Vector3fc b) {
        return a.x() == b.x() && a.y() == b.y() && a.z() == b.z();
    }

    /** {@code (Target - Current).GetNormalized()}: each axis' difference the short way round. */
    private static Vector3f shortWay(Vector3fc from, Vector3fc to) {
        return new Vector3f(
                normalizeAxis(to.x() - from.x()), normalizeAxis(to.y() - from.y()), normalizeAxis(to.z() - from.z()));
    }

    /** {@code FRotator::GetNormalized}: each axis folded into (-180, 180]. */
    private static Vector3f folded(Vector3f rotation) {
        return rotation.set(normalizeAxis(rotation.x), normalizeAxis(rotation.y), normalizeAxis(rotation.z));
    }
}
