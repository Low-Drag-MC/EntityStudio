package com.lowdragmc.entitystudio.runtime.navigation;

import com.lowdragmc.entitystudio.ESServerConfig;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.navigation.NavAgent;
import com.lowdragmc.entitystudio.core.navigation.NavLink;
import com.lowdragmc.entitystudio.core.navigation.NavLinkCustom;
import com.lowdragmc.entitystudio.core.navigation.NavLocation;
import com.lowdragmc.entitystudio.core.navigation.NavPath;
import com.lowdragmc.entitystudio.core.navigation.NavPathQuery;
import com.lowdragmc.entitystudio.core.navigation.NavPathfinder;
import com.lowdragmc.entitystudio.core.navigation.NavQueryFilter;
import com.lowdragmc.entitystudio.core.navigation.NavSearchTrace;
import com.lowdragmc.entitystudio.core.navigation.NavVolumeSearch;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollower;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingResult;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingStatus;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Follows a path</b> — Unreal's {@code UPathFollowingComponent} (doc 50 §5.4, §5.5), around the world-free
 * {@link PathFollower}: the request a move was asked with, finding its path on a worker and finding it again when the
 * ground it lies on changes, when the goal body walks off or when the body leaves its way, opening the doors on it
 * and closing them behind, and lining the body up with a doorway's — or a ladder's — clear middle.
 *
 * <p>It is ticked by {@link NavMoverComponent}, inside the mover's own tick and before it moves — so what it asks for
 * is what the mover does that very tick (Unreal leaves the two components' order to chance). It takes no request that
 * nothing would carry out: without a running {@code nav_mover} and mover, or on a body a client steers (whose mover
 * on the server replays that client's moves and asks no producer). A move whose mover stops asking part way — switched
 * off, taken over — ends {@code ABORTED | MOVEMENT_STOP} a second later rather than hanging.
 *
 * <p><b>Navigation is built around it</b>: while it runs, its body is a {@link NavInvoker} (doc 50 §4.13 ③: by
 * default only the places near something that finds paths are built). Unreal's invoker is a component of its own;
 * a body that follows paths is exactly the thing the data has to be there for, so here it comes with this one.
 *
 * <p>Server only: an AI body is the server's (doc 50 §5.3), and its copies on clients are told where it went. On a
 * client every request is refused.
 */
public class PathFollowingComponent extends ESComponent {

    public static final String TYPE = "path_following";

    /** How often the path's ground and the goal body are looked at, in ticks — Unreal's 0.5 s. */
    private static final int OBSERVE_TICKS = 10;
    /** A goal body this far from where the path was found to is followed with a new one — Unreal's tether, 100. */
    static final double GOAL_TETHER = 1.0;
    /** How many times a search that could not start (its section not built, the body on no floor) is asked again. */
    private static final int START_RETRIES = 20;
    /** A door this far away is forgotten rather than closed — vanilla's villager. */
    private static final double DOOR_FORGET_DISTANCE = 3.0;
    /** A move nothing has carried on for this many ticks is over: its mover stopped asking. */
    private static final int STALL_TICKS = 20;
    /** A tick, in seconds: the mover's fixed step. */
    private static final float TICK = 0.05f;
    /**
     * At the end of a frontier path, how long the search for the next waits at most for the ground past it to be built
     * (doc 50 §5.8): who builds it looks again every second, and a build takes a few ticks more.
     */
    private static final int GROUND_WAIT_TICKS = 60;
    /**
     * How long ground seen going on through ground not built yet is kept after it was last seen: two minutes, the walk
     * along a wall a few hundred blocks long and back.
     */
    private static final long GROUND_KEPT_TICKS = 2400;
    /** No section. */
    private static final long NO_KEY = Long.MIN_VALUE;
    /** How far across, and up or down, ground is looked for at a goal — Unreal's default query extent, near enough. */
    public static final double PROJECT_ACROSS = 0.5;

    public static final double PROJECT_UP_DOWN = 2.5;

    // ---- authored: Unreal's names and defaults ----

    @Configurable(name = "es.path_following.use_block_detection", tips = "es.path_following.use_block_detection.tips")
    private boolean useBlockDetection = true;

    @Configurable(
            name = "es.path_following.block_detection_distance",
            tips = "es.path_following.block_detection_distance.tips")
    @ConfigNumber(
            range = {0f, 4f},
            wheel = 0.05f)
    private float blockDetectionDistance = 0.1f;

    @Configurable(
            name = "es.path_following.block_detection_interval",
            tips = "es.path_following.block_detection_interval.tips")
    @ConfigNumber(
            range = {0.05f, 10f},
            wheel = 0.05f)
    private float blockDetectionInterval = 0.5f;

    @Configurable(
            name = "es.path_following.block_detection_sample_count",
            tips = "es.path_following.block_detection_sample_count.tips")
    @ConfigNumber(range = {1, 64})
    private int blockDetectionSampleCount = 10;

    @Configurable(name = "es.path_following.waiting_timeout", tips = "es.path_following.waiting_timeout.tips")
    @ConfigNumber(
            range = {0.05f, 30f},
            wheel = 0.5f)
    private float waitingTimeout = 1f;

    @Configurable(name = "es.path_following.close_doors", tips = "es.path_following.close_doors.tips")
    private boolean closeDoorsBehind = true;

    @Configurable(name = "es.path_following.generation_radius", tips = "es.path_following.generation_radius.tips")
    @ConfigNumber(
            range = {0f, 256f},
            wheel = 8f)
    private float generationRadius = 32f;

    @Configurable(name = "es.path_following.removal_radius", tips = "es.path_following.removal_radius.tips")
    @ConfigNumber(
            range = {0f, 256f},
            wheel = 8f)
    private float removalRadius = 48f;

    // ---- running ----

    private final PathFollower follower = new PathFollower();
    private final PathFollower.Command command = new PathFollower.Command();
    private final List<PathFollower.Listener> listeners = new ArrayList<>();
    /** The move under way, as it was asked for — a copy, never handed out. */
    @Nullable
    private MoveRequest request;

    @Nullable
    private NavAgent agent;

    private NavQueryFilter filter = NavQueryFilter.defaults();
    /** The search out for this move, or {@link NavigationSystem#INVALID_QUERY}; what it asked, and for which body. */
    private long queryId = NavigationSystem.INVALID_QUERY;

    @Nullable
    private NavPathQuery queryAsked;

    @Nullable
    private Entity queryGoalActor;
    /** Another search wanted while one was out: asked for when it answers. */
    private boolean queryAgain;
    /** How many more times a search that could not start is asked again. */
    private int startRetries;
    /** A request is replacing the move under way: the notice that ends that one leaves the search out alone. */
    private boolean replacing;

    private int observeCountdown = OBSERVE_TICKS;
    /** Ticks since the nav mover last carried the move on. */
    private int ticksUnfollowed;
    /** Where a goal body was when its path was last asked for. */
    @Nullable
    private Vec3 goalWhenFound;
    /**
     * The goal place was asked for where its ground is not all built yet (doc 50 §5.8): put on what is built of it for
     * now, anew at each search, and for good by the first search once all of it is built.
     */
    private boolean goalAwaitsGround;
    /**
     * The goal place as it was asked for, while it awaits its ground — put on the ground from here each time, never from
     * where it was put last: a floor found on the half that was built may not be the one nearest it (review C10, D4).
     */
    @Nullable
    private Vec3 rawGoal;
    /** Ticks the search at the end of a frontier path still waits for the ground past it; 0 when not waiting. */
    private int groundWait;
    /** The section not built yet that the wait is for: the one the way on from this end goes into. */
    private long awaitedKey = NO_KEY;
    /** Sections waited for at this end already: each once an end, however many times it is asked again there. */
    private final LongOpenHashSet heldKeys = new LongOpenHashSet();
    /**
     * The answer last waited past at this end — no further, the ground on still to come: what the half-second look
     * compares the ground against meanwhile, not the path stood on, whose change that answer has seen already (review
     * F1: every look found the same change again, and searched again).
     */
    @Nullable
    private NavPath waitedPast;
    /**
     * The section not built yet that the ground this end waited for was in when the search out was asked, or
     * {@link #NO_KEY}: an answer that gets no further, landing once that one is built, was worked out without it.
     */
    private long askedAwaiting = NO_KEY;
    /** Where the ground this move has seen going on through ground not built yet is kept; null when none is. */
    @Nullable
    private NavigationSystem groundKeptIn;
    /** The game time the ground round the body was last kept. */
    private long groundKeptAt = Long.MIN_VALUE;
    /** The agent this tick — worked out once a tick, however many times it is asked for. */
    @Nullable
    private NavAgent agentNow;

    private long agentTick = Long.MIN_VALUE;
    /** Doors this body opened or went through, to close behind it. */
    private final List<BlockPos> doorsToClose = new ArrayList<>();
    /** The path whose doorways {@link #doorAt} marks. */
    @Nullable
    private NavPath doorsOf;

    private boolean[] doorAt = new boolean[0];
    /** The path whose ladder points {@link #ladderAt} holds the clear middles of, two per point; NaN not yet known. */
    @Nullable
    private NavPath laddersOf;

    private double[] ladderAt = new double[0];

    @Nullable
    private NavInvoker invoker;
    /** The navigation the invoker was added to — the body may be in another level by the time it goes. */
    @Nullable
    private NavigationSystem invokerSystem;
    // ---- for the debug view (doc 50 §5.6) ----
    /** Somebody's F3+R is on this body: its searches keep what they went through. */
    private boolean recordSearches;

    @Nullable
    private SearchRecord lastSearch;

    @Nullable
    private PathFollowingResult lastResult;

    private long lastResultTick;
    // ---- the move's path, as Get Current Path's paths hear of it (doc 50 §5.11) ----
    /** Told how the move's path changes — held weakly, as Unreal's observers are; the move's, let go when it ends. */
    private final List<WeakReference<PathObserver>> pathObservers = new ArrayList<>();
    /** Why the search out was asked for: what its path, taken, is said to be. */
    private NavPathEvent repathReason = NavPathEvent.UPDATED_DUE_TO_NAVIGATION_CHANGED;
    /** The move's path last said to be out of date: said once a path. */
    @Nullable
    private NavPath invalidatedPath;
    /** Whether the move's path is found again when the ground under it changes — Unreal's AI controller's: yes. */
    private boolean recalculateOnInvalidation = true;

    /**
     * <b>Told how the path of the move under way changes</b> — what an observer of Unreal's {@code FNavigationPath} is
     * told (doc 50 §5.11): Get Current Path's {@link NavigationPath} is one. Each is the move's — told when it ends, and
     * let go of then. Server thread, from inside the move's tick or a search's answer: an observer that runs a script
     * waits for its own.
     */
    public interface PathObserver {
        /** The move's path is out of date, was found again, or could not be found again. */
        void onPathEvent(NavPathEvent event, @Nullable NavPath path);

        /** The move is over: its path is nobody's but the observer's from here. */
        void onMoveEnded();
    }

    /**
     * <b>The last search this body asked for, as the debug view draws it</b>: what it went through, how it ended, the
     * path it gave — kept only while {@link #setRecordingSearches recording}.
     *
     * @param from where it was asked from, the body's feet then
     * @param to   where to
     */
    public record SearchRecord(
            NavSearchTrace explored, NavPathfinder.Status status, @Nullable NavPath path, Vec3 from, Vec3 to) {}

    public PathFollowingComponent() {
        follower.setListener(this::onFinished);
        follower.setPointAdjuster(this::alignWithDoorway);
        // a smart link is handed this component, as Unreal's is its path following (doc 60 §3.2)
        follower.setLinks(this::smartLink, this);
    }

    /** Who takes a body across the link numbered {@code id} in this body's level now, or null. */
    @Nullable
    private NavLinkCustom smartLink(int id) {
        if (!(level() instanceof ServerLevel server)) {
            return null;
        }
        NavLink link = NavigationSystem.of(server).link(id);
        return link == null ? null : link.custom();
    }

    /**
     * <b>The smart link {@code link} is done with this body</b> — Unreal's {@code FinishUsingCustomLink}, what a nav link's
     * Resume Path Following calls: the body walks on toward the link's end from wherever it is, at once past it if the
     * link put it there. Nothing for a link that has not got the body.
     */
    public void finishUsingCustomLink(@Nullable NavLinkCustom link) {
        follower.finishUsingCustomLink(link);
    }

    /** The smart link that has this body now, or null. */
    @Nullable
    public NavLinkCustom currentCustomLink() {
        return follower.currentLink();
    }

    @Override
    public String type() {
        return TYPE;
    }

    // ---- lifecycle ----

    @Override
    public void onEnable() {
        applySettings();
        startInvoking();
    }

    @Override
    public void onDisable() {
        // the one that asked is going: the move ends, and the body stops
        follower.abortMove(PathFollowingResult.OWNER_FINISHED, PathFollower.ANY_REQUEST);
        cancelQuery();
        stopInvoking();
        forgetGroundSeen();
        stopBuildingAhead();
        doorsToClose.clear();
    }

    /** Whether a body that stops getting anywhere ends its move {@code BLOCKED} — Unreal's {@code bUseBlockDetection}. */
    public boolean useBlockDetection() {
        return useBlockDetection;
    }

    /**
     * Unreal's {@code SetBlockDetectionState}: taken up at once, by the move under way too, its samples started over
     * (G3c review M1).
     */
    public void setUseBlockDetection(boolean useBlockDetection) {
        this.useBlockDetection = useBlockDetection;
        follower.setBlockDetection(useBlockDetection);
    }

    /**
     * <b>How far round its body ground is built, and how far it is kept</b> — Unreal's
     * {@code UNavigationInvokerComponent::SetGenerationRadii}: taken up the next time the range is looked at, about a
     * second on. A generation radius of 0 builds nothing round it: it goes by what others build.
     */
    public void setGenerationRadii(float generationRadius, float removalRadius) {
        this.generationRadius = Math.max(0f, generationRadius);
        this.removalRadius = Math.max(0f, removalRadius);
        if (this.generationRadius <= 0f) {
            stopInvoking();
        } else if (isActive()) {
            startInvoking();
        }
    }

    /**
     * Its body an invoker in the level it is in, reading the radii as they are now — while it builds ground round it at
     * all, and while it is there.
     */
    private void startInvoking() {
        Entity host = hostEntity();
        if (invoker != null
                || host == null
                || !(host.level() instanceof ServerLevel server)
                || generationRadius <= 0f) {
            return;
        }
        invoker = new NavInvoker() {
            @Override
            public Vec3 position() {
                return host.position();
            }

            @Override
            public double generationRadius() {
                return generationRadius;
            }

            @Override
            public double removalRadius() {
                return Math.max(removalRadius, generationRadius);
            }

            @Override
            public boolean isValid() {
                return isActive() && !host.isRemoved() && host.level() == server;
            }
        };
        invokerSystem = NavigationSystem.of(server);
        invokerSystem.addInvoker(invoker);
    }

    private void stopInvoking() {
        if (invoker != null && invokerSystem != null) {
            invokerSystem.removeInvoker(invoker);
        }
        invoker = null;
        invokerSystem = null;
    }

    /**
     * A move nothing carries on is ended: the nav mover asks the follower every tick it runs, so a second without
     * being asked means its mover stopped asking — switched off, or the body taken over by a client. Unreal's ticks
     * itself and would end it {@code Blocked} five seconds later; this says why, sooner.
     */
    @Override
    public void updateTick(float deltaSeconds) {
        if (follower.status() == PathFollowingStatus.IDLE || !(level() instanceof ServerLevel)) {
            ticksUnfollowed = 0;
            return;
        }
        if (++ticksUnfollowed > STALL_TICKS) {
            ticksUnfollowed = 0;
            follower.abortMove(PathFollowingResult.MOVEMENT_STOP, PathFollower.ANY_REQUEST);
        }
    }

    private void applySettings() {
        follower.useBlockDetection = useBlockDetection;
        follower.blockDetectionDistance = blockDetectionDistance;
        follower.blockDetectionInterval = blockDetectionInterval;
        follower.blockDetectionSampleCount = blockDetectionSampleCount;
        follower.waitingTimeout = waitingTimeout;
    }

    // ---- the API: Unreal's ----

    /** Where it is: idle, waiting for a path, paused or moving. */
    public PathFollowingStatus status() {
        return follower.status();
    }

    /** The move under way, or {@link PathFollower#INVALID_REQUEST}. */
    public long currentRequestId() {
        return follower.requestId();
    }

    /** The move under way as it was asked for — a copy — or null. */
    @Nullable
    public MoveRequest currentRequest() {
        return follower.status() == PathFollowingStatus.IDLE || request == null ? null : request.copy();
    }

    /** The body the move under way goes to, or null — for a place, or with no move. */
    @Nullable
    public Entity goalActor() {
        return follower.status() == PathFollowingStatus.IDLE || request == null ? null : request.goalActor();
    }

    /** Whether the move under way keeps looking at its goal body as it goes ({@link MoveRequest#canStrafe}). */
    public boolean isStrafing() {
        return follower.status() != PathFollowingStatus.IDLE && request != null && request.canStrafe();
    }

    /** The path being followed, or null — while a move waits for its own, the one it replaced. */
    @Nullable
    public NavPath path() {
        return follower.path();
    }

    /** Whether the path being followed stops short of its goal — Unreal's {@code HasPartialPath}. */
    public boolean hasPartialPath() {
        NavPath path = follower.path();
        return path != null && follower.followingOwnPath() && path.isPartial();
    }

    /** Whether the last move to end got to its goal — Unreal's {@code DidMoveReachGoal}. */
    public boolean didMoveReachGoal() {
        return follower.lastMoveReachedGoal();
    }

    /** The agent the move under way plans for, or null. */
    @Nullable
    public NavAgent agent() {
        return follower.status() == PathFollowingStatus.IDLE ? null : agent;
    }

    /**
     * Where the body is steered now — Unreal's {@code GetCurrentTargetLocation}: the point walked to as it is really
     * aimed for (a doorway's or a ladder's clear middle; on the last segment of a whole path, the goal) — or null when
     * nothing is followed.
     */
    @Nullable
    public Vec3 currentTargetLocation() {
        double[] aim = follower.aim();
        return aim == null ? null : new Vec3(aim[0], aim[1], aim[2]);
    }

    // ---- the debug view's (doc 50 §5.6) ----

    /** Keeps what this body's searches go through while {@code record} — somebody's F3+R is on it. */
    public void setRecordingSearches(boolean record) {
        this.recordSearches = record;
        if (!record) {
            lastSearch = null;
        }
    }

    public boolean isRecordingSearches() {
        return recordSearches;
    }

    /** {@code query}, keeping what its search goes through when this body is being watched. */
    public NavPathQuery recordedIfWatched(NavPathQuery query) {
        return recordSearches ? query.withRecordExplored(true) : query;
    }

    /**
     * A search for this body ended — kept for the debug view when it was asked to be. One that went through nothing —
     * its start or its end on no cell, or a failure — is kept too, empty: it is the latest, and the one before it
     * shown in its place would say the body has a way it does not (G3c review S1).
     */
    public void noteSearch(NavPathQuery query, NavPathfinder.Result result) {
        if (recordSearches && query.recordExplored()) {
            NavSearchTrace explored = result.explored() != null
                    ? result.explored()
                    : NavSearchTrace.empty(query.agent().footprint());
            lastSearch = new SearchRecord(
                    explored,
                    result.status(),
                    result.path(),
                    new Vec3(query.startX(), query.startY(), query.startZ()),
                    new Vec3(query.goalX(), query.goalY(), query.goalZ()));
        }
    }

    /** The last recorded search, or null. */
    @Nullable
    public SearchRecord lastSearch() {
        return lastSearch;
    }

    /** How the last move ended, or null before any has. */
    @Nullable
    public PathFollowingResult lastResult() {
        return lastResult;
    }

    /** The game time the last move ended at. */
    public long lastResultTick() {
        return lastResultTick;
    }

    /** The index of the point being walked to on {@link #path()}. */
    public int currentSegmentEnd() {
        return follower.segmentEnd();
    }

    /** Whether {@link #path()} is the move's own, not the one it replaced carried on along. */
    public boolean isFollowingOwnPath() {
        return follower.followingOwnPath();
    }

    /** Where the move under way is going, as the reach test measures it, or null. */
    @Nullable
    public PathFollower.Goal goal() {
        return follower.goal();
    }

    /** How near {@link #goal()} the body has to be, across the ground, to be there — the reach test's own radius. */
    public double reachRadius() {
        PathFollower.Goal goal = follower.goal();
        Entity host = hostEntity();
        return goal == null || host == null ? 0.0 : PathFollower.reachRadius(goal, host.getBbWidth() / 2.0);
    }

    /** Told when a move ends, on the server thread, at once — Unreal's {@code OnRequestFinished}. */
    public void addListener(PathFollower.Listener listener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void removeListener(PathFollower.Listener listener) {
        listeners.remove(listener);
    }

    /**
     * Tells {@code observer} how the path of the move under way changes, until the move ends — the move being
     * {@code requestId}; nothing when it is not, or when none is under way. Held weakly.
     */
    public void addPathObserver(long requestId, PathObserver observer) {
        if (follower.status() == PathFollowingStatus.IDLE || follower.requestId() != requestId) {
            return;
        }
        pathObservers.removeIf(held -> held.get() == null);
        pathObservers.add(new WeakReference<>(observer));
    }

    /**
     * <b>Whether move {@code requestId} finds its path again when the ground under it changes</b> — Unreal's
     * {@code EnableRecalculationOnInvalidation} on the path being followed, which Get Current Path's shares. Off, a
     * change under it ends the move {@code ABORTED | INVALID_PATH}, as Unreal's path following does with a path not
     * valid and not to be found again. Each move starts with it on, as Unreal's AI controller sets it on each. Nothing
     * when the move under way is another.
     */
    public void setRecalculateOnInvalidation(long requestId, boolean recalculate) {
        if (follower.status() != PathFollowingStatus.IDLE && follower.requestId() == requestId) {
            recalculateOnInvalidation = recalculate;
        }
    }

    /** Whether the move under way finds its path again when the ground under it changes. */
    public boolean recalculatesOnInvalidation() {
        return recalculateOnInvalidation;
    }

    /** The filter the move under way searches with. */
    public NavQueryFilter filter() {
        return filter;
    }

    /** Tells the move's path observers {@code event}, the move's path being {@code path} now. */
    private void sayPath(NavPathEvent event, @Nullable NavPath path) {
        if (pathObservers.isEmpty()) {
            return;
        }
        for (WeakReference<PathObserver> held : List.copyOf(pathObservers)) {
            PathObserver observer = held.get();
            if (observer == null) {
                pathObservers.remove(held);
                continue;
            }
            try {
                observer.onPathEvent(event, path);
            } catch (RuntimeException e) {
                warnListenerThrew("path observer", observer, e);
            }
        }
    }

    /** The move is over: its path observers told, and let go of. */
    private void endPathObservers() {
        if (pathObservers.isEmpty()) {
            return;
        }
        List<WeakReference<PathObserver>> told = List.copyOf(pathObservers);
        pathObservers.clear();
        for (WeakReference<PathObserver> held : told) {
            PathObserver observer = held.get();
            if (observer == null) {
                continue;
            }
            try {
                observer.onMoveEnded();
            } catch (RuntimeException e) {
                warnListenerThrew("path observer", observer, e);
            }
        }
    }

    /**
     * Whether a move asked for now would be carried out: on the server, by a running {@code nav_mover} and mover the
     * server itself drives — not one replaying a client's moves.
     */
    public boolean canFollow() {
        NavMoverComponent navMover = navMover();
        return level() instanceof ServerLevel && isActive() && navMover != null && navMover.canMove();
    }

    /**
     * <b>The agent this body is, now</b> ({@link NavMoverComponent#agent()}) — worked out once a tick: asking for a
     * move reads it, the search reads it, and a chase asks every tick. Null without a nav mover or a mover.
     */
    @Nullable
    public NavAgent agentNow() {
        Level level = level();
        NavMoverComponent navMover = navMover();
        if (level == null || navMover == null) {
            return null;
        }
        long now = level.getGameTime();
        if (now != agentTick) {
            agentNow = navMover.agent();
            agentTick = now;
        }
        return agentNow;
    }

    /**
     * <b>Starts a move</b> — Unreal's {@code RequestMove}: follows {@code path}, or with none finds one on a worker
     * and waits for it. A move under way ends {@code ABORTED | NEW_REQUEST} (and {@code replacedFlags}).
     *
     * <p>A move that asks for what the search already out asks — the same body, or a place within a block of it —
     * takes that search over: an answer lands a tick after its asking at the soonest, so a chase that asks again every
     * tick, as Unreal's synchronous one may, would otherwise cancel every answer before it came (G3b review R1).
     *
     * <p>Not the place a move is usually asked for — {@code AIControllerComponent.moveTo} checks the goal, puts it on
     * the ground and sees whether the body is there already first.
     *
     * @return the move's id, or {@link PathFollower#INVALID_REQUEST} when it is refused: when it would not be
     *         carried out ({@link #canFollow()}), with no goal or a negative acceptance radius other than the default,
     *         or asked from inside the notice of a move being replaced
     */
    public long requestMove(MoveRequest request, @Nullable NavPath path, int replacedFlags) {
        if (!canFollow()
                || hostEntity() == null
                || !request.isValid()
                || request.acceptanceRadius() < 0f
                        && request.acceptanceRadius() != PathFollower.DEFAULT_ACCEPTANCE_RADIUS) {
            return PathFollower.INVALID_REQUEST;
        }
        NavAgent agent = agentNow();
        if (agent == null) {
            return PathFollower.INVALID_REQUEST;
        }
        MoveRequest asked = request.copy();
        NavQueryFilter filter = asked.filter() != null ? asked.filter() : NavQueryFilter.defaults();
        NavigationSystem system = level() instanceof ServerLevel server ? NavigationSystem.of(server) : null;
        boolean awaitsGround = asked.goalActor() == null
                && asked.projectGoalOnNavigation()
                && asked.usePathfinding()
                && system != null
                && !goalGroundBuilt(system, asked.goalLocation(), agent);
        Vec3 raw = awaitsGround ? asked.goalLocation() : null;
        if (raw != null) {
            // on what is built of its ground, for now: a goal off the ground is never reached, and all of it may never
            // be built — a chunk beside it not loaded, a body that builds none (review D4)
            Vec3 forNow = projectGoal(system, agent, filter, raw);
            if (forNow != null) {
                asked.setGoalLocation(forNow);
            }
        }
        boolean takeOver = path == null && takesOver(asked, agent, filter, awaitsGround);
        applySettings();
        long id;
        replacing = true;
        try {
            id = follower.requestMove(path, goalOf(asked), replacedFlags);
        } finally {
            replacing = false;
        }
        if (id == PathFollower.INVALID_REQUEST) {
            return id;
        }
        if (!takeOver) {
            // the move is this one from here: whatever was out for the one it replaced is of no use
            cancelQuery();
        } else {
            // its answer is this move's now; another one asked for the move it replaced is not
            queryAgain = false;
        }
        this.request = asked;
        this.agent = agent;
        this.filter = filter;
        this.recalculateOnInvalidation = true;
        this.invalidatedPath = null;
        this.repathReason = NavPathEvent.UPDATED_DUE_TO_NAVIGATION_CHANGED;
        this.observeCountdown = OBSERVE_TICKS;
        this.ticksUnfollowed = 0;
        this.groundWait = 0;
        this.heldKeys.clear();
        this.goalAwaitsGround = awaitsGround;
        this.rawGoal = raw;
        if (!takeOver) {
            this.goalWhenFound = asked.goalPosition();
            if (path == null) {
                startRetries = START_RETRIES;
                startQuery();
            }
        }
        return id;
    }

    /**
     * Whether {@code asked} asks the search out what it already asks, near enough to take its answer — a goal
     * awaiting its ground is asked for without needing ground at its end, and so is the search for it.
     */
    private boolean takesOver(MoveRequest asked, NavAgent agent, NavQueryFilter filter, boolean awaitsGround) {
        NavPathQuery out = queryAsked;
        if (queryId == NavigationSystem.INVALID_QUERY
                || out == null
                || !asked.usePathfinding()
                || !asked.asyncPathfinding()
                || asked.applyCostLimitFromHeuristic()
                || out.costLimit() != Float.MAX_VALUE
                || !out.agent().equals(agent)
                || out.filter() != filter
                || out.allowPartialPaths() != asked.allowPartialPath()
                || out.requireNavigableEndLocation() != (asked.requireNavigableEndLocation() && !awaitsGround)) {
            return false;
        }
        Entity actor = asked.goalActor();
        if (actor != null || queryGoalActor != null) {
            return actor == queryGoalActor;
        }
        Vec3 to = asked.goalLocation();
        return to.distanceToSqr(out.goalX(), out.goalY(), out.goalZ()) <= GOAL_TETHER * GOAL_TETHER;
    }

    /**
     * <b>A move that ends as soon as it starts</b> — Unreal's {@code RequestMoveWithImmediateFinish}: a body already
     * at its goal. The move under way, if any, ends {@code ABORTED | NEW_REQUEST} and {@code replacedFlags} — a script's
     * move adds {@code FORCED_SCRIPT}, as Unreal's {@code MoveToLocation} aborts the move first with it — and the body
     * stops.
     */
    public long requestMoveWithImmediateFinish(PathFollowingResult result, int replacedFlags) {
        if (!(level() instanceof ServerLevel) || !isActive()) {
            return PathFollower.INVALID_REQUEST;
        }
        return follower.requestMoveWithImmediateFinish(result, replacedFlags);
    }

    /** <b>Stops the move</b> and the body — Unreal's {@code AbortMove}; {@link PathFollower#ANY_REQUEST} for whichever. */
    public boolean abortMove(int flags, long requestId) {
        return follower.abortMove(flags, requestId);
    }

    /** {@link #abortMove(int, long)}, leaving the body its velocity. */
    public boolean abortMoveKeepVelocity(int flags, long requestId) {
        return follower.abortMove(flags, requestId, true);
    }

    /** Pauses the move, keeping it — Unreal's {@code PauseMove}. */
    public boolean pauseMove(long requestId) {
        return follower.pauseMove(requestId);
    }

    /** Takes a paused move up again — Unreal's {@code ResumeMove}. */
    public boolean resumeMove(long requestId) {
        return follower.resumeMove(requestId);
    }

    /**
     * Whether {@code body} is where {@code request} goes — Unreal's {@code HasReached}, by the same test the move ends
     * by: Unreal's own asks first with the goal body's half height added, and so counts a body on a ledge above it as
     * there — and then stands it there (G3b review S2).
     */
    public static boolean hasReached(Entity body, MoveRequest request) {
        if (!request.isValid()) {
            return false;
        }
        PathFollower.Goal goal = goalOf(request);
        double reach = PathFollower.reachRadius(goal, body.getBbWidth() / 2.0);
        double dx = goal.x() - body.getX();
        double dz = goal.z() - body.getZ();
        double height = goal.goalHalfHeight() + body.getBbHeight() / 2.0 * PathFollower.AGENT_HALF_HEIGHT_PCT;
        return dx * dx + dz * dz <= reach * reach && Math.abs(goal.y() - body.getY()) <= height;
    }

    /**
     * <b>{@code goal} put on the ground</b>, as Unreal's {@code MoveTo} projects its destination: the floor's height
     * there, and the place across as asked when the body standing there is on that ground — the search answers with
     * the middle of what it stands over, which is not where somebody asked to go. Null when there is no ground near.
     */
    @Nullable
    public static Vec3 projectGoal(NavigationSystem system, NavAgent agent, NavQueryFilter filter, Vec3 goal) {
        NavLocation on = system.projectPoint(agent, filter, goal, PROJECT_ACROSS, PROJECT_UP_DOWN);
        if (on == null) {
            return null;
        }
        if (agent.throughVolume() && on.cell() < 0) {
            // a place in the air or water, not on the ground (doc 59 §5.4): the goal, moved no further than keeps the
            // body's box
            // inside the room found — the search's cells are whole blocks, the body a little less
            double slack = Math.max(0.0, (agent.footprint() - agent.width16() / 16.0) / 2.0);
            double headroom = Math.max(0.0, Math.ceil(agent.height16() / 16.0) - agent.height16() / 16.0);
            return new Vec3(
                    Mth.clamp(goal.x, on.x() - slack, on.x() + slack),
                    Mth.clamp(goal.y, on.y(), on.y() + headroom),
                    Mth.clamp(goal.z, on.z() - slack, on.z() + slack));
        }
        double half = agent.footprint() / 2.0;
        boolean within = Math.abs(goal.x - on.x()) <= half && Math.abs(goal.z - on.z()) <= half;
        return within ? new Vec3(goal.x, on.y(), goal.z) : new Vec3(on.x(), on.y(), on.z());
    }

    /**
     * Whether all the ground {@link #projectGoal} looks at round {@code goal} for {@code agent} is built — its columns
     * across, a body's footprint wide, and up and down — so that no ground found there is no ground, not ground nobody
     * knows yet (doc 50 §5.8).
     */
    public static boolean goalGroundBuilt(NavigationSystem system, Vec3 goal, NavAgent agent) {
        return system.hasCompleteDataInRadius(
                goal, Math.max(PROJECT_ACROSS + 1.0 + agent.footprint(), PROJECT_UP_DOWN + 1.0));
    }

    /** A straight path from {@code from} to {@code to}: a move with no pathfinding (Unreal's {@code bUsePathfinding} off). */
    public static NavPath straightPath(Vec3 from, Vec3 to) {
        return straightPath(from, to, NavPath.WALK);
    }

    /** {@link #straightPath(Vec3, Vec3)} moved as {@code kind} — flown or dived, up and down as much as along. */
    public static NavPath straightPath(Vec3 from, Vec3 to, byte kind) {
        return new NavPath(
                new double[] {from.x, from.y, from.z, to.x, to.y, to.z},
                new byte[] {NavPath.START, kind},
                new float[] {0f, 0f},
                false,
                0,
                new long[0],
                new long[0]);
    }

    /** How {@code agent} moves along a way, as the kind of a path's point: flown, dived, or walked. */
    public static byte moveKind(@Nullable NavAgent agent) {
        return agent == null ? NavPath.WALK : agent.flies() ? NavPath.FLY : agent.dives() ? NavPath.DIVE : NavPath.WALK;
    }

    /**
     * The reach test's goal for {@code request}: a place, or a body's feet — as Unreal's measures to a character's
     * navigation location while following ({@code GetNavAgentLocation}, half height not added: G3b review S2) — with
     * that body's radius when the request counts it.
     */
    static PathFollower.Goal goalOf(MoveRequest request) {
        Entity actor = request.goalActor();
        if (actor != null) {
            float radius = request.reachTestIncludesGoalRadius() ? actor.getBbWidth() / 2f : 0f;
            return new PathFollower.Goal(
                    actor.getX(),
                    actor.getY(),
                    actor.getZ(),
                    request.acceptanceRadius(),
                    request.reachTestIncludesAgentRadius(),
                    radius,
                    0f);
        }
        Vec3 at = request.goalLocation();
        return new PathFollower.Goal(
                at.x, at.y, at.z, request.acceptanceRadius(), request.reachTestIncludesAgentRadius(), 0f, 0f);
    }

    // ---- each tick, from the nav mover ----

    /**
     * <b>One tick of following</b>, from {@link NavMoverComponent} before the mover moves: the goal body's place, the
     * path's ground every half second, the follower, then what it asked of the world — a search, a door.
     */
    PathFollower.Command followTick(PathFollower.Body body) {
        Entity host = hostEntity();
        if (host == null) {
            command.clear();
            return command;
        }
        ticksUnfollowed = 0;
        if (follower.status() != PathFollowingStatus.IDLE && request != null) {
            Entity actor = request.goalActor();
            if (actor != null && !actor.isRemoved()) {
                follower.setGoalLocation(actor.getX(), actor.getY(), actor.getZ());
            }
            if (--observeCountdown <= 0) {
                observeCountdown = OBSERVE_TICKS;
                observe();
                keepGroundSeen();
                buildAhead();
            }
            awaitGround();
        } else {
            stopBuildingAhead();
        }
        follower.follow(body, TICK, command);
        // its own ask for a path at the end of a frontier path, the ground past it not built yet: searched once it is,
        // or has had its time. Only this ask: one for a goal that moved, or a way that changed, is searched for, and an
        // answer that gets no further than this end is waited past (review C4, D8, E3)
        if (command.repath && !(follower.isAtPartialEnd() && holdFor(follower.path()))) {
            // at the end of a partial path, more may be built now; off its way, a reason Unreal's has no name for
            repath(follower.isAtPartialEnd() ? NavPathEvent.UPDATED_DUE_TO_NAVIGATION_CHANGED : NavPathEvent.CUSTOM);
        }
        if (command.door >= 0) {
            openDoor(host, command.door);
        }
        closeDoorsBehind(host);
        return command;
    }

    /**
     * Unreal's path observation and goal tether, every half second: a section the path was found through has been
     * published anew since — or is not kept any more — or a goal body has gone more than a block from where the path
     * was asked for to. Either way a new path is found, and the old one followed until it comes.
     *
     * <p>⚠️ Against what a search can read — the published section's version — not the level's own clock, which moves
     * the moment a change is seen: asked before the rebuild lands, a search reads the same old cells, and the path it
     * gives is out of date again at the next look, every half second for as long as the rebuild is behind (G3b
     * review R6).
     */
    private void observe() {
        if (follower.status() != PathFollowingStatus.MOVING
                || !follower.followingOwnPath()
                || request == null
                || !(level() instanceof ServerLevel server)) {
            return;
        }
        if (follower.isOnLink()) {
            // Unreal's ShouldPostponePathUpdates: nothing found again while the body is on a link — looked at once off
            // it
            return;
        }
        Entity actor = request.goalActor();
        if (actor != null
                && !actor.isRemoved()
                && goalWhenFound != null
                && actor.position().distanceToSqr(goalWhenFound) > GOAL_TETHER * GOAL_TETHER) {
            repath(NavPathEvent.UPDATED_DUE_TO_GOAL_MOVED);
            return;
        }
        NavPath followed = follower.path();
        NavAgent now = agentNow();
        byte along = followed == null || followed.size() < 2 ? NavPath.START : followed.kind(1);
        NavMoverComponent mover = navMover();
        if (now != null
                && along != NavPath.START
                && (mover == null || mover.canStopPathFollowing())
                && (NavPath.throughVolume(along) ? along != moveKind(now) : now.flies())) {
            // taken off, landed, out of the water — the game's doing or the world's: a way for how it moves now, as
            // Unreal's navigation goes by the body as it is (doc 59 §11). Not while it falls — nothing under it to
            // find a way from yet. And not into water: a way on the ground swims at the top, as good as it was
            repath(NavPathEvent.UPDATED_DUE_TO_NAVIGATION_CHANGED);
            return;
        }
        NavigationSystem system = NavigationSystem.of(server);
        if (goalAwaitsGround && agent != null && rawGoal != null && goalGroundBuilt(system, rawGoal, agent)) {
            // the goal's ground is all built now: a search, which puts it on the ground for good (doc 50 §5.8 review
            // C1)
            repath(NavPathEvent.UPDATED_DUE_TO_NAVIGATION_CHANGED);
            return;
        }
        // waiting at the end of a frontier path, the answer waited past: it has seen what changed on the path stood on
        NavPath path = waitedPast != null ? waitedPast : follower.path();
        if (path == null || waitedPast == null && path.size() < 2 || !request.usePathfinding()) {
            return;
        }
        if (system.isUpToDate(path)) {
            return;
        }
        if (waitedPast == null) {
            // the path stood on: said to be out of date, as Unreal's path is when its ground changes — and, not to be
            // found again, the move ends as Unreal's path following ends it
            long id = follower.requestId();
            if (path != invalidatedPath) {
                invalidatedPath = path;
                sayPath(NavPathEvent.INVALIDATED, path);
            }
            if (follower.requestId() != id) {
                return; // a move asked for by whoever heard it
            }
            if (!recalculateOnInvalidation) {
                follower.abortMove(PathFollowingResult.INVALID_PATH, id);
                return;
            }
        }
        repath(NavPathEvent.UPDATED_DUE_TO_NAVIGATION_CHANGED);
    }

    // ---- finding paths ----

    /** A new path for the move, for {@code reason} — what its views are told it was found again for. */
    private void repath(NavPathEvent reason) {
        if (request == null) {
            return;
        }
        repathReason = reason;
        if (!request.usePathfinding()) {
            // nothing to find: a straight walk is what it is
            NavAgent agent = agentNow();
            takePath(straightPath(hostEntity().position(), request.goalPosition(), moveKind(agent)));
            return;
        }
        follower.repathRequested();
        if (queryId != NavigationSystem.INVALID_QUERY) {
            queryAgain = true;
            return;
        }
        startRetries = START_RETRIES;
        startQuery();
    }

    /**
     * The follower given {@code path}: the move's path found again — its views told so, and why — when it had one of
     * its own before; its first, or one that ends the move, said nothing of.
     */
    private void takePath(NavPath path) {
        boolean again = follower.followingOwnPath();
        follower.setPath(path);
        if (again && follower.status() != PathFollowingStatus.IDLE && follower.path() == path) {
            sayPath(repathReason, path);
        }
    }

    /**
     * No path for the move: the follower told, and the move ends. Its views told first, when it was its path found
     * again that could not be — Unreal's {@code RePathFailed}, said before its path following gives the move up.
     */
    private void pathNotFound() {
        long id = follower.requestId();
        if (follower.status() != PathFollowingStatus.IDLE && follower.followingOwnPath()) {
            sayPath(NavPathEvent.RE_PATH_FAILED, follower.path());
        }
        if (follower.requestId() == id) {
            follower.pathNotFound();
        }
    }

    /**
     * Waits at the end of a partial path for the section not built yet that {@code path}, a frontier path, goes on
     * into — once a section, an end. The way on may lead into another than the one the path followed went into: past a
     * wall built there, up a hillside. Whether it does.
     */
    private boolean holdFor(@Nullable NavPath path) {
        long key = frontierKey(path);
        if (key == NO_KEY || built(key) || !heldKeys.add(key)) {
            return false;
        }
        awaitedKey = key;
        groundWait = GROUND_WAIT_TICKS;
        return true;
    }

    /** No wait goes on, at this end or any. */
    private void endHold() {
        groundWait = 0;
        heldKeys.clear();
        waitedPast = null;
    }

    /**
     * The search at the end of a frontier path, waiting for the ground past it: asked for as soon as that section is
     * built, or once it has waited its time — the follower told, meanwhile, that its path is coming, and once more as
     * the search goes out, as it is answered a tick on at the soonest (doc 50 §5.8, review E4).
     */
    private void awaitGround() {
        if (!follower.isAtPartialEnd()) {
            endHold();
            return;
        }
        if (groundWait == 0) {
            return;
        }
        follower.awaitingGround();
        if (--groundWait == 0 || built(awaitedKey)) {
            groundWait = 0;
            // one out already is judged on the ground there is when it lands — asked before this came, it is asked
            // again then (onPathFound)
            if (queryId == NavigationSystem.INVALID_QUERY) {
                repathReason = NavPathEvent.UPDATED_DUE_TO_NAVIGATION_CHANGED;
                startRetries = START_RETRIES;
                startQuery();
            }
        }
    }

    /**
     * Going on through ground not built yet, the ground seen on the way is kept built for {@link #GROUND_KEPT_TICKS}
     * after it was last seen: forgotten behind the body as its invoker moves on, a dead end it turned back from would be
     * ground nobody knows again — walkable, as far as a search goes — and send it back there, and back (doc 50 §5.8: a
     * walker went to and fro along a long wall until it gave up). Kept by time, not by move: a move asked for again
     * keeps what the last one saw, and only what was seen lately is kept however far it goes (review C5, C7). Kept
     * every half second at most — a move asked for again every tick takes a path every other one (review D7).
     */
    private void keepGroundSeen() {
        NavPath path = follower.path();
        Entity host = hostEntity();
        if (path == null || !path.isFrontier() || host == null || !(level() instanceof ServerLevel server)) {
            return;
        }
        long now = server.getGameTime();
        NavigationSystem system = NavigationSystem.of(server);
        if (groundKeptIn == system && now - groundKeptAt < OBSERVE_TICKS) {
            return;
        }
        if (groundKeptIn != null && groundKeptIn != system) {
            groundKeptIn.unpin(this);
        }
        groundKeptIn = system;
        groundKeptAt = now;
        system.pinAround(this, host.position(), Math.max(generationRadius, removalRadius), now + GROUND_KEPT_TICKS);
    }

    private void forgetGroundSeen() {
        if (groundKeptIn != null) {
            groundKeptIn.unpin(this);
            groundKeptIn = null;
        }
    }

    /**
     * <b>The ground ahead built before the body gets there</b> (doc 50 §5.14): while it follows a path that ends where
     * ground nobody has built begins, the sections on from its end toward the goal ({@link NavigationSystem#buildAlong});
     * with them, and for the rest of the move once there were any, the ground the path it follows was found through,
     * which may be the last way on's. Asked for again every half second at most, from its looks and as each path is
     * taken — a move asked for again every tick never has its looks (review).
     */
    private void buildAhead() {
        if (!(level() instanceof ServerLevel server)
                || generationRadius <= 0f
                || !ESServerConfig.navigationBuildAhead()
                || request == null) {
            stopBuildingAhead();
            return;
        }
        Entity actor = request.goalActor();
        if (actor != null && actor.level() != server) {
            // gone through a portal: where it was last seen is no place in this level
            stopBuildingAhead();
            return;
        }
        NavigationSystem system = NavigationSystem.of(server);
        if (routeIn != null && routeIn != system) {
            stopBuildingAhead();
        }
        long now = server.getGameTime();
        NavPath path = follower.path();
        PathFollower.Goal goal = follower.goal();
        if (path == null
                || goal == null
                || !path.isFrontier() && routeIn == null
                || routeIn == system && now - routeAt < OBSERVE_TICKS) {
            return;
        }
        routeIn = system;
        routeAt = now;
        system.buildAlong(this, path, new Vec3(goal.x(), goal.y(), goal.z()), ROUTE_REACH, now + ROUTE_KEPT_TICKS);
    }

    private void stopBuildingAhead() {
        if (routeIn != null) {
            routeIn.forgetRoute(this);
        }
        routeIn = null;
    }

    private static final double ROUTE_REACH = 256.0;
    /** Ten of the half seconds it is asked for again in. */
    private static final long ROUTE_KEPT_TICKS = 100;

    @Nullable
    private NavigationSystem routeIn;

    private long routeAt;

    /**
     * The section not built yet {@code path} goes on into, when it is a frontier path — its only dependency built at
     * no version, {@link NavPath#UNBUILT}; {@link #NO_KEY} for any other path.
     */
    private static long frontierKey(@Nullable NavPath path) {
        if (path == null || !path.isFrontier()) {
            return NO_KEY;
        }
        for (int i = 0; i < path.sectionCount(); i++) {
            if (path.sectionVersion(i) == NavPath.UNBUILT) {
                return path.sectionKey(i);
            }
        }
        return NO_KEY;
    }

    /** Whether section {@code key} is built now; never {@link #NO_KEY}. */
    private boolean built(long key) {
        return key != NO_KEY
                && level() instanceof ServerLevel server
                && NavigationSystem.of(server).section(key) != null;
    }

    /** Asks a worker for a path from where the body stands to where the goal is now. */
    private void startQuery() {
        Entity host = hostEntity();
        MoveRequest request = this.request;
        if (request == null || host == null || !(level() instanceof ServerLevel server)) {
            return;
        }
        Vec3 goal = request.goalPosition();
        NavAgent fresh = agentNow();
        if (goal == null || fresh == null) {
            pathNotFound();
            return;
        }
        if (goalAwaitsGround && rawGoal != null) {
            // put on the ground from where it was asked for: for good once all its ground is built, for now meanwhile
            NavigationSystem system = NavigationSystem.of(server);
            boolean all = goalGroundBuilt(system, rawGoal, fresh);
            Vec3 on = projectGoal(system, fresh, filter, rawGoal);
            if (all) {
                goalAwaitsGround = false;
                rawGoal = null;
                if (on == null) {
                    // built now, and no ground there: the move ends as it would have been refused had this been known
                    pathNotFound();
                    return;
                }
            }
            if (on != null) {
                request.setGoalLocation(on);
                follower.setGoalLocation(on.x, on.y, on.z);
                goal = on;
            }
        }
        agent = fresh;
        follower.repathRequested();
        goalWhenFound = goal;
        // at an end waited at, the section last waited for — the wait just over, as like as not (review F4)
        long awaiting = follower.isAtPartialEnd() && !heldKeys.isEmpty() ? awaitedKey : frontierKey(follower.path());
        askedAwaiting = built(awaiting) ? NO_KEY : awaiting;
        // asked by the body: whom a smart link is asked whether it may be planned across for (doc 60 §3.2)
        NavPathQuery asked =
                queryFor(request, fresh, filter, host.position(), goal).withQuerier(host);
        if (goalAwaitsGround) {
            // its ground not all built: no ground found at the goal is not ground known to be missing — the ground for
            // it may be in what is not built yet (review C1, D1)
            asked = asked.withRequireNavigableEndLocation(false);
        }
        NavPathQuery query = recordedIfWatched(asked);
        queryId = NavigationSystem.of(server).findPathAsync(query, this::onPathFound);
        if (queryId == NavigationSystem.INVALID_QUERY) {
            queryAsked = null;
            queryGoalActor = null;
            pathNotFound();
            return;
        }
        queryAsked = query;
        queryGoalActor = request.goalActor();
    }

    /**
     * The search for {@code request}: to the goal itself, as Unreal's — near enough is the follower's to judge, with
     * the radii the search does not know; partial paths as the request allows, also when finding a path again
     * (Unreal's re-finding takes partial paths regardless, §5.4 ⑨③).
     */
    public static NavPathQuery queryFor(
            MoveRequest request, NavAgent agent, NavQueryFilter filter, Vec3 from, Vec3 goal) {
        NavPathQuery query = NavPathQuery.of(agent, from.x, from.y, from.z, goal.x, goal.y, goal.z)
                .withFilter(filter)
                .withAcceptRadius(0)
                .withAllowPartialPaths(request.allowPartialPath())
                .withRequireNavigableEndLocation(request.requireNavigableEndLocation());
        if (request.applyCostLimitFromHeuristic()) {
            // Unreal's ComputeCostLimitFromHeuristic: the straight estimate's cost, scaled, and never under the least
            double speed = agent.throughVolume() ? NavVolumeSearch.speedOf(agent) : agent.walkSpeed();
            double estimate = from.distanceTo(goal) * 20.0 / Math.max(0.01, speed);
            query = query.withCostLimit(
                    (float) Math.max(estimate * request.costLimitFactor(), request.minimumCostLimit()));
        }
        return query;
    }

    private void onPathFound(long id, NavPathfinder.Result result) {
        if (id != queryId) {
            return; // asked for a move since replaced, or withdrawn
        }
        if (queryAsked != null) {
            noteSearch(queryAsked, result);
        }
        queryId = NavigationSystem.INVALID_QUERY;
        queryAsked = null;
        queryGoalActor = null;
        if (follower.status() == PathFollowingStatus.IDLE) {
            return;
        }
        switch (result.status()) {
            case SUCCESS, PARTIAL -> {
                NavPath path = result.path();
                if (path == null) {
                    pathNotFound();
                } else if (follower.takes(path)) {
                    // on from here: no wait goes on — one left running would put off whatever is asked for next (D3)
                    endHold();
                    takePath(path);
                    keepGroundSeen();
                    buildAhead();
                } else if (built(askedAwaiting) || built(frontierKey(path))) {
                    // an answer that gets no further, worked out before the ground it waited for was built: judged, it
                    // would end the move on the very tick that ground came — asked again, on the ground there is now
                    // (review D3)
                    startRetries = START_RETRIES;
                    startQuery();
                } else if (holdFor(path) || groundWait > 0 || holdFor(follower.path())) {
                    // an answer that gets no further, the ground on from this end still to come — where the answer goes
                    // on into, first, even with a wait on for another (F3), or the path followed did: waited for, and
                    // searched for again when it comes, rather than end the move (review C4, E1); looked at meanwhile
                    // in
                    // the answer's stead (F1)
                    waitedPast = path;
                } else {
                    // as near as there is a way: the end
                    endHold();
                    takePath(path);
                }
            }
            case START_UNKNOWN, NO_START -> {
                // its own section not built yet, or the body on no floor this tick (in the air, mid-step): asked again
                // at once — answered next tick — for a while
                if (startRetries-- > 0) {
                    startQuery();
                } else {
                    pathNotFound();
                }
            }
            default -> pathNotFound();
        }
        if (queryAgain && follower.status() != PathFollowingStatus.IDLE && queryId == NavigationSystem.INVALID_QUERY) {
            queryAgain = false;
            startRetries = START_RETRIES;
            startQuery();
        }
        queryAgain = false;
    }

    private void cancelQuery() {
        if (queryId != NavigationSystem.INVALID_QUERY && level() instanceof ServerLevel server) {
            NavigationSystem.of(server).abortAsyncFindPath(queryId);
        }
        queryId = NavigationSystem.INVALID_QUERY;
        queryAsked = null;
        queryGoalActor = null;
        queryAgain = false;
    }

    // ---- the end of a move ----

    private void onFinished(long id, PathFollowingResult result) {
        if (!replacing) {
            // a request replacing the move decides for itself whether the search out is any use to it
            cancelQuery();
        }
        request = null;
        goalWhenFound = null;
        goalAwaitsGround = false;
        rawGoal = null;
        endHold();
        // the ground it saw is not let go of here: it goes when its time is up, and a move asked for again keeps it
        lastResult = result;
        Level level = level();
        lastResultTick = level == null ? 0L : level.getGameTime();
        // the paths that shared it are their own before anybody hears how it ended
        endPathObservers();
        for (PathFollower.Listener listener : List.copyOf(listeners)) {
            try {
                listener.onRequestFinished(id, result);
            } catch (RuntimeException e) {
                warnListenerThrew("path following", listener, e);
            }
        }
    }

    /** A listener that threw, said once per listener class and exception, with where it threw. */
    public static void warnListenerThrew(String what, Object listener, RuntimeException e) {
        String key = "listener-" + what + "-" + listener.getClass().getName() + "-"
                + e.getClass().getName();
        if (!WarnOnce.said(key)) {
            WarnOnce.warn(key, "[es] a {} listener threw; the other listeners were still told", what);
            EntityStudio.LOGGER.warn("[es] where it threw", e);
        }
    }

    // ---- doors ----

    /** The block a path point stands in: the one at its feet. */
    private static BlockPos blockAt(NavPath path, int index) {
        return BlockPos.containing(path.x(index), path.y(index) + 1.0E-3, path.z(index));
    }

    /** Opens the door of point {@code index}, or asks for a way round when it cannot. */
    private void openDoor(Entity host, int index) {
        NavPath path = follower.path();
        Level level = level();
        if (path == null || level == null || agent == null) {
            return;
        }
        BlockPos pos = blockAt(path, index);
        if (!NavDoors.isDoorway(level.getBlockState(pos))) {
            // nothing there to open any more: walk on
            follower.doorOpened(index);
            return;
        }
        if (NavDoors.open(level, pos, host, agent)) {
            if (!doorsToClose.contains(pos)) {
                doorsToClose.add(pos);
            }
            follower.doorOpened(index);
        } else {
            // locked to this body now (an iron door put in, the capability taken away): find another way
            repath(NavPathEvent.UPDATED_DUE_TO_NAVIGATION_CHANGED);
        }
    }

    /**
     * Closes the doors it went through once it is clear of them and past them, as a villager does
     * ({@code InteractWithDoor}); one somebody else is in, or that it has walked far from, is left as it is.
     */
    private void closeDoorsBehind(Entity host) {
        if (doorsToClose.isEmpty()) {
            return;
        }
        Level level = level();
        if (level == null) {
            return;
        }
        NavPath path = follower.path();
        AABB box = host.getBoundingBox();
        for (int i = doorsToClose.size() - 1; i >= 0; i--) {
            BlockPos pos = doorsToClose.get(i);
            if (!closeDoorsBehind
                    || !NavDoors.isDoorway(level.getBlockState(pos))
                    || !pos.getCenter().closerThan(host.position(), DOOR_FORGET_DISTANCE)) {
                doorsToClose.remove(i);
                continue;
            }
            if (box.intersects(new AABB(pos)) || stillAhead(path, pos)) {
                continue;
            }
            if (!NavDoors.othersInDoorway(level, pos, host)) {
                NavDoors.close(level, pos, host);
            }
            doorsToClose.remove(i);
        }
    }

    /** Whether the doorway at {@code pos} is still to be gone through, or is the point being walked to. */
    private boolean stillAhead(@Nullable NavPath path, BlockPos pos) {
        if (path == null || follower.status() == PathFollowingStatus.IDLE) {
            return false;
        }
        for (int i = Math.max(0, follower.segmentEnd() - 1); i < path.size(); i++) {
            if (blockAt(path, i).equals(pos)) {
                return i >= follower.segmentEnd();
            }
        }
        return false;
    }

    /**
     * <b>The follower's point adjuster</b>: a doorway — and the point before it, the body's approach — lie on the
     * doorway's clear middle across the way through, read from the door as it is now. An open door's panel lies along
     * one side, so that middle is 3/32 off the column's, and a body 13/16 wide has 1/80 to spare (doc 50 §5.3).
     *
     * <p>A point on a ladder is a doorway standing up: the ladder's plate takes 3/16 of its column, and a body centred
     * there rubs it all the way up — and, come to it from above, stands on it and never drops in (G3b, the ladder
     * walked down). Its points lie on the clear middle of the column too, both ways across — worked out once a path:
     * a ladder changed is a section changed, and a new path.
     */
    private void alignWithDoorway(NavPath path, int index, double[] xyz) {
        Level level = level();
        Entity host = hostEntity();
        if (level == null || host == null) {
            return;
        }
        if (path.kind(index) == NavPath.CLIMB) {
            if (laddersOf != path) {
                laddersOf = path;
                ladderAt = new double[path.size() * 2];
                Arrays.fill(ladderAt, Double.NaN);
            }
            if (Double.isNaN(ladderAt[index * 2])) {
                BlockPos pos = blockAt(path, index);
                ladderAt[index * 2] = NavDoors.gapOffset(level, pos, host, Direction.Axis.Z);
                ladderAt[index * 2 + 1] = NavDoors.gapOffset(level, pos, host, Direction.Axis.X);
            }
            xyz[0] = Math.floor(path.x(index)) + 0.5 + ladderAt[index * 2];
            xyz[2] = Math.floor(path.z(index)) + 0.5 + ladderAt[index * 2 + 1];
            return;
        }
        if (doorsOf != path) {
            doorsOf = path;
            doorAt = new boolean[path.size()];
            for (int i = 1; i < path.size(); i++) {
                doorAt[i] = NavDoors.isDoor(level.getBlockState(blockAt(path, i)));
            }
        }
        int door = doorAt[index] ? index : index + 1 < path.size() && doorAt[index + 1] ? index + 1 : -1;
        if (door <= 0) {
            return;
        }
        double ax = path.x(door - 1);
        double az = path.z(door - 1);
        double dx = path.x(door) - ax;
        double dz = path.z(door) - az;
        Direction.Axis along = Math.abs(dx) >= Math.abs(dz) ? Direction.Axis.X : Direction.Axis.Z;
        if (index != door && (along == Direction.Axis.X ? Math.abs(dz) : Math.abs(dx)) > 1.0E-6) {
            return; // the approach is not straight along the doorway's axis: leave it be
        }
        double offset = NavDoors.gapOffset(level, blockAt(path, door), host, along);
        if (along == Direction.Axis.X) {
            xyz[2] = Math.floor(path.z(door)) + 0.5 + offset;
        } else {
            xyz[0] = Math.floor(path.x(door)) + 0.5 + offset;
        }
    }

    // ---- siblings ----

    @Nullable
    NavMoverComponent navMover() {
        return owner() == null ? null : owner().getComponentInParent(NavMoverComponent.class);
    }

    /** The follower itself, for the mover's side of the same tick. */
    PathFollower follower() {
        return follower;
    }
}
