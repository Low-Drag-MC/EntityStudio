package com.lowdragmc.entitystudio.runtime.sequence.track;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.material.MaterialParamType;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.Nullable;

/**
 * How many numbers a keyed material parameter or custom primitive data channel has, each a curve of its own, and how
 * an editor shows them.
 *
 * @implNote Unreal's parameter sections key scalars, two- and three-number vectors, and colours.
 */
public enum ParameterKind {
    SCALAR(1),
    VECTOR2(2),
    VECTOR3(3),
    /** Red, green, blue, alpha; past 1 brighter than white. A four-number vector is keyed as one, as Unreal keys it. */
    COLOR(4);

    private final int channels;

    ParameterKind(int channels) {
        this.channels = channels;
    }

    public int channels() {
        return channels;
    }

    /** What a channel with no keys holds: a colour's white, as Unreal writes an unkeyed colour channel; 0 for the rest. */
    public float unkeyed() {
        return this == COLOR ? 1f : 0f;
    }

    /** Each channel's value at {@code time} into {@code into}, which holds at least {@link #channels}. */
    void eval(List<RichCurve> curves, float time, float[] into) {
        for (int i = 0; i < channels; i++) {
            RichCurve curve = i < curves.size() ? curves.get(i) : null;
            into[i] = curve == null || curve.isEmpty() ? unkeyed() : curve.eval(time, unkeyed());
        }
    }

    /** As many empty curves as it has channels, or {@code given} padded or cut to that many. */
    List<RichCurve> fit(List<RichCurve> given) {
        List<RichCurve> out = new ArrayList<>(channels);
        for (int i = 0; i < channels; i++) {
            out.add(i < given.size() ? given.get(i) : new RichCurve());
        }
        return List.copyOf(out);
    }

    static boolean anyKeyed(List<RichCurve> curves) {
        for (RichCurve curve : curves) {
            if (!curve.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    static ParameterKind byId(String id) {
        for (ParameterKind kind : values()) {
            if (kind.id().equals(id)) {
                return kind;
            }
        }
        return SCALAR;
    }

    /**
     * The kind a parameter of the shader's type is keyed as; null for one with nothing to key (a texture, a switch).
     *
     * @param material keyed on its materials, which take no two-number vector, rather than read from custom data
     */
    @Nullable
    public static ParameterKind of(MaterialParamType type, boolean material) {
        return switch (type) {
            case FLOAT -> SCALAR;
            case VEC2 -> material ? null : VECTOR2;
            case VEC3 -> VECTOR3;
            case VEC4, COLOR -> COLOR;
            default -> null;
        };
    }
}
