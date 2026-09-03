package com.lowdragmc.entitystudio.core.montage;

/**
 * A named point on the montage that playback can jump to and chain from — Unreal's
 * {@code FCompositeSection} ({@code AnimMontage.h:37-76}), less the linkable-element machinery.
 *
 * @param name unique within the montage, never empty
 * @param time seconds along the montage; the first section of a montage is always at 0
 * @param next the section played after this one ends, or {@link #NONE} to stop (blending out)
 */
public record MontageSection(String name, float time, String next) {

    /** Unreal's {@code NAME_None} for {@code NextSectionName}. */
    public static final String NONE = "";

    public MontageSection {
        if (name == null || name.isEmpty()) {
            throw new IllegalArgumentException("a section needs a name");
        }
        if (Float.isNaN(time) || time < 0f) {
            throw new IllegalArgumentException("section '" + name + "' at " + time);
        }
        next = next == null ? NONE : next;
    }

    public MontageSection(String name, float time) {
        this(name, time, NONE);
    }

    public boolean hasNext() {
        return !next.isEmpty();
    }

    public MontageSection withName(String name) {
        return new MontageSection(name, time, next);
    }

    public MontageSection withTime(float time) {
        return new MontageSection(name, time, next);
    }

    public MontageSection withNext(String next) {
        return new MontageSection(name, time, next);
    }
}
