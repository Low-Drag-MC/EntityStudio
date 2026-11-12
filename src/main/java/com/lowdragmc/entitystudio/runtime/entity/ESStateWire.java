package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import java.util.List;

/**
 * One entity's component state, as bytes — <b>only the parts that moved</b>.
 *
 * <p><b>The component owns the data; the entity is only an address.</b> That is Unreal's shape:
 * {@code UActorComponent} declares {@code bReplicates} and its own
 * {@code GetLifetimeReplicatedProps}, while {@code AActor} keeps a <i>cached pointer list</i>
 * ({@code ReplicatedComponents}) and no copy of anything. Ours held the data on the entity instead —
 * three {@code SynchedEntityData} fields on one entity class — which meant a prefab that only draws
 * a model still carried an animation slot and a movement mode, and adding a fourth kind of state
 * meant editing an entity class nobody but us can subclass.
 *
 * <p><b>Addressed by position at both levels.</b> A component is a slot number; a value inside it is
 * a bit in a mask. Both sides build the same tree from the same prefab and run the same classes, so
 * the numbering is already agreed and sending names would be paying to say what the receiver knows.
 * {@code SynchedEntityData} does the opposite and spends two bytes per value per message on an id
 * and a serialiser index; the mask spends one or two bytes for the whole component however many
 * values it has, which is what makes forty fields affordable.
 *
 * <p>The slot walk is <b>mount order, then depth first, then component order</b>. Mount order comes
 * from the replicated mount list rather than from the live instance map, because a mount that is
 * repointed is removed and re-inserted and would move to the end of that map on one side only.
 *
 * <h2>Layout</h2>
 * <pre>
 * varint  header   = (slotCount &lt;&lt; 1) | full
 * per slot:
 *   varint  slotIndex
 *   varint  bodyLength          &lt;- the frame; a reader that lacks this component skips exactly this
 *   body:
 *     [full] varint fieldCount  &lt;- how many fields the writer's schema had
 *     [full] int16  digest      &lt;- fingerprint of those fields' names and shapes
 *     varLong fieldMask
 *     the fields in mask order
 * </pre>
 *
 * <p><b>Why a full message differs at all.</b> A delta is only ever read by a build identical to the
 * one that wrote it, so it carries no self-description. The two places that is not true — a save
 * written by an older build, and the snapshot a joining client is sent — carry the digest, so a
 * schema that was reordered or retyped is <b>skipped and logged</b> instead of decoded into the
 * wrong fields. Taken over a prefix of the field list, so appending a field leaves older saves
 * readable.
 *
 * <p><b>Absence is the message.</b> A slot not present in a delta did not change; a field not in the
 * mask did not change. That is why every recipient starts from a full snapshot: a stream of
 * differences is worthless to somebody who missed the beginning, which is exactly what
 * {@code SynchedEntityData}'s pairing bundle exists to solve too.
 */
public final class ESStateWire {

    /**
     * Where a slot's body is built before its length is known, reused per thread.
     *
     * <p>Per thread rather than one static, because a single-player world runs the integrated server
     * and its client in one process. It <b>is</b> held across the schema's write, so the one rule is
     * that no field writer may call back into {@link #write} — nothing does, and a custom field that
     * needed to would have to bring its own buffer.
     */
    private static final ThreadLocal<ESStateBytes> BODY = ThreadLocal.withInitial(() -> new ESStateBytes(32));

    private ESStateWire() {}

    /**
     * Writes every slot whose mask is non-zero.
     *
     * @param masks one per slot, parallel to {@code slots} — what {@code ESStateSync} computed, or
     *              the schema's save mask when writing a save
     * @param full  include each slot's schema fingerprint, for a reader that might not share it
     * @return how many slots were written; zero means the caller has nothing to send
     */
    public static int write(List<ESComponent> slots, long[] masks, boolean full, ESStateBytes out) {
        int count = 0;
        for (int i = 0; i < slots.size(); i++) {
            if (masks[i] != 0L) {
                count++;
            }
        }
        out.varInt((count << 1) | (full ? 1 : 0));
        if (count == 0) {
            return 0;
        }
        ESStateBytes body = BODY.get();
        for (int i = 0; i < slots.size(); i++) {
            long mask = masks[i];
            if (mask == 0L) {
                continue;
            }
            ESComponent component = slots.get(i);
            component.settleState();
            ESStateSchema<ESComponent> schema = component.stateSchema();
            body.clear();
            if (full) {
                body.varInt(schema.size());
                body.i16(schema.digest(schema.size()));
            }
            body.varLong(mask);
            schema.write(component, mask, body);
            out.varInt(i);
            out.varInt(body.size());
            out.writeAll(body);
        }
        return count;
    }

    /**
     * Applies one entity's message to whatever this side has built.
     *
     * <p>A slot the reader does not have is <b>skipped by its length</b> rather than abandoning the
     * rest: the two sides can legitimately differ for a moment — a mount arrived and its tree has
     * not been built yet — and losing every later component because an earlier one was missing would
     * make that moment permanent for them.
     *
     * @return true when every slot in the message found a component, so the caller knows whether
     *         this copy is behind and should ask for the whole thing again
     */
    public static boolean apply(List<ESComponent> slots, ESStateBytes in) {
        return apply(slots, in, ProxyTimeline.NONE);
    }

    /**
     * The same, for a message the server says is true at {@code frame} — which each component that
     * took a slot is told once it has read it ({@link ESComponent#stateReceived}).
     */
    public static boolean apply(List<ESComponent> slots, ESStateBytes in, long frame) {
        int header = in.varInt();
        boolean full = (header & 1) != 0;
        int count = header >>> 1;
        boolean complete = true;
        for (int n = 0; n < count; n++) {
            int slotIndex = in.varInt();
            int length = in.varInt();
            int end = in.readerIndex() + length;
            ESComponent component = slotIndex >= 0 && slotIndex < slots.size() ? slots.get(slotIndex) : null;
            if (component == null) {
                complete = false;
            } else {
                int limit = in.pushLimit(length);
                if (readSlot(component, full, in, slotIndex)) {
                    component.stateReceived(frame);
                }
                in.popLimit(limit);
            }
            // trusted or not, the length is the frame: a component that read the wrong number of
            // bytes must not shift every slot after it
            in.readerIndex(end);
        }
        return complete;
    }

    /**
     * Advances past one entity's message without applying it.
     *
     * <p>What lets a bundle be split up by the receiver before it knows whether it can decode any of
     * it: the slot frames are enough to find the end.
     */
    public static void skip(ESStateBytes in) {
        int count = in.varInt() >>> 1;
        for (int n = 0; n < count; n++) {
            in.varInt();
            in.skip(in.varInt());
        }
    }

    /** @return whether the component took the slot */
    private static boolean readSlot(ESComponent component, boolean full, ESStateBytes in, int slotIndex) {
        if (!component.acceptsState()) {
            // predicting these values itself; see ESComponent.acceptsState. Stepped over by its
            // frame, so the components after it are unaffected
            return false;
        }
        ESStateSchema<ESComponent> schema = component.stateSchema();
        if (full) {
            int fieldCount = in.varInt();
            short digest = (short) in.i16();
            if (fieldCount > schema.size() || schema.digest(fieldCount) != digest) {
                // the writer described a different shape. Decoding anyway would put one field's
                // bytes into another's, which is the one failure this format can still have and the
                // one it must never have silently
                EntityStudio.LOGGER.error(
                        "[es] slot {} ({}) was written with {} fields whose shape "
                                + "this build does not share — skipping it rather than decoding it "
                                + "into the wrong fields",
                        slotIndex,
                        component.type(),
                        fieldCount);
                return false;
            }
        }
        schema.read(component, in.varLong(), in);
        return true;
    }
}
