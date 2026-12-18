package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.collision.ProfileName;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.util.Colors;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.script.CollisionFilterPins;
import com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.EsTagTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.EventParams;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptVariableKinds;
import com.lowdragmc.entitystudio.runtime.script.member.PinTypes;
import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import com.lowdragmc.kilagraph.graph.type.Vectors;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigColor;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.math.HDRColor;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * What whatever spawns a prefab may set on it — Unreal's {@code ExposeOnSpawn}, with a prefab as the class: a built-in
 * built in Java is a native class, a prefab asset a Blueprint.
 *
 * <p>The class's parameters are read off its root, as Unreal's {@code CreatePinsForClass} walks one class's
 * properties: every root component's {@link ExposeOnSpawn} fields, then every root script's exposed variables. Each
 * one's default is what the prefab holds — Unreal's CDO.
 *
 * <p>Every exposed variable, where Unreal wants a second tick on it ({@code Expose on Spawn} beside
 * {@code Instance Editable}): a variable a prefab lets its Details panel set is one a spawner may set too.
 *
 * <p>{@link #apply} writes them onto a fresh tree before it is put into play, Unreal's deferred spawn: the values are
 * there by the time the tree's {@code Begin Play} runs.
 *
 * <p>One name, one parameter: a second root component or script declaring a name already taken sets the same pin when
 * the types agree, and is left out, said once, when they do not — Unreal's class cannot declare a name twice.
 */
public final class SpawnParameters {

    /**
     * One settable property.
     *
     * @param classDefault what the class holds — the pin's default, and a value an unwired pin need not write
     * @param label        the key its pin is named by — the field's {@code @Configurable} name, or a script
     *                     variable's own name, which is not a key and shows as itself
     * @param tips         the keys its pin's tooltip is made of — the field's {@code @Configurable} tips, as its Details
     *                     row's; empty for none
     */
    public record Parameter(
            String name, TypeHandle type, @Nullable Object classDefault, String label, List<String> tips) {

        /** The pin declaration a node draws — see {@link EventParams}. */
        public EventParams.Param toParam() {
            return new EventParams.Param(name, type, classDefault);
        }
    }

    /** One {@link ExposeOnSpawn} field of a component class. */
    private record ExposedField(Field field, TypeHandle type, String label, List<String> tips) {}

    private static final Map<Class<?>, List<ExposedField>> FIELDS = new ConcurrentHashMap<>();
    /** A script asset's spawn variables, by the tag the library handed out — a save hands out a new one. */
    private static final Map<CompoundTag, List<Parameter>> SCRIPT_VARIABLES = new WeakHashMap<>();

    private SpawnParameters() {}

    /**
     * The class's template: a built-in built anew, else the library's shared copy — which nothing may change.
     * Null for a class this library does not have.
     */
    @Nullable
    public static ESObject classTemplate(@Nullable ResourceLocation prefabClass, ESAssets assets) {
        if (prefabClass == null) {
            return null;
        }
        ESObject builtIn = Prefabs.instantiate(prefabClass);
        return builtIn != null ? builtIn : assets.get(ESAssetKinds.PREFAB, prefabClass.toString());
    }

    /** The class's parameters in pin order; empty for a class this library does not have. */
    public static List<Parameter> of(@Nullable ResourceLocation prefabClass, ESAssets assets) {
        ESObject template = classTemplate(prefabClass, assets);
        return template == null ? List.of() : of(template, assets);
    }

    /** The parameters of a tree as a class — its root's. */
    public static List<Parameter> of(ESObject template, ESAssets assets) {
        Map<String, Parameter> byName = new LinkedHashMap<>();
        for (ESComponent component : template.components()) {
            if (component instanceof ScriptComponent) {
                continue; // after every component, as a Blueprint's variables come after its native class's
            }
            for (ExposedField exposed : fieldsOf(component.getClass())) {
                add(
                        byName,
                        new Parameter(
                                exposed.field().getName(),
                                exposed.type(),
                                read(exposed, component),
                                exposed.label(),
                                exposed.tips()),
                        component);
            }
        }
        for (ESComponent component : template.components()) {
            if (component instanceof ScriptComponent script) {
                for (Parameter variable : scriptVariables(script, assets)) {
                    Object instanceValue = instanceValue(script, variable);
                    add(
                            byName,
                            instanceValue == null
                                    ? variable
                                    : new Parameter(
                                            variable.name(),
                                            variable.type(),
                                            instanceValue,
                                            variable.label(),
                                            variable.tips()),
                            script);
                }
            }
        }
        return byName.isEmpty() ? List.of() : List.copyOf(byName.values());
    }

    private static void add(Map<String, Parameter> byName, Parameter parameter, ESComponent from) {
        Parameter taken = byName.get(parameter.name());
        if (taken == null) {
            byName.put(parameter.name(), parameter);
        } else if (!taken.type().equals(parameter.type())) {
            WarnOnce.warn(
                    "spawn-parameter-clash:" + from.type() + ":" + parameter.name(),
                    "'{}' on a {} is a {}, and another root component of the prefab already exposes '{}' as a {} "
                            + "— one name is one pin, so this one cannot be set on spawn",
                    parameter.name(),
                    from.type(),
                    parameter.type().getIdentification(),
                    parameter.name(),
                    taken.type().getIdentification());
        }
    }

    /**
     * Sets what a spawner was given on a tree not yet in play — by name, on every root component and script that
     * declares it. A name the class does not declare is said once and dropped.
     */
    public static void apply(PrefabInstance spawned, Map<String, ?> values) {
        if (values.isEmpty()) {
            return;
        }
        ESObject root = spawned.root();
        for (Map.Entry<String, ?> value : values.entrySet()) {
            boolean landed = false;
            for (ESComponent component : root.components()) {
                if (component instanceof ScriptComponent script) {
                    if (script.exposes(value.getKey())) {
                        script.setVariable(value.getKey(), value.getValue());
                        landed = true;
                    }
                    continue;
                }
                for (ExposedField exposed : fieldsOf(component.getClass())) {
                    if (exposed.field().getName().equals(value.getKey())) {
                        landed |= write(exposed.field(), component, value.getValue());
                    }
                }
            }
            if (!landed) {
                WarnOnce.warn(
                        "spawn-parameter-unknown:" + spawned.prefabRef() + ":" + value.getKey(),
                        "Spawning {} set '{}', which no component field or exposed script variable on its root "
                                + "takes (or not as that type) — the value was dropped",
                        spawned.prefabRef(),
                        value.getKey());
            }
        }
    }

    // ---- component fields ----

    private static List<ExposedField> fieldsOf(Class<?> type) {
        return FIELDS.computeIfAbsent(type, SpawnParameters::describe);
    }

    /** Up through the superclasses, so a field a base class exposes is a pin on every kind of it. */
    private static List<ExposedField> describe(Class<?> type) {
        List<List<ExposedField>> levels = new ArrayList<>();
        for (Class<?> level = type;
                level != null && ESComponent.class.isAssignableFrom(level);
                level = level.getSuperclass()) {
            List<ExposedField> own = new ArrayList<>();
            for (Field field : level.getDeclaredFields()) {
                if (!field.isAnnotationPresent(ExposeOnSpawn.class) || Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                TypeHandle handle = pinTypeOf(field);
                if (handle == null) {
                    WarnOnce.warn(
                            "spawn-field-type:" + type.getName() + ":" + field.getName(),
                            "{}.{} is exposed on spawn but is a {}, which no pin can carry",
                            type.getSimpleName(),
                            field.getName(),
                            field.getType().getSimpleName());
                    continue;
                }
                field.setAccessible(true);
                own.add(new ExposedField(field, handle, labelOf(field), tipsOf(field)));
            }
            levels.add(own);
        }
        // the base class's first, as Unreal's field iterator lists a class's properties after its super's
        List<ExposedField> all = new ArrayList<>();
        for (int i = levels.size() - 1; i >= 0; i--) {
            all.addAll(levels.get(i));
        }
        return Collections.unmodifiableList(all);
    }

    /** The pin's name key: the annotation's own, else the Details row's, else the field's name as it is. */
    private static String labelOf(Field field) {
        String own = field.getAnnotation(ExposeOnSpawn.class).name();
        if (!own.isEmpty()) {
            return own;
        }
        Configurable configurable = field.getAnnotation(Configurable.class);
        return configurable == null || configurable.name().isEmpty() ? field.getName() : configurable.name();
    }

    /** The pin's tooltip keys: the annotation's own, else the Details row's. */
    private static List<String> tipsOf(Field field) {
        String own = field.getAnnotation(ExposeOnSpawn.class).tips();
        if (!own.isEmpty()) {
            return List.of(own);
        }
        Configurable configurable = field.getAnnotation(Configurable.class);
        return configurable == null ? List.of() : List.of(configurable.tips());
    }

    /** The pin a field's type becomes; null for one no pin can carry. */
    @Nullable
    private static TypeHandle pinTypeOf(Field field) {
        Class<?> type = field.getType();
        if (isColor(field)) {
            return TypeHandles.HDR_COLOR; // a colour pin, whatever the field keeps it as (doc 49)
        }
        if (type == float.class || type == double.class) {
            return TypeHandles.FLOAT;
        }
        if (type == int.class || type == long.class) {
            return TypeHandles.INT;
        }
        if (type == boolean.class) {
            return TypeHandles.BOOL;
        }
        if (type == String.class) {
            return TypeHandles.STRING;
        }
        if (type == ProfileName.class) {
            return CollisionFilterPins.PROFILE; // a profile by its id, searched — Unreal's FCollisionProfileName pin
        }
        if (type == AssetRef.class) {
            ESAssetRef kind = field.getAnnotation(ESAssetRef.class);
            ESAssetKind<?> assetKind = kind == null ? null : ESAssetKinds.byId(kind.value());
            return assetKind == null ? TypeHandles.STRING : EsAssetTypeHandles.of(assetKind);
        }
        if (type == GameplayTagContainer.class) {
            return EsTagTypeHandles.TAG_CONTAINER;
        }
        if (type == GameplayTag.class) {
            return EsTagTypeHandles.TAG;
        }
        if (type.isPrimitive()) {
            return null;
        }
        return KGTypeHandles.handleFor(field.getGenericType());
    }

    /** A colour field: an {@code HDRColor}, or an ARGB {@code int} or a {@code Vector4f} marked {@code @ConfigColor}. */
    private static boolean isColor(Field field) {
        Class<?> type = field.getType();
        return type == HDRColor.class
                || (type == int.class || type == Vector4f.class) && field.isAnnotationPresent(ConfigColor.class);
    }

    /** A field's value as its pin holds it — a copy, for anything a pin's default must not share. */
    @Nullable
    private static Object read(ExposedField exposed, ESComponent component) {
        try {
            Object value = exposed.field().get(component);
            if (value != null && isColor(exposed.field())) {
                // an int colour field holds ARGB, which a number on a colour pin is not (that is a grey)
                return value instanceof Integer argb ? new HDRColor(Colors.rgba(argb), 1f) : PinTypes.colorOf(value);
            }
            return switch (value) {
                case null -> null;
                case Double number -> number.floatValue();
                case Long number -> number.intValue();
                case Vector3f vector -> new Vector3f(vector);
                case Vector3d vector -> new Vector3d(vector);
                case AssetRef ref -> ref.ref();
                case ProfileName profile -> profile.id();
                case GameplayTagContainer tags -> tags.write();
                case GameplayTag tag -> tag.name();
                default -> value;
            };
        } catch (IllegalAccessException refused) {
            return null;
        }
    }

    /** @return whether it landed — false for a value of a shape the field cannot hold */
    private static boolean write(Field field, ESComponent component, @Nullable Object value) {
        Class<?> type = field.getType();
        try {
            if (isColor(field) && value instanceof HDRColor color) {
                // into the field's own form: an int rounds, four floats keep the intensity folded in
                if (type == int.class) {
                    field.setInt(component, Colors.argb(color.toVector4f()));
                } else if (type == Vector4f.class) {
                    field.set(component, color.toVector4f());
                } else {
                    field.set(component, new HDRColor(color));
                }
                return true;
            }
            // a vector of the other precision: a place may arrive as doubles at a float field, or the other way
            Object converted = Vectors.convert(value, type);
            if (converted != null) {
                value = converted;
            }
            if (type == float.class && value instanceof Number number) {
                field.setFloat(component, number.floatValue());
            } else if (type == double.class && value instanceof Number number) {
                field.setDouble(component, number.doubleValue());
            } else if (type == int.class && value instanceof Number number) {
                field.setInt(component, number.intValue());
            } else if (type == long.class && value instanceof Number number) {
                field.setLong(component, number.longValue());
            } else if (type == boolean.class && value instanceof Boolean flag) {
                field.setBoolean(component, flag);
            } else if (type == Vector3f.class && value instanceof Vector3f vector) {
                // into its own vector: the pin's value is the graph's, and may change under it next run
                Vector3f own = (Vector3f) field.get(component);
                if (own == null) {
                    field.set(component, new Vector3f(vector));
                } else {
                    own.set(vector);
                }
            } else if (type == Vector3d.class && value instanceof Vector3dc vector) {
                Vector3d own = (Vector3d) field.get(component);
                if (own == null) {
                    field.set(component, new Vector3d(vector));
                } else {
                    own.set(vector);
                }
            } else if (type == AssetRef.class && (value == null || value instanceof String)) {
                field.set(component, AssetRef.of((String) value));
            } else if (type == ProfileName.class && value instanceof String id) {
                field.set(component, ProfileName.of(id));
            } else if (type == GameplayTagContainer.class && value instanceof String names) {
                GameplayTagContainer own = (GameplayTagContainer) field.get(component);
                if (own == null) {
                    field.set(component, GameplayTagContainer.parse(names));
                } else {
                    own.set(GameplayTagContainer.parse(names));
                }
            } else if (type == GameplayTag.class && (value == null || value instanceof String)) {
                GameplayTag tag = GameplayTag.tryOf((String) value);
                field.set(component, tag == null ? GameplayTag.NONE : tag);
            } else if (type == ResourceLocation.class && value instanceof String text) {
                field.set(component, text.isEmpty() ? null : ResourceLocation.tryParse(text));
            } else if (!type.isPrimitive() && (value == null || type.isInstance(value))) {
                field.set(component, value);
            } else {
                return false;
            }
            return true;
        } catch (IllegalAccessException refused) {
            return false;
        }
    }

    // ---- script variables ----

    /**
     * A template script's spawn variables — read from its asset, since a template is on no tree and so runs
     * nothing. The declaration's default; {@link #instanceValue} puts the prefab's own value over it.
     */
    private static List<Parameter> scriptVariables(ScriptComponent script, ESAssets assets) {
        CompoundTag tag = script.scriptRef().isEmpty() ? null : assets.get(ESAssetKinds.SCRIPT, script.scriptRef());
        if (tag == null) {
            return List.of();
        }
        synchronized (SCRIPT_VARIABLES) {
            List<Parameter> known = SCRIPT_VARIABLES.get(tag);
            if (known != null) {
                return known;
            }
        }
        EsScriptRunner runner = EsScriptRunner.of(tag);
        List<Parameter> found = new ArrayList<>();
        if (runner != null) {
            for (VariableDeclarationModelBase declaration :
                    runner.graph().graphModel.getGraphVariableModels()) {
                if (declaration == null || declaration.getScope() != VariableScope.EXPOSED) {
                    continue;
                }
                ScriptVariableKinds.Kind kind = ScriptVariableKinds.forDeclaration(declaration);
                // a reference is to an object of the tree it was saved in, and no pin carries one of those
                Object value = kind.isReference() ? null : ScriptVariableKinds.declaredDefault(declaration);
                found.add(new Parameter(
                        declaration.getName(),
                        declaration.getDataTypeHandle(),
                        value,
                        declaration.getName(),
                        List.of()));
            }
        }
        List<Parameter> described = List.copyOf(found);
        synchronized (SCRIPT_VARIABLES) {
            SCRIPT_VARIABLES.put(tag, described);
        }
        return described;
    }

    /** What the prefab gives the variable on this script, if it gives one — a value, not a reference. */
    @Nullable
    private static Object instanceValue(ScriptComponent script, Parameter variable) {
        Object value = script.variableOverride(variable.name());
        return value instanceof ESObjectRef || value instanceof ESComponentRef ? null : value;
    }

    /** Whether an unwired pin holding {@code value} has anything to write — Unreal skips one at the class's value. */
    public static boolean differsFromClass(Parameter parameter, @Nullable Object value) {
        return !Objects.equals(parameter.classDefault(), value);
    }
}
