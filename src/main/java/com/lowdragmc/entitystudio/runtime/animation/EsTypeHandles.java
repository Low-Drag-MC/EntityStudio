package com.lowdragmc.entitystudio.runtime.animation;

import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * One editor pin type per {@link VarType} — the lane a variable occupies, drawn as a pin.
 *
 * <p>⚠️ "Per <i>registered</i> type" until design doc 39 §4.1: {@code VarType} was a registry and
 * this made its entries mean something in a graph. The direction is the other way now —
 * {@code EsVarTypes} derives the lane from a {@code TypeHandle} — so what this does is complete the
 * loop for the places that still hold a {@code VarType} and need the pin it came from.
 *
 * <p><b>Why {@code runtime} and not {@code gui}.</b> These used to live beside the pose-graph
 * editor, which was fine while the only thing that drew a vector pin was the editor. The Event
 * Graph is a KilaGraph blueprint now and resolves pin types headlessly, and {@code runtime/**} may
 * not reach into {@code gui/**} ({@code ArchitectureGuardTest.runtimeDoesNotDependOnClientOrEditor}).
 * The editor's {@code AnimTypeHandles.VECTOR} forwards here, so the 23 files that name it did not
 * have to move.
 *
 * <p><b>Everything about a handle is registered in the same call that mints it.</b> LDLib2 caches
 * colour, default value and configurator lazily <i>per handle instance</i>, so a property attached
 * after something has already asked for it is silently ignored. The same trap produced the crash
 * where a vector pin dereferenced a default the type never declared.
 */
public final class EsTypeHandles {

    /**
     * Three floats. Its own handle so a vector cannot be wired into a scalar pin by accident.
     *
     * <p><b>KilaGraph's, not ours.</b> Vector arithmetic is not animation-specific — "add two
     * vectors" belongs beside "add two floats" — so the types and the nodes live in the blueprint
     * toolkit and EntityStudio consumes them. Defining a second handle for the same three floats
     * would produce two pin types that look identical and refuse to connect.
     */
    public static final TypeHandle VECTOR = com.lowdragmc.kilagraph.graph.type.KGTypeHandles.VEC3;

    /**
     * The Java binding of a width nothing else claims.
     *
     * <p>Bound to a class with no configurator accessor on purpose: LDLib2 falls back to an empty
     * {@code Configurator} for an unknown type, so such a pin simply has no inline value editor
     * rather than crashing. Wires still work — you just cannot type a literal into it until
     * somebody registers an accessor for the shape.
     */
    public static final class WideValue {
        private WideValue() {}
    }

    private static final Map<String, TypeHandle> BY_ID = new ConcurrentHashMap<>();
    /** Reverse lookup, so wire compatibility can be decided from the type rather than the class. */
    private static final Map<TypeHandle, VarType> BY_HANDLE = new ConcurrentHashMap<>();

    private EsTypeHandles() {}

    /** Class-load trigger; also forces KilaGraph's type registrations. */
    public static void init() {
        com.lowdragmc.kilagraph.graph.type.KGTypeHandles.init();
    }

    /**
     * The pin type for a variable of this type.
     *
     * <p>Scalars reuse LDLib2's built-ins so a Float variable's getter is wire-compatible with every
     * existing numeric pin. Widths 2 to 4 reuse KilaGraph's, so a mod's {@code hsv3} and a Vector3
     * are the same pin type and wire together without anyone arranging it. Only a width nothing
     * else claims gets a handle of its own.
     */
    public static TypeHandle forVarType(VarType type) {
        // A reference's pin is minted from its own value class, NOT from a width. That is what makes
        // a Get of a Movement variable wire straight into the `target` pin of a movement read node:
        // both ends ask TypeHandleHelpers for the same class and get the same handle. Giving it a
        // width-derived handle instead would produce a pin that looks right and connects to nothing.
        if (type.isReference()) {
            // ⚠️⚠️⚠️ <b>The handle the variable was DECLARED with, when there is one.</b> An asset
            // kind's value class is a plain String — a clip reference is a resource path — so
            // minting the pin from the value class gave a Get(Clip) a STRING pin with a text box:
            // it connected to any label in the graph, refused the Sequence Player's clip port, and
            // asked an author to type a resource path by hand. The declared handle is the asset
            // kind's own, which is the one the pinned Sequence port carries.
            TypeHandle declared = EsVarTypes.handleOf(type);
            if (declared != null) {
                remember(declared, type);
                return declared;
            }
            // KilaGraph-canonical: a class it overrode has to answer with the handle everything
            // else uses, or a Get of a variable of that class mints a pin nothing connects to.
            TypeHandle handle = EsVarTypes.handleFor(type.valueClass());
            remember(handle, type);
            return handle;
        }
        if (type.width() == 1) {
            return type.widget() == VarType.Widget.BOOLEAN ? TypeHandles.BOOL : TypeHandles.FLOAT;
        }
        // widths KilaGraph already has a type for reuse it, so a mod's hsv3 and a Vector3 are the
        // same pin type and wire together without anyone arranging it
        TypeHandle shared =
                switch (type.width()) {
                    case 2 -> com.lowdragmc.kilagraph.graph.type.KGTypeHandles.VEC2;
                    case 3 -> com.lowdragmc.kilagraph.graph.type.KGTypeHandles.VEC3;
                    case 4 -> com.lowdragmc.kilagraph.graph.type.KGTypeHandles.VEC4;
                    default -> null;
                };
        if (shared != null) {
            remember(shared, type);
            return shared;
        }
        return BY_ID.computeIfAbsent(type.id(), id -> {
            TypeHandle handle =
                    TypeHandleHelpers.customType(javaBinding(type.width()), "ES_VAR_" + id, type.displayName());
            TypeHandleHelpers.setCustomColor(handle, type.color());
            TypeHandleHelpers.setCustomDefaultValue(handle, defaultFor(type.width()));
            remember(handle, type);
            return handle;
        });
    }

    /**
     * @return the type behind a pin, or {@code null} if the pin is not a variable type at all
     * (a pose, a transition, an execution wire)
     */
    @Nullable
    public static VarType varTypeOf(TypeHandle handle) {
        return BY_HANDLE.get(handle);
    }

    /**
     * Whether a value of one pin fits the other.
     *
     * <p><b>Width, not identity.</b> This is exactly the rule the compiler enforces, so the editor
     * refuses precisely the wires that would fail to compile and permits precisely the ones that
     * would not — a mod's {@code hsv3} into a Vector3 pin is three floats into three floats, and
     * inventing a stricter rule here would only make the editor lie about what the machine does.
     */
    public static boolean widthsCompatible(TypeHandle destination, TypeHandle source) {
        VarType dst = varTypeOf(destination);
        VarType src = varTypeOf(source);
        if (dst == null || src == null) {
            return false;
        }
        // References are NOT compared by width — they are all width zero, so the numeric rule would
        // declare every reference type compatible with every other and happily wire a mover into a
        // pin expecting something else entirely. Assignability is the honest question for an object,
        // and it is the same question the cast at the reading end will ask.
        if (dst.isReference() || src.isReference()) {
            return dst.isReference() && src.isReference() && dst.valueClass().isAssignableFrom(src.valueClass());
        }
        return dst.width() == src.width();
    }

    private static void remember(TypeHandle handle, VarType type) {
        BY_HANDLE.putIfAbsent(handle, type);
    }

    /**
     * A shape LDLib2 already has a configurator accessor for, where one exists — that is what
     * gives the pin an inline editor and a serialisable constant.
     */
    private static java.lang.reflect.Type javaBinding(int width) {
        return switch (width) {
            case 2 -> Vector2f.class;
            case 3 -> Vector3f.class;
            case 4 -> Vector4f.class;
            default -> WideValue.class;
        };
    }

    /**
     * Never null for a bound shape: LDLib2 seeds a port's constant from the type's default and then
     * hands it straight to the accessor, which reads fields off it.
     */
    private static java.util.function.Supplier<Object> defaultFor(int width) {
        return switch (width) {
            case 2 -> Vector2f::new;
            case 3 -> Vector3f::new;
            case 4 -> Vector4f::new;
            default -> () -> null;
        };
    }
}
