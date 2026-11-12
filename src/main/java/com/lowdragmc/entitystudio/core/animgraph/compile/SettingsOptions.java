package com.lowdragmc.entitystudio.core.animgraph.compile;

import com.lowdragmc.entitystudio.core.animgraph.control.PinHiddenByDefault;
import com.lowdragmc.entitystudio.core.animgraph.control.PinShownByDefault;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveCodec;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import org.joml.Vector3f;

/**
 * <b>Fills a settings object from a node's options, field by field.</b>
 *
 * <p>A settings class — {@code SkeletalControlAlpha}, {@code AnimDynamicsSettings} — is one table:
 * its public {@code @Configurable} fields name the properties, their types pick the editor, their
 * initialisers are the defaults. The editor already builds its Inspector rows and its option ids
 * off that table by reflection; this is the same walk on the compiler's side, so the third copy of
 * the list (a hand-written {@code settings.x = node.floatOption("x", settings.x)} per property)
 * does not exist and cannot fall out of step.
 *
 * <p>The option id is the field's name; a field whose type is itself a settings class is walked
 * with its name as a prefix ({@code alphaScaleBiasClamp/clampMin}) — Unreal's property path, and
 * the shape its details panel shows. An option that is absent leaves the field at its default,
 * which is how a graph saved before a property existed keeps working.
 *
 * <p>Compile-time only: one reflective walk per node per compile, never per frame.
 */
public final class SettingsOptions {

    /**
     * What joins a nested table's name to its field's in an option id. ⚠️ Not Unreal's {@code .}:
     * an option is a port to the toolkit, and {@code PortModel.validateId} rejects a dot because
     * sub-ports use it.
     */
    public static final String NESTED = "/";

    private SettingsOptions() {}

    /** Reads every option under {@code prefix} into {@code settings}; {@code ""} for the top level. */
    public static void read(IRNode node, String prefix, Object settings) {
        for (Field field : settings.getClass().getFields()) {
            if (Modifier.isStatic(field.getModifiers()) || field.getAnnotation(Configurable.class) == null) {
                continue;
            }
            String key = prefix.isEmpty() ? field.getName() : prefix + NESTED + field.getName();
            try {
                readField(node, key, field, settings);
            } catch (IllegalAccessException e) {
                throw new IllegalStateException("cannot read " + key, e);
            }
        }
    }

    /** Whether a field's type is a settings class of its own — walked as a group rather than read as a value. */
    public static boolean isNested(Class<?> type) {
        if (type.isPrimitive()
                || type.isEnum()
                || type == String.class
                || type == BoneName.class
                || type == Vector3f.class
                || type == RichCurve.class) {
            return false;
        }
        for (Field field : type.getFields()) {
            if (!Modifier.isStatic(field.getModifiers()) && field.getAnnotation(Configurable.class) != null) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether an author may promote this field to a pin — it carries Unreal's metadata for it
     * ({@link PinHiddenByDefault} / {@link PinShownByDefault}). A field without either can never be
     * one, which is Unreal's rule too.
     */
    public static boolean isPinnable(Field field) {
        return field.isAnnotationPresent(PinHiddenByDefault.class)
                || field.isAnnotationPresent(PinShownByDefault.class);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void readField(IRNode node, String key, Field field, Object settings) throws IllegalAccessException {
        Class<?> type = field.getType();
        if (type == float.class) {
            field.setFloat(settings, node.floatOption(key, field.getFloat(settings)));
        } else if (type == int.class) {
            field.setInt(settings, node.intOption(key, field.getInt(settings)));
        } else if (type == boolean.class) {
            field.setBoolean(settings, node.boolOption(key, field.getBoolean(settings)));
        } else if (type == String.class) {
            field.set(settings, node.stringOption(key, (String) field.get(settings)));
        } else if (type.isEnum()) {
            String name = node.stringOption(key, "");
            if (!name.isEmpty()) {
                try {
                    field.set(settings, Enum.valueOf((Class<Enum>) type, name));
                } catch (IllegalArgumentException unknown) {
                    // a name from another build: the default stands, as it does for a missing option
                }
            }
        } else if (type == BoneName.class) {
            field.set(settings, BoneName.of(node.stringOption(key, "")));
        } else if (type == Vector3f.class) {
            float[] xyz = node.floatArrayOption(key);
            if (xyz.length == 3) {
                ((Vector3f) field.get(settings)).set(xyz[0], xyz[1], xyz[2]);
            }
        } else if (type == RichCurve.class) {
            // the curve as text (RichCurveCodec.toText): an option holds only strings; unreadable is no keys, linear
            field.set(settings, RichCurveCodec.fromText(node.stringOption(key, "")));
        } else if (isNested(type)) {
            read(node, key, field.get(settings));
        } else {
            throw new IllegalStateException("no option reader for " + key + ": " + type);
        }
    }
}
