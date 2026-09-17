package com.lowdragmc.entitystudio.core.ik;

import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * <b>A cubic spline through a run of points, with the arc-length machinery a bone chain needs</b> —
 * Unreal's {@code FInterpCurveVector} with {@code CIM_CurveAuto} keys, plus the pieces of
 * {@code FSplineCurves} that {@code FAnimNode_SplineIK} actually uses.
 *
 * <p>Keys sit at parameter 0, 1, 2 … n−1 — one per control point, which is what the Spline IK node
 * builds. Between them it is Hermite; the tangents are set the way Unreal's
 * {@code AutoSetTangents(Tension = 0, bStationaryEndpoints = true)} sets them:
 * <ul>
 *   <li>an interior point's tangent is the <b>central difference</b> {@code (next − prev) / 2};</li>
 *   <li>⚠️ the <b>first and last points get a tangent of zero</b>. That is not an omission — it is
 *       what makes the curve leave the first bone along the chain rather than shooting off toward
 *       the second, and a chain built with "natural" end tangents bulges visibly at both ends.</li>
 * </ul>
 *
 * <h2>Why the arc-length table exists</h2>
 *
 * <p>A spline's parameter is not its length: equal steps in {@code t} are not equal distances along
 * the curve, and they are further apart the more the curve bends. A bone chain needs the opposite —
 * <b>each bone keeps its length</b> — so the solver walks the curve by distance, asking "where is
 * the point exactly this far along from the last one". That is
 * {@link #findParamAtFirstSphereIntersection}, and it needs a table of (position, parameter)
 * sampled at even distances to answer it.
 */
public final class Spline {

    /**
     * Points per block of curve in the linear table.
     *
     * <p>Unreal's default density is 0.5 <i>per centimetre</i> — a point every two centimetres. A
     * block is a hundred of those, so this is the same resolution in our units. It is a straight
     * accuracy-for-cost trade: the solver's distance walk cannot land between two table points.
     */
    public static final float POINTS_PER_BLOCK = 50f;

    private Vector3f[] point = new Vector3f[0];
    private Vector3f[] tangent = new Vector3f[0];
    private int count;

    // the arc-length table: positions at even distances, and the parameter each one sits at
    private Vector3f[] linearPoint = new Vector3f[0];
    private float[] linearParam = new float[0];
    private int linearCount;
    private float length;

    /** Drops the keys, keeping the arrays. */
    public void clear() {
        count = 0;
        linearCount = 0;
        length = 0f;
    }

    /** Appends a control point. Call {@link #build()} once they are all in. */
    public void add(Vector3fc at) {
        if (count == point.length) {
            int size = Math.max(4, count * 2);
            point = java.util.Arrays.copyOf(point, size);
            tangent = java.util.Arrays.copyOf(tangent, size);
            for (int i = count; i < size; i++) {
                point[i] = new Vector3f();
                tangent[i] = new Vector3f();
            }
        }
        point[count].set(at);
        count++;
    }

    public int count() {
        return count;
    }

    public Vector3f point(int index) {
        return point[index];
    }

    /** The last parameter — {@code count − 1}, Unreal's {@code ReparamTable.Points.Last().OutVal}. */
    public float totalParam() {
        return Math.max(0f, count - 1);
    }

    /** How long the curve is, in blocks. Valid after {@link #build()}. */
    public float length() {
        return length;
    }

    /** Sets the tangents and rebuilds the arc-length table. */
    public void build() {
        for (int i = 0; i < count; i++) {
            if (i == 0 || i == count - 1) {
                tangent[i].set(0f, 0f, 0f);   // stationary endpoints, as Unreal sets them
            } else {
                tangent[i].set(point[i + 1]).sub(point[i - 1]).mul(0.5f);
            }
        }
        buildLinearTable();
    }

    /** The curve at parameter {@code t}, clamped to its ends. */
    public Vector3f eval(float t, Vector3f dest) {
        if (count == 0) {
            return dest.set(0f, 0f, 0f);
        }
        if (count == 1 || t <= 0f) {
            return dest.set(point[0]);
        }
        if (t >= count - 1) {
            return dest.set(point[count - 1]);
        }
        int segment = (int) t;
        float a = t - segment;
        float a2 = a * a;
        float a3 = a2 * a;
        Vector3f p0 = point[segment];
        Vector3f p1 = point[segment + 1];
        Vector3f m0 = tangent[segment];
        Vector3f m1 = tangent[segment + 1];
        // Unreal's CubicInterp, with the keys one parameter apart so the tangents need no scaling
        dest.set(p0).mul(2f * a3 - 3f * a2 + 1f);
        dest.fma(a3 - 2f * a2 + a, m0);
        dest.fma(-2f * a3 + 3f * a2, p1);
        dest.fma(a3 - a2, m1);
        return dest;
    }

    /**
     * {@code FindParamAtFirstSphereIntersection}: walking the curve by distance.
     *
     * <p>The parameter where a sphere of {@code radius} centred on {@code origin} — a point already
     * on the curve — first crosses it. The table is scanned from {@code startIndex}, which the
     * caller carries between bones so the whole walk is linear rather than quadratic; on a miss the
     * index resets and the end of the curve comes back, which is the bone running off the end.
     *
     * @param startIndex a one-element cursor, updated in place
     */
    public float findParamAtFirstSphereIntersection(Vector3fc origin, float radius, int[] startIndex) {
        float radiusSquared = radius * radius;
        for (int i = Math.max(0, startIndex[0]); i < linearCount - 1; i++) {
            float inner = linearPoint[i].distanceSquared(origin);
            float outer = linearPoint[i + 1].distanceSquared(origin);
            if (inner <= radiusSquared && outer >= radiusSquared) {
                startIndex[0] = i;
                float innerDistance = (float) Math.sqrt(inner);
                float outerDistance = (float) Math.sqrt(outer);
                float span = outerDistance - innerDistance;
                float within = span <= 1e-6f ? 0f
                        : Math.max(0f, Math.min(1f, (radius - innerDistance) / span));
                return linearParam[i] + (linearParam[i + 1] - linearParam[i]) * within;
            }
        }
        startIndex[0] = 0;
        return totalParam();
    }

    /**
     * Even-distance samples of the curve, and the parameter each sits at.
     *
     * <p>Two passes: walk the curve finely to measure it, then walk it again placing points at even
     * fractions of that length. Unreal keeps a reparameterisation table and samples it; this builds
     * the same thing in one place, because the table and the samples are wanted together and never
     * apart.
     */
    private void buildLinearTable() {
        linearCount = 0;
        length = 0f;
        if (count < 2) {
            if (count == 1) {
                ensureLinear(1);
                linearPoint[0].set(point[0]);
                linearParam[0] = 0f;
                linearCount = 1;
            }
            return;
        }
        int steps = Math.max(16, (count - 1) * 16);
        Vector3f previous = new Vector3f();
        Vector3f at = new Vector3f();
        eval(0f, previous);
        float total = 0f;
        for (int i = 1; i <= steps; i++) {
            eval(totalParam() * i / steps, at);
            total += at.distance(previous);
            previous.set(at);
        }
        length = total;
        int points = Math.max(2, (int) (total * POINTS_PER_BLOCK));
        ensureLinear(points + 1);
        // walk once more, emitting a sample every time another slice of the length is behind us
        float slice = total / points;
        eval(0f, previous);
        linearPoint[0].set(previous);
        linearParam[0] = 0f;
        linearCount = 1;
        float walked = 0f;
        float previousParam = 0f;
        for (int i = 1; i <= steps && linearCount <= points; i++) {
            float param = totalParam() * i / steps;
            eval(param, at);
            float step = at.distance(previous);
            while (linearCount <= points && walked + step >= slice * linearCount - 1e-6f) {
                float need = slice * linearCount - walked;
                float within = step <= 1e-6f ? 0f : Math.max(0f, Math.min(1f, need / step));
                float atParam = previousParam + (param - previousParam) * within;
                eval(atParam, linearPoint[linearCount]);
                linearParam[linearCount] = atParam;
                linearCount++;
            }
            walked += step;
            previous.set(at);
            previousParam = param;
        }
        // and the end, exactly — a table that stops short makes the last bone fall off the curve
        if (linearCount <= points) {
            linearPoint[linearCount].set(point[count - 1]);
            linearParam[linearCount] = totalParam();
            linearCount++;
        } else {
            linearPoint[linearCount - 1].set(point[count - 1]);
            linearParam[linearCount - 1] = totalParam();
        }
    }

    private void ensureLinear(int size) {
        if (linearPoint.length >= size) {
            return;
        }
        int grown = Math.max(size, linearPoint.length * 2);
        linearPoint = java.util.Arrays.copyOf(linearPoint, grown);
        linearParam = java.util.Arrays.copyOf(linearParam, grown);
        for (int i = 0; i < grown; i++) {
            if (linearPoint[i] == null) {
                linearPoint[i] = new Vector3f();
            }
        }
    }
}
