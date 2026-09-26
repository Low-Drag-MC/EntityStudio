package com.lowdragmc.entitystudio.runtime.ability.target;

import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataFilter;
import com.lowdragmc.entitystudio.runtime.ability.TargetingLocation;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.EsScriptTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.EventParams;
import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/**
 * <b>The kinds of target actor a graph can start, and what each lets a graph set</b> — what picking a
 * {@code TargetActor} class on Unreal's {@code Wait Target Data} gives a Blueprint: the class's
 * {@code ExposeOnSpawn} properties as pins, set before the actor starts (its {@code SpawnActorDeferred} /
 * {@code FinishSpawning}).
 *
 * <p>A Java class that extends {@link GameplayAbilityTargetActor} is usable from Java without being here;
 * registering it is what puts it in the node's list, with the settings the node should offer.
 */
public final class TargetActorTypes {

    /** One setting a graph may give the actor: the pin it becomes, its label, and how its value is applied. */
    public record Parameter(EventParams.Param declaration, String label,
                            BiConsumer<GameplayAbilityTargetActor, Object> apply) {
    }

    /** A kind of target actor: how to make one, its label, and its settings in pin order. */
    public record Type(String id, String label, Supplier<? extends GameplayAbilityTargetActor> factory,
                       List<Parameter> parameters) {

        public List<EventParams.Param> declarations() {
            List<EventParams.Param> declared = new ArrayList<>(parameters.size());
            for (Parameter parameter : parameters) {
                declared.add(parameter.declaration());
            }
            return declared;
        }

        /** A new actor with {@code values} (by setting name) applied; a setting not given keeps the class default. */
        public GameplayAbilityTargetActor create(Map<String, Object> values) {
            GameplayAbilityTargetActor actor = factory.get();
            for (Parameter parameter : parameters) {
                Object value = values.get(parameter.declaration().name());
                if (value != null) {
                    parameter.apply().accept(actor, value);
                }
            }
            return actor;
        }
    }

    public static final String SINGLE_LINE_TRACE = "es:single_line_trace";
    public static final String GROUND_TRACE = "es:ground_trace";
    public static final String RADIUS = "es:radius";

    private static final Map<String, Type> TYPES = new LinkedHashMap<>();

    static {
        register(new Type(SINGLE_LINE_TRACE, "es.target_actor.type.single_line_trace", SingleLineTraceTargetActor::new,
                withTrace(List.of())));
        register(new Type(GROUND_TRACE, "es.target_actor.type.ground_trace", GroundTraceTargetActor::new,
                withTrace(List.of(
                        parameter("collisionRadius", "es.target_actor.param.collision_radius", TypeHandles.FLOAT, 0f,
                                (actor, v) -> ((GroundTraceTargetActor) actor).setCollisionRadius(number(v))),
                        parameter("collisionHeight", "es.target_actor.param.collision_height", TypeHandles.FLOAT, 0f,
                                (actor, v) -> ((GroundTraceTargetActor) actor).setCollisionHeight(number(v)))))));
        register(new Type(RADIUS, "es.target_actor.type.radius", RadiusTargetActor::new, withBase(List.of(
                parameter("radius", "es.target_actor.param.radius", TypeHandles.FLOAT, 0f,
                        (actor, v) -> ((RadiusTargetActor) actor).setRadius(number(v)))))));
    }

    private TargetActorTypes() {
    }

    /** Adds (or replaces) a kind of target actor. */
    public static synchronized void register(Type type) {
        TYPES.put(type.id(), type);
    }

    @Nullable
    public static synchronized Type byId(@Nullable String id) {
        return id == null ? null : TYPES.get(id);
    }

    public static synchronized List<String> ids() {
        return List.copyOf(TYPES.keySet());
    }

    /** The label of a kind for the node's list; the id itself for one nothing registered. */
    public static String label(String id) {
        Type type = byId(id);
        return type == null ? id : type.label();
    }

    /**
     * What every target actor lets a graph set — Unreal's base-class {@code ExposeOnSpawn} properties:
     * where the aim starts, the reticle and its area scale, the filter, whether to draw its workings.
     */
    public static List<Parameter> withBase(List<Parameter> own) {
        List<Parameter> all = new ArrayList<>();
        all.add(parameter("startLocation", "es.target_actor.param.start_location",
                EsScriptTypeHandles.TARGETING_LOCATION, null,
                (actor, v) -> actor.setStartLocation((TargetingLocation) v)));
        all.add(parameter("reticleClass", "es.target_actor.param.reticle_class",
                EsAssetTypeHandles.of(ESAssetKinds.PREFAB), "",
                (actor, v) -> actor.setReticle(v instanceof String ref && !ref.isEmpty() ? ResourceLocation.tryParse(ref) : null,
                        actor.reticleAoeScale)));
        all.add(parameter("reticleAoeScale", "es.target_actor.param.reticle_aoe_scale", KGTypeHandles.VEC3, null,
                (actor, v) -> actor.setReticle(actor.reticleClass, v instanceof Vector3f scale ? scale : new Vector3f())));
        all.add(parameter("filter", "es.target_actor.param.filter", EsScriptTypeHandles.TARGET_DATA_FILTER, null,
                (actor, v) -> actor.setFilter((TargetDataFilter) v)));
        all.add(parameter("debug", "es.target_actor.param.debug", TypeHandles.BOOL, false,
                (actor, v) -> actor.setDebug(Boolean.TRUE.equals(v))));
        all.addAll(own);
        return all;
    }

    /** The trace actors' settings on top — Unreal's {@code _Trace}: how far, asked as what, whether it tilts. */
    public static List<Parameter> withTrace(List<Parameter> own) {
        List<Parameter> trace = new ArrayList<>();
        trace.add(parameter("maxRange", "es.target_actor.param.max_range", TypeHandles.FLOAT,
                TraceTargetActor.DEFAULT_MAX_RANGE,
                (actor, v) -> ((TraceTargetActor) actor).setMaxRange(number(v))));
        trace.add(parameter("traceProfile", "es.target_actor.param.trace_profile", TypeHandles.STRING,
                CollisionProfiles.BLOCK_ALL,
                (actor, v) -> ((TraceTargetActor) actor).setTraceProfile(v instanceof String s ? s : "")));
        trace.add(parameter("traceAffectsAimPitch", "es.target_actor.param.trace_affects_aim_pitch", TypeHandles.BOOL,
                true, (actor, v) -> ((TraceTargetActor) actor).setTraceAffectsAimPitch(!Boolean.FALSE.equals(v))));
        trace.addAll(own);
        return withBase(trace);
    }

    public static Parameter parameter(String name, String label, TypeHandle type, @Nullable Object declaredDefault,
                                      BiConsumer<GameplayAbilityTargetActor, Object> apply) {
        return new Parameter(new EventParams.Param(name, type, declaredDefault), label, apply);
    }

    private static float number(Object value) {
        return value instanceof Number n ? n.floatValue() : 0f;
    }
}
