package com.lowdragmc.entitystudio.core.montage;

import com.lowdragmc.lowdraglib2.math.Interpolations;

/**
 * A hand-drawn blend shape: the curve {@link AlphaBlendOption#CUSTOM} reads, as a cubic bezier
 * whose ends are pinned to {@code (0,0)} and {@code (1,1)} and whose two control points are the
 * handles an author drags. {@code alpha} is the horizontal axis, the blended alpha the vertical —
 * the same object CSS spells {@code cubic-bezier(x1, y1, x2, y2)} and Unity draws as the two ease
 * handles on a keyframe.
 *
 * <p><b>Why two handles rather than Unreal's curve asset.</b> Unreal's {@code CustomBlendCurve} is
 * a {@code UCurveFloat} — a separate asset with as many keys as you like, sampled over its own time
 * range ({@code AlphaBlend.cpp:256-265}). Two handles express every shape a crossfade actually
 * wants (ease in, ease out, snap-then-settle, slow-then-snap), need no asset, no picker and no
 * second editor, and fit in four floats on the transition itself. An arbitrary-key curve is a
 * bigger feature that can be added later without moving this one: the handles stay a valid curve.
 *
 * <p><b>Reading it.</b> The bezier is a curve in the plane, not a function, so the alpha has to be
 * solved for: find the parameter {@code u} where {@code x(u) == alpha}, then read {@code y(u)}.
 * Clamping the handles' {@code x} into {@code [0, 1]} is what makes that solvable — it keeps
 * {@code x(u)} non-decreasing, so there is exactly one answer (CSS constrains the same two numbers
 * for the same reason). {@code y} is left free so a handle can be dragged past the ends for a
 * curve that hangs or overshoots, and the <i>result</i> is clamped, exactly as Unreal clamps every
 * branch of {@code AlphaToBlendOption}.
 */
public record BlendCurve(float x1, float y1, float x2, float y2) {

    /**
     * The handles that make the curve the straight line {@code y = x}.
     *
     * <p>Thirds are not an approximation: a cubic bezier with evenly spaced control points is
     * exactly its chord, so Custom with untouched handles is exactly linear. That matches Unreal,
     * where {@code Custom} with no curve assigned falls through to linear
     * ({@code AlphaBlend.cpp:256-269}), and it means switching a transition to Custom cannot
     * change how it already looked — only dragging a handle can.
     */
    public static final BlendCurve LINEAR = new BlendCurve(1f / 3f, 1f / 3f, 2f / 3f, 2f / 3f);

    /** Newton converges in three or four steps here; the cap is only there to bound the loop. */
    private static final int NEWTON_STEPS = 8;
    private static final int BISECTION_STEPS = 24;
    private static final float EPS = 1e-5f;

    public BlendCurve {
        // see the class note: x in [0,1] is what keeps x(u) monotone, which is what makes the
        // solve single-valued. NaN (an author's half-typed number, or a file from a bad export)
        // would otherwise poison every alpha this curve produces.
        x1 = clamp01(safe(x1, 1f / 3f));
        x2 = clamp01(safe(x2, 2f / 3f));
        y1 = safe(y1, 1f / 3f);
        y2 = safe(y2, 2f / 3f);
    }

    /** The blended alpha for a linear alpha in {@code [0, 1]}, clamped to {@code [0, 1]}. */
    public float apply(float alpha) {
        float x = clamp01(alpha);
        // the ends are pinned, and solving there is both pointless and the one place Newton can
        // divide by a zero derivative (a handle dragged onto the end point flattens it)
        if (x <= 0f) {
            return 0f;
        }
        if (x >= 1f) {
            return 1f;
        }
        return clamp01(valueAt(solveForX(x), y1, y2));
    }

    /** Whether this curve is the straight line — the cheap way to say "nothing was drawn". */
    public boolean isLinear() {
        return Math.abs(x1 - LINEAR.x1) < EPS && Math.abs(y1 - LINEAR.y1) < EPS
                && Math.abs(x2 - LINEAR.x2) < EPS && Math.abs(y2 - LINEAR.y2) < EPS;
    }

    public BlendCurve withHandle(int index, float x, float y) {
        return index == 0 ? new BlendCurve(x, y, x2, y2) : new BlendCurve(x1, y1, x, y);
    }

    public float handleX(int index) {
        return index == 0 ? x1 : x2;
    }

    public float handleY(int index) {
        return index == 0 ? y1 : y2;
    }

    /**
     * The parameter at which the curve's x reaches {@code x} — Newton on the x polynomial, falling
     * back to bisection when the derivative goes flat (which it does the moment a handle is dragged
     * onto {@code x = 0} or {@code x = 1}, and Newton there either stalls or steps off the curve).
     */
    private float solveForX(float x) {
        float u = x; // x(u) == u for the linear handles, so this is already the answer for those
        for (int i = 0; i < NEWTON_STEPS; i++) {
            float error = valueAt(u, x1, x2) - x;
            if (Math.abs(error) < EPS) {
                return u;
            }
            float slope = slopeAt(u, x1, x2);
            if (Math.abs(slope) < EPS) {
                break;
            }
            float next = u - error / slope;
            if (next < 0f || next > 1f || Float.isNaN(next)) {
                break;
            }
            u = next;
        }
        float low = 0f;
        float high = 1f;
        u = x;
        for (int i = 0; i < BISECTION_STEPS; i++) {
            float value = valueAt(u, x1, x2);
            if (Math.abs(value - x) < EPS) {
                return u;
            }
            if (value < x) {
                low = u;
            } else {
                high = u;
            }
            u = (low + high) / 2f;
        }
        return u;
    }

    /** One coordinate of the bezier at {@code u}, with the end points pinned to 0 and 1. */
    private static float valueAt(float u, float c1, float c2) {
        return (float) Interpolations.CubicBezier(u, 0f, c1, c2, 1f);
    }

    /** Its derivative — {@code 3(1-u)²c1 + 6(1-u)u(c2-c1) + 3u²(1-c2)}, with the ends pinned. */
    private static float slopeAt(float u, float c1, float c2) {
        float k = 1f - u;
        return 3f * k * k * c1 + 6f * k * u * (c2 - c1) + 3f * u * u * (1f - c2);
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : v > 1f ? 1f : v;
    }

    private static float safe(float v, float fallback) {
        return Float.isNaN(v) ? fallback : v;
    }
}
