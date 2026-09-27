package com.lowdragmc.entitystudio.client.camera;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.SpringArmComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.movement.DrawnFrame;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>The view turns over with the body it is behind</b> (doc 43, R9.6) — the frame the camera's
 * angles are measured in, which {@code CameraMixin} turns the camera by.
 *
 * <p>⭐ <b>Not Unreal's</b>: nothing in the engine, Mover or its examples turns a camera or a control
 * rotation with gravity. We do because a body on a wall with the view still level is a body you
 * cannot play, and the shape is what Minecraft's gravity mods settled on.
 *
 * <h2>What turns, and what does not</h2>
 *
 * <p>The control rotation — the local player's {@code yRot}/{@code xRot} — is measured against the
 * body's up, like the body's own angles (doc 43): the mouse turns about that up and the ±90° clamp is
 * against it, and nothing about the mouse had to change. So when the up turns, the angles stay and
 * the <b>frame</b> turns under them — the view goes over with the body, the way it does in every
 * wall-walking game, rather than staying pinned to whatever it was looking at. The frame is eased
 * ({@link DrawnFrame}) so a flip is a turn and not a cut.
 *
 * <p>But for a twist: two frames that are each the shortest arc from the world's up are not the
 * shortest arc from each other, and the yaw takes the difference
 * ({@code MovementUtils.twistDegrees}), as the body's does — so the view turns over by the shortest
 * arc, and a body walking over the bottom of a planet does not see the world spin round under it.
 * That is a write to the control rotation, and it is ours to make only for the player this client
 * steers: anybody else's look is the server's to report.
 *
 * <h2>The clock</h2>
 *
 * <p>Client ticks, counted here; the body has finished its tick by {@code ClientTickEvent.Post}, so
 * what this reads is the up the coming frames draw the step to. See {@link DrawnFrame} for the rest.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class GravityView {

    private GravityView() {
    }

    private static final DrawnFrame frame = new DrawnFrame();
    /** Whose up {@link #frame} is following — a different camera entity starts over. */
    @Nullable
    private static Entity following;
    private static int clock;

    /** Half a second, a quarter turn — used when the body has no mover to say otherwise. */
    private static final float DEFAULT_BLEND_TICKS = 10f;

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        Entity looking = minecraft.level == null ? null : minecraft.getCameraEntity();
        clock++;
        if (looking != following) {
            // a different body: its frame is where it is, not somewhere the view arrived from
            following = looking;
            frame.reset();
        }
        if (looking == null) {
            return;
        }
        follow(looking, upOf(looking, new Vector3f()), minecraft.player);
    }

    /**
     * The step one tick takes: follows {@code up}, twisting the look of {@code steered} — the player
     * this client steers — when it is the body being looked through.
     */
    static void follow(Entity looking, Vector3f up, @Nullable LocalPlayer steered) {
        if (frame.isPlaced() && up.equals(frame.up())) {
            return;
        }
        float twist = 0f;
        if (looking == steered && frame.isPlaced()) {
            twist = MovementUtils.twistDegrees(frame.up(), up, looking.getYRot());
        }
        if (frame.follow(up, clock, twist, blendTicks(looking)) && twist != 0f) {
            looking.setYRot(looking.getYRot() + twist);
            looking.yRotO += twist;
            // what a lagging arm has eased toward was measured in the old frame too
            CameraComponent camera = ESEntityRuntime.find(looking, CameraComponent.class);
            SpringArmComponent arm = camera == null ? null : camera.arm();
            if (arm != null) {
                arm.twistYaw(twist);
            }
        }
    }

    /**
     * <b>The frame the camera is turned by</b> at this moment, or null when it is the world's — the
     * ordinary case, and a field read.
     */
    @Nullable
    public static Quaternionf frame(float partialTicks, Quaternionf dest) {
        float time = clock - 1 + partialTicks;
        if (!frame.isPlaced() || frame.isWorldFrame(time)) {
            return null;
        }
        return frame.evaluate(time, dest);
    }

    /**
     * Whether the view has finished turning to the up it last followed — nothing left to blend.
     * The up it follows is read once a tick, so this is as of the last client tick.
     */
    public static boolean isSettled() {
        return !frame.isPlaced() || frame.isSettled(clock);
    }

    /** The simulation's up for {@code entity}: its mover's when one has turned it, else the world's. */
    private static Vector3f upOf(Entity entity, Vector3f dest) {
        MovementView mover = IESEntity.of(entity).esBodyFrame();
        return mover == null ? dest.set(0f, 1f, 0f) : mover.upDirection(dest);
    }

    /** How long the body says a flip takes to draw — the camera goes over with it. */
    private static float blendTicks(Entity entity) {
        MovementComponent mover = ESEntityRuntime.drivingMover(entity);
        return mover == null ? DEFAULT_BLEND_TICKS : mover.upBlendTime() * 20f;
    }
}
