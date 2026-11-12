package com.lowdragmc.entitystudio.runtime.statetree;

import com.lowdragmc.entitystudio.core.navigation.NavFilterName;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollower;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingResult;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingStatus;
import com.lowdragmc.entitystudio.core.statetree.StateTreeExecutionContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeLinker;
import com.lowdragmc.entitystudio.core.statetree.StateTreeRunStatus;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTaskBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeText;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTransitionResult;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.FinishTaskType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeWeakExecutionContext;
import com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent;
import com.lowdragmc.entitystudio.runtime.navigation.MoveRequest;
import com.lowdragmc.entitystudio.runtime.navigation.MoveRequestResult;
import com.lowdragmc.entitystudio.runtime.navigation.PathFollowingComponent;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Move To</b> — Unreal's {@code FStateTreeMoveToTask} ({@code GameplayStateTree Tasks/StateTreeMoveToTask.h/.cpp}): the body's
 * AI controller moves it to Destination, or to Target Actor — followed as it moves, or its place when entered, as Track
 * Moving Goal says — succeeding when it gets there and failing when it cannot. Doc 52 research
 * {@code ue-builtin-nodes.md} §1.3.
 *
 * <p>Unreal's task drives a {@code UAITask_MoveTo}; what of it the task reaches is {@link Move}. It does not tick, but for one
 * case: Destination bound, Track Moving Goal on or bound, no Target Actor possible — then it is ticked, its bindings copied
 * first, and moves again once Destination is more than Destination Move Tolerance from where it was asked to go (Unreal
 * decides this as the tree compiles, {@code Compile} / {@code Link}). A body following an actor is kept after it by
 * navigation, not here.
 *
 * <p>Not as Unreal's:
 * <ul>
 *   <li>The controller is not a context property: the tree's one context is its owner (doc 52 §2.2), and the task asks for
 *       the body's {@code ai_controller} as external data — the tree does not start on a body without one, as an Unreal AI
 *       tree does not start without its controller.</li>
 *   <li>Its request's defaults are every move's ({@link MoveRequest}; doc 50 §5.5 deviation 3, one set of defaults): Acceptable
 *       Radius −1, a tenth of the body's radius, where Unreal's is 5 cm.</li>
 *   <li>Unreal's move writes the goal it put on the ground back into the task's request, and the tick compares that with
 *       Destination — with the default tolerance 0, a place not exactly on the ground moves again every tick. Here the tick
 *       compares Destination with the place the move was asked for, so it moves again only when Destination moved.</li>
 *   <li>No gameplay-task queue: a move is never paused for a more important task's.</li>
 * </ul>
 */
public class StateTreeMoveToTask extends StateTreeTaskBase {

    /** Unreal's {@code bSavedShouldCallTick}: set as the tree compiles, read as it links. */
    boolean savedShouldCallTick;

    private transient StateTreeLinker.Handle<AIControllerComponent> controller;

    public static class Data {
        /** Where to go, when there is no Target Actor. */
        @Configurable(name = "es.state_tree.property.destination")
        public Vec3 destination = Vec3.ZERO;
        /** The body to go to — a Parameter one binds, as nothing saved can point at a body. */
        @Nullable
        public Entity targetActor;
        /** How near is near enough, blocks; −1 for a tenth of the body's radius. */
        @Configurable(
                name = "es.state_tree.property.acceptable_radius",
                tips = "es.state_tree.property.acceptable_radius.tips")
        @ConfigNumber(range = {-1, Float.MAX_VALUE})
        public float acceptableRadius = PathFollower.DEFAULT_ACCEPTANCE_RADIUS;
        /** How far Destination may move before the body is sent again; best under Acceptable Radius. */
        @Configurable(
                name = "es.state_tree.property.destination_move_tolerance",
                tips = "es.state_tree.property.destination_move_tolerance.tips")
        @ConfigNumber(range = {0, Float.MAX_VALUE})
        public float destinationMoveTolerance;
        /** Which ground it crosses and what that costs; none for the controller's default. */
        @Configurable(name = "es.state_tree.property.filter")
        public NavFilterName filter = NavFilterName.NONE;

        @Configurable(name = "es.state_tree.property.allow_strafe")
        public boolean allowStrafe;

        @Configurable(
                name = "es.state_tree.property.allow_partial_path",
                tips = "es.state_tree.property.allow_partial_path.tips")
        public boolean allowPartialPath = true;

        @Configurable(
                name = "es.state_tree.property.track_moving_goal",
                tips = "es.state_tree.property.track_moving_goal.tips")
        public boolean trackMovingGoal = true;

        @Configurable(name = "es.state_tree.property.require_navigable_end_location")
        public boolean requireNavigableEndLocation = true;

        @Configurable(
                name = "es.state_tree.property.project_goal_location",
                tips = "es.state_tree.property.project_goal_location.tips")
        public boolean projectGoalLocation = true;

        @Configurable(name = "es.state_tree.property.reach_test_includes_agent_radius")
        public boolean reachTestIncludesAgentRadius = true;

        @Configurable(name = "es.state_tree.property.reach_test_includes_goal_radius")
        public boolean reachTestIncludesGoalRadius = true;
        /** The move under way — Unreal's {@code MoveToTask}. */
        @Nullable
        Move move;
    }

    /** {@code StateTreeMoveToTask.cpp:16-21}. */
    public StateTreeMoveToTask() {
        shouldCallTick = false;
        shouldCopyBoundPropertiesOnTick = false;
        shouldCopyBoundPropertiesOnExitState = false;
    }

    @Override
    public Class<?> getInstanceDataType() {
        return Data.class;
    }

    /**
     * Unreal's ({@code StateTreeMoveToTask.cpp:188-203}): {@code Move To} and where Target Actor, else Destination, is bound
     * from — nothing more when neither is bound.
     */
    @Override
    public StateTreeText getDescription(DescriptionContext context) {
        StateTreeText target = context.boundTo("targetActor");
        if (target == null) {
            target = context.boundTo("destination");
        }
        return StateTreeText.join(
                StateTreeText.translatable("es.state_tree.desc.move_to").bold(),
                StateTreeText.literal(" "),
                target == null ? StateTreeText.EMPTY : target);
    }

    @Override
    public String getIconName() {
        return ICON_MOVEMENT;
    }

    /**
     * {@code StateTreeMoveToTask.cpp:167-185}: ticked only when Destination is bound and may move, and no Target Actor can
     * take its place.
     */
    @Override
    public ValidationResult compile(CompileContext context) {
        if (context.getInstanceData() instanceof Data data
                && context.hasBindingForProperty("destination")
                && (data.trackMovingGoal || context.hasBindingForProperty("trackMovingGoal"))
                && data.targetActor == null
                && !context.hasBindingForProperty("targetActor")) {
            savedShouldCallTick = true;
        }
        return ValidationResult.VALID;
    }

    /** {@code StateTreeMoveToTask.cpp:23-29}: the flags the compile decided, and the controller asked for. */
    @Override
    public boolean link(StateTreeLinker linker) {
        controller = linker.linkExternalData(AIControllerComponent.class);
        shouldCallTick = savedShouldCallTick;
        shouldCopyBoundPropertiesOnTick = savedShouldCallTick;
        return true;
    }

    /** {@code StateTreeMoveToTask.cpp:31-47}. */
    @Override
    public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
        Data data = context.getInstanceData(this, Data.class);
        AIControllerComponent ai = context.getExternalData(controller);
        if (ai == null) {
            context.getLog().error("FStateTreeMoveToTask failed since AIController is missing.");
            return StateTreeRunStatus.FAILED;
        }
        return performMoveTask(context, ai, data);
    }

    /** {@code StateTreeMoveToTask.cpp:49-68}: a moving Destination sent again once it moved far enough. */
    @Override
    public StateTreeRunStatus tick(StateTreeExecutionContext context, float deltaTime) {
        Data data = context.getInstanceData(this, Data.class);
        if (data.move == null) {
            return StateTreeRunStatus.FAILED;
        }
        if (data.trackMovingGoal && data.targetActor == null) {
            Vec3 asked = data.move.request().goalLocation();
            double tolerance = data.destinationMoveTolerance;
            if (asked != null && asked.distanceToSqr(data.destination) > tolerance * tolerance) {
                AIControllerComponent ai = context.getExternalData(controller);
                if (ai != null) {
                    return performMoveTask(context, ai, data);
                }
            }
        }
        return StateTreeRunStatus.RUNNING;
    }

    /** {@code StateTreeMoveToTask.cpp:70-81}: a move still under way is cancelled — with no word of how it ended. */
    @Override
    public void exitState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
        Data data = context.getInstanceData(this, Data.class);
        if (data.move != null && !data.move.isFinished()) {
            data.move.externalCancel();
        }
        data.move = null;
    }

    /** Unreal's {@code PerformMoveTask} ({@code StateTreeMoveToTask.cpp:95-164}). */
    protected StateTreeRunStatus performMoveTask(
            StateTreeExecutionContext context, AIControllerComponent ai, Data data) {
        MoveRequest request;
        if (data.targetActor != null) {
            request = data.trackMovingGoal
                    ? MoveRequest.toActor(data.targetActor)
                    : MoveRequest.toLocation(data.targetActor.position());
        } else {
            request = MoveRequest.toLocation(data.destination);
        }
        request.setNavigationFilter(data.filter.resolve(ai.defaultNavigationFilter()))
                .setAllowPartialPath(data.allowPartialPath)
                .setAcceptanceRadius(data.acceptableRadius)
                .setCanStrafe(data.allowStrafe)
                .setReachTestIncludesAgentRadius(data.reachTestIncludesAgentRadius)
                .setReachTestIncludesGoalRadius(data.reachTestIncludesGoalRadius)
                .setRequireNavigableEndLocation(data.requireNavigableEndLocation)
                .setProjectGoalOnNavigation(data.projectGoalLocation)
                .setUsePathfinding(true);
        if (request.isValid()) {
            data.move = prepareMoveToTask(ai, data.move, request);
            if (data.move != null) {
                boolean wasActive = data.move.isActive();
                if (wasActive) {
                    data.move.conditionalPerformMove();
                } else {
                    data.move.readyForActivation();
                }
                if (!wasActive) {
                    if (data.move.isFinished()) {
                        return data.move.wasMoveSuccessful() ? StateTreeRunStatus.SUCCEEDED : StateTreeRunStatus.FAILED;
                    }
                    StateTreeWeakExecutionContext weak = context.makeWeakExecutionContext();
                    data.move.onMoveTaskFinished(result -> weak.finishTask(
                            result == PathFollowingResult.Code.SUCCESS
                                    ? FinishTaskType.SUCCEEDED
                                    : FinishTaskType.FAILED));
                }
                return StateTreeRunStatus.RUNNING;
            }
        }
        context.getLog().error("FStateTreeMoveToTask failed because it doesn't have a destination.");
        return StateTreeRunStatus.FAILED;
    }

    /** Unreal's {@code PrepareMoveToTask} ({@code StateTreeMoveToTask.cpp:83-93}): the move there is, or a new one, set up. */
    @Nullable
    protected Move prepareMoveToTask(AIControllerComponent ai, @Nullable Move existing, MoveRequest request) {
        Move move = existing != null ? existing : new Move(ai);
        move.setUp(request);
        return move;
    }

    /**
     * <b>One move</b> — the part of Unreal's {@code UAITask_MoveTo} ({@code AITask_MoveTo.cpp}) a Move To reaches: set up with
     * a request, made on the controller, and finished by how the move ended — Success, or why not — or cancelled with no
     * word. A move another asked for that takes its place is not its end: it waits, as Unreal's does
     * ({@code OnRequestFinished}, :285-313), unless a script forced it.
     */
    public static final class Move {

        private enum State {
            AWAITING_ACTIVATION,
            ACTIVE,
            FINISHED
        }

        private final AIControllerComponent controller;
        private MoveRequest request = MoveRequest.toLocation(Vec3.ZERO);
        private State state = State.AWAITING_ACTIVATION;
        private long requestId = PathFollower.INVALID_REQUEST;

        @Nullable
        private PathFollowingResult.Code moveResult;

        private final PathFollower.Listener listener = this::onRequestFinished;
        private final List<Consumer<PathFollowingResult.Code>> finished = new ArrayList<>(1);
        private boolean listening;

        Move(AIControllerComponent controller) {
            this.controller = controller;
        }

        /** Unreal's {@code SetUp}: the request the next move makes. */
        void setUp(MoveRequest request) {
            this.request = request;
        }

        MoveRequest request() {
            return request;
        }

        boolean isActive() {
            return state == State.ACTIVE;
        }

        boolean isFinished() {
            return state == State.FINISHED;
        }

        /** Unreal's {@code WasMoveSuccessful}. */
        boolean wasMoveSuccessful() {
            return moveResult == PathFollowingResult.Code.SUCCESS;
        }

        /** Unreal's {@code OnMoveTaskFinished}. */
        void onMoveTaskFinished(Consumer<PathFollowingResult.Code> listener) {
            finished.add(listener);
        }

        /** Unreal's {@code ReadyForActivation} → {@code Activate} (:115-124) — no task queue here, so at once. */
        void readyForActivation() {
            state = State.ACTIVE;
            requestId = PathFollower.INVALID_REQUEST;
            conditionalPerformMove();
        }

        /** Unreal's {@code ConditionalPerformMove} (:126-138). */
        void conditionalPerformMove() {
            performMove();
        }

        /**
         * Unreal's {@code PerformMove} (:140-182): no longer listening to the move it replaces — whose end is not this
         * one's — and listening again once a move is made; one ended at once is answered here.
         */
        private void performMove() {
            resetObservers();
            MoveRequestResult result = controller.moveTo(request);
            switch (result.code()) {
                case FAILED -> finishMoveTask(PathFollowingResult.Code.INVALID);
                case ALREADY_AT_GOAL -> {
                    requestId = result.moveId();
                    onRequestFinished(
                            requestId,
                            PathFollowingResult.of(
                                    PathFollowingResult.Code.SUCCESS, PathFollowingResult.ALREADY_AT_GOAL));
                }
                case REQUEST_SUCCESSFUL -> {
                    requestId = result.moveId();
                    controller.addMoveCompletedListener(listener);
                    listening = true;
                }
            }
        }

        /** Unreal's {@code OnRequestFinished} (:285-313). */
        private void onRequestFinished(long id, PathFollowingResult result) {
            if (state != State.ACTIVE || id != requestId) {
                return;
            }
            // replaced by a newer request nobody forced: not this move's end
            if (result.has(PathFollowingResult.USER_ABORT)
                    && result.has(PathFollowingResult.NEW_REQUEST)
                    && !result.has(PathFollowingResult.FORCED_SCRIPT)) {
                return;
            }
            requestId = PathFollower.INVALID_REQUEST;
            finishMoveTask(result.code());
        }

        /**
         * Unreal's {@code FinishMoveTask} (:85-113): no longer listening, the move stopped if still going — its stopping is
         * not heard — then told, once.
         */
        private void finishMoveTask(PathFollowingResult.Code code) {
            resetObservers();
            abortOwnMove();
            moveResult = code;
            state = State.FINISHED;
            for (Consumer<PathFollowingResult.Code> listener : List.copyOf(finished)) {
                listener.accept(code);
            }
        }

        /**
         * Unreal's {@code ExternalCancel} → {@code OnDestroy} (:264-283): no longer listening, then the move stopped — so
         * nobody is told, and the state left is not finished by it.
         */
        void externalCancel() {
            if (state == State.FINISHED) {
                return;
            }
            state = State.FINISHED;
            resetObservers();
            abortOwnMove();
        }

        private void abortOwnMove() {
            long id = requestId;
            requestId = PathFollower.INVALID_REQUEST;
            if (id == PathFollower.INVALID_REQUEST) {
                return;
            }
            PathFollowingComponent following = controller.getPathFollowingComponent();
            if (following != null && following.status() != PathFollowingStatus.IDLE) {
                following.abortMove(PathFollowingResult.OWNER_FINISHED, id);
            }
        }

        /** Unreal's {@code ResetObservers}: the move's end no longer heard. */
        private void resetObservers() {
            if (listening) {
                controller.removeMoveCompletedListener(listener);
                listening = false;
            }
        }
    }
}
