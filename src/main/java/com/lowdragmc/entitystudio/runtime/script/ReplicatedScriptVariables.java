package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.animation.EsVarTypes;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.jetbrains.annotations.Nullable;

/**
 * A prefab script's replicated variables on the wire (doc 68 §14): which there are, in what order, and how a value
 * travels — the part of {@link ScriptComponent}'s state that its script decides rather than its class.
 *
 * <p>A component's state schema is its class's, so it cannot have a field per variable some script declares. It has
 * {@link #FIELDS} slots per channel instead: the n-th replicated variable of a channel, by name, travels in the n-th
 * slot, and the last slot carries every variable from there on. Each slot is compared and sent on its own, so a
 * counter moving every tick sends that counter rather than the set — Unreal's per-property replication — up to
 * {@code FIELDS - 1} variables a channel; past that the rest share one slot.
 *
 * <p>Both ends read the layout from the same asset, so a slot carries values alone, behind a digest of the layout it
 * was written under. A copy on another version of the script (saved over on one side first), or that has not resolved
 * it yet, holds what arrived until its own layout matches, rather than reading it into the wrong variables.
 *
 * <p>A value is taken only when it is not what last arrived for that variable — a change of the server's, as Unreal
 * sends a property only when it changed. Taken, it is written over whatever the copy set itself and its name kept for
 * {@link #takeArrived}, unless it equals what the copy holds: then it is neither written nor told, Unreal's
 * {@code REPNOTIFY_OnChanged}, the Blueprint default.
 */
final class ReplicatedScriptVariables {

    /** Slots per channel: two channels in a schema of at most 64 fields. */
    static final int FIELDS = 8;

    static final int WATCHERS = 0;
    static final int OWNER = 1;

    private static final byte[] NOTHING = new byte[0];

    @SuppressWarnings("unchecked")
    private final List<VariableDeclarationModelBase>[] layout = new List[] {List.of(), List.of()};

    private final short[] digest = new short[2];
    private Map<String, VariableDeclarationModelBase> byName = Map.of();

    private record Held(short digest, byte[][] values) {}

    /** Per channel and slot: what arrived under a layout this copy does not have (yet). */
    private final Held[][] held = new Held[2][FIELDS];

    /** What arrived for a variable last, under its type then: the copy's own shadow of the server's value. */
    private record Received(String type, byte[] value) {}

    /**
     * By variable name, kept across the script being resolved anew: a value is only taken when it is not what arrived
     * last, so a variable carried along in the shared slot (or a slot sent again) does not write over the copy's own
     * value, and a fresh runner gets what the server sent back without the server sending it again — it would not: its
     * value has not changed.
     */
    private final Map<String, Received> received = new HashMap<>();

    /** Reference variables whose arriving value resolved to nothing here: tried again when the tree changes shape. */
    private final Map<String, Object> unresolved = new HashMap<>();

    private final Set<String> arrived = new LinkedHashSet<>();

    /**
     * Whether a variable of the declared type has a form to send: a number, a flag, a text, or what a variable kind
     * saves ({@link ScriptVariableKinds}) — an object or component of the tree, an asset, a tag — or a value LDLib2 has
     * an accessor for.
     */
    static boolean canReplicate(VariableDeclarationModelBase declaration) {
        if (scalar(declaration.getDataType()) != Scalar.NONE) {
            return true;
        }
        if (ScriptVariableKinds.forDeclaration(declaration) != ScriptVariableKinds.DEFAULT) {
            return true;
        }
        TypeHandle handle = declaration.getDataTypeHandle();
        return handle != null && EsVarTypes.canReplicate(handle);
    }

    /** Reads the layout off {@code graph}'s declarations; empty for none. What arrived for the old one stays held. */
    void index(@Nullable EsScriptGraph graph) {
        List<VariableDeclarationModelBase> watchers = new ArrayList<>();
        List<VariableDeclarationModelBase> owner = new ArrayList<>();
        Map<String, VariableDeclarationModelBase> names = new HashMap<>();
        if (graph != null) {
            // sparse: a deleted variable leaves a null so the indices nodes hold stay put
            for (VariableDeclarationModelBase declaration : graph.graphModel.getGraphVariableModels()) {
                if (declaration == null) {
                    continue;
                }
                switch (EsScriptVariableDeclarationModel.replicationOf(declaration)) {
                    case WATCHERS -> watchers.add(declaration);
                    case OWNER -> owner.add(declaration);
                    case NONE -> {
                        continue;
                    }
                }
                names.put(declaration.getName(), declaration);
            }
        }
        watchers.sort(Comparator.comparing(VariableDeclarationModelBase::getName));
        owner.sort(Comparator.comparing(VariableDeclarationModelBase::getName));
        layout[WATCHERS] = watchers;
        layout[OWNER] = owner;
        digest[WATCHERS] = digestOf(WATCHERS, watchers);
        digest[OWNER] = digestOf(OWNER, owner);
        byName = names;
        unresolved.keySet().retainAll(names.keySet());
        received.keySet().retainAll(names.keySet());
    }

    boolean replicates(String name) {
        return byName.containsKey(name);
    }

    /** Whether the script replicates anything — only then does a write need telling the wire about. */
    boolean any() {
        return !byName.isEmpty();
    }

    // ---- the authority's side ----

    /**
     * One slot: nothing (a varint 0) for a slot no variable falls in, else the count, the layout's digest and each
     * value as a length-prefixed run, so a reader without the layout can still step over and hold them.
     */
    void write(int channel, int slot, @Nullable EsScriptRunner runner, @Nullable ESObject root, ESStateOut out) {
        List<VariableDeclarationModelBase> declarations = layout[channel];
        int end = slot == FIELDS - 1 ? declarations.size() : Math.min(slot + 1, declarations.size());
        if (runner == null || slot >= end) {
            out.varInt(0);
            return;
        }
        out.varInt(end - slot);
        out.i16(digest[channel]);
        for (int i = slot; i < end; i++) {
            VariableDeclarationModelBase declaration = declarations.get(i);
            byte[] value = encode(declaration, current(runner, declaration), root);
            out.bytes(value, 0, value.length);
        }
    }

    // ---- a copy's side ----

    /** One slot as {@link #write} wrote it: applied when this copy has the layout, held when it does not. */
    void read(int channel, int slot, @Nullable EsScriptRunner runner, @Nullable ESObject root, ESStateIn in) {
        int count = in.varInt();
        if (count == 0) {
            held[channel][slot] = null;
            return;
        }
        short written = (short) in.i16();
        byte[][] values = new byte[count][];
        for (int i = 0; i < count; i++) {
            values[i] = in.bytes();
        }
        if (runner == null || written != digest[channel]) {
            held[channel][slot] = new Held(written, values);
            return;
        }
        held[channel][slot] = null;
        apply(channel, slot, values, runner, root);
    }

    /**
     * Called once the script resolved anew: what arrived before goes into the new runner, which starts from the
     * declarations' defaults, and then whatever was held for the layout this copy now has.
     */
    void applyToNewRunner(EsScriptRunner runner, @Nullable ESObject root) {
        for (var entry : received.entrySet()) {
            VariableDeclarationModelBase declaration = byName.get(entry.getKey());
            if (declaration != null
                    && typeOf(declaration).equals(entry.getValue().type())) {
                take(declaration, entry.getValue().value(), runner, root);
            }
        }
        for (int channel = 0; channel < 2; channel++) {
            for (int slot = 0; slot < FIELDS; slot++) {
                Held waiting = held[channel][slot];
                if (waiting != null && waiting.digest() == digest[channel]) {
                    held[channel][slot] = null;
                    apply(channel, slot, waiting.values(), runner, root);
                }
            }
        }
    }

    /** A reference that arrived naming an object this tree did not have yet is tried again: the tree changed shape. */
    void followTreeChanges(EsScriptRunner runner, @Nullable ESObject root) {
        if (unresolved.isEmpty()) {
            return;
        }
        var it = unresolved.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            VariableDeclarationModelBase declaration = byName.get(entry.getKey());
            Object resolved = declaration == null
                    ? null
                    : ScriptVariableKinds.forDeclaration(declaration).resolve(entry.getValue(), root);
            if (resolved != null) {
                runner.setVariable(entry.getKey(), resolved);
                arrived.add(entry.getKey());
                it.remove();
            }
        }
    }

    /** The names whose value arrived and changed what this copy held since last asked, in arrival order. */
    List<String> takeArrived() {
        if (arrived.isEmpty()) {
            return List.of();
        }
        List<String> names = List.copyOf(arrived);
        arrived.clear();
        return names;
    }

    private void apply(int channel, int slot, byte[][] values, EsScriptRunner runner, @Nullable ESObject root) {
        List<VariableDeclarationModelBase> declarations = layout[channel];
        for (int i = 0; i < values.length && slot + i < declarations.size(); i++) {
            VariableDeclarationModelBase declaration = declarations.get(slot + i);
            String type = typeOf(declaration);
            Received last = received.get(declaration.getName());
            if (last != null && last.type().equals(type) && Arrays.equals(last.value(), values[i])) {
                continue; // not a change of the server's: carried along beside one, or the slot sent again
            }
            received.put(declaration.getName(), new Received(type, values[i]));
            take(declaration, values[i], runner, root);
        }
    }

    /** One value the server sent: written, and told, when it is not what the copy holds. */
    private void take(
            VariableDeclarationModelBase declaration, byte[] bytes, EsScriptRunner runner, @Nullable ESObject root) {
        String name = declaration.getName();
        // whatever arrived before is superseded, equal or not: a reference the server has since cleared must not be
        // resolved into the variable when its object turns up
        unresolved.remove(name);
        if (Arrays.equals(bytes, encode(declaration, current(runner, declaration), root))) {
            return;
        }
        Object value = decode(declaration, bytes, root);
        if (value instanceof Unresolved reference) {
            unresolved.put(name, reference.stored());
            value = null;
        }
        runner.setVariable(name, value);
        arrived.add(name);
    }

    private static String typeOf(VariableDeclarationModelBase declaration) {
        TypeHandle handle = declaration.getDataTypeHandle();
        return handle == null ? "" : handle.getIdentification();
    }

    // ---- values ----

    /** What the script reads for the variable: the store's value, else the declaration's default. */
    @Nullable
    private static Object current(EsScriptRunner runner, VariableDeclarationModelBase declaration) {
        String name = declaration.getName();
        return runner.hasVariable(name) ? runner.variable(name) : ScriptVariableKinds.declaredDefault(declaration);
    }

    private enum Scalar {
        NONE,
        FLOAT,
        INT,
        BOOL,
        DOUBLE,
        LONG,
        TEXT
    }

    private static Scalar scalar(@Nullable Type type) {
        if (type == float.class || type == Float.class) {
            return Scalar.FLOAT;
        }
        if (type == int.class || type == Integer.class) {
            return Scalar.INT;
        }
        if (type == boolean.class || type == Boolean.class) {
            return Scalar.BOOL;
        }
        if (type == double.class || type == Double.class) {
            return Scalar.DOUBLE;
        }
        if (type == long.class || type == Long.class) {
            return Scalar.LONG;
        }
        return type == String.class ? Scalar.TEXT : Scalar.NONE;
    }

    /**
     * A value by its declared type, so both ends agree on the form without a tag: a number in its own width, a text as
     * itself, anything else as the NBT its kind saves (an object as its uuid, so the receiver resolves its own). Empty
     * for null, and for a value that is not of the declared type or cannot be saved — said once.
     */
    static byte[] encode(VariableDeclarationModelBase declaration, @Nullable Object value, @Nullable ESObject root) {
        if (value == null) {
            return NOTHING;
        }
        ESStateBytes out = new ESStateBytes(8);
        switch (scalar(declaration.getDataType())) {
            case FLOAT -> {
                if (!(value instanceof Number number)) {
                    return NOTHING;
                }
                out.f32(number.floatValue());
            }
            case INT -> {
                if (!(value instanceof Number number)) {
                    return NOTHING;
                }
                out.varInt(number.intValue());
            }
            case BOOL -> {
                if (!(value instanceof Boolean flag)) {
                    return NOTHING;
                }
                out.bool(flag);
            }
            case DOUBLE -> {
                if (!(value instanceof Number number)) {
                    return NOTHING;
                }
                out.f64(number.doubleValue());
            }
            case LONG -> {
                if (!(value instanceof Number number)) {
                    return NOTHING;
                }
                out.varLong(number.longValue());
            }
            case TEXT -> out.utf(value.toString());
            case NONE -> {
                return saved(declaration, value, root);
            }
        }
        return out.toByteArray();
    }

    private static byte[] saved(VariableDeclarationModelBase declaration, Object value, @Nullable ESObject root) {
        try {
            ScriptVariableKinds.Kind kind = ScriptVariableKinds.forDeclaration(declaration);
            Object stored = kind.stored(value, root, declaration);
            if (stored == null) {
                return NOTHING;
            }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            NbtIo.write(ScriptVariableKinds.wrap(kind, stored, declaration), new DataOutputStream(bytes));
            return bytes.toByteArray();
        } catch (Exception e) {
            WarnOnce.warn(
                    "script-variable-encode:" + declaration.getName() + ":"
                            + e.getClass().getName(),
                    e,
                    "the replicated variable '{}' could not be encoded; it travels as nothing",
                    declaration.getName());
            return NOTHING;
        }
    }

    /** A reference whose target this tree does not have: its stored form, kept to try again. */
    private record Unresolved(Object stored) {}

    /** What {@link #encode} wrote, as the script reads it; null for nothing or a form this side cannot read. */
    @Nullable
    private static Object decode(VariableDeclarationModelBase declaration, byte[] bytes, @Nullable ESObject root) {
        if (bytes.length == 0) {
            return null;
        }
        ESStateBytes in = ESStateBytes.reading(bytes);
        return switch (scalar(declaration.getDataType())) {
            case FLOAT -> in.f32();
            case INT -> in.varInt();
            case BOOL -> in.bool();
            case DOUBLE -> in.f64();
            case LONG -> in.varLong();
            case TEXT -> in.utf();
            case NONE -> loaded(declaration, bytes, root);
        };
    }

    @Nullable
    private static Object loaded(VariableDeclarationModelBase declaration, byte[] bytes, @Nullable ESObject root) {
        try {
            CompoundTag tag = NbtIo.read(new DataInputStream(new ByteArrayInputStream(bytes)));
            Object stored = ScriptVariableKinds.unwrap(tag, declaration);
            if (stored == null) {
                return null;
            }
            ScriptVariableKinds.Kind kind = ScriptVariableKinds.forDeclaration(declaration);
            Object resolved = kind.resolve(stored, root);
            return resolved == null && kind.isReference() ? new Unresolved(stored) : resolved;
        } catch (IOException | RuntimeException e) {
            WarnOnce.warn(
                    "script-variable-decode:" + declaration.getName() + ":"
                            + e.getClass().getName(),
                    e,
                    "the replicated variable '{}' arrived in a form this side cannot read; it was left as it was",
                    declaration.getName());
            return null;
        }
    }

    private static short digestOf(int channel, List<VariableDeclarationModelBase> declarations) {
        int rolling = 17 + channel;
        for (VariableDeclarationModelBase declaration : declarations) {
            TypeHandle handle = declaration.getDataTypeHandle();
            rolling = rolling * 31 + declaration.getName().hashCode();
            rolling = rolling * 31
                    + (handle == null ? 0 : handle.getIdentification().hashCode());
        }
        return (short) (rolling ^ (rolling >>> 16));
    }
}
