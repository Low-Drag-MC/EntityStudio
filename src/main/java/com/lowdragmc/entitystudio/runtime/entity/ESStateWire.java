package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * One entity's component state, as bytes: only the parts that moved.
 *
 * <p>The component owns the data; the entity is only an address. That is Unreal's shape: {@code UActorComponent}
 * declares {@code bReplicates} and its own {@code GetLifetimeReplicatedProps}, while {@code AActor} keeps only a cached
 * pointer list ({@code ReplicatedComponents}). (State on the entity, as {@code SynchedEntityData} fields, made a
 * model-only prefab carry an animation slot and a movement mode, and each new kind of state an edit to our entity
 * class.)
 *
 * <p>Addressed by position at both levels: a component is a slot number, a value inside it a bit in a mask. Both sides
 * build the same tree and run the same classes, so the numbering is agreed and names would say what the receiver
 * knows. {@code SynchedEntityData} spends two bytes per value per message on an id and serialiser index; the mask
 * spends one or two for the whole component, which makes forty fields affordable.
 *
 * <p>The slot walk is mount order, then depth first, then component order. Mount order comes from the replicated mount
 * list, not the live instance map, where a repointed mount is removed and re-inserted and would move to the end on one
 * side only.
 *
 * <p>Layout:
 *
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
 * <p>Why a full message differs: a delta is only read by the build that wrote it, so it carries no self-description.
 * The snapshot a joining client is sent carries a digest per slot, so a reordered or retyped schema is skipped and
 * logged instead of decoded into the wrong fields. The digest is over the writer's prefix of the field list, so a
 * reader with fields appended still reads what was written without them.
 *
 * <p>Absence is the message: a slot missing from a delta, or a field missing from a mask, did not change. So every
 * recipient starts from a full snapshot, as {@code SynchedEntityData}'s pairing bundle does.
 */
public final class ESStateWire {

    /**
     * Where a slot's body is built before its length is known, reused per thread (a single-player world runs the
     * integrated server and its client in one process). Held across the schema's write, so no field writer may call
     * back into {@link #write}; a custom field that needed to would have to bring its own buffer.
     */
    private static final ThreadLocal<ESStateBytes> BODY = ThreadLocal.withInitial(() -> new ESStateBytes(32));

    /** A field with an onRep, encoded before and after it is read ({@link ESStateSchema#readChanged}). */
    private static final ThreadLocal<ESStateBytes> BEFORE = ThreadLocal.withInitial(() -> new ESStateBytes(32));

    private static final ThreadLocal<ESStateBytes> AFTER = ThreadLocal.withInitial(() -> new ESStateBytes(32));

    private ESStateWire() {}

    /**
     * Writes every slot whose mask is non-zero.
     *
     * @param masks one per slot, parallel to {@code slots}, as {@code ESStateSync} computed them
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
     * Applies one entity's message to whatever this side has built. A slot the reader does not have is skipped by its
     * length rather than abandoning the rest: the sides may differ for a moment (a mount arrived, its tree not built
     * yet), and losing every later component would make that moment permanent for them.
     *
     * @return true when every slot in the message found a component, so the caller knows whether
     *         this copy is behind and should ask for the whole thing again
     */
    public static boolean apply(List<ESComponent> slots, ESStateBytes in) {
        return apply(slots, in, ProxyTimeline.NONE);
    }

    /** The same, for a message the server says is true at {@code frame}, its onReps run once it is all read. */
    public static boolean apply(List<ESComponent> slots, ESStateBytes in, long frame) {
        OnReps owed = new OnReps();
        boolean complete = apply(slots, in, frame, owed);
        owed.run();
        return complete;
    }

    /**
     * The same, the onReps of the fields it changed ({@link ESStateSchema.Builder#onRep}) added to {@code owed} for the
     * caller to run once everything that came with this message is read too. Each component that took its slot is told
     * at once ({@link ESComponent#stateReceived}).
     */
    public static boolean apply(List<ESComponent> slots, ESStateBytes in, long frame, OnReps owed) {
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
                ESStateSchema<ESComponent> schema = taken(component, full, in, slotIndex);
                if (schema != null && !component.acceptsState()) {
                    // the switch is first, so it is read alone and the rest left to the frame
                    schema.read(component, in.varLong() & component.takenWhileRefusing(), in);
                } else if (schema != null) {
                    long mask = in.varLong();
                    if (schema.onRepMask() == 0L) {
                        schema.read(component, mask, in);
                    } else {
                        long changed = schema.readChanged(component, mask, in, BEFORE.get(), AFTER.get());
                        if (changed != 0L) {
                            owed.owe(component, schema, changed);
                        }
                    }
                    component.stateReceived(frame);
                }
                in.popLimit(limit);
            }
            // the length is the frame: a component that read the wrong number of bytes must not shift every slot after
            // it
            in.readerIndex(end);
        }
        return complete;
    }

    /**
     * The onReps owed by what has been read, run once everything that came with it is in, as Unreal calls RepNotifies
     * once an actor's properties are all received. An entity's owner-only fields travel as a second message, so a
     * caller applying several holds one of these across all of them.
     */
    public static final class OnReps {

        private record Owed(ESComponent component, ESStateSchema<ESComponent> schema, long fields) {}

        @Nullable
        private List<Owed> owed;

        void owe(ESComponent component, ESStateSchema<ESComponent> schema, long fields) {
            if (owed == null) {
                owed = new ArrayList<>(4);
            }
            for (int i = 0; i < owed.size(); i++) {
                Owed earlier = owed.get(i);
                if (earlier.component() == component) {
                    // a schema rebuilt in between numbers its fields anew: the earlier bits no longer name them
                    long merged = earlier.schema() == schema ? earlier.fields() | fields : fields;
                    owed.set(i, new Owed(component, schema, merged));
                    return;
                }
            }
            owed.add(new Owed(component, schema, fields));
        }

        /** Runs each once, then forgets them. One that throws is said once and the rest still run. */
        public void run() {
            List<Owed> told = owed;
            owed = null;
            if (told == null) {
                return;
            }
            for (Owed each : told) {
                long remaining = each.fields();
                while (remaining != 0L) {
                    int index = Long.numberOfTrailingZeros(remaining);
                    remaining &= remaining - 1;
                    try {
                        each.schema().runOnRep(each.component(), index);
                    } catch (Exception | LinkageError e) {
                        String field = each.schema().field(index).name();
                        String type = each.component().getClass().getName();
                        WarnOnce.warn(
                                "on-rep-threw:" + type + "#" + field, e, "the onRep of {}'s '{}' threw", type, field);
                    }
                }
            }
        }
    }

    /**
     * Advances past one entity's message without applying it: the slot frames are enough to find the end, so a bundle
     * can be split up before the receiver knows whether it can decode any of it.
     */
    public static void skip(ESStateBytes in) {
        int count = in.varInt() >>> 1;
        for (int n = 0; n < count; n++) {
            in.varInt();
            in.skip(in.varInt());
        }
    }

    /**
     * The schema the component takes the slot with, its header read; null when it does not take it, and the slot is
     * stepped over.
     */
    @Nullable
    private static ESStateSchema<ESComponent> taken(
            ESComponent component, boolean full, ESStateBytes in, int slotIndex) {
        if (!component.acceptsState() && component.takenWhileRefusing() == 0L) {
            // predicting these values itself (ESComponent.acceptsState); stepped over by its frame
            return null;
        }
        ESStateSchema<ESComponent> schema = component.stateSchema();
        if (full) {
            int fieldCount = in.varInt();
            short digest = (short) in.i16();
            if (fieldCount > schema.size() || schema.digest(fieldCount) != digest) {
                // the writer had a different shape: decoding would put one field's bytes into another's, the one
                // failure this format can still have, and it must never be silent
                EntityStudio.LOGGER.error(
                        "[es] slot {} ({}) was written with {} fields whose shape "
                                + "this build does not share — skipping it rather than decoding it "
                                + "into the wrong fields",
                        slotIndex,
                        component.type(),
                        fieldCount);
                return null;
            }
        }
        return schema;
    }
}
