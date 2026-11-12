package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Nullable;

/**
 * The identity of a {@link MoveIntentBlock} kind — what a producer passes to
 * {@link MoveIntent#block(MoveIntentBlockType)} to get its own slice back.
 *
 * <p>Obtained once, from {@link MoveIntentBlocks#register}, and held in a static field. The
 * {@link #index()} is an array position assigned at registration, which makes lookup a single array
 * read rather than a map probe — this is on the per-driven-mover per-tick path, and on the replay
 * path it is walked once per replayed tick.
 *
 * <p><b>The index is never persisted or sent.</b> It depends on registration order and so on mod
 * load order, which is not guaranteed to match between two installations; the {@link #id()} is what
 * would travel, and where a block's fields are addressed positionally the order used is
 * {@linkplain MoveIntentBlocks#sorted() the id ordering}, which two installations with the same mods
 * agree on however they loaded them. This is the same rule {@link MoveStateBlockType} states, and it
 * is stated twice on purpose: getting it backwards means a client's jump is decoded as somebody
 * else's aim flag with nothing to indicate why.
 */
public final class MoveIntentBlockType<T extends MoveIntentBlock> {

    /** A field index is a bit in a {@code long} — see {@code MoveIntentBuilder}'s written set. */
    static final int MAX_FIELDS = 64;

    /**
     * What a field or pin id may be: lower snake case. It becomes a pin's id, a lang key's last segment and an entry
     * of a comma-separated list, so a dot, a comma, a slash or a colon would each break one of them.
     */
    private static final Pattern ID = Pattern.compile("[a-z][a-z0-9_]*");

    private final String id;
    private final Supplier<T> factory;
    private final int index;
    private final ESStateSchema<T> schema;
    private final T defaults;
    private final Class<?> blockClass;
    /**
     * Replaced, never changed: read on the render thread, the server thread and a picker's search thread while a
     * declaring class may still be adding to it — the type is registered before its fields are declared.
     */
    private volatile List<MoveInputField> fields = List.of();

    MoveIntentBlockType(String id, Supplier<T> factory, ESStateSchema<T> schema, int index) {
        this.id = id;
        this.factory = factory;
        this.schema = schema;
        this.index = index;
        this.defaults = factory.get();
        this.blockClass = defaults.getClass();
    }

    /** Namespaced and stable — {@code "es:character"}, {@code "mymod:parry"}. */
    public String id() {
        return id;
    }

    public int index() {
        return index;
    }

    public T create() {
        return factory.get();
    }

    /**
     * What this block puts on the wire, declared once.
     *
     * <p>A request has only one channel — client to server, {@link MoveIntent#schema()} asking for
     * {@link ESStateSchema#allMask()} — so unlike {@link MoveStateBlockType#schema()} there is no
     * {@code NET}/{@code SAVE} distinction to draw here. Every field travels, because the server has
     * to reproduce the simulation the client already ran and a field it was not told about is a
     * field the two ends disagree about.
     */
    public ESStateSchema<T> schema() {
        return schema;
    }

    /**
     * A shared instance holding the values a fresh block has. <b>Read only.</b>
     *
     * <p>It exists so that "this request never carried this block" can be answered with the block's
     * defaults instead of a null — which is what {@link MoveIntent#matches} already means by an empty
     * slot, and what lets a mode read its own block unconditionally rather than null-checking on the
     * simulation path. Mutating it would give every request in the game somebody else's aim point.
     */
    public T defaults() {
        return defaults;
    }

    // ---- what an author sees of it ----

    /**
     * <b>What an author can say through this block</b>, in declaration order — see {@link MoveInputField}.
     * Empty for a block nothing but code writes ({@code es:montage_move}), which is therefore not offered to a
     * graph at all.
     */
    public List<MoveInputField> fields() {
        return fields;
    }

    /** Whether a graph is offered it — whether it declared anything to set. */
    public boolean authorable() {
        return !fields.isEmpty();
    }

    /** The field of that id, or null. */
    @Nullable
    public MoveInputField field(String fieldId) {
        for (MoveInputField field : fields) {
            if (field.id().equals(fieldId)) {
                return field;
            }
        }
        return null;
    }

    /**
     * The fields of this block that {@code qualifiedIds} names — comma-separated {@link MoveInputField#qualifiedId()}s,
     * as {@link MoveInputField#qualifiedIds} writes them — in declaration order. An id of another block, or one this
     * block no longer declares, is passed over.
     */
    public List<MoveInputField> fieldsNamed(@Nullable String qualifiedIds) {
        if (qualifiedIds == null || qualifiedIds.isBlank()) {
            return List.of();
        }
        List<String> ids = List.of(qualifiedIds.split(","));
        List<MoveInputField> named = new ArrayList<>(ids.size());
        for (MoveInputField field : fields) {
            if (ids.contains(field.qualifiedId())) {
                named.add(field);
            }
        }
        return named;
    }

    /**
     * <b>Declares one of this block's fields.</b> Called from static initialisers, in the order the fields
     * should be listed — once per field, as a {@code static final} holds the answer. The shapes a block
     * usually needs are one line each: {@link MoveInputField#button} and {@link MoveInputField#value}.
     *
     * <p>The same declaration made again returns the field made the first time, as {@link MoveIntentBlocks#register}
     * returns the first registration.
     *
     * @throws IllegalStateException loudly, for anything that would otherwise be a pin writing the wrong thing or
     *                               nothing: a second, different field under one id; an id that is not lower snake
     *                               case; a pin whose outside name ({@link MoveInputField#pinKey}) another field
     *                               already has; a default that is not its pin's type; a button that is not one
     *                               BOOL; more than {@link #MAX_FIELDS} fields
     */
    public MoveInputField declare(
            String fieldId,
            MoveInputField.Merge merge,
            List<MoveInputField.Pin> pins,
            MoveInputField.Writer writer,
            MoveInputField.Reader reader) {
        return declare(fieldId, merge, pins, writer, reader, null);
    }

    /**
     * {@link #declare(String, MoveInputField.Merge, List, MoveInputField.Writer, MoveInputField.Reader)}, for a field
     * a lock can take out of a request ({@link MoveInputField#lockable()}) — {@code clearer} says how. A field declared
     * without one is never offered to an Input Lock Window.
     */
    public MoveInputField declare(
            String fieldId,
            MoveInputField.Merge merge,
            List<MoveInputField.Pin> pins,
            MoveInputField.Writer writer,
            MoveInputField.Reader reader,
            @Nullable MoveInputField.Clearer clearer) {
        return declare(fieldId, merge, pins, writer, reader, clearer, false);
    }

    /**
     * The same, for a button the simulation acts on as it goes down — a press, not a level
     * ({@link MoveInputField#waitsForRelease()}).
     */
    public synchronized MoveInputField declare(
            String fieldId,
            MoveInputField.Merge merge,
            List<MoveInputField.Pin> pins,
            MoveInputField.Writer writer,
            MoveInputField.Reader reader,
            @Nullable MoveInputField.Clearer clearer,
            boolean waitsForRelease) {
        MoveInputField existing = field(fieldId);
        if (existing != null) {
            if (existing.merge() == merge && existing.pins().equals(pins)) {
                return existing;
            }
            throw new IllegalStateException(id + " already declares a different field '" + fieldId + "'");
        }
        if (fields.size() >= MAX_FIELDS) {
            throw new IllegalStateException(id + " declares more than " + MAX_FIELDS + " fields");
        }
        String where = id + "/" + fieldId;
        requireId(fieldId, where);
        if (pins.isEmpty()
                || merge == MoveInputField.Merge.BUTTON
                        && (pins.size() != 1 || pins.get(0).type() != MoveInputField.ValueType.BOOL)) {
            throw new IllegalStateException(
                    where + ": a field has at least one pin, and a button " + "exactly one, of type BOOL");
        }
        Set<String> taken = new HashSet<>();
        for (MoveInputField other : fields) {
            for (MoveInputField.Pin pin : other.pins()) {
                taken.add(other.pinKey(pin));
            }
        }
        Set<String> pinIds = new HashSet<>();
        for (MoveInputField.Pin pin : pins) {
            requireId(pin.id(), where);
            if (!pinIds.add(pin.id())) {
                throw new IllegalStateException(where + ": two pins called '" + pin.id() + "'");
            }
            Object value = pin.defaultValue();
            if (value != null && !pin.type().javaType().isInstance(value)) {
                throw new IllegalStateException(where + "/" + pin.id() + ": a " + pin.type() + " pin cannot default "
                        + "to a " + value.getClass().getSimpleName());
            }
            String key = MoveInputField.pinKey(fieldId, pins, pin);
            if (!taken.add(key)) {
                throw new IllegalStateException(where + ": a pin would be called '" + key + "', which another field "
                        + "of " + id + " already is");
            }
        }
        MoveInputField field = new MoveInputField(
                this,
                fieldId,
                fields.size(),
                pins,
                merge,
                writer,
                reader,
                clearer,
                waitsForRelease && merge == MoveInputField.Merge.BUTTON);
        List<MoveInputField> grown = new ArrayList<>(fields);
        grown.add(field);
        fields = List.copyOf(grown);
        return field;
    }

    private static void requireId(String id, String where) {
        if (id == null || !ID.matcher(id).matches()) {
            throw new IllegalStateException(
                    where + ": '" + id + "' is not an id — lower snake case, as " + "'move' or 'control_rotation'");
        }
    }

    /** {@code es.move_input.es_character} — the block's name. */
    public String labelKey() {
        return "es.move_input." + id.replace(':', '_');
    }

    /** What the block is for, in the author's terms. */
    public String descriptionKey() {
        return labelKey() + ".desc";
    }

    /** {@code block} as this type's class — for a field's reader, which is handed the block untyped. */
    @SuppressWarnings("unchecked")
    public T cast(MoveIntentBlock block) {
        if (!blockClass.isInstance(block)) {
            throw new ClassCastException(block.getClass().getName() + " is not a " + id + " block");
        }
        return (T) block;
    }

    @Override
    public String toString() {
        return "MoveIntentBlockType(" + id + ")";
    }
}
