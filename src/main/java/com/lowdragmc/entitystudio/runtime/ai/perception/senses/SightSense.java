package com.lowdragmc.entitystudio.runtime.ai.perception.senses;

import com.lowdragmc.entitystudio.ESServerConfig;
import com.lowdragmc.entitystudio.runtime.ai.perception.AISense;
import com.lowdragmc.entitystudio.runtime.ai.perception.AIStimulus;
import com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionListener;
import com.lowdragmc.entitystudio.runtime.ai.perception.TeamAttitude;
import com.lowdragmc.entitystudio.runtime.ai.perception.Teams;
import com.lowdragmc.entitystudio.runtime.collision.LineOfSight;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Sight</b> (doc 50 §6) — Unreal's {@code UAISense_Sight} ({@code AISense_Sight.cpp}): every listener with it looks,
 * every tick, at the bodies that are sources of it — every living body (Unreal's every pawn) and whatever a
 * {@code perception_stimuli_source} adds.
 *
 * <h2>A look, Unreal's ({@code ComputeVisibility}, {@code :515-586})</h2>
 *
 * <ol>
 *   <li>a body seen, still within the config's auto-success range of where it was last seen, is seen again without
 *       looking;</li>
 *   <li>otherwise it has to be in the listener's cone: within the sight radius — the lose-sight radius, while it is
 *       seen — of a point the backward offset behind the eyes, past the near-clipping radius, and within the
 *       peripheral angle of where the eyes look ({@code CheckIsTargetInSightCone}, 3D);</li>
 *   <li>then it is looked at: by the body itself where a component on it is a {@link SightTarget}, otherwise by
 *       {@link #defaultCanBeSeenFrom}.</li>
 * </ol>
 *
 * <p>Seen, it is told every look, and the listener — told only of changes for sight — hears of it the first time;
 * not seen, it is told as lost only if it was seen. Which bodies a listener looks at at all is its affiliation switches,
 * decided when the two first meet and when the listener refreshes — Unreal's.
 *
 * <h2>The budget</h2>
 *
 * <p>The cone costs nothing; looks do. All listeners together make at most {@code perception.sightTracesPerTick} looks
 * and spend at most {@code sightBudgetMicros} a tick — Unreal's {@code MaxTracesPerTick} and {@code MaxTimeSlicePerTick},
 * the first scaled to the same number a second at twenty ticks. Who looks first is Unreal's score: the ticks since the
 * pair last looked, plus how near the body is (60 within 3 blocks, falling to 10 at the radius). A pair not looked at
 * keeps what it last saw.
 *
 * <p>Ours, not Unreal's: the bodies a listener looks at are found round it — those within its larger radius, from the
 * level's own entity sections, every {@link #GATHER_EVERY} ticks and for a new source at once — where Unreal pairs
 * every listener with every source when they first meet and sorts them all every frame; a world has hundreds of mobs.
 * A body found outside that box is lost, if it was seen, and the pair let go. The cone is checked for every pair every
 * tick, as Unreal does only for the pairs it gets to in its budget: turning away loses a body at once.
 */
public final class SightSense extends AISense {

    public static final String ID = "es:sight";

    /** Unreal's {@code HighImportanceQueryDistanceThreshold}, 300 cm. */
    private static final double HIGH_IMPORTANCE_DISTANCE = 3.0;
    /** Unreal's {@code MaxQueryImportance}. */
    private static final float MAX_QUERY_IMPORTANCE = 60f;
    /** Unreal's {@code SightLimitQueryImportance}. */
    private static final float SIGHT_LIMIT_QUERY_IMPORTANCE = 10f;
    /** How many looks between two reads of the clock — Unreal's {@code MinQueriesPerTimeSliceCheck} is 40. */
    private static final int CLOCK_EVERY = 8;
    /**
     * Ticks between two gatherings of the bodies round a listener — each listener on its own tick of the five, and its
     * first at once: a body coming within reach is paired within a quarter of a second, before it can cross the five
     * blocks the default lose-sight radius has over the sight radius at anything under twenty blocks a second.
     */
    private static final int GATHER_EVERY = 5;

    /** One listener's look at one body — Unreal's {@code FAISightQuery}. */
    private static final class Query {
        final PerceptionListener listener;
        final Entity target;
        boolean allowed;
        boolean lastResult;

        @Nullable
        Vec3 lastSeenLocation;

        long lastLooked;
        long inBoxAt;
        float importance;

        Query(PerceptionListener listener, Entity target) {
            this.listener = listener;
            this.target = target;
        }

        float score(long now) {
            return (now - lastLooked) + importance;
        }
    }

    private final Map<PerceptionListener, Map<Entity, Query>> queries = new IdentityHashMap<>();
    /** The listeners whose bodies round them have been gathered at least once. */
    private final Set<PerceptionListener> gathered = Collections.newSetFromMap(new IdentityHashMap<>());

    private long now;
    private int lastLooks;
    private int lastWaiting;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public NotifyType notifyType() {
        return NotifyType.ON_PERCEPTION_CHANGE;
    }

    @Override
    public boolean autoRegistersAllPawnsAsSources() {
        return true;
    }

    @Override
    public boolean needsForgettingNotification() {
        return true;
    }

    // ---- listeners and sources ----

    /** A listener with sight: looking starts at the next tick, and — {@link #update} answering 0 — goes on every tick. */
    @Override
    public void onNewListener(PerceptionListener listener) {
        queries.computeIfAbsent(listener, any -> new IdentityHashMap<>());
        requestImmediateUpdate();
    }

    /**
     * A new source is paired at once with every listener it is within reach of — Unreal's
     * {@code GenerateQueriesForAllListeners} — rather than at their next gathering.
     */
    @Override
    public void registerSource(Entity source) {
        for (Map.Entry<PerceptionListener, Map<Entity, Query>> each : queries.entrySet()) {
            PerceptionListener listener = each.getKey();
            SightSenseConfig config = listener.config(ID, SightSenseConfig.class);
            if (config != null
                    && listener.body() != null
                    && listener.body() != source
                    && gathered.contains(listener)
                    && reach(listener, config).intersects(source.getBoundingBox())) {
                Query query = each.getValue().computeIfAbsent(source, any -> {
                    Query made = new Query(listener, any);
                    made.allowed = affiliationAllows(listener, any, config);
                    return made;
                });
                query.inBoxAt = now;
            }
        }
        requestImmediateUpdate();
    }

    /** The box round a listener a body has to be in to be looked at: its larger radius, from behind its eyes. */
    private static AABB reach(PerceptionListener listener, SightSenseConfig config) {
        double reach = Math.max(config.sightRadius, config.loseSightRadius) + config.pointOfViewBackwardOffset;
        return new AABB(listener.location(), listener.location()).inflate(reach);
    }

    /**
     * Its team or its senses changed: what it may see is decided again for every body it has met, and whether every
     * listener that has met its body may see it — Unreal's rebuild ({@code OnListenerUpdateImpl}, {@code :908-943}),
     * which re-registers it as a target too (perception review A2).
     */
    @Override
    public void onListenerUpdate(PerceptionListener listener) {
        Entity body = listener.body();
        if (body != null) {
            for (Map.Entry<PerceptionListener, Map<Entity, Query>> each : queries.entrySet()) {
                Query asTarget =
                        each.getKey() == listener ? null : each.getValue().get(body);
                if (asTarget != null) {
                    SightSenseConfig theirs = each.getKey().config(ID, SightSenseConfig.class);
                    asTarget.allowed = theirs != null && affiliationAllows(each.getKey(), body, theirs);
                }
            }
        }
        if (!listener.hasSense(ID)) {
            // ⚠️ dropped without telling anything lost, as Unreal's SetSenseEnabled drops them (AISense_Sight.cpp:1011)
            queries.remove(listener);
            gathered.remove(listener);
            return;
        }
        Map<Entity, Query> mine = queries.computeIfAbsent(listener, any -> new IdentityHashMap<>());
        SightSenseConfig config = listener.config(ID, SightSenseConfig.class);
        for (Query query : mine.values()) {
            query.allowed = config != null && affiliationAllows(listener, query.target, config);
        }
        requestImmediateUpdate();
    }

    @Override
    public void onListenerRemoved(PerceptionListener listener) {
        queries.remove(listener);
        gathered.remove(listener);
    }

    @Override
    public void onListenerForgetsActor(PerceptionListener listener, Entity target) {
        Map<Entity, Query> mine = queries.get(listener);
        Query query = mine == null ? null : mine.get(target);
        if (query != null) {
            query.lastResult = false;
            query.lastSeenLocation = null;
        }
    }

    @Override
    public void onListenerForgetsAll(PerceptionListener listener) {
        Map<Entity, Query> mine = queries.get(listener);
        if (mine != null) {
            for (Query query : mine.values()) {
                query.lastResult = false;
                query.lastSeenLocation = null;
            }
        }
    }

    /** A source no more: everybody seeing it loses it where it was last seen — Unreal's {@code UnregisterSource}. */
    @Override
    public void unregisterSource(Entity source) {
        for (Map<Entity, Query> mine : queries.values()) {
            Query query = mine.remove(source);
            if (query != null && query.lastResult) {
                Vec3 at = query.lastSeenLocation != null ? query.lastSeenLocation : targetLocation(source);
                system.registerStimulus(
                        query.listener, source, AIStimulus.failed(this, at, query.listener.location(), ""));
            }
        }
    }

    // ---- looking ----

    @Override
    protected float update() {
        now++;
        List<Query> toLook = new ArrayList<>();
        for (PerceptionListener listener : system.listeners()) {
            if (!listener.hasSense(ID)) {
                continue;
            }
            SightSenseConfig config = listener.config(ID, SightSenseConfig.class);
            Entity body = listener.body();
            if (config == null || body == null) {
                continue;
            }
            Map<Entity, Query> mine = queries.computeIfAbsent(listener, any -> new IdentityHashMap<>());
            boolean gather = gathered.add(listener) || (now + listener.id()) % GATHER_EVERY == 0;
            if (gather) {
                AABB box = reach(listener, config);
                for (Entity seen : system.level().getEntities(body, box, entity -> system.isSource(entity, ID))) {
                    Query query = mine.get(seen);
                    if (query == null) {
                        query = new Query(listener, seen);
                        query.allowed = affiliationAllows(listener, seen, config);
                        mine.put(seen, query);
                    }
                    query.inBoxAt = now;
                }
            }
            // ⚠️ every pair, every tick: nothing made here but what changes something — a lost or seen stimulus
            Vec3 eyes = listener.location();
            Vec3 look = listener.direction();
            double cos = peripheralCos(config);
            double nearClipSq = Mth.square((double) config.nearClippingRadius);
            for (Iterator<Query> it = mine.values().iterator(); it.hasNext(); ) {
                Query query = it.next();
                Entity target = query.target;
                if (gather && query.inBoxAt != now) {
                    // out of every radius it has: lost if it was seen, and the pair let go
                    if (query.lastResult) {
                        lose(query, targetLocation(target));
                    }
                    it.remove();
                    continue;
                }
                if (!query.allowed) {
                    continue;
                }
                AABB bounds = target.getBoundingBox();
                double x = (bounds.minX + bounds.maxX) * 0.5;
                double y = (bounds.minY + bounds.maxY) * 0.5;
                double z = (bounds.minZ + bounds.maxZ) * 0.5;
                Vec3 lastSeen = query.lastSeenLocation;
                if (config.autoSuccessRangeFromLastSeenLocation >= 0f
                        && lastSeen != null
                        && lastSeen.distanceToSqr(x, y, z)
                                <= Mth.square((double) config.autoSuccessRangeFromLastSeenLocation)) {
                    see(query, null, 1f);
                    continue;
                }
                double radius = (query.lastResult ? config.loseSightRadius : config.sightRadius)
                        + config.pointOfViewBackwardOffset;
                if (!inSightCone(eyes, look, config.pointOfViewBackwardOffset, nearClipSq, cos, radius, x, y, z)) {
                    if (query.lastResult) {
                        lose(query, new Vec3(x, y, z));
                    }
                    continue;
                }
                query.importance = importance(eyes.distanceToSqr(x, y, z), radius * radius);
                toLook.add(query);
            }
        }
        toLook.sort((a, b) -> Float.compare(b.score(now), a.score(now)));
        int traces = 0;
        int maxTraces = ESServerConfig.perceptionSightTracesPerTick();
        long deadline = System.nanoTime() + ESServerConfig.perceptionSightBudgetNanos();
        int looked = 0;
        for (Query query : toLook) {
            if (traces >= maxTraces || looked % CLOCK_EVERY == 0 && looked > 0 && System.nanoTime() > deadline) {
                break;
            }
            looked++;
            query.lastLooked = now;
            SightSenseConfig config = query.listener.config(ID, SightSenseConfig.class);
            double radius = config == null
                    ? 0
                    : (query.lastResult ? config.loseSightRadius : config.sightRadius)
                            + config.pointOfViewBackwardOffset;
            SightTarget.Result result = look(query, radius);
            traces += result.checks();
            if (result.visible()) {
                see(query, result.seenLocation(), result.strength());
            } else {
                lose(query, targetLocation(query.target));
            }
        }
        lastLooks = looked;
        lastWaiting = toLook.size() - looked;
        return 0f;
    }

    private SightTarget.Result look(Query query, double radius) {
        SightTarget.Context context =
                new SightTarget.Context(query.listener.location(), query.listener.body(), query.lastResult);
        SightTarget own = ESEntityRuntime.find(query.target, SightTarget.class);
        return own != null ? own.canBeSeenFrom(context) : defaultCanBeSeenFrom(query.target, context, radius);
    }

    /** Seen: told, and kept as seen — Unreal's {@code UpdateQueryVisibilityStatus} with {@code bIsVisible}. */
    private void see(Query query, @Nullable Vec3 seenLocation, float strength) {
        Vec3 at = seenLocation != null
                ? seenLocation
                : query.lastSeenLocation != null ? query.lastSeenLocation : targetLocation(query.target);
        system.registerStimulus(
                query.listener, query.target, AIStimulus.sensed(this, strength, at, query.listener.location(), ""));
        query.lastResult = true;
        if (seenLocation != null) {
            query.lastSeenLocation = seenLocation;
        }
    }

    /** Not seen: told as lost only if it was seen — Unreal's. */
    private void lose(Query query, Vec3 targetLocation) {
        if (!query.lastResult) {
            return;
        }
        system.registerStimulus(
                query.listener, query.target, AIStimulus.failed(this, targetLocation, query.listener.location(), ""));
        query.lastResult = false;
        query.lastSeenLocation = null;
    }

    private static boolean affiliationAllows(PerceptionListener listener, Entity target, SightSenseConfig config) {
        TeamAttitude attitude = Teams.attitude(listener.body(), target);
        return Teams.detects(attitude, config.detectEnemies, config.detectNeutrals, config.detectFriendlies);
    }

    /** Where a body is for sight: the middle of its box — Unreal's actor location, a character's capsule middle. */
    public static Vec3 targetLocation(Entity target) {
        return target.getBoundingBox().getCenter();
    }

    /**
     * <b>Whether {@code target} is in the cone</b> — Unreal's {@code FAISystem::CheckIsTargetInSightCone}
     * ({@code AIHelpers.cpp:57-78}): from a point {@code backward offset} behind the eyes, no nearer than the near
     * clipping radius and no farther than {@code radius}, and strictly within the peripheral angle.
     */
    private static boolean inSightCone(
            Vec3 eyes,
            Vec3 direction,
            double offset,
            double nearClipSq,
            double cos,
            double radius,
            double targetX,
            double targetY,
            double targetZ) {
        double toX = targetX - (eyes.x - direction.x * offset);
        double toY = targetY - (eyes.y - direction.y * offset);
        double toZ = targetZ - (eyes.z - direction.z * offset);
        double distanceSq = toX * toX + toY * toY + toZ * toZ;
        if (distanceSq > radius * radius || distanceSq < nearClipSq) {
            return false;
        }
        if (distanceSq < 1.0E-8) {
            return true;
        }
        return (toX * direction.x + toY * direction.y + toZ * direction.z) / Math.sqrt(distanceSq) > cos;
    }

    /** The cosine of {@code config}'s peripheral angle, clamped to 0–180°. */
    private static double peripheralCos(SightSenseConfig config) {
        return Math.cos(Math.toRadians(Math.max(0f, Math.min(180f, config.peripheralVisionAngleDegrees))));
    }

    /** Unreal's {@code CalcQueryImportance}, of the square of the distance between the eyes and the body. */
    private static float importance(double distanceSq, double radiusSq) {
        if (distanceSq <= HIGH_IMPORTANCE_DISTANCE * HIGH_IMPORTANCE_DISTANCE) {
            return MAX_QUERY_IMPORTANCE;
        }
        double importance =
                (SIGHT_LIMIT_QUERY_IMPORTANCE - MAX_QUERY_IMPORTANCE) / radiusSq * distanceSq + MAX_QUERY_IMPORTANCE;
        return (float) Math.max(0, Math.min(MAX_QUERY_IMPORTANCE, importance));
    }

    /**
     * <b>Sight's own look</b>, where the body says nothing for itself — Unreal's default trace, with Minecraft's rules
     * for who can be seen: a spectator or a dying body never; a living body only within {@code radius} times vanilla's
     * {@code getVisibilityPercent} of the listener (invisibility, sneaking, the listener's own kind of head worn), two
     * blocks at least, as {@code TargetingConditions} has it; then no block between the eyes and the middle of the body,
     * or failing that its eyes ({@link LineOfSight}). Unreal traces once, to the actor's location; a body behind a wall
     * low enough to see its head over is seen here, as vanilla's eye-to-eye line has it.
     */
    public static SightTarget.Result defaultCanBeSeenFrom(Entity target, SightTarget.Context context, double radius) {
        if (target.isSpectator() || !target.isAlive()) {
            return SightTarget.Result.notVisible(0);
        }
        Vec3 middle = targetLocation(target);
        if (target instanceof LivingEntity living) {
            double reach = Math.max(radius * living.getVisibilityPercent(context.observer()), 2.0);
            if (context.observerLocation().distanceToSqr(middle) > reach * reach) {
                return SightTarget.Result.notVisible(0);
            }
        }
        if (LineOfSight.clear(target.level(), context.observerLocation(), middle)) {
            return new SightTarget.Result(true, middle, 1f, 1);
        }
        Vec3 eyes = target.getEyePosition();
        if (LineOfSight.clear(target.level(), context.observerLocation(), eyes)) {
            return new SightTarget.Result(true, eyes, 1f, 2);
        }
        return SightTarget.Result.notVisible(2);
    }

    @Override
    public String describe() {
        int pairs = 0;
        for (Map<Entity, Query> mine : queries.values()) {
            pairs += mine.size();
        }
        return ID + ": " + queries.size() + " listeners, " + pairs + " pairs, " + lastLooks + " looked last tick, "
                + lastWaiting + " waiting";
    }
}
