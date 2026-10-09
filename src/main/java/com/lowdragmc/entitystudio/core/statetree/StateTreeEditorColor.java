package com.lowdragmc.entitystudio.core.statetree;

import java.util.Objects;
import java.util.UUID;

/**
 * <b>A theme colour</b> — Unreal's {@code FStateTreeEditorColor} ({@code StateTreeEditorTypes.h:13-88}): an id the states
 * drawn in it point at ({@link StateTreeEditorState#colorRef}), a name, and a colour without alpha. A tree always has the
 * default one, {@link #DEFAULT_ID}.
 */
public final class StateTreeEditorColor {

    /** The default colour's id — Unreal's empty {@code ColorRef}. */
    public static final UUID DEFAULT_ID = new UUID(0L, 0L);
    /** Unreal's default state colour, (31, 151, 167) ({@code StateTreeEditorData.cpp:81-96}). */
    public static final int DEFAULT_RGB = 0x1F97A7;
    /** What the default colour is called. */
    public static final String DEFAULT_NAME = "Default Color";

    public UUID id;
    public String name;
    /** {@code 0xRRGGBB}. */
    public int rgb;

    public StateTreeEditorColor(UUID id, String name, int rgb) {
        this.id = id;
        this.name = name;
        this.rgb = rgb & 0xFFFFFF;
    }

    /** The colour every tree starts with and keeps. */
    public static StateTreeEditorColor defaultColor() {
        return new StateTreeEditorColor(DEFAULT_ID, DEFAULT_NAME, DEFAULT_RGB);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof StateTreeEditorColor other && id.equals(other.id) && name.equals(other.name)
                && rgb == other.rgb;
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, name, rgb);
    }

    @Override
    public String toString() {
        return name + " #" + String.format("%06X", rgb);
    }
}
