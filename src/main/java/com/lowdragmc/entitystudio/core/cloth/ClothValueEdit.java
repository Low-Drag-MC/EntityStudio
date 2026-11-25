package com.lowdragmc.entitystudio.core.cloth;

import it.unimi.dsi.fastutil.floats.FloatArrayList;
import it.unimi.dsi.fastutil.ints.IntArrayList;

/**
 * One change to one painted layer, or to the skin blend, as an undo step keeps it (doc 72 §5): the points (vertices, for
 * the skin blend) it changed and their values before and after, nothing else — a stroke over a cloth of thousands of
 * points that touched forty keeps forty. The layer is its place in {@link ClothAsset#masks}: undo and redo go back and
 * forth through the same states, so at either end the list is as it was when the change was made.
 */
public final class ClothValueEdit {

    /** {@link #layer()} of a change to {@link ClothAsset#skinBlend} rather than to a layer */
    public static final int SKIN_BLEND = -1;

    private final int layer;
    private final int[] points;
    private final float[] before;
    private final float[] after;
    /**
     * The skin blend only: it was empty — nothing painted, all cloth — before the change, which is what undoing it puts
     * back rather than zeros: the same in the game, but not the cloth as it was saved
     */
    private final boolean fromNone;

    private final int length;

    private ClothValueEdit(int layer, int[] points, float[] before, float[] after, boolean fromNone, int length) {
        this.layer = layer;
        this.points = points;
        this.before = before;
        this.after = after;
        this.fromNone = fromNone;
        this.length = length;
    }

    /**
     * The change from {@code before} to {@code now}, point by point; null when nothing changed.
     *
     * @param before the layer's values as the change began, as long as {@code now}
     */
    public static ClothValueEdit diff(int layer, float[] before, float[] now) {
        return diff(layer, before, now, false);
    }

    /**
     * A change to the skin blend, vertex by vertex; null when nothing changed.
     *
     * @param before the blend as the change began: as long as {@code now}, or empty for none painted yet
     */
    public static ClothValueEdit diffSkinBlend(float[] before, float[] now) {
        boolean fromNone = before.length == 0;
        return diff(SKIN_BLEND, fromNone ? new float[now.length] : before, now, fromNone);
    }

    private static ClothValueEdit diff(int layer, float[] before, float[] now, boolean fromNone) {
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
                : new ClothValueEdit(
                        layer, points.toIntArray(), was.toFloatArray(), is.toFloatArray(), fromNone, now.length);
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
        write(asset, after, false);
    }

    public void undo(ClothAsset asset) {
        write(asset, before, fromNone);
    }

    private void write(ClothAsset asset, float[] from, boolean toNone) {
        float[] values;
        if (layer == SKIN_BLEND) {
            if (toNone) {
                asset.skinBlend = new float[0];
                asset.changed();
                return;
            }
            if (asset.skinBlend.length != length) {
                asset.skinBlend = new float[length];
            }
            values = asset.skinBlend;
        } else if (layer >= 0 && layer < asset.masks.size()) {
            values = asset.masks.get(layer).values;
        } else {
            return;
        }
        for (int k = 0; k < points.length; k++) {
            if (points[k] < values.length) {
                values[points[k]] = from[k];
            }
        }
        asset.changed();
    }
}
