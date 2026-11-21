package com.lowdragmc.entitystudio.gui.editor.controlrig.graph;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlSettings;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigPose;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.gui.editor.controlrig.RigValueRows;
import com.lowdragmc.entitystudio.runtime.animation.EsTypeHandles;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.ITypeConfigurable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.syncdata.AccessorRegistries;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The type of a rig graph's pin, as the graph editor knows types: one handle for each {@link RigType}, made the
 * first time a pin of that type is drawn. Two pins connect when they are of one rig type and not otherwise
 * ({@link RigGraphModel#canAssignTo}); the handle decides the pin's colour and how a value is typed on it.
 *
 * <p>Numbers, flags, text and three-number vectors are the editor's own handles for them, so they look and are
 * typed as they are in every other graph. Everything else gets a handle of its own, named for the rig type: a
 * rotation, a transform and an element's key are not told apart by their Java class alone (every array is one
 * class), and a handle is what the editor tells pins apart by.
 *
 * <p>A value typed on a pin is kept in the graph's file as the rig type's own text ({@link #codec}), which is also
 * what the graph the game runs holds: nothing is converted on the way.
 */
public final class RigTypeHandles {

    private RigTypeHandles() {}

    private static final Map<RigType<?>, TypeHandle> BY_TYPE = new ConcurrentHashMap<>();
    private static final Map<TypeHandle, RigType<?>> BY_HANDLE = new ConcurrentHashMap<>();
    private static final Map<RigType<?>, Codec<Object>> CODECS = new ConcurrentHashMap<>();
    private static final Map<RigType<?>, ITypeConfigurable> EDITORS = new ConcurrentHashMap<>();

    static {
        bind(RigType.FLOAT, TypeHandles.FLOAT);
        bind(RigType.INT, TypeHandles.INT);
        bind(RigType.BOOL, TypeHandles.BOOL);
        bind(RigType.STRING, TypeHandles.STRING);
        bind(RigType.VECTOR3, EsTypeHandles.VECTOR);
    }

    private static void bind(RigType<?> type, TypeHandle handle) {
        BY_TYPE.put(type, handle);
        BY_HANDLE.put(handle, type);
    }

    /** The handle of a rig type. */
    public static TypeHandle of(RigType<?> type) {
        TypeHandle known = BY_TYPE.get(type);
        if (known != null) {
            return known;
        }
        synchronized (BY_TYPE) {
            known = BY_TYPE.get(type);
            if (known == null) {
                known = make(type);
                bind(type, known);
            }
            return known;
        }
    }

    /** The rig type a handle is the handle of, or null for a handle that is not a rig pin's. */
    @Nullable
    public static RigType<?> typeOf(TypeHandle handle) {
        return BY_HANDLE.get(handle);
    }

    private static TypeHandle make(RigType<?> type) {
        TypeHandle handle = TypeHandleHelpers.customType(type.valueClass(), "ES_RIG_" + type.id(), friendly(type));
        Integer color = color(type);
        if (color != null) {
            TypeHandleHelpers.setCustomColor(handle, color);
        }
        if (type.isEnum()) {
            // without one an enum pin shows its first value and holds none
            Object first = type.constants()[0];
            TypeHandleHelpers.setCustomDefaultValue(handle, () -> first);
        } else if (type.hasText() || type.isArray()) {
            TypeHandleHelpers.setCustomDefaultValue(handle, type::defaultValue);
        }
        ITypeConfigurable editor = editor(type);
        if (editor != null) {
            TypeHandleHelpers.setCustomConfigurable(handle, editor);
        }
        return handle;
    }

    /**
     * What a type is called where types are listed, as something to be translated: the lang key written for it
     * ({@code es.rig.type.<id>}, an enum's under {@code es.rig.type.enum.<SimpleName>}), or for a type nobody has
     * written one for, its id in words, which translates to itself.
     *
     * @param typeId a type's id; empty is "no type", which a switch calls a whole number
     */
    public static String labelKey(String typeId) {
        if (typeId.isEmpty()) {
            return "es.rig.type.whole_number";
        }
        RigType<?> type = RigType.byId(typeId);
        if (type == null) {
            return typeId;
        }
        String key =
                type.isEnum() ? "es.rig.type.enum." + type.valueClass().getSimpleName() : "es.rig.type." + type.id();
        if (Language.getInstance().has(key)) {
            return key;
        }
        return type.isEnum() ? RigGraphNode.words(type.valueClass().getSimpleName()) : friendly(type);
    }

    /** {@link #labelKey} as text, and an array as an array of what its elements are called. */
    public static Component label(RigType<?> type) {
        if (type.isArray()) {
            return Component.translatable("es.rig.type.array_of", label(type.elementType()));
        }
        return Component.translatable(labelKey(type.id()));
    }

    private static String friendly(RigType<?> type) {
        if (type.isArray()) {
            return friendly(type.elementType()) + " Array";
        }
        String id = type.isEnum() ? type.valueClass().getSimpleName() : type.id();
        StringBuilder name = new StringBuilder();
        for (String word : id.split("_")) {
            if (!word.isEmpty()) {
                name.append(name.length() == 0 ? "" : " ")
                        .append(Character.toUpperCase(word.charAt(0)))
                        .append(word.substring(1));
            }
        }
        return name.toString();
    }

    /** A pin's colour by what it carries; an array's is its elements'. Null to leave it to the editor. */
    @Nullable
    private static Integer color(RigType<?> type) {
        if (type.isArray()) {
            return color(type.elementType());
        }
        if (type == RigType.TRANSFORM) {
            return 0xFFE8862E;
        }
        if (type == RigType.QUAT) {
            return 0xFF8FA8FF;
        }
        if (type == RigType.VECTOR2) {
            return 0xFFD9C66A;
        }
        if (type == RigType.MATRIX) {
            return 0xFFB07A4A;
        }
        if (type == RigType.COLOR) {
            return 0xFF4A7BD9;
        }
        if (type == RigType.BOX || type == RigType.RAY) {
            return 0xFF5FB8A8;
        }
        if (type == RigElementKey.TYPE) {
            return 0xFF2D6FA3;
        }
        if (type == RigPose.TYPE || type == RigControlSettings.TYPE) {
            return 0xFF7A6FB5;
        }
        if (type.isEnum()) {
            return 0xFF2E8B6A;
        }
        return null;
    }

    /**
     * How a value of a type is typed on a pin when the editor has no row of its own for the type's class: as the
     * type's text. Null for a type with a row of its own (a number, a flag, a vector, an enum) and for one with no
     * text, which is wired and never typed.
     */
    @Nullable
    private static ITypeConfigurable editor(RigType<?> type) {
        ITypeConfigurable registered = EDITORS.get(type);
        if (registered != null) {
            return registered;
        }
        if (type.isEnum() || type == RigType.VECTOR2 || type == RigType.QUAT) {
            return null;
        }
        if (!type.hasText()) {
            return ITypeConfigurable.NOP;
        }
        if (type == RigType.TRANSFORM || type == RigType.COLOR) {
            // the rows these have wherever else they are typed: where, turned how and how big; a colour to pick
            return (value, handle) -> IConfigurable.create(group -> {
                Configurator row = RigValueRows.row(
                        type == RigType.TRANSFORM ? "es.rig.type.transform" : "",
                        type,
                        value::getValue,
                        value::setValue);
                if (row != null) {
                    group.addConfigurator(row);
                }
            });
        }
        return (value, handle) -> IConfigurable.create(group -> group.addConfigurator(new StringConfigurator(
                "",
                () -> value.getValue() == null ? "" : type.format(value.getValue()),
                text -> {
                    try {
                        value.setValue(type.parse(text));
                    } catch (IllegalArgumentException e) {
                        // half typed: the pin keeps what it had until the text is a value again
                    }
                },
                type.format(type.defaultValue()),
                value.forceUpdate())));
    }

    /**
     * Gives a rig type a row of its own for typing its values on a pin, in place of its text. To be said before a
     * pin of the type is first drawn.
     */
    public static void editor(RigType<?> type, ITypeConfigurable editor) {
        EDITORS.put(type, editor);
        TypeHandle handle = BY_TYPE.get(type);
        if (handle != null
                && handle.getIdentification() != null
                && handle.getIdentification().startsWith("ES_RIG_")) {
            TypeHandleHelpers.setCustomConfigurable(handle, editor);
        }
    }

    /** Whether a value of the type can be typed on a pin: whether the type has a text. */
    public static boolean typed(RigType<?> type) {
        return type.hasText();
    }

    /**
     * How a value typed on a pin of a type is saved when the editor has no way of its own for the type's class: as
     * the type's text. Null for a class the editor saves by itself (a number, a flag, text, a vector, an enum),
     * and for a type with no text, whose pins hold nothing to save.
     *
     * <p>Not for every type: a graph is read in two passes, the first before a node has said how its pins are
     * saved, and a value saved our way for a class the editor has its own way for is an error in the log from that
     * first pass every time the graph is opened.
     */
    @Nullable
    public static Codec<Object> codec(RigType<?> type) {
        if (!type.hasText() || AccessorRegistries.findByTypeOrNull(type.valueClass()) != null) {
            return null;
        }
        return CODECS.computeIfAbsent(
                type,
                t -> Codec.STRING.comapFlatMap(
                        text -> {
                            try {
                                return DataResult.success((Object) t.parse(text));
                            } catch (IllegalArgumentException e) {
                                return DataResult.error(e::getMessage);
                            }
                        },
                        t::format));
    }

    /** A value as a pin of the type holds it: the type's own, or a number boxed. Null for none. */
    @Nullable
    public static Object parse(RigType<?> type, @Nullable String text) {
        if (text == null || !type.hasText()) {
            return null;
        }
        try {
            return type.parse(text);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
