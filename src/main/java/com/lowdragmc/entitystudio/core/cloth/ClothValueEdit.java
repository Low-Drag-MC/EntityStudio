package com.lowdragmc.entitystudio.core.cloth;

import it.unimi.dsi.fastutil.floats.FloatArrayList;
import it.unimi.dsi.fastutil.ints.IntArrayList;

/**
 * One change to one painted layer, as an undo step keeps it (doc 72 §5): the points it changed and their values before
 * and after, nothing else — a stroke over a cloth of thousands of points that touched forty keeps forty. The layer is
 * its place in {@link ClothAsset#masks}: undo and redo go back and forth through the same states, so at either end the
 * list is as it was when the change was made.
 */
public final class ClothValueEdit {

    private final int layer;
    private final int[] points;
    private final float[] before;
    private final float[] after;

    private ClothValueEdit(int layer, int[] points, float[] before, float[] after) {
        this.layer = layer;
        this.points = points;
        this.before = before;
        this.after = after;
    }

    /**
     * The change from {@code before} to {@code now}, point by point; null when nothing changed.
     *
     * @param before the layer's values as the change began, as long as {@code now}
     */
    public static ClothValueEdit diff(int layer, float[] before, float[] now) {
        IntArrayList points = new IntArrayList();
        FloatArrayList was = new FloatArrayList();
        FloatArrayList is = new FloatArrayList();
        for (int i = 0; i < now.length && i < before.length; i++) {
            if (Float.floatToIntBits(before[i]) != Float.floatToIntBits(now[i])) {
                points.add(i);
                was.add(before[i]);
                is.add(now[i]);
            }
        }
        return points.isEmpty()
                ? null
                : new ClothValueEdit(layer, points.toIntArray(), was.toFloatArray(), is.toFloatArray());
    }

    public int layer() {
        return layer;
    }

    /** How many points it changed. */
    public int size() {
        return points.length;
    }

    public int point(int k) {
        return points[k];
    }

    public void redo(ClothAsset asset) {
        write(asset, after);
    }

    public void undo(ClothAsset asset) {
        write(asset, before);
    }

    private void write(ClothAsset asset, float[] from) {
        if (layer < 0 || layer >= asset.masks.size()) {
            return;
        }
        float[] values = asset.masks.get(layer).values;
        for (int k = 0; k < points.length; k++) {
            if (points[k] < values.length) {
                values[points[k]] = from[k];
            }
        }
        asset.changed();
    }
}
