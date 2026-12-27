package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.animation.EsVarTypes;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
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
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.NbtIo;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector2d;
import org.joml.Vector2f;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.joml.Vector4d;
import org.joml.Vector4f;

/**
 * A prefab script's replicated variables on the wire (doc 68 §14): the part of {@link ScriptComponent}'s state that
 * its script decides rather than its class.
 *
 * <p>A component's state schema is its class's, so there are {@link #FIELDS} slots per channel rather than a field per
 * variable: the n-th replicated variable of a channel, by name, travels in the n-th slot, and the last slot carries the
 * rest. Each slot is compared and sent on its own, so a counter moving every tick sends that counter alone.
 *
 * <p>Both ends read the layout from the same asset, so a slot carries values alone, behind a digest of the layout. A
 * copy on another version of the script, or with none resolved yet, holds what arrived until its layout matches.
 *
 * <p>A copy takes a value only when it is not what last arrived for that variable, so one carried along beside
 * another's change does not write over what the copy set itself; and it is told ({@link #takeArrived}) only when the
 * value differs from what it holds — Unreal's {@code REPNOTIFY_OnChanged}.
 *
 * <p>An object or a component travels as its uuid, found in the copy's own tree; one of another tree also carries the
 * entity and mount that tree is on, as Unreal replicates a reference to any replicated actor. One that is not there
 * (yet) reads as null until it turns up, and one whose tree goes (its entity out of view) is let go of and looked for
 * again — Unreal's unmapped references. On the server, one whose object is destroyed becomes null, and that is sent.
 */
final class ReplicatedScriptVariables {

    /** Slots per channel: two channels in a schema of at most 64 fields. */
    static final int FIELDS = 8;

    static final int WATCHERS = 0;
    static final int OWNER = 1;

    private static final byte[] NOTHING = new byte[0];
    private static final int OWN_TREE = -1;

    // what a value that is neither a number nor a text is written as (stored)
    private static final int OBJECT_FORM = 1;
    private static final int COMPONENT_FORM = 2;
    private static final int VECTOR2_FORM = 3;
    private static final int VECTOR3_FORM = 4;
    private static final int VECTOR4_FORM = 5;
    private static final int QUATERNION_FORM = 6;
    private static final int NBT_FORM = 7;
    private static final int VECTOR2D_FORM = 8;
    private static final int VECTOR3D_FORM = 9;
    private static final int VECTOR4D_FORM = 10;

    /** What {@link #decode} answers for a value this side cannot read: the variable is left as it was. */
    private static final Object UNREADABLE = new Object();

    @SuppressWarnings("unchecked")
    private final List<VariableDeclarationModelBase>[] layout = new List[] {List.of(), List.of()};

    private final short[] digest = new short[2];
    private Map<String, VariableDeclarationModelBase> byName = Map.of();
    /** Once per layout: {@link ScriptVariableKinds#forDeclaration} is a locked scan, and a dirty tick encodes them all. */
    private Map<VariableDeclarationModelBase, ScriptVariableKinds.Kind> kinds = Map.of();
    /** The replicated variables that hold an object or a component. */
    private List<String> references = List.of();

    private record Written(Object value, byte[] bytes) {}

    /**
     * What each object a reference held was last written as. Destroyed, it can no longer be named, and until
     * {@link #dropDestroyed} lets go of it on the next tick it is written as before: its entity's death, after this
     * one's tick, is not a change the audit should find undeclared.
     */
    private final Map<String, Written> written = new HashMap<>();

    private record Held(short digest, byte[][] values) {}

    /** Per channel and slot: what arrived under a layout this copy does not have (yet). */
    private final Held[][] held = new Held[2][FIELDS];

    private record Received(String type, byte[] value) {}

    /**
     * What arrived last, by variable, kept while the script resolves anew or is briefly gone: the server does not send
     * a value it has not changed again, so a fresh runner takes it from here.
     */
    private final Map<String, Received> received = new HashMap<>();

    /** A reference whose object was not found: its stored form, and the entity and mount of the tree it is in. */
    private record Pending(Object stored, int entity, String mount) {}

    private final Map<String, Pending> unresolved = new HashMap<>();

    /** The objects references were found as, by variable: watched for their tree going. */
    private final Map<String, Object> found = new HashMap<>();

    private final Set<String> arrived = new LinkedHashSet<>();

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
        Map<VariableDeclarationModelBase, ScriptVariableKinds.Kind> kindsOf = new IdentityHashMap<>();
        List<String> objects = new ArrayList<>();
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
                ScriptVariableKinds.Kind kind = ScriptVariableKinds.forDeclaration(declaration);
                kindsOf.put(declaration, kind);
                if (kind.isReference()) {
                    objects.add(declaration.getName());
                }
            }
            unresolved.keySet().retainAll(names.keySet());
            found.keySet().retainAll(names.keySet());
            received.keySet().retainAll(names.keySet());
        }
        watchers.sort(Comparator.comparing(VariableDeclarationModelBase::getName));
        owner.sort(Comparator.comparing(VariableDeclarationModelBase::getName));
        layout[WATCHERS] = watchers;
        layout[OWNER] = owner;
        digest[WATCHERS] = digestOf(WATCHERS, watchers);
        digest[OWNER] = digestOf(OWNER, owner);
        byName = names;
        kinds = kindsOf;
        references = objects.isEmpty() ? List.of() : objects;
        written.clear(); // a cache; the component declares a change on every re-index anyway
    }

    boolean replicates(String name) {
        return byName.containsKey(name);
    }

    boolean any() {
        return !byName.isEmpty();
    }

    /** Whether a value the server sent is what this copy holds for {@code name}, rather than its own. */
    boolean hasReceived(String name) {
        return received.containsKey(name);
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
            byte[] value = written(declaration, current(runner, declaration), root);
            out.bytes(value, 0, value.length);
        }
    }

    private byte[] written(VariableDeclarationModelBase declaration, @Nullable Object value, @Nullable ESObject root) {
        if (!(value instanceof ESObject) && !(value instanceof ESComponent)) {
            if (!written.isEmpty()) {
                written.remove(declaration.getName());
            }
            return encode(declaration, value, root);
        }
        Written last = written.get(declaration.getName());
        if (last != null && last.value() == value && gone(value)) {
            return last.bytes();
        }
        byte[] bytes = encode(declaration, value, root);
        written.put(declaration.getName(), new Written(value, bytes));
        return bytes;
    }

    // ---- a copy's side ----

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
     * A fresh runner starts from the declarations' defaults: what arrived before goes back in, then what was held for
     * the layout it has.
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

    /**
     * Every tick on a copy. A reference whose object's tree went (its entity out of view) is let go of, as Unreal's
     * reference to a destroyed actor goes null, and waits with the others; those waiting are looked for again — another
     * entity may only now be in view, a tree only now built — and written, and told, when found.
     */
    void followReferences(EsScriptRunner runner, @Nullable ESObject root) {
        if (!found.isEmpty()) {
            var it = found.entrySet().iterator();
            while (it.hasNext()) {
                var entry = it.next();
                if (!gone(entry.getValue())) {
                    continue;
                }
                it.remove();
                String name = entry.getKey();
                Received last = received.get(name);
                VariableDeclarationModelBase declaration = byName.get(name);
                // not if the copy has since written its own
                if (runner.variable(name) == entry.getValue() && last != null && declaration != null) {
                    runner.setVariable(name, null);
                    Pending reference = reference(declaration, last.value());
                    if (reference != null) {
                        unresolved.put(name, reference);
                    }
                }
            }
        }
        if (unresolved.isEmpty()) {
            return;
        }
        var it = unresolved.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            VariableDeclarationModelBase declaration = byName.get(entry.getKey());
            Object resolved = declaration == null ? null : resolve(kindOf(declaration), entry.getValue(), root);
            if (resolved != null && !gone(resolved)) {
                runner.setVariable(entry.getKey(), resolved);
                found.put(entry.getKey(), resolved);
                arrived.add(entry.getKey());
                it.remove();
            }
        }
    }

    /**
     * A replicated reference whose object is destroyed — its entity gone — is let go of, on every side, as Unreal's
     * garbage collector nulls a reference to a destroyed actor; true when one was. Left holding it, the slot would
     * change under the authority's audit with nothing declared: the object can no longer be named.
     */
    boolean dropDestroyed(EsScriptRunner runner) {
        boolean dropped = false;
        for (int i = 0; i < references.size(); i++) {
            String name = references.get(i);
            Object value = runner.variable(name);
            if (value != null && gone(value)) {
                runner.setVariable(name, null);
                dropped = true;
            }
        }
        return dropped;
    }

    private static boolean gone(Object reference) {
        if (reference instanceof ESObject object) {
            return object.isDestroyed();
        }
        if (reference instanceof ESComponent component) {
            return component.owner() == null || component.owner().isDestroyed();
        }
        return false;
    }

    /** The variables whose value arrived and changed since last asked, in arrival order. */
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

    private void take(
            VariableDeclarationModelBase declaration, byte[] bytes, EsScriptRunner runner, @Nullable ESObject root) {
        String name = declaration.getName();
        // superseded, equal or not: a reference the server has since cleared must not be filled in when its object
        // turns up
        unresolved.remove(name);
        Object held = current(runner, declaration);
        boolean reference = kindOf(declaration).isReference();
        if (Arrays.equals(bytes, encode(declaration, held, root))) {
            if (held != null && reference) {
                found.put(name, held);
            }
            return;
        }
        found.remove(name);
        Object value = decode(declaration, bytes, root);
        if (value == UNREADABLE) {
            return;
        }
        if (value instanceof Pending pending) {
            unresolved.put(name, pending);
            if (held == null) {
                return; // null already: nothing changed until the object turns up
            }
            value = null;
        } else if (value != null && reference) {
            found.put(name, value);
        }
        runner.setVariable(name, value);
        arrived.add(name);
    }

    private static String typeOf(VariableDeclarationModelBase declaration) {
        TypeHandle handle = declaration.getDataTypeHandle();
        return handle == null ? "" : handle.getIdentification();
    }

    // ---- values ----

    /** An absent variable reads as the declaration's default, and that is what the server holds for it. */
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
     * itself, anything else in the form {@link #stored} writes. Empty for null, and for a value that is not of the
     * declared type or cannot be saved.
     */
    private byte[] encode(VariableDeclarationModelBase declaration, @Nullable Object value, @Nullable ESObject root) {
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
                return stored(declaration, value, root, out);
            }
        }
        return out.toByteArray();
    }

    /**
     * What goes neither as a number nor as a text (an asset or a tag is a text): a form byte, then the value bare where
     * the form is one of ours — an object or a component as uuids, a vector or a rotation as floats (a double vector
     * as doubles) — and the kind's
     * NBT otherwise. A reference then says whose tree it is in. Bare because these are sent each time they change and
     * the NBT spelled out the kind and its keys (seventy bytes for three floats); both ends know the type from the
     * layout.
     */
    private byte[] stored(
            VariableDeclarationModelBase declaration, Object value, @Nullable ESObject root, ESStateBytes out) {
        try {
            ScriptVariableKinds.Kind kind = kindOf(declaration);
            Object stored = kind.stored(value, root, declaration);
            if (stored == null) {
                return NOTHING;
            }
            if (kind == ScriptVariableKinds.OBJECT) {
                out.varInt(OBJECT_FORM);
                uuid(out, ((ESObjectRef) stored).target());
            } else if (kind == ScriptVariableKinds.COMPONENT) {
                ESComponentRef ref = (ESComponentRef) stored;
                out.varInt(COMPONENT_FORM);
                uuid(out, ref.object());
                uuid(out, ref.component());
            } else if (kind != ScriptVariableKinds.DEFAULT || !bare(stored, out)) {
                out.varInt(NBT_FORM);
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                NbtIo.write(ScriptVariableKinds.wrap(kind, stored, declaration), new DataOutputStream(bytes));
                byte[] nbt = bytes.toByteArray();
                out.bytes(nbt, 0, nbt.length);
            }
            if (kind.isReference() && !home(value, root, out)) {
                // its entity is gone, or it never had one: null, as a destroyed actor's reference arrives in Unreal
                return NOTHING;
            }
            return out.toByteArray();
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

    /** The root of the tree an object or a component is in; null for any other value. */
    @Nullable
    private static ESObject treeOf(Object value) {
        ESObject object = value instanceof ESObject given
                ? given
                : value instanceof ESComponent component ? component.owner() : null;
        return object == null ? null : object.root();
    }

    /**
     * Whose tree a reference is in: 0 for the copy's own, else the network id of the entity that tree is on, plus one,
     * and the mount. False for a tree on no entity.
     */
    private static boolean home(Object value, @Nullable ESObject root, ESStateBytes out) {
        ESObject home = treeOf(value);
        if (home == null || home == root) {
            out.varInt(0);
            return true;
        }
        PrefabInstance tree = home.tree();
        Entity host = tree == null ? null : tree.host();
        if (host == null) {
            return false;
        }
        out.varInt(host.getId() + 1);
        out.utf(home.mountId());
        return true;
    }

    private static boolean bare(Object value, ESStateBytes out) {
        if (value instanceof Vector3f vector) {
            out.varInt(VECTOR3_FORM);
            out.f32(vector.x);
            out.f32(vector.y);
            out.f32(vector.z);
        } else if (value instanceof Vector2f vector) {
            out.varInt(VECTOR2_FORM);
            out.f32(vector.x);
            out.f32(vector.y);
        } else if (value instanceof Vector4f vector) {
            out.varInt(VECTOR4_FORM);
            out.f32(vector.x);
            out.f32(vector.y);
            out.f32(vector.z);
            out.f32(vector.w);
        } else if (value instanceof Quaternionf rotation) {
            out.varInt(QUATERNION_FORM);
            out.f32(rotation.x);
            out.f32(rotation.y);
            out.f32(rotation.z);
            out.f32(rotation.w);
        } else if (value instanceof Vector3d vector) {
            out.varInt(VECTOR3D_FORM);
            out.f64(vector.x);
            out.f64(vector.y);
            out.f64(vector.z);
        } else if (value instanceof Vector2d vector) {
            out.varInt(VECTOR2D_FORM);
            out.f64(vector.x);
            out.f64(vector.y);
        } else if (value instanceof Vector4d vector) {
            out.varInt(VECTOR4D_FORM);
            out.f64(vector.x);
            out.f64(vector.y);
            out.f64(vector.z);
            out.f64(vector.w);
        } else {
            return false;
        }
        return true;
    }

    private static void uuid(ESStateBytes out, @Nullable UUID id) {
        long most = id == null ? 0L : id.getMostSignificantBits();
        long least = id == null ? 0L : id.getLeastSignificantBits();
        out.i32((int) (most >>> 32));
        out.i32((int) most);
        out.i32((int) (least >>> 32));
        out.i32((int) least);
    }

    private static UUID uuid(ESStateBytes in) {
        long most = ((long) in.i32() << 32) | (in.i32() & 0xFFFFFFFFL);
        long least = ((long) in.i32() << 32) | (in.i32() & 0xFFFFFFFFL);
        return new UUID(most, least);
    }

    /**
     * What {@link #encode} wrote, as the script reads it: null for nothing, a {@link Pending} for a reference whose
     * object is not here, {@link #UNREADABLE} for a form this side cannot read.
     */
    @Nullable
    private Object decode(VariableDeclarationModelBase declaration, byte[] bytes, @Nullable ESObject root) {
        if (bytes.length == 0) {
            return null;
        }
        try {
            ESStateBytes in = ESStateBytes.reading(bytes);
            return switch (scalar(declaration.getDataType())) {
                case FLOAT -> in.f32();
                case INT -> in.varInt();
                case BOOL -> in.bool();
                case DOUBLE -> in.f64();
                case LONG -> in.varLong();
                case TEXT -> in.utf();
                case NONE -> loaded(declaration, in, root);
            };
        } catch (IOException | RuntimeException e) {
            return unreadable(declaration, e);
        }
    }

    @Nullable
    private Object loaded(VariableDeclarationModelBase declaration, ESStateBytes in, @Nullable ESObject root)
            throws IOException {
        ScriptVariableKinds.Kind kind = kindOf(declaration);
        Object stored = storedForm(declaration, kind, in);
        Pending reference = stored != null && kind.isReference() ? pendingOf(stored, in) : null;
        // bytes left over: written in a form this side does not read the way it was written
        if (stored == null || in.remaining() != 0) {
            return unreadable(declaration, null);
        }
        if (reference == null) {
            return kind.resolve(stored, root);
        }
        Object resolved = resolve(kind, reference, root);
        return resolved == null ? reference : resolved;
    }

    /** The stored form {@link #stored} wrote; null for a form that is not this variable's kind's. */
    @Nullable
    private static Object storedForm(
            VariableDeclarationModelBase declaration, ScriptVariableKinds.Kind kind, ESStateBytes in)
            throws IOException {
        int form = in.varInt();
        return switch (form) {
            case OBJECT_FORM -> kind == ScriptVariableKinds.OBJECT ? ESObjectRef.of(uuid(in)) : null;
            case COMPONENT_FORM -> kind == ScriptVariableKinds.COMPONENT ? ESComponentRef.of(uuid(in), uuid(in)) : null;
            case VECTOR2_FORM -> declared(declaration, kind, new Vector2f(in.f32(), in.f32()));
            case VECTOR3_FORM -> declared(declaration, kind, new Vector3f(in.f32(), in.f32(), in.f32()));
            case VECTOR4_FORM -> declared(declaration, kind, new Vector4f(in.f32(), in.f32(), in.f32(), in.f32()));
            case QUATERNION_FORM ->
                declared(declaration, kind, new Quaternionf(in.f32(), in.f32(), in.f32(), in.f32()));
            case VECTOR2D_FORM -> declared(declaration, kind, new Vector2d(in.f64(), in.f64()));
            case VECTOR3D_FORM -> declared(declaration, kind, new Vector3d(in.f64(), in.f64(), in.f64()));
            case VECTOR4D_FORM -> declared(declaration, kind, new Vector4d(in.f64(), in.f64(), in.f64(), in.f64()));
            case NBT_FORM ->
                ScriptVariableKinds.unwrap(
                        NbtIo.read(new DataInputStream(new ByteArrayInputStream(in.bytes()))), declaration);
            default -> null;
        };
    }

    @Nullable
    private static Object declared(
            VariableDeclarationModelBase declaration, ScriptVariableKinds.Kind kind, Object value) {
        return kind == ScriptVariableKinds.DEFAULT
                        && declaration.getDataType() instanceof Class<?> type
                        && type.isInstance(value)
                ? value
                : null;
    }

    /** The reference {@code bytes} hold, not looked for; null for no reference. */
    @Nullable
    private Pending reference(VariableDeclarationModelBase declaration, byte[] bytes) {
        ScriptVariableKinds.Kind kind = kindOf(declaration);
        if (bytes.length == 0 || !kind.isReference()) {
            return null;
        }
        try {
            ESStateBytes in = ESStateBytes.reading(bytes);
            Object stored = storedForm(declaration, kind, in);
            return stored == null ? null : pendingOf(stored, in);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** The rest of a reference: whose tree it is in ({@link #home}). */
    private static Pending pendingOf(Object stored, ESStateBytes in) {
        int entity = in.varInt() - 1;
        return entity < 0 ? new Pending(stored, OWN_TREE, "") : new Pending(stored, entity, in.utf());
    }

    private ScriptVariableKinds.Kind kindOf(VariableDeclarationModelBase declaration) {
        ScriptVariableKinds.Kind kind = kinds.get(declaration);
        return kind != null ? kind : ScriptVariableKinds.forDeclaration(declaration);
    }

    private static Object unreadable(VariableDeclarationModelBase declaration, @Nullable Exception e) {
        String key = "script-variable-decode:" + declaration.getName();
        String message = "the replicated variable '{}' arrived in a form this side cannot read; it was left as it was";
        if (e == null) {
            WarnOnce.warn(key, message, declaration.getName());
        } else {
            WarnOnce.warn(key + ":" + e.getClass().getName(), e, message, declaration.getName());
        }
        return UNREADABLE;
    }

    @Nullable
    private static Object resolve(ScriptVariableKinds.Kind kind, Pending reference, @Nullable ESObject root) {
        ESObject in = reference.entity() == OWN_TREE ? root : mountRoot(root, reference.entity(), reference.mount());
        return in == null ? null : kind.resolve(reference.stored(), in);
    }

    /** The root of {@code mount} on the entity of that network id, in the level of {@code near}'s tree. */
    @Nullable
    private static ESObject mountRoot(@Nullable ESObject near, int entityId, String mount) {
        PrefabInstance here = near == null ? null : near.tree();
        Level level = here == null ? null : here.level();
        Entity entity = level == null ? null : ESLevelRuntime.bodyOf(level, entityId);
        ESEntityRuntime runtime = entity == null ? null : ESEntityRuntime.of(entity);
        PrefabInstance tree = runtime == null ? null : runtime.instance(mount);
        return tree == null ? null : tree.root();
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
