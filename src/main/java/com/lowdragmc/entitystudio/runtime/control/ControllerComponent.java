package com.lowdragmc.entitystudio.runtime.control;

import com.lowdragmc.entitystudio.core.rpc.ESRpcSchema;
import com.lowdragmc.entitystudio.core.rpc.RpcArgTypes;
import com.lowdragmc.entitystudio.core.rpc.RpcArgs;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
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
 * <b>Who is steering this body, and what they are allowed to do.</b> Unreal's {@code AController},
 * plus the rotation half of {@code APlayerController}.
 *
 * <p>Two things live here and nothing else does:
 *
 * <ul>
 *   <li><b>The control rotation</b> — where whoever is steering is aiming. Handlers ask for turns
 *       ({@link #addYawInput}, {@link #addPitchInput}), they accumulate, and {@link #updateRotation}
 *       spends them once. Unreal's {@code RotationInput} → {@code UpdateRotation} →
 *       {@code SetControlRotation}, term for term.
 *   <li><b>The two input locks</b> — {@link #setIgnoreMoveInput} and {@link #setIgnoreLookInput},
 *       counters, exactly {@code AController}'s.
 * </ul>
 *
 * <h2>Why it is its own component</h2>
 *
 * <p>Because both of those are the <b>controller's</b> in Unreal and neither is the mover's or the
 * input component's, and for a while here they were. The locks were on {@code MovementComponent} —
 * a {@code UMoverComponent} that has no such API in the engine — and the control rotation was on
 * {@link PlayerInputComponent}, which is {@code UEnhancedInputComponent}, whose entire content there
 * is a table of {@code BindAction}s. Both were put there because <i>we had no controller object at
 * all</i>, which is a reason to build one rather than a reason to keep spreading it.
 *
 * <p>So the division on a body is now the engine's:
 *
 * <table>
 *   <tr><th>here</th><th>Unreal</th><th>owns</th></tr>
 *   <tr><td><b>this</b></td><td>{@code AController}</td>
 *       <td>control rotation, the two ignore counters</td></tr>
 *   <tr><td>{@link PlayerInputComponent}</td><td>{@code UEnhancedInputComponent}</td>
 *       <td>what an action <i>means</i> — which script runs</td></tr>
 *   <tr><td>{@code InputContextComponent}</td><td>a pushed mapping context</td>
 *       <td>which keys are live at all</td></tr>
 *   <tr><td>{@code MovementComponent}</td><td>{@code UMoverComponent}</td>
 *       <td>simulating what was asked for</td></tr>
 * </table>
 *
 * <h2>⚠️ A component, where Unreal has a separate actor</h2>
 *
 * <p>{@code AController} is an {@code AActor} that <b>possesses</b> a pawn and can be handed a
 * different one — get in a car, switch character, spectate after dying. The new pawn starts clean:
 * possessing it resets the locks ({@code ClientRestart} → {@code ResetIgnoreInputFlags},
 * {@code PlayerController.cpp:820}) and turns the control rotation to the pawn's ({@code :893}), and
 * from then on the pawn reads its locks off that controller ({@code Pawn.cpp:810-812}). A component
 * travels with the body instead, so changing bodies here changes controllers.
 *
 * <p>⚠️ So one thing does not carry over: a player riding something steers it with nothing of
 * ours. Their own body's controller is still theirs — its view lock still holds the camera — but no
 * rider's input reaches what they ride, and locking a driver does not stop their vehicle, where
 * locking a controller that possessed one would.
 *
 * <p>That is a real difference and it is the honest one to accept: a prefab tree has one root, and
 * "two independent objects that point at each other" is not something this project has anywhere.
 * What possession <i>does</i> answer — which body a person is steering — is already answered by the
 * mount flags ({@code ESMountFlags.CONTROL}) and read through
 * {@code ESEntityRuntime.drivingController}.
 *
 * <h2>Not persisted, not replicated</h2>
 *
 * <p>Nothing here is authored, so nothing is saved; and nothing is replicated either, which is
 * Unreal's call too — replicating a counter would make a lock a byte on the wire, let a rollback
 * undo one, and give a client taking its own lock a second writer to fight. The server reaches a
 * player's copy by calling instead: see {@link #clientIgnoreMoveInput}.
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
     * <b>Where the steering is aimed</b>, degrees, Minecraft's convention — Unreal's
     * {@code GetControlRotation}.
     *
     * <p>⚠️ <b>Stored on the entity, not in a field here.</b> Minecraft's camera <i>is</i> the local
     * player's rotation: vanilla writes the mouse into it every frame, and reading it back is what
     * keeps cinematic smoothing, spyglass sensitivity and inverted-Y working for free. A second copy
     * kept here would be the same number twice with nothing saying which one the renderer believes.
     */
    public float controlYaw() {
        Entity host = hostEntity();
        return host == null ? 0f : host.getYRot();
    }

    /** The pitch half of {@link #controlYaw}. */
    public float controlPitch() {
        Entity host = hostEntity();
        return host == null ? 0f : host.getXRot();
    }

    /**
     * Where the body is aimed — its view — in Minecraft's degrees: yaw 0 looks along +Z and 90 along −X, pitch is
     * negative looking up, and a view has no roll. Unreal's {@code GetControlRotation}.
     *
     * <p>Not the way the body faces, which is its mover's: the two differ the whole time somebody strafes or backs
     * away, and that difference is what an aim offset is made of.
     *
     * @return x pitch, y yaw, z roll (0)
     */
    @ScriptCallable(pure = true)
    public Vector3f getControlRotation() {
        return new Vector3f(controlPitch(), controlYaw(), 0f);
    }

    /**
     * Points the view outright — Unreal's {@code SetControlRotation}. For what decides where the body looks rather
     * than nudging it: a cutscene framing a shot, a lock-on snapping to a target, a spawn facing down a corridor.
     *
     * <p>The look lock does not stop it, as Unreal's does not: the lock is about input, and a cutscene takes it in
     * order to aim the camera itself. It takes effect where it runs — it turns the body's own angles, which for a
     * player are their camera — so on the server it aims a mob, and on a player's machine their view.
     *
     * @param newRotation x pitch, held within ±90; y yaw; z roll, which a view does not have and is not used
     */
    @ScriptCallable(name = "setControlRotation")
    public void setControlRotation(Vector3f newRotation) {
        setControlRotation(newRotation.y, newRotation.x);
    }

    /**
     * <b>Points the steering somewhere outright</b> — Unreal's {@code SetControlRotation}.
     *
     * <p>For the things that decide where you are looking rather than nudge it: a cutscene framing a
     * shot, a lock-on snapping to a target, a spawn facing you down a corridor. Absolute, so it does
     * not compose and is not meant to; {@link #addYawInput} is the one that composes.
     *
     * <p>⚠️ <b>Not gated by the look lock.</b> Unreal's is not either, and the asymmetry is the
     * point: the lock is about <i>input</i> — a mouse that stops being listened to — and a cutscene
     * that took the camera in order to aim it would be unable to aim it.
     *
     * <p>⚠️⚠️ <b>Not through {@code Entity.turn}</b>, which takes vanilla's mouse units and scales
     * them by {@code 0.15} — handing it a difference in degrees moves the camera fifteen percent of
     * the way there and leaves it looking almost the wrong direction. Written directly instead, and
     * that means doing by hand the two things {@code turn} would have done: clamping the pitch, and
     * advancing the previous-frame angles the renderer interpolates from. Without the second, an
     * outright cut is drawn as a one-frame pan from wherever the camera used to be.
     *
     * <p>⚠️ The camera's own pitch limit ({@code CameraComponent}) does <b>not</b> apply here,
     * for the same reason the lock does not: it is the input's limit, applied in
     * {@link #updateRotation}, which is where Unreal's camera manager gets its say too.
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
     * <b>Asks the view to turn</b> — Unreal's {@code AddYawInput}, including where it checks the
     * lock.
     *
     * <p>Accumulated rather than applied, so that two handlers that both want to turn compose; spent
     * by {@link #updateRotation} at the end of the frame that asked.
     *
     * <p>⚠️ <b>Vanilla's units, not degrees.</b> {@code Entity.turn} scales by {@code 0.15} on the
     * way in and these are the numbers it takes, so handing a mouse axis straight through is exactly
     * what the game would have done by itself.
     *
     * <p>⚠️⚠️ <b>The lock is checked here</b>, which is the line
     * {@code RotationInput.Yaw += !IsLookInputIgnored() ? Val : 0.0f} in
     * {@code PlayerController.cpp:6087}. It used to be checked only where vanilla's mouse becomes a
     * turn ({@code MouseHandlerMixin}), and that left a hole with no symptom to search for: a prefab
     * whose script consumes the mouse itself bypasses that mixin entirely, so a held camera turned
     * anyway for exactly the authors who had done the most work.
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
     * <b>Spends everything asked for since the last call, once.</b> Unreal's
     * {@code APlayerController::UpdateRotation}: take {@code RotationInput} as a delta, let the
     * camera manager have its say, apply, zero.
     *
     * <p>⚠️ <b>{@code Entity.turn}, not {@code setYRot}.</b> It is the method that also advances
     * {@code xRotO}/{@code yRotO} — the previous-frame angles the renderer interpolates from — and a
     * camera moved without them jitters at every frame rate but the tick rate. It is also where the
     * pitch is clamped to ±90, which is not ours to reinvent.
     *
     * <p>Called by {@link PlayerInputComponent} at the end of the frame it ran handlers on, rather
     * than from a frame hook here: the two have to happen in that order, and two components each
     * with their own hook would decide the order by document position. Unreal has the same single
     * caller for the same reason — {@code TickActor} runs {@code ProcessPlayerInput} and then
     * {@code UpdateRotation}.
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
     * <b>Turns the view</b> — Unreal's {@code AddYawInput} and {@code AddPitchInput} in one, with one pin so a Look
     * action's value wires straight in: that value came through Minecraft's own sensitivity curve, smoothing, spyglass
     * factor and inverted-Y, so the camera behaves as vanilla's does, and a Scalar on the binding is sensitivity, a
     * Response Curve acceleration, a Dead Zone a threshold.
     *
     * <p>From an input handler of the body this steers it is spent once at the end of that frame, with everything else
     * the frame asked for — Unreal's {@code RotationInput}, spent by {@code UpdateRotation}. From anywhere else — an
     * ability, a Tick, another object's script — at once: that frame is not one this controller's input is collecting.
     *
     * <p>⚠️ From an input handler, nothing turns unless an active context binds a mouse axis: that is what stops
     * vanilla turning the player as well, and a prefab that never mentions the mouse keeps the camera it always had.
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
     * <b>As much of the asked-for pitch as this prefab's camera allows</b>, then the turn.
     *
     * <p>The clamp is Unreal's {@code PlayerCameraManager->ProcessViewRotation}, which is likewise
     * inside {@code UpdateRotation} and likewise the camera's opinion rather than the controller's.
     * The arithmetic is {@link CameraComponent#allowedPitchDelta}, which is where a test can
     * reach it; costs one component lookup on the one body being steered.
     */
    static void turn(Entity host, float yaw, float pitch) {
        CameraComponent camera = ESEntityRuntime.find(host, CameraComponent.class);
        host.turn(yaw, camera == null ? pitch : camera.allowedPitchDelta(host.getXRot(), pitch));
    }

    /** Unreal's {@code RotationInput} — what this frame's handlers have asked the view to turn by. */
    private float rotationInputYaw;

    private float rotationInputPitch;

    // ---- the two locks ----

    /**
     * Takes a lock on walking, or gives one back — Unreal's {@code SetIgnoreMoveInput}. <b>Locks stack</b>: each
     * needs its own release, or Reset Ignore Move Input frees them all. So two things holding the controls at once
     * compose — a cutscene's lock survives an ability that ends during it and gives its own back — and a graph that
     * takes a lock and never gives it back leaves the body unable to walk: {@code /es lock reset} frees a player
     * from one that shipped.
     *
     * <p>The walk and only the walk: a locked body may still jump, still be aimed by a script, and still carries
     * whatever else its input asks for — a stun that should stop those says so separately.
     *
     * <p>On this machine's copy of the controller. A player's walk is made on their own machine, so a lock for a
     * player taken on the server is Client Ignore Move Input.
     *
     * @param newMoveInput true takes a lock, false gives one back
     * @implNote Unreal's arithmetic, term for term ({@code Controller.cpp:175-178}):
     * {@code IgnoreMoveInput = Max(IgnoreMoveInput + (b ? +1 : -1), 0)}. It gates
     * {@code MovementComponent.addInputVector} and nothing else, as Unreal's gates {@code AddMovementInput}: one flag
     * for four decisions is how a stun ends up eating a mechanic nobody connected to it — which is what the boolean
     * this replaced did.
     */
    @ScriptCallable
    public void setIgnoreMoveInput(boolean newMoveInput) {
        ignoreMoveInput = Math.max(ignoreMoveInput + (newMoveInput ? 1 : -1), 0);
    }

    /** Releases every lock on walking, however many were taken — Unreal's {@code ResetIgnoreMoveInput}. */
    @ScriptCallable(keywords = "clear ignore move input")
    public void resetIgnoreMoveInput() {
        ignoreMoveInput = 0;
    }

    /** Whether anything holds a lock on walking — Unreal's {@code IsMoveInputIgnored}. */
    @ScriptCallable(pure = true)
    public boolean isMoveInputIgnored() {
        return ignoreMoveInput > 0;
    }

    /**
     * Takes a lock on the view, or gives one back — the camera stops turning. Unreal's {@code SetIgnoreLookInput},
     * stacking as the walk's does.
     *
     * <p>Not "the body may not turn during this attack": a root motion montage already owns the body's facing while
     * it plays. This holds the camera, which is a much more noticeable thing.
     *
     * @param newLookInput true takes a lock, false gives one back
     * @implNote Read where a mouse movement would become a turn: {@link #addYawInput} for a prefab that handles the
     * mouse itself, {@code MouseHandlerMixin} for one that lets vanilla do it. Unreal's gameplay ability plugin never
     * touches it — GameplayAbilities has no reference to {@code SetIgnoreLookInput}; it blocks ability bindings, not
     * the view.
     */
    @ScriptCallable
    public void setIgnoreLookInput(boolean newLookInput) {
        ignoreLookInput = Math.max(ignoreLookInput + (newLookInput ? 1 : -1), 0);
    }

    /** Releases every lock on the view, however many were taken — Unreal's {@code ResetIgnoreLookInput}. */
    @ScriptCallable(keywords = "clear ignore look input")
    public void resetIgnoreLookInput() {
        ignoreLookInput = 0;
    }

    /** Whether anything holds a lock on the view — Unreal's {@code IsLookInputIgnored}. */
    @ScriptCallable(pure = true)
    public boolean isLookInputIgnored() {
        return ignoreLookInput > 0;
    }

    /**
     * Releases every lock on walking and on the view at once — Unreal's {@code ResetIgnoreInputFlags}. It frees
     * locks something else took too: for the end of a sequence that owns the whole screen, not the middle of one
     * that shares it.
     */
    @ScriptCallable
    public void resetIgnoreInputFlags() {
        resetIgnoreMoveInput();
        resetIgnoreLookInput();
    }

    private int ignoreMoveInput;
    private int ignoreLookInput;

    /**
     * How many locks on walking are held — the counter behind {@link #isMoveInputIgnored}, for the debugger:
     * "locked twice, released once" is the stuck camera {@code /es lock reset} exists for, and a yes/no cannot
     * say it.
     */
    public int ignoreMoveInputCount() {
        return ignoreMoveInput;
    }

    /** How many locks on the view are held — {@link #ignoreMoveInputCount}'s twin. */
    public int ignoreLookInputCount() {
        return ignoreLookInput;
    }

    // ---- reaching the player's own copy ----

    /**
     * Takes a lock on walking, or gives one back, <b>on the machine that makes the walk</b> — Unreal's
     * {@code ClientIgnoreMoveInput}, and what gameplay on the server wants: a player's walk is made on their own
     * machine and only replayed on the server, so a lock taken on the server's copy stops nothing. Sent to the player
     * whose body this is on, and run here when this is that player's machine. Any other body's input is made where
     * it runs, on the server, and the lock is taken here: an AI's, a tamed animal's, a vehicle's — which its own mover
     * reads there; nothing a rider presses reaches it (see the class note).
     *
     * @param ignore true takes a lock, false gives one back
     * @return whether it was taken or sent — false only for a player's body on another player's machine, where there
     * is nothing to do
     * @implNote Routed by {@code RpcKind.CLIENT}, to the owning player — the player themself. The one controller a
     * client reads is its own player's ({@code ESClientInput}); any other body's controller is read where it is, so its
     * lock is taken here. Unreal's is on {@code APlayerController} alone and not {@code BlueprintCallable}, so its
     * callers make that choice.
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
     * The view's half of Client Ignore Move Input — Unreal's {@code ClientIgnoreLookInput}: the lock taken where the
     * view is turned, the machine of the player whose body this is on, or here for any other body.
     *
     * @param ignore true takes a lock, false gives one back
     * @return whether it was taken or sent — false only for a player's body on another player's machine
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
     * is on, or here for any other body. Not in Unreal, where the way out of a camera locked twice is a console
     * command that already runs on the machine with the problem; here a command runs on the server, and this is what
     * reaches the stuck player.
     *
     * @return whether it was released or sent — false only for a player's body on another player's machine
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
     * Whether this is on a player's own body — the one controller a client reads, so the one whose input that
     * player's machine makes. Not whether a player owns the body (a tamed wolf's walk is its AI's, on the server),
     * nor drives it (a vehicle's controller is read by its own mover, on the server).
     */
    private boolean onAPlayer() {
        return hostEntity() instanceof Player;
    }

    /** The remote calls the three above send, by the names they are declared under. */
    static final String IGNORE_MOVE = "ignore_move";

    static final String IGNORE_LOOK = "ignore_look";
    static final String RESET_IGNORE = "reset_ignore";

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
                .client(RESET_IGNORE, RpcArgs.of(), (self, args, call) -> self.resetIgnoreInputFlags());
    }

    /**
     * ⚠️ <b>Locks do not survive the prefab being taken off.</b> A controller that goes away while
     * holding one would leave a player unable to walk with nothing left to release it — the
     * counters are on this object, so removing it removes the only way back. Unreal's equivalent is
     * {@code UnPossess}, after which the pawn asks a null controller and is not ignored.
     */
    @Override
    public void onDisable() {
        resetIgnoreInputFlags();
        rotationInputYaw = 0f;
        rotationInputPitch = 0f;
    }

    /**
     * The controller on this prefab, or null when it carries none.
     *
     * <p>Within one prefab rather than across the entity's mounts, which is the "one actor, one
     * controller" relationship: a sword prefab mounted on a hand does not get to hold the wielder's
     * camera. {@code ESEntityRuntime.drivingController} is the other question — "who is steering
     * this entity" — and ranks mounts the way {@code drivingMover} does.
     *
     * <p>⚠️ Filtered on the author's switch ({@code isEnabled}) rather than on {@code isActive},
     * which is what the entity-level searches use. {@code isActive} additionally means "in a running
     * tree", and this lookup has two callers that are legitimately outside one — the editor, holding
     * objects that have never been instantiated, and {@code MovementComponent.producers()}'s
     * neighbour, which does not ask either. A controller that stops running has released its locks
     * anyway ({@link #onDisable}), so the filter is about <i>which</i> controller answers, not about
     * whether a stale one can hold the body.
     */
    @Nullable
    public static ControllerComponent of(@Nullable ESObject root) {
        return root == null ? null : root.getComponentInChildren(ControllerComponent.class, ESComponent::isEnabled);
    }

    /**
     * Where a component should start looking for its controller: the whole prefab when there is one,
     * and otherwise whatever object it is on.
     *
     * <p>⚠️ The fallback is not only for tests. A component's {@code tree()} is null until the
     * prefab is instantiated onto something, and the editor holds objects in exactly that state —
     * so a lookup that insisted on a tree would answer "no controller" while one is sitting in the
     * hierarchy next to it.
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
