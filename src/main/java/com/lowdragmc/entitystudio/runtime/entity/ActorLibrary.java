package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.movement.BodyFacing;
import com.lowdragmc.entitystudio.runtime.movement.MoveInputVectors;
import com.lowdragmc.entitystudio.runtime.prefab.ESTransform;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * How far one actor is from another, and whether it is in front — Unreal's {@code AActor} distance and dot product
 * functions, on any entity: a Minecraft entity is our actor.
 *
 * <p>Worked out in doubles from where the two stand, as Unreal's are in its double vectors. A graph's own vectors are
 * floats, and ten million blocks out a float position is a whole block coarse: two positions taken into a graph and
 * subtracted there put a body three blocks off at 5° some twenty degrees out either way.
 *
 * <p>Unreal's Z is Minecraft's Y: "horizontal" leaves Y out and "vertical" is Y alone — the world's, whichever way a
 * body's gravity points, as Unreal's are its world Z. Where an actor is is where it stands ({@link Entity#position()}),
 * as Targeting reads an actor's location; which way it faces is the actor's rotation ({@link BodyFacing#actorYaw}), as
 * Unreal's {@code GetActorForwardVector} is: a mob's body, not where it glances; a player's view, levelled, while their
 * body turns with it.
 *
 * <p>And the actor's rotation itself: read, set, and whether a player's body turns with their view; and which way it is
 * asked to move, a pawn's input vectors.
 */
@ScriptClass(category = "es_transformation")
public final class ActorLibrary {

    /**
     * Unreal's {@code UE_SMALL_NUMBER}, 1e-8, which there is centimetres squared: a squared length under it is no
     * direction at all. In blocks squared — a block is a hundred centimetres — that is 1e-12.
     */
    private static final double SMALL_NUMBER = 1.0E-12;

    private ActorLibrary() {}

    /**
     * The distance from one actor to another.
     *
     * @param actor      from whom; unwired, this script's own body
     * @param otherActor to whom
     * @return blocks; 0 with nobody on either end
     * @implNote Unreal's {@code GetDistanceTo}.
     */
    @ScriptCallable(
            pure = true,
            keywords = {"how far", "range"})
    public static float getDistanceTo(
            @ScriptPin(defaultToSelf = true) @Nullable Entity actor, @Nullable Entity otherActor) {
        return actor == null
                ? nobody("Get Distance To")
                : otherActor == null ? 0f : (float) Math.sqrt(squared(actor, otherActor));
    }

    /**
     * The distance from one actor to another, squared: what to compare with a range squared, without the square root.
     *
     * @param actor      from whom; unwired, this script's own body
     * @param otherActor to whom
     * @return blocks squared; 0 with nobody on either end
     * @implNote Unreal's {@code GetSquaredDistanceTo}.
     */
    @ScriptCallable(
            pure = true,
            keywords = {"how far", "range"})
    public static float getSquaredDistanceTo(
            @ScriptPin(defaultToSelf = true) @Nullable Entity actor, @Nullable Entity otherActor) {
        return actor == null
                ? nobody("Get Squared Distance To")
                : otherActor == null ? 0f : (float) squared(actor, otherActor);
    }

    /**
     * The distance from one actor to another along the ground, how far apart they stand up and down left out.
     *
     * @param actor      from whom; unwired, this script's own body
     * @param otherActor to whom
     * @return blocks; 0 with nobody on either end
     * @implNote Unreal's {@code GetHorizontalDistanceTo}.
     */
    @ScriptCallable(
            pure = true,
            keywords = {"how far", "range", "flat"})
    public static float getHorizontalDistanceTo(
            @ScriptPin(defaultToSelf = true) @Nullable Entity actor, @Nullable Entity otherActor) {
        return actor == null
                ? nobody("Get Horizontal Distance To")
                : otherActor == null ? 0f : (float) Math.sqrt(squaredHorizontal(actor, otherActor));
    }

    /**
     * The distance from one actor to another along the ground, squared.
     *
     * @param actor      from whom; unwired, this script's own body
     * @param otherActor to whom
     * @return blocks squared; 0 with nobody on either end
     * @implNote Unreal's {@code GetSquaredHorizontalDistanceTo}.
     */
    @ScriptCallable(
            pure = true,
            keywords = {"how far", "range", "flat"})
    public static float getSquaredHorizontalDistanceTo(
            @ScriptPin(defaultToSelf = true) @Nullable Entity actor, @Nullable Entity otherActor) {
        return actor == null
                ? nobody("Get Squared Horizontal Distance To")
                : otherActor == null ? 0f : (float) squaredHorizontal(actor, otherActor);
    }

    /**
     * How far apart two actors stand up and down, whichever is higher.
     *
     * @param actor      from whom; unwired, this script's own body
     * @param otherActor to whom
     * @return blocks; 0 with nobody on either end
     * @implNote Unreal's {@code GetVerticalDistanceTo}.
     */
    @ScriptCallable(
            pure = true,
            keywords = {"how far", "height"})
    public static float getVerticalDistanceTo(
            @ScriptPin(defaultToSelf = true) @Nullable Entity actor, @Nullable Entity otherActor) {
        return actor == null
                ? nobody("Get Vertical Distance To")
                : otherActor == null ? 0f : (float) Math.abs(otherActor.getY() - actor.getY());
    }

    /**
     * Which way the other actor is from where one faces: the way it faces dotted with the way to the other. 1 straight
     * ahead, 0 square to one side, -1 straight behind; the cosine of the angle between the two, so "within 30° of
     * straight ahead" is "at least cos 30°".
     *
     * @param actor      whose facing; unwired, this script's own body
     * @param otherActor the one it is facing or not
     * @return -1 to 1; 0 for two actors in one place; -2 with no other actor; 0 with no actor
     * @implNote Unreal's {@code GetDotProductTo}: -2 is its failure, and 0 with no actor its call on None.
     */
    @ScriptCallable(
            pure = true,
            keywords = {"facing", "in front", "behind", "angle", "cone"})
    public static float getDotProductTo(
            @ScriptPin(defaultToSelf = true) @Nullable Entity actor, @Nullable Entity otherActor) {
        return dotTo(actor, otherActor, false);
    }

    /**
     * Which way the other actor is from where one faces, along the ground: the way to the other levelled first, so a
     * target on a ledge above is still straight ahead. 1 straight ahead, 0 square to one side, -1 straight behind.
     *
     * <p>The way the actor faces is not levelled, only the way to the other: a body tipped nose down answers less than 1
     * for what is straight ahead of it.
     *
     * @param actor      whose facing; unwired, this script's own body
     * @param otherActor the one it is facing or not
     * @return -1 to 1; 0 for two actors standing one above the other; -2 with no other actor; 0 with no actor
     * @implNote Unreal's {@code GetHorizontalDotProductTo}, which does not level the facing either: -2 is its failure,
     *           and 0 with no actor its call on None.
     */
    @ScriptCallable(
            pure = true,
            keywords = {"facing", "in front", "behind", "angle", "cone", "flat"})
    public static float getHorizontalDotProductTo(
            @ScriptPin(defaultToSelf = true) @Nullable Entity actor, @Nullable Entity otherActor) {
        return dotTo(actor, otherActor, true);
    }

    /**
     * Which way the actor faces, as an object's rotation: x pitch, y yaw, z roll in degrees, 0 facing north and a
     * positive yaw turning toward west. A player's is where they look, levelled, while their body turns with their
     * view, and their body's own facing while it does not; anything else's is its body's, pitch and roll included where
     * it has them.
     *
     * @param actor whose; unwired, this script's own body
     * @return degrees; none with no actor
     * @implNote Unreal's {@code GetActorRotation}.
     */
    @ScriptCallable(
            pure = true,
            keywords = {"facing", "body yaw", "turn"})
    public static Vector3f getActorRotation(@ScriptPin(defaultToSelf = true) @Nullable Entity actor) {
        if (actor == null) {
            nobody("Get Actor Rotation");
            return new Vector3f();
        }
        Quaternionf body = IESEntity.of(actor).esActorOrientation(new Quaternionf());
        return ESTransform.degrees(Orientation.asRotation(body, body));
    }

    /**
     * Turns the actor to face a rotation, given as Get Actor Rotation gives it. Only where its front points along the
     * ground is taken: a body keeps its own pitch and roll.
     *
     * <p>A player's body turns only while it does not turn with their view (Set Use Controller Rotation Yaw); where they
     * look, the camera and the head stay. Anything else turns as a whole, where it looks with it; a body with a
     * movement component turns on that component's next tick.
     *
     * <p>Turned where the body is moved from: a player's own client, as an ability they predict runs there, else the
     * server. On the server's half of a player's ability the body stays where their client has it, but the rest of that
     * half (a target, an area in front) faces the turn until the end of the tick, by when the client's own has come.
     * Elsewhere it turns nothing.
     *
     * @param actor       whom; unwired, this script's own body
     * @param newRotation x pitch, y yaw, z roll in degrees
     * @return whether it turned
     * @implNote Unreal's {@code SetActorRotation}, the yaw of it. A server's turn of a player's body does not reach
     *     their client there either; the server's copy faces it until the client's next move.
     */
    @ScriptCallable(keywords = {"facing", "body yaw", "turn"})
    public static boolean setActorRotation(
            @ScriptPin(defaultToSelf = true) @Nullable Entity actor, @Nullable Vector3f newRotation) {
        if (actor == null) {
            nobody("Set Actor Rotation");
            return false;
        }
        return BodyFacing.setActorYaw(actor, Orientation.bodyYawOf(newRotation == null ? new Vector3f() : newRotation));
    }

    /**
     * Which way, and how hard, the actor is being asked to move right now: world space, never longer than 1. On the
     * client whose keys steer it, the movement keys as they are this frame, before the body's next tick takes them —
     * what a move started by a key pressed in the same frame goes by, a dodge toward the direction held with it.
     * Nothing while its walk is locked. Anywhere else, Get Last Movement Input Vector: on the server, a round trip
     * behind the keys, or none for a player Minecraft moves. A move predicted on both ends that needs the direction
     * reads it on the client and sends it to the server as target data, rather than reading it again there.
     *
     * @param actor whose; unwired, this script's own body
     * @return none with no actor
     * @implNote Unreal's {@code GetPendingMovementInputVector}. Its pending vector ({@code ControlInputVector}) is
     *     filled only where input handlers run, the owning client; a server's copy of a remote player has none, and a
     *     predicted ability that needs the direction there gets it as replicated target data.
     */
    @ScriptCallable(
            pure = true,
            keywords = {"pending input", "input this frame", "movement keys", "direction held"})
    public static Vector3f getPendingMovementInputVector(@ScriptPin(defaultToSelf = true) @Nullable Entity actor) {
        if (actor == null) {
            nobody("Get Pending Movement Input Vector");
            return new Vector3f();
        }
        return MoveInputVectors.pending(actor, new Vector3f());
    }

    /**
     * Which way, and how hard, the actor was asked to move on its last tick: world space, never longer than 1. Only
     * the copy that moves the body has one — a player's own client, the server for anything else, and the server for
     * a player its movement component moves, a round trip after the player's keys; elsewhere none.
     *
     * @param actor whose; unwired, this script's own body
     * @return none with no actor
     * @implNote Unreal's {@code GetLastMovementInputVector}.
     */
    @ScriptCallable(
            pure = true,
            keywords = {"last input", "requested move", "movement keys"})
    public static Vector3f getLastMovementInputVector(@ScriptPin(defaultToSelf = true) @Nullable Entity actor) {
        if (actor == null) {
            nobody("Get Last Movement Input Vector");
            return new Vector3f();
        }
        return MoveInputVectors.last(actor, new Vector3f());
    }

    /**
     * Whether the player's body turns with their view: on unless switched off. Nothing but a player has a view to
     * turn with.
     *
     * @param actor whose; unwired, this script's own body
     * @return false with no actor, or for anything but a player
     * @implNote Unreal's {@code bUseControllerRotationYaw}, on for a character by default.
     */
    @ScriptCallable(
            pure = true,
            keywords = {"follow view", "face camera", "body yaw"})
    public static boolean getUseControllerRotationYaw(@ScriptPin(defaultToSelf = true) @Nullable Entity actor) {
        return actor != null && BodyFacing.followsView(actor);
    }

    /**
     * Switches whether the player's body turns with their view. Off, it stays facing where it is drawn, turned only by
     * Set Actor Rotation and its root motion, while they look around; on, it faces where they look again at once,
     * drawn coming round to it over a moment. On by default; nothing on anything but a player, or on a body a movement
     * component moves, which turns as that component's settings say.
     *
     * @param actor                     whose; unwired, this script's own body
     * @param useControllerRotationYaw  on to turn the body with the view
     * @implNote Unreal's {@code bUseControllerRotationYaw}, which snaps back when turned on: the moment of coming round
     *     is ours.
     */
    @ScriptCallable(keywords = {"follow view", "face camera", "body yaw"})
    public static void setUseControllerRotationYaw(
            @ScriptPin(defaultToSelf = true) @Nullable Entity actor, boolean useControllerRotationYaw) {
        if (actor == null) {
            nobody("Set Use Controller Rotation Yaw");
            return;
        }
        BodyFacing.setFollowsView(actor, useControllerRotationYaw);
    }

    /**
     * The two dot products, as Unreal's {@code GetDotProductTo} and {@code GetHorizontalDotProductTo} compute them: the
     * way the actor faces (never levelled) dotted with the way to the other, levelled first when {@code horizontal}; a
     * way too short to be a direction gives 0.
     */
    private static float dotTo(@Nullable Entity actor, @Nullable Entity otherActor, boolean horizontal) {
        if (actor == null) {
            // Unreal's call on None: "Accessed None", the return value left at 0. -2 is for a missing OtherActor
            return nobody(horizontal ? "Get Horizontal Dot Product To" : "Get Dot Product To");
        }
        if (otherActor == null) {
            return -2f;
        }
        Vector3f forward = forwardOf(actor);
        double dx = otherActor.getX() - actor.getX();
        double dy = horizontal ? 0.0 : otherActor.getY() - actor.getY();
        double dz = otherActor.getZ() - actor.getZ();
        double squared = dx * dx + dy * dy + dz * dz;
        if (squared < SMALL_NUMBER) {
            return 0f;
        }
        return (float) ((forward.x * dx + forward.y * dy + forward.z * dz) / Math.sqrt(squared));
    }

    /**
     * An actor function called on nobody: warned once (Unreal's "Accessed None") and answered 0, its return value
     * untouched. Unwired, the actor is the script's own body; in a graph that runs for no body (an effect's
     * calculation, an editor preview) this used to pass silently, every answer reading as the actor standing at the
     * other.
     */
    private static float nobody(String function) {
        WarnOnce.warn(
                "actor-none:" + function,
                "{} ran with no actor — its "
                        + "Actor pin is unwired in a graph that runs for no body, or wired to nothing — and answered 0",
                function);
        return 0f;
    }

    private static double squared(Entity actor, Entity otherActor) {
        return actor.position().distanceToSqr(otherActor.position());
    }

    private static double squaredHorizontal(Entity actor, Entity otherActor) {
        double dx = otherActor.getX() - actor.getX();
        double dz = otherActor.getZ() - actor.getZ();
        return dx * dx + dz * dz;
    }

    /**
     * Unreal's {@code GetActorForwardVector}: straight ahead of the actor as play has it turned now
     * ({@link IESEntity#esActorOrientation}), +Z at rest. For a player with no mover of ours that is where they look,
     * levelled, while their body follows the view, as Unreal's player pawn faces its controller — not the angle vanilla
     * draws the body at, which trails the look by up to 50°.
     */
    private static Vector3f forwardOf(Entity actor) {
        return IESEntity.of(actor).esActorOrientation(new Quaternionf()).transform(new Vector3f(0f, 0f, 1f));
    }
}
