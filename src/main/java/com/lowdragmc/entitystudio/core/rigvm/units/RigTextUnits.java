package com.lowdragmc.entitystudio.core.rigvm.units;

import com.lowdragmc.entitystudio.core.rigvm.RigUnit;

/**
 * Text: for the names a construction gives what it makes.
 *
 * <p>These make a new string each time they run, as text has to. They are for an event that runs once, not for one
 * that runs every frame.
 *
 * @implNote Unreal's {@code RigVMFunction_String*}.
 */
public final class RigTextUnits {

    private RigTextUnits() {}

    /** Two pieces of text, one after the other. */
    @RigUnit(id = "text.concat", name = "Concat", category = "Text", keywords = "join,append,+", pure = true)
    public static String concat(String a, String b) {
        return a + b;
    }

    /** A whole number as text. */
    @RigUnit(id = "text.from_int", name = "From Integer", category = "Text", keywords = "convert,number", pure = true)
    public static String fromInt(int value) {
        return Integer.toString(value);
    }

    /** Whether two pieces of text are the same. */
    @RigUnit(id = "text.equals", name = "Equals", category = "Text", keywords = "==,same", pure = true)
    public static boolean equalText(String a, String b) {
        return a.equals(b);
    }
}
