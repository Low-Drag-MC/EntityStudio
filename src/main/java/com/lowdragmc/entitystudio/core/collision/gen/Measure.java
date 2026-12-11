package com.lowdragmc.entitystudio.core.collision.gen;

import java.util.Arrays;
import java.util.SplittableRandom;

/**
 * How far a fitted shape is from the model it stands for, in the model's units: the largest of
 *
 * <ul>
 *   <li>how far the farthest of the model's corners sticks out of it (a capped hull can leave one out);
 *   <li>how far into empty space it reaches, at the 90th percentile of places drawn evenly over its surface and
 *       through its volume — a place inside the model counts 0, anywhere else its distance to the model's surface;
 *   <li>half the farthest any of those places reaches.
 * </ul>
 *
 * <p>The volume draws are what turn down a box that fills a room, or one that fills the open corner of an L: its
 * surface lies on walls, but the middle of it is nowhere near any. The percentile lets a sliver of overreach through
 * (a bevelled edge, a shallow notch), which is the trade the tolerance is there to make; the farthest place counting
 * half keeps that sliver shallow — a hull over an L's corner is a tenth of the hull, but half a block deep.
 *
 * <p>Whether a place on the shape's surface is inside is asked a tolerance further in. A face of the shape lying right
 * across a hole in the model (a crate's bottom, left out because nobody sees it) is exactly on the boundary there,
 * where the winding number is a half either way.
 */
final class Measure {

    static final int SAMPLES = 160;
    private static final double PERCENTILE = 0.9;

    private final TriangleBvh model;
    private final double tolerance;

    Measure(TriangleSoup model, double tolerance) {
        this.model = new TriangleBvh(model);
        this.tolerance = tolerance;
    }

    /**
     * The error of {@code fit}, which ought to hold the first {@code count} of {@code cover}; stops as soon as it is
     * sure to be over {@code limit}, answering something over it.
     */
    double error(Fit fit, float[] cover, int count, double limit) {
        return measure(fit, cover, count, limit).error();
    }

    /**
     * The error, and how much of the shape is empty space: the share of the places drawn through its volume that are
     * neither inside the model nor near its surface. Times the shape's volume, that is the empty volume V-HACD calls
     * concavity, which is what a cut is chosen to take away.
     */
    record Report(double error, double emptyShare) {
        double empty(Fit fit) {
            return emptyShare * fit.volume();
        }
    }

    Report report(Fit fit, float[] cover, int count) {
        return measure(fit, cover, count, Double.POSITIVE_INFINITY);
    }

    private Report measure(Fit fit, float[] cover, int count, double limit) {
        double worst = 0;
        for (int i = 0; i < count; i++) {
            worst = Math.max(worst, fit.outside(cover[i * 3], cover[i * 3 + 1], cover[i * 3 + 2]));
            if (worst > limit) {
                return new Report(worst, 1);
            }
        }
        // the same draws for every candidate, so two shapes are compared on equal terms
        SplittableRandom random = new SplittableRandom(0xC0111DE);
        double[] gaps = new double[SAMPLES];
        double[] at = new double[3];
        int over = 0, allowed = SAMPLES - (int) Math.ceil(SAMPLES * PERCENTILE);
        int empty = 0;
        // below this a place counts as its distance without asking whether it is inside: close enough either way
        double near = tolerance * 0.25;
        int half = SAMPLES / 2;
        for (int s = 0; s < SAMPLES; s++) {
            boolean surface = (s & 1) == 0;
            // each draw in its own stratum of the first number, so the draws cover the shape rather than clump
            fit.sample(random, ((s >> 1) + random.nextDouble()) / half, surface, at);
            double distance = Math.sqrt(model.distanceSqr(at[0], at[1], at[2]));
            if (distance > near) {
                if (surface) {
                    fit.inset(at, tolerance);
                }
                if (model.winding(at[0], at[1], at[2]) > 0.5) {
                    distance = 0;
                } else if (!surface) {
                    empty++;
                }
            }
            gaps[s] = distance;
            if ((distance > limit && ++over > allowed) || distance / 2 > limit) {
                return new Report(Math.max(worst, distance), 1);
            }
        }
        Arrays.sort(gaps);
        double percentile = gaps[(int) Math.ceil(SAMPLES * PERCENTILE) - 1];
        double error = Math.max(worst, Math.max(percentile, gaps[SAMPLES - 1] / 2));
        return new Report(error, empty / (double) half);
    }
}
