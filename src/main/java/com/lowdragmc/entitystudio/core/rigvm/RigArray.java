package com.lowdragmc.entitystudio.core.rigvm;

import java.util.Arrays;

/**
 * An array as a rig graph carries one: a value like any other, owned by the register it is in and copied whole when
 * it is handed on ({@link #set}), so two pins never share one.
 *
 * <p>Of one element type. Numbers are kept unboxed. An element that is a mutable object is the array's own: adding
 * or setting one copies the value in, and what {@link #get} hands out is the array's and is not to be kept. The
 * objects are kept when the array is emptied and used again when it fills, so an array refilled every frame to the
 * same length allocates once.
 *
 * <p>No longer than {@link #MAX_SIZE}: adding past it does nothing and says so by its answer, so a graph that grows
 * an array in a loop gone wrong stops there. An index below zero counts from the end, {@code -1} the last.
 *
 * @implNote Unreal's RigVM arrays: {@code TArray} registers copied by value, the same limit
 *     ({@code FRigVMExecuteContext::IsValidArraySize}), the same indices from the end.
 */
public final class RigArray {

    public static final int MAX_SIZE = 2048;

    private final RigType<?> elementType;
    private final RigType.Lane lane;
    private float[] floats = new float[0];
    private int[] ints = new int[0];
    private Object[] objects = new Object[0];
    private int size;
    /** The type's nothing, for an element used before to be written over with. */
    private Object blank;

    public RigArray(RigType<?> elementType) {
        this.elementType = elementType;
        this.lane = elementType.lane();
    }

    public RigType<?> elementType() {
        return elementType;
    }

    public int size() {
        return size;
    }

    public boolean isEmpty() {
        return size == 0;
    }

    /**
     * Where an index a graph gave lands: itself, or from the end when below zero.
     *
     * @return the place, or {@code -1} when there is no such element
     */
    public int resolve(int index) {
        int at = index < 0 ? size + index : index;
        return at >= 0 && at < size ? at : -1;
    }

    /** Empties the array. What it held is kept for when it fills again. */
    public void clear() {
        size = 0;
    }

    /**
     * Makes the array {@code newSize} long: elements past it are dropped, new ones are the type's nothing.
     *
     * @return false, having done nothing, when that is longer than an array may be
     */
    public boolean resize(int newSize) {
        if (newSize < 0 || newSize > MAX_SIZE) {
            return false;
        }
        ensureCapacity(newSize);
        for (int i = size; i < newSize; i++) {
            switch (lane) {
                case FLOAT -> floats[i] = 0f;
                case INT -> ints[i] = 0;
                case OBJECT -> resetObject(i);
            }
        }
        size = newSize;
        return true;
    }

    // ---- numbers

    public float getFloat(int at) {
        return floats[at];
    }

    public void setFloat(int at, float value) {
        floats[at] = value;
    }

    public boolean addFloat(float value) {
        if (!grow()) {
            return false;
        }
        floats[size - 1] = value;
        return true;
    }

    /** A whole number, a boolean as 0 or 1, or an enum constant's ordinal. */
    public int getInt(int at) {
        return ints[at];
    }

    public void setInt(int at, int value) {
        ints[at] = value;
    }

    public boolean addInt(int value) {
        if (!grow()) {
            return false;
        }
        ints[size - 1] = value;
        return true;
    }

    // ---- objects

    /** The element there: the array's own, to be read and not kept. */
    @SuppressWarnings("unchecked")
    public <T> T get(int at) {
        return (T) objects[at];
    }

    /** Writes a value into the element there. */
    public void set(int at, Object value) {
        store(at, value);
    }

    /**
     * Adds a value: an object of the element type, or for an array of numbers the number boxed (a boolean, an enum
     * constant). The unboxed {@link #addFloat} and {@link #addInt} are what anything running every frame uses.
     */
    public boolean add(Object value) {
        switch (lane) {
            case FLOAT -> {
                return addFloat(((Number) value).floatValue());
            }
            case INT -> {
                return addInt(
                        value instanceof Boolean flag
                                ? (flag ? 1 : 0)
                                : value instanceof Enum<?> constant ? constant.ordinal() : ((Number) value).intValue());
            }
            default -> {
                if (!grow()) {
                    return false;
                }
                store(size - 1, value);
                return true;
            }
        }
    }

    /** Adds an element that is the type's nothing and hands it out to be written into. */
    public boolean addDefault() {
        if (!grow()) {
            return false;
        }
        switch (lane) {
            case FLOAT -> floats[size - 1] = 0f;
            case INT -> ints[size - 1] = 0;
            case OBJECT -> resetObject(size - 1);
        }
        return true;
    }

    /** Takes the element there out; the ones after it move down. */
    public void removeAt(int at) {
        switch (lane) {
            case FLOAT -> System.arraycopy(floats, at + 1, floats, at, size - at - 1);
            case INT -> System.arraycopy(ints, at + 1, ints, at, size - at - 1);
            case OBJECT -> {
                // the object taken out goes to the end, to be the next one added
                Object removed = objects[at];
                System.arraycopy(objects, at + 1, objects, at, size - at - 1);
                objects[size - 1] = removed;
            }
        }
        size--;
    }

    // ---- whatever the elements are

    /**
     * Makes room for an element at a place, the ones from there on moving up; what is in the room is the type's
     * nothing until something is written there.
     *
     * @param at where, from 0 to the array's length
     * @return false, having done nothing, when the array is as long as an array may be
     */
    public boolean insertDefault(int at) {
        if (!grow()) {
            return false;
        }
        switch (lane) {
            case FLOAT -> {
                System.arraycopy(floats, at, floats, at + 1, size - 1 - at);
                floats[at] = 0f;
            }
            case INT -> {
                System.arraycopy(ints, at, ints, at + 1, size - 1 - at);
                ints[at] = 0;
            }
            case OBJECT -> {
                // the object past the old end comes down to be the new element
                Object spare = objects[size - 1];
                System.arraycopy(objects, at, objects, at + 1, size - 1 - at);
                objects[at] = spare;
                resetObject(at);
            }
        }
        return true;
    }

    /** Turns the array end for end. */
    public void reverse() {
        for (int low = 0, high = size - 1; low < high; low++, high--) {
            switch (lane) {
                case FLOAT -> {
                    float value = floats[low];
                    floats[low] = floats[high];
                    floats[high] = value;
                }
                case INT -> {
                    int value = ints[low];
                    ints[low] = ints[high];
                    ints[high] = value;
                }
                case OBJECT -> {
                    Object value = objects[low];
                    objects[low] = objects[high];
                    objects[high] = value;
                }
            }
        }
    }

    /** Whether an element of this array is the same value as an element of another of the same element type. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public boolean same(int at, RigArray other, int otherAt) {
        return switch (lane) {
            case FLOAT -> floats[at] == other.floats[otherAt];
            case INT -> ints[at] == other.ints[otherAt];
            case OBJECT -> ((RigType) elementType).same(objects[at], other.objects[otherAt]);
        };
    }

    /** Where the first element is that is the same value as an element of another array, or {@code -1}. */
    public int find(RigArray other, int otherAt) {
        for (int i = 0; i < size; i++) {
            if (same(i, other, otherAt)) {
                return i;
            }
        }
        return -1;
    }

    /** Where the first element is that is the same value as an object of the element type, or {@code -1}. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public int indexOf(Object value) {
        if (lane == RigType.Lane.OBJECT) {
            for (int i = 0; i < size; i++) {
                if (((RigType) elementType).same(objects[i], value)) {
                    return i;
                }
            }
        }
        return -1;
    }

    /**
     * Adds a copy of an element of another array of the same element type.
     *
     * @return false, having done nothing, when the array is as long as an array may be
     */
    public boolean addFrom(RigArray other, int otherAt) {
        return switch (lane) {
            case FLOAT -> addFloat(other.floats[otherAt]);
            case INT -> addInt(other.ints[otherAt]);
            case OBJECT -> add(other.objects[otherAt]);
        };
    }

    /**
     * Adds copies of every element of another array of the same element type.
     *
     * @return false, having done nothing, when the two together are longer than an array may be
     */
    public boolean append(RigArray other) {
        int count = other.size;
        if (size + count > MAX_SIZE) {
            return false;
        }
        for (int i = 0; i < count; i++) {
            addFrom(other, i);
        }
        return true;
    }

    /** Whether another array of the same element type has the same values in the same order. */
    public boolean sameAs(RigArray other) {
        if (other.size != size) {
            return false;
        }
        for (int i = 0; i < size; i++) {
            if (!same(i, other, i)) {
                return false;
            }
        }
        return true;
    }

    /** Makes this array a copy of another of the same element type. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void set(RigArray other) {
        if (other == this) {
            return;
        }
        if (other.elementType != elementType) {
            throw new IllegalArgumentException(
                    "an array of " + other.elementType + " is not an array of " + elementType);
        }
        ensureCapacity(other.size);
        switch (lane) {
            case FLOAT -> System.arraycopy(other.floats, 0, floats, 0, other.size);
            case INT -> System.arraycopy(other.ints, 0, ints, 0, other.size);
            case OBJECT -> {
                if (elementType.isImmutable()) {
                    System.arraycopy(other.objects, 0, objects, 0, other.size);
                } else {
                    for (int i = 0; i < other.size; i++) {
                        if (objects[i] == null) {
                            objects[i] = elementType.create();
                        }
                        ((RigType) elementType).copy(objects[i], other.objects[i]);
                    }
                }
            }
        }
        size = other.size;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void store(int at, Object value) {
        if (elementType.isImmutable()) {
            objects[at] = value;
        } else {
            if (objects[at] == null) {
                objects[at] = elementType.create();
            }
            ((RigType) elementType).copy(objects[at], value);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void resetObject(int at) {
        if (elementType.isImmutable() || objects[at] == null) {
            objects[at] = elementType.create();
        } else {
            // a used element coming back: written over with the type's nothing rather than made anew
            if (blank == null) {
                blank = elementType.create();
            }
            ((RigType) elementType).copy(objects[at], blank);
        }
    }

    private boolean grow() {
        if (size >= MAX_SIZE) {
            return false;
        }
        ensureCapacity(size + 1);
        size++;
        return true;
    }

    private void ensureCapacity(int needed) {
        switch (lane) {
            case FLOAT -> {
                if (floats.length < needed) {
                    floats = Arrays.copyOf(floats, Math.max(needed, Math.max(4, floats.length * 2)));
                }
            }
            case INT -> {
                if (ints.length < needed) {
                    ints = Arrays.copyOf(ints, Math.max(needed, Math.max(4, ints.length * 2)));
                }
            }
            case OBJECT -> {
                if (objects.length < needed) {
                    objects = Arrays.copyOf(objects, Math.max(needed, Math.max(4, objects.length * 2)));
                }
            }
        }
    }
}
