package com.lowdragmc.entitystudio.client.prefab;

import org.joml.Matrix4fc;
import org.joml.Vector3f;

/**
 * A box grown round what a renderer draws, in its tree's space ({@link IComponentDrawer#bounds}) — the
 * {@code FBoxSphereBounds} an Unreal primitive component's {@code CalcBounds} answers, as a box.
 */
public final class RenderBox {

    float minX, minY, minZ, maxX, maxY, maxZ;
    private boolean empty = true;
    private final Vector3f scratch = new Vector3f();

    public void reset() {
        empty = true;
    }

    public boolean isEmpty() {
        return empty;
    }

    public float minX() {
        return minX;
    }

    public float minY() {
        return minY;
    }

    public float minZ() {
        return minZ;
    }

    public float maxX() {
        return maxX;
    }

    public float maxY() {
        return maxY;
    }

    public float maxZ() {
        return maxZ;
    }

    /** The box {@code (x0, y0, z0)..(x1, y1, z1)} in {@code matrix}'s space, its eight corners taken through it. */
    public void add(Matrix4fc matrix, float x0, float y0, float z0, float x1, float y1, float z1) {
        for (int corner = 0; corner < 8; corner++) {
            matrix.transformPosition(
                    (corner & 1) == 0 ? x0 : x1, (corner & 2) == 0 ? y0 : y1, (corner & 4) == 0 ? z0 : z1, scratch);
            add(scratch.x, scratch.y, scratch.z);
        }
    }

    /**
     * A ball of {@code radius} round {@code (x, y, z)} in {@code matrix}'s space, grown by the matrix's largest
     * scale.
     */
    public void addBall(Matrix4fc matrix, float x, float y, float z, float radius) {
        // the largest scale itself: JOML's maxComponent() returns which one it is, not its value
        Vector3f scale = matrix.getScale(scratch);
        float r = radius * Math.max(scale.x, Math.max(scale.y, scale.z));
        matrix.transformPosition(x, y, z, scratch);
        add(scratch.x - r, scratch.y - r, scratch.z - r);
        add(scratch.x + r, scratch.y + r, scratch.z + r);
    }

    /** The box grown (or shrunk) about its middle by {@code scale} — Unreal's {@code BoundsScale}. */
    public void scale(float scale) {
        if (empty || scale == 1f) {
            return;
        }
        float cx = (minX + maxX) / 2, cy = (minY + maxY) / 2, cz = (minZ + maxZ) / 2;
        float hx = (maxX - minX) / 2 * scale, hy = (maxY - minY) / 2 * scale, hz = (maxZ - minZ) / 2 * scale;
        minX = cx - hx;
        minY = cy - hy;
        minZ = cz - hz;
        maxX = cx + hx;
        maxY = cy + hy;
        maxZ = cz + hz;
    }

    public void add(float x, float y, float z) {
        if (empty) {
            minX = maxX = x;
            minY = maxY = y;
            minZ = maxZ = z;
            empty = false;
            return;
        }
        minX = Math.min(minX, x);
        minY = Math.min(minY, y);
        minZ = Math.min(minZ, z);
        maxX = Math.max(maxX, x);
        maxY = Math.max(maxY, y);
        maxZ = Math.max(maxZ, z);
    }
}
