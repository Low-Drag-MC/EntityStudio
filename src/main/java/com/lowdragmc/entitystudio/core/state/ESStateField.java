package com.lowdragmc.entitystudio.core.state;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * One replicated value: how to write it, how to read it back, and how to tell whether it changed.
 *
 * <p>Stateless and shareable. A field knows nothing about where it sits — its bit position and its shadow slots are
 * handed in by the {@link ESStateSchema} that owns it, so the same field object can appear in two schemas at different
 * positions. That is what lets {@code CharacterMoveBlock} declare its fields once and have them travel both in a
 * rollback correction ({@code MoveState}'s schema, all fields) and in the broadcast to watchers (the mover
 * component's, its {@link #NET} ones), instead of being written twice by hand and drifting.
 *
 * <p>Every kind here compares the value it would send, not the value it holds. For the quantised kinds that is the
 * difference between a normal that jitters in the sixth decimal costing three bytes a tick and costing nothing.
 *
 * <p>Not for direct use — see {@link ESStateSchema.Builder}.
 */
public abstract class ESStateField<T> {

    /** Sent to clients that are watching the entity. */
    public static final int NET = 1;
    /** Written to the entity's save data. */
    public static final int SAVE = 2;
    /**
     * Sent only to the client of the player who owns the entity — Unreal's {@code COND_OwnerOnly}.
     * Takes precedence over {@link #NET}: a field flagged both goes to the owner alone.
     */
    public static final int OWNER = 4;
    /**
     * Sent to watching clients, but only for an instance that says so ({@code ESComponent.isReplicated()}) — Unreal's
     * {@code bReplicates} on a component: the class declares what could go, each placed one whether it does. Not in
     * {@link ESStateSchema#netMask()}; see {@link ESStateSchema#optInMask()}.
     */
    public static final int OPT_IN = 8;

    final String name;
    final int flags;
    /** Set while the schema is declared ({@link ESStateSchema.Builder#onRep}), never after. */
    @Nullable
    private Consumer<T> onRep;

    ESStateField(String name, int flags) {
        this.name = name;
        this.flags = flags;
    }

    public String name() {
        return name;
    }

    public int flags() {
        return flags;
    }

    void onRep(Consumer<T> onRep) {
        if (this.onRep != null) {
            throw new IllegalStateException("'" + name + "' already has an onRep");
        }
        this.onRep = onRep;
    }

    boolean hasOnRep() {
        return onRep != null;
    }

    void runOnRep(T target) {
        onRep.accept(target);
    }

    /**
     * How many floats this field is worth to a reader that only has floats — 0 when it is not a number at all.
     *
     * <p>So that a schema can be walked rather than transcribed. A movement graph reads the frame as one float array
     * ({@code MoveGraphContext}), and that array used to be a hand-written table of indices — so a
     * {@code MoveStateBlock} a mod registers, or one of ours grown by a field, was invisible to every authored graph
     * until somebody remembered to add a line. A name, a width and a way to read the value is all such a view needs,
     * and a schema already declares the first and the third; declaring the readings anywhere else would be the same
     * list written twice.
     */
    public int numericWidth() {
        return 0;
    }

    /**
     * Writes this field's value as {@link #numericWidth()} floats. Only called when that is not 0, and only through
     * {@code peek}-style access — reading a frame must never create the thing it is reading.
     */
    public void readNumeric(T target, float[] into, int offset) {
        throw new UnsupportedOperationException(name + " is not a number");
    }

    abstract void write(T target, ESStateOut out);

    abstract void read(T target, ESStateIn in);

    /**
     * {@link #write}, of the value where {@link #read} puts it. The same thing except through an embed whose read goes
     * somewhere other than what it publishes: a mover drawing the server's frames reads into a buffer, not its state.
     */
    void writeLive(T target, ESStateOut out) {
        write(target, out);
    }

    /**
     * Writes this field into a named bag — the format half, see {@link ESStateValues}. Next to {@link #write} on
     * purpose: two sinks for one value, declared together, is what stops them drifting apart.
     */
    abstract void save(T target, ESStateValues values);

    /** Reads it back, leaving the field alone when the name is absent. */
    abstract void load(T target, ESStateValues values);

    /**
     * Whether {@code target}'s value differs from what the shadow says was last published, updating
     * the shadow when it does.
     *
     * @param scratch reused encoding space for kinds that can only be compared by encoding
     */
    abstract boolean captureIfChanged(
            T target, ESStateShadow shadow, int index, int primBase, int refBase, ESStateBytes scratch);

    int primSlots() {
        return 1;
    }

    int refSlots() {
        return 0;
    }

    /** Identifies the wire shape, for the schema digest. */
    abstract char tag();

    /**
     * This field, seen from one level further out.
     *
     * <p>Overridden by {@link Projected} to compose rather than to wrap: a mover's schema folds in {@code MoveState}'s,
     * which has already folded in each block's, and stacking the wrappers would make reading one boolean two
     * indirections and two lambda calls deep. Measured on the publish path, which runs for every changed component of
     * every changed entity every tick.
     */
    <P> ESStateField<P> projectedFrom(String name, int flags, Function<P, T> live, Function<P, T> peek) {
        return new Projected<>(name, this, flags, live, peek);
    }

    // ---- helpers shared by the kinds ----

    /** Small negatives cost one byte instead of five. */
    static int zigZag(int value) {
        return (value << 1) ^ (value >> 31);
    }

    static int unZigZag(int value) {
        return (value >>> 1) ^ -(value & 1);
    }

    static boolean capturePrim(ESStateShadow shadow, int index, int slot, long value) {
        if (shadow.isKnown(index) && shadow.prim(slot) == value) {
            return false;
        }
        shadow.prim(slot, value);
        shadow.markKnown(index);
        return true;
    }

    // ---- kinds ----

    static final class BoolField<T> extends ESStateField<T> {
        private final ESStateSchema.BoolGetter<T> getter;
        private final ESStateSchema.BoolSetter<T> setter;

        BoolField(String name, int flags, ESStateSchema.BoolGetter<T> getter, ESStateSchema.BoolSetter<T> setter) {
            super(name, flags);
            this.getter = getter;
            this.setter = setter;
        }

        @Override
        void write(T target, ESStateOut out) {
            out.bool(getter.get(target));
        }

        @Override
        void read(T target, ESStateIn in) {
            setter.set(target, in.bool());
        }

        @Override
        void save(T target, ESStateValues values) {
            values.putBool(name, getter.get(target));
        }

        @Override
        void load(T target, ESStateValues values) {
            setter.set(target, values.getBool(name, getter.get(target)));
        }

        @Override
        boolean captureIfChanged(
                T target, ESStateShadow shadow, int index, int primBase, int refBase, ESStateBytes scratch) {
            return capturePrim(shadow, index, primBase, getter.get(target) ? 1L : 0L);
        }

        @Override
        char tag() {
            return 'b';
        }

        @Override
        public int numericWidth() {
            return 1;
        }

        @Override
        public void readNumeric(T target, float[] into, int offset) {
            into[offset] = getter.get(target) ? 1f : 0f;
        }
    }

    static final class VarIntField<T> extends ESStateField<T> {
        private final ESStateSchema.IntGetter<T> getter;
        private final ESStateSchema.IntSetter<T> setter;

        VarIntField(String name, int flags, ESStateSchema.IntGetter<T> getter, ESStateSchema.IntSetter<T> setter) {
            super(name, flags);
            this.getter = getter;
            this.setter = setter;
        }

        @Override
        void write(T target, ESStateOut out) {
            out.varInt(zigZag(getter.get(target)));
        }

        @Override
        void read(T target, ESStateIn in) {
            setter.set(target, unZigZag(in.varInt()));
        }

        @Override
        void save(T target, ESStateValues values) {
            values.putInt(name, getter.get(target));
        }

        @Override
        void load(T target, ESStateValues values) {
            setter.set(target, values.getInt(name, getter.get(target)));
        }

        @Override
        boolean captureIfChanged(
                T target, ESStateShadow shadow, int index, int primBase, int refBase, ESStateBytes scratch) {
            return capturePrim(shadow, index, primBase, getter.get(target));
        }

        @Override
        char tag() {
            return 'i';
        }

        @Override
        public int numericWidth() {
            return 1;
        }

        @Override
        public void readNumeric(T target, float[] into, int offset) {
            into[offset] = getter.get(target);
        }
    }

    static final class F32Field<T> extends ESStateField<T> {
        private final ESStateSchema.FloatGetter<T> getter;
        private final ESStateSchema.FloatSetter<T> setter;

        F32Field(String name, int flags, ESStateSchema.FloatGetter<T> getter, ESStateSchema.FloatSetter<T> setter) {
            super(name, flags);
            this.getter = getter;
            this.setter = setter;
        }

        @Override
        void write(T target, ESStateOut out) {
            out.f32(getter.get(target));
        }

        @Override
        void read(T target, ESStateIn in) {
            setter.set(target, in.f32());
        }

        @Override
        void save(T target, ESStateValues values) {
            values.putFloat(name, getter.get(target));
        }

        @Override
        void load(T target, ESStateValues values) {
            setter.set(target, values.getFloat(name, getter.get(target)));
        }

        @Override
        boolean captureIfChanged(
                T target, ESStateShadow shadow, int index, int primBase, int refBase, ESStateBytes scratch) {
            // raw bits, so two NaNs of the same shape compare equal and -0.0 is not 0.0 — the wire
            // carries the bits, and the comparison has to mean what the wire means
            return capturePrim(shadow, index, primBase, Float.floatToRawIntBits(getter.get(target)) & 0xFFFFFFFFL);
        }

        @Override
        char tag() {
            return 'f';
        }

        @Override
        public int numericWidth() {
            return 1;
        }

        @Override
        public void readNumeric(T target, float[] into, int offset) {
            into[offset] = getter.get(target);
        }
    }

    /**
     * A float sent as {@code round(value * scale)}, the trade Minecraft makes everywhere on the entity channel
     * (position at 1/4096, velocity at 1/8000, rotation at 360/256). The comparison quantises first, so a value that
     * wobbles below the quantum is not a change.
     */
    static final class F32QField<T> extends ESStateField<T> {
        private final ESStateSchema.FloatGetter<T> getter;
        private final ESStateSchema.FloatSetter<T> setter;
        private final float scale;

        F32QField(
                String name,
                int flags,
                float scale,
                ESStateSchema.FloatGetter<T> getter,
                ESStateSchema.FloatSetter<T> setter) {
            super(name, flags);
            this.getter = getter;
            this.setter = setter;
            this.scale = scale;
        }

        @Override
        void write(T target, ESStateOut out) {
            out.varInt(zigZag(Math.round(getter.get(target) * scale)));
        }

        @Override
        void read(T target, ESStateIn in) {
            setter.set(target, unZigZag(in.varInt()) / scale);
        }

        /** The real value, not the quantised one: a save has no bandwidth to trade for it. */
        @Override
        void save(T target, ESStateValues values) {
            values.putFloat(name, getter.get(target));
        }

        @Override
        void load(T target, ESStateValues values) {
            setter.set(target, values.getFloat(name, getter.get(target)));
        }

        @Override
        boolean captureIfChanged(
                T target, ESStateShadow shadow, int index, int primBase, int refBase, ESStateBytes scratch) {
            return capturePrim(shadow, index, primBase, Math.round(getter.get(target) * scale));
        }

        @Override
        char tag() {
            return 'q';
        }

        // The live value, not the quantised one. Quantisation is how it travels; a graph running on the authority
        // reads what the field actually holds.
        @Override
        public int numericWidth() {
            return 1;
        }

        @Override
        public void readNumeric(T target, float[] into, int offset) {
            into[offset] = getter.get(target);
        }
    }

    static final class UtfField<T> extends ESStateField<T> {
        private final Function<T, String> getter;
        private final ESStateSchema.RefSetter<T, String> setter;

        UtfField(String name, int flags, Function<T, String> getter, ESStateSchema.RefSetter<T, String> setter) {
            super(name, flags);
            this.getter = getter;
            this.setter = setter;
        }

        @Override
        void write(T target, ESStateOut out) {
            out.utf(getter.apply(target));
        }

        @Override
        void read(T target, ESStateIn in) {
            setter.set(target, in.utf());
        }

        @Override
        void save(T target, ESStateValues values) {
            values.putString(name, getter.apply(target));
        }

        @Override
        void load(T target, ESStateValues values) {
            setter.set(target, values.getString(name, getter.apply(target)));
        }

        @Override
        boolean captureIfChanged(
                T target, ESStateShadow shadow, int index, int primBase, int refBase, ESStateBytes scratch) {
            String value = getter.apply(target);
            if (shadow.isKnown(index) && Objects.equals(shadow.ref(refBase), value)) {
                return false;
            }
            shadow.ref(refBase, value);
            shadow.markKnown(index);
            return true;
        }

        @Override
        int primSlots() {
            return 0;
        }

        @Override
        int refSlots() {
            return 1;
        }

        @Override
        char tag() {
            return 's';
        }
    }

    /**
     * A direction, as three signed bytes.
     *
     * <p>Three floats would be twelve bytes to say something whose useful precision is about half a degree — a contact
     * normal exists to be blended against, not to be integrated. Values outside the unit cube are clamped rather than
     * rejected, because the sender is authoritative and a dropped normal is harder to notice than a flattened one.
     */
    static final class UnitVec3Field<T> extends ESStateField<T> {
        private final Function<T, Vector3f> getter;

        UnitVec3Field(String name, int flags, Function<T, Vector3f> getter) {
            super(name, flags);
            this.getter = getter;
        }

        private static int pack(Vector3f value) {
            return ((quantise(value.x) & 0xFF) << 16) | ((quantise(value.y) & 0xFF) << 8) | (quantise(value.z) & 0xFF);
        }

        private static int quantise(float component) {
            return Math.round(Math.clamp(component, -1f, 1f) * 127f);
        }

        @Override
        void write(T target, ESStateOut out) {
            Vector3f value = getter.apply(target);
            out.i8(quantise(value.x));
            out.i8(quantise(value.y));
            out.i8(quantise(value.z));
        }

        @Override
        void read(T target, ESStateIn in) {
            float x = in.i8() / 127f;
            float y = in.i8() / 127f;
            float z = in.i8() / 127f;
            getter.apply(target).set(x, y, z);
        }

        /** Full precision on disk: the three bytes are a bandwidth trade, not a value. */
        @Override
        void save(T target, ESStateValues values) {
            Vector3f value = getter.apply(target);
            values.putVec3(name, value.x, value.y, value.z);
        }

        @Override
        void load(T target, ESStateValues values) {
            values.getVec3(name, getter.apply(target));
        }

        @Override
        boolean captureIfChanged(
                T target, ESStateShadow shadow, int index, int primBase, int refBase, ESStateBytes scratch) {
            return capturePrim(shadow, index, primBase, pack(getter.apply(target)));
        }

        @Override
        char tag() {
            return 'n';
        }

        @Override
        public int numericWidth() {
            return 3;
        }

        @Override
        public void readNumeric(T target, float[] into, int offset) {
            Vector3f value = getter.apply(target);
            into[offset] = value.x;
            into[offset + 1] = value.y;
            into[offset + 2] = value.z;
        }
    }

    /** Three floats, written in place through the accessor — the vector belongs to whatever holds it. */
    static final class Vec3Field<T> extends ESStateField<T> {
        private final Function<T, Vector3f> getter;

        Vec3Field(String name, int flags, Function<T, Vector3f> getter) {
            super(name, flags);
            this.getter = getter;
        }

        @Override
        void write(T target, ESStateOut out) {
            Vector3f value = getter.apply(target);
            out.f32(value.x);
            out.f32(value.y);
            out.f32(value.z);
        }

        @Override
        void read(T target, ESStateIn in) {
            getter.apply(target).set(in.f32(), in.f32(), in.f32());
        }

        @Override
        void save(T target, ESStateValues values) {
            Vector3f value = getter.apply(target);
            values.putVec3(name, value.x, value.y, value.z);
        }

        @Override
        void load(T target, ESStateValues values) {
            values.getVec3(name, getter.apply(target));
        }

        @Override
        boolean captureIfChanged(
                T target, ESStateShadow shadow, int index, int primBase, int refBase, ESStateBytes scratch) {
            Vector3f value = getter.apply(target);
            boolean changed = !shadow.isKnown(index)
                    || shadow.prim(primBase) != Float.floatToRawIntBits(value.x)
                    || shadow.prim(primBase + 1) != Float.floatToRawIntBits(value.y)
                    || shadow.prim(primBase + 2) != Float.floatToRawIntBits(value.z);
            if (changed) {
                shadow.prim(primBase, Float.floatToRawIntBits(value.x));
                shadow.prim(primBase + 1, Float.floatToRawIntBits(value.y));
                shadow.prim(primBase + 2, Float.floatToRawIntBits(value.z));
                shadow.markKnown(index);
            }
            return changed;
        }

        @Override
        int primSlots() {
            return 3;
        }

        @Override
        char tag() {
            return 'v';
        }

        @Override
        public int numericWidth() {
            return 3;
        }

        @Override
        public void readNumeric(T target, float[] into, int offset) {
            Vector3f value = getter.apply(target);
            into[offset] = value.x;
            into[offset + 1] = value.y;
            into[offset + 2] = value.z;
        }
    }

    /** {@link F32QField} three times, read back through a setter — see {@link ESStateSchema.Builder#vec3q}. */
    static final class Vec3QField<T> extends ESStateField<T> {
        private final Function<T, Vector3fc> getter;
        private final ESStateSchema.Vec3Setter<T> setter;
        private final float scale;

        Vec3QField(
                String name,
                int flags,
                float scale,
                Function<T, Vector3fc> getter,
                ESStateSchema.Vec3Setter<T> setter) {
            super(name, flags);
            this.getter = getter;
            this.setter = setter;
            this.scale = scale;
        }

        @Override
        void write(T target, ESStateOut out) {
            Vector3fc value = getter.apply(target);
            out.varInt(zigZag(Math.round(value.x() * scale)));
            out.varInt(zigZag(Math.round(value.y() * scale)));
            out.varInt(zigZag(Math.round(value.z() * scale)));
        }

        @Override
        void read(T target, ESStateIn in) {
            float x = unZigZag(in.varInt()) / scale;
            float y = unZigZag(in.varInt()) / scale;
            float z = unZigZag(in.varInt()) / scale;
            setter.set(target, x, y, z);
        }

        /** The real value, as {@link F32QField} saves it. */
        @Override
        void save(T target, ESStateValues values) {
            Vector3fc value = getter.apply(target);
            values.putVec3(name, value.x(), value.y(), value.z());
        }

        @Override
        void load(T target, ESStateValues values) {
            Vector3f value = new Vector3f(getter.apply(target));
            if (values.getVec3(name, value)) {
                setter.set(target, value.x, value.y, value.z);
            }
        }

        @Override
        boolean captureIfChanged(
                T target, ESStateShadow shadow, int index, int primBase, int refBase, ESStateBytes scratch) {
            Vector3fc value = getter.apply(target);
            int x = Math.round(value.x() * scale);
            int y = Math.round(value.y() * scale);
            int z = Math.round(value.z() * scale);
            boolean changed = !shadow.isKnown(index)
                    || shadow.prim(primBase) != x
                    || shadow.prim(primBase + 1) != y
                    || shadow.prim(primBase + 2) != z;
            if (changed) {
                shadow.prim(primBase, x);
                shadow.prim(primBase + 1, y);
                shadow.prim(primBase + 2, z);
                shadow.markKnown(index);
            }
            return changed;
        }

        @Override
        int primSlots() {
            return 3;
        }

        @Override
        char tag() {
            return 'w';
        }

        @Override
        public int numericWidth() {
            return 3;
        }

        @Override
        public void readNumeric(T target, float[] into, int offset) {
            Vector3fc value = getter.apply(target);
            into[offset] = value.x();
            into[offset + 1] = value.y();
            into[offset + 2] = value.z();
        }
    }

    /**
     * A rotation in one int: two bits naming the quaternion's largest component, then the other three at ten bits each.
     * The largest is rebuilt from the rest, made positive first since {@code q} and {@code -q} are the same turn; being
     * the largest, it leaves the other three at most √½, and ten bits put them within a third of a degree. Zero is kept exact, so an
     * object that has not turned comes back not turned.
     *
     * @implNote Unreal's {@code FQuat} net serialisation is the same smallest-three idea; its default for a moving
     *           actor's rotation is a byte per Euler angle, 1.4°.
     */
    static final class RotationField<T> extends ESStateField<T> {
        private static final int HALF = 511;
        private static final float RANGE = (float) Math.sqrt(0.5);

        private final Function<T, Quaternionfc> getter;
        private final ESStateSchema.RefSetter<T, Quaternionf> setter;

        RotationField(
                String name,
                int flags,
                Function<T, Quaternionfc> getter,
                ESStateSchema.RefSetter<T, Quaternionf> setter) {
            super(name, flags);
            this.getter = getter;
            this.setter = setter;
        }

        static int pack(Quaternionfc rotation) {
            float x = rotation.x();
            float y = rotation.y();
            float z = rotation.z();
            float w = rotation.w();
            float length = (float) Math.sqrt(x * x + y * y + z * z + w * w);
            if (!(length > 1e-6f)) {
                // nothing, or NaN: the identity rather than a direction made of noise
                return (3 << 30) | (HALF << 20) | (HALF << 10) | HALF;
            }
            int largest = 0;
            float max = Math.abs(x);
            if (Math.abs(y) > max) {
                largest = 1;
                max = Math.abs(y);
            }
            if (Math.abs(z) > max) {
                largest = 2;
                max = Math.abs(z);
            }
            if (Math.abs(w) > max) {
                largest = 3;
            }
            float big = largest == 0 ? x : largest == 1 ? y : largest == 2 ? z : w;
            float sign = (big < 0f ? -1f : 1f) / length;
            float a = largest == 0 ? y : x;
            float b = largest <= 1 ? z : y;
            float c = largest <= 2 ? w : z;
            return (largest << 30) | (quantise(a * sign) << 20) | (quantise(b * sign) << 10) | quantise(c * sign);
        }

        private static int quantise(float component) {
            return Math.clamp(Math.round(component * (HALF / RANGE)), -HALF, HALF) + HALF;
        }

        private static float restore(int bits) {
            return ((bits & 1023) - HALF) * (RANGE / HALF);
        }

        static Quaternionf unpack(int packed, Quaternionf into) {
            int largest = packed >>> 30;
            float a = restore(packed >>> 20);
            float b = restore(packed >>> 10);
            float c = restore(packed);
            float big = (float) Math.sqrt(Math.max(0f, 1f - a * a - b * b - c * c));
            switch (largest) {
                case 0 -> into.set(big, a, b, c);
                case 1 -> into.set(a, big, b, c);
                case 2 -> into.set(a, b, big, c);
                default -> into.set(a, b, c, big);
            }
            return into.normalize();
        }

        @Override
        void write(T target, ESStateOut out) {
            out.i32(pack(getter.apply(target)));
        }

        @Override
        void read(T target, ESStateIn in) {
            setter.set(target, unpack(in.i32(), new Quaternionf()));
        }

        @Override
        void save(T target, ESStateValues values) {
            Quaternionfc value = getter.apply(target);
            values.putVec3(name, value.x(), value.y(), value.z());
            values.putFloat(name + ".w", value.w());
        }

        @Override
        void load(T target, ESStateValues values) {
            Vector3f xyz = new Vector3f();
            if (values.getVec3(name, xyz)) {
                setter.set(target, new Quaternionf(xyz.x, xyz.y, xyz.z, values.getFloat(name + ".w", 1f)));
            }
        }

        @Override
        boolean captureIfChanged(
                T target, ESStateShadow shadow, int index, int primBase, int refBase, ESStateBytes scratch) {
            return capturePrim(shadow, index, primBase, pack(getter.apply(target)));
        }

        @Override
        char tag() {
            return 'r';
        }

        @Override
        public int numericWidth() {
            return 4;
        }

        @Override
        public void readNumeric(T target, float[] into, int offset) {
            Quaternionfc value = getter.apply(target);
            into[offset] = value.x();
            into[offset + 1] = value.y();
            into[offset + 2] = value.z();
            into[offset + 3] = value.w();
        }
    }

    /**
     * A field whose contents this layer cannot describe — a variable table whose names come from a blueprint, a list
     * whose length is data.
     *
     * <p>Unreal's {@code NetSerialize} escape hatch, used for the same reason: some state is self-describing, and
     * pretending otherwise produces a worse schema, not a better one. The cost is that "did it change" can only be
     * answered by encoding it and comparing the bytes, which is what the whole entity used to do every tick — here it
     * is one field, on a component that already said it was dirty.
     *
     * <p>A custom field that gets hot is the signal to give it a mask of its own rather than to make this cheaper.
     */
    static final class CustomField<T> extends ESStateField<T> {
        private final ESStateSchema.CustomWriter<T> writer;
        private final ESStateSchema.CustomReader<T> reader;

        CustomField(
                String name, int flags, ESStateSchema.CustomWriter<T> writer, ESStateSchema.CustomReader<T> reader) {
            super(name, flags);
            this.writer = writer;
            this.reader = reader;
        }

        @Override
        void write(T target, ESStateOut out) {
            writer.write(target, out);
        }

        @Override
        void read(T target, ESStateIn in) {
            reader.read(target, in);
        }

        /**
         * Bytes: this is the one kind whose contents this layer cannot describe, so a byte array on disk is the truth
         * rather than a shortcut.
         */
        @Override
        void save(T target, ESStateValues values) {
            ESStateBytes payload = new ESStateBytes(32).forDisk();
            writer.write(target, payload);
            values.putBytes(name, payload.toByteArray());
        }

        @Override
        void load(T target, ESStateValues values) {
            byte[] raw = values.getBytes(name);
            if (raw != null) {
                reader.read(target, ESStateBytes.reading(raw));
            }
        }

        @Override
        boolean captureIfChanged(
                T target, ESStateShadow shadow, int index, int primBase, int refBase, ESStateBytes scratch) {
            scratch.clear();
            writer.write(target, scratch);
            if (shadow.isKnown(index) && scratch.contentEquals((byte[]) shadow.ref(refBase))) {
                return false;
            }
            shadow.ref(refBase, scratch.toByteArray());
            shadow.markKnown(index);
            return true;
        }

        @Override
        int primSlots() {
            return 0;
        }

        @Override
        int refSlots() {
            return 1;
        }

        @Override
        char tag() {
            return 'x';
        }
    }

    /**
     * One schema's field, seen from a schema one level up.
     *
     * <p>{@code live} may create the sub-object because a read has to have somewhere to put the value; {@code peek}
     * must not, because asking whether a mover that never touched the ground has a floor state should not give it one.
     */
    static final class Projected<P, T> extends ESStateField<P> {
        private final ESStateField<T> inner;
        private final Function<P, T> live;
        private final Function<P, T> peek;

        Projected(String name, ESStateField<T> inner, int flags, Function<P, T> live, Function<P, T> peek) {
            super(name, flags);
            this.inner = inner;
            this.live = live;
            this.peek = peek;
        }

        @Override
        void write(P target, ESStateOut out) {
            inner.write(peek.apply(target), out);
        }

        @Override
        void read(P target, ESStateIn in) {
            inner.read(live.apply(target), in);
        }

        @Override
        void writeLive(P target, ESStateOut out) {
            inner.writeLive(live.apply(target), out);
        }

        @Override
        void save(P target, ESStateValues values) {
            inner.save(peek.apply(target), values);
        }

        @Override
        void load(P target, ESStateValues values) {
            inner.load(live.apply(target), values);
        }

        @Override
        boolean captureIfChanged(
                P target, ESStateShadow shadow, int index, int primBase, int refBase, ESStateBytes scratch) {
            return inner.captureIfChanged(peek.apply(target), shadow, index, primBase, refBase, scratch);
        }

        @Override
        int primSlots() {
            return inner.primSlots();
        }

        @Override
        int refSlots() {
            return inner.refSlots();
        }

        @Override
        char tag() {
            return inner.tag();
        }

        @Override
        void onRep(Consumer<P> onRep) {
            throw new IllegalStateException(
                    "'" + name + "' came in through as() or embed(): give it its onRep where it was declared");
        }

        @Override
        boolean hasOnRep() {
            return inner.hasOnRep();
        }

        @Override
        void runOnRep(P target) {
            inner.runOnRep(live.apply(target));
        }

        // peek, never live: reading a frame must not create the block it is reading. An embedded block a mover has
        // never touched answers with its defaults, which is the right answer and the one the wire form already gives.
        @Override
        public int numericWidth() {
            return inner.numericWidth();
        }

        @Override
        public void readNumeric(P target, float[] into, int offset) {
            inner.readNumeric(peek.apply(target), into, offset);
        }

        /** Composes instead of stacking — see {@link ESStateField#projectedFrom}. */
        @Override
        <Q> ESStateField<Q> projectedFrom(String name, int flags, Function<Q, P> outerLive, Function<Q, P> outerPeek) {
            return new Projected<>(
                    name,
                    inner,
                    flags,
                    target -> live.apply(outerLive.apply(target)),
                    target -> peek.apply(outerPeek.apply(target)));
        }
    }
}
