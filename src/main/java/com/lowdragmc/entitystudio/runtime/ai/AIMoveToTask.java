package com.lowdragmc.entitystudio.runtime.ai;

import com.lowdragmc.entitystudio.core.navigation.follow.PathFollower;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingResult;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.navigation.MoveRequest;
import com.lowdragmc.entitystudio.runtime.navigation.MoveRequestResult;
import com.lowdragmc.entitystudio.runtime.prefab.ESTimers;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTask;
import com.lowdragmc.entitystudio.runtime.script.ScriptTaskHost;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * AI MoveTo — Unreal's {@code UAIAsyncTaskBlueprintProxy} and its node ({@code K2Node_AIMoveTo}, doc 50 §5.11):
 * the body its AI controller steers sent to a place or a body, and a wait for how it ends — On Success when it got there,
 * On Fail with why not.
 *
 * <p>The move is the controller's own Move To — so the request's defaults are everyone's ({@link MoveRequest}, §5.5
 * deviation 3), its filter is the controller's default, and it strafes as the controller's Allow Strafe says, as
 * Unreal's. A move asked for after it — another AI MoveTo, a Move To, Stop Movement — ends it: On Fail, Aborted.
 *
 * <p>An answer had at once — already there, or no move made — is said a tenth of a second later, on a timer as
 * Unreal's {@code CreateMoveToProxyObject} sets one: Then goes on first, and a script that asks again from On Fail or
 * On Success asks again at that pace rather than inside its own answer. The server's alone: a client's copy of the body
 * steers nothing, and the call is skipped there — only Then goes on, as a Blueprint on a client without an AI controller.
 *
 * <p>Not as Unreal's (§5.11 deviation 1): a body no AI controller steers fails, Invalid, where Unreal's says nothing at
 * all and the script waits for ever; a move that could not be made fails Invalid, where Unreal's says Aborted; and a
 * controller switched off mid-move fails, Aborted, where Unreal's, its pawn let go of, says nothing.
 */
@ScriptClass(category = "es_ai")
public final class AIMoveToTask implements ScriptTask {

    /**
     * How the move went.
     *
     * @param movementResult Success, or why not: Blocked, Off Path, Aborted, Invalid
     * @implNote Unreal's {@code Movement Result}.
     */
    @ScriptStruct
    public record MoveResult(@ScriptProperty PathFollowingResult.Code movementResult) {}

    /** It got there. */
    @ScriptDelegate
    public final MulticastDelegate<MoveResult> onSuccess = new MulticastDelegate<>();

    /** It did not: blocked, off its path, cut short, or never made — Movement Result says which. */
    @ScriptDelegate
    public final MulticastDelegate<MoveResult> onFail = new MulticastDelegate<>();

    /** How much later an answer had at once is said, seconds — Unreal's timer in {@code CreateMoveToProxyObject}. */
    private static final float SOON = 0.1f;

    private final ScriptTaskHost host;

    @Nullable
    private final ScriptContext context;

    @Nullable
    private final Entity pawn;

    private final Vector3f destination;

    @Nullable
    private final Entity targetActor;

    private final float acceptanceRadius;
    private final boolean stopOnOverlap;

    @Nullable
    private AIControllerComponent controller;

    private long requestId = PathFollower.INVALID_REQUEST;
    private boolean ended;
    private final PathFollower.Listener listener = this::onMoveCompleted;
    /** The timer an answer had at once waits on, and whose timers it is. */
    @Nullable
    private ESTimers timers;

    private ESTimers.Handle soon = ESTimers.Handle.NONE;

    private AIMoveToTask(
            ScriptTaskHost host,
            @Nullable ScriptContext context,
            @Nullable Entity pawn,
            Vector3fc destination,
            @Nullable Entity targetActor,
            float acceptanceRadius,
            boolean stopOnOverlap) {
        this.host = host;
        this.context = context;
        this.pawn = pawn;
        this.destination = new Vector3f(destination);
        this.targetActor = targetActor;
        this.acceptanceRadius = acceptanceRadius;
        this.stopOnOverlap = stopOnOverlap;
    }

    /**
     * Sends a body to a place, or to a body wherever it goes, and waits for how it ends.
     *
     * @param host             the run holding it
     * @param context          the run
     * @param pawn             the body, steered by its AI controller; unwired, the script's own
     * @param destination      where to go, when there is no Target Actor
     * @param targetActor      the body to go to, wherever it goes
     * @param acceptanceRadius how near is near enough, blocks; −1 for a tenth of the body's radius
     * @param stopOnOverlap    count the body's own radius in, so touching is near enough
     * @return the task
     * @implNote Unreal's {@code AI MoveTo}.
     */
    @ScriptCallable(
            name = "aiMoveTo",
            displayName = "AI MoveTo",
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"move", "go", "walk", "chase", "path"})
    public static AIMoveToTask aiMoveTo(
            @ScriptPin(hidden = true) ScriptTaskHost host,
            ScriptContext context,
            @ScriptPin(defaultToSelf = true) @Nullable Entity pawn,
            Vector3fc destination,
            @Nullable Entity targetActor,
            @ScriptPin(defaultValue = "-1") float acceptanceRadius,
            @ScriptPin(defaultValue = "true") boolean stopOnOverlap) {
        return new AIMoveToTask(host, context, pawn, destination, targetActor, acceptanceRadius, stopOnOverlap);
    }

    /** The move's id — what the controller's Move Completed names it by; −1 when none was made. */
    @ScriptProperty
    public long requestId() {
        return requestId;
    }

    @Override
    public void activate() {
        controller = pawn == null ? null : ESEntityRuntime.find(pawn, AIControllerComponent.class);
        if (controller == null) {
            endSoon(onFail, PathFollowingResult.Code.INVALID);
            return;
        }
        // listening before asking: a move made and ended at once is heard by its id, which is only known after
        controller.addMoveCompletedListener(listener);
        MoveRequest request = AIHelperLibrary.requestFor(targetActor, destination)
                .setAcceptanceRadius(acceptanceRadius)
                .setReachTestIncludesAgentRadius(stopOnOverlap)
                .setCanStrafe(controller.allowStrafe());
        MoveRequestResult asked = controller.moveTo(request);
        switch (asked.code()) {
            case ALREADY_AT_GOAL -> {
                requestId = asked.moveId();
                endSoon(onSuccess, PathFollowingResult.Code.SUCCESS);
            }
            case FAILED -> endSoon(onFail, PathFollowingResult.Code.INVALID);
            case REQUEST_SUCCESSFUL -> requestId = asked.moveId();
        }
    }

    /** An answer had at once, said {@link #SOON} later on the script's timers — at once with none to wait on. */
    private void endSoon(MulticastDelegate<MoveResult> which, PathFollowingResult.Code code) {
        detach();
        PrefabInstance tree = context == null ? null : context.tree();
        if (tree == null) {
            end(which, code);
            return;
        }
        timers = tree.timers();
        soon = timers.set(this, SOON, () -> end(which, code));
    }

    private void onMoveCompleted(long id, PathFollowingResult result) {
        if (ended || id != requestId) {
            return;
        }
        if (result.code() == PathFollowingResult.Code.SUCCESS) {
            end(onSuccess, PathFollowingResult.Code.SUCCESS);
        } else {
            end(onFail, result.code());
        }
    }

    private void end(MulticastDelegate<MoveResult> which, PathFollowingResult.Code code) {
        if (ended) {
            return;
        }
        ended = true;
        detach();
        which.broadcast(new MoveResult(code));
        host.endTask(this);
    }

    /** Lets go of the controller and of an answer still to say; the move, if one is under way, goes on — the controller's. */
    @Override
    public void cancel() {
        ended = true;
        detach();
        if (timers != null) {
            timers.clear(soon);
        }
    }

    private void detach() {
        if (controller != null) {
            controller.removeMoveCompletedListener(listener);
        }
    }
}
