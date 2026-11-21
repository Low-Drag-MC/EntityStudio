package com.lowdragmc.entitystudio.runtime.simulation;

/** What a sandbox is for: its folder, and whether the game runs in it at all. */
public enum SandboxPurpose {
    /** A simulation's (doc 63): everything runs. */
    SIMULATION("sim", false),
    /**
     * A scene's edit level (doc 65 §10.3): nothing runs but the player — no entity, block or random tick, no fluid,
     * weather or time — as Unreal's editor world does not tick its actors; and every block change is recorded, for the
     * editor's history.
     */
    SCENE_EDIT("scene", true),
    /**
     * A scene shown as it is saved, for a prefab to be simulated on it (doc 65 §10.25): frozen as an edit level is, its
     * player a spectator — nothing in it is changed, and nothing of it kept.
     */
    SCENE_PREVIEW("preview", true);

    private final String folder;
    private final boolean frozen;

    SandboxPurpose(String folder, boolean frozen) {
        this.folder = folder;
        this.frozen = frozen;
    }

    /** Under {@code <save>/dimensions/es/}; deleted at server start and stop. */
    public String folder() {
        return folder;
    }

    public boolean frozen() {
        return frozen;
    }
}
