package com.lowdragmc.entitystudio.core.cloth;

/**
 * The level's blocks round a cloth this frame, as boxes along the simulation's axes in its space — UE's environment
 * collision ({@code bCollideWithEnvironment}, {@code EnvironmentalCollisions.cpp:19-369}): the static world's shapes
 * overlapping the cloth's bounds grown by a little padding, each box grown by a thickness, fixed in the level.
 *
 * <p>Filled on the thread that may read the level (the render thread), before the frame's step; read by the step on its
 * worker, which never touches the level. A fixed number of boxes: nothing here allocates, and a cloth in a field of fences
 * costs at most this many shapes more per particle per iteration.
 */
public final class ClothBlockBoxes {

    /**
     * The most boxes a cloth collides with in a frame. UE has no total (only {@link #MAX_SHAPES_PER_BLOCK} a body): its
     * world is a few big shapes, ours a box or two a block. A cape against a wall and the ground meets a few dozen;
     * this is room for a flag over rough ground, and bounds what a crowd costs, since every box is one more distance a
     * particle per iteration.
     */
    public static final int MAX_BOXES = 128;
    /** UE's {@code EnvironmentCollisionMaxShapes}: a block made of more boxes than this is left out, as UE leaves a body */
    public static final int MAX_SHAPES_PER_BLOCK = 32;
    /** UE's {@code EnvironmentCollisionPadding}, 2 cm: how far past the cloth's bounds blocks are looked for */
    public static final float PADDING = 0.02f;
    /** UE's {@code EnvironmentCollisionThickness}, 2 cm: added to every box's half extents */
    public static final float THICKNESS = 0.02f;

    /** Centre xyz, half extents xyz (the thickness in), simulation space */
    private final float[] boxes = new float[6 * MAX_BOXES];

    private int count;

    public int count() {
        return count;
    }

    public void clear() {
        count = 0;
    }

    public boolean full() {
        return count == MAX_BOXES;
    }

    /**
     * One block's box, its corners in the simulation's space; grown by {@link #THICKNESS} as UE grows a box. False once
     * full, when it is left out.
     */
    public boolean add(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
        if (count == MAX_BOXES) {
            return false;
        }
        int k = 6 * count++;
        boxes[k] = (minX + maxX) / 2;
        boxes[k + 1] = (minY + maxY) / 2;
        boxes[k + 2] = (minZ + maxZ) / 2;
        boxes[k + 3] = (maxX - minX) / 2 + THICKNESS;
        boxes[k + 4] = (maxY - minY) / 2 + THICKNESS;
        boxes[k + 5] = (maxZ - minZ) / 2 + THICKNESS;
        return true;
    }

    /** Every box onto this frame's colliders, after the physics asset's: fixed where they are in the level. */
    void addTo(ClothColliders out) {
        for (int i = 0; i < count; i++) {
            int k = 6 * i;
            out.addStillBox(boxes[k], boxes[k + 1], boxes[k + 2], boxes[k + 3], boxes[k + 4], boxes[k + 5]);
        }
    }
}
