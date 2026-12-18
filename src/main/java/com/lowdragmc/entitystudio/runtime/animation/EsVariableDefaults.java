package com.lowdragmc.entitystudio.runtime.animation;

import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.kilagraph.graph.type.Vectors;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.constant.Constant;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2d;
import org.joml.Vector2f;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.joml.Vector4d;
import org.joml.Vector4f;

/**
 * A declaration's default value, as the float components the parameter block is laid out with.
 *
 * <p>The two sides of one variable keep their own idea of a default and neither is wrong: the
 * blackboard holds a {@link Constant} — a {@code Vector3f}, a {@code Boolean}, whatever the type is,
 * with an editor row and a codec — while a compiled graph holds {@code width()} consecutive floats,
 * because that is what {@code ExprProgram} reads. This is the only place that converts, so there is
 * one answer to "what does this variable start at" rather than one per caller.
 *
 * <p>A reference variable has no numbers and no numeric default, and that is not an omission: a
 * runtime-only one (an entity, a level) points at whatever its owner sets, and an asset one's
 * declared default is a path, read by {@link #readReference}. {@link #read} returns an empty array
 * for one, which is exactly the width the IR expects.
 */
public final class EsVariableDefaults {

    private EsVariableDefaults() {}

    /**
     * The asset a reference variable was declared pointing at, or {@code null}.
     *
     * <p>The same initialization constant {@link #read} reads a number out of — the blackboard's type
     * handle gives an asset variable a library picker, and the picker writes the path there. A
     * runtime-only reference ({@code Entity}, {@code Level}) has nothing in it, which is the
     * {@code null} case rather than a failure.
     */
    @Nullable
    public static String readReference(VariableDeclarationModelBase declaration) {
        Constant initial = declaration.getInitializationModel();
        Object value = initial == null ? null : initial.getValue();
        return value instanceof String ref && !ref.isEmpty() ? ref : null;
    }

    /**
     * The declaration's initial value spread over the type's components.
     *
     * <p>A declaration with no initialization model — which is every variable LDLib2 does not
     * consider to {@code requiresInitialization} — reads as the type's own defaults rather than as
     * zeros, so a type whose X starts at 1 keeps that promise.
     */
    public static float[] read(VariableDeclarationModelBase declaration, VarType type) {
        if (type.isReference()) {
            return new float[0];
        }
        Constant initial = declaration.getInitializationModel();
        Object value = initial == null ? null : initial.getValue();
        if (value == null) {
            return type.defaults();
        }
        float[] out = type.defaults();
        switch (value) {
            case Number number -> out[0] = number.floatValue();
            case Boolean flag -> out[0] = flag ? 1f : 0f;
            case Vector2f vec -> copy(out, vec.x, vec.y);
            case Vector3f vec -> copy(out, vec.x, vec.y, vec.z);
            case Vector4f vec -> copy(out, vec.x, vec.y, vec.z, vec.w);
            case Vector2d vec -> copy(out, (float) vec.x, (float) vec.y);
            case Vector3d vec -> copy(out, (float) vec.x, (float) vec.y, (float) vec.z);
            case Vector4d vec -> copy(out, (float) vec.x, (float) vec.y, (float) vec.z, (float) vec.w);
            default -> {
                // A value of a shape nothing here knows how to flatten. The type said it was
                // numeric, so the slots exist; leaving them at the type's own defaults is the only
                // honest answer, and it is the same one an absent initializer gets.
            }
        }
        return out;
    }

    /**
     * Sets the declaration's initial value from float components — the inverse of {@link #read}.
     *
     * <p>Used where a caller has the numbers and not the object: migrating a document written when
     * the table was ours, and the pose graph's own inspector rows.
     */
    public static void write(VariableDeclarationModelBase declaration, VarType type, float[] values) {
        if (type.isReference() || values.length == 0) {
            return;
        }
        Constant initial = declaration.getInitializationModel();
        if (initial == null) {
            declaration.createInitializationValue();
            initial = declaration.getInitializationModel();
        }
        if (initial == null) {
            return;
        }
        Object packed = pack(declaration, type, values);
        if (packed != null) {
            initial.setValue(packed);
        }
    }

    /**
     * Scalar shorthand — "this variable starts at 1".
     *
     * <p>Silently does nothing for a width-zero or multi-component type: one number cannot say what a
     * vector's default is, and spreading it over every component would produce {@code (1, 1, 1)} for
     * a facing that was meant to be {@code (0, 0, 1)}.
     */
    public static void set(@Nullable VariableDeclarationModelBase declaration, float value) {
        if (declaration == null) {
            return;
        }
        VarType type = EsVarTypes.of(declaration.getDataTypeHandle());
        if (type.width() == 1) {
            write(declaration, type, new float[] {value});
        }
    }

    /**
     * The float components as the declared Java type.
     *
     * <p>Asked of the declaration, not of the {@link VarType}: an {@code int} and a {@code long} are
     * both width 1 and {@code VarType.INT}, and handing a {@code Float} to a {@code long} constant is
     * how a value saves without its value (the same trap {@code ScriptVariableKinds.coerced} exists
     * for).
     */
    private static Object pack(VariableDeclarationModelBase declaration, VarType type, float[] values) {
        if (type.width() > 1) {
            Object packed =
                    switch (type.width()) {
                        case 2 -> new Vector2f(values[0], values[1]);
                        case 3 -> new Vector3f(values[0], values[1], values[2]);
                        case 4 -> new Vector4f(values[0], values[1], values[2], values[3]);
                        default -> null; // a width nothing has a Java shape for keeps its declared default
                    };
            // a double vector declaration takes its own precision, or the constant would not encode
            Object converted =
                    declaration.getDataType() instanceof Class<?> declared ? Vectors.convert(packed, declared) : null;
            return converted == null ? packed : converted;
        }
        java.lang.reflect.Type declared = declaration.getDataType();
        float value = values[0];
        if (declared == boolean.class || declared == Boolean.class) {
            return value > 0.5f;
        }
        if (declared == int.class || declared == Integer.class) {
            return (int) value;
        }
        if (declared == long.class || declared == Long.class) {
            return (long) value;
        }
        if (declared == short.class || declared == Short.class) {
            return (short) value;
        }
        if (declared == byte.class || declared == Byte.class) {
            return (byte) value;
        }
        if (declared == double.class || declared == Double.class) {
            return (double) value;
        }
        return value;
    }

    private static void copy(float[] out, float... components) {
        System.arraycopy(components, 0, out, 0, Math.min(out.length, components.length));
    }
}
