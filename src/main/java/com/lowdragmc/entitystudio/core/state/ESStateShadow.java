package com.lowdragmc.entitystudio.core.state;

import java.util.Arrays;

/**
 * The last value of every replicated field, as it was when it was last published.
 *
 * <p><b>This is what makes the wire per-field.</b> A component says only "something of mine
 * changed"; comparing each field against its shadow is what turns that into a bitmask of exactly
 * which ones, so a component with fifty fields that moves one sends one. Unreal keeps the same thing
 * ({@code FRepShadowDataBuffer}) and so does Minecraft ({@code SynchedEntityData.DataItem.value}) —
 * the difference is what it costs to hold. Minecraft's is a boxed {@code Object} per field compared
 * with {@code equals}; this is a {@code long} per field compared with {@code ==}, and the object
 * array only exists for the fields that genuinely carry a reference.
 *
 * <p>Sized by the schema and allocated once per replicating component. A component that replicates
 * nothing never allocates one.
 *
 * <p>The starting state is deliberately <b>not</b> "every field at its default": it is
 * {@linkplain #invalidate() unknown}, so the first publish sends everything. A shadow that started
 * at the defaults would silently omit a field whose real starting value happens to equal the
 * default on the sender but not on a receiver that was told something else earlier.
 */
public final class ESStateShadow {

    private final long[] primitives;
    private final Object[] references;

    /** Fields whose shadow currently holds a real previous value. */
    private long known;

    public ESStateShadow(int primitiveSlots, int referenceSlots) {
        primitives = new long[primitiveSlots];
        references = new Object[referenceSlots];
    }

    /** Forgets everything, so the next publish is a full one. */
    public void invalidate() {
        known = 0L;
        Arrays.fill(references, null);
    }

    /**
     * Forgets the fields in {@code mask}, so the next publish sends them whole — what a recipient
     * who has never been told needs, such as the new owner of an owner-only field.
     */
    public void forget(long mask) {
        known &= ~mask;
    }

    public boolean isKnown(int fieldIndex) {
        return (known & (1L << fieldIndex)) != 0L;
    }

    public void markKnown(int fieldIndex) {
        known |= 1L << fieldIndex;
    }

    public long prim(int slot) {
        return primitives[slot];
    }

    public void prim(int slot, long value) {
        primitives[slot] = value;
    }

    public Object ref(int slot) {
        return references[slot];
    }

    public void ref(int slot, Object value) {
        references[slot] = value;
    }
}
