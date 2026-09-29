package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataFilter;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataHandle;
import com.lowdragmc.entitystudio.runtime.ability.TargetingLocation;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.combat.KeptHit;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.lowdragmc.entitystudio.runtime.targeting.Targeting;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingPreset;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingRequest;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingSourceContext;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * <b>The target data library</b> — the half of Unreal's {@code UAbilitySystemBlueprintLibrary} that makes,
 * filters and reads an {@code FGameplayAbilityTargetDataHandle} ({@code AbilitySystemBlueprintLibrary.h}),
 * and the two breakers for what arrives with one: an event's payload and an effect's context (doc 41 §10).
 *
 * <p>Every node is a thin wrapper over {@link TargetDataHandle}, {@link GameplayEventData} and
 * {@link EffectContext} — the Java is the API, these only put it on pins.
 *
 * <p>⚠️ Rotations go out as the Euler degrees every rotation pin here takes (Y, then X, then Z), so an
 * origin's turn wires straight into a sweep's.
 */
public final class EsTargetDataNodes {

    public static final String GROUP = "es_target_data";
    public static final String TARGETING_GROUP = "es_targeting";

    private EsTargetDataNodes() {
    }

    /** Loaded by {@link EsScriptGraph}'s constructor, like every other node family here. */
    public static void init() {
    }

    // ---- making one ----

    /** <b>Ability Target Data From Hit Result</b> — Unreal's {@code AbilityTargetDataFromHitResult}: one entry. */
    @NodeAttribute(name = "es_target_data_from_hit_result", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class FromHitResult extends AnnotatedNode {
        @InputPort
        public HitResult hitResult;
        @OutputPort
        public TargetDataHandle targetData;

        @Override
        public void evaluate(EvalContext ctx) {
            ctx.setOutput("targetData", TargetDataHandle.fromHitResult(ctx.getInput("hitResult", HitResult.class, null)));
        }
    }

    /**
     * <b>Ability Target Data From Hit Results</b> — one entry per hit, what Unreal's target actors make of a
     * multi-trace ({@code MakeTargetDataHandleFromHitResults}); Unreal has no Blueprint node for it.
     */
    @NodeAttribute(name = "es_target_data_from_hit_results", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class FromHitResults extends AnnotatedNode {
        @InputPort
        public List<HitResult> hitResults;
        @OutputPort
        public TargetDataHandle targetData;

        @Override
        @SuppressWarnings("unchecked")
        public void evaluate(EvalContext ctx) {
            List<HitResult> hits = ctx.getInput("hitResults", List.class, null);
            ctx.setOutput("targetData", TargetDataHandle.fromHitResults(hits));
        }
    }

    /** <b>Ability Target Data From Actor</b> — Unreal's {@code AbilityTargetDataFromActor}. */
    @NodeAttribute(name = "es_target_data_from_actor", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class FromActor extends AnnotatedNode {
        @InputPort
        public Entity actor;
        @OutputPort
        public TargetDataHandle targetData;

        @Override
        public void evaluate(EvalContext ctx) {
            Entity actor = ctx.getInput("actor", Entity.class, null);
            ctx.setOutput("targetData", actor == null ? TargetDataHandle.EMPTY : TargetDataHandle.fromActor(actor));
        }
    }

    /** <b>Ability Target Data From Actor Array</b> — Unreal's {@code AbilityTargetDataFromActorArray}. */
    @NodeAttribute(name = "es_target_data_from_actor_array", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class FromActorArray extends AnnotatedNode {
        @InputPort
        public List<Entity> actors;
        /** One entry per body rather than one for all — Unreal's {@code OneTargetPerHandle}. */
        @InputPort
        public boolean oneTargetPerHandle = false;
        @OutputPort
        public TargetDataHandle targetData;

        @Override
        @SuppressWarnings("unchecked")
        public void evaluate(EvalContext ctx) {
            List<Entity> actors = ctx.getInput("actors", List.class, null);
            Boolean each = ctx.getInput("oneTargetPerHandle", Boolean.class, false);
            ctx.setOutput("targetData", actors == null ? TargetDataHandle.EMPTY
                    : TargetDataHandle.fromActors(actors, each != null && each));
        }
    }

    /** <b>Ability Target Data From Locations</b> — Unreal's {@code AbilityTargetDataFromLocations}: two points. */
    @NodeAttribute(name = "es_target_data_from_locations", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class FromLocations extends AnnotatedNode {
        @InputPort
        public TargetingLocation sourceLocation;
        @InputPort
        public TargetingLocation targetLocation;
        @OutputPort
        public TargetDataHandle targetData;

        @Override
        public void evaluate(EvalContext ctx) {
            ctx.setOutput("targetData", TargetDataHandle.fromLocations(
                    ctx.getInput("sourceLocation", TargetingLocation.class, null),
                    ctx.getInput("targetLocation", TargetingLocation.class, null)));
        }
    }

    /**
     * <b>Make Targeting Location</b> — Unreal's {@code FGameplayAbilityTargetingLocationInfo}: a point written
     * down, or a body or an object of a tree read when the data is read.
     */
    @NodeAttribute(name = "es_make_targeting_location", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class MakeTargetingLocation extends AnnotatedNode {
        /** Unreal's {@code LocationType}. */
        @InputPort
        public TargetingLocation.Kind locationType = TargetingLocation.Kind.LITERAL;
        @InputPort
        public Vector3f literalPosition = new Vector3f();
        /** Euler degrees, as every rotation pin here. */
        @InputPort
        public Vector3f literalRotation = new Vector3f();
        /** For Actor: the body. */
        @InputPort
        public Entity sourceActor;
        /** For Object: the object of a tree — Unreal's socket on a component. */
        @InputPort
        public ESObject sourceObject;
        @OutputPort
        public TargetingLocation location;

        @Override
        public void evaluate(EvalContext ctx) {
            TargetingLocation.Kind kind = ctx.getInput("locationType", TargetingLocation.Kind.class,
                    TargetingLocation.Kind.LITERAL);
            if (kind == null) {
                kind = TargetingLocation.Kind.LITERAL;
            }
            Vector3f at = ctx.getInput("literalPosition", Vector3f.class, null);
            Vector3f turn = ctx.getInput("literalRotation", Vector3f.class, null);
            ctx.setOutput("location", new TargetingLocation(kind,
                    at == null ? Vec3.ZERO : new Vec3(at.x, at.y, at.z), fromDegrees(turn),
                    ctx.getInput("sourceActor", Entity.class, null),
                    ctx.getInput("sourceObject", ESObject.class, null)));
        }
    }

    /** <b>Append Target Data Handle</b> — Unreal's {@code AppendTargetDataHandle}: the first's entries, then the second's. */
    @NodeAttribute(name = "es_append_target_data", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class Append extends AnnotatedNode {
        @InputPort
        public TargetDataHandle targetData;
        @InputPort
        public TargetDataHandle dataToAdd;
        @OutputPort
        public TargetDataHandle result;

        @Override
        public void evaluate(EvalContext ctx) {
            ctx.setOutput("result", handle(ctx, "targetData").append(
                    ctx.getInput("dataToAdd", TargetDataHandle.class, null)));
        }
    }

    /**
     * <b>Filter Target Data</b> — Unreal's {@code FilterTargetData}, with Unreal's rules: an entry naming no
     * body is dropped whatever the filter, one that loses every body is dropped, one that loses some keeps
     * the rest.
     */
    @NodeAttribute(name = "es_filter_target_data", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class Filter extends AnnotatedNode {
        @InputPort
        public TargetDataHandle targetData;
        @InputPort
        public TargetDataFilter filter;
        @OutputPort
        public TargetDataHandle result;

        @Override
        public void evaluate(EvalContext ctx) {
            ctx.setOutput("result", handle(ctx, "targetData").filter(
                    ctx.getInput("filter", TargetDataFilter.class, null)));
        }
    }

    /**
     * <b>Make Filter Handle</b> — Unreal's {@code MakeFilterHandle(FGameplayTargetDataFilter, FilterActor)}, the
     * struct's fields on the node.
     */
    @NodeAttribute(name = "es_make_target_data_filter", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class MakeFilter extends AnnotatedNode {
        /** Unreal's {@code SelfFilter}. */
        @InputPort
        public TargetDataFilter.Self selfFilter = TargetDataFilter.Self.ANY;
        /** Who "self" is. Unwired is this script's own body. */
        @InputPort
        public Entity filterActor;
        /** Keep only bodies of this type — Unreal's {@code RequiredActorClass}. */
        @InputPort
        public EntityType<?> requiredActorType;
        /** Unreal's {@code bReverseFilter}: keeps exactly what would otherwise go. */
        @InputPort
        public boolean reverseFilter = false;
        @OutputPort
        public TargetDataFilter filter;

        @Override
        public void evaluate(EvalContext ctx) {
            Entity self = ctx.getInput("filterActor", Entity.class, null);
            if (self == null) {
                ScriptContext context = EsScriptEnv.contextOf(ctx);
                self = context == null ? null : context.hostEntity();
            }
            Boolean reverse = ctx.getInput("reverseFilter", Boolean.class, false);
            TargetDataFilter.Self selfFilter = ctx.getInput("selfFilter", TargetDataFilter.Self.class,
                    TargetDataFilter.Self.ANY);
            ctx.setOutput("filter", new TargetDataFilter(self,
                    selfFilter == null ? TargetDataFilter.Self.ANY : selfFilter,
                    ctx.getInput("requiredActorType", EntityType.class, null), null, reverse != null && reverse));
        }
    }

    // ---- reading one ----

    /** <b>Get Data Count From Target Data</b> — Unreal's {@code GetDataCountFromTargetData}. */
    @NodeAttribute(name = "es_target_data_count", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class Count extends AnnotatedNode {
        @InputPort
        public TargetDataHandle targetData;
        @OutputPort
        public int count;

        @Override
        public void evaluate(EvalContext ctx) {
            ctx.setOutput("count", handle(ctx, "targetData").size());
        }
    }

    /**
     * <b>Get Target Data</b> — one entry, every question about it: Unreal's eight getters
     * ({@code GetActorsFromTargetData}, {@code TargetDataHasActor}, {@code TargetDataHasHitResult},
     * {@code GetHitResultFromTargetData}, {@code TargetDataHasOrigin}, {@code GetTargetDataOrigin},
     * {@code TargetDataHasEndPoint}, {@code GetTargetDataEndPoint} / {@code EndPointTransform}) as one node's pins.
     */
    @NodeAttribute(name = "es_get_target_data", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class Get extends AnnotatedNode {
        @InputPort
        public TargetDataHandle targetData;
        @InputPort
        public int index = 0;
        @OutputPort
        public List<Entity> actors;
        @OutputPort
        public boolean hasActor;
        @OutputPort
        public boolean hasHitResult;
        @OutputPort
        public HitResult hitResult;
        @OutputPort
        public boolean hasOrigin;
        @OutputPort
        public Vector3f origin;
        @OutputPort
        public Vector3f originRotation;
        @OutputPort
        public boolean hasEndPoint;
        @OutputPort
        public Vector3f endPoint;
        @OutputPort
        public Vector3f endPointRotation;

        @Override
        public void evaluate(EvalContext ctx) {
            TargetDataHandle data = handle(ctx, "targetData");
            Integer at = ctx.getInput("index", Integer.class, 0);
            int i = at == null ? 0 : at;
            ctx.setOutput("actors", data.actors(i));
            ctx.setOutput("hasActor", data.hasActor(i));
            ctx.setOutput("hasHitResult", data.hasHitResult(i));
            ctx.setOutput("hitResult", data.hitResult(i));
            ctx.setOutput("hasOrigin", data.hasOrigin(i));
            ctx.setOutput("origin", point(data.origin(i)));
            ctx.setOutput("originRotation", toDegrees(data.originRotation(i)));
            ctx.setOutput("hasEndPoint", data.hasEndPoint(i));
            ctx.setOutput("endPoint", point(data.endPoint(i)));
            ctx.setOutput("endPointRotation", toDegrees(data.endPointRotation(i)));
        }
    }

    /**
     * <b>Get All Actors From Target Data</b> — Unreal's {@code GetAllActorsFromTargetData}: every entry's
     * bodies, repeats kept.
     */
    @NodeAttribute(name = "es_target_data_all_actors", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class AllActors extends AnnotatedNode {
        @InputPort
        public TargetDataHandle targetData;
        @OutputPort
        public List<Entity> actors;

        @Override
        public void evaluate(EvalContext ctx) {
            ctx.setOutput("actors", handle(ctx, "targetData").allActors());
        }
    }

    /** <b>Does Target Data Contain Actor</b> — Unreal's {@code DoesTargetDataContainActor}. */
    @NodeAttribute(name = "es_target_data_contains_actor", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class ContainsActor extends AnnotatedNode {
        @InputPort
        public TargetDataHandle targetData;
        @InputPort
        public int index = 0;
        @InputPort
        public Entity actor;
        @OutputPort
        public boolean contains;

        @Override
        public void evaluate(EvalContext ctx) {
            Integer at = ctx.getInput("index", Integer.class, 0);
            ctx.setOutput("contains", handle(ctx, "targetData").containsActor(at == null ? 0 : at,
                    ctx.getInput("actor", Entity.class, null)));
        }
    }

    // ---- an event's payload ----

    /** <b>Break Gameplay Event Data</b> — Unreal's {@code FGameplayEventData}, field by field. */
    @NodeAttribute(name = "es_break_gameplay_event_data", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class BreakEventData extends AnnotatedNode {
        public static final String INSTIGATOR_TAGS = "instigatorTags";
        public static final String TARGET_TAGS = "targetTags";

        @InputPort
        public GameplayEventData payload;
        @OutputPort
        public String eventTag = "";
        @OutputPort
        public Entity instigator;
        @OutputPort
        public Entity target;
        @OutputPort
        public Object optionalObject;
        @OutputPort
        public Object optionalObject2;
        @OutputPort
        public EffectContext context;
        @OutputPort
        public float eventMagnitude;
        @OutputPort
        public TargetDataHandle targetData;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            ctx.addOutputPort(INSTIGATOR_TAGS, EsTagTypeHandles.TAG_CONTAINER).build();
            ctx.addOutputPort(TARGET_TAGS, EsTagTypeHandles.TAG_CONTAINER).build();
        }

        @Override
        public void evaluate(EvalContext ctx) {
            GameplayEventData event = ctx.getInput("payload", GameplayEventData.class, null);
            ctx.setOutput("eventTag", event == null ? "" : event.tag().name());
            ctx.setOutput("instigator", event == null ? null : event.instigator());
            ctx.setOutput("target", event == null ? null : event.target());
            ctx.setOutput("optionalObject", event == null ? null : event.optionalObject());
            ctx.setOutput("optionalObject2", event == null ? null : event.optionalObject2());
            ctx.setOutput("context", event == null ? EffectContext.NONE : event.context());
            ctx.setOutput(INSTIGATOR_TAGS, event == null ? "" : event.instigatorTags().write());
            ctx.setOutput(TARGET_TAGS, event == null ? "" : event.targetTags().write());
            ctx.setOutput("eventMagnitude", event == null ? 0f : event.magnitude());
            ctx.setOutput("targetData", event == null ? TargetDataHandle.EMPTY : event.targetData());
        }
    }

    /**
     * <b>Make Gameplay Event Data</b> — Unreal's {@code FGameplayEventData} made on the node, for
     * {@code Send Gameplay Event}'s payload.
     */
    @NodeAttribute(name = "es_make_gameplay_event_data", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class MakeEventData extends AnnotatedNode {
        public static final String TAG_PIN = "eventTag";

        @InputPort
        public Entity instigator;
        @InputPort
        public Entity target;
        @InputPort
        public Object optionalObject;
        @InputPort
        public Object optionalObject2;
        @InputPort
        public EffectContext context;
        @InputPort
        public float eventMagnitude;
        @InputPort
        public TargetDataHandle targetData;
        @OutputPort
        public GameplayEventData payload;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            ctx.addInputPort(TAG_PIN, EsTagTypeHandles.TAG).withDefaultValue("").build();
            ctx.addInputPort(BreakEventData.INSTIGATOR_TAGS, EsTagTypeHandles.TAG_CONTAINER)
                    .withDefaultValue("").build();
            ctx.addInputPort(BreakEventData.TARGET_TAGS, EsTagTypeHandles.TAG_CONTAINER)
                    .withDefaultValue("").build();
        }

        @Override
        public void evaluate(EvalContext ctx) {
            String written = ctx.getInput(TAG_PIN, String.class, "");
            Float magnitude = ctx.getInput("eventMagnitude", Float.class, 0f);
            ctx.setOutput("payload", new GameplayEventData(
                    written == null || written.isEmpty() ? GameplayTag.NONE : GameplayTag.of(written),
                    ctx.getInput("instigator", Entity.class, null), ctx.getInput("target", Entity.class, null),
                    magnitude == null ? 0f : magnitude,
                    GameplayTagContainer.parse(ctx.getInput(BreakEventData.INSTIGATOR_TAGS, String.class, "")),
                    GameplayTagContainer.parse(ctx.getInput(BreakEventData.TARGET_TAGS, String.class, "")),
                    ctx.getInput("context", EffectContext.class, null),
                    ctx.getInput("targetData", TargetDataHandle.class, null),
                    ctx.getInput("optionalObject", Object.class, null),
                    ctx.getInput("optionalObject2", Object.class, null)));
        }
    }

    // ---- an effect's context ----

    /**
     * <b>Break Effect Context</b> — Unreal's {@code EffectContextGet…} functions as one node's pins: who, what
     * from, which ability, the hit and the origin.
     *
     * <p>⚠️ Bodies are kept as ids and looked up here; one that has left the world reads as nothing, as
     * Unreal's weak pointers do. In a calculation, which runs on no body, they are looked up in every level.
     */
    @NodeAttribute(name = "es_break_effect_context", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class BreakEffectContext extends AnnotatedNode {
        @InputPort
        public EffectContext context;
        @OutputPort
        public Entity instigator;
        @OutputPort
        public Entity effectCauser;
        @OutputPort
        public Object sourceObject;
        @OutputPort
        public String ability = "";
        @OutputPort
        public int abilityLevel;
        @OutputPort
        public boolean hasHitResult;
        @OutputPort
        public HitResult hitResult;
        @OutputPort
        public boolean hasOrigin;
        @OutputPort
        public Vector3f origin;
        @OutputPort
        public List<Entity> actors;

        @Override
        public void evaluate(EvalContext ctx) {
            EffectContext context = ctx.getInput("context", EffectContext.class, null);
            if (context == null) {
                context = EffectContext.NONE;
            }
            Level level = levelFor(ctx, context);
            KeptHit hit = context.hit();
            ctx.setOutput("instigator", context.instigator(level));
            ctx.setOutput("effectCauser", context.causer(level));
            ctx.setOutput("sourceObject", context.sourceObject());
            ctx.setOutput("ability", context.abilityId());
            ctx.setOutput("abilityLevel", context.abilityLevel());
            ctx.setOutput("hasHitResult", hit != null);
            ctx.setOutput("hitResult", hit == null ? null : hit.result(level));
            ctx.setOutput("hasOrigin", context.hasOrigin());
            ctx.setOutput("origin", context.origin() == null ? new Vector3f() : point(context.origin()));
            ctx.setOutput("actors", context.actors(level));
        }

        /** The run's level, or — for a calculation, which has none — the one holding the instigator. */
        @Nullable
        private static Level levelFor(EvalContext ctx, EffectContext context) {
            ScriptContext script = EsScriptEnv.contextOf(ctx);
            Level level = script == null ? null : script.level();
            if (level != null) {
                return level;
            }
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (server == null) {
                return null;
            }
            // ⚠️ Entity ids are one counter for the whole server, so the level that knows the id is the level
            int probe = context.instigatorId() != 0 ? context.instigatorId()
                    : context.hit() != null ? context.hit().targetId() : context.causerId();
            for (ServerLevel candidate : server.getAllLevels()) {
                if (probe != 0 && candidate.getEntity(probe) != null) {
                    return candidate;
                }
            }
            return null;
        }
    }

    // ---- targeting (doc 41 §10.6) ----

    /** The preset pin both targeting nodes carry. */
    static final String PRESET_PIN = "preset";

    static void definePresetPin(IPortDefinitionContext ctx) {
        ctx.addInputPort(PRESET_PIN, EsAssetTypeHandles.of(ESAssetKinds.TARGETING_PRESET))
                .withDefaultValue("").build();
    }

    /** The preset a reference names through the running tree's library, or null — said once. */
    @Nullable
    static TargetingPreset presetOf(@Nullable ScriptContext context, @Nullable String ref, String what) {
        if (context == null || context.tree() == null || ref == null || ref.isEmpty()) {
            return null;
        }
        TargetingPreset preset = context.tree().assets().get(ESAssetKinds.TARGETING_PRESET, ref);
        if (preset == null) {
            ESRpc.warnOnce("targeting-preset-missing:" + ref,
                    "{} names a targeting preset the library cannot resolve: '{}'", what, ref);
        }
        return preset;
    }

    static void writeResults(ExecContext ctx, @Nullable TargetingRequest request) {
        ctx.setOutput("targets", request == null ? List.of() : request.actors());
        ctx.setOutput("hitResults", request == null ? List.of() : request.hitResults());
        ctx.setOutput("targetData", request == null ? TargetDataHandle.EMPTY : request.toTargetData());
    }

    /** What an async search resumes its node with — taken once ({@link NodeResume}). */
    static final class Targeted extends NodeResume {
        private final TargetingRequest request;

        Targeted(NodeModel node, TargetingRequest request) {
            super(node);
            this.request = request;
        }

        TargetingRequest request() {
            return request;
        }
    }

    /**
     * <b>Perform Targeting</b> — Unreal's {@code Perform Targeting Async Action}
     * ({@code AsyncAction_PerformTargeting}): runs a preset from a body and hands over what it found.
     *
     * <p>{@code Next} continues at once; {@code Targeted} fires with the results — before {@code Next} when the
     * search runs now, from a later server tick with {@code Use Async Targeting}. With {@code Initial Targets}
     * wired it is Unreal's {@code Perform Filtering}: the preset's filters and sorts run over those bodies.
     */
    @NodeAttribute(name = "es_perform_targeting", group = TARGETING_GROUP, graphTypes = EsScriptGraph.class)
    public static class PerformTargeting extends AnnotatedNode {

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            definePresetPin(ctx);
        }

        /** Read by reflection for the pin's constant — the pin itself is defined above. */
        public String preset = "";
        @ExecInputPort
        public ExecutionFlow trigger;
        /** The body to search from. Unwired is this script's own — Unreal's {@code DefaultToSelf}. */
        @InputPort
        public Entity sourceActor;
        /** Who is responsible, when that is someone else — what "ignore the instigator" leaves out. */
        @InputPort
        public Entity instigator;
        @InputPort
        public List<Entity> initialTargets;
        /** Unreal's {@code bUseAsyncTargeting}: spread over server ticks, answering later. */
        @InputPort
        public boolean useAsyncTargeting = false;
        @ExecOutputPort
        public ExecutionFlow next;
        @ExecOutputPort
        public ExecutionFlow targeted;
        @OutputPort
        public List<Entity> targets;
        @OutputPort
        public List<HitResult> hitResults;
        @OutputPort
        public TargetDataHandle targetData;

        @Override
        @SuppressWarnings("unchecked")
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            Targeted done = context == null ? null : context.extra(Targeted.class);
            if (done != null && done.take(ctx.getNode())) {
                writeResults(ctx, done.request());
                ctx.flow("targeted");
                return;
            }
            Entity source = ctx.getInput("sourceActor", Entity.class, null);
            if (source == null && context != null) {
                source = context.hostEntity();
            }
            Entity instigator = ctx.getInput("instigator", Entity.class, null);
            Vec3 from = null;
            var tree = context == null ? null : context.tree();
            if (source == null && tree != null && tree.isPlaced()) {
                // a tree put in the level by itself is no actor: it searches from where it stands, for whoever it
                // was spawned for — the level comes from them, as Unreal's context has no world of its own
                from = tree.levelOrigin(1f);
                if (instigator == null) {
                    instigator = tree.instigator();
                }
            }
            TargetingSourceContext searching = new TargetingSourceContext(source, instigator, from, "", null);
            List<Entity> initial = ctx.getInput("initialTargets", List.class, null);
            TargetingPreset found = presetOf(context, ctx.getInput(PRESET_PIN, String.class, ""), "Perform Targeting");
            Boolean async = ctx.getInput("useAsyncTargeting", Boolean.class, false);
            var host = context == null ? null : context.latent();
            if (async != null && async && host != null) {
                NodeModel node = ctx.getNode();
                // held by the host until it answers — so the chain it resumes can read what ran before it — and
                // taken back with the graph
                AtomicReference<TargetingRequest> started = new AtomicReference<>();
                Runnable back = host.holdExternalWait(() -> Targeting.remove(started.get()));
                started.set(Targeting.startAsync(found, searching, initial == null ? List.of() : initial, request -> {
                    back.run();
                    host.resume(node, new Targeted(node, request));
                }));
                writeResults(ctx, null);
                ctx.flow("next");
                return;
            }
            writeResults(ctx, Targeting.execute(found, searching, initial == null ? List.of() : initial));
            ctx.pushSequence(List.of("targeted", "next"));
        }
    }

    // ---- helpers ----

    static TargetDataHandle handle(EvalContext ctx, String port) {
        TargetDataHandle handle = ctx.getInput(port, TargetDataHandle.class, null);
        return handle == null ? TargetDataHandle.EMPTY : handle;
    }

    static Vector3f point(Vec3 at) {
        return new Vector3f((float) at.x, (float) at.y, (float) at.z);
    }

    /** Euler degrees in the order every rotation pin here composes them: Y, then X, then Z. */
    static Vector3f toDegrees(Quaternionf rotation) {
        Vector3f radians = rotation.getEulerAnglesYXZ(new Vector3f());
        return new Vector3f((float) Math.toDegrees(radians.x), (float) Math.toDegrees(radians.y),
                (float) Math.toDegrees(radians.z));
    }

    static Quaternionf fromDegrees(@Nullable Vector3f degrees) {
        if (degrees == null) {
            return new Quaternionf();
        }
        return new Quaternionf().rotateY((float) Math.toRadians(degrees.y))
                .rotateX((float) Math.toRadians(degrees.x))
                .rotateZ((float) Math.toRadians(degrees.z));
    }
}
