package com.lowdragmc.entitystudio.runtime.prefab;

import net.minecraft.util.StringRepresentable;

/**
 * When a world UI is allowed to redraw itself — Unreal's {@code ETickMode}, same three answers.
 *
 * <p>This is the knob that makes a crowd of world UIs affordable, and the one worth reaching for
 * before {@code redrawInterval}: drawing the quad costs almost nothing, laying an interface out
 * again costs a great deal.
 */
public enum WorldUITickMode implements StringRepresentable {

    /**
     * Never redraws.
     *
     * <p>Not "invisible" — the last picture keeps being drawn. For something that is built once and
     * then never changes, and for anything driven entirely by {@code manuallyRedraw}.
     */
    DISABLED("disabled"),

    /** Redraws whenever it is due, whether or not anyone can see it. */
    ENABLED("enabled"),

    /**
     * Redraws only while something is drawing it — the default.
     *
     * <p>⚠️ "Seen" here means the level pass reached this component recently, which already accounts
     * for the frustum, for {@code maxDrawDistance} and for the entity being tracked at all. An
     * interface behind you costs one map lookup a frame.
     */
    AUTOMATIC("automatic");

    private final String name;

    WorldUITickMode(String name) {
        this.name = name;
    }

    @Override
    public String getSerializedName() {
        return name;
    }
}
