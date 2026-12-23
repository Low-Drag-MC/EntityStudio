package com.lowdragmc.entitystudio.client.render.iris;

/** When a shader pack draws passes of a section it is asked for, and over what. */
public enum PackStage {
    /** As they are asked for: with the entities, in the hands, into the shadow map. */
    NOW(false, false),

    /**
     * Then too, though they lie over one of the section that {@link #WAITS}: they hide it, being nearer than it will be.
     */
    HIDES_WAITING(false, true),

    /** Once the pack has lit what is opaque and starts on what is see-through ({@link IrisBatch#flushWaiting}). */
    WAITS(true, false),

    /**
     * Then, over passes of the section drawn before. Not with the program that drew those, which need not put a vertex
     * at the same depth to the last bit: pulled towards the camera.
     */
    WAITS_OVER(true, true);

    private final boolean waits;
    private final boolean lifted;

    PackStage(boolean waits, boolean lifted) {
        this.waits = waits;
        this.lifted = lifted;
    }

    public boolean waits() {
        return waits;
    }

    /** Whether each is drawn as many steps nearer as passes are under it, and leaves its depth there. */
    boolean lifted() {
        return lifted;
    }
}
