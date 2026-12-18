package com.lowdragmc.entitystudio.runtime.debug;

import com.lowdragmc.entitystudio.core.montage.DynamicMontage;
import com.lowdragmc.entitystudio.runtime.entity.StudioBodied;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import java.util.Collection;
import java.util.Locale;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3dc;
import org.joml.Vector3fc;

/**
 * How the debugger writes a number or a name — one way, on both sides: a server reading that formats a value
 * ({@code MoverReading}) and a client debugger that formats another must not come to show the same quantity two ways.
 */
public final class DebugText {

    /** How many of a list's elements {@link #value} writes out before the rest is "…". */
    private static final int LIST_SHOWN = 3;

    private DebugText() {}

    /**
     * An asset reference, short enough to read.
     *
     * <p>Shortened here and not in the reading. A library reference can be a whole file path —
     * {@code file(./ldlib2/assets/…/name.es_ability.nbt)} — most of a panel's width for a short name. But the full
     * reference is what an author would paste into a field, so a reading keeps it and only the drawing is abbreviated.
     */
    public static String shortId(String id) {
        DynamicMontage dynamic = DynamicMontage.parse(id);
        if (dynamic != null) {
            // a clip played as a montage: the clip, and where and how many times
            return shortId(dynamic.clip()) + " on " + dynamic.slot()
                    + (dynamic.playCount() == 1f ? "" : " x" + number(dynamic.playCount()));
        }
        String text = id;
        int open = text.indexOf('(');
        int close = text.lastIndexOf(')');
        if (open >= 0 && close > open) {
            text = text.substring(open + 1, close);
        }
        int slash = Math.max(text.lastIndexOf('/'), text.lastIndexOf('\\'));
        if (slash >= 0) {
            text = text.substring(slash + 1);
        }
        int dot = text.indexOf('.');
        return dot > 0 ? text.substring(0, dot) : text;
    }

    /** Short, and without a trailing {@code .0} on a number that has not got one. */
    public static String number(float value) {
        if (value == Math.rint(value) && Math.abs(value) < 1e7f) {
            return String.valueOf((long) value);
        }
        return String.format(Locale.ROOT, "%.2f", value);
    }

    /** Two decimals, always — for the columns of a vector, which should line up from line to line. */
    public static String fixed(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    /** An enum constant as a debugger writes it: {@code AUTONOMOUS_PROXY} → {@code autonomous proxy}. */
    public static String lower(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    /** An angle, in degrees, to a tenth — every yaw, pitch and roll the debugger writes, so two never disagree. */
    public static String degrees(float value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    /**
     * At most {@code max} characters, the last of them an ellipsis when anything was cut. Never between the
     * two halves of a surrogate pair: the lone half goes over the wire as {@code ?}, and a client comparing its
     * own text with the server's then sees a difference that is not there.
     */
    public static String capped(String text, int max) {
        if (text.length() <= max) {
            return text;
        }
        int end = Math.max(0, max - 1);
        if (end > 0 && Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end) + "…";
    }

    /**
     * A value of whatever type, as the debugger writes it — a script's variable, a blueprint's reference variable: what
     * Unreal's watch writes for a property ({@code FKismetDebugUtilities::GetDebugInfoInternal},
     * {@code FPropertyInstanceInfo}), in this project's terms. {@code none} for nothing (Unreal's {@code None}); a
     * number as {@link #number}; an object of a tree by its name; a component as {@code type@object}; a body by
     * its own name, its prefab or its type, and its id; a vector as its columns; a list by its size and its first
     * few — where Unreal writes {@code Num=N} and lists the elements as children.
     *
     * <p>The same text on every machine. A script runs on every copy of its body and the debugger
     * compares two copies by this text, so nothing in it may depend on the reader's language: a body is written by
     * its type's id, never by a translated name.
     */
    public static String value(@Nullable Object value) {
        return value(value, true);
    }

    private static String value(@Nullable Object value, boolean openLists) {
        if (value == null) {
            return "none";
        }
        if (value instanceof Boolean flag) {
            return flag ? "true" : "false";
        }
        if (value instanceof Float || value instanceof Double) {
            return number(((Number) value).floatValue());
        }
        if (value instanceof Number whole) {
            return whole.toString();
        }
        if (value instanceof CharSequence text) {
            return text.isEmpty() ? "\"\"" : text.toString();
        }
        if (value instanceof Enum<?> constant) {
            return lower(constant);
        }
        if (value instanceof ESObject object) {
            return object.name().isEmpty() ? "(unnamed)" : object.name();
        }
        if (value instanceof ESComponent component) {
            ESObject owner = component.owner();
            return component.type() + "@" + (owner == null ? "?" : value(owner, false));
        }
        if (value instanceof Entity entity) {
            return entity(entity) + " #" + entity.getId();
        }
        if (value instanceof Vector3fc vector) {
            return fixed(vector.x()) + ", " + fixed(vector.y()) + ", " + fixed(vector.z());
        }
        if (value instanceof Vector3dc vector) {
            return fixed(vector.x()) + ", " + fixed(vector.y()) + ", " + fixed(vector.z());
        }
        if (value instanceof Vec3 vector) {
            return fixed(vector.x) + ", " + fixed(vector.y) + ", " + fixed(vector.z);
        }
        if (value instanceof Collection<?> list) {
            if (!openLists || list.isEmpty()) {
                return "[" + list.size() + "]";
            }
            StringBuilder text = new StringBuilder("[").append(list.size()).append("] ");
            int shown = 0;
            for (Object element : list) {
                if (shown == LIST_SHOWN) {
                    text.append(", …");
                    break;
                }
                // one level down only: a list of lists is its sizes, not a wall of brackets
                text.append(shown == 0 ? "" : ", ").append(value(element, false));
                shown++;
            }
            return text.toString();
        }
        if (value instanceof Map<?, ?> map) {
            return "{" + map.size() + "}";
        }
        return String.valueOf(value);
    }

    /**
     * A body, the same on every machine — what a server reading and a client's own copy name it by, so the two can be
     * compared: its own name, else the prefab a studio body is, else a player's, else its type's id. Not the type's
     * translated name, which {@code DebugNames.entity} uses to label a row on screen: a server
     * reads in its language and a client in its own, and "Pig" ≠ "猪" is not a disagreement.
     */
    public static String entity(Entity entity) {
        if (entity.hasCustomName() && entity.getCustomName() != null) {
            return entity.getCustomName().getString();
        }
        if (entity instanceof StudioBodied body) {
            ResourceLocation prefab = body.prefabRef();
            if (prefab != null) {
                return PrefabLoader.displayName(prefab);
            }
        }
        if (entity instanceof Player player) {
            return player.getGameProfile().getName();
        }
        return EntityType.getKey(entity.getType()).getPath();
    }
}
