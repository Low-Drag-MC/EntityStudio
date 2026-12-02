package com.lowdragmc.entitystudio.core.state;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * What one kind of thing replicates, declared once.
 *
 * <p>A field is one line, and the line is the only place it appears. The shape this replaces needed four edits to add
 * a replicated value — the field, the write, the read, and whatever noticed it had changed — which is the reason
 * {@code FSavedMove_Character} is the part of Unreal nobody extends and the reason Mover 2.0 exists. Here the
 * declaration carries the accessor pair, so a getter and setter that disagree do not compile and a field that is
 * written but never read cannot happen.
 *
 * <p>Positional on the wire. A field is a bit in a mask, not a name and a type tag. Both sides run the same class, so
 * the order is already agreed; sending it would be paying to say what the receiver knows. That is the same bargain the
 * component slot numbering makes, and the same one Unreal makes — {@code SynchedEntityData} does the opposite and
 * spends two bytes per field per message on an id and a serialiser index.
 *
 * <p>The mask is what makes the granularity per-field. A component with forty fields that moves one sends one, and
 * pays a byte or two of mask for it. What it does not pay is a per-field dirty flag: a component declares itself dirty
 * as a whole and {@link #capture} compares each field against its {@link ESStateShadow} to find out which. So the
 * per-tick cost of a component that did not change stays one boolean, and the exactness of the wire does not depend on
 * anybody remembering to flag the right field.
 *
 * <p>Declaring:
 *
 * <pre>{@code
 * static final ESStateSchema<CharacterMoveBlock> SCHEMA = ESStateSchema.<CharacterMoveBlock>builder()
 *         .bool("grounded", NET, b -> b.grounded, (b, v) -> b.grounded = v)
 *         .unitVec3("groundNormal", NET, b -> b.groundNormal)
 *         .varInt("airTicks", 0, b -> b.airTicks, (b, v) -> b.airTicks = v)
 *         .bool("crouching", NET, b -> b.crouching, (b, v) -> b.crouching = v)
 *         .build();
 * }</pre>
 *
 * <p>The flag argument says which channels a field belongs to. A field declared with no flags still travels wherever
 * the caller asks for {@link #allMask()} — which is what a rollback correction does, because a replay has to reproduce
 * state a watcher has no use for.
 *
 * <p>Growing: append. Field order is the wire format, so inserting one in the middle renumbers everything after it.
 * That is invisible over the network, where both sides run the same build (the {@linkplain #digest digest} catches
 * the two ends' shapes differing because a block registered on one side and not yet on the other), and on disk, where
 * a save is keyed by name ({@link ESStateValues}). Sixty-four fields is the ceiling — past that, split the component,
 * which is free because slots are per component.
 */
public final class ESStateSchema<T> {

    /** The most fields one schema can hold, because the mask is a {@code long}. */
    public static final int MAX_FIELDS = 64;

    /**
     * Bumped whenever something a schema is built from changes.
     *
     * <p>Most schemas are a fixed list of lines in one class and never move. Some are not: a mover's state and its
     * requests are built from registered blocks ({@code MoveStateBlock}, {@code MoveIntentBlock}), and a block
     * registers when its class is first loaded — which for a mode that only runs occasionally can be long after the
     * first mover was built. Every cache of a built schema, and every {@link ESStateShadow} sized by one, compares this
     * and rebuilds rather than describing a world that has since grown.
     *
     * <p>In practice it settles during start-up and never moves again. A rebuild after that is correct but not free —
     * every shadow it invalidates causes one full resend — so it is worth logging where it can be seen.
     */
    private static volatile int generation;

    public static int generation() {
        return generation;
    }

    /** Called by a registry whose contents a schema is built from. */
    public static synchronized void invalidate() {
        generation++;
    }

    private final List<ESStateField<T>> fields;
    private final int[] primBase;
    private final int[] refBase;
    private final int primSlots;
    private final int refSlots;
    private final long netMask;
    private final long optInMask;
    private final long ownerMask;
    private final long saveMask;
    private final long allMask;
    private final long onRepMask;
    private final short[] prefixDigest;

    private ESStateSchema(List<ESStateField<T>> fields) {
        this.fields = List.copyOf(fields);
        int count = fields.size();
        primBase = new int[count];
        refBase = new int[count];
        prefixDigest = new short[count + 1];
        int prims = 0;
        int refs = 0;
        long net = 0L;
        long optIn = 0L;
        long owner = 0L;
        long save = 0L;
        long all = 0L;
        long onRep = 0L;
        int rolling = 17;
        for (int i = 0; i < count; i++) {
            ESStateField<T> field = fields.get(i);
            primBase[i] = prims;
            refBase[i] = refs;
            prims += field.primSlots();
            refs += field.refSlots();
            long bit = 1L << i;
            all |= bit;
            if ((field.flags() & ESStateField.OWNER) != 0) {
                owner |= bit;
            } else if ((field.flags() & ESStateField.OPT_IN) != 0) {
                optIn |= bit;
            } else if ((field.flags() & ESStateField.NET) != 0) {
                net |= bit;
            }
            if ((field.flags() & ESStateField.SAVE) != 0) {
                save |= bit;
            }
            if (field.hasOnRep()) {
                onRep |= bit;
            }
            rolling = rolling * 31 + field.name().hashCode();
            rolling = rolling * 31 + field.tag();
            prefixDigest[i + 1] = (short) (rolling ^ (rolling >>> 16));
        }
        this.primSlots = prims;
        this.refSlots = refs;
        this.netMask = net;
        this.optInMask = optIn;
        this.ownerMask = owner;
        this.saveMask = save;
        this.allMask = all;
        this.onRepMask = onRep;
    }

    public static <T> Builder<T> builder() {
        return new Builder<>();
    }

    public int size() {
        return fields.size();
    }

    public ESStateField<T> field(int index) {
        return fields.get(index);
    }

    /** Fields that go to watching clients. */
    public long netMask() {
        return netMask;
    }

    /** Fields that go to watching clients for an instance that opts in — see {@link ESStateField#OPT_IN}. */
    public long optInMask() {
        return optInMask;
    }

    /** Fields that go to the owning player's client and nobody else's — see {@link ESStateField#OWNER}. */
    public long ownerMask() {
        return ownerMask;
    }

    /** Fields that go to disk. */
    public long saveMask() {
        return saveMask;
    }

    /** Every field, whatever it was declared for — what a rollback correction carries. */
    public long allMask() {
        return allMask;
    }

    /** Fields declared with an {@linkplain Builder#onRep onRep}. */
    public long onRepMask() {
        return onRepMask;
    }

    public ESStateShadow newShadow() {
        return new ESStateShadow(primSlots, refSlots);
    }

    /**
     * A fingerprint of the first {@code fieldCount} fields' names and shapes.
     *
     * <p>Travels only where the two ends can legitimately differ — a full snapshot, a movement correction, a batch of
     * movement requests: same build, but not necessarily the same blocks registered yet — so that a schema the other
     * end built differently is skipped and logged rather than decoded into the wrong fields. Taken over a prefix, so a
     * reader whose schema has fields appended can still check a frame written with fewer.
     */
    public short digest(int fieldCount) {
        return prefixDigest[Math.clamp(fieldCount, 0, prefixDigest.length - 1)];
    }

    /** Writes the fields in {@code mask}, lowest bit first. */
    public void write(T target, long mask, ESStateOut out) {
        long remaining = mask & allMask;
        while (remaining != 0L) {
            int index = Long.numberOfTrailingZeros(remaining);
            remaining &= remaining - 1;
            fields.get(index).write(target, out);
        }
    }

    /**
     * Reads the fields in {@code mask}, lowest bit first.
     *
     * <p>Bits above {@link #size()} are ignored rather than fatal: a sender running a build with
     * more fields is a thing that happens, and the frame length is what protects the bytes after
     * this one.
     */
    public void read(T target, long mask, ESStateIn in) {
        long remaining = mask & allMask;
        while (remaining != 0L) {
            int index = Long.numberOfTrailingZeros(remaining);
            remaining &= remaining - 1;
            fields.get(index).read(target, in);
        }
    }

    /**
     * {@link #read}, answering which of the fields with an {@linkplain Builder#onRep onRep} now hold something other
     * than what they held where the read put it. Compared as encoded, as {@link #capture} compares, so a quantised field
     * moving under its quantum has not changed. Fields without one cost what {@link #read} costs.
     *
     * @param before scratch, as is {@code after}
     */
    public long readChanged(T target, long mask, ESStateIn in, ESStateBytes before, ESStateBytes after) {
        long changed = 0L;
        long remaining = mask & allMask;
        while (remaining != 0L) {
            int index = Long.numberOfTrailingZeros(remaining);
            remaining &= remaining - 1;
            ESStateField<T> field = fields.get(index);
            if ((onRepMask & (1L << index)) == 0L) {
                field.read(target, in);
                continue;
            }
            before.clear();
            field.writeLive(target, before);
            field.read(target, in);
            after.clear();
            field.writeLive(target, after);
            if (!after.sameBytes(before)) {
                changed |= 1L << index;
            }
        }
        return changed;
    }

    /** Runs the {@linkplain Builder#onRep onRep} of the field at {@code index}. */
    public void runOnRep(T target, int index) {
        fields.get(index).runOnRep(target);
    }

    /**
     * Writes the fields in {@code mask} into a named bag — see {@link ESStateValues}.
     *
     * <p>The same field list, the other sink. A save is a format rather than a protocol: it outlives
     * the build that wrote it, so it is keyed by name and a key that is absent leaves its field
     * alone. No version number and no digest are needed for that to hold.
     */
    public void save(T target, long mask, ESStateValues values) {
        long remaining = mask & allMask;
        while (remaining != 0L) {
            int index = Long.numberOfTrailingZeros(remaining);
            remaining &= remaining - 1;
            fields.get(index).save(target, values);
        }
    }

    /** Reads back whatever {@link #save} wrote, leaving absent names alone. */
    public void load(T target, long mask, ESStateValues values) {
        long remaining = mask & allMask;
        while (remaining != 0L) {
            int index = Long.numberOfTrailingZeros(remaining);
            remaining &= remaining - 1;
            fields.get(index).load(target, values);
        }
    }

    /**
     * Which of {@code candidates} differ from what the shadow says was last published — updating
     * the shadow to match as it goes.
     *
     * <p>Call this only where a publish will follow. It is not a query: a caller that captures and
     * then decides not to send has told the shadow something happened that did not, and the change
     * is then never sent at all.
     */
    public long capture(T target, long candidates, ESStateShadow shadow, ESStateBytes scratch) {
        long changed = 0L;
        long remaining = candidates & allMask;
        while (remaining != 0L) {
            int index = Long.numberOfTrailingZeros(remaining);
            remaining &= remaining - 1;
            if (fields.get(index).captureIfChanged(target, shadow, index, primBase[index], refBase[index], scratch)) {
                changed |= 1L << index;
            }
        }
        return changed;
    }

    // ---- accessors, primitive so that nothing on this path boxes ----

    public interface BoolGetter<T> {
        boolean get(T target);
    }

    public interface BoolSetter<T> {
        void set(T target, boolean value);
    }

    public interface IntGetter<T> {
        int get(T target);
    }

    public interface IntSetter<T> {
        void set(T target, int value);
    }

    public interface FloatGetter<T> {
        float get(T target);
    }

    public interface FloatSetter<T> {
        void set(T target, float value);
    }

    public interface RefSetter<T, V> {
        void set(T target, V value);
    }

    public interface Vec3Setter<T> {
        void set(T target, float x, float y, float z);
    }

    public interface CustomWriter<T> {
        void write(T target, ESStateOut out);
    }

    public interface CustomReader<T> {
        void read(T target, ESStateIn in);
    }

    /** Declaration order is wire order. See the class note on growing. */
    public static final class Builder<T> {

        private final List<ESStateField<T>> fields = new ArrayList<>();
        /** Set on a {@link #as} view: fields go to the parent instead of to this list. */
        private Consumer<ESStateField<T>> sink;
        /** What {@link #onRep} attaches to. */
        private ESStateField<T> last;

        private Builder<T> add(ESStateField<T> field) {
            last = field;
            if (sink != null) {
                sink.accept(field);
                return this;
            }
            if (fields.size() >= MAX_FIELDS) {
                throw new IllegalStateException("a schema may declare at most " + MAX_FIELDS
                        + " fields; split the component, which costs nothing because slots are per "
                        + "component — see ESStateSchema");
            }
            fields.add(field);
            return this;
        }

        /**
         * The same builder, seen as taking the subclass.
         *
         * <p>Declarations live on the class that owns the field, and a subclass's accessors are typed to the subclass,
         * while the schema a component layer hands round is typed to the base. This puts the one cast in one place
         * instead of two per field:
         *
         * <pre>{@code
         * @Override protected void defineState(ESStateSchema.Builder<ESComponent> builder) {
         *     super.defineState(builder);
         *     builder.as(AnimationBlueprintComponent.class)
         *            .f32("speed", NET | SAVE, c -> c.speed, (c, v) -> c.speed = v);
         * }
         * }</pre>
         *
         * <p>Order still holds: whatever {@code super} declared is already in, so the base class's
         * fields keep the low bits and appending in a subclass does not renumber them.
         */
        public <S extends T> Builder<S> as(Class<S> type) {
            Builder<S> view = new Builder<>();
            view.sink = field -> add(field.projectedFrom(field.name(), field.flags(), type::cast, type::cast));
            return view;
        }

        public Builder<T> bool(String name, int flags, BoolGetter<T> getter, BoolSetter<T> setter) {
            return add(new ESStateField.BoolField<>(name, flags, getter, setter));
        }

        /** Zig-zag varint: one byte for anything between −64 and 63, which counters are. */
        public Builder<T> varInt(String name, int flags, IntGetter<T> getter, IntSetter<T> setter) {
            return add(new ESStateField.VarIntField<>(name, flags, getter, setter));
        }

        public Builder<T> f32(String name, int flags, FloatGetter<T> getter, FloatSetter<T> setter) {
            return add(new ESStateField.F32Field<>(name, flags, getter, setter));
        }

        /**
         * A float rounded to {@code 1/scale} before it is sent and before it is compared, so that noise below the
         * quantum is not traffic.
         */
        public Builder<T> f32q(String name, int flags, float scale, FloatGetter<T> getter, FloatSetter<T> setter) {
            return add(new ESStateField.F32QField<>(name, flags, scale, getter, setter));
        }

        public Builder<T> utf(String name, int flags, Function<T, String> getter, RefSetter<T, String> setter) {
            return add(new ESStateField.UtfField<>(name, flags, getter, setter));
        }

        /**
         * A direction as three signed bytes, written in place through the accessor rather than
         * replaced — the vector belongs to whatever holds it.
         */
        public Builder<T> unitVec3(String name, int flags, Function<T, Vector3f> accessor) {
            return add(new ESStateField.UnitVec3Field<>(name, flags, accessor));
        }

        /** Three floats at full precision, for a vector a replay has to reproduce exactly. */
        public Builder<T> vec3f(String name, int flags, Function<T, Vector3f> accessor) {
            return add(new ESStateField.Vec3Field<>(name, flags, accessor));
        }

        /**
         * Three floats rounded to {@code 1/scale}, each a zig-zag varint, compared as sent; read back through the setter
         * rather than in place, for a vector whose holder has to hear it moved.
         */
        public Builder<T> vec3q(
                String name, int flags, float scale, Function<T, Vector3fc> getter, Vec3Setter<T> setter) {
            return add(new ESStateField.Vec3QField<>(name, flags, scale, getter, setter));
        }

        /**
         * A rotation in four bytes: the three smallest components of the unit quaternion at ten bits each, and which
         * one was left out — within a third of a degree. Compared as sent.
         */
        public Builder<T> rotation(
                String name, int flags, Function<T, Quaternionfc> getter, RefSetter<T, Quaternionf> setter) {
            return add(new ESStateField.RotationField<>(name, flags, getter, setter));
        }

        /** The escape hatch — see {@link ESStateField.CustomField}. */
        public Builder<T> custom(String name, int flags, CustomWriter<T> writer, CustomReader<T> reader) {
            return add(new ESStateField.CustomField<>(name, flags, writer, reader));
        }

        /**
         * Folds another schema's fields in as if they had been declared here.
         *
         * <p>{@code live} may create the sub-object — a read has to have somewhere to put its value.
         * {@code peek} must not, and must never return null: it is called to ask what the current
         * value is, and a mover that has never touched the ground should be answered with the
         * defaults rather than given a floor state it never had.
         *
         * @param flags what the folded fields belong to here, which can be narrower than what they
         *              were declared as — a block's whole state travels in a correction while only
         *              part of it is any use to a watcher
         */
        public <S> Builder<T> embed(
                String prefix, ESStateSchema<S> schema, int flags, Function<T, S> live, Function<T, S> peek) {
            for (int i = 0; i < schema.size(); i++) {
                ESStateField<S> inner = schema.field(i);
                String name = prefix.isEmpty() ? inner.name() : prefix + "." + inner.name();
                add(inner.projectedFrom(name, inner.flags() & flags, live, peek));
            }
            return this;
        }

        /**
         * Runs {@code onRep} on a client once a message has changed the field declared just before — Unreal's
         * {@code ReplicatedUsing}, with its default {@code REPNOTIFY_OnChanged}:
         *
         * <pre>{@code
         * builder.as(ManaComponent.class)
         *        .f32("mana", NET, c -> c.mana, (c, v) -> c.mana = v)
         *        .onRep(ManaComponent::onManaReplicated);
         * }</pre>
         *
         * <p>Changed against what this copy held, compared as sent: a value the client had already set itself does not
         * call it, and a joining client's first message calls it for every value that differs from the copy's own. So
         * the field's writer also runs on the client. Called once everything that came with it is read, so it sees the
         * same moment of the entity's other components and of its owner-only fields, which travel separately. Not on
         * the server, nor for a loaded save, as in Unreal.
         */
        public Builder<T> onRep(Consumer<T> onRep) {
            if (last == null) {
                throw new IllegalStateException("onRep belongs to a field: declare one first");
            }
            last.onRep(onRep);
            return this;
        }

        public ESStateSchema<T> build() {
            return new ESStateSchema<>(fields);
        }
    }
}
