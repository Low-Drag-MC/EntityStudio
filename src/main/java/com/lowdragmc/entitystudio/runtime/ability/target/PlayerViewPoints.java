package com.lowdragmc.entitystudio.runtime.ability.target;

import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Where a body is looked at the world from, and which way — Unreal's {@code APlayerController::GetPlayerViewPoint}:
 * the crosshair is the middle of that view, so an aim that starts at the body is first found along it
 * ({@code TraceTargetActor.aimWithPlayerController}).
 *
 * <p>The eyes along the look, unless a camera of the body's own is looked through in third person: then that camera,
 * which a shoulder offset puts off the look line. On the player's own client it is the camera as last drawn
 * ({@link #setLocalCamera}, published by the camera driver each frame); on the server it is the eyes moved by where
 * that client last said its camera was ({@link ControllerComponent#clientCamera}) — Unreal's server reads the camera
 * its client sends ({@code APlayerController::ServerUpdateCamera}). First person, and a body with no camera of ours,
 * are the eyes.
 *
 * <p>A camera is kept as where it is from the eyes, and which way it looks, in the look's own frame
 * ({@link #look}): turning the view turns a shoulder camera with it, so a client sends it only when the rig itself
 * moves, and the server applies it to its own copy of the look.
 */
public final class PlayerViewPoints {

    /** A view point: where from, and the unit direction. */
    public record ViewPoint(Vec3 origin, Vec3 direction) {}

    private PlayerViewPoints() {}

    /**
     * This client's camera in its player's look frame, or null while it looks through its eyes. A client has one
     * player and one camera, as the camera driver's own view point is one: not a table of anything.
     */
    @Nullable
    private static LocalCamera localCamera;

    /** A camera from the eyes, in the look's frame: {@code offset} where it is, {@code direction} which way (unit). */
    public record LocalCamera(Vector3fc offset, Vector3fc direction) {}

    /**
     * The local player's camera, as the frame being drawn places it — or null for none of ours, or first person.
     * Called by the client's camera driver; the position and direction are the world's.
     */
    public static void setLocalCamera(
            @Nullable Player player, @Nullable Vec3 position, @Nullable Vec3 direction, float partialTicks) {
        if (player == null || position == null || direction == null) {
            localCamera = null;
            return;
        }
        localCamera = toLocal(
                player.getEyePosition(partialTicks),
                player.getViewYRot(partialTicks),
                player.getViewXRot(partialTicks),
                position,
                direction);
    }

    /** The local player's camera, in its look's frame, or null — what its client sends the server. */
    @Nullable
    public static LocalCamera localCamera() {
        return localCamera;
    }

    /**
     * {@code viewer}'s view point: for this client's own player at the frame being drawn, otherwise at the tick. A body
     * nobody looks through answers its eyes and look, moved by a camera its controller was told of.
     */
    public static ViewPoint of(Entity viewer) {
        if (viewer.level().isClientSide()) {
            LocalCamera camera = localCamera;
            if (viewer instanceof Player player && player.isLocalPlayer()) {
                float partialTicks = FrameTime.partialTicks();
                Vec3 eyes = player.getEyePosition(partialTicks);
                return camera == null
                        ? new ViewPoint(eyes, player.getViewVector(partialTicks))
                        : at(eyes, player.getViewYRot(partialTicks), player.getViewXRot(partialTicks), camera);
            }
            return new ViewPoint(viewer.getEyePosition(), viewer.getLookAngle());
        }
        ControllerComponent controller = ESEntityRuntime.drivingController(viewer);
        LocalCamera camera = controller == null ? null : controller.clientCamera();
        return camera == null
                ? new ViewPoint(viewer.getEyePosition(), viewer.getLookAngle())
                : at(viewer.getEyePosition(), viewer.getYRot(), viewer.getXRot(), camera);
    }

    /** The view from {@code eyes} looking {@code yaw} / {@code pitch} (Minecraft's degrees), through {@code camera}. */
    public static ViewPoint at(Vec3 eyes, float yaw, float pitch, @Nullable LocalCamera camera) {
        Quaternionf look = look(yaw, pitch);
        if (camera == null) {
            Vector3f forward = look.transform(new Vector3f(0f, 0f, 1f));
            return new ViewPoint(eyes, new Vec3(forward.x, forward.y, forward.z));
        }
        Vector3f offset = look.transform(new Vector3f(camera.offset()));
        Vector3f direction = look.transform(new Vector3f(camera.direction()));
        return new ViewPoint(eyes.add(offset.x, offset.y, offset.z), new Vec3(direction.x, direction.y, direction.z));
    }

    /**
     * A camera at {@code position} looking along {@code direction}, as seen from {@code eyes} looking {@code yaw} /
     * {@code pitch}: the inverse of {@link #at}. Null for a direction with no length.
     */
    @Nullable
    public static LocalCamera toLocal(Vec3 eyes, float yaw, float pitch, Vec3 position, Vec3 direction) {
        if (direction.lengthSqr() < 1e-12) {
            return null;
        }
        Quaternionf back = look(yaw, pitch).conjugate();
        Vec3 from = position.subtract(eyes);
        Vector3f offset = back.transform(new Vector3f((float) from.x, (float) from.y, (float) from.z));
        Vec3 unit = direction.normalize();
        Vector3f facing = back.transform(new Vector3f((float) unit.x, (float) unit.y, (float) unit.z));
        return new LocalCamera(offset, facing);
    }

    /**
     * The look's frame: its +Z the look itself, as {@code Entity.calculateViewVector} makes it from the same degrees.
     * Yaw first, then pitch, so its +X stays level.
     */
    static Quaternionf look(float yaw, float pitch) {
        return new Quaternionf().rotationYXZ((float) Math.toRadians(-yaw), (float) Math.toRadians(pitch), 0f);
    }
}
