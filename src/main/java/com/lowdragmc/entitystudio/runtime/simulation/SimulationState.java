package com.lowdragmc.entitystudio.runtime.simulation;

import java.util.Optional;
import net.minecraft.resources.ResourceLocation;

/** What the server last told this client about its simulation. In common code, for the payload's handler. */
public final class SimulationState {

    private static volatile SimulationPayloads.State last = SimulationPayloads.State.INACTIVE;
    /** Counts the server's messages, so a reader can tell a new one from the one it already acted on. */
    private static volatile int generation;

    private SimulationState() {}

    static void receive(SimulationPayloads.State state) {
        last = state;
        generation++;
    }

    public static SimulationPayloads.State last() {
        return last;
    }

    public static int generation() {
        return generation;
    }

    public static boolean active() {
        return last.active();
    }

    /** The body the last placement put down, until taken; -1 with none. */
    private static volatile int placed = -1;

    static void placed(int entity) {
        placed = entity;
    }

    /** @return the body the server last said it placed for this client, once; -1 with none new */
    public static int takePlaced() {
        int entity = placed;
        placed = -1;
        return entity;
    }

    /** The client left the server it was simulating on. */
    public static void forget() {
        if (last.active() || last.refused()) {
            receive(SimulationPayloads.State.INACTIVE);
        }
        if (preview.scene().isPresent() || preview.refused()) {
            receivePreview(SimulationPayloads.Previewing.NONE);
        }
    }

    // ---- the preview of a scene a prefab is to be simulated on (doc 65 §10.25)

    private static volatile SimulationPayloads.Previewing preview = SimulationPayloads.Previewing.NONE;
    private static volatile int previewGeneration;

    static void receivePreview(SimulationPayloads.Previewing previewing) {
        preview = previewing;
        previewGeneration++;
    }

    public static SimulationPayloads.Previewing lastPreview() {
        return preview;
    }

    public static int previewGeneration() {
        return previewGeneration;
    }

    /** The scene the player is in a preview of — a simulation from it running or not — or none. */
    public static Optional<ResourceLocation> previewing() {
        return preview.scene();
    }
}
