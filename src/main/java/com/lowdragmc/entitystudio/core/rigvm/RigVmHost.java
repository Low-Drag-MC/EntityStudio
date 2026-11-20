package com.lowdragmc.entitystudio.core.rigvm;

/**
 * What a program that reads or writes variables has to be run in: the context handed to {@link RigVm#run} is one of
 * these, and the instructions for a graph's "get variable" and "set variable" nodes ask it for the values.
 */
public interface RigVmHost {

    /** The variables of the instance being run. */
    Variables variableStore();

    /** Which variables there are: what a graph is compiled against. */
    interface VariableLayout {

        /** The variable's index, or {@code -1}. */
        int index(String name);

        RigType<?> type(int index);
    }

    /** One instance's variables, by the indices of its {@link VariableLayout}. */
    interface Variables {

        float getFloat(int index);

        void setFloat(int index, float value);

        /** A whole number, a boolean as 0 or 1, or an enum constant's ordinal. */
        int getInt(int index);

        void setInt(int index, int value);

        /** An object variable's own value: to be read, or written into, and not kept. */
        <T> T get(int index);

        /** Copies a value into an object variable; holds it as it is for a type whose values are shared. */
        void set(int index, Object value);
    }
}
