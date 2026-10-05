package com.lowdragmc.entitystudio.runtime.ai;

import com.lowdragmc.entitystudio.core.navigation.NavAgent;
import com.lowdragmc.entitystudio.core.navigation.NavPath;
import com.lowdragmc.entitystudio.core.navigation.NavPathQuery;
import com.lowdragmc.entitystudio.core.navigation.NavPathfinder;
import com.lowdragmc.entitystudio.core.navigation.NavQueryFilter;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollower;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingResult;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingStatus;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.navigation.MoveRequest;
import com.lowdragmc.entitystudio.runtime.navigation.MoveRequestResult;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationSystem;
import com.lowdragmc.entitystudio.runtime.navigation.PathFollowingComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>An AI steering a body</b> — Unreal's {@code AAIController} (doc 50 §5.4, §5.5): asks for moves, focuses on
 * things, and is told when a move ends.
 *
 * <p>A {@link ControllerComponent}, so everything that asks "who steers this body" — the mover's input locks, the
 * driving controller, a script's target — finds it. It keeps no movement of its own: moves are the
 * {@code path_following}'s, carried out by the {@code nav_mover} beside it, as Unreal's controller hands them to its
 * {@code UPathFollowingComponent}.
 *
 * <h2>Moving</h2>
 *
 * <p>{@link #moveTo} as Unreal's: a request with no goal is refused; a place is first put on the ground a body could
 * stand on (refused when there is none); a body already there gets a move that ends at once,
 * {@code SUCCESS | ALREADY_AT_GOAL}; otherwise the path — found on a worker by default, so the move waits for it
 * (doc 50 §4.13 ②). Not as Unreal's (§5.5): one set of defaults whichever way a move is asked for
 * ({@link MoveRequest}); a move that cannot be made is only the answer, and still ends the one under way and stops the
 * body — the caller asked to go elsewhere; the request's strafing is the move's own and does not change this
 * controller.
 *
 * <p>Switched off, it lets go as Unreal's controller unpossessing does ({@code OnUnPossess} cleans the path following
 * up): the move under way ends {@code ABORTED | OWNER_FINISHED}, and its focus goes.
 *
 * <h2>Focus</h2>
 *
 * <p>Three priorities, Unreal's: {@link #FOCUS_DEFAULT} &lt; {@link #FOCUS_MOVE} &lt; {@link #FOCUS_GAMEPLAY}. The
 * highest one set is where it looks — the control rotation, levelled unless it is a living body it looks at. Moving,
 * the move's focus is a point well ahead along the way (or the goal body, when the move strafes). Applied by the
 * {@code nav_mover}, which writes the look into its request; without one, nothing looks.
 *
 * <p>The body faces the way it goes, as every body here does (the facing ruling: the target is always the way it
 * moves). How far it may stray from where it looks is its turn generator's leash — at 0° it keeps facing what it looks
 * at, which is Unreal's character with {@code bUseControllerRotationYaw}; at vanilla's 50° it is dragged round once
 * the look is past that; at 180° it never is.
 */
public class AIControllerComponent extends ControllerComponent {

    public static final String TYPE = "ai_controller";

    /** Unreal's {@code EAIFocusPriority::Default}. */
    public static final int FOCUS_DEFAULT = 0;
    /** {@code EAIFocusPriority::Move}: set and cleared by moving. */
    public static final int FOCUS_MOVE = 1;
    /** {@code EAIFocusPriority::Gameplay}: what a behaviour chose. */
    public static final int FOCUS_GAMEPLAY = 2;
    private static final int FOCUS_PRIORITIES = 3;
    /** How far ahead along the way the move's focus is, blocks — Unreal's {@code FocalPointDistance}, 500 cm. */
    private static final double FOCAL_POINT_DISTANCE = 5.0;

    private final Entity[] focusActors = new Entity[FOCUS_PRIORITIES];
    private final Vec3[] focalPoints = new Vec3[FOCUS_PRIORITIES];
    private final List<PathFollower.Listener> moveCompletedListeners = new ArrayList<>();
    private final PathFollower.Listener forward = this::onMoveCompleted;
    @Nullable
    private PathFollowingComponent listeningTo;
    private NavQueryFilter defaultNavigationFilter = NavQueryFilter.defaults();

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        listen();
    }

    @Override
    public void onDisable() {
        // letting go of the body, as Unreal's controller unpossessing does: the move it asked for ends
        PathFollowingComponent following = pathFollowing();
        if (following != null) {
            following.abortMove(PathFollowingResult.OWNER_FINISHED, PathFollower.ANY_REQUEST);
        }
        if (listeningTo != null) {
            listeningTo.removeListener(forward);
        }
        listeningTo = null;
        for (int i = 0; i < FOCUS_PRIORITIES; i++) {
            focusActors[i] = null;
            focalPoints[i] = null;
        }
        super.onDisable();
    }

    /** Listens to the path following there is now — one added or swapped since is the one moves go through. */
    private void listen() {
        PathFollowingComponent following = pathFollowing();
        if (following == listeningTo) {
            return;
        }
        if (listeningTo != null) {
            listeningTo.removeListener(forward);
        }
        listeningTo = following;
        if (following != null) {
            following.addListener(forward);
        }
    }

    // ---- moving ----

    /** What a move pays and will not cross when its request does not say — Unreal's {@code DefaultNavigationFilterClass}. */
    public NavQueryFilter defaultNavigationFilter() {
        return defaultNavigationFilter;
    }

    public void setDefaultNavigationFilter(NavQueryFilter filter) {
        this.defaultNavigationFilter = filter == null ? NavQueryFilter.defaults() : filter;
    }

    /**
     * <b>Moves the body</b> — Unreal's {@code MoveTo}. A move under way ends {@code ABORTED | NEW_REQUEST}; its body
     * carries on along its way until the new path comes.
     */
    public MoveRequestResult moveTo(MoveRequest request) {
        return move(request, 0);
    }

    /** <b>To a body</b>, wherever it goes — Unreal's {@code MoveToActor}, with {@link MoveRequest}'s defaults. */
    public MoveRequestResult moveToActor(Entity goal) {
        return move(MoveRequest.toActor(goal), PathFollowingResult.FORCED_SCRIPT);
    }

    /** {@link #moveToActor(Entity)}, near enough within {@code acceptanceRadius} blocks. */
    public MoveRequestResult moveToActor(Entity goal, float acceptanceRadius) {
        return move(MoveRequest.toActor(goal).setAcceptanceRadius(acceptanceRadius), PathFollowingResult.FORCED_SCRIPT);
    }

    /** <b>To a place</b> — Unreal's {@code MoveToLocation}, with {@link MoveRequest}'s defaults. */
    public MoveRequestResult moveToLocation(Vec3 goal) {
        return move(MoveRequest.toLocation(goal), PathFollowingResult.FORCED_SCRIPT);
    }

    /** {@link #moveToLocation(Vec3)}, near enough within {@code acceptanceRadius} blocks. */
    public MoveRequestResult moveToLocation(Vec3 goal, float acceptanceRadius) {
        return move(MoveRequest.toLocation(goal).setAcceptanceRadius(acceptanceRadius),
                PathFollowingResult.FORCED_SCRIPT);
    }

    /**
     * <b>Stops moving</b> — Unreal's {@code StopMovement}: the move ends {@code ABORTED | MOVEMENT_STOP | FORCED_SCRIPT},
     * and the body stops.
     */
    public void stopMovement() {
        PathFollowingComponent following = pathFollowing();
        if (following != null) {
            following.abortMove(PathFollowingResult.MOVEMENT_STOP | PathFollowingResult.FORCED_SCRIPT,
                    PathFollower.ANY_REQUEST);
        }
    }

    /** Where moving is — Unreal's {@code GetMoveStatus}. */
    public PathFollowingStatus getMoveStatus() {
        PathFollowingComponent following = pathFollowing();
        return following == null ? PathFollowingStatus.IDLE : following.status();
    }

    /** Whether the path being followed stops short of its goal — Unreal's {@code HasPartialPath}. */
    public boolean hasPartialPath() {
        PathFollowingComponent following = pathFollowing();
        return following != null && following.hasPartialPath();
    }

    /** The point being walked to — Unreal's {@code GetImmediateMoveDestination} — or null. */
    @Nullable
    public Vec3 getImmediateMoveDestination() {
        PathFollowingComponent following = pathFollowing();
        return following == null ? null : following.currentTargetLocation();
    }

    /** Told when a move ends, with its id and how — Unreal's {@code ReceiveMoveCompleted}. */
    public void addMoveCompletedListener(PathFollower.Listener listener) {
        if (!moveCompletedListeners.contains(listener)) {
            moveCompletedListeners.add(listener);
        }
    }

    public void removeMoveCompletedListener(PathFollower.Listener listener) {
        moveCompletedListeners.remove(listener);
    }

    /**
     * A move ended — Unreal's {@code OnMoveCompleted}: its focus goes, and the listeners are told, each whatever the
     * one before did.
     */
    protected void onMoveCompleted(long requestId, PathFollowingResult result) {
        clearFocus(FOCUS_MOVE);
        for (PathFollower.Listener listener : List.copyOf(moveCompletedListeners)) {
            try {
                listener.onRequestFinished(requestId, result);
            } catch (RuntimeException e) {
                PathFollowingComponent.warnListenerThrew("move completed", listener, e);
            }
        }
    }

    private MoveRequestResult move(MoveRequest request, int replacedFlags) {
        listen();
        PathFollowingComponent following = pathFollowing();
        Entity host = hostEntity();
        if (following == null || host == null || !(level() instanceof ServerLevel server) || !following.canFollow()) {
            // nothing here would carry a move out: nothing is asked, nothing ended
            return MoveRequestResult.FAILED;
        }
        MoveRequest asked = request.copy();
        if (asked.filter() == null) {
            asked.setNavigationFilter(defaultNavigationFilter);
        }
        NavAgent agent = following.agentNow();
        boolean radiusOk = asked.acceptanceRadius() >= 0f
                || asked.acceptanceRadius() == PathFollower.DEFAULT_ACCEPTANCE_RADIUS;
        if (!asked.isValid() || !radiusOk || agent == null
                || asked.goalActor() != null && asked.goalActor().level() != host.level()) {
            return failed(following, replacedFlags);
        }
        NavigationSystem system = NavigationSystem.of(server);
        boolean awaitsGround = false;
        MoveRequest forNow = asked;
        if (asked.goalActor() == null && asked.projectGoalOnNavigation()) {
            // put on the ground first, as Unreal's — with pathfinding or without; refused when there is none near. But
            // ground not built yet is not ground known to be missing: a move that finds its way is made, the goal put
            // on what is built of its ground for now, and for good once all of it is built (doc 50 §5.8 review C10,
            // D4) — handed on as asked, to be put on the ground from there. A straight walk has no searches to put it on
            // the ground later: it is refused, as Unreal's (review C11)
            Vec3 goal = asked.goalLocation();
            if (!asked.usePathfinding() || PathFollowingComponent.goalGroundBuilt(system, goal, agent)) {
                Vec3 on = PathFollowingComponent.projectGoal(system, agent, asked.filter(), goal);
                if (on == null) {
                    return failed(following, replacedFlags);
                }
                asked.setGoalLocation(on);
            } else {
                awaitsGround = true;
                Vec3 on = PathFollowingComponent.projectGoal(system, agent, asked.filter(), goal);
                if (on != null) {
                    forNow = asked.copy();
                    forNow.setGoalLocation(on);
                }
            }
        }
        if (PathFollowingComponent.hasReached(host, forNow)) {
            long id = following.requestMoveWithImmediateFinish(PathFollowingResult.of(PathFollowingResult.Code.SUCCESS,
                    PathFollowingResult.ALREADY_AT_GOAL));
            return id == PathFollower.INVALID_REQUEST ? MoveRequestResult.FAILED
                    : new MoveRequestResult(MoveRequestResult.Code.ALREADY_AT_GOAL, id);
        }
        NavPath path = null;
        if (!asked.usePathfinding()) {
            path = PathFollowingComponent.straightPath(host.position(), asked.goalPosition());
        } else if (!asked.asyncPathfinding()) {
            NavPathQuery query = PathFollowingComponent.queryFor(asked, agent, asked.filter(), host.position(),
                    forNow.goalPosition());
            if (awaitsGround) {
                // its ground not all built: asked for as the one a worker finds is, needing no ground at its end — the
                // ground for it may be in what is not built yet (review D1)
                query = query.withRequireNavigableEndLocation(false);
            }
            query = following.recordedIfWatched(query);
            NavPathfinder.Result found = system.findPathSync(query);
            following.noteSearch(query, found);
            if (found.path() == null) {
                return failed(following, replacedFlags);
            }
            path = found.path();
        }
        long id = following.requestMove(asked, path, replacedFlags);
        return id == PathFollower.INVALID_REQUEST ? MoveRequestResult.FAILED
                : new MoveRequestResult(MoveRequestResult.Code.REQUEST_SUCCESSFUL, id);
    }

    /** A move that could not be made still ends the one under way, and stops the body — the caller asked to go elsewhere. */
    private static MoveRequestResult failed(PathFollowingComponent following, int replacedFlags) {
        following.abortMove(PathFollowingResult.NEW_REQUEST | replacedFlags, PathFollower.ANY_REQUEST);
        return MoveRequestResult.FAILED;
    }

    // ---- focus ----

    /** <b>Looks at {@code actor}</b> at {@code priority} — Unreal's {@code SetFocus}; null clears it. */
    public void setFocus(@Nullable Entity actor, int priority) {
        int at = slot(priority);
        focusActors[at] = actor;
        focalPoints[at] = null;
    }

    /** <b>Looks at {@code point}</b> at {@code priority} — Unreal's {@code SetFocalPoint}. */
    public void setFocalPoint(Vec3 point, int priority) {
        int at = slot(priority);
        focusActors[at] = null;
        focalPoints[at] = point;
    }

    /** Forgets {@code priority}'s focus — Unreal's {@code ClearFocus}. */
    public void clearFocus(int priority) {
        int at = slot(priority);
        focusActors[at] = null;
        focalPoints[at] = null;
    }

    /** What it looks at, of the highest priority that has one — Unreal's {@code GetFocusActor} — or null. */
    @Nullable
    public Entity getFocusActor() {
        for (int i = FOCUS_PRIORITIES - 1; i >= 0; i--) {
            if (focusActors[i] != null && !focusActors[i].isRemoved()) {
                return focusActors[i];
            }
            if (focalPoints[i] != null) {
                return null;
            }
        }
        return null;
    }

    /** Where it looks, of the highest priority that has a focus — Unreal's {@code GetFocalPoint} — or null. */
    @Nullable
    public Vec3 getFocalPoint() {
        for (int i = FOCUS_PRIORITIES - 1; i >= 0; i--) {
            Vec3 point = getFocalPointForPriority(i);
            if (point != null) {
                return point;
            }
        }
        return null;
    }

    /** {@code priority}'s focus, a body's eyes or the middle of anything else, or a point — or null. */
    @Nullable
    public Vec3 getFocalPointForPriority(int priority) {
        int at = slot(priority);
        Entity actor = focusActors[at];
        if (actor != null && !actor.isRemoved()) {
            return actor instanceof LivingEntity ? actor.getEyePosition() : actor.getBoundingBox().getCenter();
        }
        return focalPoints[at];
    }

    private static int slot(int priority) {
        return Math.max(0, Math.min(FOCUS_PRIORITIES - 1, priority));
    }

    /**
     * Unreal's {@code UpdateMoveFocus}, from the nav mover each tick: moving, a point well ahead along the way — or the
     * goal body, for a move that strafes; with no move, none. A move paused or waiting keeps the focus it had, as
     * Unreal's clears it only when idle; so does one standing on a point, whose way is not worth reading.
     */
    public void updateMoveFocus(PathFollowingComponent following, PathFollower.Command command) {
        if (following.status() == PathFollowingStatus.IDLE) {
            clearFocus(FOCUS_MOVE);
            return;
        }
        Entity goal = following.goalActor();
        if (following.isStrafing() && goal != null && !goal.isRemoved()) {
            setFocus(goal, FOCUS_MOVE);
            return;
        }
        if (!command.active || command.faceX == 0 && command.faceZ == 0) {
            return;
        }
        Vec3 ahead = following.currentTargetLocation();
        Entity host = hostEntity();
        if (ahead == null || host == null) {
            clearFocus(FOCUS_MOVE);
            return;
        }
        setFocalPoint(new Vec3(ahead.x + command.faceX * FOCAL_POINT_DISTANCE, host.getEyeY(),
                ahead.z + command.faceZ * FOCAL_POINT_DISTANCE), FOCUS_MOVE);
    }

    /**
     * <b>The control rotation toward the focus</b> — Unreal's {@code UpdateControlRotation}: from the eyes to the
     * focal point; levelled unless the focus is a living body. {yaw, pitch} in Minecraft's degrees, or null with
     * nothing to look at — the body's own facing stands.
     */
    @Nullable
    public float[] updateControlRotation() {
        Entity host = hostEntity();
        Vec3 focus = getFocalPoint();
        if (host == null || focus == null) {
            return null;
        }
        Vec3 eyes = host.getEyePosition();
        double dx = focus.x - eyes.x;
        double dy = focus.y - eyes.y;
        double dz = focus.z - eyes.z;
        double across = Math.sqrt(dx * dx + dz * dz);
        if (across < 1.0E-6 && Math.abs(dy) < 1.0E-6) {
            return null;
        }
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = getFocusActor() instanceof LivingEntity ? (float) -Math.toDegrees(Math.atan2(dy, across)) : 0f;
        return new float[]{yaw, pitch};
    }

    @Nullable
    private PathFollowingComponent pathFollowing() {
        return owner() == null ? null : owner().getComponentInParent(PathFollowingComponent.class);
    }
}
