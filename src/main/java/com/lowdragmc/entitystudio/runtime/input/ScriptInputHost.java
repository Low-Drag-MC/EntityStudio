package com.lowdragmc.entitystudio.runtime.input;

import com.lowdragmc.entitystudio.core.movement.MoveIntentBlockType;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBuilder;
import java.util.Set;
import org.jetbrains.annotations.Nullable;

/**
 * What a script may reach while it authors a request: read input, read where the camera points, write the request.
 *
 * <p>Small on purpose. A script runs on the machine with the keyboard, and what it produces is replayed on the server
 * and on every rolled-back tick, so the request is its only durable output. A node that moved the entity directly
 * would move it on the driving client only, and the character would be yanked back under load. The same contract
 * {@code InputProducerComponent} states.
 */
public interface ScriptInputHost {

    /** What an action is worth this tick. Never null — see {@link ActionSource}. */
    ActionInstance action(String actionId);

    /**
     * What this frame is asking for; the only thing a script's output survives in.
     *
     * <p>A per-frame cache, not the request: the request is per simulation tick and assembled from the frames inside
     * it. {@link com.lowdragmc.entitystudio.core.movement.IntentFrames} says how, and what is handed on (fields written
     * through {@code set} or the builder's field methods, not direct writes into a block). Nodes write the same API
     * either way, which lets every writing node run on one clock.
     *
     * <p>Null when there is no host to cache into: the editor pulls a pin to draw it with nothing being asked. Every
     * node must tolerate that.
     */
    @Nullable
    MoveIntentBuilder intent();

    /**
     * What somebody else is asking of this body. Filled when a writing node's {@code target} pin names an object
     * other than the one whose input handlers are running (a vehicle steering its passenger, a character directing a
     * summoned pet), and by a script's own {@code Tick}, which is not one of this host's frames either.
     *
     * <p>Separate from {@link #intent()}, which restarts at the top of every frame this host runs: a write from
     * another object's frame, before or after this one in the same render, would survive or vanish by iteration
     * order. This one files each write under the frame it arrived in and is emptied only when a simulation tick takes
     * it ({@code PlayerInputComponent.produceInput}), combined by the same rules as the host's frames: a frame's pushes
     * add up, the last frame's levels win, every frame's buttons count.
     *
     * <p>Null where there is nothing to cache into, as for {@link #intent()}.
     */
    @Nullable
    default MoveIntentBuilder externalIntent() {
        return null;
    }

    // Turning the view is the controller's: ControllerComponent's Add Control Rotation, spent at the end of the frame
    // that asked when that frame is one of its input's, as Unreal's RotationInput is by UpdateRotation

    /** Where the controller is looking, degrees, Minecraft's convention. */
    float controlYaw();

    float controlPitch();

    /**
     * The input blocks the mover this host steers reads — what {@code Set Movement Input} warns against when it
     * writes a block nothing there acts on. Null when there is no mover to ask.
     */
    @Nullable
    default Set<MoveIntentBlockType<?>> inputBlocksRead() {
        return null;
    }
}
