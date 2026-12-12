package com.lowdragmc.entitystudio.core.material;

/**
 * One parameter a shader declares: its name, its type, the value it has until a material says
 * otherwise, and — for a scalar — the range an editor's slider should offer. Unity's
 * {@code Properties} block entry; Unreal's parameter node with its default.
 *
 * @param min     the slider's lower bound for a FLOAT, ignored otherwise
 * @param max     the slider's upper bound for a FLOAT, ignored otherwise
 * @param unbound for a TEXTURE, what is sampled while nothing is bound — Unity's {@code = "white" {}};
 *                ignored otherwise
 * @param tip     what the editor's row says about it, as its author wrote it — a shader graph's variable
 *                tooltip; empty for a parameter whose tip is a lang key ({@code es.material.param.<name>.tip})
 * @param primitiveDataIndex where in the drawn object's custom primitive data its value is read from, its first float
 *                for one of several; -1 for the material's own value ({@link #withCustomPrimitiveData}). One read
 *                from there is the object's, not the material's: no material sets it, and two objects drawn with the
 *                same material differ in it while drawn in the same batch
 */
public record MaterialParam(
        String name,
        MaterialParamType type,
        MaterialValue defaultValue,
        float min,
        float max,
        UnboundTexture unbound,
        String tip,
        int primitiveDataIndex) {

    /** How many floats of custom primitive data an object carries: Unreal's {@code NumCustomPrimitiveDataFloats}. */
    public static final int CUSTOM_PRIMITIVE_DATA_FLOATS = 36;

    public MaterialParam {
        if (defaultValue.type() != type) {
            throw new IllegalArgumentException(
                    "parameter '" + name + "' is " + type + " but its default is " + defaultValue.type());
        }
        unbound = unbound == null ? UnboundTexture.MISSING : unbound;
        tip = tip == null ? "" : tip;
        if (primitiveDataIndex >= 0
                && (primitiveDataIndex >= CUSTOM_PRIMITIVE_DATA_FLOATS || !type.isNumeric() || type.floats() < 1)) {
            throw new IllegalArgumentException("parameter '" + name + "' cannot be read from custom primitive data "
                    + primitiveDataIndex + " as a " + type);
        }
        primitiveDataIndex = Math.max(-1, primitiveDataIndex);
    }

    public MaterialParam(
            String name,
            MaterialParamType type,
            MaterialValue defaultValue,
            float min,
            float max,
            UnboundTexture unbound,
            String tip) {
        this(name, type, defaultValue, min, max, unbound, tip, -1);
    }

    public MaterialParam(
            String name,
            MaterialParamType type,
            MaterialValue defaultValue,
            float min,
            float max,
            UnboundTexture unbound) {
        this(name, type, defaultValue, min, max, unbound, "");
    }

    /** The same parameter with the editor's row saying {@code text} about it. */
    public MaterialParam withTip(String text) {
        return new MaterialParam(name, type, defaultValue, min, max, unbound, text, primitiveDataIndex);
    }

    /**
     * The same parameter read from the drawn object's custom primitive data from {@code index}, or the material's own
     * value for -1. A plain shader's fragment stage declares it as before, alone on its line: {@code uniform vec4 Glow;}.
     *
     * @throws IllegalArgumentException for a texture, an integer or a boolean, or an index past the last float
     */
    public MaterialParam withCustomPrimitiveData(int index) {
        return new MaterialParam(name, type, defaultValue, min, max, unbound, tip, index);
    }

    /** Whether its value is the drawn object's custom primitive data rather than the material's: see the record. */
    public boolean usesCustomPrimitiveData() {
        return primitiveDataIndex >= 0;
    }

    /** A texture that draws the missing-texture checker while unbound, so an unassigned one is seen. */
    public static MaterialParam texture(String name) {
        return texture(name, UnboundTexture.MISSING);
    }

    public static MaterialParam texture(String name, UnboundTexture unbound) {
        return new MaterialParam(
                name, MaterialParamType.TEXTURE, MaterialValue.texture(TextureBinding.NONE), 0f, 0f, unbound);
    }

    public static MaterialParam color(String name, float r, float g, float b, float a) {
        return new MaterialParam(name, MaterialParamType.COLOR, MaterialValue.color(r, g, b, a), 0f, 0f, null);
    }

    public static MaterialParam scalar(String name, float value, float min, float max) {
        return new MaterialParam(name, MaterialParamType.FLOAT, MaterialValue.scalar(value), min, max, null);
    }

    public static MaterialParam bool(String name, boolean value) {
        return new MaterialParam(name, MaterialParamType.BOOL, MaterialValue.bool(value), 0f, 0f, null);
    }

    /** What an unbound texture parameter samples. */
    public enum UnboundTexture {
        /** The missing-texture checker — for the texture a surface is drawn with, so forgetting it shows. */
        MISSING,
        /** One white pixel — for a texture that multiplies something, so leaving it unbound changes nothing. */
        WHITE,
        /** One black pixel — for a texture that is added, so leaving it unbound adds nothing. */
        BLACK
    }
}
