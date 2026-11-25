package com.lowdragmc.entitystudio.core.cloth;

/**
 * Where a held brush dabs as the cursor moves over the cloth (doc 72 §5). A fast drag moves further than a dab's spacing
 * in a frame, so the dabs in between are laid along the way and the stroke is a line, not a row of dots — but only
 * between two frames that were both on the cloth, and only across a gap a hand could have dragged over: a stroke that
 * leaves the cloth and comes back, or jumps from one side of a skirt to the other, starts again where it lands rather
 * than painting a stripe over what it never passed.
 */
public final class ClothStroke {

    @FunctionalInterface
    public interface Dab {
        void at(float x, float y, float z);
    }

    private final float[] last = new float[3];
    /** Whether the frame before was on the cloth: what the way from {@link #last} may be filled along */
    private boolean on;

    /** The press: the first dab. */
    public void begin(float x, float y, float z, Dab dab) {
        dab(x, y, z, dab);
    }

    /** A frame with the cursor off the cloth. */
    public void off() {
        on = false;
    }

    /**
     * A frame with the cursor on the cloth at a point: a dab there once it is {@code spacing} from the last, with those
     * in between, or a dab there alone when it comes back onto the cloth or has jumped further than {@code maxGap}.
     */
    public void moveTo(float x, float y, float z, float spacing, float maxGap, Dab dab) {
        float dx = x - last[0], dy = y - last[1], dz = z - last[2];
        float distance = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (!on || distance > maxGap) {
            dab(x, y, z, dab);
            return;
        }
        float fromX = last[0], fromY = last[1], fromZ = last[2];
        for (int k = 1; spacing > 0 && k * spacing <= distance; k++) {
            float t = k * spacing / distance;
            dab(fromX + dx * t, fromY + dy * t, fromZ + dz * t, dab);
        }
    }

    /**
     * The release, the cursor on the cloth at a point: a last dab there unless the last one already is — the dabs fall a
     * spacing apart, and without it a stroke stops up to a spacing short of where it was let go. Nothing off the cloth or
     * across a jump, as for {@link #moveTo}.
     */
    public void end(float x, float y, float z, float maxGap, Dab dab) {
        float dx = x - last[0], dy = y - last[1], dz = z - last[2];
        float distance = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (on && distance > 1.0e-6f && distance <= maxGap) {
            dab(x, y, z, dab);
        }
    }

    private void dab(float x, float y, float z, Dab dab) {
        last[0] = x;
        last[1] = y;
        last[2] = z;
        on = true;
        dab.at(x, y, z);
    }
}
