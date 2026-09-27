package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;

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

    private final String id;
    private final Supplier<T> factory;
    private final int index;
    private final ESStateSchema<T> schema;
    private final T defaults;
    private final Class<?> blockClass;
    private final List<MoveInputField> fields = new ArrayList<>();
    private final List<MoveInputField> fieldsView = Collections.unmodifiableList(fields);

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
        return fieldsView;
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
     * <b>Declares one of this block's fields.</b> Called from static initialisers, in the order the fields
     * should be listed — once per field, as a {@code static final} holds the answer. The shapes a block
     * usually needs are one line each: {@link MoveInputField#button} and {@link MoveInputField#value}.
     *
     * @throws IllegalStateException for a second field under one id, or past {@link #MAX_FIELDS} — loudly,
     *                               because the alternative is a pin that silently writes another field
     */
    public synchronized MoveInputField declare(String fieldId, MoveInputField.Merge merge,
                                               List<MoveInputField.Pin> pins, MoveInputField.Writer writer,
                                               MoveInputField.Reader reader) {
        if (field(fieldId) != null) {
            throw new IllegalStateException(id + " already declares a field '" + fieldId + "'");
        }
        if (fields.size() >= MAX_FIELDS) {
            throw new IllegalStateException(id + " declares more than " + MAX_FIELDS + " fields");
        }
        if (pins.isEmpty() || merge == MoveInputField.Merge.BUTTON
                && (pins.size() != 1 || pins.get(0).type() != MoveInputField.ValueType.BOOL)) {
            throw new IllegalStateException(id + "/" + fieldId + ": a field has at least one pin, and a button "
                    + "exactly one, of type BOOL");
        }
        MoveInputField field = new MoveInputField(this, fieldId, fields.size(), pins, merge, writer, reader);
        fields.add(field);
        return field;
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
