package com.lowdragmc.entitystudio.runtime.input;

import com.lowdragmc.entitystudio.core.movement.MoveIntentBlockType;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBuilder;
import org.jetbrains.annotations.Nullable;

import java.util.Set;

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
     * <b>What this frame is asking for.</b> The only thing a script's output survives in.
     *
     * <p>⚠️ <b>This is a per-frame cache, not the request.</b> The request is per simulation tick
     * and is assembled from however many frames fell inside it — see
     * {@link com.lowdragmc.entitystudio.core.movement.IntentFrames}, which also says what is handed on:
     * the fields written through {@code set} or the builder's field methods, not a direct write into a
     * block. A node writes the same API either way and does not need to know which is which, which is
     * what lets every writing node run on one clock.
     *
     * <p>Null when there is no host to cache into at all: the editor pulls a pin to draw it long
     * before anything is being asked for. Every node has to tolerate that rather than throw.
     */
    @Nullable
    MoveIntentBuilder intent();

    /**
     * <b>What somebody else is asking of this body.</b> The cache a writing node fills when its
     * {@code target} pin names an object other than the one whose input handlers are running — a
     * vehicle script steering its passenger, a script on the character telling a summoned pet
     * where to go — and the cache a script's own {@code Tick} writes into, since a tick is not a
     * frame of this host's either.
     *
     * <p>Separate from {@link #intent()} on purpose: that one begins a new frame at the top of every
     * frame this host runs, so a write arriving from another object's frame — which may run before
     * or after this one's in the same render — would survive or vanish by iteration order. This one
     * files each write under the frame it arrived in and is emptied only when a simulation tick takes
     * it (see {@code PlayerInputComponent.produceInput}), so it holds whatever was asked since the
     * last tick, whoever asked and whenever — combined by the same rules as the host's own frames: a
     * frame's pushes add up, the last frame's levels win, every frame's buttons count.
     *
     * <p>Null where there is nothing to cache into, as for {@link #intent()}.
     */
    @Nullable
    default MoveIntentBuilder externalIntent() {
        return null;
    }

    /**
     * {@link #addControlRotation} for a writer that is not one of this host's own frame handlers:
     * applied at once rather than at the end of a frame this host may not be running.
     */
    default void addExternalControlRotation(float yaw, float pitch) {
    }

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
     * <p>Spent at the end of the frame that asked for it, and there is no other clock it could be
     * spent on — Unreal's {@code CachedLookInput} is likewise emptied by the character's own
     * {@code Tick} rather than by {@code OnProduceInput} ({@code MoverExamplesCharacter.cpp:74}).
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
     * <b>The input blocks the mover this host steers reads</b> — what {@code Set Movement Input} warns against
     * when it writes a block nothing there will act on. Null when there is no mover to ask.
     */
    @Nullable
    default Set<MoveIntentBlockType<?>> inputBlocksRead() {
        return null;
    }
}
