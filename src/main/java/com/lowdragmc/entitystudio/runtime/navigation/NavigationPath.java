package com.lowdragmc.entitystudio.runtime.navigation;

import com.lowdragmc.entitystudio.core.navigation.NavAgent;
import com.lowdragmc.entitystudio.core.navigation.NavPath;
import com.lowdragmc.entitystudio.core.navigation.NavPathQuery;
import com.lowdragmc.entitystudio.core.navigation.NavPathfinder;
import com.lowdragmc.entitystudio.core.navigation.NavQueryFilter;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollower;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingStatus;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.runtime.debug.DebugDraw;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.event.ESEventLocators;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * A path a script holds — Unreal's {@code UNavigationPath} (doc 50 §5.11): what Find Path to Location / to Actor
 * Synchronously hand back, and Get Current Path. Its points, how long and how dear it is, whether it stops short of its
 * goal, and whether it is valid — found, more than one point, and still what a search would find on what is built, as
 * {@code FNavigationPath::IsValid}.
 *
 * <p>Found again when the ground changes, as Unreal's is by default ({@code FNavigationPath}'s
 * {@code bDoAutoUpdateOnInvalidation}): the level's navigation looks at it every half second. A section it was found on
 * built again since, and it says {@link NavPathEvent#INVALIDATED} — not valid now — and is found again on a worker,
 * from where it started to where it went, saying {@link NavPathEvent#UPDATED_DUE_TO_NAVIGATION_CHANGED} with the new
 * way or {@link NavPathEvent#RE_PATH_FAILED}. Recalculation switched off ({@link #enableRecalculationOnInvalidation}),
 * a changed ground only leaves it not valid. One found to a body is found again, recalculation or not, once the body
 * has gone further than its tether from where it was when the path was last found — Unreal's
 * {@code GoalActorLastLocation}, looked at every {@code ObservedPathsTickInterval}, half a second —
 * {@link NavPathEvent#UPDATED_DUE_TO_GOAL_MOVED}. Found again to a body gone, it goes to where that body was when it
 * was last found, as Unreal's repath query keeps its end when there is no goal actor ({@code FPathFindingQuery}'s
 * path-to-recalculate constructor).
 *
 * <p>Get Current Path's: Unreal's shares the very path the move follows
 * ({@code UAIBlueprintHelperLibrary::GetCurrentPath}), and so does this one, as long as the move goes on: path
 * following finds it again — as the ground changes, as the goal walks off — and it is told each time, and says so;
 * switching its recalculation switches the move's ({@code UNavigationPath::EnableRecalculationOnInvalidation} sets it
 * on the shared path), off ending the move once its ground changes, as Unreal's path following does with a path not
 * valid and not to be found again ({@code UPathFollowingComponent::UpdatePathSegment}). Once the move is over the path
 * is its own: what it last was, looked after as any — found again from where the body stands then, Unreal's source
 * actor, to its goal body within a block's tether, recalculated as the move was (on, as
 * {@code AAIController::FindPathForMoveRequest} sets it, unless a script switched it off); and if the move was finding
 * it again when it ended, the path finds it again itself. Path following says what happened to its way also when it
 * found it again for the body leaving it — {@link NavPathEvent#CUSTOM}, a reason Unreal's has no name for, its body
 * never doing that.
 *
 * <p>Not as Unreal's: it says what happened after it has changed, so a handler reads the new way (Unreal's
 * {@code UNavigationPath::OnPathEvent} says it first, and its handlers read the old points) — and, told by path
 * following, at the navigation's next tick rather than from inside the body's move; switching recalculation works on a
 * path not valid as well (Unreal's ignores it there); and Is String Pulled is true, every way here having been
 * straightened (Unreal's is a stub that says false).
 *
 * <p>Held weakly — by the level's navigation, and Get Current Path's by its move too: a path nothing else refers to any
 * more is forgotten, and its recalculation with it. Server only.
 *
 * <p>An {@link ESTarget} of no object, so that a wire from it goes into Bind Event's Target — Unreal's
 * {@code Bind Event to Path Updated Notifier} on the path — and binds to it: {@code BoundEvents.sourcesOf} takes a
 * target that is the event's source as the source. It is the target of nothing else.
 */
@ScriptClass(category = "es_ai/es_navigation")
public final class NavigationPath implements ESTarget {

    /** What a change of a path hands over — Unreal's {@code FOnNavigationPathUpdated}. */
    public record PathUpdate(NavigationPath affectedPath, NavPathEvent pathEvent) {}

    /**
     * The path changed — Unreal's {@code PathUpdatedNotifier}. A path a script holds is no object of a tree: Bind Event
     * it to the path.
     */
    public static final ESEvent<NavigationPath, PathUpdate> ON_PATH_UPDATED = ESEvent.builder(
                    "entitystudio:navigation_path/path_updated",
                    "es.event.navigation_path.path_updated",
                    NavigationPath.class,
                    PathUpdate.class)
            .docs("es.event.navigation_path.path_updated")
            .category("es.event.category.navigation")
            .providedBy("es.event.provider.navigation_path")
            .side(ESEvent.Side.SERVER)
            .delegate(path -> path.updated)
            .locator(ESEventLocators.single(listener -> null, "es.event.locator.bound_path"))
            .param("affectedPath", NavigationPath.class, "es.event.param.affected_path", PathUpdate::affectedPath)
            .param("pathEvent", NavPathEvent.class, "es.event.param.path_event", PathUpdate::pathEvent)
            .build();

    /** Unreal's {@code FColor::White}: a path's colour when none is given. */
    public static final int WHITE = 0xFFFFFFFF;

    private final transient MulticastDelegate<PathUpdate> updated = new MulticastDelegate<>();

    @Nullable
    private final NavigationSystem system;

    @Nullable
    private final NavAgent agent;

    @Nullable
    private final NavQueryFilter filter;

    @Nullable
    private final Vec3 start;

    @Nullable
    private final Vec3 end;

    @Nullable
    private final Entity goalActor;

    private final double tether;
    /** Unreal's source actor: found again from where it stands then, rather than from {@link #start}. */
    @Nullable
    private final Entity startActor;

    @Nullable
    private NavPath path;

    private boolean upToDate = true;
    private boolean recalculate = true;
    private NavigationOptionFlag recalculateFlag = NavigationOptionFlag.DEFAULT;
    private boolean drawDebug;
    private int debugColor = WHITE;

    @Nullable
    private Vec3 goalWhenFound;

    private long queryId = NavigationSystem.INVALID_QUERY;
    /** Get Current Path's: the path following whose move's path this is, and the move — until the move ends. */
    @Nullable
    private PathFollowingComponent following;

    private long move = PathFollower.INVALID_REQUEST;
    /**
     * Told it is out of date and to be found again, and not yet told it was — Unreal's {@code bWaitingForRepath}, set
     * in {@code FNavigationPath::Invalidate}: a move that ends meanwhile leaves the finding to the path.
     */
    private boolean waitingForRepath;
    /** What path following told it, said at the navigation's next tick. */
    private final List<NavPathEvent> toSay = new ArrayList<>();
    /** How path following tells it — held by it weakly, and by this path. */
    private final PathFollowingComponent.PathObserver observer = new PathFollowingComponent.PathObserver() {
        @Override
        public void onPathEvent(NavPathEvent event, @Nullable NavPath now) {
            heard(event, now);
        }

        @Override
        public void onMoveEnded() {
            ownFromHere();
        }
    };

    private NavigationPath(
            @Nullable NavigationSystem system,
            @Nullable NavAgent agent,
            @Nullable NavQueryFilter filter,
            @Nullable Vec3 start,
            @Nullable Vec3 end,
            @Nullable Entity goalActor,
            double tether,
            @Nullable Entity startActor,
            @Nullable NavPath path) {
        this.system = system;
        this.agent = agent;
        this.filter = filter;
        this.start = start;
        this.end = end;
        this.goalActor = goalActor;
        this.tether = tether;
        this.startActor = startActor;
        this.path = path;
        this.goalWhenFound = goalActor == null ? null : goalActor.position();
    }

    /**
     * A path found now, from {@code start} to {@code end} — or to {@code goalActor}, wherever it goes, found
     * again once it has gone more than {@code tether} blocks — and looked after by {@code system} from then on. Not
     * valid, rather than null, when there is no way.
     */
    public static NavigationPath find(
            NavigationSystem system,
            NavAgent agent,
            NavQueryFilter filter,
            Vec3 start,
            @Nullable Vec3 end,
            @Nullable Entity goalActor,
            double tether) {
        Vec3 goal = goalActor == null ? end : goalActor.position();
        NavPathfinder.Result found = system.findPathSync(query(agent, filter, start, goal));
        NavigationPath made =
                new NavigationPath(system, agent, filter, start, end, goalActor, tether, null, found.path());
        system.observe(made);
        return made;
    }

    /**
     * The path the move under way follows, shared — Get Current Path's: told how path following finds it again
     * until the move ends, its own from then. Null while no move is under way, or while one waits for its first path.
     */
    @Nullable
    public static NavigationPath following(PathFollowingComponent following, NavigationSystem system) {
        NavPath now = following.status() == PathFollowingStatus.IDLE || !following.isFollowingOwnPath()
                ? null
                : following.path();
        MoveRequest request = following.currentRequest();
        Entity body = following.hostEntity();
        if (now == null || request == null || body == null) {
            return null;
        }
        Entity goalBody = request.goalActor();
        NavigationPath shared = new NavigationPath(
                system,
                following.agent(),
                following.filter(),
                body.position(),
                goalBody == null ? request.goalLocation() : null,
                goalBody,
                PathFollowingComponent.GOAL_TETHER,
                body,
                now);
        shared.upToDate = system.isUpToDate(now);
        shared.recalculate = following.recalculatesOnInvalidation();
        // out of date already: path following said so before this was made, or will — waiting for its finding, as
        // Unreal's flag on the one shared path says to every holder of it
        shared.waitingForRepath = !shared.upToDate && shared.recalculate;
        shared.following = following;
        shared.move = following.currentRequestId();
        following.addPathObserver(shared.move, shared.observer);
        system.observe(shared);
        return shared;
    }

    private static NavPathQuery query(NavAgent agent, NavQueryFilter filter, Vec3 from, Vec3 to) {
        return NavPathQuery.of(agent, from.x, from.y, from.z, to.x, to.y, to.z).withFilter(filter);
    }

    // ---- what a script reads ----

    /** Its points, the way's corners in order, where the body's feet go — empty for no way. */
    @ScriptProperty
    public List<Vector3f> pathPoints() {
        NavPath at = path;
        if (at == null) {
            return List.of();
        }
        List<Vector3f> points = new ArrayList<>(at.size());
        for (int i = 0; i < at.size(); i++) {
            points.add(new Vector3f((float) at.x(i), (float) at.y(i), (float) at.z(i)));
        }
        return points;
    }

    /**
     * What it was last told about recalculating: Default until told.
     *
     * @implNote Unreal's {@code RecalculateOnInvalidation}.
     */
    @ScriptProperty
    public NavigationOptionFlag recalculateOnInvalidation() {
        return recalculateFlag;
    }

    /**
     * Whether it is a way to use — found, more than one point, and still what a search would find on what is built.
     *
     * @implNote Unreal's {@code IsValid}.
     */
    @ScriptCallable(pure = true)
    public boolean isValid() {
        return path != null && path.size() > 1 && upToDate;
    }

    /**
     * Whether it stops short of its goal, as near as it could get.
     *
     * @implNote Unreal's {@code IsPartial}.
     */
    @ScriptCallable(pure = true)
    public boolean isPartial() {
        return path != null && path.isPartial();
    }

    /**
     * Whether its corners were cut where a body walks straight — always so here.
     *
     * @implNote Unreal's {@code IsStringPulled}.
     */
    @ScriptCallable(pure = true)
    public boolean isStringPulled() {
        return path != null;
    }

    /**
     * How long it is, blocks along its points — −1 when it is not valid.
     *
     * @implNote Unreal's {@code GetPathLength}.
     */
    @ScriptCallable(pure = true)
    public double getPathLength() {
        return isValid() ? path.length() : -1.0;
    }

    /**
     * How much of it is left from {@code position}, blocks: from there to point {@code nextPathPointIndex}, then along
     * the rest — −1 when it is not valid, 0 past its last point.
     *
     * @param position           where along it the body is
     * @param nextPathPointIndex the point it is walking to
     * @implNote Unreal's {@code GetLengthFromPosition}.
     */
    @ScriptCallable(pure = true)
    public double getLengthFromPosition(Vector3fc position, int nextPathPointIndex) {
        if (!isValid()) {
            return -1.0;
        }
        NavPath at = path;
        if (nextPathPointIndex < 0 || nextPathPointIndex >= at.size()) {
            return 0.0;
        }
        double length = Math.sqrt(sq(at.x(nextPathPointIndex) - position.x())
                + sq(at.y(nextPathPointIndex) - position.y())
                + sq(at.z(nextPathPointIndex) - position.z()));
        for (int i = nextPathPointIndex + 1; i < at.size(); i++) {
            length += Math.sqrt(sq(at.x(i) - at.x(i - 1)) + sq(at.y(i) - at.y(i - 1)) + sq(at.z(i) - at.z(i - 1)));
        }
        return length;
    }

    /**
     * What it costs, as the search priced it — the time to walk it in ticks, times what the ground and the moves cost —
     * −1 when it is not valid.
     *
     * @implNote Unreal's {@code GetPathCost}.
     */
    @ScriptCallable(pure = true)
    public double getPathCost() {
        return isValid() ? path.cost() : -1.0;
    }

    /**
     * One line about it: "Invalid path", or its points and what is off about it.
     *
     * @implNote Unreal's {@code GetDebugString}.
     */
    @ScriptCallable(pure = true)
    public String getDebugString() {
        if (path == null) {
            return "Invalid path";
        }
        return String.format(
                Locale.ROOT,
                "Path: points %d%s%s",
                path.size(),
                path.isPartial() ? ", partial" : "",
                upToDate ? "" : ", OUT OF DATE!");
    }

    // ---- what a script changes ----

    /**
     * Draws it into the level while on, in {@code pathColor}. Seen in a game the player hosts, as every debug drawing
     * here is.
     *
     * @param shouldDrawDebugData on or off
     * @param pathColor           its colour
     * @implNote Unreal's {@code EnableDebugDrawing}.
     */
    @ScriptCallable
    public void enableDebugDrawing(
            boolean shouldDrawDebugData, @ScriptPin(kind = "color", defaultValue = "0xFFFFFFFF") int pathColor) {
        this.drawDebug = shouldDrawDebugData;
        this.debugColor = pathColor;
    }

    /**
     * Whether it is found again when the ground under it changes. Default leaves it as it is. On Get Current Path's
     * while the move goes on, the move's: off, the move ends once the ground under its way changes.
     *
     * @param doRecalculation yes, no, or as it is
     * @implNote Unreal's {@code EnableRecalculationOnInvalidation}; its move ends the same way with it off.
     */
    @ScriptCallable
    public void enableRecalculationOnInvalidation(NavigationOptionFlag doRecalculation) {
        recalculateFlag = doRecalculation;
        if (system == null || doRecalculation == NavigationOptionFlag.DEFAULT) {
            return;
        }
        recalculate = doRecalculation == NavigationOptionFlag.ENABLE;
        if (following != null) {
            following.setRecalculateOnInvalidation(move, recalculate);
            return;
        }
        if (recalculate && !upToDate && queryId == NavigationSystem.INVALID_QUERY && path != null) {
            // changed while it was off: found again now — Unreal's only sets the flag, and on a path not valid not even
            // that, leaving it not valid for good (§5.11 deviation)
            findAgain(NavPathEvent.UPDATED_DUE_TO_NAVIGATION_CHANGED);
        }
    }

    // ---- Java ----

    /** A path is no object of a tree. */
    @Override
    @Nullable
    public ESObject targetObject() {
        return null;
    }

    /** The way, as the search found it; null for none. */
    @Nullable
    public NavPath path() {
        return path;
    }

    /** The delegate Path Updated is: Java listens here. */
    public MulticastDelegate<PathUpdate> onPathUpdated() {
        return updated;
    }

    /** Whether it is Get Current Path's and the move it shares goes on. */
    public boolean isShared() {
        return following != null;
    }

    /**
     * Path following told it how the move's way changed: taken in now, said at the navigation's next tick. Nothing
     * once the move is over — told by an observer that ended it, a later one is told of a move that is not this
     * path's any more.
     */
    private void heard(NavPathEvent event, @Nullable NavPath now) {
        if (following == null) {
            return;
        }
        switch (event) {
            case INVALIDATED -> {
                upToDate = false;
                waitingForRepath = following.recalculatesOnInvalidation();
            }
            case RE_PATH_FAILED -> {
                upToDate = false;
                waitingForRepath = false;
            }
            default -> {
                if (now != null) {
                    path = now;
                    upToDate = true;
                    waitingForRepath = false;
                    goalWhenFound = goalActor == null ? null : goalActor.position();
                }
            }
        }
        toSay.add(event);
    }

    /**
     * The move is over: the way is this path's own from here, recalculated as the move's was. One the move was finding
     * again is found again by the path itself — as Unreal's, whose finding is the path's, not its follower's
     * ({@code FNavigationPath::Invalidate} requests the repath itself).
     */
    private void ownFromHere() {
        if (following != null) {
            recalculate = following.recalculatesOnInvalidation();
        }
        following = null;
        move = PathFollower.INVALID_REQUEST;
        if (waitingForRepath && recalculate && queryId == NavigationSystem.INVALID_QUERY) {
            findAgain(NavPathEvent.UPDATED_DUE_TO_NAVIGATION_CHANGED);
        }
        waitingForRepath = false;
    }

    /** Says what path following told it since the last tick. Server thread. */
    void tell() {
        if (toSay.isEmpty()) {
            return;
        }
        List<NavPathEvent> said = List.copyOf(toSay);
        toSay.clear();
        for (NavPathEvent event : said) {
            say(event);
        }
    }

    /** Draws it, if it is to be drawn — every tick, for that tick. Server thread. */
    void draw() {
        NavPath at = path;
        if (!drawDebug || at == null || system == null) {
            return;
        }
        for (int i = 1; i < at.size(); i++) {
            DebugDraw.line(
                    system.level(),
                    new Vec3(at.x(i - 1), at.y(i - 1) + 0.05, at.z(i - 1)),
                    new Vec3(at.x(i), at.y(i) + 0.05, at.z(i)),
                    debugColor,
                    false,
                    0f);
        }
    }

    /**
     * Looks at what may have changed — Unreal's path observation, every half second: the ground under it, and the body
     * it goes to. Server thread. One a move shares is looked after by its path following.
     */
    void observe() {
        if (system == null || following != null || queryId != NavigationSystem.INVALID_QUERY) {
            return;
        }
        if (goalActor != null
                && !goalActor.isRemoved()
                && goalWhenFound != null
                && goalActor.position().distanceToSqr(goalWhenFound) > tether * tether) {
            findAgain(NavPathEvent.UPDATED_DUE_TO_GOAL_MOVED);
            return;
        }
        if (path != null && upToDate && !system.isUpToDate(path)) {
            upToDate = false;
            say(NavPathEvent.INVALIDATED);
            if (recalculate && queryId == NavigationSystem.INVALID_QUERY) {
                findAgain(NavPathEvent.UPDATED_DUE_TO_NAVIGATION_CHANGED);
            }
        }
    }

    private void findAgain(NavPathEvent onFound) {
        Vec3 from = startActor != null && !startActor.isRemoved() ? startActor.position() : start;
        Vec3 goal =
                goalActor != null && !goalActor.isRemoved() ? goalActor.position() : end != null ? end : goalWhenFound;
        if (system == null || agent == null || filter == null || from == null || goal == null) {
            return;
        }
        Vec3 to = goal;
        queryId = system.findPathAsync(query(agent, filter, from, to), (id, result) -> {
            if (id != queryId) {
                return;
            }
            queryId = NavigationSystem.INVALID_QUERY;
            if (result.path() != null) {
                path = result.path();
                upToDate = true;
                goalWhenFound = goalActor == null ? null : to;
                say(onFound);
            } else {
                upToDate = false;
                say(NavPathEvent.RE_PATH_FAILED);
            }
        });
    }

    private void say(NavPathEvent event) {
        updated.broadcast(new PathUpdate(this, event));
    }

    private static double sq(double v) {
        return v * v;
    }
}
