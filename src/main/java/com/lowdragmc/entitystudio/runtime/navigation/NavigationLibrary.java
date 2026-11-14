package com.lowdragmc.entitystudio.runtime.navigation;

import com.lowdragmc.entitystudio.core.navigation.NavAgent;
import com.lowdragmc.entitystudio.core.navigation.NavLocation;
import com.lowdragmc.entitystudio.core.navigation.NavPathQuery;
import com.lowdragmc.entitystudio.core.navigation.NavPathSmoother;
import com.lowdragmc.entitystudio.core.navigation.NavPathfinder;
import com.lowdragmc.entitystudio.core.navigation.NavQueryFilter;
import com.lowdragmc.entitystudio.core.navigation.NavQueryFilters;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Navigation, asked from a script — Unreal's {@code UNavigationSystemV1} Blueprint functions (doc 50 §5.11): put a
 * point on the ground, pick a random place, measure or find a path, cast a ray along the ground, have navigation built
 * round something.
 *
 * <p>Each takes a {@code Querier} pin, which Unreal's do not: Unreal's ask its main navigation data, built for one
 * agent size, where one set of cells here serves every body. The querier is the body the question is about — its nav mover's size and
 * what it can do — and left unwired, a humanoid's. A filter left blank is the default one.
 *
 * <p>Server only: navigation is built on the server, and a client asking is answered as Unreal's level with no
 * navigation is — nothing found, the query an error, the ray blocked where it starts.
 */
@ScriptClass(category = "es_ai/es_navigation")
public final class NavigationLibrary {

    /** Unreal's {@code DefaultQueryExtent} across, blocks: 50 cm either way. */
    public static final double DEFAULT_EXTENT_ACROSS = 0.5;
    /** Unreal's {@code DefaultQueryExtent} up and down, blocks: 250 cm. */
    public static final double DEFAULT_EXTENT_UP = 2.5;

    /**
     * The place nearest a point, and whether there is one.
     *
     * @param projectedLocation where a body would stand; the point asked about when there is none
     * @param found             whether there is one
     */
    @ScriptStruct
    public record ProjectedPoint(@ScriptProperty Vector3f projectedLocation, @ScriptProperty boolean found) {}

    /**
     * A random place, and whether one was found.
     *
     * @param randomLocation the place; the origin when none was found
     * @param found          whether one was
     */
    @ScriptStruct
    public record RandomPoint(@ScriptProperty Vector3f randomLocation, @ScriptProperty boolean found) {}

    /**
     * Where a ray along the ground stopped, and whether it was stopped.
     *
     * @param hitLocation where it stopped; its end when nothing stopped it
     * @param hit         whether something stopped it
     */
    @ScriptStruct
    public record RaycastHit(@ScriptProperty Vector3f hitLocation, @ScriptProperty boolean hit) {}

    /**
     * How long a path is, and how the query went.
     *
     * @param pathLength blocks along it; to as near as it gets, for one that stops short
     * @param result     Success all the way, Fail stopping short, Error with nothing to ask
     */
    @ScriptStruct
    public record PathLength(@ScriptProperty double pathLength, @ScriptProperty NavigationQueryResult result) {}

    /**
     * What a path costs, and how the query went.
     *
     * @param pathCost the time to walk it in ticks, times what the ground and the moves on it cost
     * @param result   Success all the way, Fail stopping short, Error with nothing to ask
     */
    @ScriptStruct
    public record PathCost(@ScriptProperty double pathCost, @ScriptProperty NavigationQueryResult result) {}

    private NavigationLibrary() {}

    // ---- where things are ----

    /**
     * The place nearest {@code point} a body can stand: within {@code queryExtent} of it, the body's middle on the
     * ground there. Not found, Found is false and {@code point} itself is given back.
     *
     * @param point       where to look round
     * @param filterClass which ground counts; blank for the default filter
     * @param queryExtent how far to look, half across and up / down in blocks; zero for the default, half a block
     *                    across and two and a half up and down
     * @param querier     whose size and abilities; unwired, a humanoid's
     * @implNote Unreal's {@code Project Point to Navigation}, whose default extent is its {@code DefaultQueryExtent}.
     *           Its projection that finds nothing gives back zero, and with no navigation system the point given; here
     *           both give back the point, as Get Random Reachable Point in Radius gives back its origin: zero is a
     *           real place in a level, and a script that forgets to check Found would send a body there.
     */
    @ScriptCallable(
            pure = true,
            keywords = {"project", "nearest", "ground"})
    @ScriptPin(split = true)
    public static ProjectedPoint projectPointToNavigation(
            ScriptContext run,
            Vector3fc point,
            @ScriptPin(kind = "nav_filter") String filterClass,
            Vector3fc queryExtent,
            @Nullable Entity querier) {
        NavigationSystem system = systemOf(run);
        if (system == null) {
            return new ProjectedPoint(new Vector3f(point), false);
        }
        boolean zero = queryExtent.x() == 0f && queryExtent.y() == 0f && queryExtent.z() == 0f;
        double across = zero ? DEFAULT_EXTENT_ACROSS : Math.max(queryExtent.x(), queryExtent.z());
        double up = zero ? DEFAULT_EXTENT_UP : queryExtent.y();
        NavLocation at = system.projectPoint(agentOf(querier), filterOf(filterClass), vec(point), across, up);
        return at == null
                ? new ProjectedPoint(new Vector3f(point), false)
                : new ProjectedPoint(new Vector3f((float) at.x(), (float) at.y(), (float) at.z()), true);
    }

    /**
     * A random place a body can walk to from {@code origin}, at most {@code radius} blocks from it (measured flat for a
     * body on the ground). Not found, {@code origin} is given back. A call rather than a pure node: read twice, a pure
     * one would be asked twice, and its place and its yes need not agree.
     *
     * @param origin      where to walk from
     * @param radius      how far from origin, blocks
     * @param filterClass which ground counts; blank for the default filter
     * @param querier     whose size and abilities; unwired, a humanoid's
     * @implNote Unreal's {@code Get Random Reachable Point in Radius}, which is {@code BlueprintPure}; made a call here
     *           (doc 50 §5.11 deviation 5).
     */
    @ScriptCallable(keywords = {"random", "wander", "reachable"})
    @ScriptPin(split = true)
    public static RandomPoint getRandomReachablePointInRadius(
            ScriptContext run,
            Vector3fc origin,
            float radius,
            @ScriptPin(kind = "nav_filter") String filterClass,
            @Nullable Entity querier) {
        NavigationSystem system = systemOf(run);
        if (system == null || radius < 0f) {
            return new RandomPoint(new Vector3f(origin), false);
        }
        NavLocation at = system.randomReachablePoint(
                agentOf(querier), filterOf(filterClass), vec(origin), radius, ThreadLocalRandom.current());
        return at == null
                ? new RandomPoint(new Vector3f(origin), false)
                : new RandomPoint(new Vector3f((float) at.x(), (float) at.y(), (float) at.z()), true);
    }

    /**
     * A random place on the ground within {@code radius} blocks of {@code origin}, reachable from it or not. Not found,
     * {@code origin} is given back.
     *
     * @param origin      the middle of where to pick
     * @param radius      how far across, blocks
     * @param filterClass which ground counts; blank for the default filter
     * @param querier     whose size and abilities; unwired, a humanoid's
     * @implNote Unreal's {@code Get Random Location in Navigable Radius}.
     */
    @ScriptCallable(keywords = {"random", "navigable"})
    @ScriptPin(split = true)
    public static RandomPoint getRandomLocationInNavigableRadius(
            ScriptContext run,
            Vector3fc origin,
            float radius,
            @ScriptPin(kind = "nav_filter") String filterClass,
            @Nullable Entity querier) {
        NavigationSystem system = systemOf(run);
        if (system == null || radius < 0f) {
            return new RandomPoint(new Vector3f(origin), false);
        }
        NavLocation at = system.randomPointInNavigableRadius(
                agentOf(querier), filterOf(filterClass), vec(origin), radius, ThreadLocalRandom.current());
        return at == null
                ? new RandomPoint(new Vector3f(origin), false)
                : new RandomPoint(new Vector3f((float) at.x(), (float) at.y(), (float) at.z()), true);
    }

    // ---- paths ----

    /**
     * How long the way from {@code pathStart} to {@code pathEnd} is, blocks: Success for a way all the way; Fail with the
     * length of as near as it gets for one that stops short; Error with nothing to ask.
     *
     * @param pathStart   where from
     * @param pathEnd     where to
     * @param filterClass which ground counts; blank for the default filter
     * @param querier     whose size and abilities; unwired, a humanoid's
     * @implNote Unreal's {@code Get Path Length}.
     */
    @ScriptCallable(pure = true)
    @ScriptPin(split = true)
    public static PathLength getPathLength(
            ScriptContext run,
            Vector3fc pathStart,
            Vector3fc pathEnd,
            @ScriptPin(kind = "nav_filter") String filterClass,
            @Nullable Entity querier) {
        NavPathfinder.Result found = search(run, pathStart, pathEnd, filterClass, querier);
        if (found == null) {
            return new PathLength(0.0, NavigationQueryResult.ERROR);
        }
        return found.path() == null
                ? new PathLength(0.0, NavigationQueryResult.FAIL)
                : new PathLength(found.path().length(), resultOf(found));
    }

    /**
     * What the way from {@code pathStart} to {@code pathEnd} costs — the time to walk it in ticks, times what the ground
     * and the moves on it cost — answered as {@link #getPathLength} is.
     *
     * @param pathStart   where from
     * @param pathEnd     where to
     * @param filterClass which ground counts, and what it costs; blank for the default filter
     * @param querier     whose size and abilities; unwired, a humanoid's
     * @implNote Unreal's {@code Get Path Cost}.
     */
    @ScriptCallable(pure = true)
    @ScriptPin(split = true)
    public static PathCost getPathCost(
            ScriptContext run,
            Vector3fc pathStart,
            Vector3fc pathEnd,
            @ScriptPin(kind = "nav_filter") String filterClass,
            @Nullable Entity querier) {
        NavPathfinder.Result found = search(run, pathStart, pathEnd, filterClass, querier);
        if (found == null) {
            return new PathCost(0.0, NavigationQueryResult.ERROR);
        }
        return found.path() == null
                ? new PathCost(0.0, NavigationQueryResult.FAIL)
                : new PathCost(found.path().cost(), resultOf(found));
    }

    /**
     * A path from {@code pathStart} to {@code pathEnd}, found now. Found again when the ground under it changes (see
     * {@link NavigationPath}); not valid, rather than none, when there is no way; none on a client.
     *
     * @param pathStart          where from
     * @param pathEnd            where to
     * @param pathfindingContext whose size and abilities; unwired, a humanoid's
     * @param filterClass        which ground counts, and what it costs; blank for the default filter
     * @implNote Unreal's {@code Find Path to Location Synchronously}.
     */
    @ScriptCallable(keywords = {"find path", "path"})
    @Nullable
    public static NavigationPath findPathToLocationSynchronously(
            ScriptContext run,
            Vector3fc pathStart,
            Vector3fc pathEnd,
            @Nullable Entity pathfindingContext,
            @ScriptPin(kind = "nav_filter") String filterClass) {
        NavigationSystem system = systemOf(run);
        if (system == null) {
            return null;
        }
        return NavigationPath.find(
                system, agentOf(pathfindingContext), filterOf(filterClass), vec(pathStart), vec(pathEnd), null, 0.0);
    }

    /**
     * A path from {@code pathStart} to a body, found now: found again, as well, whenever the body has gone more than
     * {@code tetherDistance} blocks from where it ended. None without a body, or on a client.
     *
     * @param pathStart          where from
     * @param goalActor          the body to go to
     * @param tetherDistance     how far it may go before the path is found again, blocks
     * @param pathfindingContext whose size and abilities; unwired, a humanoid's
     * @param filterClass        which ground counts, and what it costs; blank for the default filter
     * @implNote Unreal's {@code Find Path to Actor Synchronously}.
     */
    @ScriptCallable(keywords = {"find path", "path", "chase"})
    @Nullable
    public static NavigationPath findPathToActorSynchronously(
            ScriptContext run,
            Vector3fc pathStart,
            @Nullable Entity goalActor,
            @ScriptPin(defaultValue = "0.5") float tetherDistance,
            @Nullable Entity pathfindingContext,
            @ScriptPin(kind = "nav_filter") String filterClass) {
        NavigationSystem system = systemOf(run);
        if (system == null || goalActor == null || goalActor.level() != system.level()) {
            return null;
        }
        return NavigationPath.find(
                system,
                agentOf(pathfindingContext),
                filterOf(filterClass),
                vec(pathStart),
                null,
                goalActor,
                Math.max(0f, tetherDistance));
    }

    /**
     * Whether a body walks straight from {@code rayStart} to {@code rayEnd} along the ground: Hit when something stops
     * it, with where; not, with the end. With no navigation here, hit where it starts.
     *
     * @param rayStart    where from — its height put on the ground under it
     * @param rayEnd      where to
     * @param filterClass which ground counts; blank for the default filter
     * @param querier     whose size and abilities; unwired, a humanoid's
     * @implNote Unreal's {@code Navigation Raycast}, which also hits where it starts with no navigation.
     */
    @ScriptCallable(keywords = {"raycast", "line of walk", "straight"})
    @ScriptPin(split = true)
    public static RaycastHit navigationRaycast(
            ScriptContext run,
            Vector3fc rayStart,
            Vector3fc rayEnd,
            @ScriptPin(kind = "nav_filter") String filterClass,
            @Nullable Entity querier) {
        NavigationSystem system = systemOf(run);
        if (system == null) {
            return new RaycastHit(new Vector3f(rayStart), true);
        }
        NavPathSmoother.Raycast ray =
                system.raycast(agentOf(querier), filterOf(filterClass), vec(rayStart), vec(rayEnd));
        return ray.hit()
                ? new RaycastHit(new Vector3f((float) ray.x(), (float) ray.y(), (float) ray.z()), true)
                : new RaycastHit(new Vector3f(rayEnd), false);
    }

    // ---- building ----

    /**
     * Whether navigation here is being built — something changed, or something new is wanted, and is not built yet, the
     * region graph's coarser levels included: until they are, a long way may be found only in part. False on a client,
     * which builds none.
     *
     * @implNote Unreal's {@code Is Navigation Being Built}.
     */
    @ScriptCallable(pure = true)
    public static boolean isNavigationBeingBuilt(ScriptContext run) {
        NavigationSystem system = systemOf(run);
        // the coarser levels too: false is the answers being final, and a long search's corridor comes from them
        return system != null && !system.isHierarchySettled();
    }

    /**
     * Whether navigation here is being built, the same as Is Navigation Being Built: nothing here holds a build back, so
     * the two are one.
     *
     * @implNote Unreal's {@code Is Navigation Being Built Or Locked}.
     */
    @ScriptCallable(pure = true)
    public static boolean isNavigationBeingBuiltOrLocked(ScriptContext run) {
        return isNavigationBeingBuilt(run);
    }

    /**
     * Has navigation built round {@code invoker}, wherever it goes in its level, within {@code tileGenerationRadius}
     * blocks, and kept within {@code tileRemovalRadius}: a player, a spawner, anything that is not an AI following a path
     * (those build round themselves). In the body's own level. Again for the same body, its radii change. Gone from that
     * level — removed, or through a portal — the body is forgotten there: registered again where it went, if it is to be
     * (a player's own tree is built again there, and its scripts begin again).
     *
     * @param invoker              the body
     * @param tileGenerationRadius within this many blocks, built
     * @param tileRemovalRadius    beyond this many from every invoker, let go of
     * @implNote Unreal's {@code Register Navigation Invoker}, which asks the body's world.
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public static void registerNavigationInvoker(
            @Nullable Entity invoker,
            @ScriptPin(defaultValue = "30") float tileGenerationRadius,
            @ScriptPin(defaultValue = "50") float tileRemovalRadius) {
        if (invoker != null && invoker.level() instanceof ServerLevel level) {
            NavigationSystem.of(level).registerInvoker(invoker, tileGenerationRadius, tileRemovalRadius);
        }
    }

    /**
     * No more building round {@code invoker} for its sake, in the body's own level.
     *
     * @param invoker the body Register Navigation Invoker was given
     * @implNote Unreal's {@code Unregister Navigation Invoker}.
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public static void unregisterNavigationInvoker(@Nullable Entity invoker) {
        if (invoker != null && invoker.level() instanceof ServerLevel level) {
            NavigationSystem.of(level).unregisterInvoker(invoker);
        }
    }

    // ---- shared ----

    /** The body a question is about: its nav mover's agent, or a humanoid's. */
    public static NavAgent agentOf(@Nullable Entity querier) {
        NavMoverComponent mover = querier == null ? null : ESEntityRuntime.find(querier, NavMoverComponent.class);
        NavAgent agent = mover == null ? null : mover.agent();
        return agent == null ? NavAgent.HUMANOID : agent;
    }

    /** The filter named {@code id}; the default one for blank, or for an id nobody registered. */
    public static NavQueryFilter filterOf(@Nullable String id) {
        return NavQueryFilters.byIdOrDefault(id == null ? "" : id);
    }

    @Nullable
    private static NavigationSystem systemOf(ScriptContext run) {
        return run.level() instanceof ServerLevel server ? NavigationSystem.of(server) : null;
    }

    @Nullable
    private static NavPathfinder.Result search(
            ScriptContext run, Vector3fc from, Vector3fc to, String filterClass, @Nullable Entity querier) {
        NavigationSystem system = systemOf(run);
        if (system == null) {
            return null;
        }
        return system.findPathSync(
                NavPathQuery.of(agentOf(querier), from.x(), from.y(), from.z(), to.x(), to.y(), to.z())
                        .withFilter(filterOf(filterClass)));
    }

    private static NavigationQueryResult resultOf(NavPathfinder.Result found) {
        return found.path() != null && !found.path().isPartial()
                ? NavigationQueryResult.SUCCESS
                : NavigationQueryResult.FAIL;
    }

    private static Vec3 vec(Vector3fc v) {
        return new Vec3(v.x(), v.y(), v.z());
    }
}
