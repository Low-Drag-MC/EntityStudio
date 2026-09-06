package com.lowdragmc.entitystudio.core.material;

/**
 * The kinds of value a shader parameter can hold — what a {@link MaterialValue} is typed as and
 * what the material editor picks a row for. Unity's {@code ShaderPropertyType} minus the ones
 * Minecraft's shaders cannot take.
 */
public enum MaterialParamType {
    FLOAT(1),
    VEC2(2),
    VEC3(3),
    VEC4(4),
    /** RGBA in 0..1, edited with a colour picker; four floats to a shader. */
    COLOR(4),
    INT(0),
    BOOL(0),
    /** A {@link TextureBinding}: a texture by name, or an engine-provided source. */
    TEXTURE(0);

    private final int floats;

    MaterialParamType(int floats) {
        this.floats = floats;
    }

    /** How many floats a value of this type carries; 0 for the kinds that are not numbers. */
    public int floats() {
        return floats;
    }

    public boolean isNumeric() {
        return floats > 0;
    }
}
