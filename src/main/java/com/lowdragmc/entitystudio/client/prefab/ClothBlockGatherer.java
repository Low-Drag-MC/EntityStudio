package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.core.cloth.ClothBlockBoxes;
import com.lowdragmc.entitystudio.runtime.prefab.ClothBlocks;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The blocks round a cloth, read off the level it hangs in (doc 72 §4.8) — UE's environment collision gathering
 * ({@code EnvironmentalCollisions.cpp:19-111}): every block whose collision shape overlaps the region (the cloth's
 * bounds and UE's padding), each of its boxes one box collider; a block of more boxes than UE lets a body have is left
 * out.
 *
 * <p>Only common classes, so the server's GameTests can install it as the client does. One thread at a time (the render
 * thread; a test's). Allocates nothing once each block shape met has been seen once.
 */
public final class ClothBlockGatherer implements ClothBlocks.Gatherer {

    public static final ClothBlockGatherer INSTANCE = new ClothBlockGatherer();

    /**
     * The most block places one cloth looks at in a frame: a region bigger than this — a cloth flung or stretched across
     * a dozen blocks each way — is looked at only round its middle. A cape's is a few dozen.
     */
    static final int MAX_SCANNED = 4096;
    /** Different shapes kept; past this the table starts over, as the shapes a level has are few */
    private static final int KEPT_SHAPES = 512;

    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    /**
     * Each collision shape's boxes, by the shape object: a block state whose collision does not depend on where it stands
     * hands out the same one every time, so this is asked once a shape. {@code [bounds, box, box, ...]}, six each.
     */
    private final Map<VoxelShape, double[]> boxesOf = new IdentityHashMap<>();

    private ClothBlockGatherer() {}

    @Override
    public void gather(
            Level level, double[] region, double originX, double originY, double originZ, ClothBlockBoxes out) {
        int x0 = Mth.floor(region[0]), x1 = Mth.floor(region[3]);
        // a block below reaches up into the region when its shape is taller than a block (a fence, a wall)
        int y0 = Mth.floor(region[1]) - 1, y1 = Mth.floor(region[4]);
        int z0 = Mth.floor(region[2]), z1 = Mth.floor(region[5]);
        long places = (long) (x1 - x0 + 1) * (y1 - y0 + 1) * (z1 - z0 + 1);
        if (places > MAX_SCANNED) {
            // the same proportions, round the middle, small enough
            double shrink = Math.cbrt((double) MAX_SCANNED / places);
            int hx = Math.max(0, (int) ((x1 - x0) * shrink / 2)),
                    hy = Math.max(0, (int) ((y1 - y0) * shrink / 2)),
                    hz = Math.max(0, (int) ((z1 - z0) * shrink / 2));
            int cx = (x0 + x1) / 2, cy = (y0 + y1) / 2, cz = (z0 + z1) / 2;
            x0 = cx - hx;
            x1 = cx + hx;
            y0 = cy - hy;
            y1 = cy + hy;
            z0 = cz - hz;
            z1 = cz + hz;
        }
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                for (int y = y0; y <= y1; y++) {
                    cursor.set(x, y, z);
                    BlockState state = level.getBlockState(cursor);
                    if (state.isAir()) {
                        continue;
                    }
                    VoxelShape shape = state.getCollisionShape(level, cursor);
                    if (shape.isEmpty()) {
                        continue;
                    }
                    double[] boxes = boxes(shape);
                    int count = boxes.length / 6 - 1;
                    if (count == 0 || count > ClothBlockBoxes.MAX_SHAPES_PER_BLOCK) {
                        continue; // UE: a body with no shapes, or more than it takes, is dropped whole
                    }
                    if (x + boxes[3] < region[0]
                            || x + boxes[0] > region[3]
                            || y + boxes[4] < region[1]
                            || y + boxes[1] > region[4]
                            || z + boxes[5] < region[2]
                            || z + boxes[2] > region[5]) {
                        continue;
                    }
                    for (int b = 1; b <= count; b++) {
                        int k = 6 * b;
                        if (!out.add(
                                (float) (x + boxes[k] - originX),
                                (float) (y + boxes[k + 1] - originY),
                                (float) (z + boxes[k + 2] - originZ),
                                (float) (x + boxes[k + 3] - originX),
                                (float) (y + boxes[k + 4] - originY),
                                (float) (z + boxes[k + 5] - originZ))) {
                            return;
                        }
                    }
                }
            }
        }
    }

    private double[] boxes(VoxelShape shape) {
        double[] known = boxesOf.get(shape);
        if (known != null) {
            return known;
        }
        if (boxesOf.size() >= KEPT_SHAPES) {
            boxesOf.clear();
        }
        List<AABB> parts = shape.toAabbs();
        double[] boxes = new double[6 * (parts.size() + 1)];
        AABB bounds = shape.bounds();
        boxes[0] = bounds.minX;
        boxes[1] = bounds.minY;
        boxes[2] = bounds.minZ;
        boxes[3] = bounds.maxX;
        boxes[4] = bounds.maxY;
        boxes[5] = bounds.maxZ;
        for (int i = 0; i < parts.size(); i++) {
            AABB part = parts.get(i);
            int k = 6 * (i + 1);
            boxes[k] = part.minX;
            boxes[k + 1] = part.minY;
            boxes[k + 2] = part.minZ;
            boxes[k + 3] = part.maxX;
            boxes[k + 4] = part.maxY;
            boxes[k + 5] = part.maxZ;
        }
        boxesOf.put(shape, boxes);
        return boxes;
    }
}
