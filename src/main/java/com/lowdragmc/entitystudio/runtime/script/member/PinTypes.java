package com.lowdragmc.entitystudio.runtime.script.member;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.script.CollisionFilterPins;
import com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.EsMovementTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.EsScriptTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.EsTagTypeHandles;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ColorConfigurator;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.ITypeConfigurable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector2f;
import org.joml.Vector2fc;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.joml.Vector4f;
import org.joml.Vector4fc;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * <b>Which pin a Java type gets</b>, and the one table of conversions every script member goes through —
 * so a component's API is exposed by its own types, and a {@code GameplayTag} parameter is a tag pin the
 * same way on every member rather than a {@code String} each node parses.
 *
 * <p>Two ways in: by class ({@link #register}) for types that always mean the same thing, and by
 * <b>kind</b> ({@link #registerKind}) for a type that means different things in different places — an
 * {@code int} that is a colour, a {@code String} that is a montage. A member names a kind with
 * {@code @ScriptPin(kind = …)}; a field says it with {@code @ConfigColor} or {@code @ESAssetRef}, which
 * the build reads. Both registries are open: a mod adds its own types here and nowhere else.
 *
 * <p>A type nobody registered still gets a pin — {@code fromType}, the way KilaGraph gives any class a
 * handle — which wires to whatever member hands one out ({@code FxHandle}, a timer handle). The ones that
 * cannot work are refused with the reason, and the member is left out of the menu rather than drawn with
 * a pin nothing connects to ({@link #resolve}).
 */
public final class PinTypes {

    /** A kind a member can name — {@code "color"}, {@code "asset"} (with its argument after the colon). */
    @FunctionalInterface
    public interface Kind {
        /**
         * The pin for a member of Java type {@code type} named with this kind.
         *
         * @param argument what followed the colon; empty when nothing did
         * @throws IllegalArgumentException saying why, when the kind does not fit the type
         */
        PinType resolve(Class<?> type, String argument);
    }

    private static final Map<String, Kind> KINDS = new ConcurrentHashMap<>();
    private static final Map<Class<?>, PinType> EXACT = new ConcurrentHashMap<>();
    private static final Map<Class<?>, PinType> RESOLVED = new ConcurrentHashMap<>();
    private static final Map<List<Class<?>>, PinType> COLLECTIONS = new ConcurrentHashMap<>();
    private static final Map<Class<?>, Supplier<?>> MADE_ZEROS = new ConcurrentHashMap<>();
    /** One handle per component class — a {@code ColliderComponent} pin rather than a bare {@code ESComponent} one. */
    private static final Map<Class<?>, TypeHandle> COMPONENT_HANDLES = new ConcurrentHashMap<>();
    /**
     * One {@code AttributeRef} per id a pin has carried, so a Get Float Attribute pulled every frame off a constant
     * allocates nothing. Ids are what graphs name — a handful — and a runaway wire of made-up text is cut off.
     */
    private static final Map<String, com.lowdragmc.entitystudio.core.attributes.AttributeRef> ATTRIBUTE_REFS =
            new ConcurrentHashMap<>();

    private static com.lowdragmc.entitystudio.core.attributes.AttributeRef attributeRef(String id) {
        var known = ATTRIBUTE_REFS.get(id);
        if (known != null) {
            return known;
        }
        if (ATTRIBUTE_REFS.size() > 4096) {
            ATTRIBUTE_REFS.clear();
        }
        known = com.lowdragmc.entitystudio.core.attributes.AttributeRef.of(id);
        ATTRIBUTE_REFS.put(id, known);
        return known;
    }

    static {
        registerKind("color", PinTypes::color);
        registerKind("asset", PinTypes::asset);
        registerKind("component_type", (type, argument) -> named(type, EsScriptTypeHandles.COMPONENT_TYPE,
                "a kind of component"));
        registerKind("event", (type, argument) -> named(type, EsScriptTypeHandles.EVENT, "a declared event"));
        registerKind("fx", (type, argument) -> named(type, EsScriptTypeHandles.FX_ASSET, "an FX"));
        registerKind("collision_channel", (type, argument) -> named(type, CollisionFilterPins.CHANNEL,
                "a collision channel"));
        registerKind("collision_object_type", (type, argument) -> named(type, CollisionFilterPins.OBJECT_TYPE,
                "an object type"));
        registerKind("collision_object_types", (type, argument) -> named(type, CollisionFilterPins.OBJECT_TYPES,
                "object types"));
        registerKind("collision_profile", (type, argument) -> named(type, CollisionFilterPins.PROFILE,
                "a collision profile"));
        registerKind("movement_mode", (type, argument) -> named(type, EsMovementTypeHandles.MOVEMENT_MODE,
                "a movement mode"));

        // ⚠️ onto the wire as each one's own text — write(), which its parse reads back — and not toString(): a
        // container's is "[a, b]" for a log, and parsed it loses its first and last tag
        register(GameplayTag.class, new PinType(EsTagTypeHandles.TAG,
                value -> value instanceof GameplayTag tag ? tag : tagOf(value.toString()),
                value -> ((GameplayTag) value).name()));
        register(GameplayTagContainer.class, new PinType(EsTagTypeHandles.TAG_CONTAINER,
                value -> value instanceof GameplayTagContainer container ? container
                        : GameplayTagContainer.parse(value.toString()),
                value -> ((GameplayTagContainer) value).write()));
        register(GameplayTagQuery.class, new PinType(EsTagTypeHandles.TAG_QUERY,
                value -> value instanceof GameplayTagQuery query ? query : GameplayTagQuery.tryParse(value.toString()),
                value -> ((GameplayTagQuery) value).write()));
        // an attribute rides as its id, as a tag rides as its name: a String wires in, and the pin draws the picker
        register(com.lowdragmc.entitystudio.core.attributes.AttributeRef.class, new PinType(EsScriptTypeHandles.ATTRIBUTE,
                value -> value instanceof com.lowdragmc.entitystudio.core.attributes.AttributeRef ref ? ref
                        : attributeRef(value.toString()),
                value -> ((com.lowdragmc.entitystudio.core.attributes.AttributeRef) value).id()));
        registerZero(com.lowdragmc.entitystudio.core.attributes.AttributeRef.class,
                () -> com.lowdragmc.entitystudio.core.attributes.AttributeRef.EMPTY);
        registerZero(GameplayTag.class, () -> GameplayTag.NONE);
        registerZero(GameplayTagContainer.class, GameplayTagContainer::new);
        registerZero(GameplayTagQuery.class, () -> GameplayTagQuery.EMPTY);
        // requirements nobody wired ask nothing, as Unreal's default struct does
        registerZero(com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements.class,
                com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements::new);
        // a position kept in doubles — a teleport's target — rides the graph's vector, which is floats: as accurate as
        // anything a graph worked out, and copied both ways as every vector is
        register(Vector3d.class, new PinType(KGTypeHandles.handleFor(Vector3f.class),
                value -> value instanceof Vector3dc exact ? new Vector3d(exact)
                        : vectorOf(Vector3f.class, value) instanceof Vector3f v ? new Vector3d(v) : null,
                value -> ((Vector3dc) value).get(new Vector3f())));
        registerZero(Vector3d.class, Vector3d::new);
        register(ESObject.class, objectPin(ESObject.class));
        register(ESComponent.class, identity(EsScriptTypeHandles.COMPONENT, ESComponent.class));
        register(ESTarget.class, identity(EsScriptTypeHandles.TARGET, ESTarget.class));
        register(Object.class, new PinType(TypeHandles.UNKNOWN, value -> value, value -> value));
    }

    private PinTypes() {
    }

    /** A kind by name — {@code "color"}; {@code "asset"} is written {@code "asset:<kind id>"}. */
    public static void registerKind(String name, Kind kind) {
        KINDS.put(name, kind);
    }

    /** The pin a class always rides on. */
    public static void register(Class<?> type, PinType pin) {
        EXACT.put(type, pin);
        RESOLVED.clear();
        COLLECTIONS.clear();
    }

    /**
     * What a value of the type is when nobody gave one — a tag's {@code NONE}, a container with nothing in it:
     * Unreal's zeroed struct, where a type without one is null. Made each time it is needed, so a member that
     * changes what it was handed changes its own.
     */
    public static void registerZero(Class<?> type, Supplier<?> zero) {
        MADE_ZEROS.put(type, zero);
    }

    /**
     * The pin for a member's type and kind.
     *
     * @param kind empty for none, {@code "name"} or {@code "name:argument"}
     * @throws IllegalArgumentException saying why, when the type cannot be a pin
     */
    public static PinType resolve(Class<?> type, String kind) {
        if (kind != null && !kind.isEmpty()) {
            int colon = kind.indexOf(':');
            String name = colon < 0 ? kind : kind.substring(0, colon);
            Kind registered = KINDS.get(name);
            if (registered == null) {
                throw new IllegalArgumentException("no pin kind '" + name + "' is registered (known: "
                        + KINDS.keySet() + ")");
            }
            return registered.resolve(type, colon < 0 ? "" : kind.substring(colon + 1));
        }
        PinType cached = RESOLVED.get(type);
        if (cached == null) {
            cached = byClass(type);
            RESOLVED.put(type, cached);
        }
        return cached;
    }

    /** Whether values of the type ride a list pin — what a {@code Collection} is; any other {@code Iterable} has its own. */
    public static boolean isCollection(Class<?> type) {
        return Collection.class.isAssignableFrom(type) || type == Iterable.class;
    }

    /**
     * The pin for a collection of {@code element}s — a {@code List<GameplayTag>}: a list pin as any collection's, each
     * element converted the way a pin of its type converts one, both ways. A tag pin carries the tag's name, so a list
     * of tags goes onto a wire as a list of names, and a list of names wired in is taken as tags — as Unreal's array
     * pin is typed by its element ({@code FEdGraphPinType} {@code PinCategory} with {@code ContainerType} Array,
     * {@code EdGraphPin.h:82}, {@code :101}). An element that cannot be read as one is null, as a pin of its type would
     * give; the rest keep their places.
     *
     * @throws IllegalArgumentException saying why, when the element cannot be a pin
     */
    public static PinType collectionOf(Class<?> type, Class<?> element) {
        if (!isCollection(type)) {
            throw new IllegalArgumentException(type.getSimpleName() + " is not a collection");
        }
        List<Class<?>> key = List.of(type, element);
        PinType cached = COLLECTIONS.get(key);
        if (cached == null) {
            PinType each;
            try {
                each = resolve(element, "");
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("its elements: " + e.getMessage(), e);
            }
            cached = new PinType(KGTypeHandles.LIST, value -> collectionFor(type, element, each, value),
                    value -> value instanceof Iterable<?> items ? listOf(items, each) : value);
            COLLECTIONS.put(key, cached);
        }
        return cached;
    }

    /** The pin a component class's values ride on — the class's own, so a wire says which kind it carries. */
    public static TypeHandle componentHandle(Class<?> type) {
        if (type == ESComponent.class) {
            return EsScriptTypeHandles.COMPONENT;
        }
        return COMPONENT_HANDLES.computeIfAbsent(type, key -> {
            TypeHandle handle = TypeHandleHelpers.fromType(key);
            TypeHandleHelpers.setCustomColor(handle, EsScriptTypeHandles.COMPONENT_COLOR);
            return handle;
        });
    }

    private static PinType byClass(Class<?> type) {
        Class<?> boxed = box(type);
        PinType exact = EXACT.get(boxed);
        if (exact != null) {
            return exact;
        }
        if (type.isArray()) {
            throw new IllegalArgumentException("arrays are not pins — take or return a List");
        }
        if (type.getName().equals("net.minecraft.world.phys.Vec3")) {
            throw new IllegalArgumentException("Vec3 is not a pin: graphs carry Vector3f (KilaGraph refuses Vec3 on "
                    + "purpose, InfoContextNode) — take or return a Vector3f");
        }
        if (isCollection(type)) {
            return new PinType(KGTypeHandles.LIST, value -> collectionFor(type, value),
                    value -> value instanceof Iterable<?> items ? listOf(items) : value);
        }
        if (ESObject.class.isAssignableFrom(type)) {
            return objectPin(type);
        }
        // what the editor lets a wire bring (MemberTargets.acceptsTreeReference) is what is converted: an object, or
        // a component of any kind, means the first of this kind at or below it — a component class, or an interface
        // one registers a component rule for (an FX player)
        if (ESComponent.class.isAssignableFrom(type) || MemberTargets.ruleFor(type).takesTreeReferences()) {
            return new PinType(componentHandle(type), value -> componentOf(type, value), value -> value);
        }
        if (type.isEnum()) {
            return new PinType(KGTypeHandles.handleFor(type), value -> enumOf(type, value), value -> value);
        }
        Class<?> vector = concreteVector(type);
        if (vector != null) {
            // ⚠️ copied both ways, as Unreal passes a struct by value: a member handing out its live vector (a
            // transform's own position) must not put that very object on a wire, where the next node could change it.
            // Into a read-only view (Vector3fc) — Unreal's const FVector& — the vector on the wire goes as it is: the
            // member cannot change it through the view, and a per-frame read then allocates nothing
            boolean view = vector != type;
            return new PinType(KGTypeHandles.handleFor(vector),
                    value -> view && vector.isInstance(value) ? value : vectorOf(vector, value),
                    value -> vectorOf(vector, value));
        }
        TypeHandle handle = KGTypeHandles.handleFor(boxed);
        // a primitive with nothing to convert rides the graph's unboxed lanes both ways
        return new PinType(handle, value -> EvalContext.coerce(value, boxed), value -> value, type.isPrimitive());
    }

    // ---- the built-in kinds ----

    /**
     * A {@code String} that names one of a list — {@code "component_type"}: a component's type id, picked from the
     * Add Component menu's list; {@code "event"}: a declared event's id; {@code "movement_mode"}: a mode's id, picked
     * from the modes the movers have. The pin is the list's own; empty names none.
     */
    private static PinType named(Class<?> type, TypeHandle handle, String what) {
        if (type != String.class) {
            throw new IllegalArgumentException(what + " is named by a String, not a " + type.getSimpleName());
        }
        return new PinType(handle, Object::toString, value -> value);
    }

    /** An ARGB {@code int} — {@code @ConfigColor} — as a 0..1 colour, the way Unreal's {@code FLinearColor} pins are. */
    private static PinType color(Class<?> type, String argument) {
        if (type != int.class && type != Integer.class) {
            throw new IllegalArgumentException("a colour is an ARGB int, not a " + type.getSimpleName());
        }
        return new PinType(KGTypeHandles.VEC4, PinTypes::argb, value -> linear(((Number) value).intValue()))
                .withEditor(COLOR_PICKER);
    }

    /** A colour pin's constant picked with the colour picker, as Unreal's {@code FLinearColor} pin is — not four numbers. */
    private static final ITypeConfigurable COLOR_PICKER = (value, type) -> IConfigurable.create(group ->
            // unlabelled, as every inline editor here is: the pin draws its own name beside it
            group.addConfigurator(new ColorConfigurator("", () -> argbOrWhite(value.getValue()),
                    argb -> value.setValue(linear(argb)), argbOrWhite(value.getDefaultValue()), value.forceUpdate())));

    private static int argbOrWhite(@Nullable Object value) {
        return value == null ? 0xFFFFFFFF : (Integer) argb(value);
    }

    private static Vector4f linear(int argb) {
        return new Vector4f((argb >> 16 & 0xFF) / 255f, (argb >> 8 & 0xFF) / 255f, (argb & 0xFF) / 255f,
                (argb >>> 24) / 255f);
    }

    private static Object argb(Object value) {
        Vector4f color = vectorOf(Vector4f.class, value) instanceof Vector4f v ? v : new Vector4f(1f, 1f, 1f, 1f);
        return channel(color.w) << 24 | channel(color.x) << 16 | channel(color.y) << 8 | channel(color.z);
    }

    private static int channel(float value) {
        return Math.round(Math.max(0f, Math.min(1f, value)) * 255f);
    }

    /** A reference into an asset library — {@code @ESAssetRef}: the library's picker, a path on the wire. */
    private static PinType asset(Class<?> type, String kindId) {
        ESAssetKind<?> kind = ESAssetKinds.byId(kindId);
        if (kind == null) {
            throw new IllegalArgumentException("no asset kind '" + kindId + "' is registered");
        }
        if (type != String.class && type != AssetRef.class) {
            throw new IllegalArgumentException("an asset reference is a String or an AssetRef, not a "
                    + type.getSimpleName());
        }
        return new PinType(EsAssetTypeHandles.of(kind),
                value -> type == AssetRef.class ? (value instanceof AssetRef ref ? ref : AssetRef.of(value.toString()))
                        : value.toString(),
                Object::toString);
    }

    // ---- conversions ----

    private static PinType identity(TypeHandle handle, Class<?> type) {
        return new PinType(handle, value -> type.isInstance(value) ? value : null, value -> value);
    }

    /** An object parameter: a component of the tree wired in means the object it sits on, as an object target's does. */
    private static PinType objectPin(Class<?> type) {
        return new PinType(EsScriptTypeHandles.OBJECT, value -> {
            Object object = value instanceof ESTarget target ? target.targetObject() : value;
            return type.isInstance(object) ? object : null;
        }, value -> value);
    }

    private static GameplayTag tagOf(String name) {
        GameplayTag tag = GameplayTag.tryOf(name);
        return tag == null ? GameplayTag.NONE : tag;
    }

    /**
     * A component parameter takes the component itself, or — the same rule a target pin follows — the
     * first of the kind at or below an object wired in.
     */
    private static Object componentOf(Class<?> type, Object value) {
        if (type.isInstance(value)) {
            return value;
        }
        ESObject object = value instanceof ESTarget target ? target.targetObject() : null;
        return object == null ? null : object.getComponentInChildren(type);
    }

    private static Object enumOf(Class<?> type, Object value) {
        if (type.isInstance(value)) {
            return value;
        }
        for (Object constant : type.getEnumConstants()) {
            if (((Enum<?>) constant).name().equalsIgnoreCase(value.toString())) {
                return constant;
            }
        }
        return null;
    }

    /** A list on the wire: a copy, so a script holding it cannot reach into the member's own collection. */
    private static List<Object> listOf(Iterable<?> items) {
        List<Object> out = new ArrayList<>();
        items.forEach(out::add);
        return out;
    }

    /** Each element as a pin of its type puts it on a wire. */
    private static List<Object> listOf(Iterable<?> items, PinType each) {
        List<Object> out = new ArrayList<>();
        for (Object item : items) {
            out.add(each.pin(item));
        }
        return out;
    }

    private static Object collectionFor(Class<?> type, Object value) {
        if (!(value instanceof Iterable<?> items)) {
            return null;
        }
        if (type.isInstance(value)) {
            return value;
        }
        if (Set.class.isAssignableFrom(type)) {
            Set<Object> out = new LinkedHashSet<>();
            items.forEach(out::add);
            return out;
        }
        return listOf(items);
    }

    /** A collection of {@code element}s: as it came when it already is one, else each element read as its pin reads one. */
    private static Object collectionFor(Class<?> type, Class<?> element, PinType each, Object value) {
        if (!(value instanceof Iterable<?> items)) {
            return null;
        }
        if (type.isInstance(value) && holdsOnly(items, element)) {
            return value;
        }
        Collection<Object> out = Set.class.isAssignableFrom(type) ? new LinkedHashSet<>() : new ArrayList<>();
        for (Object item : items) {
            out.add(each.java(item));
        }
        return out;
    }

    private static boolean holdsOnly(Iterable<?> items, Class<?> element) {
        for (Object item : items) {
            if (item != null && !element.isInstance(item)) {
                return false;
            }
        }
        return true;
    }

    /**
     * The vector class a type's values are made as — itself, or for one of JOML's read-only views
     * ({@code Vector3fc}), the vector it views: a Java API that takes a {@code Vector3fc} takes any vector, and is
     * handed a fresh one. Null for anything that is not a vector.
     */
    @Nullable
    private static Class<?> concreteVector(Class<?> type) {
        if (type == Vector3f.class || type == Vector3fc.class) {
            return Vector3f.class;
        }
        if (type == Vector2f.class || type == Vector2fc.class) {
            return Vector2f.class;
        }
        if (type == Vector4f.class || type == Vector4fc.class) {
            return Vector4f.class;
        }
        return type == Quaternionf.class || type == Quaternionfc.class ? Quaternionf.class : null;
    }

    /** {@code "1, 2, 3"} or {@code "(1,2,3)"} as four channels, the missing ones as a narrower vector's; null for anything else. */
    @Nullable
    private static float[] components(String text) {
        String[] parts = text.replace("(", "").replace(")", "").split(",");
        if (parts.length < 2 || parts.length > 4) {
            return null;
        }
        float[] c = {0f, 0f, 0f, 1f};
        try {
            for (int i = 0; i < parts.length; i++) {
                c[i] = Float.parseFloat(parts[i].strip());
            }
        } catch (NumberFormatException e) {
            return null;
        }
        return c;
    }

    /**
     * Any vector as the width the member takes, <b>always a new one</b> — a wire between widths is allowed
     * ({@code KGGraphModel}), so the conversion has to be too: a narrower one is zero-filled, a wider one cut, alpha
     * and w default to 1. Text is read as its numbers, {@code "1, 1, 1"} — a {@code @ScriptPin(defaultValue)}.
     */
    private static Object vectorOf(Class<?> type, Object value) {
        // the same width: one copy, not a copy of a copy
        if (value.getClass() == type) {
            return switch (value) {
                case Vector3f v -> new Vector3f(v);
                case Vector2f v -> new Vector2f(v);
                case Vector4f v -> new Vector4f(v);
                case Quaternionf q -> new Quaternionf(q);
                default -> throw new IllegalStateException("not a vector: " + type);
            };
        }
        float[] c = switch (value) {
            case Vector2f v -> new float[]{v.x, v.y, 0f, 1f};
            case Vector3f v -> new float[]{v.x, v.y, v.z, 1f};
            case Vector4f v -> new float[]{v.x, v.y, v.z, v.w};
            case Quaternionf q -> new float[]{q.x, q.y, q.z, q.w};
            case String text -> components(text);
            default -> null;
        };
        if (c == null) {
            return null;
        }
        if (type == Vector2f.class) {
            return new Vector2f(c[0], c[1]);
        }
        if (type == Vector3f.class) {
            return new Vector3f(c[0], c[1], c[2]);
        }
        if (type == Vector4f.class) {
            return new Vector4f(c[0], c[1], c[2], c[3]);
        }
        return new Quaternionf(c[0], c[1], c[2], c[3]);
    }

    static Class<?> box(Class<?> type) {
        if (!type.isPrimitive()) {
            return type;
        }
        return (Class<?>) TypeHandleHelpers.convertType(type);
    }

    /**
     * A type's zero — what an argument nobody gave is, and what a call that was not made hands back: Unreal's zeroed
     * parameters and outputs. A primitive's zero, an empty string, an enum's first entry, an empty list or set, a
     * vector of zeros, what {@link #registerZero} says for its types; null for any other object. Made once per type —
     * but a vector or a list, which a member may change in place as its own, and a registered zero are made each time.
     */
    @Nullable
    static Object zero(Class<?> type) {
        if (!type.isPrimitive()) {
            Class<?> vector = concreteVector(type);
            if (vector != null) {
                // nothing changes a read-only view's zero, so one does for every call
                return vector == type ? zeroVector(vector) : VIEW_ZEROS.get(type);
            }
            if (type == Set.class) {
                return new LinkedHashSet<>();
            }
            if (type == List.class || type == Collection.class || type == Iterable.class) {
                return new ArrayList<>();
            }
            Supplier<?> made = MADE_ZEROS.get(type);
            return made != null ? made.get() : ZEROS.get(type);
        }
        if (type == boolean.class) {
            return Boolean.FALSE;
        }
        if (type == float.class) {
            return ZERO_FLOAT;
        }
        if (type == double.class) {
            return ZERO_DOUBLE;
        }
        if (type == long.class) {
            return ZERO_LONG;
        }
        if (type == int.class) {
            return ZERO_INT;
        }
        if (type == short.class) {
            return ZERO_SHORT;
        }
        return type == byte.class ? ZERO_BYTE : ZERO_CHAR;
    }

    private static final Object ZERO_FLOAT = 0f;
    private static final Object ZERO_DOUBLE = 0d;
    private static final Object ZERO_LONG = 0L;
    private static final Object ZERO_INT = 0;
    private static final Object ZERO_SHORT = (short) 0;
    private static final Object ZERO_BYTE = (byte) 0;
    private static final Object ZERO_CHAR = '\0';

    private static final ClassValue<Object> ZEROS = new ClassValue<>() {
        @Override
        @Nullable
        protected Object computeValue(Class<?> type) {
            if (type == String.class) {
                return "";
            }
            if (type.isEnum()) {
                Object[] constants = type.getEnumConstants();
                return constants.length == 0 ? null : constants[0];
            }
            return null;
        }
    };

    private static Object zeroVector(Class<?> type) {
        if (type == Vector2f.class) {
            return new Vector2f();
        }
        if (type == Vector3f.class) {
            return new Vector3f();
        }
        return type == Vector4f.class ? new Vector4f() : new Quaternionf();
    }

    private static final Map<Class<?>, Object> VIEW_ZEROS = Map.of(Vector2fc.class, new Vector2f(),
            Vector3fc.class, new Vector3f(), Vector4fc.class, new Vector4f(), Quaternionfc.class, new Quaternionf());
}
