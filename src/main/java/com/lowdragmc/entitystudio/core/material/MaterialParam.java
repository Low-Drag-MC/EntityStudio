package com.lowdragmc.entitystudio.core.material;

/**
 * One parameter a shader declares: its name, its type, the value it has until a material says
 * otherwise, and — for a scalar — the range an editor's slider should offer. Unity's
 * {@code Properties} block entry; Unreal's parameter node with its default.
 *
 * @param min the slider's lower bound for a FLOAT, ignored otherwise
 * @param max the slider's upper bound for a FLOAT, ignored otherwise
 */
public record MaterialParam(String name, MaterialParamType type, MaterialValue defaultValue, float min, float max) {

    public MaterialParam {
        if (defaultValue.type() != type) {
            throw new IllegalArgumentException("parameter '" + name + "' is " + type
                    + " but its default is " + defaultValue.type());
        }
    }

    public static MaterialParam texture(String name) {
        return new MaterialParam(name, MaterialParamType.TEXTURE, MaterialValue.texture(TextureBinding.NONE), 0f, 0f);
    }

    public static MaterialParam color(String name, float r, float g, float b, float a) {
        return new MaterialParam(name, MaterialParamType.COLOR, MaterialValue.color(r, g, b, a), 0f, 0f);
    }

    public static MaterialParam scalar(String name, float value, float min, float max) {
        return new MaterialParam(name, MaterialParamType.FLOAT, MaterialValue.scalar(value), min, max);
    }

    public static MaterialParam bool(String name, boolean value) {
        return new MaterialParam(name, MaterialParamType.BOOL, MaterialValue.bool(value), 0f, 0f);
    }
}
