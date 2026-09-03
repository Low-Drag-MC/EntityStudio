package com.lowdragmc.entitystudio.core.montage;

/**
 * What the worker sees of one montage instance — Unreal's {@code FMontageEvaluationState}
 * ({@code AnimMontageEvaluationState.h}), copied by {@link MontagePlayer#snapshotForEvaluation}
 * before the frame forks so the game thread may keep advancing the instance underneath.
 *
 * <p>Scalars are copied; the instance itself is referenced only for what does not change after it
 * was initialised: its montage and its resolved clips.
 */
public final class MontageEvalState {

    private MontageInstance instance;
    private float position;
    private float weight;
    private boolean playing;
    private boolean active;

    void set(MontageInstance instance) {
        this.instance = instance;
        this.position = instance.position();
        this.weight = instance.weight();
        this.playing = instance.isPlaying();
        this.active = instance.isActive();
    }

    public MontageInstance instance() {
        return instance;
    }

    public Montage montage() {
        return instance.montage();
    }

    public int instanceId() {
        return instance.instanceId();
    }

    /** Montage seconds, as of the snapshot. */
    public float position() {
        return position;
    }

    /** The blend's value, as of the snapshot. */
    public float weight() {
        return weight;
    }

    public boolean playing() {
        return playing;
    }

    public boolean active() {
        return active;
    }
}
