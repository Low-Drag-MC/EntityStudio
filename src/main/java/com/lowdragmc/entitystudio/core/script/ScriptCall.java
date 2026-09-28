package com.lowdragmc.entitystudio.core.script;

import org.jetbrains.annotations.Nullable;

/**
 * <b>One call a script makes into a member</b>: its arguments by position, and where its result goes — what a
 * generated table's invokers, getters and setters read and write.
 *
 * <p>Typed both ways, so a number is never an object on the way through: the script graph carries numbers unboxed,
 * and a {@code float} read with {@link #getFloat} and handed back through {@link #returnFloat} stays a {@code float}
 * from pin to pin. Unreal's generated thunks read the VM's frame and write its result slot the same way
 * ({@code P_GET_PROPERTY}, {@code ScriptMacros.h:55}; {@code RESULT_PARAM}, {@code Script.h:92}).
 *
 * <p>The getters never fail: an argument nobody gave is the parameter's zero.
 */
public interface ScriptCall {

    /** Argument {@code index} as its parameter's type, or the type's zero when there is none. */
    @Nullable
    Object get(int index);

    boolean getBoolean(int index);

    byte getByte(int index);

    short getShort(int index);

    char getChar(int index);

    int getInt(int index);

    long getLong(int index);

    float getFloat(int index);

    double getDouble(int index);

    /** The result of a member returning an object — or a {@code char}, the one primitive with no lane of its own. */
    void returnValue(@Nullable Object value);

    void returnBoolean(boolean value);

    /** The result of a member returning an {@code int}, a {@code short} or a {@code byte}. */
    void returnInt(int value);

    void returnLong(long value);

    void returnFloat(float value);

    void returnDouble(double value);
}
