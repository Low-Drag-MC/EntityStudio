package com.lowdragmc.entitystudio.runtime.control;

import com.lowdragmc.entitystudio.core.rpc.ESRpcSchema;
import com.lowdragmc.entitystudio.core.rpc.RpcArgs;
import com.lowdragmc.entitystudio.core.rpc.RpcArgTypes;
import com.lowdragmc.entitystudio.runtime.camera.FollowCameraComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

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
 * different one — get in a car, switch character, spectate after dying — carrying its control
 * rotation and its locks across. A component travels with the body instead, so changing bodies here
 * changes controllers, and a lock taken on the old one does not follow.
 *
 * <p>That is a real difference and it is the honest one to accept: a prefab tree has one root, and
 * "two independent objects that point at each other" is not something this project has anywhere.
 * What possession <i>does</i> answer — which body a person is steering — is already answered by the
 * mount flags ({@code ESMountFlags.CONTROL}) and read through
 * {@code ESEntityRuntime.drivingController}.
 *
 * <h2>Not persisted, not replicated</h2>
 *
 * <p>Nothing here is authored, so nothing is saved. Nothing here is replicated either, and that is
 * Unreal's call too: {@code IgnoreMoveInput} and {@code IgnoreLookInput} are plain {@code uint8}
 * fields, and the server reaches a player's copy through a client RPC — {@code ClientIgnoreMoveInput}
 * and {@code ClientIgnoreLookInput} — which is what {@link #clientIgnoreMoveInput} and
 * {@link #clientIgnoreLookInput} are. Replicating a counter instead would make a lock a byte on the
 * wire, let a rollback undo one, and give a client taking its own lock a second writer to fight.
 */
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
     * <p>⚠️ The camera's own pitch limit ({@code FollowCameraComponent}) does <b>not</b> apply here,
     * for the same reason the lock does not: it is the input's limit, applied in
     * {@link #updateRotation}, which is where Unreal's camera manager gets its say too.
     */
    public void setControlRotation(float yaw, float pitch) {
        Entity host = hostEntity();
        if (host == null) {
            return;
        }
        host.setYRot(yaw);
        host.setXRot(net.minecraft.util.Mth.clamp(pitch, -90f, 90f));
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
     * <b>As much of the asked-for pitch as this prefab's camera allows</b>, then the turn.
     *
     * <p>The clamp is Unreal's {@code PlayerCameraManager->ProcessViewRotation}, which is likewise
     * inside {@code UpdateRotation} and likewise the camera's opinion rather than the controller's.
     * The arithmetic is {@link FollowCameraComponent#allowedPitchDelta}, which is where a test can
     * reach it; costs one component lookup on the one body being steered.
     */
    private static void turn(Entity host, float yaw, float pitch) {
        FollowCameraComponent camera = ESEntityRuntime.find(host, FollowCameraComponent.class);
        host.turn(yaw, camera == null ? pitch : camera.allowedPitchDelta(host.getXRot(), pitch));
    }

    /** Unreal's {@code RotationInput} — what this frame's handlers have asked the view to turn by. */
    private float rotationInputYaw;
    private float rotationInputPitch;

    // ---- the two locks ----

    /**
     * <b>Locks or unlocks movement input.</b> Unreal's {@code AController::SetIgnoreMoveInput}, and
     * its own sentence carries over exactly: <i>consecutive calls stack up and require the same
     * amount of calls to undo, or can all be undone using {@link #resetIgnoreMoveInput}</i>.
     *
     * <h2>⭐⭐⭐ Why it counts instead of being a boolean</h2>
     *
     * <p>Because two things can want it at once. A cutscene starts and locks the controls; an
     * ability the player fired a moment earlier ends and unlocks them; the player walks out of the
     * cutscene. With a counter the cutscene's lock is still held and nothing happens, which is the
     * only behaviour that composes. Unreal's arithmetic, term for term
     * ({@code Controller.cpp:185-193}):
     *
     * <pre>{@code IgnoreMoveInput = Max(IgnoreMoveInput + (b ? +1 : -1), 0)}</pre>
     *
     * <p>⚠️⚠️ <b>Move is the walk and only the walk.</b> It gates {@code AddMovementInput} and
     * nothing else there, and here it gates {@code MovementComponent.addInputVector} and nothing
     * else: a body that may not walk may still jump, may still be aimed by a script, and still
     * carries whatever its intent blocks hold. One flag for four decisions is how a stun ends up
     * eating a mechanic nobody connected to it — which is what the boolean this replaced did.
     */
    public void setIgnoreMoveInput(boolean ignore) {
        ignoreMoveInput = Math.max(ignoreMoveInput + (ignore ? 1 : -1), 0);
    }

    /** Stops ignoring move input by resetting the state. Unreal's {@code ResetIgnoreMoveInput}. */
    public void resetIgnoreMoveInput() {
        ignoreMoveInput = 0;
    }

    /** Whether movement input is ignored. Unreal's {@code IsMoveInputIgnored}. */
    public boolean isMoveInputIgnored() {
        return ignoreMoveInput > 0;
    }

    /**
     * <b>Locks or unlocks look input</b> — the camera stops turning. Unreal's
     * {@code AController::SetIgnoreLookInput}, stacking exactly as the move one does.
     *
     * <p>⚠️ <b>A different question from "may the body turn", and both are real.</b> The body's
     * facing during an attack is the montage's — see {@code MontageRootMotionMove}, where a root
     * motion move claims the turning for as long as it plays. This is about the <i>camera</i>, which
     * no movement system anywhere owns: Unreal keeps it on the controller, and its gameplay ability
     * plugin never touches it — the whole of GameplayAbilities has no reference to
     * {@code SetIgnoreLookInput}, it blocks ability <i>bindings</i> and not the view.
     *
     * <p>Read in two places, both of which are "where a mouse movement would have become a turn":
     * {@link #addYawInput} for a prefab that handles the mouse itself, and {@code MouseHandlerMixin}
     * for one that lets vanilla do it. Unreal checks in the one place because it has only the one.
     */
    public void setIgnoreLookInput(boolean ignore) {
        ignoreLookInput = Math.max(ignoreLookInput + (ignore ? 1 : -1), 0);
    }

    /** Stops ignoring look input by resetting the state. Unreal's {@code ResetIgnoreLookInput}. */
    public void resetIgnoreLookInput() {
        ignoreLookInput = 0;
    }

    /** Whether look input is ignored. Unreal's {@code IsLookInputIgnored}. */
    public boolean isLookInputIgnored() {
        return ignoreLookInput > 0;
    }

    /** Both at once. Unreal's {@code ResetIgnoreInputFlags}. */
    public void resetIgnoreInputFlags() {
        resetIgnoreMoveInput();
        resetIgnoreLookInput();
    }

    private int ignoreMoveInput;
    private int ignoreLookInput;

    // ---- reaching the player's own copy ----

    /**
     * <b>Takes the lock on the machine that produces the input</b> — Unreal's
     * {@code APlayerController::ClientIgnoreMoveInput}.
     *
     * <p>⚠️⚠️⚠️ <b>This, not {@link #setIgnoreMoveInput}, is what server-side gameplay wants for a
     * player.</b> A player's request is built on their own client and sent upstream; the server
     * replays what arrived rather than re-reading a keyboard. So a lock taken on the server's copy
     * of a player's controller gates a code path nothing walks, and the symptom is a command or a
     * cutscene that reports success and changes nothing at all. That was true of {@code /es lock}
     * for its whole first day.
     *
     * <p>Routed by {@code RpcKind.CLIENT}: called on the server it goes to the owning player and
     * nowhere else, and called on that player's own client it simply runs — so a graph does not have
     * to know which side it is on. A body no player owns has no connection to send it down and warns
     * once; that body wants {@link #setIgnoreMoveInput}, because an AI's input is produced where the
     * AI is.
     */
    public boolean clientIgnoreMoveInput(boolean ignore) {
        return rpc("ignore_move", ignore);
    }

    /** The look half of {@link #clientIgnoreMoveInput} — Unreal's {@code ClientIgnoreLookInput}. */
    public boolean clientIgnoreLookInput(boolean ignore) {
        return rpc("ignore_look", ignore);
    }

    /**
     * <b>Releases every lock on the owning client.</b>
     *
     * <p>⚠️ <b>Unreal has no such call</b>, and the gap is about consoles rather than about design:
     * there, the way out of a camera you have locked twice is an {@code exec} command, which already
     * runs on the machine with the problem. A Minecraft command runs on the server, so getting
     * {@code /es lock reset} to the stuck player needs a wire. It is the escape hatch for exactly the
     * hazard counting locks creates, so it is worth the one extra call.
     */
    public boolean clientResetIgnoreInputFlags() {
        return rpc("reset_ignore");
    }

    @Override
    protected void defineRpcs(ESRpcSchema.Builder<ESComponent> builder) {
        super.defineRpcs(builder);
        builder.as(ControllerComponent.class)
                .client("ignore_move", RpcArgs.of(RpcArgTypes.BOOL),
                        (self, args, call) -> self.setIgnoreMoveInput((Boolean) args[0]))
                .client("ignore_look", RpcArgs.of(RpcArgTypes.BOOL),
                        (self, args, call) -> self.setIgnoreLookInput((Boolean) args[0]))
                .client("reset_ignore", RpcArgs.of(),
                        (self, args, call) -> self.resetIgnoreInputFlags());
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
        return root == null ? null
                : root.getComponentInChildren(ControllerComponent.class, ESComponent::isEnabled);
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
