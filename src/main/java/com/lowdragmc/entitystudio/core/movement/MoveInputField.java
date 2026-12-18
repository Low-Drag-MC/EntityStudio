package com.lowdragmc.entitystudio.core.movement;

import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Predicate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2dc;
import org.joml.Vector2f;
import org.joml.Vector3dc;
import org.joml.Vector3f;

/**
 * One thing a request can say, as an author sees it — a {@code UPROPERTY} on one of Unreal's input structs
 * ({@code FCharacterDefaultInputs::bIsJumpPressed}, {@code FMoverExampleAbilityInputs::bIsDashJustPressed}).
 *
 * <p>A {@link MoveIntentBlock} says how a feature's slice of the request is stored and sent; its
 * {@link MoveIntentBlockType#schema() schema} is the wire format, where the character block's buttons are one
 * {@code int} and its facing three floats. A field is the other face of the same block: what an author picks, what it
 * is called and means, what its pins carry, and how two writes of it in one tick combine. {@code Set Movement Input} is
 * drawn from these alone, so a block another mod registers with its fields declared is on every graph with no node
 * written for it.
 *
 * <p>Declared once, on the block's type ({@link MoveIntentBlockType#declare}), and held in a {@code static final}
 * beside it, where Unreal puts the property: on the struct.
 *
 * <p>A request is gathered: several handlers write it in one frame, and one simulation tick takes whatever the frames
 * since the last one asked for ({@link IntentFrames}). Each field's {@link Merge} says how its writes combine:
 * <ul>
 *   <li>{@link Merge#BUTTON}: or within a frame; across a tick's frames, any frame that pressed it, so a tap shorter
 *       than a tick is not lost and a key held through a tick no frame fell in is still held;
 *   <li>{@link Merge#ADD}: summed within a frame; across frames, the last frame's sum, since a push is a level and
 *       summing frames would scale it by the frame rate;
 *   <li>{@link Merge#SET}: the last write, and the last frame's.
 * </ul>
 *
 * <p>Not Unreal's {@code FMoverDataStructBase::Merge}, which folds two whole input commands into one when frames are
 * merged, averaging the push and slerping the rotations ({@code FCharacterDefaultInputs::Merge}). Gathering handlers'
 * writes into a request is Unreal's example character's job, which caches the push per frame and keeps a button until
 * it is released: the rules above. Two differences are ours (doc 46 §5): pushes written in one frame add up, as
 * {@code APawn::AddMovementInput}'s do, where the example's handler overwrites; and a velocity beats a push whichever
 * came last ({@link CharacterIntentBlock#VELOCITY}).
 *
 * <p>No Minecraft and no graph types here: the node layer maps a pin's {@link ValueType} to a graph type, as it does a
 * modifier kind's field types.
 */
public final class MoveInputField {

    /** What a pin carries. The node layer maps each to a graph type; {@link #javaType()} is what arrives. */
    public enum ValueType {
        BOOL(Boolean.class),
        FLOAT(Float.class),
        INT(Integer.class),
        VECTOR2(Vector2f.class),
        VECTOR3(Vector3f.class),
        /** A movement mode's id — drawn as a pick of the modes a mover has, not as text. */
        MOVEMENT_MODE(String.class);

        private final Class<?> javaType;

        ValueType(Class<?> javaType) {
            this.javaType = javaType;
        }

        public Class<?> javaType() {
            return javaType;
        }
    }

    /** How two writes of one field in one tick combine — see the class note. */
    public enum Merge {
        BUTTON,
        ADD,
        SET
    }

    /**
     * One value a field takes.
     *
     * @param id           the pin's id, unique within the field; a field with one pin names it after itself
     * @param defaultValue what the pin holds unwired, of {@code type}'s {@link ValueType#javaType()} — for a button,
     *                     {@code true}, because reaching the node at all means the event fired
     */
    public record Pin(String id, ValueType type, Object defaultValue) {}

    /** Writes the values into a request being gathered, with the field's own combination rule. */
    @FunctionalInterface
    public interface Writer {
        void write(MoveIntentBuilder out, Object[] values);
    }

    /** Reads the values back out of a block — what a gathered frame hands on to the tick. */
    @FunctionalInterface
    public interface Reader {
        Object[] read(MoveIntentBlock block);
    }

    /**
     * Takes the field back out of a block, leaving what a block nobody wrote it in holds — what a lock on the field
     * does to a request ({@link MoveInputLocks}).
     */
    @FunctionalInterface
    public interface Clearer {
        void clear(MoveIntentBlock block);
    }

    private final MoveIntentBlockType<?> block;
    private final String id;
    private final int index;
    private final List<Pin> pins;
    private final Merge merge;
    private final Writer writer;
    private final Reader reader;

    @Nullable
    private final Clearer clearer;

    private final boolean waitsForRelease;

    MoveInputField(
            MoveIntentBlockType<?> block,
            String id,
            int index,
            List<Pin> pins,
            Merge merge,
            Writer writer,
            Reader reader,
            @Nullable Clearer clearer,
            boolean waitsForRelease) {
        this.block = block;
        this.id = id;
        this.index = index;
        this.pins = List.copyOf(pins);
        this.merge = merge;
        this.writer = writer;
        this.reader = reader;
        this.clearer = clearer;
        this.waitsForRelease = waitsForRelease;
    }

    /** The block this is a field of. */
    public MoveIntentBlockType<?> block() {
        return block;
    }

    /** Stable within its block, and what a saved graph names it by: {@code "jump"}. */
    public String id() {
        return id;
    }

    /** Its position in {@link MoveIntentBlockType#fields()}. */
    public int index() {
        return index;
    }

    public List<Pin> pins() {
        return pins;
    }

    public Merge merge() {
        return merge;
    }

    /** {@code "es:character/jump"} — a field named from outside its block. */
    public String qualifiedId() {
        return block.id() + "/" + id;
    }

    /** {@code fields} as one string, comma-separated qualified ids — what {@link MoveIntentBlockType#fieldsNamed} reads. */
    public static String qualifiedIds(List<MoveInputField> fields) {
        return String.join(",", fields.stream().map(MoveInputField::qualifiedId).toList());
    }

    /** {@code es.move_input.es_character.jump}. Built from the ids, so a block another mod registers gets keys too. */
    public String labelKey() {
        return block.labelKey() + "." + id;
    }

    /** What it means, in the author's terms — the field's own line in the description. */
    public String descriptionKey() {
        return labelKey() + ".desc";
    }

    /** A pin's own label, for a field with more than one: {@code es.move_input.es_character.control_rotation.yaw}. */
    public String pinLabelKey(Pin pin) {
        return pins.size() == 1 ? labelKey() : labelKey() + "." + pin.id();
    }

    /**
     * What a pin is called outside its field: the field's id for a field with one pin, {@code field_pin} for one
     * with several — {@code control_rotation_yaw}. Unique within the block; {@link MoveIntentBlockType#declare}
     * refuses a field whose pins would take a name another field's already have.
     */
    public String pinKey(Pin pin) {
        return pinKey(id, pins, pin);
    }

    static String pinKey(String fieldId, List<Pin> pins, Pin pin) {
        return pins.size() == 1 ? fieldId : fieldId + "_" + pin.id();
    }

    /**
     * Writes it — {@link MoveIntentBuilder#set} is the way in, which also records that it was written.
     *
     * @param values one per {@link #pins()}, each of its pin's {@link ValueType#javaType()}; a missing or
     *               mistyped one reads as the pin's default, except that a boolean handed over as null is
     *               false — a wire that carries nothing has not pressed anything
     */
    void write(MoveIntentBuilder out, Object[] values) {
        writer.write(out, normalise(values));
    }

    /** What it holds in {@code block}, one value per pin. */
    public Object[] read(MoveIntentBlock block) {
        return reader.read(block);
    }

    /**
     * Whether a lock can take it out of a request, i.e. whether its block said how ({@link Clearer}); what an Input
     * Lock Window offers. A jump can be held back; a control rotation is the view's and the controller's look lock's.
     */
    public boolean lockable() {
        return clearer != null;
    }

    /**
     * Whether it is a press rather than a level: a button the simulation acts on as it goes down (Jump, Toggle Flight),
     * not for as long as it is held (Crouch, Sprint). A press still down when its lock goes is held back until let go,
     * or it would fire a press nobody made then; a level comes back at once, so a crouch held through a swing crouches
     * as the swing lets go ({@link MoveInputLocks}).
     */
    public boolean waitsForRelease() {
        return waitsForRelease;
    }

    /** Takes it out of {@code block} — see {@link Clearer}. Nothing, for a field that is not {@link #lockable()}. */
    public void clear(MoveIntentBlock block) {
        if (clearer != null) {
            clearer.clear(block);
        }
    }

    private Object[] normalise(Object[] values) {
        Object[] out = new Object[pins.size()];
        for (int i = 0; i < out.length; i++) {
            Pin pin = pins.get(i);
            boolean given = values != null && i < values.length;
            out[i] = coerce(pin, given ? values[i] : null, given);
        }
        return out;
    }

    /**
     * The value as its pin's type, or the pin's default. A vector is copied: a graph may go on holding what it hands
     * over, and a block that kept the reference would change under the next run.
     */
    private static Object coerce(Pin pin, Object value, boolean given) {
        Object picked;
        if (pin.type().javaType().isInstance(value)) {
            picked = value;
        } else if (value instanceof Vector3dc vector && pin.type() == ValueType.VECTOR3) {
            // doubles from a graph that worked from a place: a direction or a speed needs no more than floats
            picked = new Vector3f((float) vector.x(), (float) vector.y(), (float) vector.z());
        } else if (value instanceof Vector2dc vector && pin.type() == ValueType.VECTOR2) {
            picked = new Vector2f((float) vector.x(), (float) vector.y());
        } else if (value instanceof Number number && pin.type() == ValueType.FLOAT) {
            picked = number.floatValue();
        } else if (value instanceof Number number && pin.type() == ValueType.INT) {
            picked = number.intValue();
        } else if (value == null && given && pin.type() == ValueType.BOOL) {
            picked = Boolean.FALSE;
        } else {
            picked = pin.defaultValue();
        }
        if (picked instanceof Vector2f vector) {
            return new Vector2f(vector);
        }
        if (picked instanceof Vector3f vector) {
            return new Vector3f(vector);
        }
        return picked;
    }

    @Override
    public String toString() {
        return "MoveInputField(" + qualifiedId() + ")";
    }

    // ---- the shapes a third party's block needs, so declaring one is a line ----

    /**
     * A held button — or'd within a frame, kept by any frame of a tick that pressed it. Unreal's
     * {@code bIsDashJustPressed |= From.bIsDashJustPressed}.
     */
    public static <T extends MoveIntentBlock> MoveInputField button(
            MoveIntentBlockType<T> type, String id, Predicate<T> get, BiConsumer<T, Boolean> set) {
        return type.declare(
                id,
                Merge.BUTTON,
                List.of(new Pin(id, ValueType.BOOL, true)),
                (out, values) -> {
                    if (Boolean.TRUE.equals(values[0])) {
                        set.accept(out.block(type), true);
                    }
                },
                block -> new Object[] {get.test(type.cast(block))},
                block -> set.accept(type.cast(block), false));
    }

    /**
     * A value the last write decides — a level: a point to aim at, a mode to be in. A lock puts it back to
     * {@code defaultValue}.
     */
    public static <T extends MoveIntentBlock, V> MoveInputField value(
            MoveIntentBlockType<T> type,
            String id,
            ValueType valueType,
            V defaultValue,
            Function<T, V> get,
            BiConsumer<T, V> set) {
        return type.declare(
                id,
                Merge.SET,
                List.of(new Pin(id, valueType, defaultValue)),
                (out, values) -> set.accept(out.block(type), cast(values[0])),
                block -> new Object[] {get.apply(type.cast(block))},
                block -> set.accept(type.cast(block), cast(coerce(new Pin(id, valueType, defaultValue), null, false))));
    }

    @SuppressWarnings("unchecked")
    private static <V> V cast(Object value) {
        return (V) value;
    }
}
