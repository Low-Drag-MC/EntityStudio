package com.lowdragmc.entitystudio.runtime.navigation;

import com.lowdragmc.entitystudio.core.navigation.NavQueryFilter;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollower;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Where to move, and how</b> — Unreal's {@code FAIMoveRequest} (doc 50 §5.4 1, §5.5).
 *
 * <p>One set of defaults for every way in (§5.5 deviation 3): Unreal's struct, its {@code MoveToActor} /
 * {@code MoveToLocation} and its AI MoveTo node each have their own (acceptance radius 5 or −1, stop on overlap or
 * not, strafing or not, projecting or not), and which one a move got depended on how it was asked for. These are the
 * struct's, plus ours: {@link #asyncPathfinding} (§4.13 ②).
 *
 * <p>A goal is a body or a place. A body is followed while it moves — the last stretch of the path is walked to
 * wherever it is, and a new path is found when it has gone more than a block from where the last one was found to.
 */
public final class MoveRequest {

    @Nullable
    private Entity goalActor;

    @Nullable
    private Vec3 goalLocation;

    private float acceptanceRadius = PathFollower.DEFAULT_ACCEPTANCE_RADIUS;
    private boolean reachTestIncludesAgentRadius = true;
    private boolean reachTestIncludesGoalRadius = true;
    private boolean usePathfinding = true;
    private boolean allowPartialPath = true;
    private boolean projectGoalOnNavigation = true;
    private boolean requireNavigableEndLocation = true;
    private boolean canStrafe;

    @Nullable
    private NavQueryFilter filter;

    private boolean applyCostLimitFromHeuristic;
    private float costLimitFactor = Float.MAX_VALUE;
    private float minimumCostLimit;
    private boolean asyncPathfinding = true;

    @Nullable
    private Object userData;

    /** To a body, wherever it goes. */
    public static MoveRequest toActor(Entity goal) {
        return new MoveRequest().setGoalActor(goal);
    }

    /** To a place. */
    public static MoveRequest toLocation(Vec3 goal) {
        return new MoveRequest().setGoalLocation(goal);
    }

    /** A copy, to change without changing this. */
    public MoveRequest copy() {
        MoveRequest copy = new MoveRequest();
        copy.goalActor = goalActor;
        copy.goalLocation = goalLocation;
        copy.acceptanceRadius = acceptanceRadius;
        copy.reachTestIncludesAgentRadius = reachTestIncludesAgentRadius;
        copy.reachTestIncludesGoalRadius = reachTestIncludesGoalRadius;
        copy.usePathfinding = usePathfinding;
        copy.allowPartialPath = allowPartialPath;
        copy.projectGoalOnNavigation = projectGoalOnNavigation;
        copy.requireNavigableEndLocation = requireNavigableEndLocation;
        copy.canStrafe = canStrafe;
        copy.filter = filter;
        copy.applyCostLimitFromHeuristic = applyCostLimitFromHeuristic;
        copy.costLimitFactor = costLimitFactor;
        copy.minimumCostLimit = minimumCostLimit;
        copy.asyncPathfinding = asyncPathfinding;
        copy.userData = userData;
        return copy;
    }

    /** Whether it says where: a body still in the world, or a place with real coordinates. */
    public boolean isValid() {
        if (goalActor != null) {
            return !goalActor.isRemoved();
        }
        return goalLocation != null
                && Double.isFinite(goalLocation.x)
                && Double.isFinite(goalLocation.y)
                && Double.isFinite(goalLocation.z);
    }

    /** Where the goal is now: the body's feet, or the place. */
    @Nullable
    public Vec3 goalPosition() {
        return goalActor != null ? goalActor.position() : goalLocation;
    }

    @Nullable
    public Entity goalActor() {
        return goalActor;
    }

    /** A body to go to; the place is forgotten. */
    public MoveRequest setGoalActor(@Nullable Entity goalActor) {
        this.goalActor = goalActor;
        this.goalLocation = null;
        return this;
    }

    @Nullable
    public Vec3 goalLocation() {
        return goalLocation;
    }

    /** A place to go to; the body is forgotten. */
    public MoveRequest setGoalLocation(@Nullable Vec3 goalLocation) {
        this.goalLocation = goalLocation;
        this.goalActor = null;
        return this;
    }

    /** How near across is near enough, blocks; −1 is a tenth of the body's radius. */
    public float acceptanceRadius() {
        return acceptanceRadius;
    }

    public MoveRequest setAcceptanceRadius(float acceptanceRadius) {
        this.acceptanceRadius = acceptanceRadius;
        return this;
    }

    /** Whether the body's own radius × 1.1 counts toward being near enough — Unreal's {@code bStopOnOverlap}. */
    public boolean reachTestIncludesAgentRadius() {
        return reachTestIncludesAgentRadius;
    }

    public MoveRequest setReachTestIncludesAgentRadius(boolean include) {
        this.reachTestIncludesAgentRadius = include;
        return this;
    }

    /** Whether a goal body's own radius counts toward being near enough. */
    public boolean reachTestIncludesGoalRadius() {
        return reachTestIncludesGoalRadius;
    }

    public MoveRequest setReachTestIncludesGoalRadius(boolean include) {
        this.reachTestIncludesGoalRadius = include;
        return this;
    }

    /** Whether to find a path; off, the body walks straight at the goal. */
    public boolean usePathfinding() {
        return usePathfinding;
    }

    public MoveRequest setUsePathfinding(boolean usePathfinding) {
        this.usePathfinding = usePathfinding;
        return this;
    }

    /** Whether a path that stops short of an unreachable goal is taken — as near as there is a way. */
    public boolean allowPartialPath() {
        return allowPartialPath;
    }

    public MoveRequest setAllowPartialPath(boolean allowPartialPath) {
        this.allowPartialPath = allowPartialPath;
        return this;
    }

    /** Whether a place is first put on the ground a body could stand on, and the move refused when there is none. */
    public boolean projectGoalOnNavigation() {
        return projectGoalOnNavigation;
    }

    public MoveRequest setProjectGoalOnNavigation(boolean project) {
        this.projectGoalOnNavigation = project;
        return this;
    }

    /** Whether the search fails when the goal is on no ground, rather than heading for the closest. */
    public boolean requireNavigableEndLocation() {
        return requireNavigableEndLocation;
    }

    public MoveRequest setRequireNavigableEndLocation(boolean require) {
        this.requireNavigableEndLocation = require;
        return this;
    }

    /**
     * Whether the body keeps looking at a goal body while it goes, rather than ahead — its control rotation, the move's
     * focus. Whether it also turns to face it is its turn generator's leash (0° keeps it facing what it looks at). For
     * this move only; Unreal's sets the controller's {@code bAllowStrafe} and leaves it so.
     */
    public boolean canStrafe() {
        return canStrafe;
    }

    public MoveRequest setCanStrafe(boolean canStrafe) {
        this.canStrafe = canStrafe;
        return this;
    }

    /** What the path pays and will not cross; null for the controller's default. */
    @Nullable
    public NavQueryFilter filter() {
        return filter;
    }

    public MoveRequest setNavigationFilter(@Nullable NavQueryFilter filter) {
        this.filter = filter;
        return this;
    }

    /** Whether the search gives up past {@link #costLimitFactor} × the straight estimate (at least {@link #minimumCostLimit}). */
    public boolean applyCostLimitFromHeuristic() {
        return applyCostLimitFromHeuristic;
    }

    public MoveRequest setApplyCostLimitFromHeuristic(boolean apply) {
        this.applyCostLimitFromHeuristic = apply;
        return this;
    }

    public float costLimitFactor() {
        return costLimitFactor;
    }

    public MoveRequest setCostLimitFactor(float costLimitFactor) {
        this.costLimitFactor = costLimitFactor;
        return this;
    }

    /** The least cost limit, in ticks. */
    public float minimumCostLimit() {
        return minimumCostLimit;
    }

    public MoveRequest setMinimumCostLimit(float minimumCostLimit) {
        this.minimumCostLimit = minimumCostLimit;
        return this;
    }

    /**
     * Whether the path is found on a worker (doc 50 §4.13 ②, the default): the move waits for it and failing to
     * find one is told to the listener. Off, it is found at once and failing is only the answer.
     */
    public boolean asyncPathfinding() {
        return asyncPathfinding;
    }

    public MoveRequest setAsyncPathfinding(boolean async) {
        this.asyncPathfinding = async;
        return this;
    }

    /** Anything the asker wants back — Unreal's {@code UserData}. */
    @Nullable
    public Object userData() {
        return userData;
    }

    public MoveRequest setUserData(@Nullable Object userData) {
        this.userData = userData;
        return this;
    }

    @Override
    public String toString() {
        return "MoveRequest[" + (goalActor != null ? goalActor : goalLocation) + ", radius " + acceptanceRadius + "]";
    }
}
