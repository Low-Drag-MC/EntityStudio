package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeTypes;
import com.lowdragmc.entitystudio.core.statetree.StateTreeProperty;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeStructs;
import com.lowdragmc.entitystudio.runtime.animation.EsVarTypes;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventGraph;
import com.lowdragmc.entitystudio.runtime.script.EsStateTreeNodeGraph;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The types a parameter can be. Where Unreal's type selector lists every Blueprint type ({@code ue-editor.md} §2.4), these
 * are the types the editor knows: what an Event Graph pin can carry ({@link EsEventGraph#pinTypes}, the table an ABP's
 * variables pick from), and what the properties of the State Tree nodes are — a Java node's fields, and what a node written
 * as a graph can take ({@link EsStateTreeNodeGraph#variableTypes}) — so a type a mod adds for its graphs or its nodes is
 * offered without telling us. Each with its name and icon; a number or a bool as its primitive class, the way node fields
 * are declared.
 *
 * <p>A pin type that only stands on another class — a Gameplay Tag pin carries a {@code String} — is that class here; the
 * tag a node holds is its own class, offered because a node has one.
 */
final class StateTreeTypeCatalog {

    /** One type offered. */
    record Choice(Class<?> type, Component name, IGuiTexture icon) {}

    private StateTreeTypeCatalog() {}

    /** Every type offered, by name. */
    static List<Choice> all() {
        Map<Class<?>, Choice> out = new LinkedHashMap<>();
        List<TypeHandle> handles = new ArrayList<>(EsEventGraph.pinTypes());
        // and what a node written as a graph can take: an object, a component, each kind of component
        handles.addAll(EsStateTreeNodeGraph.variableTypes());
        // a class's own handle before one minted over it, each in a fixed order: the table is a set
        handles.sort(Comparator.comparing(TypeHandle::isCustomTypeHandle).thenComparing(TypeHandle::getIdentification));
        for (TypeHandle handle : handles) {
            if (!handle.equals(TypeHandles.EXECUTION_FLOW) && handle.resolve() instanceof Class<?> raw) {
                offer(out, unbox(raw), handle);
            }
        }
        for (StateTreeNodeTypes.Type type : StateTreeNodeTypes.all()) {
            addFieldTypes(out, type.nodeClass());
            Class<?> data = instanceDataType(type);
            if (data != null) {
                addFieldTypes(out, data);
            }
        }
        List<Choice> sorted = new ArrayList<>(out.values());
        sorted.sort(Comparator.comparing(choice -> choice.name().getString().toLowerCase(Locale.ROOT)));
        return sorted;
    }

    @Nullable
    private static Class<?> instanceDataType(StateTreeNodeTypes.Type type) {
        try {
            StateTreeNodeBase node = type.create();
            return node.getInstanceDataType();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The types of the properties a node shows: its settings and what binds to or from it. */
    private static void addFieldTypes(Map<Class<?>, Choice> out, Class<?> holder) {
        for (Field field : StateTreeStructs.fields(holder)) {
            if (!field.isAnnotationPresent(Configurable.class) && !field.isAnnotationPresent(StateTreeProperty.class)) {
                continue;
            }
            StateTreePropertyType type = StateTreePropertyType.ofField(field);
            Class<?> value = type.isContainer() ? type.elementType() : type.type();
            if (value != null && !out.containsKey(unbox(value))) {
                offer(out, unbox(value), EsVarTypes.handleFor(unbox(value)));
            }
        }
    }

    /** {@code type} offered under its handle's name, unless it is one already or no type a parameter can be. */
    private static void offer(Map<Class<?>, Choice> out, Class<?> type, TypeHandle handle) {
        // a container is the Single / Array switch's to say, not a type; Object is no type at all (Unreal's wildcard)
        if (type == void.class
                || type == Void.class
                || type == Object.class
                || type.isArray()
                || Collection.class.isAssignableFrom(type)
                || Map.class.isAssignableFrom(type)
                || out.containsKey(type)) {
            return;
        }
        // a handle's name may be a lang key, as a kind of component's is: looked up, as LDLib2's own type lists do
        out.put(type, new Choice(type, Component.translatable(handle.getFriendlyName()), handle.getIcon()));
    }

    /** The choice for {@code type}, or null when it is not offered — a class only a file names. */
    @Nullable
    static Choice of(Class<?> type) {
        Class<?> wanted = unbox(type);
        for (Choice choice : all()) {
            if (choice.type() == wanted) {
                return choice;
            }
        }
        return null;
    }

    /** A type as the editor says it: its name, an array's as "Array of …" (Unreal's {@code ArrayPropertyText}). */
    static Component nameOf(StateTreePropertyType type) {
        Class<?> value = type.isContainer() && type.elementType() != null ? type.elementType() : type.type();
        Choice choice = of(value);
        Component name = choice != null ? choice.name() : Component.literal(value.getSimpleName());
        return type.isContainer() ? Component.translatable("es.state_tree.editor.type.array_of", name) : name;
    }

    /** A number or a bool as its primitive class — a character stays boxed, as the type list offers none. */
    static Class<?> unbox(Class<?> type) {
        return type == Character.class ? type : StateTreeStructs.unbox(type);
    }
}
