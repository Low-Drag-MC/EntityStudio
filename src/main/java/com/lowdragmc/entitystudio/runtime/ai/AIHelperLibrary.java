package com.lowdragmc.entitystudio.runtime.ai;

import com.lowdragmc.entitystudio.core.navigation.NavPath;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingStatus;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.navigation.MoveRequest;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationPath;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationSystem;
import com.lowdragmc.entitystudio.runtime.navigation.PathFollowingComponent;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * AI, from a script — Unreal's {@code UAIBlueprintHelperLibrary} (doc 50 §5.11): the controller of a body, Simple
 * Move To, the path being followed, and whether a location, a direction or a rotation is a real one. Its AI MoveTo is
 * {@link AIMoveToTask}.
 *
 * <p>Not here, for the reason of each (§5.11): Send AI Message, Get Blackboard, Spawn AI From Class and the AI resource
 * locks are a behaviour's — a brain and its tasks: Unreal's Run State Tree and its kin come with the state tree's script
 * surface (doc 52).
 */
@ScriptClass(category = "es_ai")
public final class AIHelperLibrary {

    /**
     * No place — Unreal's {@code FAISystem::InvalidLocation}, every component the largest float: what Get Focal Point
     * hands back with nothing to look at, and what Is Valid AI Location says no to. A double vector, as every place a
     * script holds is; a rotation's is {@link #INVALID_ROTATION}.
     */
    public static final Vector3dc INVALID_LOCATION = new Vector3d(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE);
    /** No rotation — Unreal's {@code FAISystem::InvalidRotation}, the same three largest floats. */
    public static final Vector3fc INVALID_ROTATION = new Vector3f(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE);

    private AIHelperLibrary() {}

    /**
     * The AI steering {@code controlledActor}; none for a body no {@code ai_controller} steers. Unwired, the script's
     * own body.
     *
     * @param controlledActor the body
     * @implNote Unreal's {@code Get AI Controller}. Unreal's means to default to self as well, but its
     *           {@code DefaultToSelf} meta names {@code ControlledObject}, not the pin, so there the pin stays empty.
     */
    @ScriptCallable(
            name = "getAIController",
            pure = true,
            keywords = {"ai controller", "controller"})
    @Nullable
    public static AIControllerComponent getAIController(
            @ScriptPin(defaultToSelf = true) @Nullable Entity controlledActor) {
        return controlledActor == null ? null : ESEntityRuntime.find(controlledActor, AIControllerComponent.class);
    }

    /**
     * Sends the body {@code controller} steers to {@code goal}, wherever it goes: Move To Actor with every default, and
     * nothing handed back; its Move Completed still says how it ends. A player's controller: not yet — a player's body is
     * steered by its own client, and moving it along a path needs that client to follow one; it does nothing, and says so
     * once.
     *
     * @param controller whose body
     * @param goal       the body to go to
     * @implNote Unreal's {@code Simple Move To Actor}. Players are left for later (doc 50 §5.11).
     */
    @ScriptCallable(
            category = "es_ai/es_navigation",
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"move", "click to move"})
    public static void simpleMoveToActor(@Nullable ControllerComponent controller, @Nullable Entity goal) {
        AIControllerComponent ai = aiOf(controller, "Simple Move To Actor");
        if (ai != null) {
            ai.moveToActor(goal, -1f, true, true, false, "", true);
        }
    }

    /**
     * Sends the body {@code controller} steers to {@code goal}: Move To Location with every default, and nothing handed
     * back. A player's controller does nothing yet, as with Simple Move To Actor.
     *
     * @param controller whose body
     * @param goal       where to go
     * @implNote Unreal's {@code Simple Move To Location}.
     */
    @ScriptCallable(
            category = "es_ai/es_navigation",
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"move", "click to move"})
    public static void simpleMoveToLocation(@Nullable ControllerComponent controller, Vector3dc goal) {
        AIControllerComponent ai = aiOf(controller, "Simple Move To Location");
        if (ai != null) {
            ai.moveToLocation(goal, -1f, true, true, true, false, "", true);
        }
    }

    /**
     * The way the body {@code controller} steers is following: the move's own, shared — found again as the move finds it
     * again, saying so, and its own once the move is over ({@link NavigationPath}). None when it follows nothing, or
     * while a move waits for its first path.
     *
     * @param controller whose body
     * @implNote Unreal's {@code Get Current Path}.
     */
    @ScriptCallable(pure = true, category = "es_ai/es_navigation")
    @Nullable
    public static NavigationPath getCurrentPath(@Nullable ControllerComponent controller) {
        PathFollowingComponent following = followingOf(controller);
        if (following == null || !(following.level() instanceof ServerLevel server)) {
            return null;
        }
        return NavigationPath.following(following, NavigationSystem.of(server));
    }

    /**
     * The corners of the way the body {@code controller} steers is following; none when it follows nothing.
     *
     * @param controller whose body
     * @implNote Unreal's {@code Get Current Path Points}.
     */
    @ScriptCallable(pure = true, category = "es_ai/es_navigation")
    public static List<Vector3d> getCurrentPathPoints(@Nullable ControllerComponent controller) {
        NavPath path = pathOf(controller);
        if (path == null) {
            return List.of();
        }
        List<Vector3d> points = new ArrayList<>(path.size());
        for (int i = 0; i < path.size(); i++) {
            points.add(new Vector3d(path.x(i), path.y(i), path.z(i)));
        }
        return points;
    }

    /**
     * Which point of its way the body {@code controller} steers left last: the start of the stretch it walks. −1 when it
     * follows nothing.
     *
     * @param controller whose body
     * @implNote Unreal's {@code Get Current Path Index}, which says 0 with no path: its own comment promises
     *           {@code INDEX_NONE}, but it returns the path following's segment start, which is 0 then.
     */
    @ScriptCallable(pure = true, category = "es_ai/es_navigation")
    public static int getCurrentPathIndex(@Nullable ControllerComponent controller) {
        PathFollowingComponent following = followingOf(controller);
        if (following == null || pathOf(controller) == null) {
            return -1;
        }
        return Math.max(0, following.currentSegmentEnd() - 1);
    }

    /**
     * The point of its way the next jump, drop, climb or door starts from; −1 when there is none ahead, or no way.
     *
     * @param controller whose body
     * @implNote Unreal's {@code Get Next Nav Link Index}: jumps, drops, climbs and doors are the moves a navigation mesh
     *           makes links of.
     */
    @ScriptCallable(pure = true, category = "es_ai/es_navigation")
    public static int getNextNavLinkIndex(@Nullable ControllerComponent controller) {
        int from = getCurrentPathIndex(controller);
        NavPath path = pathOf(controller);
        if (from < 0 || path == null) {
            return -1;
        }
        for (int i = from + 1; i < path.size(); i++) {
            byte kind = path.kind(i);
            if (kind == NavPath.JUMP || kind == NavPath.DROP || kind == NavPath.CLIMB || kind == NavPath.DOOR) {
                return i - 1;
            }
        }
        return -1;
    }

    /**
     * Whether {@code location} is a real place: every component a number, and none as large as the largest float, which
     * is how "no place" is said.
     *
     * @param location the place
     * @implNote Unreal's {@code Is Valid AI Location}.
     */
    @ScriptCallable(name = "isValidAILocation", pure = true)
    public static boolean isValidAILocation(Vector3dc location) {
        return Math.abs(location.x()) < Float.MAX_VALUE
                && Math.abs(location.y()) < Float.MAX_VALUE
                && Math.abs(location.z()) < Float.MAX_VALUE;
    }

    /**
     * Whether {@code directionVector} is a real direction: a real place, and not nothing.
     *
     * @param directionVector the direction
     * @implNote Unreal's {@code Is Valid AI Direction}.
     */
    @ScriptCallable(name = "isValidAIDirection", pure = true)
    public static boolean isValidAIDirection(Vector3fc directionVector) {
        return Math.abs(directionVector.x()) < Float.MAX_VALUE
                && Math.abs(directionVector.y()) < Float.MAX_VALUE
                && Math.abs(directionVector.z()) < Float.MAX_VALUE
                && (directionVector.x() != 0f || directionVector.y() != 0f || directionVector.z() != 0f);
    }

    /**
     * Whether {@code rotation} is a real one: anything but "no rotation".
     *
     * @param rotation pitch, yaw, roll
     * @implNote Unreal's {@code Is Valid AI Rotation}.
     */
    @ScriptCallable(name = "isValidAIRotation", pure = true)
    public static boolean isValidAIRotation(Vector3fc rotation) {
        return !INVALID_ROTATION.equals(rotation);
    }

    // ---- shared ----

    @Nullable
    private static AIControllerComponent aiOf(@Nullable ControllerComponent controller, String what) {
        if (controller instanceof AIControllerComponent ai) {
            return ai;
        }
        if (controller != null) {
            WarnOnce.warn(
                    "simple-move-player-" + what,
                    "{} on a player's controller does nothing yet: a player's body"
                            + " is steered by its own client (doc 50 §5.11)",
                    what);
        }
        return null;
    }

    @Nullable
    private static PathFollowingComponent followingOf(@Nullable ControllerComponent controller) {
        return controller instanceof AIControllerComponent ai ? ai.getPathFollowingComponent() : null;
    }

    /** The move's own way, while one is followed — not the one a move waiting for its first carries on along. */
    @Nullable
    private static NavPath pathOf(@Nullable ControllerComponent controller) {
        PathFollowingComponent following = followingOf(controller);
        return following == null || following.status() == PathFollowingStatus.IDLE || !following.isFollowingOwnPath()
                ? null
                : following.path();
    }

    /** A script's vector as a place. */
    static Vec3 vec(Vector3dc v) {
        return new Vec3(v.x(), v.y(), v.z());
    }

    /** A request to {@code targetActor} if there is one, else to {@code destination} — as AI MoveTo has it. */
    static MoveRequest requestFor(@Nullable Entity targetActor, Vector3dc destination) {
        return targetActor != null ? MoveRequest.toActor(targetActor) : MoveRequest.toLocation(vec(destination));
    }
}
