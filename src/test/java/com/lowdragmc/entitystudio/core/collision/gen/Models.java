package com.lowdragmc.entitystudio.core.collision.gen;

import it.unimi.dsi.fastutil.floats.FloatArrayList;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/**
 * Test models built the way an importer hands them over: every face its own corners (split at each hard edge), wound
 * counter-clockwise seen from outside.
 */
final class Models {

    private final FloatArrayList positions = new FloatArrayList();
    private final IntArrayList indices = new IntArrayList();

    static Models start() {
        return new Models();
    }

    TriangleSoup soup() {
        return TriangleSoup.of(positions.toFloatArray(), indices.toIntArray());
    }

    float[] positions() {
        return positions.toFloatArray();
    }

    int[] indices() {
        return indices.toIntArray();
    }

    /** A box of half sizes {@code half} about {@code centre}, turned by {@code turn}; {@code skip} faces left out. */
    Models box(Vector3d centre, Vector3d half, Quaterniond turn, String... skip) {
        String[] names = {"-x", "+x", "-y", "+y", "-z", "+z"};
        for (int k = 0; k < 3; k++) {
            for (int s = -1; s <= 1; s += 2) {
                String name = names[k * 2 + (s > 0 ? 1 : 0)];
                if (java.util.Arrays.asList(skip).contains(name)) {
                    continue;
                }
                int ui = s > 0 ? (k + 1) % 3 : (k + 2) % 3;
                int vi = s > 0 ? (k + 2) % 3 : (k + 1) % 3;
                Vector3d n = axis(k).mul(s * half.get(k));
                Vector3d u = axis(ui).mul(half.get(ui));
                Vector3d v = axis(vi).mul(half.get(vi));
                quad(
                        place(new Vector3d(n).sub(u).sub(v), centre, turn),
                        place(new Vector3d(n).add(u).sub(v), centre, turn),
                        place(new Vector3d(n).add(u).add(v), centre, turn),
                        place(new Vector3d(n).sub(u).add(v), centre, turn));
            }
        }
        return this;
    }

    Models box(double x, double y, double z, double hx, double hy, double hz) {
        return box(new Vector3d(x, y, z), new Vector3d(hx, hy, hz), new Quaterniond());
    }

    /** A flat square of half size {@code half} at height {@code y}, facing up. */
    Models floor(double y, double half) {
        quad(
                new Vector3d(-half, y, -half),
                new Vector3d(-half, y, half),
                new Vector3d(half, y, half),
                new Vector3d(half, y, -half));
        return this;
    }

    /**
     * A body of revolution about Y through {@code centre}, turned by {@code turn}: rows of {@code (height, radius)},
     * top first, {@code segments} round.
     */
    Models lathe(double[] heights, double[] radii, int segments, Vector3d centre, Quaterniond turn) {
        int base = positions.size() / 3;
        for (int row = 0; row < heights.length; row++) {
            for (int k = 0; k < segments; k++) {
                double angle = 2 * Math.PI * k / segments;
                add(place(
                        new Vector3d(radii[row] * Math.cos(angle), heights[row], radii[row] * Math.sin(angle)),
                        centre,
                        turn));
            }
        }
        for (int row = 0; row + 1 < heights.length; row++) {
            for (int k = 0; k < segments; k++) {
                int a = base + row * segments + k, b = base + row * segments + (k + 1) % segments;
                int c = base + (row + 1) * segments + (k + 1) % segments, d = base + (row + 1) * segments + k;
                // going down the rows and round with the angle: this way round faces out
                indices.add(a);
                indices.add(b);
                indices.add(c);
                indices.add(a);
                indices.add(c);
                indices.add(d);
            }
        }
        return this;
    }

    Models sphere(Vector3d centre, double radius, int segments, int rows) {
        double[] heights = new double[rows + 1], radii = new double[rows + 1];
        for (int i = 0; i <= rows; i++) {
            double theta = Math.PI * i / rows;
            heights[i] = radius * Math.cos(theta);
            radii[i] = radius * Math.sin(theta);
        }
        return lathe(heights, radii, segments, centre, new Quaterniond());
    }

    /** A capsule of {@code radius} about a segment {@code halfHeight} either way along the turned Y. */
    Models capsule(Vector3d centre, Quaterniond turn, double radius, double halfHeight, int segments, int rows) {
        double[] heights = new double[2 * rows + 2], radii = new double[2 * rows + 2];
        for (int i = 0; i <= rows; i++) {
            double theta = Math.PI / 2 * i / rows;
            heights[i] = radius * Math.cos(theta) + halfHeight;
            radii[i] = radius * Math.sin(theta);
            heights[2 * rows + 1 - i] = -radius * Math.cos(theta) - halfHeight;
            radii[2 * rows + 1 - i] = radius * Math.sin(theta);
        }
        return lathe(heights, radii, segments, centre, turn);
    }

    /** An L, two units each way and one deep: the corner at the origin, the arms along X and Y. */
    Models letterL() {
        double[][] ring = {{0, 0}, {2, 0}, {2, 1}, {1, 1}, {1, 2}, {0, 2}};
        // the caps fanned from the corner, which sees every other corner
        for (int i = 1; i + 1 < ring.length; i++) {
            triangle(
                    new Vector3d(ring[0][0], ring[0][1], 1),
                    new Vector3d(ring[i][0], ring[i][1], 1),
                    new Vector3d(ring[i + 1][0], ring[i + 1][1], 1));
            triangle(
                    new Vector3d(ring[0][0], ring[0][1], 0),
                    new Vector3d(ring[i + 1][0], ring[i + 1][1], 0),
                    new Vector3d(ring[i][0], ring[i][1], 0));
        }
        for (int i = 0; i < ring.length; i++) {
            double[] a = ring[i], b = ring[(i + 1) % ring.length];
            quad(
                    new Vector3d(a[0], a[1], 0),
                    new Vector3d(b[0], b[1], 0),
                    new Vector3d(b[0], b[1], 1),
                    new Vector3d(a[0], a[1], 1));
        }
        return this;
    }

    /** Every triangle wound the other way: a model seen from within. */
    Models insideOut() {
        for (int t = 0; t + 2 < indices.size(); t += 3) {
            int swap = indices.getInt(t + 1);
            indices.set(t + 1, indices.getInt(t + 2));
            indices.set(t + 2, swap);
        }
        return this;
    }

    private void quad(Vector3d a, Vector3d b, Vector3d c, Vector3d d) {
        int base = positions.size() / 3;
        add(a);
        add(b);
        add(c);
        add(d);
        indices.add(base);
        indices.add(base + 1);
        indices.add(base + 2);
        indices.add(base);
        indices.add(base + 2);
        indices.add(base + 3);
    }

    private void triangle(Vector3d a, Vector3d b, Vector3d c) {
        int base = positions.size() / 3;
        add(a);
        add(b);
        add(c);
        indices.add(base);
        indices.add(base + 1);
        indices.add(base + 2);
    }

    private void add(Vector3d p) {
        positions.add((float) p.x);
        positions.add((float) p.y);
        positions.add((float) p.z);
    }

    private static Vector3d place(Vector3d local, Vector3d centre, Quaterniond turn) {
        return turn.transform(local).add(centre);
    }

    private static Vector3d axis(int k) {
        return new Vector3d(k == 0 ? 1 : 0, k == 1 ? 1 : 0, k == 2 ? 1 : 0);
    }
}
