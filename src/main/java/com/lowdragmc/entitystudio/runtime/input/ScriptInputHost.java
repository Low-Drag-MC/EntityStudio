package com.lowdragmc.entitystudio.runtime.input;

import com.lowdragmc.entitystudio.core.movement.MoveIntentBuilder;
import org.jetbrains.annotations.Nullable;

/**
 * <b>What a script may reach while it authors a request.</b>
 *
 * <p>Deliberately small, and the smallness is the design. A script runs on <i>one</i> machine — the
 * one with the keyboard — and what it produces is replayed on the server and again on every rolled
 * back tick. So the only durable output it is allowed is the {@linkplain #intent() request}: a node
 * that reached past this and moved the entity directly would move it on the driving client and
 * nowhere else, and the symptom would be a character that is repeatedly yanked back, appearing under
 * load, pointing at the network.
 *
 * <p>That is the contract {@code InputProducerComponent} already states in words. This interface is
 * the same sentence expressed as a surface: <b>read input, read where the camera points, write the
 * request.</b>
 */
public interface ScriptInputHost {

    /** What an action is worth this tick. Never null — see {@link ActionSource}. */
    ActionInstance action(String actionId);

    /**
     * The request being built. <b>The only thing a script's output survives in.</b>
     *
     * <p>Null outside a produce-input run — the editor pulls a pin to draw it long before anything
     * is being asked for. Every node has to tolerate that rather than throw.
     */
    @Nullable
    MoveIntentBuilder intent();

    /**
     * <b>Asks the view to turn</b> — Unreal's {@code AddYawInput} / {@code AddPitchInput}.
     *
     * <p>Accumulated, not applied: the host adds up everything a frame's handlers asked for and
     * turns once, which is what {@code APlayerController::UpdateRotation} does with
     * {@code RotationInput} before zeroing it. Two handlers that both want to turn therefore
     * compose, the same way two producers contributing to one request do.
     *
     * <p>⚠️ <b>Vanilla's units, not degrees</b> — {@code Entity.turn} scales by {@code 0.15} on the
     * way in, and these are the numbers it takes. Passing a mouse axis straight through is then
     * exactly what the game would have done by itself; see {@code ClientMouse}.
     *
     * <p>Ignored outside a frame run, for the same reason {@link #intent()} is null outside a
     * request: the camera is the display's business and answering it on the simulation clock would
     * turn it twenty times a second however fast the game was drawing.
     *
     * <p>⚠️ And ignored entirely on a copy that is <b>not</b> the one this machine is steering.
     * There is one keyboard, so there is one {@link ActionSource}; a frame handler riding a prefab
     * on somebody else's player would read this machine's input and turn <i>their</i> body. The
     * tick side gets that restriction for free because a mover only pulls from its own producers —
     * see {@code PlayerInputComponent.steeredHere}.
     */
    default void addControlRotation(float yaw, float pitch) {
    }

    /** Where the controller is looking, degrees, Minecraft's convention. */
    float controlYaw();

    float controlPitch();

    /**
     * The {@link com.lowdragmc.entitystudio.core.movement.MoveFlags} bit a declared custom flag
     * claimed, or 0 when this host declares no such name.
     *
     * <p>Zero rather than an exception because a script outlives the component's declaration list:
     * renaming a flag should make the node stop doing anything, visibly, rather than take the
     * character's movement down with it.
     */
    int customFlagBit(String name);
}
