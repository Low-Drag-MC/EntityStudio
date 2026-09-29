package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.Collision;
import com.lowdragmc.entitystudio.runtime.collision.CollisionQuery;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.collision.OverlapResult;
import com.lowdragmc.entitystudio.runtime.debug.DebugDraw;
import com.lowdragmc.entitystudio.runtime.debug.DrawDebugTrace;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.Option;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigColor;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/**
 * <b>Asking the collision layer from a graph</b> — Unreal's {@code UKismetSystemLibrary} trace and
 * overlap nodes, over {@link Collision} (doc 41 §5.4). Each node is a thin call; the rules are the
 * query layer's.
 *
 * <p>Every trace answers all three of Unreal's questions at once, from one query: {@code hits} is
 * the multi answer (in order, up to and including the first blocker), {@code blockingHit} the single
 * one, {@code hit} the test.
 *
 * <p>⚠️ Asking is not deciding: these run wherever the script runs, both sides. Gate the
 * consequence on authority, not the question.
 */
public final class EsCollisionQueryNodes {

    public static final String GROUP = "es_collision";

    private EsCollisionQueryNodes() {
    }

    public static void init() {
    }

    /**
     * <b>The four pins every trace and overlap node ends with</b> — Unreal's, on every Kismet trace:
     * {@code DrawDebugType}, {@code TraceColor}, {@code TraceHitColor}, {@code DrawTime}
     * ({@code KismetSystemLibrary.h:1270}). Declared here so they sit below each node's own inputs: a
     * node's fields are read before its superclass's.
     *
     * <p>⚠️ Unreal's overlap nodes have none of these; ours draw too — see {@code CollisionDebug}.
     *
     * <p>⚠️ Declared as pins here, after the node's own pins that are not fields ({@link #defineQueryPins}) —
     * a {@code filter} whose type its {@code by} decides — rather than as annotated fields, which KilaGraph
     * places before every dynamic pin: the four would no longer close the node.
     */
    public abstract static class QueryNode extends AnnotatedNode {
        private static final List<String> DEBUG_PINS = List.of("drawDebugType", "traceColor", "traceHitColor", "drawTime");

        public DrawDebugTrace drawDebugType = DrawDebugTrace.NONE;
        @ConfigColor
        public int traceColor = DebugDraw.RED;
        @ConfigColor
        public int traceHitColor = DebugDraw.GREEN;
        public float drawTime = CollisionQuery.DEFAULT_DRAW_TIME;

        /** The node's pins that are not fields, placed above the four debug pins. */
        protected void defineQueryPins(IPortDefinitionContext ctx) {
        }

        @Override
        protected final void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineQueryPins(ctx);
            // the way an annotated field becomes a pin — its type, its value as the default, its annotations
            // (the colour pickers) through the field context
            for (String id : DEBUG_PINS) {
                try {
                    Field field = QueryNode.class.getField(id);
                    ctx.addInputPort(id, KGTypeHandles.handleFor(field.getGenericType()))
                            .withDefaultValue(field.get(this))
                            .withFieldContext(field, this)
                            .build();
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException("query node debug pin " + id, e);
                }
            }
        }
    }

    /**
     * <b>A query that asks as a channel, object types or a profile</b> — Unreal's three families of every trace
     * and overlap ({@code …ByChannel}, {@code …ForObjects}, {@code …ByProfile}), one node here. {@code by} decides
     * which, and so what the {@code filter} pin is ({@link CollisionFilterPins}): a list of channels, a tick per
     * object type, a list of profiles — which is why it stays an option rather than a pin.
     */
    public abstract static class FilteredQueryNode extends QueryNode {
        @Option
        public QueryBy by = QueryBy.CHANNEL;

        /** The channel asked while nothing is picked — Visibility for a trace, Attack for an overlap. */
        protected abstract String defaultChannel();

        protected QueryBy by() {
            QueryBy picked = optionValue("by", QueryBy.class, QueryBy.CHANNEL);
            return picked == null ? QueryBy.CHANNEL : picked;
        }

        @Override
        protected void defineQueryPins(IPortDefinitionContext ctx) {
            QueryBy by = by();
            var filter = ctx.addInputPort("filter", CollisionFilterPins.typeFor(by))
                    .withDisplayName(Component.translatable("es.node.pin.query_filter"));
            if (by == QueryBy.CHANNEL) {
                filter.withDefaultValue(defaultChannel());
            }
            filter.build();
        }
    }

    /** How a query node filters — Unreal's three families. */
    public enum QueryBy {
        /** {@code filter} is a channel: whoever answers it. */
        CHANNEL,
        /** {@code filter} is object types, separated by commas: whoever is one of them. */
        OBJECT_TYPES,
        /** {@code filter} is a preset: ask as its type, with its table. */
        PROFILE
    }

    // ---- shared ----

    /**
     * The debug pins onto the query, and the node's id as its trace tag — so
     * {@code /es collision tracetag es_line_trace} draws every Line Trace node's query, the way
     * Unreal's Kismet traces are tagged with their function's name.
     */
    private static <Q extends CollisionQuery<Q>> Q debugged(Q query, ExecContext ctx, String node) {
        DrawDebugTrace type = ctx.getInput("drawDebugType", DrawDebugTrace.class, DrawDebugTrace.NONE);
        Integer traceColor = ctx.getInput("traceColor", Integer.class, DebugDraw.RED);
        Integer traceHitColor = ctx.getInput("traceHitColor", Integer.class, DebugDraw.GREEN);
        return query.debug(type == null ? DrawDebugTrace.NONE : type,
                        number(ctx, "drawTime", CollisionQuery.DEFAULT_DRAW_TIME),
                        traceColor == null ? DebugDraw.RED : traceColor,
                        traceHitColor == null ? DebugDraw.GREEN : traceHitColor)
                .tag(node);
    }

    private static <Q extends CollisionQuery<Q>> Q filtered(Q query, QueryBy by, @Nullable String filter,
                                                          @Nullable Entity self, boolean ignoreSelf) {
        String value = filter == null || filter.isBlank() ? CollisionChannels.VISIBILITY_ID : filter.trim();
        switch (by) {
            case OBJECT_TYPES -> query.byObjectTypes(value.split("\\s*,\\s*"));
            case PROFILE -> query.byProfile(value);
            default -> query.byChannel(value);
        }
        if (ignoreSelf && self != null) {
            query.ignore(self);
        }
        return query;
    }

    @Nullable
    private static Entity self(ExecContext ctx) {
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        return context == null ? null : context.hostEntity();
    }

    /** The script's own level — its entity's, or the one its tree was put in by itself. */
    @Nullable
    private static Level level(ExecContext ctx) {
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        return context == null ? null : context.level();
    }

    private static Vec3 vec(ExecContext ctx, String port) {
        Vector3f value = ctx.getInput(port, Vector3f.class, null);
        return value == null ? Vec3.ZERO : new Vec3(value.x, value.y, value.z);
    }

    private static float number(ExecContext ctx, String port, float fallback) {
        Float value = ctx.getInput(port, Float.class, fallback);
        return value == null ? fallback : value;
    }

    private static boolean flag(ExecContext ctx, String port, boolean fallback) {
        Boolean value = ctx.getInput(port, Boolean.class, fallback);
        return value == null ? fallback : value;
    }

    /** The {@code halfExtents} pin as a box; {@code fallback} for a pin that delivered nothing at all. */
    private static EsShape box(ExecContext ctx, float fallback) {
        Vector3f half = ctx.getInput("halfExtents", Vector3f.class, null);
        return half == null ? EsShape.box(fallback, fallback, fallback) : EsShape.box(half.x, half.y, half.z);
    }

    /** Euler degrees, YXZ — the order everything else here turns in. */
    private static Quaternionf turn(ExecContext ctx, String port) {
        Vector3f degrees = ctx.getInput(port, Vector3f.class, null);
        if (degrees == null) {
            return new Quaternionf();
        }
        return new Quaternionf().rotateY((float) Math.toRadians(degrees.y))
                .rotateX((float) Math.toRadians(degrees.x))
                .rotateZ((float) Math.toRadians(degrees.z));
    }

    private static void traceOut(ExecContext ctx, String node, @Nullable EsShape shape, Quaternionf rotation,
                                 QueryBy by) {
        Level level = level(ctx);
        List<HitResult> hits = new ArrayList<>(2);
        if (level != null) {
            var query = shape == null
                    ? Collision.trace(level, vec(ctx, "from"), vec(ctx, "to"))
                    : Collision.sweep(level, shape, rotation, vec(ctx, "from"), vec(ctx, "to"));
            debugged(filtered(query, by, ctx.getInput("filter", String.class, ""), self(ctx),
                    flag(ctx, "ignoreSelf", true)), ctx, node).multi(hits);
        }
        HitResult blocking = HitResult.firstBlocking(hits);
        ctx.setOutput("hits", hits);
        ctx.setOutput("blockingHit", blocking);
        ctx.setOutput("hit", blocking != null);
        ctx.flow("next");
    }

    private static void overlapOut(ExecContext ctx, List<OverlapResult> found) {
        ctx.setOutput("results", found);
        ctx.setOutput("actors", OverlapResult.entities(found));
        ctx.setOutput("any", !found.isEmpty());
        ctx.flow("next");
    }

    /**
     * The shape's centre: the {@code at} pin when it is wired or holds a place, else the target's
     * position.
     *
     * <p>⚠️⚠️ Not "null means unwired": an unwired {@code Vector3f} pin delivers its constant, and that
     * constant starts as {@code (0, 0, 0)} (KilaGraph seeds every VEC3 port with one). Read as a place,
     * every area attack whose author left the pin alone went off at the world's origin — the strike in
     * {@code WitheredGasExample} found nobody, and a GameTest whose far sphere was the only one it
     * checked stayed green. So: wired, or typed to anything but the untouched zero, is a place; the
     * untouched zero is "on the target". A sphere at the world origin is asked for by wiring it.
     */
    @Nullable
    private static Vec3 centre(ExecContext ctx, String node) {
        Vector3f given = ctx.getInput("at", Vector3f.class, null);
        if (given != null && (ScriptTargets.wired(ctx.getNode(), "at") || given.lengthSquared() > 0f)) {
            return new Vec3(given.x, given.y, given.z);
        }
        ESObject aimed = ScriptTargets.of(ctx, EsScriptEnv.contextOf(ctx), node);
        var tree = aimed == null ? null : aimed.tree();
        // where the target stands: its entity's feet, or where its tree was put
        return tree == null || tree.level() == null ? null : tree.levelOrigin(1f);
    }

    /** The {@code ...Overlap Actors} nodes: entities only, as the name says — blocks are not actors. */
    private static void overlapShape(ExecContext ctx, String node, String tag, EsShape shape, Quaternionf rotation,
                                     QueryBy by) {
        Level level = level(ctx);
        Vec3 at = centre(ctx, node);
        List<OverlapResult> found = new ArrayList<>(2);
        if (level != null && at != null) {
            debugged(filtered(Collision.overlap(level, shape, rotation, at), by,
                    ctx.getInput("filter", String.class, ""), self(ctx), flag(ctx, "ignoreSelf", true)), ctx, tag)
                    .world(false).multi(found);
        }
        overlapOut(ctx, found);
    }

    // ---- traces ----

    /** <b>A line between two points</b> — Unreal's {@code LineTraceSingle / Multi}. */
    @NodeAttribute(name = "es_line_trace", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class LineTrace extends FilteredQueryNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public Vector3f from;
        @InputPort
        public Vector3f to;
        @InputPort
        public boolean ignoreSelf = true;
        @OutputPort
        public List<HitResult> hits;
        @OutputPort
        public HitResult blockingHit;
        @OutputPort
        public boolean hit;

        @Override
        protected String defaultChannel() {
            return CollisionChannels.VISIBILITY_ID;
        }

        @Override
        public void execute(ExecContext ctx) {
            traceOut(ctx, "es_line_trace", null, new Quaternionf(), by());
        }
    }

    /** <b>A sphere travelling between two points</b> — Unreal's {@code SphereTraceSingle / Multi}. */
    @NodeAttribute(name = "es_sphere_trace", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SphereTrace extends FilteredQueryNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public Vector3f from;
        @InputPort
        public Vector3f to;
        @InputPort
        public float radius = 0.5f;
        @InputPort
        public boolean ignoreSelf = true;
        @OutputPort
        public List<HitResult> hits;
        @OutputPort
        public HitResult blockingHit;
        @OutputPort
        public boolean hit;

        @Override
        protected String defaultChannel() {
            return CollisionChannels.VISIBILITY_ID;
        }

        @Override
        public void execute(ExecContext ctx) {
            traceOut(ctx, "es_sphere_trace", EsShape.sphere(number(ctx, "radius", 0.5f)), new Quaternionf(), by());
        }
    }

    /** <b>A box travelling between two points</b> — Unreal's {@code BoxTraceSingle / Multi}. */
    @NodeAttribute(name = "es_box_trace", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class BoxTrace extends FilteredQueryNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public Vector3f from;
        @InputPort
        public Vector3f to;
        /** Seeded here because the field is what the pin's constant starts as — see {@code centre}'s note. */
        @InputPort
        public Vector3f halfExtents = new Vector3f(0.5f, 0.5f, 0.5f);
        /** Degrees, YXZ. */
        @InputPort
        public Vector3f rotation;
        @InputPort
        public boolean ignoreSelf = true;
        @OutputPort
        public List<HitResult> hits;
        @OutputPort
        public HitResult blockingHit;
        @OutputPort
        public boolean hit;

        @Override
        protected String defaultChannel() {
            return CollisionChannels.VISIBILITY_ID;
        }

        @Override
        public void execute(ExecContext ctx) {
            traceOut(ctx, "es_box_trace", box(ctx, 0.5f), turn(ctx, "rotation"), by());
        }
    }

    /** <b>A capsule travelling between two points</b> — Unreal's {@code CapsuleTraceSingle / Multi}. */
    @NodeAttribute(name = "es_capsule_trace", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class CapsuleTrace extends FilteredQueryNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public Vector3f from;
        @InputPort
        public Vector3f to;
        @InputPort
        public float radius = 0.3f;
        /** Half the straight section, the caps on top of it. */
        @InputPort
        public float halfHeight = 0.5f;
        /** Degrees, YXZ; the capsule's axis is its own Y. */
        @InputPort
        public Vector3f rotation;
        @InputPort
        public boolean ignoreSelf = true;
        @OutputPort
        public List<HitResult> hits;
        @OutputPort
        public HitResult blockingHit;
        @OutputPort
        public boolean hit;

        @Override
        protected String defaultChannel() {
            return CollisionChannels.VISIBILITY_ID;
        }

        @Override
        public void execute(ExecContext ctx) {
            traceOut(ctx, "es_capsule_trace", EsShape.capsule(number(ctx, "radius", 0.3f),
                    number(ctx, "halfHeight", 0.5f)), turn(ctx, "rotation"), by());
        }
    }

    // ---- overlaps ----

    /** <b>Everything in a sphere</b> — Unreal's {@code SphereOverlapActors}. */
    @NodeAttribute(name = "es_sphere_overlap_actors", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SphereOverlapActors extends FilteredQueryNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /** What to centre on when {@code at} is not wired; unwired, this script's own body. */
        @InputPort
        public ESTarget target;
        /** Where the sphere is, in world space — Unreal's {@code SpherePos}. Unwired: on the target. */
        @InputPort
        public Vector3f at;
        @InputPort
        public float radius = 3f;
        @InputPort
        public boolean ignoreSelf = true;
        @OutputPort
        public List<Entity> actors;
        @OutputPort
        public List<OverlapResult> results;
        @OutputPort
        public boolean any;

        @Override
        protected String defaultChannel() {
            return CollisionChannels.ATTACK_ID;
        }

        @Override
        public void execute(ExecContext ctx) {
            float radius = Math.max(0.01f, number(ctx, "radius", 3f));
            overlapShape(ctx, "Sphere Overlap Actors", "es_sphere_overlap_actors", EsShape.sphere(radius),
                    new Quaternionf(), by());
        }
    }

    /** <b>Everything in a box</b> — Unreal's {@code BoxOverlapActorsWithOrientation}. */
    @NodeAttribute(name = "es_box_overlap_actors", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class BoxOverlapActors extends FilteredQueryNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public Vector3f at;
        /** Seeded here because the field is what the pin's constant starts as — see {@code centre}'s note. */
        @InputPort
        public Vector3f halfExtents = new Vector3f(1f, 1f, 1f);
        @InputPort
        public Vector3f rotation;
        @InputPort
        public boolean ignoreSelf = true;
        @OutputPort
        public List<Entity> actors;
        @OutputPort
        public List<OverlapResult> results;
        @OutputPort
        public boolean any;

        @Override
        protected String defaultChannel() {
            return CollisionChannels.ATTACK_ID;
        }

        @Override
        public void execute(ExecContext ctx) {
            overlapShape(ctx, "Box Overlap Actors", "es_box_overlap_actors", box(ctx, 1f), turn(ctx, "rotation"), by());
        }
    }

    /** <b>Everything in a capsule</b> — Unreal's {@code CapsuleOverlapActorsWithOrientation}. */
    @NodeAttribute(name = "es_capsule_overlap_actors", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class CapsuleOverlapActors extends FilteredQueryNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public Vector3f at;
        @InputPort
        public float radius = 0.5f;
        @InputPort
        public float halfHeight = 1f;
        @InputPort
        public Vector3f rotation;
        @InputPort
        public boolean ignoreSelf = true;
        @OutputPort
        public List<Entity> actors;
        @OutputPort
        public List<OverlapResult> results;
        @OutputPort
        public boolean any;

        @Override
        protected String defaultChannel() {
            return CollisionChannels.ATTACK_ID;
        }

        @Override
        public void execute(ExecContext ctx) {
            overlapShape(ctx, "Capsule Overlap Actors", "es_capsule_overlap_actors",
                    EsShape.capsule(number(ctx, "radius", 0.5f), number(ctx, "halfHeight", 1f)),
                    turn(ctx, "rotation"), by());
        }
    }

    /**
     * <b>Everything a volume's own shape touches where it stands</b> — Unreal's
     * {@code ComponentOverlapActors}: object types listed ⇒ whoever is one of them; <b>none listed ⇒
     * asked as the volume itself</b>, its type and its table — which is what Unreal does with an empty
     * list too ({@code KismetSystemLibrary.cpp:1863–1882} hands an invalid object filter to
     * {@code ComponentOverlapMulti}, which then asks as the component). Only the volume itself is left
     * out; a volume that is off finds nothing, as a component with no collision has nothing to ask with.
     *
     * <p>Ours: the volume's current place rather than a transform pin, and {@code ignoreSelf}.
     */
    @NodeAttribute(name = "es_component_overlap_actors", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class ComponentOverlapActors extends QueryNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /** A collider, or an object to find one at or below; unwired, the script's owner. */
        @InputPort
        public ESTarget target;
        @InputPort
        public boolean ignoreSelf = true;
        @OutputPort
        public List<Entity> actors;
        @OutputPort
        public List<OverlapResult> results;
        @OutputPort
        public boolean any;

        /** Object types separated by commas, edited as a tick per type; none asks as the volume itself. */
        @Override
        protected void defineQueryPins(IPortDefinitionContext ctx) {
            ctx.addInputPort("objectTypes", CollisionFilterPins.OBJECT_TYPES)
                    .withDisplayName(Component.translatable("es.node.pin.object_types"))
                    .build();
        }

        @Override
        public void execute(ExecContext ctx) {
            ColliderComponent volume = ScriptTargets.component(ctx, EsScriptEnv.contextOf(ctx),
                    "Component Overlap Actors", ColliderComponent.class);
            List<OverlapResult> found = new ArrayList<>(2);
            if (volume != null) {
                var query = debugged(Collision.overlapVolume(volume).world(false), ctx, "es_component_overlap_actors");
                String types = ctx.getInput("objectTypes", String.class, "");
                if (types != null && !types.isBlank()) {
                    query.byObjectTypes(types.trim().split("\\s*,\\s*"));
                }
                if (flag(ctx, "ignoreSelf", true) && volume.host() != null) {
                    query.ignore(volume.host());
                }
                query.multi(found);
            }
            overlapOut(ctx, found);
        }
    }

    /**
     * <b>Every persistent debug line in this script's level, gone</b> — Unreal's
     * {@code FlushPersistentDebugLines}: what the {@code Persistent} debug type draws stays until this.
     * Each side flushes its own level, as each side drew into its own.
     */
    @NodeAttribute(name = "es_flush_persistent_debug_lines", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class FlushPersistentDebugLines extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;

        @Override
        public void execute(ExecContext ctx) {
            Level level = level(ctx);
            if (level != null) {
                DebugDraw.flushPersistent(level);
            }
            ctx.flow("next");
        }
    }

    // ---- reading results ----

    /** <b>Everything one hit says</b> — Unreal's {@code BreakHitResult}. */
    @NodeAttribute(name = "es_break_hit_result", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class BreakHitResult extends AnnotatedNode {
        @InputPort
        public HitResult result;
        @OutputPort
        public Entity actor;
        /** The volume's object name — {@code Head} — or empty for a body or a block. */
        @OutputPort
        public String part = "";
        @OutputPort
        public boolean isBody;
        @OutputPort
        public boolean isBlock;
        @OutputPort
        public Vector3f location;
        @OutputPort
        public Vector3f impactPoint;
        @OutputPort
        public Vector3f normal;
        /** Out of the surface that was met — Unreal's Impact Normal; the same as Normal for a line. */
        @OutputPort
        public Vector3f impactNormal;
        @OutputPort
        public float time;
        @OutputPort
        public float distance;
        @OutputPort
        public boolean blocking;
        @OutputPort
        public boolean startPenetrating;
        @OutputPort
        public GameplayTag surface;
        /** The bone the met volume rides — Unreal's Hit Bone Name; empty for none. */
        @OutputPort
        public String bone = "";
        /** What was met, as an object type — {@code es:hurt}, {@code es:body}, {@code es:world}. */
        @OutputPort
        public String objectType = "";
        @OutputPort
        public Vector3f traceStart;
        @OutputPort
        public Vector3f traceEnd;
        /** The block met; nothing when it was not a block. */
        @OutputPort
        public BlockPos blockPos;

        @Override
        public void evaluate(EvalContext ctx) {
            HitResult hit = ctx.getInput("result", HitResult.class, null);
            ctx.setOutput("actor", hit == null ? null : hit.entity());
            ctx.setOutput("part", hit == null ? "" : hit.partName());
            ctx.setOutput("isBody", hit != null && hit.isBody());
            ctx.setOutput("isBlock", hit != null && hit.isBlock());
            ctx.setOutput("location", hit == null ? new Vector3f() : f(hit.location()));
            ctx.setOutput("impactPoint", hit == null ? new Vector3f() : f(hit.impactPoint()));
            ctx.setOutput("normal", hit == null ? new Vector3f() : new Vector3f(hit.normal()));
            ctx.setOutput("impactNormal", hit == null ? new Vector3f() : new Vector3f(hit.impactNormal()));
            ctx.setOutput("time", hit == null ? 0f : hit.time());
            ctx.setOutput("distance", hit == null ? 0f : (float) hit.distance());
            ctx.setOutput("blocking", hit != null && hit.blocking());
            ctx.setOutput("startPenetrating", hit != null && hit.startPenetrating());
            ctx.setOutput("surface", hit == null ? GameplayTag.NONE : hit.surface());
            ctx.setOutput("bone", hit == null ? "" : hit.bone());
            ctx.setOutput("objectType", hit == null ? "" : hit.objectType());
            ctx.setOutput("traceStart", hit == null ? new Vector3f() : f(hit.traceStart()));
            ctx.setOutput("traceEnd", hit == null ? new Vector3f() : f(hit.traceEnd()));
            ctx.setOutput("blockPos", hit == null ? null : hit.blockPos());
        }

        private static Vector3f f(Vec3 v) {
            return new Vector3f((float) v.x, (float) v.y, (float) v.z);
        }
    }

    /** <b>Everything one overlap says</b>. */
    @NodeAttribute(name = "es_break_overlap_result", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class BreakOverlapResult extends AnnotatedNode {
        @InputPort
        public OverlapResult result;
        @OutputPort
        public Entity actor;
        @OutputPort
        public String part = "";
        @OutputPort
        public boolean isBody;
        @OutputPort
        public boolean isBlock;
        @OutputPort
        public boolean blocking;

        @Override
        public void evaluate(EvalContext ctx) {
            OverlapResult found = ctx.getInput("result", OverlapResult.class, null);
            var owner = found == null || found.volume() == null ? null : found.volume().owner();
            ctx.setOutput("actor", found == null ? null : found.entity());
            ctx.setOutput("part", owner == null ? "" : owner.name());
            ctx.setOutput("isBody", found != null && found.isBody());
            ctx.setOutput("isBlock", found != null && found.isBlock());
            ctx.setOutput("blocking", found != null && found.blocking());
        }
    }

    /** <b>The nearest hit on each entity</b> — one per body, however many of its parts a sweep met. */
    @NodeAttribute(name = "es_first_hit_per_actor", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class FirstHitPerActor extends AnnotatedNode {
        @InputPort
        public List<HitResult> hits;
        @OutputPort
        public List<HitResult> firstHits;

        @Override
        @SuppressWarnings("unchecked")
        public void evaluate(EvalContext ctx) {
            List<HitResult> hits = ctx.getInput("hits", List.class, List.of());
            ctx.setOutput("firstHits", HitResult.firstPerEntity(hits == null ? List.of() : hits));
        }
    }

    /** <b>The entities a list of hits met</b>, once each, in order. */
    @NodeAttribute(name = "es_get_actors_from_hits", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetActorsFromHits extends AnnotatedNode {
        @InputPort
        public List<HitResult> hits;
        @OutputPort
        public List<Entity> actors;

        @Override
        @SuppressWarnings("unchecked")
        public void evaluate(EvalContext ctx) {
            List<HitResult> hits = ctx.getInput("hits", List.class, List.of());
            ctx.setOutput("actors", HitResult.entities(hits == null ? List.of() : hits));
        }
    }
}
