package com.lowdragmc.entitystudio.core.cloth;

import it.unimi.dsi.fastutil.floats.FloatArrayList;
import it.unimi.dsi.fastutil.ints.IntArrayList;

/**
 * A convex hull ready for {@link ClothColliders}: its faces as planes — coplanar triangles merged, as Chaos's
 * {@code FConvex} keeps polygons — and each face's triangles for the nearest point outside. In the shape's own frame,
 * unscaled. Built once per physics asset shape.
 */
public final class ClothConvex {

    /** nx, ny, nz, d per face, outward, {@code n·x = d} on the face */
    final float[] planes;
    /** Per face, the first of its triangles in {@link #corners}; one past the last face ends the list */
    final int[] faceStart;
    /** Nine floats a triangle */
    final float[] corners;

    private ClothConvex(float[] planes, int[] faceStart, float[] corners) {
        this.planes = planes;
        this.faceStart = faceStart;
        this.corners = corners;
    }

    public int faceCount() {
        return planes.length / 4;
    }

    /**
     * @param points    {@code [x, y, z, ...]}
     * @param triangles outward-facing, counter-clockwise from outside
     * @return null for a hull with fewer than four points or four faces, which has no inside to push out of (UE swaps
     *     in a unit sphere there, {@code ChaosClothingSimulationCollider.cpp:258-311}; such a hull is an authoring
     *     mistake, so it is left out instead)
     */
    public static ClothConvex of(float[] points, int[] triangles) {
        if (points.length < 12 || triangles.length < 12) {
            return null;
        }
        FloatArrayList planes = new FloatArrayList();
        IntArrayList faceOf = new IntArrayList();
        int triangleCount = triangles.length / 3;
        for (int t = 0; t < triangleCount; t++) {
            int a = 3 * triangles[3 * t], b = 3 * triangles[3 * t + 1], c = 3 * triangles[3 * t + 2];
            float ux = points[b] - points[a], uy = points[b + 1] - points[a + 1], uz = points[b + 2] - points[a + 2];
            float vx = points[c] - points[a], vy = points[c + 1] - points[a + 1], vz = points[c + 2] - points[a + 2];
            float nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
            float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (!(length > 1.0e-12f)) {
                faceOf.add(-1);
                continue;
            }
            nx /= length;
            ny /= length;
            nz /= length;
            float d = nx * points[a] + ny * points[a + 1] + nz * points[a + 2];
            int face = -1;
            for (int f = 0; f < planes.size() / 4; f++) {
                if (nx * planes.getFloat(4 * f) + ny * planes.getFloat(4 * f + 1) + nz * planes.getFloat(4 * f + 2)
                                > 1 - 1.0e-5f
                        && Math.abs(d - planes.getFloat(4 * f + 3)) < 1.0e-5f) {
                    face = f;
                    break;
                }
            }
            if (face < 0) {
                face = planes.size() / 4;
                planes.add(nx);
                planes.add(ny);
                planes.add(nz);
                planes.add(d);
            }
            faceOf.add(face);
        }
        int faces = planes.size() / 4;
        if (faces < 4) {
            return null;
        }
        int[] faceStart = new int[faces + 1];
        FloatArrayList corners = new FloatArrayList();
        for (int f = 0; f < faces; f++) {
            faceStart[f] = corners.size() / 9;
            for (int t = 0; t < triangleCount; t++) {
                if (faceOf.getInt(t) != f) {
                    continue;
                }
                for (int k = 0; k < 3; k++) {
                    int i = 3 * triangles[3 * t + k];
                    corners.add(points[i]);
                    corners.add(points[i + 1]);
                    corners.add(points[i + 2]);
                }
            }
        }
        faceStart[faces] = corners.size() / 9;
        return new ClothConvex(planes.toFloatArray(), faceStart, corners.toFloatArray());
    }
}
