package com.lowdragmc.entitystudio.core.collision.gen;

import com.lowdragmc.entitystudio.core.physics.gen.ShapeFitter;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;
import org.joml.Matrix3d;
import org.joml.Matrix3f;
import org.joml.Vector3d;

/**
 * A model that is not one convex shape, cut into a few that are — for a body that moves, which cannot carry a mesh.
 * Top-down, as CoACD cuts: the part furthest from its hull is cut by the plane that leaves the least empty space in
 * its two halves' hulls, until every part is within the tolerance or the part budget is spent.
 *
 * <p>Each half is measured against the whole model, not just its own triangles: the face a cut opens lies inside the
 * model, which is solid there, and counts as no error at all.
 */
final class Decomposer {

    /** Where a part is tried cut along each axis: at each eighth of its length. */
    private static final int CUTS = 7;
    /** A part's points beyond this are thinned while cuts are compared; the chosen parts' hulls use all of them. */
    private static final int TRIAL_POINTS = 3000;

    private Decomposer() {}

    static List<Fit> run(
            TriangleSoup model, Measure measure, double tolerance, int budget, int corners, BooleanSupplier cancelled) {
        List<Part> parts = new ArrayList<>();
        List<TriangleSoup> pieces = model.pieces();
        if (pieces.size() > 1 && pieces.size() <= budget) {
            for (TriangleSoup piece : pieces) {
                Part part = Part.of(triangles(piece), measure, corners, Integer.MAX_VALUE);
                if (part != null) {
                    parts.add(part);
                }
            }
        } else {
            Part whole = Part.of(triangles(model), measure, corners, Integer.MAX_VALUE);
            if (whole != null) {
                parts.add(whole);
            }
        }
        while (parts.size() < budget && !cancelled.getAsBoolean()) {
            Part worst = null;
            for (Part part : parts) {
                if (!part.done && part.error > tolerance && (worst == null || part.error > worst.error)) {
                    worst = part;
                }
            }
            if (worst == null) {
                break;
            }
            Part[] halves = bestCut(worst, measure, corners, cancelled);
            if (halves == null) {
                worst.done = true;
                continue;
            }
            parts.remove(worst);
            parts.add(halves[0]);
            parts.add(halves[1]);
        }
        List<Fit> fits = new ArrayList<>(parts.size());
        for (Part part : parts) {
            fits.add(part.fit);
        }
        return fits;
    }

    /**
     * The cut that leaves the least empty space inside the two halves' hulls; between cuts about as good, the one
     * across the part's longer side, then the one nearer the middle. Taken even when it is no better than the part
     * uncut: a ring's first cut leaves two halves with as much empty space as the ring (each still spans half the
     * hole), and only the next cuts pay — one cut of look-ahead cannot see that, and stopping there would leave a ring
     * one solid disc. The longer side first is what keeps that first cut from slicing the ring into two flat rings,
     * which leaves exactly as much empty space and helps nothing after. Null when nothing cuts it in two.
     */
    @Nullable
    private static Part[] bestCut(Part part, Measure measure, int corners, BooleanSupplier cancelled) {
        int count = part.triangles.length / 3;
        Matrix3d principal = new Matrix3d().set(new Matrix3f().set(ShapeFitter.principalFrame(part.triangles, count)));
        List<Vector3d> axes = new ArrayList<>();
        for (int c = 0; c < 3; c++) {
            axes.add(principal.getColumn(c, new Vector3d()));
        }
        for (Vector3d own : List.of(new Vector3d(1, 0, 0), new Vector3d(0, 1, 0), new Vector3d(0, 0, 1))) {
            boolean near = false;
            for (Vector3d known : axes) {
                near |= Math.abs(known.dot(own)) > 0.99;
            }
            if (!near) {
                axes.add(own);
            }
        }
        // two cuts whose empty space differs by less than this are as good as each other
        double same = 0.02 * Math.max(part.fit.volume(), 1.0e-12);
        double bestEmpty = Double.MAX_VALUE, bestLength = 0, bestOffCentre = Double.MAX_VALUE;
        Vector3d bestAxis = null;
        double bestAt = 0;
        for (Vector3d axis : axes) {
            double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
            for (int i = 0; i < count; i++) {
                double t = axis.x * part.triangles[i * 3]
                        + axis.y * part.triangles[i * 3 + 1]
                        + axis.z * part.triangles[i * 3 + 2];
                lo = Math.min(lo, t);
                hi = Math.max(hi, t);
            }
            double length = hi - lo;
            for (int k = 1; k <= CUTS; k++) {
                if (cancelled.getAsBoolean()) {
                    return null;
                }
                double at = lo + length * k / (CUTS + 1);
                float[][] sides = clip(part.triangles, axis, at);
                Part below = Part.of(sides[0], measure, corners, TRIAL_POINTS);
                Part above = Part.of(sides[1], measure, corners, TRIAL_POINTS);
                if (below == null || above == null) {
                    continue;
                }
                double empty = below.empty + above.empty;
                double offCentre = Math.abs(k - (CUTS + 1) / 2.0);
                boolean sameEmpty = Math.abs(empty - bestEmpty) <= same;
                boolean sameLength = Math.abs(length - bestLength) <= 0.02 * Math.max(length, bestLength);
                boolean better = empty < bestEmpty - same
                        || (sameEmpty && length > bestLength && !sameLength)
                        || (sameEmpty && sameLength && offCentre < bestOffCentre);
                if (better) {
                    bestEmpty = empty;
                    bestLength = length;
                    bestOffCentre = offCentre;
                    bestAxis = axis;
                    bestAt = at;
                }
            }
        }
        if (bestAxis == null) {
            return null;
        }
        float[][] sides = clip(part.triangles, bestAxis, bestAt);
        Part below = Part.of(sides[0], measure, corners, Integer.MAX_VALUE);
        Part above = Part.of(sides[1], measure, corners, Integer.MAX_VALUE);
        return below == null || above == null ? null : new Part[] {below, above};
    }

    /**
     * The triangles cut by the plane {@code axis · x = at}: those below, then those above, each split triangle's two
     * sides fanned back into triangles. Nine floats a triangle.
     */
    static float[][] clip(float[] triangles, Vector3d axis, double at) {
        FloatArrayList below = new FloatArrayList(), above = new FloatArrayList();
        double[] poly = new double[3 * 4];
        double[] side = new double[3];
        for (int t = 0; t + 8 < triangles.length; t += 9) {
            boolean anyBelow = false, anyAbove = false;
            for (int k = 0; k < 3; k++) {
                side[k] = axis.x * triangles[t + k * 3]
                        + axis.y * triangles[t + k * 3 + 1]
                        + axis.z * triangles[t + k * 3 + 2]
                        - at;
                anyBelow |= side[k] < 0;
                anyAbove |= side[k] > 0;
            }
            if (!anyAbove) {
                below.addElements(below.size(), triangles, t, 9);
                continue;
            }
            if (!anyBelow) {
                above.addElements(above.size(), triangles, t, 9);
                continue;
            }
            keep(triangles, t, side, -1, poly, below);
            keep(triangles, t, side, 1, poly, above);
        }
        return new float[][] {below.toFloatArray(), above.toFloatArray()};
    }

    /** The part of the triangle on one side of the cut ({@code sign} -1 below, 1 above), fanned into triangles. */
    private static void keep(float[] tri, int t, double[] side, int sign, double[] poly, FloatArrayList into) {
        int n = 0;
        for (int k = 0; k < 3; k++) {
            int j = (k + 1) % 3;
            double sk = side[k] * sign, sj = side[j] * sign;
            if (sk >= 0) {
                poly[n * 3] = tri[t + k * 3];
                poly[n * 3 + 1] = tri[t + k * 3 + 1];
                poly[n * 3 + 2] = tri[t + k * 3 + 2];
                n++;
            }
            if ((sk > 0 && sj < 0) || (sk < 0 && sj > 0)) {
                double f = sk / (sk - sj);
                for (int c = 0; c < 3; c++) {
                    poly[n * 3 + c] = tri[t + k * 3 + c] + f * (tri[t + j * 3 + c] - tri[t + k * 3 + c]);
                }
                n++;
            }
        }
        for (int i = 1; i + 1 < n; i++) {
            for (int c = 0; c < 3; c++) {
                into.add((float) poly[c]);
            }
            for (int c = 0; c < 3; c++) {
                into.add((float) poly[i * 3 + c]);
            }
            for (int c = 0; c < 3; c++) {
                into.add((float) poly[(i + 1) * 3 + c]);
            }
        }
    }

    /** The model's triangles written out corner by corner, nine floats each. */
    static float[] triangles(TriangleSoup soup) {
        float[] p = soup.positions();
        int[] t = soup.triangles();
        float[] out = new float[t.length * 3];
        for (int i = 0; i < t.length; i++) {
            System.arraycopy(p, t[i] * 3, out, i * 3, 3);
        }
        return out;
    }

    /** A piece of the model, the shape around it, how far off that is and how much empty space it holds. */
    private static final class Part {
        final float[] triangles;
        final Fit fit;
        final double error;
        final double empty;
        boolean done;

        private Part(float[] triangles, Fit fit, Measure.Report report) {
            this.triangles = triangles;
            this.fit = fit;
            this.error = report.error();
            this.empty = report.empty(fit);
        }

        /** The hull around the triangles' corners (thinned to {@code most}); a flat piece gets a flat box. */
        @Nullable
        static Part of(float[] triangles, Measure measure, int corners, int most) {
            int count = triangles.length / 3;
            if (count < 3) {
                return null;
            }
            float[] points = triangles;
            if (count > most) {
                points = new float[most * 3];
                for (int i = 0; i < most; i++) {
                    System.arraycopy(triangles, (int) ((long) i * count / most) * 3, points, i * 3, 3);
                }
                count = most;
            }
            Fit fit = Fitters.hull(points, count, corners);
            if (fit == null) {
                fit = Fitters.box(points, count, null);
            }
            return new Part(triangles, fit, measure.report(fit, points, count));
        }
    }
}
