package com.lowdragmc.entitystudio.runtime.combat;

/**
 * How a damage number moves over its life ({@link DamageNumbersComponent#motion}): where it is, how big and how clear,
 * at a point of its life from 0 to 1. Each fades out over the end of its life; {@code distance} is how far it travels,
 * in GUI pixels.
 */
public enum DamageNumberMotion {
    /** Rises straight up. */
    RISE,
    /** Pops in large, shrinks back at once, then rises. */
    POP,
    /** Thrown to one side, rising and then falling. */
    ARC;

    /** The part of a {@link #POP}'s life it spends shrinking back from large. */
    static final float POP_PART = 0.15f;

    /** How much larger a {@link #POP} starts. */
    static final float POP_SCALE = 1.8f;

    /** {@code out}: across, down (negative is up), scale, alpha — at {@code t}, with {@code side} ±1 for an arc. */
    public void sample(float t, float distance, float side, float[] out) {
        float life = Math.max(0f, Math.min(1f, t));
        switch (this) {
            case RISE -> {
                out[0] = 0f;
                out[1] = -distance * life;
                out[2] = 1f;
                out[3] = fade(life, 0.6f);
            }
            case POP -> {
                float shrink = Math.min(1f, life / POP_PART);
                out[0] = 0f;
                out[1] = -distance * Math.max(0f, life - POP_PART) / (1f - POP_PART);
                out[2] = POP_SCALE - (POP_SCALE - 1f) * shrink;
                out[3] = fade(life, 0.6f);
            }
            case ARC -> {
                out[0] = side * distance * 0.85f * life;
                out[1] = distance * (-1.15f * life + 1.3f * life * life);
                out[2] = 1f;
                out[3] = fade(life, 0.7f);
            }
        }
    }

    /** Where a number held still while hits add up to it picks its motion up once they stop: past its arrival. */
    public float resumeAt() {
        return this == POP ? POP_PART : 0f;
    }

    /** Whole up to {@code from}, then fading to nothing at the end. */
    private static float fade(float life, float from) {
        return life < from ? 1f : Math.max(0f, 1f - (life - from) / (1f - from));
    }
}
