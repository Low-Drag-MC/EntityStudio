package com.lowdragmc.entitystudio.core.rigvm;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * How a value made of other values is written as text: an array as {@code [a; b; c]}, a value with named parts as
 * {@code name=text; name=text}. A part's own text goes in escaped ({@link #escape}), so a part may hold any text at
 * all, another array or another value with parts included, and still be read back exactly.
 *
 * <p>Escaping puts a backslash before {@code \ ; [ ] =}, and before whitespace at either end of the text, which would
 * otherwise be taken for the space around a separator.
 */
public final class RigValueText {

    private RigValueText() {}

    private static boolean special(char c) {
        return c == '\\' || c == ';' || c == '[' || c == ']' || c == '=';
    }

    /** {@code text} with a backslash before every character that would be read as part of the frame around it. */
    public static String escape(String text) {
        int last = text.length() - 1;
        StringBuilder out = null;
        for (int i = 0; i <= last; i++) {
            char c = text.charAt(i);
            if (special(c) || ((i == 0 || i == last) && Character.isWhitespace(c))) {
                if (out == null) {
                    out = new StringBuilder(text.length() + 8).append(text, 0, i);
                }
                out.append('\\');
            }
            if (out != null) {
                out.append(c);
            }
        }
        return out == null ? text : out.toString();
    }

    /** Takes the backslashes {@link #escape} put in back out. */
    public static String unescape(String text) {
        int first = text.indexOf('\\');
        if (first < 0) {
            return text;
        }
        StringBuilder out = new StringBuilder(text.length()).append(text, 0, first);
        for (int i = first; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\\' && i + 1 < text.length()) {
                c = text.charAt(++i);
            }
            out.append(c);
        }
        return out.toString();
    }

    /** Whether the character at {@code at} has a backslash of its own before it. */
    public static boolean isEscaped(String text, int at) {
        int backslashes = 0;
        for (int i = at - 1; i >= 0 && text.charAt(i) == '\\'; i--) {
            backslashes++;
        }
        return (backslashes & 1) == 1;
    }

    /** Where the first {@code c} at or after {@code from} is that is not escaped, or -1. */
    public static int find(String text, char c, int from) {
        for (int i = from; i < text.length(); i++) {
            char at = text.charAt(i);
            if (at == '\\') {
                i++;
            } else if (at == c) {
                return i;
            }
        }
        return -1;
    }

    /**
     * {@code text} cut at every {@code separator} that is not escaped. Each part has the whitespace around it taken
     * off and is otherwise still escaped: {@link #unescape} it to have what was written.
     */
    public static List<String> split(String text, char separator) {
        List<String> parts = new ArrayList<>();
        int start = 0;
        while (true) {
            int end = find(text, separator, start);
            parts.add(trim(text.substring(start, end < 0 ? text.length() : end)));
            if (end < 0) {
                return parts;
            }
            start = end + 1;
        }
    }

    /** The whitespace at either end taken off, except an escaped character at the end. */
    private static String trim(String text) {
        int start = 0;
        int end = text.length();
        while (start < end && Character.isWhitespace(text.charAt(start))) {
            start++;
        }
        while (end > start && Character.isWhitespace(text.charAt(end - 1)) && !isEscaped(text, end - 1)) {
            end--;
        }
        return text.substring(start, end);
    }

    /** Writes the parts of a value as {@code name=text; name=text}, each part's text escaped. */
    public static final class Fields {
        private final StringBuilder text = new StringBuilder();

        public Fields add(String name, String value) {
            if (!text.isEmpty()) {
                text.append("; ");
            }
            text.append(name).append('=').append(escape(value));
            return this;
        }

        @Override
        public String toString() {
            return text.toString();
        }
    }

    /**
     * Reads {@code name=text; name=text} back: each part's name and its text as it was before it was escaped, in the
     * order written. Empty for empty text.
     *
     * @throws IllegalArgumentException for a part that has no {@code =}, or a name written twice
     */
    public static Map<String, String> readFields(String text) {
        Map<String, String> fields = new LinkedHashMap<>();
        if (text.isBlank()) {
            return fields;
        }
        for (String part : split(text, ';')) {
            int equals = find(part, '=', 0);
            if (equals < 0) {
                throw new IllegalArgumentException("'" + part + "' is not name=value");
            }
            String name = part.substring(0, equals).trim();
            if (fields.put(name, unescape(trim(part.substring(equals + 1)))) != null) {
                throw new IllegalArgumentException(name + " is written twice");
            }
        }
        return fields;
    }

    /**
     * An array as text: its elements' texts, escaped, between brackets. An array of one element whose text is empty
     * is {@code [ ]}, to tell it from the array of none, {@code []}.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static String formatArray(RigArray array) {
        RigType element = array.elementType();
        StringBuilder out = new StringBuilder("[");
        for (int i = 0; i < array.size(); i++) {
            if (i > 0) {
                out.append("; ");
            }
            Object value =
                    switch (element.lane()) {
                        case FLOAT -> array.getFloat(i);
                        case INT -> {
                            int raw = array.getInt(i);
                            if (element == RigType.BOOL) {
                                yield raw != 0;
                            }
                            yield element.isEnum() ? element.constants()[raw] : raw;
                        }
                        case OBJECT -> array.get(i);
                    };
            out.append(escape(element.format(value)));
        }
        if (array.size() == 1 && out.length() == 1) {
            out.append(' ');
        }
        return out.append(']').toString();
    }

    /** Reads what {@link #formatArray} wrote. */
    static RigArray parseArray(RigType<?> element, String text) {
        String framed = text.trim();
        if (!framed.startsWith("[") || !framed.endsWith("]") || isEscaped(framed, framed.length() - 1)) {
            throw new IllegalArgumentException("an array is written [a; b]");
        }
        String inner = framed.substring(1, framed.length() - 1);
        RigArray array = new RigArray(element);
        if (inner.isEmpty()) {
            return array;
        }
        for (String part : split(inner, ';')) {
            if (!array.add(element.parse(unescape(part)))) {
                throw new IllegalArgumentException("longer than an array may be");
            }
        }
        return array;
    }
}
