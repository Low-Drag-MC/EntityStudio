package com.lowdragmc.entitystudio.runtime.prefab;

import net.minecraft.util.StringRepresentable;

/**
 * When a world UI runs: ticks its own logic (its elements' {@code TICK} events, bindings and animations) and may
 * redraw its picture on its own. Unreal's {@code ETickMode}, same three answers.
 *
 * <p>The knob that makes a crowd of world UIs affordable, worth reaching for before {@code redrawInterval}: drawing
 * the quad costs almost nothing, rendering an interface into its picture a great deal.
 *
 * <p>How often the picture is redrawn while running is {@code redrawInterval} and {@code manuallyRedraw}; neither
 * slows the interface's own tick, one per client tick. In every mode the picture is only redrawn while something draws
 * the quad: nobody reads a picture out of sight (Unreal's {@code TickWhenOffscreen}, false by default, draws the same
 * line).
 *
 * <p>"Kept" below is about a world. In an editor's document or preview every mode is let go a few seconds after it was
 * last on screen and rebuilt when back: nothing there is a readout anybody relies on out of view, and an editor's
 * trees can be abandoned without being destroyed (closing the editor does not destroy its document).
 */
public enum WorldUITickMode implements StringRepresentable {

    /**
     * Neither ticks nor redraws. Not invisible: the last picture keeps being drawn, and is kept while its component
     * runs however long nobody looks. For something built once that never changes; {@code requestRenderUpdate()}
     * still repaints it, brought up to date first.
     */
    DISABLED("disabled"),

    /**
     * Ticks whether or not anyone can see it, for an interface whose state must have moved on while nobody looked (a
     * countdown). Its picture is still only redrawn while something draws it and given back after a few seconds
     * unseen, like {@code AUTOMATIC}'s; it is the interface that keeps running.
     */
    ENABLED("enabled"),

    /**
     * Ticks and redraws only while something is drawing it. The default.
     *
     * <p>"Seen" means the level pass reached this component recently, which already accounts for the frustum, its draw
     * distances and the entity being tracked. An interface behind you costs one map lookup a frame, and one unseen for
     * a few seconds gives back its picture, never its interface: that holds whatever a script put in it and lives as
     * long as the component, as Unreal's widget does.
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
