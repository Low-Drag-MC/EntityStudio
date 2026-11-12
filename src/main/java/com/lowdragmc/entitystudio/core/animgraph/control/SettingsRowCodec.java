package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3f;

/**
 * <b>One row of a list, as text</b> — how a settings table becomes one entry of a packed list
 * option: {@code field=value|field=value|…}, the fields being the table's public
 * {@code @Configurable} ones.
 *
 * <p>By <b>name</b>, not by position: the hand-written codecs of the Anim Dynamics rows
 * ({@code AnimPhysSphericalLimit.write}) write fields in a fixed order, and adding one in the
 * middle would re-read every saved row wrong. A named field can be added, removed or moved and an
 * old row still opens with its values in the right places and the new field at its default.
 *
 * <p>Separators: {@code |} between fields and {@code =} after a name — neither appears in a bone
 * name or a curve name; a vector is {@code x,y,z}. The rows of a list are joined with {@code ;} by
 * whoever holds the list (the same separator the Anim Dynamics lists use).
 *
 * <p>⚠️ A malformed value is the default, never an exception: a row from a newer build or a
 * hand-edited file opens with one odd leg rather than taking the blueprint down.
 */
public final class SettingsRowCodec {

    public static final String FIELD_SEPARATOR = "|";

    private SettingsRowCodec() {}

    public static String write(Object row) {
        StringBuilder text = new StringBuilder();
        for (Field field : fields(row.getClass())) {
            if (!text.isEmpty()) {
                text.append(FIELD_SEPARATOR);
            }
            text.append(field.getName()).append('=').append(writeValue(get(field, row)));
        }
        return text.toString();
    }

    /** Reads {@code text} into {@code row} — which starts at its defaults — and hands it back. */
    public static <T> T parse(String text, T row) {
        if (text == null || text.isBlank()) {
            return row;
        }
        for (String part : text.split("\\|", -1)) {
            int eq = part.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String name = part.substring(0, eq).trim();
            String value = part.substring(eq + 1);
            for (Field field : fields(row.getClass())) {
                if (field.getName().equals(name)) {
                    parseInto(field, row, value);
                    break;
                }
            }
        }
        return row;
    }

    private static String writeValue(Object value) {
        if (value instanceof Vector3f v) {
            return v.x + "," + v.y + "," + v.z;
        }
        if (value instanceof BoneName bone) {
            return bone.name();
        }
        if (value instanceof Enum<?> constant) {
            return constant.name();
        }
        return String.valueOf(value);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void parseInto(Field field, Object row, String value) {
        Class<?> type = field.getType();
        try {
            if (type == float.class) {
                field.setFloat(row, parseFloat(value, field.getFloat(row)));
            } else if (type == int.class) {
                try {
                    field.setInt(row, Integer.parseInt(value.trim()));
                } catch (NumberFormatException ignored) {
                    // the default stands
                }
            } else if (type == boolean.class) {
                field.setBoolean(row, Boolean.parseBoolean(value.trim()));
            } else if (type == String.class) {
                field.set(row, value);
            } else if (type == BoneName.class) {
                field.set(row, BoneName.of(value));
            } else if (type.isEnum()) {
                try {
                    field.set(row, Enum.valueOf((Class<Enum>) type, value.trim()));
                } catch (IllegalArgumentException ignored) {
                    // a constant from another build: the default stands
                }
            } else if (type == Vector3f.class) {
                String[] xyz = value.split(",");
                if (xyz.length == 3) {
                    Vector3f into = (Vector3f) field.get(row);
                    into.set(parseFloat(xyz[0], into.x), parseFloat(xyz[1], into.y), parseFloat(xyz[2], into.z));
                }
            } else {
                throw new IllegalStateException("no row codec for "
                        + field.getDeclaringClass().getSimpleName() + "." + field.getName() + ": " + type);
            }
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    private static float parseFloat(String text, float fallback) {
        try {
            return Float.parseFloat(text.trim());
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static Object get(Field field, Object row) {
        try {
            return field.get(row);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<Field> fields(Class<?> table) {
        List<Field> fields = new ArrayList<>();
        for (Field field : table.getFields()) {
            if (!Modifier.isStatic(field.getModifiers()) && field.getAnnotation(Configurable.class) != null) {
                fields.add(field);
            }
        }
        return fields;
    }
}
