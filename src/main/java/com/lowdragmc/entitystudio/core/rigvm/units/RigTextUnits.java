package com.lowdragmc.entitystudio.core.rigvm.units;

import com.lowdragmc.entitystudio.core.rigvm.BoolRef;
import com.lowdragmc.entitystudio.core.rigvm.IntRef;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigUnit;
import com.lowdragmc.entitystudio.core.rigvm.ValueRef;

/**
 * Text: taking it apart, putting it together, and the numbers in it. For the names a construction gives what it
 * makes, and the names it finds what it is given by.
 *
 * <p>These make a new string each time they run, as text has to. They are for an event that runs once, not for one
 * that runs every frame.
 *
 * @implNote Unreal's {@code RigVMFunction_String*}, node for node. Its {@code RigVMFunction_Name*} are the same
 *     nodes over again for its other kind of text; there is one kind here. Three things differ on purpose. Split
 *     gives a text with no separator in it back whole, where Unreal gives nothing. Pad Integer asked for a number
 *     of digits it does not pad to gives the number plain, where Unreal puts commas between its thousands. And To
 *     Integer says nothing about text that is no number beyond its {@code success}: Unreal also logs an error.
 */
public final class RigTextUnits {

    private RigTextUnits() {}

    private static final String CATEGORY = "Core|String";

    /** Two pieces of text, one after the other. */
    @RigUnit(id = "text.concat", name = "Concat", category = CATEGORY, keywords = "join,append,+", pure = true)
    public static String concat(String a, String b) {
        return a + b;
    }

    /**
     * Cuts a number of characters off a text.
     *
     * @param value     the text
     * @param count     how many characters to cut off; none or fewer leaves the text whole
     * @param fromEnd   whether they come off the end, rather than the start
     * @param remainder what is left
     * @param chopped   what was cut off
     */
    @RigUnit(id = "text.chop", name = "Chop", category = CATEGORY, keywords = "truncate,cut,trim", pure = true)
    public static void chop(
            String value,
            @RigUnit.Pin(value = "1") int count,
            @RigUnit.Pin(value = "true") boolean fromEnd,
            @RigUnit.Out ValueRef<String> remainder,
            @RigUnit.Out ValueRef<String> chopped) {
        if (value.isEmpty() || count <= 0) {
            remainder.value = value;
            chopped.value = "";
            return;
        }
        int cut = Math.min(count, value.length());
        if (fromEnd) {
            remainder.value = value.substring(0, value.length() - cut);
            chopped.value = value.substring(value.length() - cut);
        } else {
            remainder.value = value.substring(cut);
            chopped.value = value.substring(0, cut);
        }
    }

    /** A text with every place one piece of text is in it made another; a small letter is not its capital. */
    @RigUnit(id = "text.replace", name = "Replace", category = CATEGORY, keywords = "substitute,swap", pure = true)
    public static String replace(String value, String old, @RigUnit.Pin(name = "new") String replacement) {
        return old.isEmpty() ? value : value.replace(old, replacement);
    }

    /** Whether a text ends with another; a small letter is not its capital. */
    @RigUnit(id = "text.ends_with", name = "Ends With", category = CATEGORY, keywords = "suffix", pure = true)
    public static boolean endsWith(String value, String ending) {
        return !ending.isEmpty() && value.endsWith(ending);
    }

    /** Whether a text starts with another; a small letter is not its capital. */
    @RigUnit(id = "text.starts_with", name = "Starts With", category = CATEGORY, keywords = "prefix", pure = true)
    public static boolean startsWith(String value, String start) {
        return !start.isEmpty() && value.startsWith(start);
    }

    /** Whether a text has another somewhere in it; a small letter is not its capital. */
    @RigUnit(id = "text.contains", name = "Contains", category = CATEGORY, keywords = "has,includes", pure = true)
    public static boolean contains(String value, String search) {
        return !search.isEmpty() && value.contains(search);
    }

    /** How many characters a text has. */
    @RigUnit(
            id = "text.length",
            name = "Length",
            category = CATEGORY,
            keywords = "size,count",
            pure = true,
            result = "length")
    public static int length(String value) {
        return value.length();
    }

    /** A text without the spaces at its start and end. */
    @RigUnit(
            id = "text.trim_whitespace",
            name = "Trim Whitespace",
            category = CATEGORY,
            keywords = "strip",
            pure = true)
    public static String trimWhitespace(String value) {
        return value.strip();
    }

    /** A text in capitals. */
    @RigUnit(id = "text.to_uppercase", name = "To Uppercase", category = CATEGORY, keywords = "capitals", pure = true)
    public static String toUppercase(String value) {
        return value.toUpperCase(java.util.Locale.ROOT);
    }

    /** A text in small letters. */
    @RigUnit(id = "text.to_lowercase", name = "To Lowercase", category = CATEGORY, pure = true)
    public static String toLowercase(String value) {
        return value.toLowerCase(java.util.Locale.ROOT);
    }

    /** A text back to front. */
    @RigUnit(id = "text.reverse", name = "Reverse", category = CATEGORY, keywords = "backwards", pure = true)
    public static String reverse(String value) {
        return new StringBuilder(value).reverse().toString();
    }

    /** The first characters of a text: as many as asked for, or all of it when it has fewer. */
    @RigUnit(id = "text.left", name = "Left", category = CATEGORY, keywords = "start,prefix", pure = true)
    public static String left(String value, @RigUnit.Pin(value = "1") int count) {
        return value.substring(0, Math.max(0, Math.min(count, value.length())));
    }

    /** The last characters of a text: as many as asked for, or all of it when it has fewer. */
    @RigUnit(id = "text.right", name = "Right", category = CATEGORY, keywords = "end,suffix", pure = true)
    public static String right(String value, @RigUnit.Pin(value = "1") int count) {
        return value.substring(value.length() - Math.max(0, Math.min(count, value.length())));
    }

    /**
     * A stretch out of the middle of a text.
     *
     * @param start which character it starts at, the first being 0
     * @param count how many characters; below zero for all that follow
     */
    @RigUnit(id = "text.middle", name = "Middle", category = CATEGORY, keywords = "substring,mid,slice", pure = true)
    public static String middle(String value, int start, @RigUnit.Pin(value = "-1") int count) {
        int length = value.length();
        int from = Math.max(0, Math.min(start, length));
        if (count < 0) {
            return value.substring(from);
        }
        // counted from where it was asked to start, even when that is before the text does
        int to = (int) Math.max(from, Math.min((long) start + count, length));
        return value.substring(from, to);
    }

    /**
     * Where in a text another first is; a small letter is not its capital.
     *
     * @param found whether it is there at all
     * @param index which character it starts at, the first being 0; -1 when it is not there
     */
    @RigUnit(id = "text.find", name = "Find", category = CATEGORY, keywords = "search,index of", pure = true)
    public static void find(String value, String search, @RigUnit.Out BoolRef found, @RigUnit.Out IntRef index) {
        index.value = value.isEmpty() || search.isEmpty() ? -1 : value.indexOf(search);
        found.value = index.value >= 0;
    }

    /**
     * The pieces of a text between each place a separator is in it. What follows the last separator is a piece
     * only when there is something there; a text with no separator in it is its one piece. Nothing for an empty
     * text, or with no separator given.
     */
    @RigUnit(id = "text.split", name = "Split", category = CATEGORY, keywords = "divide,parts,tokens", pure = true)
    public static void split(
            String value, String separator, @RigUnit.Out @RigUnit.Pin(elements = String.class) RigArray result) {
        result.clear();
        if (value.isEmpty() || separator.isEmpty()) {
            return;
        }
        int from = 0;
        for (int at; (at = value.indexOf(separator, from)) >= 0; from = at + separator.length()) {
            if (!result.add(value.substring(from, at))) {
                return;
            }
        }
        if (from < value.length()) {
            result.add(value.substring(from));
        }
    }

    /** The texts of an array one after another, with a separator between each two. */
    @RigUnit(id = "text.join", name = "Join", category = CATEGORY, keywords = "concat,combine", pure = true)
    public static String join(@RigUnit.Pin(elements = String.class) RigArray values, String separator) {
        int count = values.size();
        if (count == 0) {
            return "";
        }
        StringBuilder joined = new StringBuilder(values.<String>get(0));
        for (int i = 1; i < count; i++) {
            joined.append(separator).append(values.<String>get(i));
        }
        return joined.toString();
    }

    /**
     * A whole number as text with zeroes in front.
     *
     * @param digits how many characters it is to have at least, from 2 to 16, the sign of a number below nothing
     *               being one of them; any other number of digits gives the number as it is
     */
    @RigUnit(
            id = "text.pad_integer",
            name = "Pad Integer",
            category = CATEGORY,
            keywords = "zero,format,number",
            pure = true)
    public static String padInteger(int value, @RigUnit.Pin(value = "4") int digits) {
        String text = Integer.toString(value);
        if (digits < 2 || digits > 16 || text.length() >= digits) {
            return text;
        }
        String zeroes = "0".repeat(digits - text.length());
        return value < 0 ? "-" + zeroes + text.substring(1) : zeroes + text;
    }

    /**
     * The whole number a text is.
     *
     * @param value     the text: digits, with a minus sign in front for a number below nothing
     * @param chopLeft  whether to leave out whatever comes before the last stretch of digits: {@code arm_12} is 12
     * @param chopRight whether to leave out whatever comes after the first stretch of digits: {@code 12_arm} is 12
     * @param success   whether what was left was a number
     * @return the number, or -1 when there was none
     */
    @RigUnit(
            id = "text.to_integer",
            name = "To Integer",
            category = CATEGORY,
            keywords = "parse,number,convert",
            pure = true)
    public static int toInteger(String value, boolean chopLeft, boolean chopRight, @RigUnit.Out BoolRef success) {
        success.value = false;
        int from = 0;
        int to = value.length();
        if (chopLeft) {
            for (int i = to - 1; i >= from; i--) {
                if (!isNumberCharacter(i - from, value.charAt(i))) {
                    from = i + 1;
                    break;
                }
            }
        }
        if (chopRight) {
            for (int i = from; i < to; i++) {
                if (!isNumberCharacter(i - from, value.charAt(i))) {
                    to = i;
                    break;
                }
            }
        }
        if (from >= to) {
            return -1;
        }
        for (int i = from; i < to; i++) {
            if (!isNumberCharacter(i - from, value.charAt(i))) {
                return -1;
            }
        }
        try {
            int number = Integer.parseInt(value, from, to, 10);
            success.value = true;
            return number;
        } catch (NumberFormatException e) {
            // a minus sign and nothing after it, or more digits than a whole number holds
            return -1;
        }
    }

    private static boolean isNumberCharacter(int index, char c) {
        return (c >= '0' && c <= '9') || (index == 0 && c == '-');
    }
}
