package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import java.util.HashMap;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * The compiled parameter block layout: blueprint variable names resolved to integer slots.
 *
 * <p>Separate index spaces, and mixing them is the way to get this wrong. A variable is not a slot: a scalar occupies
 * one, a {@link VarType#VECTOR} three consecutive ones. So every accessor here says which space it speaks:
 *
 * <ul>
 *   <li>variable index, {@code 0 .. variableCount()} — {@link #name}, {@link #type}, {@link #defaultValue},
 *       {@link #slotOf(int)}. The space the inspector iterates.</li>
 *   <li>slot, {@code 0 .. slotCount()} — an offset into the running parameter block; what {@link #slotOf(String)}
 *       returns and what compiled programs read and write.</li>
 *   <li>reference index, {@code 0 .. refCount()} — an offset into the running reference lane, for the variables
 *       whose type {@link VarType#isReference() is not a number}. What {@link #refIndexOf(String)} returns.</li>
 * </ul>
 *
 * <p>A reference variable has no slot, and {@link #slotOf(String)} says so by returning -1. It would otherwise return
 * the offset it shares with whatever is declared after it — a valid index into the float block holding somebody
 * else's value. Everything that reads the block goes through here, so refusing here stops that read everywhere.
 */
public final class ParameterTable {
    private final String[] names;
    private final VarType[] types;
    private final float[] defaults;
    /** Slot offset of each variable; parallel to {@link #names}. -1 for a reference. */
    private final int[] offsets;
    /** Reference-lane index of each variable; parallel to {@link #names}. -1 for a number. */
    private final int[] refOffsets;
    /**
     * What each reference variable was declared pointing at, by lane: an asset variable's default, as {@link #defaults}
     * holds a float's. Null for a reference nobody gave one, which the runtime-only kinds ({@code Entity},
     * {@code Level}) always are.
     */
    private final String[] refDefaults;

    private final int slotCount;
    private final int refCount;
    private final Map<String, Integer> slotByName;

    /**
     * @param defaults one value per slot, not per variable — a vector contributes three, so an author can default a
     *                 facing to {@code (0, 0, 1)}. The length is checked against the computed slot count, so a
     *                 per-variable array fails loudly once a vector exists rather than shifting every later default
     *                 onto the wrong parameter.
     */
    public ParameterTable(String[] names, VarType[] types, float[] defaults) {
        this(names, types, defaults, null);
    }

    /**
     * @param referenceDefaults one entry per variable (not per slot), holding the library path an asset variable was
     *                          declared with and {@code null} everywhere else. May be {@code null} for a table with no
     *                          such defaults.
     */
    public ParameterTable(String[] names, VarType[] types, float[] defaults, String @Nullable [] referenceDefaults) {
        if (names.length != types.length) {
            throw new IllegalArgumentException("parameter table arrays must have equal length");
        }
        this.names = names.clone();
        this.types = types.clone();
        this.defaults = defaults.clone();
        String[] byVariable = new String[names.length];
        if (referenceDefaults != null) {
            System.arraycopy(
                    referenceDefaults, 0, byVariable, 0, Math.min(referenceDefaults.length, byVariable.length));
        }
        this.offsets = new int[names.length];
        this.refOffsets = new int[names.length];
        this.slotByName = new HashMap<>(names.length * 2);
        int next = 0;
        int nextRef = 0;
        for (int i = 0; i < names.length; i++) {
            boolean reference = types[i].isReference();
            offsets[i] = reference ? -1 : next;
            refOffsets[i] = reference ? nextRef++ : -1;
            next += types[i].width();
            if (slotByName.put(names[i], offsets[i]) != null) {
                throw new IllegalArgumentException("duplicate parameter name: " + names[i]);
            }
        }
        this.slotCount = next;
        this.refCount = nextRef;
        // re-indexed by lane, because that is how a new instance reads them: once each, in order
        this.refDefaults = new String[nextRef];
        for (int i = 0; i < names.length; i++) {
            if (refOffsets[i] >= 0) {
                refDefaults[refOffsets[i]] = byVariable[i];
            }
        }
        if (defaults.length != slotCount) {
            throw new IllegalArgumentException(
                    "defaults must have one entry per slot: expected " + slotCount + ", got " + defaults.length);
        }
    }

    /** How many variables the blueprint declares. */
    public int variableCount() {
        return names.length;
    }

    /** How many floats the running parameter block needs; a reference variable adds none. */
    public int slotCount() {
        return slotCount;
    }

    /** @return the first slot of the named variable, or {@code -1} if there is no such variable or it is a reference */
    public int slotOf(String name) {
        Integer slot = slotByName.get(name);
        return slot == null ? -1 : slot;
    }

    /** @return the first slot of a variable, by variable index */
    public int slotOf(int variableIndex) {
        return offsets[variableIndex];
    }

    /**
     * Separate from {@link #slotOf(String)}: the two differ once a vector or a reference exists, and a caller that
     * wants the type of a name needs the index, not the slot.
     *
     * @return the variable index of the named variable, or {@code -1} if there is no such variable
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

    /** First component — the whole value for a scalar, X for a vector, {@code 0} for a reference. */
    public float defaultValue(int variableIndex) {
        return defaultValue(variableIndex, 0);
    }

    /** {@code 0} for a component this variable does not have, including every one of a reference. */
    public float defaultValue(int variableIndex, int component) {
        int offset = offsets[variableIndex];
        if (offset < 0 || component < 0 || component >= types[variableIndex].width()) {
            return 0f;
        }
        return defaults[offset + component];
    }

    // ---- the reference lane

    /** How many reference values a running instance needs — the size of its reference lane. */
    public int refCount() {
        return refCount;
    }

    /**
     * @return this variable's index into the reference lane, or {@code -1} when it is a number or
     * there is no such variable
     */
    public int refIndexOf(String name) {
        int index = indexOf(name);
        return index < 0 ? -1 : refOffsets[index];
    }

    /** @return a variable's index into the reference lane, by variable index; {@code -1} when it is a number */
    public int refIndexOf(int variableIndex) {
        return refOffsets[variableIndex];
    }

    /**
     * The asset a reference lane was declared pointing at, or {@code null} — what {@code AnimGraphInstance} seeds its
     * lane from, so a Clip variable's default is in place before the first update.
     */
    @Nullable
    public String refDefault(int refIndex) {
        return refIndex >= 0 && refIndex < refDefaults.length ? refDefaults[refIndex] : null;
    }

    /** Default of one slot of the running block, by slot rather than by variable. */
    public float slotDefault(int slot) {
        return defaults[slot];
    }

    /** Slots this variable occupies: 1 for a scalar, 3 for a vector, 0 for a reference. */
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
