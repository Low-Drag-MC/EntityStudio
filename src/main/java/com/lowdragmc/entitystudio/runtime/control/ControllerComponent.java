package com.lowdragmc.entitystudio.runtime.control;

import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.core.rpc.ESRpcSchema;
import com.lowdragmc.entitystudio.core.rpc.RpcArgTypes;
import com.lowdragmc.entitystudio.core.rpc.RpcArgs;
import com.lowdragmc.entitystudio.core.rpc.RpcInvocation;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.runtime.ability.target.PlayerViewPoints;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.input.ScriptInputHost;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2fc;
import org.joml.Vector3f;

/**
 * Who steers this body: the control rotation and the two input locks. Unreal's {@code AController}, plus the
 * rotation half of {@code APlayerController}.
 *
 * <p>Its own component because both are the controller's in Unreal. Before it existed the locks sat on
 * {@code MovementComponent} (a {@code UMoverComponent}, which has no such API) and the control rotation on
 * {@link PlayerInputComponent} (a {@code UEnhancedInputComponent}, which only binds actions). The division on a
 * body is now the engine's:
 *
 * <ul>
 *   <li>this, {@code AController}: the control rotation and the two ignore counters;
 *   <li>{@link PlayerInputComponent}, {@code UEnhancedInputComponent}: what an action means;
 *   <li>{@code InputContextComponent}, a pushed mapping context: which keys are live;
 *   <li>{@code MovementComponent}, {@code UMoverComponent}: simulating what was asked for.
 * </ul>
 *
 * <p>A component, where Unreal has an actor that possesses a pawn and can be handed another (possessing resets the
 * locks and turns the control rotation to the pawn). Here it travels with the body, so changing bodies changes
 * controllers, and a lock on a driver does not reach what they ride: locking a driver does not stop their vehicle,
 * whose own controller holds its locks. Accepted on purpose — a prefab tree has one root, and nothing in this project
 * is two objects pointing at each other. What does cross is the look: a ridden body's control rotation is its
 * driver's ({@link #lookOf}). Which body a person steers is answered by the mount flags ({@code ESMountFlags.CONTROL},
 * {@code ESEntityRuntime.drivingController}).
 *
 * <p>Neither saved nor replicated, as in Unreal: a replicated counter would put a lock on the wire, let a rollback
 * undo one, and give a client taking its own lock a second writer. The server reaches a player's copy by RPC
 * ({@link #clientIgnoreMoveInput}).
 */
@ScriptClass(category = "es_controller")
public class ControllerComponent extends ESComponent {

    public static final String TYPE = "controller";

    @Override
    public String type() {
        return TYPE;
    }

    // ---- control rotation ----

    /**
     * Where the steering is aimed, degrees, Minecraft's convention — Unreal's {@code GetControlRotation}.
     *
     * <p>Read off the entity, not kept here: a player's rotation is the camera. Vanilla writes the mouse into it every
     * frame, which keeps smoothing, spyglass sensitivity and inverted-Y working; a second copy here would be the same
     * number twice with nothing saying which one the renderer believes.
     *
     * <p>On a body a player steers by riding it, that player's ({@link #lookOf}).
     */
    public float controlYaw() {
        Entity host = hostEntity();
        return host == null ? 0f : lookOf(host).getYRot();
    }

    /** The pitch half of {@link #controlYaw}. */
    public float controlPitch() {
        Entity host = hostEntity();
        return host == null ? 0f : lookOf(host).getXRot();
    }

    /**
     * Whose look is {@code body}'s control rotation: the player steering it ({@code ESEntityRuntime.controllingPlayer},
     * the player themself or the one riding it as its controlling passenger), else the body's own. Unreal keeps the
     * control rotation on the player controller, so a possessed pawn is aimed where its player looks.
     */
    public static Entity lookOf(Entity body) {
        Player player = ESEntityRuntime.controllingPlayer(body);
        return player != null ? player : body;
    }

    /**
     * Where the body is aimed — its view — as a rotation, in the degrees an object's rotation is in: yaw 0 looks north
     * and 90 west, pitch is positive looking up, and a view has no roll. So it can be given to Set World Rotation as
     * it is; the single numbers Get Control Yaw and Get Control Pitch give are an entity's angles instead.
     *
     * <p>Not the way the body faces, which is its mover's: the two differ the whole time somebody strafes or backs
     * away, and that difference is what an aim offset is made of.
     *
     * @return x pitch, y yaw, z roll (0)
     * @implNote Unreal's {@code GetControlRotation}.
     */
    @ScriptCallable(pure = true)
    public Vector3f getControlRotation() {
        return new Vector3f(-controlPitch(), Orientation.rotationYawOf(controlYaw()), 0f);
    }

    /**
     * Points the view outright. For what decides where the body looks rather than nudging it: a cutscene framing a
     * shot, a lock-on snapping to a target, a spawn facing down a corridor.
     *
     * <p>The look lock does not stop it: the lock is about input, and a cutscene takes it in order to aim the camera
     * itself. It takes effect where it runs — it turns the body's own angles, which for a player are their camera — so
     * on the server it aims a mob, and on a player's machine their view.
     *
     * @param newRotation in the degrees an object's rotation is in ({@link #getControlRotation}): x pitch, held within
     *                    ±90; y yaw; z roll, which a view does not have and is not used
     * @implNote Unreal's {@code SetControlRotation}, which the look lock does not stop either.
     */
    @ScriptCallable(name = "setControlRotation")
    public void setControlRotation(Vector3f newRotation) {
        setControlRotation(Orientation.bodyYawOf(newRotation.y), -newRotation.x);
    }

    /**
     * Points the steering outright. Absolute, so it does not compose; {@link #addYawInput} is the one that does.
     *
     * <p>Not gated by the look lock, as Unreal's is not: the lock is about input, and a cutscene that took the camera
     * in order to aim it must still aim it. Nor limited by the camera's pitch limit, which is the input's, applied in
     * {@link #updateRotation}.
     *
     * <p>Not through {@code Entity.turn}, which takes mouse units (scaled by 0.15) and would move the camera a
     * fraction of the way. So the pitch clamp and the previous-frame angles are set here; without the latter a cut is
     * drawn as a one-frame pan.
     */
    public void setControlRotation(float yaw, float pitch) {
        Entity host = hostEntity();
        if (host == null) {
            return;
        }
        host.setYRot(yaw);
        host.setXRot(Mth.clamp(pitch, -90f, 90f));
        host.yRotO = host.getYRot();
        host.xRotO = host.getXRot();
    }

    /**
     * Asks the view to turn, in vanilla's mouse units — Unreal's {@code AddYawInput}. Accumulated so handlers
     * compose, and spent by {@link #updateRotation}: at the end of every frame on the client steering the body, by its
     * {@link PlayerInputComponent}; a body steered from nowhere here spends nothing until something calls it.
     *
     * <p>The look lock is checked here, as Unreal's {@code RotationInput.Yaw += !IsLookInputIgnored() ? Val : 0}
     * does. It used to be checked only in {@code MouseHandlerMixin}, which a script reading the mouse itself never
     * passes through, so a held camera turned anyway for exactly those prefabs.
     */
    public void addYawInput(float value) {
        if (!isLookInputIgnored()) {
            rotationInputYaw += value;
        }
    }

    /** The pitch half of {@link #addYawInput} — Unreal's {@code AddPitchInput}. */
    public void addPitchInput(float value) {
        if (!isLookInputIgnored()) {
            rotationInputPitch += value;
        }
    }

    /**
     * Spends the turns asked for since the last call — Unreal's {@code APlayerController::UpdateRotation}. Through
     * {@code Entity.turn}, not {@code setYRot}: it also advances the previous-frame angles the renderer interpolates
     * from (without them the camera jitters at every frame rate but the tick rate) and clamps the pitch.
     *
     * <p>Called by {@link PlayerInputComponent} after the frame's handlers rather than from a frame hook here, so the
     * order does not depend on where the two components sit in the prefab. Unreal has the single caller for the same
     * reason: {@code TickActor} runs {@code ProcessPlayerInput}, then {@code UpdateRotation}.
     */
    public void updateRotation() {
        if (rotationInputYaw == 0f && rotationInputPitch == 0f) {
            return;
        }
        Entity host = hostEntity();
        if (host != null) {
            turn(host, rotationInputYaw, rotationInputPitch);
        }
        rotationInputYaw = 0f;
        rotationInputPitch = 0f;
    }

    /**
     * Turns the view, side to side and up and down together, with one pin so a Look action's value wires straight
     * in: that value came through Minecraft's own sensitivity curve, smoothing, spyglass factor and inverted-Y, so the
     * camera behaves as vanilla's does, and a Scalar on the binding is sensitivity, a Response Curve acceleration, a
     * Dead Zone a threshold.
     *
     * <p>From an input handler of the body this steers it is spent once at the end of that frame, with everything else
     * the frame asked for. From anywhere else — an ability, a Tick, another object's script — at once: that frame is
     * not one this controller's input is collecting. Nothing turns while the view is locked (Set Ignore Look Input).
     *
     * <p>Vanilla stops turning the player's camera with the mouse only while an active input context binds a mouse
     * axis, and then this is what turns it. A prefab that never binds the mouse keeps vanilla's camera, and a turn
     * asked for here comes on top of it.
     *
     * @implNote Unreal's {@code AddYawInput} and {@code AddPitchInput} in one; what a handler asks for collects as
     * Unreal's {@code RotationInput} does, spent by {@code UpdateRotation}. The mouse is taken from vanilla in
     * {@code MouseHandlerMixin}, on {@code ESInputRuntime.consumesMouse}.
     *
     * @param run  the run
     * @param look X turns left and right, Y up and down, in vanilla's units ({@code Entity.turn} takes 0.15 of a degree
     *             for each)
     */
    @ScriptCallable(keywords = {"add yaw input", "add pitch input", "add controller yaw input", "look", "turn"})
    public void addControlRotation(ScriptContext run, Vector2fc look) {
        addYawInput(look.x());
        addPitchInput(look.y());
        if (!(run.extra(ScriptInputHost.class) instanceof PlayerInputComponent input && input.controller() == this)) {
            updateRotation();
        }
    }

    /**
     * The turn, its pitch limited by this prefab's camera — on a client the one looked through in its perspective
     * ({@link CameraComponent#onThisSide}): the camera's opinion, not the controller's, as Unreal's
     * {@code ProcessViewRotation} inside {@code UpdateRotation}. The arithmetic is
     * {@link CameraComponent#allowedPitchDelta}, where a test can reach it.
     *
     * <p>A ridden body's controller turns its driver's view, the look it is aimed by ({@link #lookOf}).
     */
    static void turn(Entity host, float yaw, float pitch) {
        CameraComponent camera = CameraComponent.onThisSide(host);
        Entity look = lookOf(host);
        look.turn(yaw, camera == null ? pitch : camera.allowedPitchDelta(look.getXRot(), pitch));
    }

    /** Unreal's {@code RotationInput} — what this frame's handlers have asked the view to turn by. */
    private float rotationInputYaw;

    private float rotationInputPitch;

    // ---- the two locks ----

    /**
     * Takes a lock on walking, or gives one back. Locks stack: each needs its own release, or Reset Ignore Move
     * Input frees them all. So two things holding the controls at once compose — a cutscene's lock survives an
     * ability that ends during it and gives its own back — and a graph that takes a lock and never gives it back
     * leaves the body unable to walk: {@code /es lock reset} frees a player from one that shipped.
     *
     * <p>The walk and only the walk: a locked body may still jump, still be aimed by a script, and still carries
     * whatever else its input asks for — a stun that should stop those says so separately.
     *
     * <p>On this machine's copy of the controller. A player's walk is made on their own machine, so a lock for a
     * player taken on the server is Client Ignore Move Input.
     *
     * @param newMoveInput true takes a lock, false gives one back
     * @implNote Unreal's counter, term for term ({@code AController::SetIgnoreMoveInput}). Gates
     * {@code MovementComponent.addInputVector} and nothing else, as Unreal's gates {@code AddMovementInput}: the
     * boolean this replaced decided several things at once, and a stun ate mechanics nobody had connected to it.
     */
    @ScriptCallable
    public void setIgnoreMoveInput(boolean newMoveInput) {
        ignoreMoveInput = Math.max(ignoreMoveInput + (newMoveInput ? 1 : -1), 0);
    }

    /**
     * Releases every lock on walking, however many were taken.
     *
     * @implNote Unreal's {@code ResetIgnoreMoveInput}.
     */
    @ScriptCallable(keywords = "clear ignore move input")
    public void resetIgnoreMoveInput() {
        ignoreMoveInput = 0;
    }

    /**
     * Whether anything holds a lock on walking.
     *
     * @implNote Unreal's {@code IsMoveInputIgnored}.
     */
    @ScriptCallable(pure = true)
    public boolean isMoveInputIgnored() {
        return ignoreMoveInput > 0;
    }

    /**
     * Takes a lock on the view, or gives one back — the camera stops turning. Locks stack as the walk's do.
     *
     * <p>Not "the body may not turn during this attack": a root motion montage already owns the body's facing while
     * it plays. This holds the camera, which is a much more noticeable thing.
     *
     * @param newLookInput true takes a lock, false gives one back
     * @implNote Unreal's {@code SetIgnoreLookInput}. Read in {@link #addYawInput} and {@code MouseHandlerMixin}.
     * Unreal's GameplayAbilities never takes it:
     * it blocks ability bindings, not the view.
     */
    @ScriptCallable
    public void setIgnoreLookInput(boolean newLookInput) {
        ignoreLookInput = Math.max(ignoreLookInput + (newLookInput ? 1 : -1), 0);
    }

    /**
     * Releases every lock on the view, however many were taken.
     *
     * @implNote Unreal's {@code ResetIgnoreLookInput}.
     */
    @ScriptCallable(keywords = "clear ignore look input")
    public void resetIgnoreLookInput() {
        ignoreLookInput = 0;
    }

    /**
     * Whether anything holds a lock on the view.
     *
     * @implNote Unreal's {@code IsLookInputIgnored}.
     */
    @ScriptCallable(pure = true)
    public boolean isLookInputIgnored() {
        return ignoreLookInput > 0;
    }

    /**
     * Releases every lock on walking and on the view at once. It frees locks something else took too: for the end
     * of a sequence that owns the whole screen, not the middle of one that shares it.
     *
     * @implNote Unreal's {@code ResetIgnoreInputFlags}.
     */
    @ScriptCallable
    public void resetIgnoreInputFlags() {
        resetIgnoreMoveInput();
        resetIgnoreLookInput();
    }

    private int ignoreMoveInput;
    private int ignoreLookInput;

    /** How many locks on walking are held, for the debugger: "taken twice, released once" needs the count. */
    public int ignoreMoveInputCount() {
        return ignoreMoveInput;
    }

    /** How many locks on the view are held. */
    public int ignoreLookInputCount() {
        return ignoreLookInput;
    }

    // ---- reaching the player's own copy ----

    /**
     * Takes a lock on walking, or gives one back, on the machine that makes the walk — what gameplay on the server
     * wants: a player's walk is made on their own
     * machine and only replayed on the server, so a lock taken on the server's copy stops nothing. Sent to the player
     * whose body this is on, and run here when this is that player's machine. Any other body's input is made where
     * it runs, on the server, and the lock is taken here: an AI's, a tamed animal's, a vehicle's — which its own mover
     * reads there. Locking a rider does not lock what they ride: each body has its own controller.
     *
     * @param ignore true takes a lock, false gives one back
     * @return whether it was taken or sent — false only for a player's body on another player's machine, where there
     * is nothing to do
     * @implNote Unreal's {@code ClientIgnoreMoveInput}. Sent with {@code RpcKind.CLIENT} to the player whose body
     * this is: a client reads only its own player's controller ({@code ESClientInput}). Unreal's is on
     * {@code APlayerController} alone and not Blueprint-callable, leaving the choice to its callers; here it is made
     * once.
     */
    @ScriptCallable
    public boolean clientIgnoreMoveInput(boolean ignore) {
        if (!onAPlayer()) {
            setIgnoreMoveInput(ignore);
            return true;
        }
        return rpc(IGNORE_MOVE, ignore);
    }

    /**
     * The view's half of Client Ignore Move Input: the lock taken where the view is turned, the machine of the player
     * whose body this is on, or here for any other body.
     *
     * @param ignore true takes a lock, false gives one back
     * @return whether it was taken or sent — false only for a player's body on another player's machine
     * @implNote Unreal's {@code ClientIgnoreLookInput}.
     */
    @ScriptCallable
    public boolean clientIgnoreLookInput(boolean ignore) {
        if (!onAPlayer()) {
            setIgnoreLookInput(ignore);
            return true;
        }
        return rpc(IGNORE_LOOK, ignore);
    }

    /**
     * Releases every lock, on walking and on the view, where they are held — the machine of the player whose body this
     * is on, or here for any other body.
     *
     * @return whether it was released or sent — false only for a player's body on another player's machine
     * @implNote Not in Unreal: its way out of a camera locked twice is a console command that already runs on the
     * machine with the problem; here a command runs on the server, and this is what reaches the stuck player.
     */
    @ScriptCallable
    public boolean clientResetIgnoreInputFlags() {
        if (!onAPlayer()) {
            resetIgnoreInputFlags();
            return true;
        }
        return rpc(RESET_IGNORE);
    }

    /**
     * On a player's own body: the only controller whose input a client makes. Not whether a player owns or drives the
     * body — a tamed wolf's walk is its AI's and a vehicle's controller is read by its own mover, both on the server.
     */
    private boolean onAPlayer() {
        return hostEntity() instanceof Player;
    }

    // ---- the player's camera, as their client sees it ----

    /**
     * On the server: where the camera of the player whose body this is sits, from their eyes in their look's frame, as
     * their client last said — what an aim on the server sees the crosshair through ({@code PlayerViewPoints}). Null
     * while they look through their eyes (first person, or no camera of ours). Not saved, not replicated: one client
     * says it, the server reads it.
     */
    @Nullable
    public PlayerViewPoints.LocalCamera clientCamera() {
        return clientCamera;
    }

    @Nullable
    private PlayerViewPoints.LocalCamera clientCamera;

    /**
     * Tells the server where this client's camera is (from {@link PlayerViewPoints#localCamera}), or that it looks
     * through the eyes ({@code camera} null) — sent from the machine of the player whose body this is, as the rig moves.
     *
     * @return whether it was sent
     * @implNote Unreal's {@code APlayerController::ServerUpdateCamera}: the server's view point of a remote player is
     *           the camera its client sends ({@code PlayerController.cpp:1836}), so an aim worked out on the server
     *           starts where the client's crosshair does. Unreal sends the camera's world position and angles;
     *           this sends it in the look's frame, so a shoulder camera that only turns with the view is sent once.
     */
    public boolean serverUpdateCamera(@Nullable PlayerViewPoints.LocalCamera camera) {
        if (camera == null) {
            return rpc(UPDATE_CAMERA, false, new Vector3f(), new Vector3f());
        }
        return rpc(UPDATE_CAMERA, true, new Vector3f(camera.offset()), new Vector3f(camera.direction()));
    }

    /**
     * Where the player's camera is, as their client says — the remote call's own half, and what a test or a server-side
     * camera of a mod's sets directly. Null looks through the eyes.
     */
    public void setClientCamera(@Nullable PlayerViewPoints.LocalCamera camera) {
        this.clientCamera = camera;
    }

    /**
     * Sense, not trust: a camera somewhere a float cannot say, or looking nowhere, is no camera. Where it is cannot help
     * an aim cheat — the aim is still traced from the body, and only its direction comes from the camera, which turning
     * gives anyway.
     */
    private static boolean sensibleCamera(ControllerComponent self, Object[] args, RpcInvocation call) {
        if (!(Boolean) args[0]) {
            return true;
        }
        Vector3f offset = (Vector3f) args[1];
        Vector3f direction = (Vector3f) args[2];
        return offset.isFinite() && direction.isFinite() && direction.lengthSquared() > 1e-6f;
    }

    /** The remote calls the three above send. */
    static final String IGNORE_MOVE = "ignore_move";

    static final String IGNORE_LOOK = "ignore_look";
    static final String RESET_IGNORE = "reset_ignore";
    /** {@link #serverUpdateCamera}'s. */
    static final String UPDATE_CAMERA = "update_camera";

    @Override
    protected void defineRpcs(ESRpcSchema.Builder<ESComponent> builder) {
        super.defineRpcs(builder);
        builder.as(ControllerComponent.class)
                .client(
                        IGNORE_MOVE,
                        RpcArgs.of(RpcArgTypes.BOOL),
                        (self, args, call) -> self.setIgnoreMoveInput((Boolean) args[0]))
                .client(
                        IGNORE_LOOK,
                        RpcArgs.of(RpcArgTypes.BOOL),
                        (self, args, call) -> self.setIgnoreLookInput((Boolean) args[0]))
                .client(RESET_IGNORE, RpcArgs.of(), (self, args, call) -> self.resetIgnoreInputFlags())
                .server(
                        UPDATE_CAMERA,
                        RpcArgs.of(RpcArgTypes.BOOL, RpcArgTypes.VEC3, RpcArgTypes.VEC3),
                        (self, args, call) -> self.setClientCamera(
                                (Boolean) args[0]
                                        ? new PlayerViewPoints.LocalCamera(
                                                new Vector3f((Vector3f) args[1]),
                                                new Vector3f((Vector3f) args[2]).normalize())
                                        : null),
                        ControllerComponent::sensibleCamera);
    }

    /**
     * Releases the locks: they live on this object, so once it is gone nothing could, and the player would be left
     * unable to walk. Unreal's equivalent is {@code UnPossess}, after which the pawn asks a null controller and is
     * not ignored.
     */
    @Override
    public void onDisable() {
        resetIgnoreInputFlags();
        rotationInputYaw = 0f;
        rotationInputPitch = 0f;
        clientCamera = null;
    }

    /**
     * The controller on this prefab, or null. Within one prefab: a sword mounted on a hand does not hold the
     * wielder's camera ({@code ESEntityRuntime.drivingController} answers who steers the entity).
     *
     * <p>Filtered on {@code isEnabled}, not {@code isActive} as the entity-level searches are: {@code isActive} also
     * means "in a running tree", and the editor asks of objects never instantiated. A controller that stops running
     * has released its locks anyway ({@link #onDisable}), so the filter only decides which controller answers.
     */
    @Nullable
    public static ControllerComponent of(@Nullable ESObject root) {
        return root == null ? null : root.getComponentInChildren(ControllerComponent.class, ESComponent::isEnabled);
    }

    /**
     * Where a component looks for its controller: the whole prefab, or its own object before the prefab is
     * instantiated (the editor holds objects like that).
     */
    @Nullable
    public static ESObject searchRoot(@Nullable PrefabInstance tree, @Nullable ESObject owner) {
        return tree == null ? owner : tree.root();
    }

    @Override
    public String toString() {
        return "ControllerComponent{move=" + ignoreMoveInput + ",look=" + ignoreLookInput + "}";
    }
}
