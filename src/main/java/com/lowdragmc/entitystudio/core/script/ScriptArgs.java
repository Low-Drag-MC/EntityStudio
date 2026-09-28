package com.lowdragmc.entitystudio.core.script;

import org.jetbrains.annotations.Nullable;

/**
 * A call's arguments, by position, already converted to each parameter's Java type. The primitive getters
 * never fail: an argument nobody gave is the parameter's default.
 */
public interface ScriptArgs {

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
}
