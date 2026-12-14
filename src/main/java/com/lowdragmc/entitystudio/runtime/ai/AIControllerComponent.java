package com.lowdragmc.entitystudio.runtime.ai;

import com.lowdragmc.entitystudio.core.navigation.NavAgent;
import com.lowdragmc.entitystudio.core.navigation.NavFilterName;
import com.lowdragmc.entitystudio.core.navigation.NavPath;
import com.lowdragmc.entitystudio.core.navigation.NavPathQuery;
import com.lowdragmc.entitystudio.core.navigation.NavPathfinder;
import com.lowdragmc.entitystudio.core.navigation.NavQueryFilter;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollower;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingResult;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingStatus;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.TagWire;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.runtime.ai.perception.AIPerceptionComponent;
import com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionLibrary;
import com.lowdragmc.entitystudio.runtime.ai.perception.TeamAgent;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.PredictionEvent;
import com.lowdragmc.entitystudio.runtime.body.BodyDeath;
import com.lowdragmc.entitystudio.runtime.collision.LineOfSight;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.event.ESEventLocators;
import com.lowdragmc.entitystudio.runtime.navigation.MoveRequest;
import com.lowdragmc.entitystudio.runtime.navigation.MoveRequestResult;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationLibrary;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationSystem;
import com.lowdragmc.entitystudio.runtime.navigation.PathFollowingComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * An AI steering a body — Unreal's {@code AAIController} (doc 50 §5.4, §5.5, §5.11): asks for moves, focuses on
 * things, and is told when a move ends.
 *
 * <p>A {@link ControllerComponent}, so everything that asks "who steers this body" — the mover's input locks, the
 * driving controller, a script's target — finds it. It keeps no movement of its own: moves are the
 * {@code path_following}'s, carried out by the {@code nav_mover} beside it, as Unreal's controller hands them to its
 * {@code UPathFollowingComponent}.
 *
 * <p>Moving: {@link #moveTo} as Unreal's — a request with no goal is refused; a place is first put on the ground a
 * body could stand on (refused when there is none); a body already there gets a move that ends at once,
 * {@code SUCCESS | ALREADY_AT_GOAL}; otherwise the path — found on a worker by default, so the move waits for it
 * (doc 50 §4.13 ②). Not as Unreal's (§5.5): one set of defaults whichever way a move is asked for
 * ({@link MoveRequest}); a move that cannot be made is only the answer, and still ends the one under way and stops the
 * body — the caller asked to go elsewhere; the request's strafing is the move's own and does not change this
 * controller.
 *
 * <p>Switched off, it lets go as Unreal's controller unpossessing does ({@code OnUnPossess} cleans the path following
 * up): the move under way ends {@code ABORTED | OWNER_FINISHED}, its focus goes, the brain beside it stops (Unreal's
 * {@code bStopAILogicOnUnposses}, on unless set off), and it asks for no move until switched on again. Its body dying
 * switches it off (doc 52 §4.18.7), as Unreal's controller of a dead pawn lets it go.
 *
 * <p>Focus: three priorities, Unreal's: {@link #FOCUS_DEFAULT} &lt; {@link #FOCUS_MOVE} &lt;
 * {@link #FOCUS_GAMEPLAY}. The highest one set is where it looks — the control rotation, levelled unless it is a
 * living body it looks at. Moving, the move's focus is a point well ahead along the way (or the goal body, when the
 * move strafes). Applied by the {@code nav_mover}, which writes the look into its request; without one, nothing looks.
 * With nothing to look at, it looks where the body faces — Unreal's {@code bSetControlRotationFromPawnOrientation} —
 * or, that switched off, keeps looking where it last looked.
 *
 * <p>The body faces the way it goes, as every body here does (the facing ruling: the target is always the way it
 * moves). How far it may stray from where it looks is its turn generator's leash — at 0° it keeps facing what it looks
 * at, which is Unreal's character with {@code bUseControllerRotationYaw}; at vanilla's 50° it is dragged round once
 * the look is past that; at 180° it never is.
 *
 * <p>From a script, Unreal's Blueprint face of the controller (§5.11): Move To Actor / Location with Unreal's pins,
 * Stop Movement, the move's status, Set Focus / Set Focal Point / Clear Focus at the gameplay priority as Unreal's
 * are, and the {@link #ON_MOVE_COMPLETED Move Completed} event. What Unreal's sets in the editor is set in the
 * Inspector: the default filter, strafing for AI MoveTo, the look with nothing to look at.
 */
@ScriptClass(category = "es_ai")
public class AIControllerComponent extends ControllerComponent implements TeamAgent, BodyDeath {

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

    /** What one move ending hands over — Unreal's {@code FAIMoveCompletedSignature}. */
    public record MoveCompleted(long requestId, PathFollowingResult result) {}

    /**
     * A move ended — Unreal's {@code ReceiveMoveCompleted}: its id, as Move To Actor / Location handed it back, and how
     * it went. Partial Path says it ended at the end of a path that stopped short of its goal — Blocked here, where
     * Unreal's says Success (doc 50 §5.5 deviation 2). The server's, where AI runs.
     */
    public static final ESEvent<AIControllerComponent, MoveCompleted> ON_MOVE_COMPLETED = ESEvent.builder(
                    "es:ai_controller/move_completed",
                    "es.event.ai_controller.move_completed",
                    AIControllerComponent.class,
                    MoveCompleted.class)
            .docs("es.event.ai_controller.move_completed")
            .category("es.event.category.ai")
            .providedBy("es.event.provider.ai_controller")
            .side(ESEvent.Side.SERVER)
            .delegate(controller -> controller.moveCompleted)
            .locator(ESEventLocators.inTree(AIControllerComponent.class))
            .param("requestId", Long.class, "es.event.param.request_id", MoveCompleted::requestId)
            .param("result", PathFollowingResult.Code.class, "es.event.param.result", completed -> completed
                    .result()
                    .code())
            .param("partialPath", Boolean.class, "es.event.param.partial_path", completed -> completed
                    .result()
                    .has(PathFollowingResult.PARTIAL_PATH))
            .build();

    /**
     * What a move pays and will not cross when its request does not say; blank for navigation's own default.
     *
     * @implNote Unreal's {@code DefaultNavigationFilterClass}.
     */
    @Configurable(
            name = "es.ai_controller.default_navigation_filter",
            tips = "es.ai_controller.default_navigation_filter.tips")
    @ScriptProperty(getter = "defaultNavigationFilterName", setter = "setDefaultNavigationFilter")
    private NavFilterName defaultNavigationFilter = NavFilterName.NONE;

    /**
     * Whether an AI MoveTo keeps looking at the body it goes to rather than where it goes. Move To Actor / Location
     * take their own, and leave this as it is.
     *
     * @implNote Unreal's {@code bAllowStrafe}.
     */
    @Configurable(name = "es.ai_controller.allow_strafe", tips = "es.ai_controller.allow_strafe.tips")
    @ScriptProperty(getter = "allowStrafe", setter = "setAllowStrafe")
    private boolean allowStrafe;

    /**
     * With nothing to look at, whether it looks where the body faces — off, it keeps looking where it last looked.
     *
     * @implNote Unreal's {@code bSetControlRotationFromPawnOrientation}.
     */
    @Configurable(
            name = "es.ai_controller.control_rotation_from_pawn",
            tips = "es.ai_controller.control_rotation_from_pawn.tips")
    @ScriptProperty(
            name = "setControlRotationFromPawnOrientation",
            getter = "controlRotationFromPawn",
            setter = "setControlRotationFromPawn")
    private boolean controlRotationFromPawn = true;

    /**
     * Its body's team, a gameplay tag ({@code team.something}), none for no team. The same team is friendly and another
     * hostile, unless Set Team Attitude, a team settings table or a mod's solver says otherwise.
     *
     * @implNote Unreal's {@code AAIController::TeamID}, a number set in C++; set in the Inspector here. A tag rather
     *           than Unreal's number: readable, picked from the declared tags, and extendable by another mod's tag table
     *           (doc 52 §4.19.21).
     */
    @Configurable(name = "es.ai_controller.team", tips = "es.ai_controller.team.tips")
    @ScriptProperty(getter = "getTeam", setter = "setTeam")
    private GameplayTag team = TeamAgent.NO_TEAM;

    /**
     * Whether letting the body go stops the brain beside it: off, the AI's logic goes on past the body.
     *
     * @implNote Unreal's {@code bStopAILogicOnUnposses}.
     */
    @Configurable(
            name = "es.ai_controller.stop_ai_logic_on_unpossess",
            tips = "es.ai_controller.stop_ai_logic_on_unpossess.tips")
    @ScriptProperty(
            name = "stopAILogicOnUnposses",
            getter = "stopAILogicOnUnpossess",
            setter = "setStopAILogicOnUnpossess")
    private boolean stopAILogicOnUnpossess = true;

    /** The {@code ai_perception} beside it, found once — Unreal's {@code PerceptionComponent}. */
    @Nullable
    private transient AIPerceptionComponent perception;

    private final Entity[] focusActors = new Entity[FOCUS_PRIORITIES];
    private final Vec3[] focalPoints = new Vec3[FOCUS_PRIORITIES];
    private final List<PathFollower.Listener> moveCompletedListeners = new ArrayList<>();
    private final transient MulticastDelegate<MoveCompleted> moveCompleted = new MulticastDelegate<>();
    private final PathFollower.Listener forward = this::onMoveCompleted;

    @Nullable
    private PathFollowingComponent listeningTo;
    /** The look it last wrote — kept with nothing to look at, when it does not look where the body faces. */
    @Nullable
    private float[] lastLook;

    @Override
    public String type() {
        return TYPE;
    }

    /**
     * Its team goes to every client — the one thing of an AI controller a client reads: whom its body's own sweep leaves
     * out, and what a graph asking about teams answers there (doc 52 §4.19.20). Lyra replicates its team ids too.
     */
    @Override
    protected void defineState(ESStateSchema.Builder<ESComponent> builder) {
        super.defineState(builder);
        builder.as(AIControllerComponent.class)
                .custom(
                        "team",
                        ESStateField.NET,
                        (controller, out) -> TagWire.write(out, controller.team),
                        (controller, in) -> controller.team = TagWire.read(in));
    }

    @Override
    public void onEnable() {
        super.onEnable();
        listen();
    }

    @Override
    public void onDisable() {
        // letting go of the body, as Unreal's OnUnPossess does: the move it asked for ends, its focus goes, and —
        // unless told otherwise — the brain beside it stops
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
        lastLook = null;
        BrainComponent brain = brain();
        if (stopAILogicOnUnpossess && brain != null) {
            brain.cleanup();
        }
        super.onDisable();
    }

    /**
     * Its body died: it lets the body go — switched off, as Unreal's controller of a pawn that dies unpossesses it. The
     * brain stops with it (Stop AI Logic On Unpossess), so a dead AI neither walks nor decides anything while it dies.
     */
    @Override
    public void onBodyDied(DamageSource source) {
        setEnabled(false);
    }

    /** After the rest of the body has heard: a tree waiting on the death hears it before its controller lets go. */
    @Override
    public Phase deathPhase() {
        return Phase.LET_GO;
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

    // ---- what an author sets ----

    /** {@link #defaultNavigationFilterName()}'s filter — navigation's default when it names none, or none registered. */
    public NavQueryFilter defaultNavigationFilter() {
        return defaultNavigationFilter.resolve(NavQueryFilter.defaults());
    }

    public NavFilterName defaultNavigationFilterName() {
        return defaultNavigationFilter;
    }

    public void setDefaultNavigationFilter(@Nullable NavFilterName filter) {
        this.defaultNavigationFilter = filter == null ? NavFilterName.NONE : filter;
    }

    public boolean allowStrafe() {
        return allowStrafe;
    }

    public void setAllowStrafe(boolean allowStrafe) {
        this.allowStrafe = allowStrafe;
    }

    public boolean controlRotationFromPawn() {
        return controlRotationFromPawn;
    }

    public void setControlRotationFromPawn(boolean fromPawn) {
        this.controlRotationFromPawn = fromPawn;
    }

    public boolean stopAILogicOnUnpossess() {
        return stopAILogicOnUnpossess;
    }

    public void setStopAILogicOnUnpossess(boolean stop) {
        this.stopAILogicOnUnpossess = stop;
    }

    // ---- moving ----

    /**
     * Moves the body — Unreal's {@code MoveTo}. A move under way ends {@code ABORTED | NEW_REQUEST}; its body
     * carries on along its way until the new path comes.
     */
    public MoveRequestResult moveTo(MoveRequest request) {
        return move(request, 0);
    }

    /** To a body, wherever it goes — Unreal's {@code MoveToActor}, with {@link MoveRequest}'s defaults. */
    public MoveRequestResult moveToActor(Entity goal) {
        return move(MoveRequest.toActor(goal), PathFollowingResult.FORCED_SCRIPT);
    }

    /** {@link #moveToActor(Entity)}, near enough within {@code acceptanceRadius} blocks. */
    public MoveRequestResult moveToActor(Entity goal, float acceptanceRadius) {
        return move(MoveRequest.toActor(goal).setAcceptanceRadius(acceptanceRadius), PathFollowingResult.FORCED_SCRIPT);
    }

    /**
     * Moves the body to {@code goal}, wherever it goes. Can Strafe is off by default: every way of asking for a move has
     * the same defaults. A move under way ends {@code ABORTED | NEW_REQUEST | FORCED_SCRIPT}. Move Completed says how
     * this one ends.
     *
     * @param goal             the body to go to
     * @param acceptanceRadius how near is near enough, blocks; −1 for a tenth of this body's radius
     * @param stopOnOverlap    count this body's own radius in, so touching the goal is near enough
     * @param usePathfinding   find a way; off, walk straight at it
     * @param canStrafe        keep looking at the goal while going, rather than where it goes
     * @param filterClass      which ground it crosses and what that costs; blank for this controller's default
     * @param allowPartialPath set off toward a goal it cannot reach, to as near as it gets
     * @return whether a move was made, and its id — what Move Completed names it by
     * @implNote Unreal's {@code Move To Actor}. The pin defaults are {@link MoveRequest}'s, one set for every way in
     *           (doc 50 §5.5 deviation 3): Unreal's {@code MoveToActor}, {@code MoveToLocation}, AI MoveTo node and
     *           request struct each have their own; its Move To Actor has Can Strafe on.
     */
    @ScriptCallable(
            name = "moveToActor",
            category = "es_ai/es_navigation",
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"move", "chase", "follow", "go"})
    @ScriptPin(split = true)
    public MoveRequestResult moveToActor(
            @Nullable Entity goal,
            @ScriptPin(defaultValue = "-1") float acceptanceRadius,
            @ScriptPin(defaultValue = "true") boolean stopOnOverlap,
            @ScriptPin(defaultValue = "true") boolean usePathfinding,
            boolean canStrafe,
            @ScriptPin(kind = "nav_filter") String filterClass,
            @ScriptPin(defaultValue = "true") boolean allowPartialPath) {
        MoveRequest request = MoveRequest.toActor(goal)
                .setAcceptanceRadius(acceptanceRadius)
                .setReachTestIncludesAgentRadius(stopOnOverlap)
                .setUsePathfinding(usePathfinding)
                .setCanStrafe(canStrafe)
                .setAllowPartialPath(allowPartialPath);
        if (filterClass != null && !filterClass.isBlank()) {
            request.setNavigationFilter(NavigationLibrary.filterOf(filterClass));
        }
        return move(request, PathFollowingResult.FORCED_SCRIPT);
    }

    /** To a place — Unreal's {@code MoveToLocation}, with {@link MoveRequest}'s defaults. */
    public MoveRequestResult moveToLocation(Vec3 goal) {
        return move(MoveRequest.toLocation(goal), PathFollowingResult.FORCED_SCRIPT);
    }

    /** {@link #moveToLocation(Vec3)}, near enough within {@code acceptanceRadius} blocks. */
    public MoveRequestResult moveToLocation(Vec3 goal, float acceptanceRadius) {
        return move(
                MoveRequest.toLocation(goal).setAcceptanceRadius(acceptanceRadius), PathFollowingResult.FORCED_SCRIPT);
    }

    /**
     * Moves the body to {@code dest}. Project Destination To Navigation is on and Can Strafe off by default: every way of
     * asking for a move has the same defaults. A move under way ends {@code ABORTED | NEW_REQUEST | FORCED_SCRIPT}.
     *
     * @param dest                           where to go
     * @param acceptanceRadius               how near is near enough, blocks; −1 for a tenth of this body's radius
     * @param stopOnOverlap                  count this body's own radius in
     * @param usePathfinding                 find a way; off, walk straight at it
     * @param projectDestinationToNavigation put the place on the ground a body can stand on first
     * @param canStrafe                      keep looking where it looked, rather than where it goes
     * @param filterClass                    which ground it crosses and what that costs; blank for this controller's
     *                                       default
     * @param allowPartialPath               set off toward a place it cannot reach, to as near as it gets
     * @return whether a move was made, and its id — what Move Completed names it by
     * @implNote Unreal's {@code Move To Location}. The pin defaults are {@link MoveRequest}'s, one set for every way in
     *           (doc 50 §5.5 deviation 3); Unreal's has Project Destination To Navigation off and Can Strafe on.
     */
    @ScriptCallable(
            name = "moveToLocation",
            category = "es_ai/es_navigation",
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"move", "go", "walk"})
    @ScriptPin(split = true)
    public MoveRequestResult moveToLocation(
            Vector3fc dest,
            @ScriptPin(defaultValue = "-1") float acceptanceRadius,
            @ScriptPin(defaultValue = "true") boolean stopOnOverlap,
            @ScriptPin(defaultValue = "true") boolean usePathfinding,
            @ScriptPin(defaultValue = "true") boolean projectDestinationToNavigation,
            boolean canStrafe,
            @ScriptPin(kind = "nav_filter") String filterClass,
            @ScriptPin(defaultValue = "true") boolean allowPartialPath) {
        MoveRequest request = MoveRequest.toLocation(new Vec3(dest.x(), dest.y(), dest.z()))
                .setAcceptanceRadius(acceptanceRadius)
                .setReachTestIncludesAgentRadius(stopOnOverlap)
                .setUsePathfinding(usePathfinding)
                .setProjectGoalOnNavigation(projectDestinationToNavigation)
                .setCanStrafe(canStrafe)
                .setAllowPartialPath(allowPartialPath);
        if (filterClass != null && !filterClass.isBlank()) {
            request.setNavigationFilter(NavigationLibrary.filterOf(filterClass));
        }
        return move(request, PathFollowingResult.FORCED_SCRIPT);
    }

    /**
     * Stops moving: the move ends {@code ABORTED | MOVEMENT_STOP | FORCED_SCRIPT}, and the body stops.
     *
     * @implNote Unreal's {@code StopMovement}.
     */
    @ScriptCallable(
            category = "es_ai/es_navigation",
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"stop", "halt"})
    public void stopMovement() {
        PathFollowingComponent following = pathFollowing();
        if (following != null) {
            following.abortMove(
                    PathFollowingResult.MOVEMENT_STOP | PathFollowingResult.FORCED_SCRIPT, PathFollower.ANY_REQUEST);
        }
    }

    /**
     * Where moving is: idle, waiting for its path, paused, or moving.
     *
     * @implNote Unreal's {@code GetMoveStatus}.
     */
    @ScriptCallable(pure = true, category = "es_ai/es_navigation")
    public PathFollowingStatus getMoveStatus() {
        PathFollowingComponent following = pathFollowing();
        return following == null ? PathFollowingStatus.IDLE : following.status();
    }

    /**
     * Whether the path being followed stops short of its goal.
     *
     * @implNote Unreal's {@code HasPartialPath}.
     */
    @ScriptCallable(pure = true, category = "es_ai/es_navigation")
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

    /**
     * The point being walked to; zero when there is none.
     *
     * @implNote Unreal's {@code GetImmediateMoveDestination}.
     */
    @ScriptCallable(name = "getImmediateMoveDestination", pure = true, category = "es_ai/es_navigation")
    public Vector3f immediateMoveDestination() {
        Vec3 at = getImmediateMoveDestination();
        return at == null ? new Vector3f() : new Vector3f((float) at.x, (float) at.y, (float) at.z);
    }

    /**
     * Whether a body that stops getting anywhere ends its move Blocked.
     *
     * @param enable on or off
     * @implNote Unreal's {@code SetMoveBlockDetection}.
     */
    @ScriptCallable(category = "es_ai/es_navigation", side = ScriptSide.AUTHORITY_ONLY)
    public void setMoveBlockDetection(boolean enable) {
        PathFollowingComponent following = pathFollowing();
        if (following != null) {
            following.setUseBlockDetection(enable);
        }
    }

    /**
     * The {@code path_following} moves go through, or none.
     *
     * @implNote Unreal's {@code GetPathFollowingComponent}.
     */
    @ScriptCallable(pure = true, category = "es_ai/es_navigation")
    @Nullable
    public PathFollowingComponent getPathFollowingComponent() {
        return pathFollowing();
    }

    // ---- team and perception (doc 50 §6) ----

    @Override
    public GameplayTag team() {
        return team;
    }

    /** Its team — Unreal's {@code GetGenericTeamId}. */
    public GameplayTag getTeam() {
        return team;
    }

    /**
     * Moves it to {@code team} — Unreal's {@code SetGenericTeamId}, which leaves its perception as it was ("@todo
     * notify perception system"); the perception beside it takes the new team here at once
     * ({@link AIPerceptionComponent#requestStimuliListenerUpdate}).
     */
    @Override
    public void setTeam(@Nullable GameplayTag team) {
        GameplayTag to = team == null ? TeamAgent.NO_TEAM : team;
        if (to.equals(this.team)) {
            return;
        }
        this.team = to;
        markStateDirty();
        AIPerceptionComponent perception = getAIPerceptionComponent();
        if (perception != null) {
            perception.requestStimuliListenerUpdate();
        }
    }

    /**
     * The {@code ai_perception} beside it, or none.
     *
     * @implNote Unreal's {@code GetAIPerceptionComponent}.
     */
    @ScriptCallable(pure = true, category = "es_ai/es_perception")
    @Nullable
    public AIPerceptionComponent getAIPerceptionComponent() {
        if (perception != null && perception.owner() != null) {
            return perception;
        }
        perception = owner() == null ? null : owner().getComponentInParent(AIPerceptionComponent.class);
        return perception;
    }

    /**
     * Asks where {@code predictedActor} will be: its perception is told, as a prediction stimulus, where the body will be
     * in {@code predictionTime} seconds.
     *
     * @param predictedActor the body foreseen
     * @param predictionTime how far ahead, seconds
     * @implNote Unreal's {@code RequestControllerPredictionEvent}.
     */
    @ScriptCallable(
            category = "es_ai/es_perception",
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"predict", "foresee", "lead", "intercept"})
    public void requestControllerPredictionEvent(
            @Nullable Entity predictedActor, @ScriptPin(defaultValue = "1") float predictionTime) {
        Entity body = hostEntity();
        if (predictedActor != null && body != null && body.level() instanceof ServerLevel server) {
            PerceptionLibrary.requestPawnPredictionEvent(
                    server, new PredictionEvent(body, predictedActor, predictionTime));
        }
    }

    /**
     * Its perception told a pass's bodies — Unreal's {@code ActorsPerceptionUpdated}, empty there and here: for a
     * Java controller of a game's own to answer.
     */
    public void actorsPerceptionUpdated(List<Entity> updatedActors) {}

    /**
     * Whether nothing blocks its eyes from {@code other}: from {@code viewPoint} — its body's eyes when that is the zero
     * vector — to the middle of {@code other}; failing that, for a living body within 80 blocks, to the top of it.
     *
     * @param other           the body looked at
     * @param viewPoint where it looks from; the zero vector for its body's eyes
     * @implNote Unreal's {@code AAIController::LineOfSightTo}; the top is Unreal's head, the capsule's top. Unreal's
     *           extra looks at the four sides are off by default ({@code bSkipExtraLOSChecks}) and are not made here,
     *           so its switch for them ({@code bAlternateChecks}) has no pin: it would change nothing.
     */
    @ScriptCallable(pure = true, category = "es_ai/es_perception")
    public boolean lineOfSightTo(@Nullable Entity other, Vector3fc viewPoint) {
        Entity body = hostEntity();
        if (other == null || body == null || other.level() != body.level()) {
            return false;
        }
        Vec3 eyes = viewPoint.lengthSquared() == 0f
                ? body.getEyePosition()
                : new Vec3(viewPoint.x(), viewPoint.y(), viewPoint.z());
        Vec3 middle = other.getBoundingBox().getCenter();
        if (LineOfSight.clear(body.level(), eyes, middle, body, other, null)) {
            return true;
        }
        if (!(other instanceof LivingEntity) || eyes.distanceToSqr(middle) > FAR_SIGHT * FAR_SIGHT) {
            return false;
        }
        Vec3 head = new Vec3(middle.x, other.getBoundingBox().maxY, middle.z);
        return LineOfSight.clear(body.level(), eyes, head, body, other, null);
    }

    /** Unreal's {@code FARSIGHTTHRESHOLD}, 8000 cm. */
    private static final double FAR_SIGHT = 80.0;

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
     * one before did — Java's, then a script's Move Completed.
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
        moveCompleted.broadcast(new MoveCompleted(requestId, result));
    }

    private MoveRequestResult move(MoveRequest request, int replacedFlags) {
        if (!isActive()) {
            // let go of its body: nothing here would carry a move out — Unreal's controller with no pawn has no
            // movement component to ask, and its RequestMove refuses
            return MoveRequestResult.FAILED;
        }
        listen();
        PathFollowingComponent following = pathFollowing();
        Entity host = hostEntity();
        if (following == null || host == null || !(level() instanceof ServerLevel server) || !following.canFollow()) {
            // nothing here would carry a move out: nothing is asked, nothing ended
            return MoveRequestResult.FAILED;
        }
        MoveRequest asked = request.copy();
        if (asked.filter() == null) {
            asked.setNavigationFilter(defaultNavigationFilter());
        }
        NavAgent agent = following.agentNow();
        boolean radiusOk =
                asked.acceptanceRadius() >= 0f || asked.acceptanceRadius() == PathFollower.DEFAULT_ACCEPTANCE_RADIUS;
        if (!asked.isValid()
                || !radiusOk
                || agent == null
                || asked.goalActor() != null && asked.goalActor().level() != host.level()) {
            return failed(following, replacedFlags);
        }
        NavigationSystem system = NavigationSystem.of(server);
        boolean awaitsGround = false;
        MoveRequest forNow = asked;
        if (asked.goalActor() == null && asked.projectGoalOnNavigation()) {
            // put on the ground first, as Unreal's — with pathfinding or without; refused when there is none near. But
            // ground not built yet is not ground known to be missing: a move that finds its way is made, the goal put
            // on what is built of its ground for now, and for good once all of it is built (doc 50 §5.8) — handed on
            // as asked, to be put on the ground from there. A straight walk has no searches to put it on the ground
            // later: it is refused, as Unreal's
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
            // the move under way ends as any replaced move does: a script's forced (Unreal's MoveToActor and
            // MoveToLocation abort it ForcedScript | NewRequest before asking)
            long id = following.requestMoveWithImmediateFinish(
                    PathFollowingResult.of(PathFollowingResult.Code.SUCCESS, PathFollowingResult.ALREADY_AT_GOAL),
                    replacedFlags);
            return id == PathFollower.INVALID_REQUEST
                    ? MoveRequestResult.FAILED
                    : new MoveRequestResult(MoveRequestResult.Code.ALREADY_AT_GOAL, id);
        }
        NavPath path = null;
        if (!asked.usePathfinding()) {
            path = PathFollowingComponent.straightPath(
                    host.position(), asked.goalPosition(), PathFollowingComponent.moveKind(agent));
        } else if (!asked.asyncPathfinding()) {
            NavPathQuery query = PathFollowingComponent.queryFor(
                            asked, agent, asked.filter(), host.position(), forNow.goalPosition())
                    .withQuerier(host);
            if (awaitsGround) {
                // its ground not all built: asked for as the one a worker finds is, needing no ground at its end — the
                // ground for it may be in what is not built yet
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
        return id == PathFollower.INVALID_REQUEST
                ? MoveRequestResult.FAILED
                : new MoveRequestResult(MoveRequestResult.Code.REQUEST_SUCCESSFUL, id);
    }

    /** A move that could not be made still ends the one under way, and stops the body — the caller asked to go elsewhere. */
    private static MoveRequestResult failed(PathFollowingComponent following, int replacedFlags) {
        following.abortMove(PathFollowingResult.NEW_REQUEST | replacedFlags, PathFollower.ANY_REQUEST);
        return MoveRequestResult.FAILED;
    }

    // ---- focus ----

    /** Looks at {@code actor} at {@code priority} — Unreal's {@code SetFocus}; null clears it. */
    public void setFocus(@Nullable Entity actor, int priority) {
        int at = slot(priority);
        focusActors[at] = actor;
        focalPoints[at] = null;
    }

    /**
     * Looks at {@code newFocus}, at the gameplay priority: above the move's own focus; none clears it.
     *
     * @param newFocus what to look at
     * @implNote Unreal's {@code SetFocus}, at the gameplay priority as its Blueprint one is.
     */
    @ScriptCallable(
            name = "setFocus",
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"look at", "focus"})
    public void setFocus(@Nullable Entity newFocus) {
        setFocus(newFocus, FOCUS_GAMEPLAY);
    }

    /** Looks at {@code point} at {@code priority} — Unreal's {@code SetFocalPoint}. */
    public void setFocalPoint(Vec3 point, int priority) {
        int at = slot(priority);
        focusActors[at] = null;
        focalPoints[at] = point;
    }

    /**
     * Looks at {@code fp}, at the gameplay priority: above the move's own focus.
     *
     * @param fp where to look
     * @implNote Unreal's {@code SetFocalPoint}, at the gameplay priority as its Blueprint one is.
     */
    @ScriptCallable(
            name = "setFocalPoint",
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"look at", "focus"})
    public void setFocalPoint(Vector3fc fp) {
        setFocalPoint(new Vec3(fp.x(), fp.y(), fp.z()), FOCUS_GAMEPLAY);
    }

    /** Forgets {@code priority}'s focus — Unreal's {@code ClearFocus}. */
    public void clearFocus(int priority) {
        int at = slot(priority);
        focusActors[at] = null;
        focalPoints[at] = null;
    }

    /**
     * Forgets the gameplay focus: the move's own focus stays.
     *
     * @implNote Unreal's {@code ClearFocus} as its Blueprint one is.
     */
    @ScriptCallable(
            name = "clearFocus",
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"focus"})
    public void clearFocus() {
        clearFocus(FOCUS_GAMEPLAY);
    }

    /**
     * What it looks at, of the highest priority that has a focus, or none, when that one is a point.
     *
     * @implNote Unreal's {@code GetFocusActor}.
     */
    @ScriptCallable(pure = true)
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

    /**
     * Where it looks, of the highest priority that has a focus; an invalid location (Is Valid AI Location says no) when
     * there is none.
     *
     * @implNote Unreal's {@code GetFocalPoint}.
     */
    @ScriptCallable(name = "getFocalPoint", pure = true)
    public Vector3f focalPoint() {
        return toScript(getFocalPoint());
    }

    /**
     * Where it would look on {@code actor} — a living body's eyes, the middle of anything else; an invalid location for
     * none.
     *
     * @param actor the body
     * @implNote Unreal's {@code GetFocalPointOnActor}.
     */
    @ScriptCallable(pure = true)
    public Vector3f getFocalPointOnActor(@Nullable Entity actor) {
        return toScript(actor == null ? null : pointOn(actor));
    }

    /** {@code priority}'s focus, a body's eyes or the middle of anything else, or a point — or null. */
    @Nullable
    public Vec3 getFocalPointForPriority(int priority) {
        int at = slot(priority);
        Entity actor = focusActors[at];
        if (actor != null && !actor.isRemoved()) {
            return pointOn(actor);
        }
        return focalPoints[at];
    }

    private static Vec3 pointOn(Entity actor) {
        return actor instanceof LivingEntity
                ? actor.getEyePosition()
                : actor.getBoundingBox().getCenter();
    }

    private static Vector3f toScript(@Nullable Vec3 point) {
        return point == null
                ? new Vector3f(AIHelperLibrary.INVALID_LOCATION)
                : new Vector3f((float) point.x, (float) point.y, (float) point.z);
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
        setFocalPoint(
                new Vec3(
                        ahead.x + command.faceX * FOCAL_POINT_DISTANCE,
                        host.getEyeY(),
                        ahead.z + command.faceZ * FOCAL_POINT_DISTANCE),
                FOCUS_MOVE);
    }

    /**
     * The control rotation toward the focus — Unreal's {@code UpdateControlRotation}: from the eyes to the
     * focal point; levelled unless the focus is a living body. {yaw, pitch} in Minecraft's degrees. Nothing to look at:
     * null — the look goes back to where the body faces, Unreal's {@code bSetControlRotationFromPawnOrientation} — or,
     * that switched off, the look it last wrote.
     */
    @Nullable
    public float[] updateControlRotation() {
        Entity host = hostEntity();
        Vec3 focus = getFocalPoint();
        if (host == null) {
            return null;
        }
        if (focus == null) {
            return controlRotationFromPawn ? null : lastLook;
        }
        Vec3 eyes = host.getEyePosition();
        double dx = focus.x - eyes.x;
        double dy = focus.y - eyes.y;
        double dz = focus.z - eyes.z;
        double across = Math.sqrt(dx * dx + dz * dz);
        if (across < 1.0E-6 && Math.abs(dy) < 1.0E-6) {
            return controlRotationFromPawn ? null : lastLook;
        }
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = getFocusActor() instanceof LivingEntity ? (float) -Math.toDegrees(Math.atan2(dy, across)) : 0f;
        lastLook = new float[] {yaw, pitch};
        return lastLook;
    }

    @Nullable
    private PathFollowingComponent pathFollowing() {
        return owner() == null ? null : owner().getComponentInParent(PathFollowingComponent.class);
    }

    /** The brain beside it — Unreal's {@code FindComponentByClass<UBrainComponent>}. */
    @Nullable
    private BrainComponent brain() {
        return owner() == null ? null : owner().getComponentInParent(BrainComponent.class);
    }
}
