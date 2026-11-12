package com.lowdragmc.entitystudio.core.material;

import java.util.Arrays;

/**
 * One parameter's value — a shader's default or a material's override — typed by
 * {@link MaterialParamType}. Immutable; the numeric kinds hand out copies of their floats.
 *
 * <p>One class rather than a hierarchy because a material stores these in a map and a codec
 * writes them by type: the type tag is the thing every reader switches on, and the payload is
 * small enough that a few unused fields cost less than a class per kind.
 */
public final class MaterialValue {

    private final MaterialParamType type;
    private final float[] floats;
    private final int integer;
    private final boolean flag;
    private final TextureBinding texture;

    private MaterialValue(MaterialParamType type, float[] floats, int integer, boolean flag, TextureBinding texture) {
        this.type = type;
        this.floats = floats;
        this.integer = integer;
        this.flag = flag;
        this.texture = texture;
    }

    public static MaterialValue scalar(float value) {
        return new MaterialValue(MaterialParamType.FLOAT, new float[] {value}, 0, false, TextureBinding.NONE);
    }

    public static MaterialValue vec2(float x, float y) {
        return new MaterialValue(MaterialParamType.VEC2, new float[] {x, y}, 0, false, TextureBinding.NONE);
    }

    public static MaterialValue vec3(float x, float y, float z) {
        return new MaterialValue(MaterialParamType.VEC3, new float[] {x, y, z}, 0, false, TextureBinding.NONE);
    }

    public static MaterialValue vec4(float x, float y, float z, float w) {
        return new MaterialValue(MaterialParamType.VEC4, new float[] {x, y, z, w}, 0, false, TextureBinding.NONE);
    }

    /** RGBA, each 0..1. */
    public static MaterialValue color(float r, float g, float b, float a) {
        return new MaterialValue(MaterialParamType.COLOR, new float[] {r, g, b, a}, 0, false, TextureBinding.NONE);
    }

    /** RGBA from four floats, copied. */
    public static MaterialValue color(float[] rgba) {
        if (rgba.length != 4) {
            throw new IllegalArgumentException("a color is RGBA");
        }
        return color(rgba[0], rgba[1], rgba[2], rgba[3]);
    }

    public static MaterialValue integer(int value) {
        return new MaterialValue(MaterialParamType.INT, new float[0], value, false, TextureBinding.NONE);
    }

    public static MaterialValue bool(boolean value) {
        return new MaterialValue(MaterialParamType.BOOL, new float[0], 0, value, TextureBinding.NONE);
    }

    public static MaterialValue texture(TextureBinding binding) {
        return new MaterialValue(
                MaterialParamType.TEXTURE, new float[0], 0, false, binding == null ? TextureBinding.NONE : binding);
    }

    public static MaterialValue texture(String ref) {
        return texture(TextureBinding.named(ref));
    }

    /** A numeric value of the given type from raw floats — what a codec reads back. */
    public static MaterialValue numeric(MaterialParamType type, float[] values) {
        if (!type.isNumeric()) {
            throw new IllegalArgumentException(type + " is not numeric");
        }
        if (values.length != type.floats()) {
            throw new IllegalArgumentException(type + " takes " + type.floats() + " floats, got " + values.length);
        }
        return new MaterialValue(type, values.clone(), 0, false, TextureBinding.NONE);
    }

    public MaterialParamType type() {
        return type;
    }

    /** The floats of a numeric value, copied; empty for the other kinds. */
    public float[] floats() {
        return floats.clone();
    }

    /** One float of a numeric value, without the copy {@link #floats()} makes; 0 past its end. */
    public float component(int index) {
        return index < floats.length ? floats[index] : 0f;
    }

    /** The first float — the whole of a {@link MaterialParamType#FLOAT}. */
    public float asFloat() {
        return floats.length > 0 ? floats[0] : 0f;
    }

    public int asInt() {
        return integer;
    }

    public boolean asBool() {
        return flag;
    }

    public TextureBinding asTexture() {
        return texture;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof MaterialValue other
                && type == other.type
                && Arrays.equals(floats, other.floats)
                && integer == other.integer
                && flag == other.flag
                && texture.equals(other.texture);
    }

    @Override
    public int hashCode() {
        int h = type.hashCode();
        h = 31 * h + Arrays.hashCode(floats);
        h = 31 * h + integer;
        h = 31 * h + Boolean.hashCode(flag);
        h = 31 * h + texture.hashCode();
        return h;
    }

    @Override
    public String toString() {
        return switch (type) {
            case TEXTURE -> "texture(" + texture + ")";
            case INT -> "int(" + integer + ")";
            case BOOL -> "bool(" + flag + ")";
            default -> type.name().toLowerCase() + Arrays.toString(floats);
        };
    }
}
