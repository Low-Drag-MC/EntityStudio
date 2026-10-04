package com.lowdragmc.entitystudio.runtime.debug;

import java.util.Locale;

/**
 * <b>How the debugger writes a number or a name</b> — one way, on both sides: a server reading that
 * formats a value ({@code MoverReading}) and a client debugger that formats another must not come to show
 * the same quantity two ways.
 */
public final class DebugText {

    private DebugText() {
    }

    /**
     * An asset reference, short enough to read.
     *
     * <p>⚠️ Shortened <b>here</b> and not in the reading. A library reference can be a whole file
     * path — {@code file(./ldlib2/assets/…/debugdemoswing.es_ability.nbt)} — which is 70 characters
     * of panel for a name of eleven, and the first screenshot of this overlay was mostly that. But
     * the full reference is what an author would paste into a field, so a reading keeps it and only
     * the drawing is abbreviated.
     */
    public static String shortId(String id) {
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
}
