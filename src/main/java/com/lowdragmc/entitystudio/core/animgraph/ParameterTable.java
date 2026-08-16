package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;

import java.util.HashMap;
import java.util.Map;

/**
 * The compiled parameter block layout: blueprint variable names resolved to integer slots.
 *
 * <p><b>Two index spaces, and mixing them is the one way to get this wrong.</b> A variable is not
 * a slot: a scalar occupies one, a {@link VarType#VECTOR} occupies three consecutive ones. So every
 * accessor here says which space it speaks —
 *
 * <ul>
 *   <li><b>variable index</b>, {@code 0 .. variableCount()} — {@link #name}, {@link #type},
 *       {@link #defaultValue}, {@link #slotOf(int)}. The space the inspector iterates.</li>
 *   <li><b>slot</b>, {@code 0 .. slotCount()} — an offset into the running parameter block; what
 *       {@link #slotOf(String)} returns and what compiled programs read and write.</li>
 * </ul>
 *
 * <p>The two coincided while every value was a single float, which is precisely why the difference
 * now lives in the method names instead of in a comment.
 */
public final class ParameterTable {
    private final String[] names;
    private final VarType[] types;
    private final float[] defaults;
    /** Slot offset of each variable; parallel to {@link #names}. */
    private final int[] offsets;
    private final int slotCount;
    private final Map<String, Integer> slotByName;

    /**
     * @param defaults one value per <b>slot</b>, not per variable — a vector contributes three, so
     *                 an author can default a facing to {@code (0, 0, 1)}. Length is checked
     *                 against the computed slot count so passing the older per-variable array
     *                 fails loudly the moment a vector exists rather than shifting every default
     *                 after it onto the wrong parameter.
     */
    public ParameterTable(String[] names, VarType[] types, float[] defaults) {
        if (names.length != types.length) {
            throw new IllegalArgumentException("parameter table arrays must have equal length");
        }
        this.names = names.clone();
        this.types = types.clone();
        this.defaults = defaults.clone();
        this.offsets = new int[names.length];
        this.slotByName = new HashMap<>(names.length * 2);
        int next = 0;
        for (int i = 0; i < names.length; i++) {
            offsets[i] = next;
            next += types[i].width();
            if (slotByName.put(names[i], offsets[i]) != null) {
                throw new IllegalArgumentException("duplicate parameter name: " + names[i]);
            }
        }
        this.slotCount = next;
        if (defaults.length != slotCount) {
            throw new IllegalArgumentException(
                    "defaults must have one entry per slot: expected " + slotCount + ", got " + defaults.length);
        }
    }

    /** How many variables the blueprint declares. */
    public int variableCount() {
        return names.length;
    }

    /** How many floats the running parameter block needs — never fewer than the variable count. */
    public int slotCount() {
        return slotCount;
    }

    /** @return the first slot of the named variable, or {@code -1} if there is no such variable */
    public int slotOf(String name) {
        Integer slot = slotByName.get(name);
        return slot == null ? -1 : slot;
    }

    /** @return the first slot of a variable, by variable index */
    public int slotOf(int variableIndex) {
        return offsets[variableIndex];
    }

    /**
     * @return the variable index of the named variable, or {@code -1} if there is no such variable
     *
     * <p>Separate from {@link #slotOf(String)} because the two coincide only until a vector exists,
     * and a caller that wants the <i>type</i> of a name needs the index, not the slot.
     */
    public int indexOf(String name) {
        for (int i = 0; i < names.length; i++) {
            if (names[i].equals(name)) {
                return i;
            }
        }
        return -1;
    }

    public String name(int variableIndex) {
        return names[variableIndex];
    }

    public VarType type(int variableIndex) {
        return types[variableIndex];
    }

    /** First component — the whole value for a scalar, X for a vector. */
    public float defaultValue(int variableIndex) {
        return defaults[offsets[variableIndex]];
    }

    public float defaultValue(int variableIndex, int component) {
        return defaults[offsets[variableIndex] + component];
    }

    /** Default of one slot of the running block, by slot rather than by variable. */
    public float slotDefault(int slot) {
        return defaults[slot];
    }

    /** Slots this variable occupies: 1 for a scalar, 3 for a vector. */
    public int width(int variableIndex) {
        return types[variableIndex].width();
    }

    /** Slots the named variable occupies, or 0 when there is no such variable. */
    public int widthOf(String name) {
        for (int i = 0; i < names.length; i++) {
            if (names[i].equals(name)) {
                return types[i].width();
            }
        }
        return 0;
    }
}
