package com.lowdragmc.entitystudio.runtime.camera;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * <b>"While you are looking through this prefab, the camera behaves like this."</b>
 *
 * <p>Unreal's {@code UCameraComponent} + {@code USpringArmComponent}, which the third-person
 * template likewise hangs on the character as two ordinary components
 * ({@code TP_ThirdPersonCharacter.h:28,32}) rather than building into the pawn.
 *
 * <h2>⚠️ It holds the camera's own rotation, and that is the point</h2>
 *
 * <p>The entity's {@code yRot} is <b>three things at once</b> today: where the screen looks, the
 * frame {@code forward} is measured in, and what {@code getViewVector} — and therefore every raycast
 * — points along. Anything that wants the camera to look somewhere the body is not steering toward
 * (free look, a lock-on, a cutscene) cannot be said with one number.
 *
 * <p>So this keeps its own {@link #yaw}/{@link #pitch}/{@link #roll}, and {@link #following}
 * decides whether they are copied from the host each frame. <b>Following is the default and the
 * ordinary case</b>: independent storage exists so that "not following" is expressible, not so that
 * the two are usually different.
 *
 * <h2>⚠️ Nothing here crosses the wire</h2>
 *
 * <p>Where your camera points is <b>yours</b>. The server reconstructs movement from the request's
 * own yaw ({@code CharacterIntentBlock.yaw}, which travels), and other clients draw your body from
 * the replicated {@code MoveState} orientation. Neither needs to know where you are looking, which
 * is why none of this is {@code ESStateField.NET} and why the whole layer is a client-side reader
 * of an authored asset.
 *
 * <p>Unreal draws the line in the same place: {@code AController::ControlRotation} is a bare
 * {@code UPROPERTY()} with no {@code Replicated} ({@code Controller.h:92-94}) — it reaches the
 * server inside the input command, exactly as ours does.
 *
 * <h2>Which one is in charge</h2>
 *
 * <p>The component on whatever {@code Minecraft.getCameraEntity()} is wearing. Usually that is the
 * local player; under {@code /spectate}, or on a future cutscene entity, it follows by itself.
 *
 * <p>⚠️ <b>That is a different question from the one the input layer asks.</b>
 * {@code PlayerInputComponent} asks "am I <i>steering</i> this body"
 * ({@code MovementRole.simulates()}); this asks "am I <i>looking through</i> it". They agree for an
 * ordinary player and come apart the moment anything spectates.
 *
 * <h2>Fields that only mean something in third person</h2>
 *
 * <p>{@link #distance} is one: in first person the camera sits at the eyes and there is nothing to
 * pull back from. {@code Camera.setup}'s own {@code detached} flag is the switch, and the driver
 * reads it rather than this component guessing.
 */
public class CameraComponent extends ESComponent {

    public static final String TYPE = "camera";

    /**
     * <b>How far back the camera sits in third person</b>, in blocks. Unreal's
     * {@code USpringArmComponent.TargetArmLength}.
     *
     * <p>Vanilla's is 4, and that is the default here so that adding the component changes nothing
     * until somebody moves the slider.
     *
     * <p>⚠️ <b>The collision pull-in is not ours and does not need to be.</b> {@code Camera.getMaxZoom}
     * already raycasts eight corner points against {@code ClipContext.Block.VISUAL} and shortens to
     * the nearest hit — a spring arm's whole reason for existing, already in the game. This number
     * is the length it starts from.
     */
    @Configurable(name = "es.camera.distance", tips = "es.camera.distance.tip")
    @ConfigNumber(range = {0f, 16f}, wheel = 0.5f)
    public float distance = 4f;

    /**
     * <b>How far the view is rolled</b>, in degrees. Positive tips the horizon clockwise.
     *
     * <p>⚠️ <b>Vanilla has this and never uses it.</b> {@code Camera.setup} builds its
     * {@code ComputeCameraAngles} event with a hard-coded {@code 0} for roll and then applies
     * whatever comes back, so a banking vehicle or a hit reaction costs one number rather than a
     * mixin. It is here in the first round precisely because it is the cheapest proof that the
     * angle path works end to end.
     */
    @Configurable(name = "es.camera.roll", tips = "es.camera.roll.tip")
    @ConfigNumber(range = {-180f, 180f}, wheel = 5f)
    public float roll = 0f;

    /**
     * <b>Sideways offset of the camera</b>, in blocks, positive to the right. Unreal's
     * {@code USpringArmComponent.SocketOffset} on its Y — the over-the-shoulder camera.
     *
     * <p>Applied in <b>camera space</b>, at the far end of the arm, so it slides with the view
     * rather than along a world axis. That is Unreal's choice too, and its own comment says why:
     * offsetting the camera component instead would move it out from under the collision trace that
     * shortens the arm.
     *
     * <p>⚠️ Third person only, like {@link #distance} — {@code Camera.setup} does not move the
     * camera at all when it is attached to the eyes.
     */
    @Configurable(name = "es.camera.side_offset", tips = "es.camera.side_offset.tip")
    @ConfigNumber(range = {-8f, 8f}, wheel = 0.25f)
    public float sideOffset = 0f;

    /** Vertical offset, in blocks, positive upward. {@link #sideOffset}'s other axis. */
    @Configurable(name = "es.camera.height_offset", tips = "es.camera.height_offset.tip")
    @ConfigNumber(range = {-8f, 8f}, wheel = 0.25f)
    public float heightOffset = 0f;

    /**
     * <b>How fast the camera catches up with where the body is looking</b>, per second. Unreal's
     * {@code USpringArmComponent.CameraRotationLagSpeed}.
     *
     * <p>⚠️ <b>Zero means instant, and is the default</b> — same convention as Unreal's
     * ({@code "zero is instant (no lag)"}), so a fresh component behaves exactly like vanilla and
     * lag is something an author turns on rather than off.
     *
     * <p>⭐ <b>One number where Unreal has two.</b> It pairs {@code CameraRotationLagSpeed} with a
     * {@code bEnableCameraRotationLag} bool, and then has to say in the tooltip that zero also
     * disables it. A speed of zero already means "no lag"; the bool is a second way to say the same
     * thing and a second thing to get wrong. Same reasoning as {@code MoveSettings.bodyLookLeash}
     * collapsing Unreal's two orientation bools into one angle.
     *
     * <p>The catch-up is exponential, so how far it gets in a given time is
     * {@code 1 − e^(−speed·seconds)} and <b>does not depend on the frame rate</b>: 1.0 covers about
     * 63% of the gap in one second whether the client is drawing at 30 fps or 240.
     */
    @Configurable(name = "es.camera.rotation_lag", tips = "es.camera.rotation_lag.tip")
    @ConfigNumber(range = {0f, 100f}, wheel = 0.5f)
    public float rotationLagSpeed = 0f;

    @Override
    public String type() {
        return TYPE;
    }

    // ---- the camera's own rotation ----

    private float yaw;
    private float pitch;
    private boolean following = true;

    /**
     * Whether {@link #yaw}/{@link #pitch} hold anything yet.
     *
     * <p>⚠️ Without it a lagging camera would spend its first seconds swinging round from zero,
     * because "catch up with the body" and "have never been anywhere" are the same state in the
     * fields alone. The first frame jumps; every frame after it eases.
     */
    private boolean placed;

    /**
     * Whether the camera copies the host's angles each frame.
     *
     * <p>True is the ordinary case and the default. False is free look, a lock-on, a cutscene — and
     * ⚠️ while it is false the crosshair stops agreeing with what a click would hit, because
     * {@code GameRenderer.pick} raycasts along {@code entity.getViewVector()} and not along the
     * camera. Whatever switches this off owes the player an answer about interaction.
     */
    public boolean isFollowing() {
        return following;
    }

    public void setFollowing(boolean following) {
        this.following = following;
    }

    /** Where the camera looks. Meaningful in both camera modes. */
    public float yaw() {
        return yaw;
    }

    public float pitch() {
        return pitch;
    }

    /**
     * Points the camera. Called by the client driver every frame — from the host's angles while
     * {@linkplain #isFollowing following}, and from whatever took it over otherwise.
     */
    public void setRotation(float yaw, float pitch) {
        this.yaw = yaw;
        this.pitch = pitch;
        this.placed = true;
    }

    /** Whether it has ever been pointed — see {@link #placed}. */
    public boolean isPlaced() {
        return placed;
    }

    /**
     * <b>Eases toward where the body is looking</b>, or jumps there if there is no lag to apply.
     *
     * <p>{@code FMath::QInterpTo} transcribed ({@code UnrealMath.cpp:2752}): a speed at or below
     * zero returns the target, otherwise interpolate by {@code clamp(speed · dt, 0, 1)}. Doing it
     * here rather than in the driver keeps the one piece of arithmetic that can be wrong in the
     * layer a test can reach without a window.
     *
     * <p>⚠️ <b>The yaw is interpolated the short way round.</b> Straight lerp from 179° to −179°
     * travels 358° — the camera would whip most of a full turn to cover two degrees, and only when
     * the player happens to be facing that way.
     *
     * @param deltaSeconds real seconds since the previous frame
     */
    public void followTowards(float targetYaw, float targetPitch, float deltaSeconds) {
        if (rotationLagSpeed <= 0f || !placed) {
            setRotation(targetYaw, targetPitch);
            return;
        }
        float alpha = Math.min(1f, Math.max(0f, rotationLagSpeed * deltaSeconds));
        setRotation(net.minecraft.util.Mth.rotLerp(alpha, yaw, targetYaw),
                net.minecraft.util.Mth.lerp(alpha, pitch, targetPitch));
    }

    @Override
    public String toString() {
        return "CameraComponent{distance=" + distance + ", side=" + sideOffset
                + ", height=" + heightOffset + ", roll=" + roll
                + ", lag=" + rotationLagSpeed + ", following=" + following + "}";
    }
}
