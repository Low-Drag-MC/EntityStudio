package com.lowdragmc.entitystudio.runtime.prefab;

import net.minecraft.util.StringRepresentable;

/**
 * When a world UI runs — ticks its own logic and redraws its picture. Unreal's {@code ETickMode},
 * same three answers.
 *
 * <p>This is the knob that makes a crowd of world UIs affordable, and the one worth reaching for
 * before {@code redrawInterval}: drawing the quad costs almost nothing, laying an interface out
 * again costs a great deal.
 *
 * <p>How often the picture is redrawn while running is {@code redrawInterval} and
 * {@code manuallyRedraw}; neither slows the interface's own tick, which stays one per client tick.
 *
 * <p>⚠️ "Kept" below is about a world. In an editor's document or preview every mode is let go of a
 * few seconds after it was last on screen and rebuilt when it is back: nothing there is a readout
 * anybody relies on while it is out of view, and an editor's trees can be abandoned without being
 * destroyed (closing the editor does not destroy its document).
 */
public enum WorldUITickMode implements StringRepresentable {

    /**
     * Neither ticks nor redraws.
     *
     * <p>Not "invisible" — the last picture keeps being drawn, and it is kept while its component
     * runs, however long nobody looks at it. For something built once that never changes; a
     * {@code requestRedraw()} still repaints it, brought up to date first.
     */
    DISABLED("disabled"),

    /**
     * Ticks and redraws whether or not anyone can see it, and is kept while its component runs.
     */
    ENABLED("enabled"),

    /**
     * Ticks and redraws only while something is drawing it — the default.
     *
     * <p>⚠️ "Seen" here means the level pass reached this component recently, which already accounts
     * for the frustum, for {@code maxDrawDistance} and for the entity being tracked at all. An
     * interface behind you costs one map lookup a frame, and one nobody has looked at for a few
     * seconds is let go of entirely — the only mode that is, because it is the only one that makes no
     * promise about the picture it had.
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
