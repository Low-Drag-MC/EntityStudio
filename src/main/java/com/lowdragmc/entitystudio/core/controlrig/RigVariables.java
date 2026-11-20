package com.lowdragmc.entitystudio.core.controlrig;

import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.RigVmHost;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * A rig's variables: the named values its host sets and reads. What an Animation Blueprint's pins feed, what a
 * script sets, what the rig's logic reads its inputs from and leaves its outputs in.
 *
 * <p>Two halves. {@link Layout} is the declaration, part of the rig's definition and shared by every instance: the
 * names, their types, their defaults. An instance of this class is one rig instance's values. A variable is found
 * once by name ({@link #index}) and read by index from then on.
 *
 * <p>Numbers are stored unboxed. An object variable owns its value: setting it copies into that value, so nobody
 * else's object is ever held.
 *
 * @implNote Unreal's {@code FRigVMExternalVariable}s: the public ones are a rig's interface.
 */
public final class RigVariables implements RigVmHost.Variables {

    /**
     * One declared variable.
     *
     * @param isPublic     whether a host may set it and a node may expose it as a pin
     * @param readOnly     whether a host may only read it: an output
     * @param defaultValue the value an instance starts from, boxed for the number types; null for the type's own
     */
    public record Variable(
            String name, RigType<?> type, boolean isPublic, boolean readOnly, @Nullable Object defaultValue) {}

    /** The declaration: which variables there are. Immutable once built. */
    public static final class Layout implements RigVmHost.VariableLayout {

        public static final Layout EMPTY = new Layout(List.of());

        private final List<Variable> variables;
        private final Map<String, Integer> byName = new HashMap<>();
        /** For each variable, its position in its type's lane. */
        private final int[] slots;

        private final int floatCount;
        private final int intCount;
        private final int objectCount;

        public Layout(List<Variable> variables) {
            this.variables = List.copyOf(variables);
            slots = new int[variables.size()];
            int floats = 0;
            int ints = 0;
            int objects = 0;
            for (int i = 0; i < variables.size(); i++) {
                Variable variable = variables.get(i);
                if (byName.put(variable.name(), i) != null) {
                    throw new IllegalArgumentException("two variables called " + variable.name());
                }
                slots[i] = switch (variable.type().lane()) {
                    case FLOAT -> floats++;
                    case INT -> ints++;
                    case OBJECT -> objects++;
                };
            }
            floatCount = floats;
            intCount = ints;
            objectCount = objects;
        }

        public List<Variable> variables() {
            return variables;
        }

        /** The variable's index, or {@code -1}. */
        @Override
        public int index(String name) {
            Integer index = byName.get(name);
            return index == null ? -1 : index;
        }

        @Override
        public RigType<?> type(int index) {
            return variables.get(index).type();
        }
    }

    private final Layout layout;
    private final float[] floats;
    private final int[] ints;
    private final Object[] objects;

    public RigVariables(Layout layout) {
        this.layout = layout;
        floats = new float[layout.floatCount];
        ints = new int[layout.intCount];
        objects = new Object[layout.objectCount];
        reset();
    }

    public Layout layout() {
        return layout;
    }

    /** The variable's index, or {@code -1}. */
    public int index(String name) {
        return layout.index(name);
    }

    public RigType<?> type(int index) {
        return layout.variables.get(index).type();
    }

    /** Puts every variable back to its default. */
    public void reset() {
        reset(true);
    }

    /**
     * Puts the rig's own variables back to their defaults and leaves the public ones as they are: what a rig
     * starting over does. A public variable is the host's to set, and a host that set it once (a script, a pin
     * that is not wired every frame) set it for as long as the rig is there.
     *
     * @implNote Unreal's {@code InitializeVM} likewise starts the VM's own memory over and leaves the external
     *     variables alone.
     */
    public void resetLocals() {
        reset(false);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void reset(boolean publicToo) {
        for (int i = 0; i < layout.variables.size(); i++) {
            Variable variable = layout.variables.get(i);
            if (variable.isPublic() && !publicToo) {
                continue;
            }
            RigType type = variable.type();
            Object value = variable.defaultValue();
            int slot = layout.slots[i];
            switch (type.lane()) {
                case FLOAT -> floats[slot] = value instanceof Number number ? number.floatValue() : 0f;
                case INT ->
                    ints[slot] = value instanceof Boolean flag
                            ? (flag ? 1 : 0)
                            : value instanceof Number number
                                    ? number.intValue()
                                    : value instanceof Enum<?> constant ? constant.ordinal() : 0;
                case OBJECT -> {
                    if (type.isImmutable()) {
                        objects[slot] = value != null ? value : type.create();
                    } else {
                        if (objects[slot] == null) {
                            objects[slot] = type.create();
                        }
                        type.copy(objects[slot], value != null ? value : type.create());
                    }
                }
            }
        }
    }

    public float getFloat(int index) {
        return floats[slot(index, RigType.Lane.FLOAT)];
    }

    public void setFloat(int index, float value) {
        floats[slot(index, RigType.Lane.FLOAT)] = value;
    }

    public int getInt(int index) {
        return ints[slot(index, RigType.Lane.INT)];
    }

    public void setInt(int index, int value) {
        ints[slot(index, RigType.Lane.INT)] = value;
    }

    public boolean getBool(int index) {
        return ints[slot(index, RigType.Lane.INT)] != 0;
    }

    public void setBool(int index, boolean value) {
        ints[slot(index, RigType.Lane.INT)] = value ? 1 : 0;
    }

    /**
     * An object variable's value. For a mutable type this is the variable's own object: write into it to set the
     * variable, and do not keep it.
     */
    @SuppressWarnings("unchecked")
    public <T> T get(int index) {
        return (T) objects[slot(index, RigType.Lane.OBJECT)];
    }

    /** Sets an object variable: copied into the variable's own value, or held as it is for an immutable type. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void set(int index, Object value) {
        int slot = slot(index, RigType.Lane.OBJECT);
        RigType type = layout.variables.get(index).type();
        if (!type.valueClass().isInstance(value)) {
            throw new IllegalArgumentException(layout.variables.get(index).name() + " is a " + type + ", not a "
                    + value.getClass().getSimpleName());
        }
        if (type.isImmutable()) {
            objects[slot] = value;
        } else {
            type.copy(objects[slot], value);
        }
    }

    private int slot(int index, RigType.Lane lane) {
        Variable variable = layout.variables.get(index);
        if (variable.type().lane() != lane) {
            throw new IllegalArgumentException(variable.name() + " is a " + variable.type());
        }
        return layout.slots[index];
    }

    /** Builds a {@link Layout}. */
    public static final class Builder {

        private final List<Variable> variables = new ArrayList<>();

        /** An input: the host sets it. */
        public Builder input(String name, RigType<?> type, @Nullable Object defaultValue) {
            variables.add(new Variable(name, type, true, false, defaultValue));
            return this;
        }

        /** An output: the rig sets it and the host reads it. */
        public Builder output(String name, RigType<?> type) {
            variables.add(new Variable(name, type, true, true, null));
            return this;
        }

        /** The rig's own: kept between frames, not offered to a host. */
        public Builder local(String name, RigType<?> type, @Nullable Object defaultValue) {
            variables.add(new Variable(name, type, false, false, defaultValue));
            return this;
        }

        public Layout build() {
            return new Layout(variables);
        }
    }
}
