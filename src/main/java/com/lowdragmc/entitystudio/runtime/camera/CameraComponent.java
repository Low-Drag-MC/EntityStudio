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

    @Override
    public String type() {
        return TYPE;
    }

    // ---- the camera's own rotation ----

    private float yaw;
    private float pitch;
    private boolean following = true;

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
    }

    @Override
    public String toString() {
        return "CameraComponent{distance=" + distance + ", roll=" + roll
                + ", following=" + following + "}";
    }
}
