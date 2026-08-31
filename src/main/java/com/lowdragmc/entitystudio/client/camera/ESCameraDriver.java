package com.lowdragmc.entitystudio.client.camera;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.CalculateDetachedCameraDistanceEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The camera, as a prefab says it should be.</b>
 *
 * <p>{@code ESClientInput}'s counterpart for the other end of the loop: that one turns a device into
 * a request, this one turns an authored {@link CameraComponent} into what the frame is drawn from.
 * Both exist because {@code runtime} may not name {@code net.minecraft.client}, so a component that
 * describes camera behaviour cannot be the thing that performs it.
 *
 * <h2>⚠️ Two vanilla hooks, and no mixin</h2>
 *
 * <p>Both of these are events NeoForge already provides, and between them they cover most of what a
 * spring arm is:
 *
 * <table>
 *   <tr><th>hook</th><th>what it decides</th></tr>
 *   <tr><td>{@code ViewportEvent.ComputeCameraAngles}</td>
 *       <td>yaw, pitch and <b>roll</b>. {@code Camera.setup:54} builds it from
 *           {@code entity.getViewYRot/XRot} and a hard-coded {@code 0} roll, then applies whatever
 *           comes back — so roll is a capability the game has and never uses.</td></tr>
 *   <tr><td>{@code CalculateDetachedCameraDistanceEvent}</td>
 *       <td>how far back third person sits ({@code ClientHooks:374}). ⚠️ The <b>collision pull-in
 *           is vanilla's</b> and runs after this: {@code Camera.getMaxZoom} raycasts eight corner
 *           points and shortens to the nearest hit.</td></tr>
 * </table>
 *
 * <h2>Which entity's component</h2>
 *
 * <p>Whatever {@link Minecraft#getCameraEntity()} is, which is the local player almost always and
 * is not while spectating. ⚠️ That is deliberately <b>not</b> the question the input layer asks —
 * {@code PlayerInputComponent.steeredHere} asks whether this machine <i>steers</i> the body, and
 * these two come apart the moment anything spectates. Reading the camera entity is the honest
 * answer to "whose eyes am I behind".
 *
 * <h2>⚠️ Nothing here is authoritative</h2>
 *
 * <p>The angles this hands back are for <b>drawing</b>. They do not feed the movement request — that
 * carries the entity's own {@code yRot} ({@code PlayerInputComponent.produceInput}) — and they are
 * not replicated, because where a player is looking is not something the server or anyone else has
 * to agree about. Unreal's {@code ControlRotation} is likewise unreplicated
 * ({@code Controller.h:92-94}) and reaches the server inside the input command.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class ESCameraDriver {

    private ESCameraDriver() {
    }

    /**
     * <b>Where the camera looks.</b>
     *
     * <p>The event arrives holding the entity's own angles, which is exactly what a
     * {@linkplain CameraComponent#isFollowing following} camera wants — so the follow case is
     * "record them and hand them straight back", and the only thing that actually changes is the
     * roll vanilla left at zero.
     *
     * <p>⚠️ <b>The recording happens either way</b>, and that is what makes taking the camera over
     * continuous rather than a jump: whatever switches {@code following} off inherits the angles the
     * player was already looking along instead of snapping to whatever the field last held.
     */
    @SubscribeEvent
    public static void onComputeCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        CameraComponent camera = active();
        if (camera == null) {
            return;
        }
        if (camera.isFollowing()) {
            camera.setRotation(event.getYaw(), event.getPitch());
        }
        event.setYaw(camera.yaw());
        event.setPitch(camera.pitch());
        event.setRoll(camera.roll);
    }

    /**
     * <b>How far back third person sits.</b>
     *
     * <p>⚠️ Only reached when the camera is detached, so a first-person player never pays for this
     * and {@link CameraComponent#distance} silently means nothing there — which is vanilla's own
     * distinction ({@code Camera.setup}'s {@code detached} flag) rather than one this has to make.
     */
    @SubscribeEvent
    public static void onCameraDistance(CalculateDetachedCameraDistanceEvent event) {
        CameraComponent camera = active();
        if (camera != null) {
            event.setDistance(camera.distance);
        }
    }

    /**
     * The camera component of whatever this client is looking through, or null.
     *
     * <p>⚠️ <b>The first one found</b>, over every prefab on that entity. An entity wearing two
     * prefabs that both describe a camera is an authoring mistake with no sensible resolution — a
     * camera cannot be in two places — and picking one quietly is better than blending two.
     */
    @Nullable
    private static CameraComponent active() {
        Entity looking = Minecraft.getInstance().getCameraEntity();
        return looking == null ? null : ESEntityRuntime.find(looking, CameraComponent.class);
    }
}
