package com.lowdragmc.entitystudio.core.navigation.follow;

import com.lowdragmc.entitystudio.core.navigation.NavLinkCustom;
import com.lowdragmc.entitystudio.core.navigation.NavPath;
import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Following a path</b> — Unreal's {@code UPathFollowingComponent}, the part of it that knows no world (doc 50 §5.4,
 * §5.5): the request and its id, the state machine, which point is being walked to and when it counts as reached,
 * what the body is asked to do to get there — by the kind of move the path says it is — and when it is stuck.
 *
 * <p>Pure: told about the body each tick ({@link Body}), it answers with what to ask the mover for ({@link Command}).
 * The world's part — finding paths, opening doors, lining a body up with a doorway — is its owner's, through
 * {@link Command#repath} / {@link #setPath}, {@link Command#door} / {@link #doorOpened} and {@link PointAdjuster}.
 *
 * <h2>As Unreal</h2>
 *
 * <ul>
 *   <li>A request gets a new id from one global count from 1. One made while another is under way ends that one
 *       {@code ABORTED | NEW_REQUEST}, its velocity kept. Asking again for a paused request's own path and goal
 *       resumes it, keeping its id.</li>
 *   <li>A move that ends tells its listener <b>at once</b>, after the follower has reset — so the listener may ask
 *       for the next move from inside. With {@link #stopMovementOnFinish} (back to true with every request) the mover
 *       is asked to stop — unless the body is in the air.</li>
 *   <li>A point along the way is reached when the body has gone past it ({@code dot(point − feet, way) < 0}) or
 *       stands on it; the goal when the body is within the acceptance radius of it across — plus its own radius
 *       × 1.1 when the request says so, plus the goal's radius — and within the goal's half height plus its own
 *       × 1.05 up or down. The goal is looked for only on the points within the acceptance radius of the path's end,
 *       along it.</li>
 *   <li>Asked for a velocity, the body is asked for where it should be next tick: along the way at least its full
 *       speed (Unreal's {@code bForceMaxSpeed}), into the goal no faster than gets it there.</li>
 *   <li>Nothing is judged while the body is in the air: not the goal, not the points, not being stuck (Unreal's
 *       {@code CanStopPathFollowing = !IsFalling}). It is still steered.</li>
 *   <li>Stuck: the feet sampled every {@link #blockDetectionInterval} of the world's time, on the ground, and all of
 *       the last {@link #blockDetectionSampleCount} within {@link #blockDetectionDistance} of their middle ⇒
 *       {@code BLOCKED}. Pausing and new paths keep the samples.</li>
 *   <li>Waiting for a path longer than {@link #waitingTimeout} ⇒ {@code INVALID}.</li>
 *   <li>A new path for a move under way (the way changed, the goal moved) is followed from where the body is; until
 *       it comes, the old one is.</li>
 * </ul>
 *
 * <h2>Not as Unreal (doc 50 §5.5)</h2>
 *
 * <ul>
 *   <li>Paths are found on a worker, so a request is usually made without one and waits for {@link #setPath}. A
 *       request that replaces one under way carries on along the old path meanwhile — what Unreal's synchronous
 *       search never needs, and what keeps a body chasing something from stopping every time it is asked again.</li>
 *   <li>The end of a partial path is not the goal: a new path is asked for there once (more of the world may be
 *       known by now); a partial one that ends no nearer ends the move {@code BLOCKED | PARTIAL_PATH}, not Unreal's
 *       {@code Success}.</li>
 *   <li>Ground not built yet is gone on into (doc 50 §5.8; Unreal has no such ground — it refuses the move): at the
 *       end of a {@linkplain NavPath#isFrontier frontier} path the new one is waited for while the ground past it is
 *       built ({@link #awaitingGround}), and taken if it goes on from there at all, whichever way ({@link #takes});
 *       from its first frontier path, a move that has walked {@link #EXPLORE_FACTOR} times the way its goal lay then —
 *       never more than {@link #EXPLORE_DETOUR_MAX} past straight — and {@link #EXPLORE_MIN} blocks more, without a
 *       whole path gives up, {@code BLOCKED | PARTIAL_PATH}.</li>
 *   <li>Nothing ends on a ladder: a body that lets go there slides back down.</li>
 *   <li>A body that leaves its way — knocked aside, fallen off — asks for a new path; Unreal looks only on resume.</li>
 *   <li>Each kind of move is done as itself: a jump pressed at the take-off, a ladder climbed with the jump held, a
 *       swim with the vertical asked for, a door opened before it is gone through.</li>
 *   <li>The goal's radius counts while following, not only before (Unreal drops it there: a body chasing another
 *       stops only when it bumps into it).</li>
 *   <li>A request made from inside the notice that a request is being replaced is refused: the one replacing it is
 *       being made right then, and wins. Unreal takes it and silently drops it a moment later.</li>
 *   <li>A smart link that takes the body has it whole until it says it is done ({@link #finishUsingCustomLink}):
 *       nothing asked of the mover, nothing judged — stuck, off its way, the goal (doc 60 §6 ②). Unreal's interface
 *       says so; its path following still steers, and still judges a body standing at the link stuck. On any link a
 *       new path waits for the body to be off it, as Unreal's {@code ShouldPostponePathUpdates} — and is found again
 *       from there rather than followed from before the link.</li>
 * </ul>
 *
 * <p>One per body; the server's thread.
 */
public final class PathFollower {

    /** Told when a move ends — Unreal's {@code FMoveComplete}. */
    @FunctionalInterface
    public interface Listener {
        void onRequestFinished(long requestId, PathFollowingResult result);
    }

    /**
     * Moves a point of the path to where the body should really aim for it — a doorway's clear middle, which is not
     * its column's (doc 50 §5.3). Gets the point in {@code xyz} and writes it back; leaves an ordinary one alone.
     */
    @FunctionalInterface
    public interface PointAdjuster {
        void adjust(NavPath path, int index, double[] xyz);
    }

    /** Who takes a body across the smart link numbered {@code id} now, or null — a simple link, or one gone (doc 60). */
    @FunctionalInterface
    public interface LinkResolver {
        @Nullable
        NavLinkCustom custom(int id);
    }

    /**
     * <b>Where a move goes</b>: the place reached at its end, and how near is near enough.
     *
     * @param x                        where the reach test measures to — a place, or the middle of a body
     * @param acceptanceRadius         how near across is near enough, blocks; {@link #DEFAULT_ACCEPTANCE_RADIUS} for
     *                                 a tenth of the body's radius (Unreal's −1)
     * @param reachIncludesAgentRadius the body's own radius × 1.1 counts too ({@code bReachTestIncludesAgentRadius})
     * @param goalRadius               the goal's own radius, for a goal that is a body and a request that counts it;
     *                                 0 otherwise
     * @param goalHalfHeight           the goal's half height, for a goal that is a body; 0 for a place
     */
    public record Goal(
            double x,
            double y,
            double z,
            float acceptanceRadius,
            boolean reachIncludesAgentRadius,
            float goalRadius,
            float goalHalfHeight) {

        /** A place, reached when the body stands within its radius × 1.1 of it — the defaults of every entry point. */
        public static Goal at(double x, double y, double z) {
            return new Goal(x, y, z, DEFAULT_ACCEPTANCE_RADIUS, true, 0f, 0f);
        }

        /** The same goal, somewhere else — one that moves. */
        public Goal movedTo(double x, double y, double z) {
            return new Goal(x, y, z, acceptanceRadius, reachIncludesAgentRadius, goalRadius, goalHalfHeight);
        }
    }

    /** What the follower is told about the body each tick. */
    public static final class Body {
        /** Where its feet are: the middle of the bottom of its box. */
        public double x;

        public double y;
        public double z;
        /** Half its width, and half its height, in blocks. */
        public float radius;

        public float halfHeight;
        /** The highest rise it walks up. */
        public float stepHeight;
        /** About as fast as it goes now, blocks a second — asked along the way so it never slows at a point. */
        public float speed;
        /** Falling or jumping: nothing is judged ({@code CanStopPathFollowing}), it is only steered. */
        public boolean airborne;

        public boolean swimming;
        public boolean climbing;
    }

    /** What the body is asked to do this tick — written by {@link #follow}. */
    public static final class Command {
        /** Whether there is anything to ask: false while idle, paused or waiting with nothing to carry on along. */
        public boolean active;
        /** Ask for a stop, once: a move ended, or was paused. */
        public boolean stop;
        /** The world velocity to ask for, blocks a second. */
        public double vx;

        public double vy;
        public double vz;
        /** Hold the jump: pressed at a take-off, held up a ladder. */
        public boolean jump;
        /** Let go of what is underfoot — down into scaffolding from its top. */
        public boolean descend;
        /** Which way across it is going, a unit vector; both zero when it is not going anywhere. */
        public double faceX;

        public double faceZ;
        /** The index of the point whose door is to be opened before the body goes on, or −1. */
        public int door = -1;
        /** Ask for a new path from where the body is: it left its way, or stands at the end of a partial one. */
        public boolean repath;

        public void clear() {
            active = false;
            stop = false;
            vx = 0;
            vy = 0;
            vz = 0;
            jump = false;
            descend = false;
            faceX = 0;
            faceZ = 0;
            door = -1;
            repath = false;
        }
    }

    /** Any request, or the current one — Unreal's {@code FAIRequestID::AnyRequest}. */
    public static final long ANY_REQUEST = 0L;
    /** No request — Unreal's {@code FAIRequestID::InvalidRequest}. */
    public static final long INVALID_REQUEST = -1L;
    /** A tenth of the body's radius — Unreal's {@code UPathFollowingComponent::DefaultAcceptanceRadius}. */
    public static final float DEFAULT_ACCEPTANCE_RADIUS = -1f;

    private static final AtomicLong NEXT_REQUEST = new AtomicLong(1L);

    /** Unreal's {@code MinAgentRadiusPct}: the body's radius counts this much in the reach test. */
    public static final float AGENT_RADIUS_PCT = 1.1f;
    /** Unreal's {@code MinAgentHalfHeightPct}. */
    public static final float AGENT_HALF_HEIGHT_PCT = 1.05f;
    /** A point along the way is stood on within this much of the body's radius (Unreal: 0, plus 0.05 of it). */
    private static final float WAYPOINT_RADIUS_PCT = 0.05f;
    /** ...and within this much up or down: points are on floors, and a body on one is on it. */
    private static final double STAND_HEIGHT = 0.5;
    /**
     * ...and a rung within this much: a body centred on a ladder is under every rung of it, and half a block short
     * of one is not there yet — going on early lets go of the jump that holds it up (G3b review S7).
     */
    private static final double CLIMB_STAND_HEIGHT = 0.1;
    /** A take-off is reached this near across: the jump is pressed from here, the body still moving. */
    private static final double TAKE_OFF_REACH = 0.35;
    /** The point before a shut door is stood on within this much: the body goes straight through from it. */
    private static final double DOOR_FRONT_REACH = 0.1;
    /** A take-off or the front of a door gone past this near across counts as reached. */
    private static final double PASSED_REACH = 1.0;
    /** The body has left its way when it is this far across from the line it should be on (doc 50 §5.5 5). */
    private static final double OFF_PATH_DISTANCE = 1.0;
    /**
     * ...or, walking or swimming, this far below the lower of the segment's two ends — a block's fall off a ledge
     * — or {@link #OFF_PATH_ABOVE} above the higher. Not against the straight line between them: a straightened
     * walk up stairs and on across a floor is a block or two above that line where the stairs end (G3b review S6).
     * The path's own — straightening holds a line to the same.
     */
    private static final double OFF_PATH_BELOW = NavPath.BELOW_SEGMENT;

    private static final double OFF_PATH_ABOVE = NavPath.ABOVE_SEGMENT;
    /** Nearer a point than this across, which way it lies is noise: the facing is left as it is. */
    private static final double FACE_MIN = 0.1;
    /**
     * A move going on through ground not built yet (doc 50 §5.8) gives up — {@code BLOCKED | PARTIAL_PATH} — once it
     * has walked this many times as far as its goal lay across when it set off, and {@link #EXPLORE_MIN} blocks more:
     * a goal nobody can reach is not walked round for ever, the ground forgotten behind it looking walkable again. The
     * way round grows with the way there only so far: never more than {@link #EXPLORE_DETOUR_MAX} longer than straight
     * — what a body walks while the ground it saw is kept, two minutes, near enough; past that, ground it turned back
     * from is forgotten and may be gone round again (review D6: 300 blocks across water from an island, a body went
     * round its shore for ten minutes).
     */
    private static final double EXPLORE_FACTOR = 8.0;

    private static final double EXPLORE_MIN = 128.0;
    private static final double EXPLORE_DETOUR_MAX = 448.0;
    /** Farther than this across in a tick is no walk: a teleport, or a body knocked far away. */
    private static final double FLUNG = 4.0;
    /** {@link #preciseCheckFrom} not worked out yet for this path. */
    private static final int UNKNOWN_INDEX = Integer.MIN_VALUE;
    /** A ladder's next point this much above: the jump is held to climb; this much below, let go. */
    private static final double CLIMB_HOLD = 0.05;
    /** The most samples stuck detection keeps. */
    private static final int MAX_SAMPLES = 64;

    // ---- settings: Unreal's defaults, in blocks and seconds ----

    /** Unreal's {@code bUseBlockDetection}. */
    public boolean useBlockDetection = true;
    /** Unreal's {@code BlockDetectionDistance}: 10 cm. */
    public float blockDetectionDistance = 0.1f;
    /** Unreal's {@code BlockDetectionInterval}. */
    public float blockDetectionInterval = 0.5f;
    /** Unreal's {@code BlockDetectionSampleCount}; at most 64. */
    public int blockDetectionSampleCount = 10;
    /** Unreal's {@code WaitingTimeout}: how long a path is waited for. */
    public float waitingTimeout = 1f;
    /** Ask the mover to stop when a move ends — Unreal's {@code bStopMovementOnFinish}, back to true with every request. */
    public boolean stopMovementOnFinish = true;

    // ---- the request ----
    private PathFollowingStatus status = PathFollowingStatus.IDLE;
    private long requestId = INVALID_REQUEST;

    @Nullable
    private Listener listener;

    @Nullable
    private PointAdjuster adjuster;

    @Nullable
    private Goal goal;
    /** What the body is steered along: the request's path — or, while it waits for one, the request's it replaced. */
    @Nullable
    private NavPath path;
    /** {@link #path} is the replaced request's, carried on along until this one's comes. */
    private boolean bridging;
    /** The point walked to, by index; the one before it is where the segment starts. */
    private int segmentEnd;
    /**
     * The goal is looked for only once the point walked to is past this one — Unreal's
     * {@code PreciseAcceptanceRadiusCheckStartNodeIndex}: the points within the acceptance radius of the path's end,
     * along it. Before that, a way that passes near the goal on the wrong side of a wall is not there yet.
     */
    private int preciseCheckFrom = UNKNOWN_INDEX;

    private float waited;
    private boolean pendingStop;
    private boolean lastMoveReachedGoal;
    /** A new path is asked for and not yet here. */
    private boolean repathPending;
    /** Standing at the end of a partial path, a new one asked for. */
    private boolean atPartialEnd;

    @Nullable
    private NavPath partialPath;

    private float partialWaited;
    /** A request replacing this one is being made: refuse requests from inside the notice. */
    private boolean superseding;
    // ---- doing the moves ----
    private boolean jumpHeldLastTick;
    /** The door of {@link #segmentEnd} is open. */
    private boolean doorOpen;
    // ---- links (doc 60 §3.2) ----
    @Nullable
    private LinkResolver linkResolver;
    /** What a smart link is told the body's path following is — the owner's, as Unreal's hands over its component. */
    private Object linkUser = this;
    /** The smart link that has the body, while it does — Unreal's {@code CurrentCustomLinkOb}. */
    @Nullable
    private NavLinkCustom currentLink;
    /** The body was stopped as the smart link took it. */
    private boolean stoppedForLink;
    /** A path that came while the body was on a link: dropped, and a new one asked for once it is off it. */
    private boolean repathAfterLink;
    /**
     * The segment last begun ({@link #beginSegment}): a resumed move begins it again only if it is another — a smart
     * link already had the body there (review H2), as Unreal's {@code ResumeMove} sets the segment again only for a
     * body that moved or a path that changed.
     */
    @Nullable
    private NavPath begunPath;

    private int begunSegment = -1;
    // ---- stuck ----
    private final double[] samples = new double[3 * MAX_SAMPLES];
    private int sampleCount;
    private int sampleNext;
    private float sinceSample;

    private final double[] scratch = new double[3];
    /** Where the body's feet are this tick, and whether it is in the air — for {@link #point}. */
    private double bodyY;

    private boolean bodyAirborne;
    // ---- going on through ground not built yet: since when, how far across it may walk, how far it has ----
    private boolean exploring;
    private double exploreLimit;
    private double walked;
    private double lastX;
    private double lastZ;

    public PathFollowingStatus status() {
        return status;
    }

    /** The request under way, or {@link #INVALID_REQUEST}. */
    public long requestId() {
        return requestId;
    }

    /** The path being followed — while a request waits, the one it replaced, carried on along — or null. */
    @Nullable
    public NavPath path() {
        return path;
    }

    /** Whether {@link #path} is the request's own. */
    public boolean followingOwnPath() {
        return path != null && !bridging;
    }

    @Nullable
    public Goal goal() {
        return goal;
    }

    /** The index of the point being walked to. */
    public int segmentEnd() {
        return segmentEnd;
    }

    /**
     * Where the body is steered now — Unreal's {@code GetCurrentTargetLocation}, its {@code CurrentDestination}: the
     * point walked to as it is really aimed for, a doorway's or a ladder's on its clear middle, and on the last
     * segment of a whole path the goal itself, wherever it has gone since. x y z, a new array; null with no path.
     */
    @Nullable
    public double[] aim() {
        NavPath path = this.path;
        if (path == null || path.size() == 0) {
            return null;
        }
        return point(path, Math.min(segmentEnd, path.size() - 1)).clone();
    }

    /**
     * How near {@code goal} a body {@code agentRadius} wide has to be, across the ground, to be there — the reach
     * test's radius: Unreal's acceptance radius (a tenth of the body's radius by default), the goal's radius when it
     * counts, and 1.1 of the body's when that counts.
     */
    public static double reachRadius(Goal goal, double agentRadius) {
        double radius =
                (goal.acceptanceRadius() < 0f ? agentRadius * 0.1 : goal.acceptanceRadius()) + goal.goalRadius();
        return goal.reachIncludesAgentRadius() ? radius + agentRadius * AGENT_RADIUS_PCT : radius;
    }

    /** Whether the last move to end got to its goal — Unreal's {@code bLastMoveReachedGoal}. */
    public boolean lastMoveReachedGoal() {
        return lastMoveReachedGoal;
    }

    /** Whether a new path has been asked for and not come. */
    public boolean isRepathPending() {
        return repathPending;
    }

    /** Whether it stands at the end of a partial path, a new one asked for there. */
    public boolean isAtPartialEnd() {
        return atPartialEnd;
    }

    public void setListener(@Nullable Listener listener) {
        this.listener = listener;
    }

    public void setPointAdjuster(@Nullable PointAdjuster adjuster) {
        this.adjuster = adjuster;
    }

    /** Where smart links are looked up, and what they are told the body's path following is. */
    public void setLinks(@Nullable LinkResolver resolver, Object user) {
        this.linkResolver = resolver;
        this.linkUser = user;
    }

    /**
     * Whether the body is on a link: walking to its end, or the smart link taking it there — Unreal's
     * {@code HasStartedNavLinkMove}, which postpones a new path ({@code ShouldPostponePathUpdates}).
     */
    public boolean isOnLink() {
        NavPath path = this.path;
        // not at the end of a partial path a link ends: the way on from there is what it waits for (review M2)
        return status == PathFollowingStatus.MOVING
                && !bridging
                && !atPartialEnd
                && path != null
                && segmentEnd < path.size()
                && path.kind(segmentEnd) == NavPath.LINK;
    }

    /** The smart link that has the body now, or null. */
    @Nullable
    public NavLinkCustom currentLink() {
        return currentLink;
    }

    /**
     * <b>The smart link is done with the body</b> — Unreal's {@code FinishUsingCustomLink}, what a link's Resume Path
     * Following calls: told so, and the body walked on toward the link's end from wherever it is — at once past it, if
     * the link put it there. Nothing for a link that has not got the body.
     */
    public void finishUsingCustomLink(@Nullable NavLinkCustom link) {
        if (link != null && link == currentLink) {
            releaseLink();
        }
    }

    /** The smart link told it has the body no more. */
    private void releaseLink() {
        NavLinkCustom link = currentLink;
        currentLink = null;
        stoppedForLink = false;
        if (link != null) {
            try {
                link.onLinkMoveFinished(linkUser);
            } catch (RuntimeException e) {
                // its own mistake: the body goes on all the same
                com.lowdragmc.entitystudio.core.util.WarnOnce.warn(
                        "nav-link-finished-" + link.getClass().getName(),
                        "[es] navigation link {} threw on being told a body is done with it: {}",
                        link,
                        e.toString());
            }
        }
    }

    /**
     * The segment into point {@link #segmentEnd} is begun: one across a link, from its start — Unreal's
     * {@code StartUsingCustomLink} on the segment whose start is a link's: a smart link asked whether it takes the body
     * across, one that had it before told it has it no more.
     */
    private void beginSegment(NavPath path) {
        if (currentLink != null) {
            releaseLink();
        }
        begunPath = path;
        begunSegment = segmentEnd;
        if (segmentEnd >= path.size() || path.kind(segmentEnd) != NavPath.LINK || linkResolver == null) {
            return;
        }
        NavLinkCustom link = linkResolver.custom(path.link(segmentEnd));
        if (link == null) {
            return;
        }
        currentLink = link;
        boolean moves;
        try {
            moves = link.onLinkMoveStarted(linkUser, path.x(segmentEnd), path.y(segmentEnd), path.z(segmentEnd));
        } catch (RuntimeException e) {
            com.lowdragmc.entitystudio.core.util.WarnOnce.warn(
                    "nav-link-started-" + link.getClass().getName(),
                    "[es] navigation link {} threw on a body coming to it; walked across as a simple one: {}",
                    link,
                    e.toString());
            moves = false;
        }
        if (!moves) {
            currentLink = null;
        } else {
            stoppedForLink = false;
            clearSamples();
        }
    }

    // ---- requests ----

    /**
     * <b>Starts a move</b> — Unreal's {@code RequestMove}. With no {@code path} it waits for {@link #setPath}, carrying
     * on along the path of the request it replaces meanwhile.
     *
     * @param replacedFlags what the request this replaces ends with, besides {@code USER_ABORT | NEW_REQUEST} —
     *                      {@code FORCED_SCRIPT} from a script's move, as Unreal's AI controller says
     * @return the request's id; {@link #INVALID_REQUEST} for a negative acceptance radius other than the default, and
     *         when asked from inside the notice that a request is being replaced
     */
    public long requestMove(@Nullable NavPath path, Goal goal, int replacedFlags) {
        if (superseding || goal.acceptanceRadius() < 0f && goal.acceptanceRadius() != DEFAULT_ACCEPTANCE_RADIUS) {
            return INVALID_REQUEST;
        }
        if (status == PathFollowingStatus.PAUSED
                && path != null
                && path == this.path
                && !bridging
                && goal.equals(this.goal)) {
            // the same request again: resumed, keeping its id — the one case Unreal reuses one
            resumeMove(requestId);
            return requestId;
        }
        NavPath carried = null;
        int carriedSegment = 0;
        if (status == PathFollowingStatus.MOVING || status == PathFollowingStatus.WAITING && bridging) {
            carried = this.path;
            carriedSegment = segmentEnd;
        }
        if (status != PathFollowingStatus.IDLE) {
            // the move under way ends, its velocity kept: the new one takes over from here
            stopMovementOnFinish = false;
            superseding = true;
            try {
                finish(PathFollowingResult.of(
                        PathFollowingResult.Code.ABORTED,
                        PathFollowingResult.NEW_REQUEST | replacedFlags & PathFollowingResult.USER_ABORT_FLAG_MASK));
            } finally {
                superseding = false;
            }
        }
        stopMovementOnFinish = true;
        reset();
        requestId = NEXT_REQUEST.getAndIncrement();
        this.goal = goal;
        if (path != null) {
            startOn(path);
        } else {
            status = PathFollowingStatus.WAITING;
            if (carried != null) {
                this.path = carried;
                bridging = true;
                segmentEnd = carriedSegment;
            }
        }
        return requestId;
    }

    /**
     * <b>A move that ends as soon as it starts</b> — Unreal's {@code RequestMoveWithImmediateFinish}: a new id, and
     * the listener told {@code result} at once. For a body already at its goal. A request under way ends
     * {@code ABORTED | NEW_REQUEST} and {@code replacedFlags} — as {@link #requestMove}'s — and the body is stopped.
     *
     * @return the id; {@link #INVALID_REQUEST} when asked from inside the notice that a request is being replaced
     */
    public long requestMoveWithImmediateFinish(PathFollowingResult result, int replacedFlags) {
        if (superseding) {
            return INVALID_REQUEST;
        }
        if (status != PathFollowingStatus.IDLE) {
            stopMovementOnFinish = true;
            superseding = true;
            try {
                finish(PathFollowingResult.of(
                        PathFollowingResult.Code.ABORTED,
                        PathFollowingResult.NEW_REQUEST | replacedFlags & PathFollowingResult.USER_ABORT_FLAG_MASK));
            } finally {
                superseding = false;
            }
        }
        stopMovementOnFinish = true;
        reset();
        requestId = NEXT_REQUEST.getAndIncrement();
        long id = requestId;
        if (result.isSuccess()) {
            lastMoveReachedGoal = true;
        }
        finish(result);
        return id;
    }

    /**
     * <b>The path</b>: the one a waiting request waited for, or a new one for a move under way — Unreal's path events
     * {@code UpdatedDue…}. Followed from where the body is; a paused move takes it and stays paused.
     */
    public void setPath(NavPath path) {
        if (status == PathFollowingStatus.IDLE) {
            return;
        }
        repathPending = false;
        if (isOnLink()) {
            // found from before the link: a new one once the body is off it, as Unreal postpones path updates on one
            repathAfterLink = true;
            return;
        }
        if (atPartialEnd) {
            if (!takes(path)) {
                // asked again at the end of a partial path, and still partial, getting no further: as near as there is
                // a way. A whole one is taken however near its end lies across — the goal may be right overhead, up
                // stairs that were not known before (G3b review S5)
                finish(PathFollowingResult.of(PathFollowingResult.Code.BLOCKED, PathFollowingResult.PARTIAL_PATH));
                return;
            }
            atPartialEnd = false;
            partialPath = null;
        }
        if (status == PathFollowingStatus.PAUSED) {
            this.path = path;
            bridging = false;
            segmentEnd = Math.min(1, path.size() - 1);
            preciseCheckFrom = UNKNOWN_INDEX;
            doorOpen = false;
            return;
        }
        startOn(path);
    }

    /**
     * <b>No path could be found</b> for this request: one waited for ends {@code INVALID}, a new one for a move under
     * way ends it {@code ABORTED} (Unreal: {@code RePathFailed}, then {@code InvalidPath} the tick after) — both with
     * {@code INVALID_PATH}; at the end of a partial path, {@code BLOCKED | PARTIAL_PATH}.
     */
    public void pathNotFound() {
        if (status == PathFollowingStatus.IDLE) {
            return;
        }
        repathPending = false;
        if (atPartialEnd) {
            finish(PathFollowingResult.of(PathFollowingResult.Code.BLOCKED, PathFollowingResult.PARTIAL_PATH));
            return;
        }
        boolean hadOwn = path != null && !bridging;
        finish(PathFollowingResult.of(
                hadOwn ? PathFollowingResult.Code.ABORTED : PathFollowingResult.Code.INVALID,
                PathFollowingResult.INVALID_PATH));
    }

    /** A new path is being found for this request by somebody else (the way changed, the goal moved). */
    public void repathRequested() {
        if (status != PathFollowingStatus.IDLE) {
            repathPending = true;
        }
    }

    /**
     * Whether {@link #setPath} takes {@code path} now rather than ending the move: always — but at the end of a partial
     * path, where a partial one has to end nearer the goal; or, when either is a frontier path, go on from there at
     * all, whichever way: round a wall found there it leads away from the goal for a while (doc 50 §5.8). Asked by
     * whoever finds the path, to wait for the ground past the end rather than hand over one that would end the move.
     */
    public boolean takes(NavPath path) {
        if (!atPartialEnd || !path.isPartial()) {
            return true;
        }
        return partialPath != null && (partialPath.isFrontier() || path.isFrontier())
                ? movedOn(path, partialPath)
                : nearer(path, partialPath);
    }

    /**
     * The new path for the end of a partial path waits for the ground past that end to be built (doc 50 §5.8): the
     * wait for it starts over each tick this is said, so it is not given up on while the ground is coming.
     */
    public void awaitingGround() {
        if (atPartialEnd) {
            partialWaited = 0f;
        }
    }

    /**
     * <b>Stops the move</b>, and the body — Unreal's {@code AbortMove}: nothing when idle or when {@code requestId} is
     * neither this one's nor {@link #ANY_REQUEST}. It ends {@code ABORTED} with {@code flags}, less the outcome bits.
     */
    public boolean abortMove(int flags, long requestId) {
        return abortMove(flags, requestId, false);
    }

    /** {@link #abortMove(int, long)}, keeping the body's velocity when {@code keepVelocity} — Unreal's {@code VelocityMode}. */
    public boolean abortMove(int flags, long requestId, boolean keepVelocity) {
        if (status == PathFollowingStatus.IDLE || !matches(requestId)) {
            return false;
        }
        stopMovementOnFinish = !keepVelocity;
        finish(PathFollowingResult.of(
                PathFollowingResult.Code.ABORTED, flags & PathFollowingResult.USER_ABORT_FLAG_MASK));
        return true;
    }

    /** Pauses the move, keeping it, and stops the body — Unreal's {@code PauseMove}. */
    public boolean pauseMove(long requestId) {
        if (status == PathFollowingStatus.IDLE || status == PathFollowingStatus.PAUSED || !matches(requestId)) {
            return false;
        }
        status = PathFollowingStatus.PAUSED;
        pendingStop = true;
        return true;
    }

    /** Takes a paused move up again — Unreal's {@code ResumeMove}, only for a paused one. */
    public boolean resumeMove(long requestId) {
        if (status != PathFollowingStatus.PAUSED || !matches(requestId)) {
            return false;
        }
        if (path == null || bridging) {
            status = PathFollowingStatus.WAITING;
            waited = 0f;
        } else {
            status = PathFollowingStatus.MOVING;
            if (currentLink == null && (begunPath != path || begunSegment != segmentEnd)) {
                beginSegment(path);
            }
        }
        return true;
    }

    /** Where the goal is now — a body that moves: the last point of a whole path is walked to it, wherever it goes. */
    public void setGoalLocation(double x, double y, double z) {
        if (goal != null) {
            goal = goal.movedTo(x, y, z);
        }
    }

    /** The door of point {@code index} is open now; the body may go through. */
    public void doorOpened(int index) {
        if (index == segmentEnd) {
            doorOpen = true;
        }
    }

    // ---- following ----

    /**
     * <b>One tick</b>: whether the goal or the point walked to is reached, whether the body is stuck or off its way —
     * and what to ask the mover for, written into {@code out}.
     */
    public void follow(Body body, float dt, Command out) {
        out.clear();
        bodyY = body.y;
        bodyAirborne = body.airborne;
        if (pendingStop) {
            pendingStop = false;
            stopUnlessInTheAir(body, out);
        }
        switch (status) {
            case IDLE, PAUSED -> {
                return;
            }
            case WAITING -> {
                waited += dt;
                if (waited > waitingTimeout) {
                    finish(PathFollowingResult.of(PathFollowingResult.Code.INVALID, PathFollowingResult.INVALID_PATH));
                    if (consumeStop()) {
                        stopUnlessInTheAir(body, out);
                    }
                    return;
                }
                if (path != null) {
                    // carrying on along the replaced request's way until this one's comes, judging nothing
                    if (!body.airborne) {
                        advancePast(body, path);
                    }
                    steer(body, path, dt, out);
                }
                return;
            }
            default -> {}
        }
        NavPath path = this.path;
        if (path == null) {
            return;
        }
        if (currentLink != null) {
            if (linkResolver == null
                    || segmentEnd >= path.size()
                    || linkResolver.custom(path.link(segmentEnd)) != currentLink) {
                // the link that took the body is gone — its body removed, switched off: let go, walked on as a simple
                // one, rather than held for good (review H1)
                releaseLink();
            } else {
                // the smart link has the body: nothing asked of the mover — stopped once — and nothing judged, however
                // long it takes (doc 60 §6 ②)
                if (!stoppedForLink) {
                    stoppedForLink = true;
                    stopUnlessInTheAir(body, out);
                }
                clearSamples();
                return;
            }
        }
        measureExploring(body, path);
        // stuck detection keeps the world's time, as Unreal's: in the air the feet are not sampled, but the time goes
        // on — a jump that fails over and over is stuck too (G3b review S9)
        sinceSample += dt;
        if (!body.airborne) {
            if (atPartialEnd) {
                partialWaited += dt;
                if (partialWaited > waitingTimeout) {
                    finish(PathFollowingResult.of(PathFollowingResult.Code.BLOCKED, PathFollowingResult.PARTIAL_PATH));
                    if (consumeStop()) {
                        stopUnlessInTheAir(body, out);
                    }
                    return;
                }
                out.active = true;
                return;
            }
            // the end is judged standing: not in the air, and not on a ladder — let go there and it slides back down
            // (G3b review S7)
            if (!body.climbing) {
                if (preciseCheckFrom == UNKNOWN_INDEX) {
                    preciseCheckFrom = preciseCheckStart(path, body);
                }
                if (segmentEnd > preciseCheckFrom && atGoal(body)) {
                    lastMoveReachedGoal = true;
                    finish(PathFollowingResult.of(PathFollowingResult.Code.SUCCESS, 0));
                    if (consumeStop()) {
                        stopUnlessInTheAir(body, out);
                    }
                    return;
                }
                if (exploring && walked > exploreLimit) {
                    // gone on through ground not built yet as far as any way there could reasonably be: as near as it
                    // got. Judged standing, as the goal is (doc 50 §5.8 review C12)
                    finish(PathFollowingResult.of(PathFollowingResult.Code.BLOCKED, PathFollowingResult.PARTIAL_PATH));
                    if (consumeStop()) {
                        stopUnlessInTheAir(body, out);
                    }
                    return;
                }
                int last = path.size() - 1;
                if (path.isPartial() && segmentEnd >= last && standsOn(body, path, last, partialReach(body))) {
                    // the end of a partial path, and not the goal: a new path, once — more may be known now
                    atPartialEnd = true;
                    partialPath = path;
                    partialWaited = 0f;
                    if (!repathPending) {
                        repathPending = true;
                        out.repath = true;
                    }
                    out.active = true;
                    return;
                }
            }
            advancePast(body, path);
            if (this.path != path) {
                // the move ended, or another took its place, from inside a smart link's notice: nothing more of this
                // one
                if (consumeStop()) {
                    stopUnlessInTheAir(body, out);
                }
                return;
            }
            if (currentLink != null) {
                // a smart link took the body this tick: its from here
                stoppedForLink = true;
                stopUnlessInTheAir(body, out);
                return;
            }
            if (sampleStuck(body)) {
                finish(PathFollowingResult.of(PathFollowingResult.Code.BLOCKED, 0));
                if (consumeStop()) {
                    stopUnlessInTheAir(body, out);
                }
                return;
            }
            boolean onLink = isOnLink();
            if (repathAfterLink && !onLink && !repathPending) {
                // off the link a path came for while it was on it: one from here
                repathAfterLink = false;
                repathPending = true;
                out.repath = true;
            }
            // a link goes where the ground does not: nobody is off a way the ground does not have
            if (!repathPending && !onLink && offPath(body, path)) {
                repathPending = true;
                out.repath = true;
            }
        }
        steer(body, path, dt, out);
    }

    /**
     * A stop, unless the body is in the air — Unreal stops a body only when it may stop following
     * ({@code ShouldStopMovementOnPathFinished}, {@code PauseMove}: {@code HasMovementAuthority}). Stopped in the air,
     * a body half way up a jump onto a ledge would fall straight back down (G3b review S4).
     */
    private static void stopUnlessInTheAir(Body body, Command out) {
        if (!body.airborne) {
            out.stop = true;
        }
    }

    /**
     * On past every point along the way the body has reached; never past the last, and not while a smart link has the
     * body — nor past one that takes it on the way.
     */
    private void advancePast(Body body, NavPath path) {
        if (currentLink != null) {
            return;
        }
        while (segmentEnd < path.size() - 1 && reached(body, path, segmentEnd)) {
            segmentEnd++;
            doorOpen = false;
            if (!bridging) {
                beginSegment(path);
                // taken by a smart link — or the move ended or replaced from inside its notice (review M1)
                if (currentLink != null || this.path != path) {
                    return;
                }
            }
        }
    }

    /** Whether the body is at the goal: within the reach radius of it across, and of its height — Unreal's {@code HasReachedInternal}. */
    private boolean atGoal(Body body) {
        Goal goal = this.goal;
        if (goal == null) {
            return false;
        }
        double radius = reachRadius(goal, body.radius);
        double dx = goal.x() - body.x;
        double dz = goal.z() - body.z;
        double height = goal.goalHalfHeight() + body.halfHeight * AGENT_HALF_HEIGHT_PCT;
        return dx * dx + dz * dz <= radius * radius && Math.abs(goal.y() - body.y) <= height;
    }

    private static double acceptance(Goal goal, Body body) {
        return goal.acceptanceRadius() < 0f ? body.radius * 0.1 : goal.acceptanceRadius();
    }

    /** How near the end of a partial path is near enough: as near as the goal would be. */
    private double partialReach(Body body) {
        return (goal == null ? 0.0 : acceptance(goal, body)) + body.radius * AGENT_RADIUS_PCT;
    }

    /**
     * Whether point {@code index}, along the way, is reached — Unreal's {@code HasReachedCurrentTarget}: gone past
     * along the segment into it, or stood on. A take-off and the front of a shut door are where something starts, so
     * they are stood on — a take-off nearly, the front of a door exactly — or gone past close by.
     */
    private boolean reached(Body body, NavPath path, int index) {
        byte next = path.kind(index + 1);
        if (next == NavPath.LINK && linkResolver != null) {
            // a smart link that says itself when a body has come to it — Unreal's custom reach condition
            NavLinkCustom link = linkResolver.custom(path.link(index + 1));
            if (link != null && link.isLinkUsingCustomReachCondition(linkUser)) {
                return link.hasReachedLinkStart(
                        linkUser,
                        body.x,
                        body.y,
                        body.z,
                        new double[] {path.x(index), path.y(index), path.z(index)},
                        new double[] {path.x(index + 1), path.y(index + 1), path.z(index + 1)});
            }
        }
        double[] at = point(path, index);
        double dx = at[0] - body.x;
        double dy = at[1] - body.y;
        double dz = at[2] - body.z;
        double across = dx * dx + dz * dz;
        if (next == NavPath.JUMP || next == NavPath.DOOR) {
            double reach = next == NavPath.JUMP ? TAKE_OFF_REACH : DOOR_FRONT_REACH;
            return across <= reach * reach && Math.abs(dy) <= STAND_HEIGHT
                    || across <= PASSED_REACH * PASSED_REACH && passed(path, index, dx, dy, dz);
        }
        if (passed(path, index, dx, dy, dz)) {
            return true;
        }
        double radius = body.radius * WAYPOINT_RADIUS_PCT;
        double height = path.kind(index) == NavPath.CLIMB ? CLIMB_STAND_HEIGHT : STAND_HEIGHT;
        return across <= radius * radius && Math.abs(dy) <= height;
    }

    /** Whether the body stands on point {@code index}: within {@code radius} across and on its floor. */
    private boolean standsOn(Body body, NavPath path, int index, double radius) {
        double[] at = point(path, index);
        double dx = at[0] - body.x;
        double dz = at[2] - body.z;
        return dx * dx + dz * dz <= radius * radius && Math.abs(at[1] - body.y) <= STAND_HEIGHT;
    }

    /** {@code dot(point − feet, the segment's way) < 0}: the body has gone past it. */
    private static boolean passed(NavPath path, int index, double dx, double dy, double dz) {
        int from = Math.max(0, index - 1);
        double sx = path.x(index) - path.x(from);
        double sy = path.y(index) - path.y(from);
        double sz = path.z(index) - path.z(from);
        if (sx * sx + sy * sy + sz * sz < 1.0E-9) {
            return true;
        }
        return dx * sx + dy * sy + dz * sz < 0.0;
    }

    /**
     * Whether the body has left its way: a block across from the segment it walks, or — walking or swimming, where
     * the segment lies on the ground — below the lower of its ends by most of a block (knocked off a ledge) or well
     * above the higher. A jump, a drop and a ladder go up and down by design.
     */
    private boolean offPath(Body body, NavPath path) {
        int from = Math.max(0, segmentEnd - 1);
        if (NavPath.throughVolume(path.kind(segmentEnd))) {
            return offFlight(body, path, from);
        }
        double ax = path.x(from);
        double az = path.z(from);
        double lx = path.x(segmentEnd) - ax;
        double lz = path.z(segmentEnd) - az;
        double length = lx * lx + lz * lz;
        double t = length < 1.0E-9
                ? 0.0
                : Math.max(0.0, Math.min(1.0, ((body.x - ax) * lx + (body.z - az) * lz) / length));
        double cx = ax + lx * t - body.x;
        double cz = az + lz * t - body.z;
        if (cx * cx + cz * cz > OFF_PATH_DISTANCE * OFF_PATH_DISTANCE) {
            return true;
        }
        byte kind = path.kind(segmentEnd);
        if (kind != NavPath.WALK && kind != NavPath.SWIM) {
            return false;
        }
        double low = Math.min(path.y(from), path.y(segmentEnd));
        double high = Math.max(path.y(from), path.y(segmentEnd));
        return body.y < low - OFF_PATH_BELOW || body.y > high + OFF_PATH_ABOVE;
    }

    /** Whether a body flying segment {@code from}..{@link #segmentEnd} is more than a block off it, every way. */
    private boolean offFlight(Body body, NavPath path, int from) {
        double ax = path.x(from);
        double ay = path.y(from);
        double az = path.z(from);
        double lx = path.x(segmentEnd) - ax;
        double ly = path.y(segmentEnd) - ay;
        double lz = path.z(segmentEnd) - az;
        double length = lx * lx + ly * ly + lz * lz;
        double t = length < 1.0E-9
                ? 0.0
                : Math.max(0.0, Math.min(1.0, ((body.x - ax) * lx + (body.y - ay) * ly + (body.z - az) * lz) / length));
        double cx = ax + lx * t - body.x;
        double cy = ay + ly * t - body.y;
        double cz = az + lz * t - body.z;
        return cx * cx + cy * cy + cz * cz > OFF_PATH_DISTANCE * OFF_PATH_DISTANCE;
    }

    /** What to ask for, by the kind of move into the point walked to. */
    private void steer(Body body, NavPath path, float dt, Command out) {
        out.active = true;
        double[] at = point(path, segmentEnd);
        double dx = at[0] - body.x;
        double dy = at[1] - body.y;
        double dz = at[2] - body.z;
        double across = Math.sqrt(dx * dx + dz * dz);
        if (across > FACE_MIN) {
            // up close, which way the point lies is noise: centred on a rung, on the goal — the facing stays
            out.faceX = dx / across;
            out.faceZ = dz / across;
        }
        byte kind = path.kind(segmentEnd);
        int last = path.size() - 1;
        if (NavPath.throughVolume(kind)) {
            // straight at the point, up and down as much as along — at least full speed, into the goal no faster than
            // gets it there
            double distance = Math.sqrt(across * across + dy * dy);
            double toward = dt <= 0f ? 0.0 : distance / dt;
            double speed = segmentEnd >= last ? toward : Math.max(toward, body.speed);
            if (distance > 1.0E-6) {
                out.vx = dx / distance * speed;
                out.vy = dy / distance * speed;
                out.vz = dz / distance * speed;
            }
            jumpHeldLastTick = false;
            return;
        }
        if (kind == NavPath.DOOR && !doorOpen) {
            // at the front of the door: stand, and have it opened — nothing judged meanwhile
            out.door = segmentEnd;
            clearSamples();
            jumpHeldLastTick = false;
            return;
        }
        // where it should be next tick — at least full speed along the way (Unreal's bForceMaxSpeed); into the goal,
        // up and down a ladder and up to a shut door no faster than gets it there. Not down into a ladder from its top:
        // the body stops on the ladder's own plate there — a body as wide as a column centred over it still stands
        // on it — so it walks on through, drops in, and is centred once the ladder has it
        double toward = dt <= 0f ? 0.0 : across / dt;
        boolean ontoLadderBelow = kind == NavPath.CLIMB && !body.climbing && dy < -CLIMB_HOLD;
        boolean arrive = segmentEnd >= last
                || kind == NavPath.CLIMB && !ontoLadderBelow
                || segmentEnd < last && path.kind(segmentEnd + 1) == NavPath.DOOR;
        double horizontal = arrive ? toward : Math.max(toward, body.speed);
        if (across > 1.0E-6) {
            out.vx = dx / across * horizontal;
            out.vz = dz / across * horizontal;
        }
        if (body.swimming || kind == NavPath.SWIM) {
            // the water reads the vertical, and a velocity's nothing-up keeps the depth — up onto a bank as well,
            // which the mover's climb out of water finishes
            out.vy = dt <= 0f ? 0.0 : dy / dt;
        }
        switch (kind) {
            case NavPath.JUMP -> {
                // pressed on the ground below the landing, let go the tick after — so another try is a press too
                if (!body.airborne && !jumpHeldLastTick && dy > body.stepHeight) {
                    out.jump = true;
                }
            }
            case NavPath.CLIMB -> {
                if (dy > CLIMB_HOLD) {
                    // held while the point is above: up a ladder, and up scaffolding only with it
                    out.jump = true;
                } else if (dy < -CLIMB_HOLD && !body.climbing && across < 0.5) {
                    // standing on top of what it climbs down into
                    out.descend = true;
                }
            }
            default -> {}
        }
        jumpHeldLastTick = out.jump;
    }

    /** Point {@code index}, where the body should really aim for it. */
    private double[] point(NavPath path, int index) {
        scratch[0] = path.x(index);
        scratch[1] = path.y(index);
        scratch[2] = path.z(index);
        if (adjuster != null) {
            adjuster.adjust(path, index, scratch);
        }
        Goal goal = this.goal;
        if (index >= path.size() - 1
                && goal != null
                && !bridging
                && !path.isPartial()
                && NavPath.throughVolume(path.kind(index))) {
            // flown or dived to: the goal itself, its height too — no floor to be down on — when it is in the room of
            // the end's own cell. Not one the search moved the end off (in a block, or where the body has no room):
            // that is a whole cell away, and aimed at, the body would fly into it
            double gx = goal.x() - scratch[0];
            double gy = goal.y() - scratch[1];
            double gz = goal.z() - scratch[2];
            if (Math.abs(gx) <= 0.5 && Math.abs(gz) <= 0.5 && gy >= 0.0 && gy < 1.0) {
                scratch[0] = goal.x();
                scratch[1] = goal.y();
                scratch[2] = goal.z();
            }
            return scratch;
        }
        if (index >= path.size() - 1
                && goal != null
                && !bridging
                && !path.isPartial()
                && !bodyAirborne
                && Math.abs(bodyY - path.y(index)) <= STAND_HEIGHT) {
            // the last point of a whole path is the goal, wherever in its cell it is and wherever it has gone since —
            // once the body is down on its level: off a ledge or up a jump to a goal just past the edge, aimed at the
            // goal it would stop with its box still over the ledge, held up there, and never fall (G3b, the ledge)
            scratch[0] = goal.x();
            scratch[2] = goal.z();
        }
        return scratch;
    }

    // ---- stuck ----

    /**
     * Samples the feet once an interval has gone by since the last sample (the clock runs in the air too); true when
     * the last samples are all within the distance of their middle.
     */
    private boolean sampleStuck(Body body) {
        if (!useBlockDetection) {
            return false;
        }
        if (sampleCount > 0 && sinceSample < blockDetectionInterval) {
            return false;
        }
        sinceSample = 0f;
        int count = Math.max(1, Math.min(blockDetectionSampleCount, MAX_SAMPLES));
        if (sampleNext >= count) {
            sampleNext = 0;
        }
        samples[sampleNext * 3] = body.x;
        samples[sampleNext * 3 + 1] = body.y;
        samples[sampleNext * 3 + 2] = body.z;
        sampleNext = (sampleNext + 1) % count;
        sampleCount = Math.min(sampleCount + 1, count);
        if (sampleCount < count) {
            return false;
        }
        double cx = 0;
        double cy = 0;
        double cz = 0;
        for (int i = 0; i < count; i++) {
            cx += samples[i * 3];
            cy += samples[i * 3 + 1];
            cz += samples[i * 3 + 2];
        }
        cx /= count;
        cy /= count;
        cz /= count;
        double limit = (double) blockDetectionDistance * blockDetectionDistance;
        for (int i = 0; i < count; i++) {
            double ex = samples[i * 3] - cx;
            double ey = samples[i * 3 + 1] - cy;
            double ez = samples[i * 3 + 2] - cz;
            if (ex * ex + ey * ey + ez * ez > limit) {
                return false;
            }
        }
        return true;
    }

    private void clearSamples() {
        sampleCount = 0;
        sampleNext = 0;
        sinceSample = 0f;
    }

    /**
     * Switches stuck detection on or off, the move under way included, its samples started over — Unreal's
     * {@code SetBlockDetectionState} ({@code PathFollowingComponent.cpp:1618-1629}).
     */
    public void setBlockDetection(boolean on) {
        useBlockDetection = on;
        clearSamples();
    }

    // ---- the end of a move ----

    private void startOn(NavPath path) {
        this.path = path;
        bridging = false;
        status = PathFollowingStatus.MOVING;
        segmentEnd = Math.min(1, path.size() - 1);
        preciseCheckFrom = UNKNOWN_INDEX;
        doorOpen = false;
        waited = 0f;
        beginSegment(path);
    }

    /** Whether {@code path} ends nearer the goal than {@code before} did, by a quarter of a block or more. */
    private boolean nearer(NavPath path, @Nullable NavPath before) {
        return before == null || goal == null || distanceToGoal(path) < distanceToGoal(before) - 0.25;
    }

    /**
     * Whether {@code path} goes on from where {@code before}, a frontier path, stopped: it ends a block or more from
     * there — the ground past that end built, and a way on found through it, whichever way that is.
     */
    private static boolean movedOn(NavPath path, NavPath before) {
        int a = path.size() - 1;
        int b = before.size() - 1;
        double dx = path.x(a) - before.x(b);
        double dy = path.y(a) - before.y(b);
        double dz = path.z(a) - before.z(b);
        return dx * dx + dy * dy + dz * dz >= 1.0;
    }

    /**
     * <b>How far it has gone on through ground not built yet</b>: counted from the first frontier path it takes — how far
     * it may go is fixed then, by how far the goal lies across from there — to the first whole one, which leaves
     * nothing to explore. A tick's move of more than {@link #FLUNG} is not walked: a teleport, or a knock far away
     * (doc 50 §5.8 review C2: counted from the move's start, a long chase gave up the moment its goal stepped off the
     * built ground).
     */
    private void measureExploring(Body body, NavPath path) {
        if (!path.isPartial()) {
            exploring = false;
            return;
        }
        if (path.isFrontier() && !exploring) {
            exploring = true;
            walked = 0;
            exploreLimit =
                    goal == null ? Double.MAX_VALUE : exploreLimit(Math.hypot(goal.x() - body.x, goal.z() - body.z));
        } else if (exploring) {
            double step = Math.hypot(body.x - lastX, body.z - lastZ);
            if (step < FLUNG) {
                walked += step;
            }
        }
        lastX = body.x;
        lastZ = body.z;
    }

    /** How far a move going on through ground not built yet may walk, its goal {@code across} off when it set off. */
    private static double exploreLimit(double across) {
        return Math.min(EXPLORE_FACTOR * across, across + EXPLORE_DETOUR_MAX) + EXPLORE_MIN;
    }

    /** From the path's end to the goal, up and down included — a floor right under it is not there. */
    private double distanceToGoal(NavPath path) {
        int last = path.size() - 1;
        double dx = path.x(last) - goal.x();
        double dy = path.y(last) - goal.y();
        double dz = path.z(last) - goal.z();
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /**
     * Unreal's {@code FindPreciseAcceptanceRadiusTestsStartNodeIndex}: back from the path's end, the first point
     * farther along the path than the acceptance radius — the goal is looked for once the point walked to is past it.
     * Unreal's radius for a partial path is what the acceptance radius leaves after the gap from the path's end to the
     * goal, and never less than the default (a tenth of the body's radius).
     */
    private int preciseCheckStart(NavPath path, Body body) {
        Goal goal = this.goal;
        if (goal == null || path.size() < 2) {
            return 0;
        }
        double radius = acceptance(goal, body);
        if (path.isPartial()) {
            radius = Math.max(radius - distanceToGoal(path), body.radius * 0.1);
        }
        int last = path.size() - 1;
        double along = 0.0;
        for (int i = last - 1; i >= 0; i--) {
            double dx = path.x(i + 1) - path.x(i);
            double dy = path.y(i + 1) - path.y(i);
            double dz = path.z(i + 1) - path.z(i);
            along += Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (along > radius) {
                return i;
            }
        }
        return 0;
    }

    /**
     * Unreal's {@code OnPathFinished}: reset — so the listener may ask for the next move — then told. The stop is
     * asked for on the next {@link #follow} when {@link #stopMovementOnFinish}.
     */
    private void finish(PathFollowingResult result) {
        long finished = requestId;
        if (!result.isSuccess()) {
            lastMoveReachedGoal = false;
        }
        if (stopMovementOnFinish) {
            pendingStop = true;
        }
        // Unreal's OnPathFinished: a smart link that has the body told first
        releaseLink();
        reset();
        if (listener != null && finished != INVALID_REQUEST) {
            listener.onRequestFinished(finished, result);
        }
    }

    private boolean consumeStop() {
        boolean stop = pendingStop;
        pendingStop = false;
        return stop;
    }

    private void reset() {
        status = PathFollowingStatus.IDLE;
        requestId = INVALID_REQUEST;
        goal = null;
        path = null;
        bridging = false;
        segmentEnd = 0;
        preciseCheckFrom = UNKNOWN_INDEX;
        waited = 0f;
        repathPending = false;
        atPartialEnd = false;
        partialPath = null;
        partialWaited = 0f;
        jumpHeldLastTick = false;
        doorOpen = false;
        repathAfterLink = false;
        stoppedForLink = false;
        begunPath = null;
        begunSegment = -1;
        exploring = false;
        walked = 0;
        clearSamples();
    }

    private boolean matches(long requestId) {
        return requestId == ANY_REQUEST || requestId == this.requestId;
    }
}
