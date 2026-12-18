package com.lowdragmc.entitystudio.runtime.animation;

import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.runtime.movement.MovementView;
import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.syncdata.AccessorRegistries;
import java.lang.reflect.Type;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2d;
import org.joml.Vector2f;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.joml.Vector4d;
import org.joml.Vector4f;

/**
 * Which lane of a graph instance a variable of a given type lives in — the bridge between the Event
 * Graph's type system and the pose graph's storage (design doc 39 §5).
 *
 * <p>Derived, not registered. {@link VarType} used to be a registry, so "which types can an ABP
 * variable have" was answered by our list, and a blueprint could not declare a variable of a type
 * the Event Graph was happy to carry — a gap Unreal does not have, where an Anim Blueprint variable
 * is a blueprint variable. Now a {@link TypeHandle} is the type; this says which lane it lands in,
 * by arithmetic on the Java class rather than from a table anybody has to edit:
 *
 * <table border="1">
 *   <caption>The whole rule</caption>
 *   <tr><th>resolves to</th><th>lane</th></tr>
 *   <tr><td>{@code float double int long boolean}</td><td>float block, width 1</td></tr>
 *   <tr><td>{@code Vector2f Vector3f Vector4f}, and the {@code d} ones</td><td>float block, width 2 / 3 / 4</td></tr>
 *   <tr><td>anything else</td><td>reference lane, width 0</td></tr>
 * </table>
 *
 * <p>So a mod registering an {@code hsv3} handle bound to {@code Vector3f} gets three float slots
 * and a readable expression pin without telling us, and one registering {@code ItemStack} gets a
 * reference variable the Event Graph can set and a pose node can read. Neither registers anything
 * here.
 *
 * <p>{@code double}, {@code long} and a double vector narrow to float slots, deliberately. The float block is what
 * {@code ExprProgram} reads, and it is a float machine by design. The reference lane would keep
 * every digit and make the variable unusable in a transition rule or a blend weight — a worse
 * surprise than the narrowing, and one nothing could work around. The narrowing happens on the way
 * in, so the Event Graph reads back exactly what the pose graph sees: one store, one value.
 */
public final class EsVarTypes {

    /** Derived types, cached per handle. Reads happen per compile, not per frame, but cheaply. */
    private static final Map<TypeHandle, VarType> BY_HANDLE = new ConcurrentHashMap<>();
    /** The reverse, filled as types are derived, so a recorded id can find its handle again. */
    private static final Map<String, TypeHandle> BY_ID = new ConcurrentHashMap<>();
    /** Before {@link #MOVEMENT}: static initialisers run in source order and that one offers. */
    private static final Set<TypeHandle> OFFERED = Collections.synchronizedSet(new LinkedHashSet<>());

    static {
        // Before anything is derived, and load-bearing: KilaGraph registers its type overrides in its
        // own class initialiser, and handleFor consults them — until that class has loaded a
        // Vector3f resolves to a bare handle instead of to VEC3.
        EsTypeHandles.init();
    }

    /**
     * A movement component — what a graph means when it says "read the mover on my vehicle".
     *
     * <p>Typed as {@link MovementView} and not as a concrete component so that a graph declaring one
     * reads any mover: the character one, a flying one a mod wrote, the estimate made by observing
     * an entity that has none. The narrower questions (grounded, swimming) live on
     * {@code CharacterMovementView} and the nodes that ask them cast, as Unreal's
     * {@code INavMovementInterface} sits below {@code UMovementComponent}.
     *
     * <p>Derived like everything else; a constant only because the movement nodes name it often
     * enough to be worth one.
     */
    public static final VarType MOVEMENT = of(offer(handleFor(MovementView.class)));

    private EsVarTypes() {}

    /** Class-load trigger, so the offered handles exist before a document names one. */
    public static void init() {}

    /**
     * Types offered in the Event Graph's palette beyond the ones the blueprint toolkit already
     * carries — the one extension point left.
     *
     * <p>This does not decide which types a variable may have: {@link #of} answers that by
     * arithmetic, so an add-on's type works whether or not anybody offered it. Offering puts the
     * type in the picker, and makes a pin carrying it a type the graph admits to supporting.
     *
     * @return the handle, so a caller can offer and keep it in one expression
     */
    public static TypeHandle offer(TypeHandle handle) {
        OFFERED.add(handle);
        return handle;
    }

    /** In offer order. */
    public static List<TypeHandle> offered() {
        synchronized (OFFERED) {
            return List.copyOf(OFFERED);
        }
    }

    /** The lane and width a variable of this type occupies. Never null. */
    public static VarType of(TypeHandle handle) {
        return BY_HANDLE.computeIfAbsent(handle, EsVarTypes::derive);
    }

    /**
     * The handle for a Java type — KilaGraph-canonical.
     *
     * <p>Not {@code TypeHandleHelpers.fromType}, which mints a handle from the class name and knows
     * nothing of KilaGraph's override map: it answers a {@code Vector4f} with a bare handle that has
     * no colour and no default-value supplier, while the canonical {@code KGTypeHandles.VEC4} has
     * both. The two are different handles for the same class, they do not wire together, and the
     * bare one takes the screen down the first time anything builds a constant editor for it (the
     * accessor reads {@code .x} off a null default).
     *
     * <p>{@code handleFor} falls through to {@code fromType} for a class nothing overrode, so this
     * is the right call for every type, not only the overridden ones.
     */
    public static TypeHandle handleFor(Type javaType) {
        return KGTypeHandles.handleFor(javaType);
    }

    /**
     * Whether a variable of this type can be replicated at all — design doc 39 §7.
     *
     * <p>Replication is per variable, ticked by an author, and this decides whether the tick is
     * offered — offered, not silently ignored: a checkbox that does nothing reads like a feature, and
     * the failure it hides ("I ticked replicate and the other player still sees the wrong pose") has
     * no symptom until somebody joins a server.
     *
     * <p>Two ways to qualify:
     * <ul>
     *   <li>Numbers ({@code width() > 0}) always qualify. They travel as {@code AnimContext}'s own
     *       tags and never touch a codec.</li>
     *   <li>Everything else has to be something LDLib2 can encode, the same question
     *       {@code TypeConstant} asks before it writes one ({@code AccessorRegistries}).</li>
     * </ul>
     *
     * <p>So an asset reference qualifies — its value is a library path, a {@code String} — while a
     * variable holding a live mover does not: an object of this process has no form the other side
     * could read.
     *
     * <p>Ask this in a launched game. {@code AccessorRegistries.init()} scans {@code ModList} and
     * cannot run outside one ({@code ESAccessors}), so in a bare JVM the second arm answers "no" for
     * every type — including ones that would qualify in the editor.
     */
    public static boolean canReplicate(TypeHandle handle) {
        if (of(handle).width() > 0) {
            return true;
        }
        Type resolved = handle.resolve();
        return resolved != null && AccessorRegistries.findByTypeOrNull(resolved) != null;
    }

    /**
     * The handle a {@link VarType} came from, or null when nothing has derived one yet.
     *
     * <p>Null is a real answer rather than a defect: a document may name a type whose mod is not
     * installed, and the IR still carries its id and width so the parameter block keeps its layout.
     */
    @Nullable
    public static TypeHandle handleOf(VarType type) {
        TypeHandle known = BY_ID.get(type.id());
        if (known != null) {
            return known;
        }
        return switch (type.id()) {
            case "float" -> TypeHandles.FLOAT;
            case "int" -> TypeHandles.INT;
            case "bool" -> TypeHandles.BOOL;
            case "vector3" -> EsTypeHandles.VECTOR;
            default -> null;
        };
    }

    /**
     * The type a document recorded, rebuilt from its id and the width it wrote down.
     *
     * <p>A type whose mod is gone needs no placeholder registered for it (a registered placeholder
     * would refuse a later load of the real mod): the width is in the file, so the parameter block
     * lays out identically either way, and the variable reads its default until the mod comes back.
     */
    public static VarType recorded(String id, int width) {
        // The four built-ins first and by id, not through a handle. Their ids are ours ("bool",
        // "vector3"), not a Java type name, so asking TypeHandle to resolve one would either miss
        // or — worse — resolve to something with the same spelling.
        VarType builtIn =
                switch (id) {
                    case "float" -> VarType.FLOAT;
                    case "int" -> VarType.INT;
                    case "bool" -> VarType.BOOL;
                    case "vector3" -> VarType.VECTOR;
                    default -> null;
                };
        if (builtIn != null && builtIn.width() == width) {
            return builtIn;
        }
        TypeHandle known = BY_ID.get(id);
        if (known == null) {
            TypeHandle candidate = TypeHandle.create(id);
            known = candidate.isValid() && resolves(candidate) ? candidate : null;
        }
        if (known != null && of(known).width() == width) {
            return of(known);
        }
        // Nothing this side can resolve, or something that resolved to a different width than the
        // document recorded — either way the width is the file's to state, because it is what the
        // parameter block was laid out with.
        return width == 0
                ? VarType.reference(id, id, Object.class, PLACEHOLDER_COLOR)
                : numeric(id, id, width, PLACEHOLDER_COLOR);
    }

    private static final int PLACEHOLDER_COLOR = 0xFF9E9E9E;

    /**
     * Whether a handle names a type this side actually has.
     *
     * <p>Not {@code resolve() != null}: {@code TypeHandle} answers every name — an id it has never
     * heard of resolves to {@code TypeHandles$Unknown}, a real {@code Class}. {@link #derive} would
     * then mint a reference type for it and remember the handle, and {@link #handleOf} would hand
     * that junk handle back for the id — which is how {@code "BOOL"} in a pre-id document became a
     * reference variable of type Unknown instead of a bool.
     */
    private static boolean resolves(TypeHandle handle) {
        Type resolved = handle.resolve();
        return resolved != null
                && !resolved.equals(TypeHandles.UNKNOWN.resolve())
                && !resolved.equals(TypeHandles.MISSING.resolve());
    }

    private static VarType derive(TypeHandle handle) {
        BY_ID.putIfAbsent(handle.getIdentification(), handle);
        Type resolved = handle.resolve();
        if (!(resolved instanceof Class<?> clazz)) {
            // A generic or unresolvable handle is still a perfectly good reference: the Event Graph
            // carries it, and the pose graph only ever passes it along to whoever asked for it.
            return VarType.reference(
                    handle.getIdentification(), handle.getFriendlyName(), Object.class, handle.getTypeColor());
        }
        if (clazz == float.class || clazz == Float.class || clazz == double.class || clazz == Double.class) {
            return VarType.FLOAT;
        }
        if (clazz == int.class
                || clazz == Integer.class
                || clazz == long.class
                || clazz == Long.class
                || clazz == short.class
                || clazz == Short.class
                || clazz == byte.class
                || clazz == Byte.class) {
            return VarType.INT;
        }
        if (clazz == boolean.class || clazz == Boolean.class) {
            return VarType.BOOL;
        }
        if (clazz == Vector3f.class) {
            return VarType.VECTOR;
        }
        if (clazz == Vector2f.class) {
            return numeric(handle.getIdentification(), handle.getFriendlyName(), 2, handle.getTypeColor());
        }
        if (clazz == Vector4f.class) {
            return numeric(handle.getIdentification(), handle.getFriendlyName(), 4, handle.getTypeColor());
        }
        int doubleWidth = clazz == Vector2d.class ? 2 : clazz == Vector3d.class ? 3 : clazz == Vector4d.class ? 4 : 0;
        if (doubleWidth > 0) {
            return numeric(handle.getIdentification(), handle.getFriendlyName(), doubleWidth, handle.getTypeColor());
        }
        return VarType.reference(handle.getIdentification(), handle.getFriendlyName(), clazz, handle.getTypeColor());
    }

    /**
     * A width-N numeric type with component labels — spelled out rather than {@code (char) ('X' + c)},
     * which hands a four-wide type the labels {@code X Y Z [}: W comes before X in the alphabet.
     */
    private static VarType numeric(String id, String displayName, int width, int color) {
        String[] names = new String[width];
        float[] defaults = new float[width];
        for (int c = 0; c < width; c++) {
            names[c] = width == 1 ? "" : c < COMPONENT_LABELS.length ? COMPONENT_LABELS[c] : String.valueOf(c);
        }
        return new VarType(id, displayName, VarType.Widget.CONTINUOUS, names, defaults, color);
    }

    private static final String[] COMPONENT_LABELS = {"X", "Y", "Z", "W"};
}
