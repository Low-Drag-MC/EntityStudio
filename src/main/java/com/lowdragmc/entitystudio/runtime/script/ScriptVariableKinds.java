package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESRegistries;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.kilagraph.graph.type.Vectors;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorAccessors;
import com.lowdragmc.lowdraglib2.configurator.accessors.IConfiguratorAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ValueConfigurator;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.constant.Constant;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.constant.TypeConstant;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.utils.ReflectionUtils;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * How each kind of exposed variable is stored, resolved and edited: an open registry, so an add-on that brings its own
 * reference type (a hit-box, a socket, a resource of its own) plugs it in the same way the built-in ones are, and
 * {@link ScriptComponent} never branches on a type.
 *
 * <p>A kind owns four translations of one variable:
 * <ul>
 *   <li>a value handed in from outside (the Inspector row, a Java caller, another script's
 *       {@code Set Script Variable}) → its stored form ({@link Kind#stored}): an object becomes a uuid reference, a
 *       number is coerced to the declared width;</li>
 *   <li>stored form ↔ NBT ({@link Kind#save} / {@link Kind#load}), which is what the component saves in the
 *       prefab;</li>
 *   <li>stored form → what the running script reads ({@link Kind#resolve}): a reference becomes the live object of
 *       this tree;</li>
 *   <li>stored form → the Details row ({@link Kind#row}).</li>
 * </ul>
 * A reference kind ({@link Kind#isReference}) is re-resolved when the tree changes shape; new ids re-point its saved
 * form via {@code ESReferences}.
 *
 * <p>Built in: an {@code ESObject} ({@link ESObjectRef}), an {@code ESComponent} ({@link ESComponentRef}), every asset
 * kind ({@code EsAssetTypeHandles}: the library path, a string), a gameplay tag, tag set or query (a string), and
 * everything else through LDLib2's typed constants. Kinds registered later are asked first, so an add-on can also take
 * over a type.
 */
public final class ScriptVariableKinds {

    public interface Kind {

        /** A stable id, written beside every saved value so it can be read back before its script is. */
        String id();

        /** Whether this kind handles variables declared like that. */
        boolean handles(VariableDeclarationModelBase declaration);

        /** The stored form of a value given from outside; null means "clear: read the declaration's default". */
        @Nullable
        Object stored(@Nullable Object value, @Nullable ESObject root, VariableDeclarationModelBase declaration);

        Tag save(Object stored);

        /** The stored form back from NBT, or null when the tag is not this kind's (the declaration changed). */
        @Nullable
        Object load(Tag tag, VariableDeclarationModelBase declaration);

        /** What the running script reads for the stored form. */
        @Nullable
        Object resolve(Object stored, @Nullable ESObject root);

        /** Whether the stored form points into the tree, and so must follow shape changes. */
        default boolean isReference() {
            return false;
        }

        /**
         * The Details row, or null for a type nothing can edit. {@code stored} supplies the current
         * stored form (null when the instance has none), {@code fallback} the declaration's default.
         */
        @Nullable
        Configurator row(
                String name,
                Supplier<Object> stored,
                Consumer<Object> set,
                Supplier<ESObject> root,
                @Nullable Object fallback);
    }

    private static final List<Kind> KINDS = new ArrayList<>();

    private ScriptVariableKinds() {}

    /** Registers a kind ahead of the ones already there. */
    public static synchronized void register(Kind kind) {
        KINDS.add(0, kind);
    }

    /** The kind for a declaration: always one; the last resort is the typed constant. */
    public static synchronized Kind forDeclaration(VariableDeclarationModelBase declaration) {
        for (Kind kind : KINDS) {
            if (kind.handles(declaration)) {
                return kind;
            }
        }
        return DEFAULT;
    }

    /** The kind registered under the id, or null. */
    @Nullable
    public static synchronized Kind byId(String id) {
        if (DEFAULT.id().equals(id)) {
            return DEFAULT;
        }
        for (Kind kind : KINDS) {
            if (kind.id().equals(id)) {
                return kind;
            }
        }
        return null;
    }

    // ---- the saved shape: {kind, value} ----

    private static final String KIND_KEY = "kind";
    private static final String VALUE_KEY = "value";

    /** What the component saves for one variable: the kind's id beside the kind's own tag. */
    public static CompoundTag wrap(Kind kind, Object stored, @Nullable VariableDeclarationModelBase declaration) {
        CompoundTag tag = new CompoundTag();
        tag.putString(KIND_KEY, kind.id());
        tag.put(VALUE_KEY, save(kind, stored, declaration));
        return tag;
    }

    /** The kind a saved value was written by, or null for a tag nobody wrote. */
    @Nullable
    public static Kind kindOf(@Nullable CompoundTag saved) {
        return saved == null ? null : byId(saved.getString(KIND_KEY));
    }

    /**
     * The stored form back from a saved value, checked against the declaration when one is given (the script is
     * resolvable) and taken on the kind's word alone when it is not, which lets a component off any tree still say
     * what it holds.
     */
    @Nullable
    public static Object unwrap(@Nullable CompoundTag saved, @Nullable VariableDeclarationModelBase declaration) {
        Kind kind = kindOf(saved);
        if (kind == null) {
            return null;
        }
        if (declaration != null && forDeclaration(declaration) != kind) {
            return null; // the variable changed type since this was saved
        }
        return kind.load(saved.get(VALUE_KEY), declaration);
    }

    // ---- built in ----

    /** An object of the tree, kept by uuid. */
    public static final Kind OBJECT = new Kind() {
        @Override
        public String id() {
            return "object";
        }

        @Override
        public boolean handles(VariableDeclarationModelBase declaration) {
            return ESObject.class.equals(declaration.getDataType());
        }

        @Override
        public Object stored(
                @Nullable Object value, @Nullable ESObject root, VariableDeclarationModelBase declaration) {
            ESObjectRef ref = value instanceof ESObjectRef given
                    ? given
                    : new ESObjectRef(value instanceof ESObject object ? object : null);
            return ref.isSet() ? ref : null;
        }

        @Override
        public Tag save(Object stored) {
            return ((ESObjectRef) stored).serialize();
        }

        @Override
        public Object load(Tag tag, VariableDeclarationModelBase declaration) {
            if (!(tag instanceof StringTag)) {
                return null;
            }
            ESObjectRef ref = ESObjectRef.deserialize(tag.getAsString());
            return ref.isSet() ? ref : null;
        }

        @Override
        public Object resolve(Object stored, @Nullable ESObject root) {
            return ((ESObjectRef) stored).resolve(root);
        }

        @Override
        public boolean isReference() {
            return true;
        }

        @Override
        public Configurator row(
                String name,
                Supplier<Object> stored,
                Consumer<Object> set,
                Supplier<ESObject> root,
                @Nullable Object fallback) {
            // the "drag a Hierarchy row here" row, the same one PoseSourceComponent's bones use
            return InspectorFields.objectRef(
                    name, () -> stored.get() instanceof ESObjectRef ref ? ref : new ESObjectRef(), set::accept, root);
        }
    };

    /** A component of an object of the tree: the object by uuid, the component by its id. */
    public static final Kind COMPONENT = new Kind() {
        @Override
        public String id() {
            return "component";
        }

        @Override
        public boolean handles(VariableDeclarationModelBase declaration) {
            return ESComponent.class.equals(declaration.getDataType());
        }

        @Override
        public Object stored(
                @Nullable Object value, @Nullable ESObject root, VariableDeclarationModelBase declaration) {
            ESComponentRef ref = value instanceof ESComponentRef given
                    ? given
                    : new ESComponentRef(value instanceof ESComponent component ? component : null);
            return ref.isSet() ? ref : null;
        }

        @Override
        public Tag save(Object stored) {
            return ((ESComponentRef) stored).serialize();
        }

        @Override
        public Object load(Tag tag, VariableDeclarationModelBase declaration) {
            if (!(tag instanceof CompoundTag compound)) {
                return null;
            }
            ESComponentRef ref = ESComponentRef.deserialize(compound);
            return ref.isSet() ? ref : null;
        }

        @Override
        public Object resolve(Object stored, @Nullable ESObject root) {
            return ((ESComponentRef) stored).resolve(root);
        }

        @Override
        public boolean isReference() {
            return true;
        }

        @Override
        public Configurator row(
                String name,
                Supplier<Object> stored,
                Consumer<Object> set,
                Supplier<ESObject> root,
                @Nullable Object fallback) {
            return InspectorFields.componentRef(
                    name,
                    () -> stored.get() instanceof ESComponentRef ref ? ref : new ESComponentRef(),
                    set::accept,
                    root);
        }
    };

    /** A reference into a library: the asset's path, a string, under the kind's own handle. */
    public static final Kind ASSET = new Kind() {
        @Override
        public String id() {
            return "asset";
        }

        @Override
        public boolean handles(VariableDeclarationModelBase declaration) {
            return EsAssetTypeHandles.kindOf(declaration.getDataTypeHandle()) != null;
        }

        @Override
        public Object stored(
                @Nullable Object value, @Nullable ESObject root, VariableDeclarationModelBase declaration) {
            String ref = value == null ? "" : value.toString();
            return ref.isEmpty() ? null : ref;
        }

        @Override
        public Tag save(Object stored) {
            return StringTag.valueOf((String) stored);
        }

        @Override
        public Object load(Tag tag, VariableDeclarationModelBase declaration) {
            return tag instanceof StringTag ? tag.getAsString() : null;
        }

        @Override
        public Object resolve(Object stored, @Nullable ESObject root) {
            return stored;
        }

        @Override
        public Configurator row(
                String name,
                Supplier<Object> stored,
                Consumer<Object> set,
                Supplier<ESObject> root,
                @Nullable Object fallback) {
            return null; // which library is the declaration's handle: see ScriptVariableKinds.row
        }
    };

    /**
     * A gameplay tag, a set of them or a query (the name, the names, the text) under one of {@link EsTagTypeHandles}'
     * handles. A string, like an asset reference, and edited like one: the Details row is the picker, the rows of
     * pickers, or the validated text
     * ({@link #row(Kind, String, Supplier, Consumer, Supplier, Object, VariableDeclarationModelBase)}).
     */
    public static final Kind TAG = new Kind() {
        @Override
        public String id() {
            return "tag";
        }

        @Override
        public boolean handles(VariableDeclarationModelBase declaration) {
            var handle = declaration.getDataTypeHandle();
            return EsTagTypeHandles.TAG.equals(handle)
                    || EsTagTypeHandles.TAG_CONTAINER.equals(handle)
                    || EsTagTypeHandles.TAG_QUERY.equals(handle);
        }

        @Override
        public Object stored(
                @Nullable Object value, @Nullable ESObject root, VariableDeclarationModelBase declaration) {
            String text = value == null ? "" : value.toString();
            return text.isEmpty() ? null : text;
        }

        @Override
        public Tag save(Object stored) {
            return StringTag.valueOf((String) stored);
        }

        @Override
        public Object load(Tag tag, VariableDeclarationModelBase declaration) {
            return tag instanceof StringTag ? tag.getAsString() : null;
        }

        @Override
        public Object resolve(Object stored, @Nullable ESObject root) {
            return stored;
        }

        @Override
        public Configurator row(
                String name,
                Supplier<Object> stored,
                Consumer<Object> set,
                Supplier<ESObject> root,
                @Nullable Object fallback) {
            return null; // which of the three is the declaration's handle: see ScriptVariableKinds.row
        }
    };

    /** Everything else: LDLib2's typed constant, edited by the accessor registered for the type. */
    public static final Kind DEFAULT = new Kind() {
        @Override
        public String id() {
            return "constant";
        }

        @Override
        public boolean handles(VariableDeclarationModelBase declaration) {
            return true;
        }

        @Override
        public Object stored(
                @Nullable Object value, @Nullable ESObject root, VariableDeclarationModelBase declaration) {
            return value == null ? null : coerced(declaration.getDataType(), value);
        }

        @Override
        public Tag save(Object stored) {
            throw new IllegalStateException(
                    "the typed constant is saved with its declaration — use ScriptVariableKinds.save");
        }

        @Override
        public Object load(Tag tag, @Nullable VariableDeclarationModelBase declaration) {
            if (!(tag instanceof CompoundTag compound)) {
                return null;
            }
            Constant constant = TypeConstant.deserializeConstant(compound, ESRegistries.lookup());
            if (constant == null) {
                return null;
            }
            if (declaration != null && !Objects.equals(declaration.getDataType(), constant.getType())) {
                // a vector saved before its declaration changed precision: the same value at the other one
                return declaration.getDataType() instanceof Class<?> type
                        ? Vectors.convert(constant.getValue(), type)
                        : null;
            }
            return constant.getValue();
        }

        @Override
        public Object resolve(Object stored, @Nullable ESObject root) {
            return stored;
        }

        @Override
        public Configurator row(
                String name,
                Supplier<Object> stored,
                Consumer<Object> set,
                Supplier<ESObject> root,
                @Nullable Object fallback) {
            throw new IllegalStateException("use row(name, stored, set, root, fallback, declaration)");
        }
    };

    static {
        KINDS.add(OBJECT);
        KINDS.add(COMPONENT);
        KINDS.add(ASSET);
        KINDS.add(TAG);
    }

    // ---- the two operations that need the declaration beside the stored form ----

    /**
     * What a variable is worth when nothing has overridden it: the declaration's own initial value.
     *
     * <p>Null for a declaration with no initialization model, which LDLib2 creates only for the types it considers to
     * {@code requiresInitialization}. Callers hand this to {@link #row} as the fallback, so a cleared row shows what
     * clearing it gave back.
     */
    @Nullable
    public static Object declaredDefault(VariableDeclarationModelBase declaration) {
        Constant initial = declaration.getInitializationModel();
        return initial == null ? null : initial.getValue();
    }

    /** NBT for a stored form: the declaration's type is what a typed constant is saved under. */
    public static Tag save(Kind kind, Object stored, @Nullable VariableDeclarationModelBase declaration) {
        if (kind != DEFAULT) {
            return kind.save(stored);
        }
        if (declaration == null) {
            throw new IllegalStateException("a typed constant cannot be saved without its declaration");
        }
        TypeConstant constant = new TypeConstant();
        constant.init(declaration.getDataTypeHandle());
        constant.setValue(stored);
        return TypeConstant.serializeConstant(constant, ESRegistries.lookup());
    }

    /**
     * The Details row for a variable, or null for a type nothing can edit. The asset row needs the declaration's
     * handle to know which library; the default row needs its Java type to find LDLib2's accessor and skips types
     * LDLib2 has no editor for (an entity, a compound), which the fallback accessor would draw as an empty labelled
     * row.
     */
    @Nullable
    @SuppressWarnings("unchecked")
    public static Configurator row(
            Kind kind,
            String name,
            Supplier<Object> stored,
            Consumer<Object> set,
            Supplier<ESObject> root,
            @Nullable Object fallback,
            VariableDeclarationModelBase declaration) {
        if (kind == ASSET) {
            ESAssetKind<?> assetKind = EsAssetTypeHandles.kindOf(declaration.getDataTypeHandle());
            return InspectorFields.assetRef(
                    name,
                    assetKind,
                    () -> stored.get() instanceof String ref ? ref : fallback instanceof String d ? d : "",
                    ref -> set.accept(ref == null || ref.isEmpty() ? null : ref));
        }
        if (kind == TAG) {
            Supplier<String> text = () -> stored.get() instanceof String s ? s : fallback instanceof String d ? d : "";
            Consumer<String> take = value -> set.accept(value == null || value.isEmpty() ? null : value);
            var handle = declaration.getDataTypeHandle();
            if (EsTagTypeHandles.TAG_CONTAINER.equals(handle)) {
                return InspectorFields.tagContainer(name, text, take);
            }
            if (EsTagTypeHandles.TAG_QUERY.equals(handle)) {
                return InspectorFields.tagQuery(name, text, take);
            }
            return InspectorFields.gameplayTag(name, text, take);
        }
        if (kind != DEFAULT) {
            return kind.row(name, stored, set, root, fallback);
        }
        IConfiguratorAccessor<?> accessor = ConfiguratorAccessors.findByType(declaration.getDataType());
        if (accessor == IConfiguratorAccessor.DEFAULT) {
            return null;
        }
        // the declared type travels with the call: there is no Java field behind a graph variable, and an accessor
        // that needs the type to build its editor (an enum, whose constants can only be listed from the class)
        // otherwise returns a bare row, the variable's name with no control beside it
        Configurator row = ((IConfiguratorAccessor<Object>) accessor)
                .create(
                        name,
                        ReflectionUtils.getRawType(declaration.getDataType()),
                        () -> {
                            Object own = stored.get();
                            return own == null ? fallback : own;
                        },
                        set::accept,
                        true,
                        null,
                        null);
        if (row instanceof ValueConfigurator<?> value && fallback != null) {
            // the declaration's default, not the accessor's own zero: what the row shows when the value is cleared
            // and what a reset returns to
            setDefault(value, fallback);
        }
        return row;
    }

    @SuppressWarnings("unchecked")
    private static <T> void setDefault(ValueConfigurator<T> row, Object value) {
        row.setDefaultValue((T) value);
    }

    /**
     * A number in the declared numeric type, a vector at the declared precision. A row hands over whatever it parsed,
     * a Java caller whatever it had; LDLib2's constant would refuse to encode an {@code Integer} under a {@code float}
     * declaration and the override would save without its value.
     */
    static Object coerced(Type declared, Object value) {
        if (!(value instanceof Number number)) {
            Object converted = declared instanceof Class<?> type ? Vectors.convert(value, type) : null;
            return converted == null ? value : converted;
        }
        if (declared == float.class || declared == Float.class) {
            return number.floatValue();
        }
        if (declared == int.class || declared == Integer.class) {
            return number.intValue();
        }
        if (declared == double.class || declared == Double.class) {
            return number.doubleValue();
        }
        if (declared == long.class || declared == Long.class) {
            return number.longValue();
        }
        return value;
    }
}
