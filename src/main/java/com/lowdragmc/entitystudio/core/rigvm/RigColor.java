package com.lowdragmc.entitystudio.core.rigvm;

/**
 * A colour as a rig graph carries one: red, green, blue and how opaque, each a number that is 0 for none and 1 for
 * all, and free to go past either for arithmetic's sake.
 *
 * @implNote Unreal's {@code FLinearColor}.
 */
public final class RigColor {

    public float r;
    public float g;
    public float b;
    public float a = 1f;

    public RigColor() {}

    public RigColor(float r, float g, float b, float a) {
        set(r, g, b, a);
    }

    public RigColor set(float r, float g, float b, float a) {
        this.r = r;
        this.g = g;
        this.b = b;
        this.a = a;
        return this;
    }

    public RigColor set(RigColor other) {
        return set(other.r, other.g, other.b, other.a);
    }

    /** Sets this from a colour packed as {@code 0xAARRGGBB}. */
    public RigColor setArgb(int argb) {
        return set(
                ((argb >> 16) & 0xff) / 255f,
                ((argb >> 8) & 0xff) / 255f,
                (argb & 0xff) / 255f,
                ((argb >>> 24) & 0xff) / 255f);
    }

    /** This colour packed as {@code 0xAARRGGBB}, each part kept between none and all. */
    public int argb() {
        return (channel(a) << 24) | (channel(r) << 16) | (channel(g) << 8) | channel(b);
    }

    private static int channel(float value) {
        return Math.round(Math.max(0f, Math.min(1f, value)) * 255f);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof RigColor c && c.r == r && c.g == g && c.b == b && c.a == a;
    }

    @Override
    public int hashCode() {
        return 31 * (31 * (31 * Float.hashCode(r) + Float.hashCode(g)) + Float.hashCode(b)) + Float.hashCode(a);
    }

    @Override
    public String toString() {
        return "(" + r + ", " + g + ", " + b + ", " + a + ")";
    }
}
