package com.lowdragmc.entitystudio.runtime.prefab;

import net.minecraft.util.StringRepresentable;

/**
 * When a world UI runs — ticks its own logic (its elements' {@code TICK} events, bindings and
 * animations) and may redraw its picture on its own. Unreal's {@code ETickMode}, same three answers.
 *
 * <p>This is the knob that makes a crowd of world UIs affordable, and the one worth reaching for
 * before {@code redrawInterval}: drawing the quad costs almost nothing, rendering an interface into
 * its picture costs a great deal.
 *
 * <p>How often the picture is redrawn while running is {@code redrawInterval} and
 * {@code manuallyRedraw}; neither slows the interface's own tick, which stays one per client tick.
 * And in every mode the picture is only redrawn while something draws the quad — a picture of
 * something out of sight has nobody to read it (Unreal's {@code TickWhenOffscreen}, false by
 * default, draws the same line).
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
     * {@code requestRenderUpdate()} still repaints it, brought up to date first.
     */
    DISABLED("disabled"),

    /**
     * Ticks whether or not anyone can see it — for an interface whose state has to have moved on
     * while nobody looked: a countdown, an animation that must be where it would have been.
     *
     * <p>Its picture is still only redrawn while something draws it, and given back after a few
     * seconds unseen, like {@code AUTOMATIC}'s; it is the interface that keeps running.
     */
    ENABLED("enabled"),

    /**
     * Ticks and redraws only while something is drawing it — the default.
     *
     * <p>⚠️ "Seen" here means the level pass reached this component recently, which already accounts
     * for the frustum, for {@code maxDrawDistance} and for the entity being tracked at all. An
     * interface behind you costs one map lookup a frame, and one nobody has looked at for a few
     * seconds gives back its picture. Never its interface: that holds whatever a script put in it,
     * and lives as long as the component, as Unreal's widget does.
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
