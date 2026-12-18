package com.lowdragmc.entitystudio.runtime.prefab;

/**
 * Why something left play — an entity, a prefab's tree, a component (doc 90).
 *
 * @implNote Unreal's {@code EEndPlayReason}, value for value, then two of ours: a component here also stops running
 *     when it is switched off or its script is replaced, where Unreal's {@code EndPlay} runs only as the component or
 *     its actor goes. A script's {@code End Play} runs then too, so it says which.
 */
public enum EndPlayReason {
    /** Killed or thrown away, taken off, removed; on a client, also taken away by the server or out of its sight. */
    DESTROYED,
    /** Moved to another dimension, or its dimension went away; on a client, the player changed dimension. */
    LEVEL_TRANSITION,
    /** A simulation or a scene being edited ended. */
    END_PLAY_IN_EDITOR,
    /** Its chunk unloaded, or it left with a player logging out: saved, and back when the chunk is. */
    REMOVED_FROM_WORLD,
    /** The server is stopping; on a client, the player left the world. */
    QUIT,
    /** Switched off — the component, its object or one above it. A component's only, never an entity's or a tree's. */
    DISABLED,
    /**
     * Replaced in place: a script given another script or none, or reloaded after its asset was saved; a tree rebuilt
     * as its prefab was reloaded. Never an entity's.
     */
    REPLACED
}
