package com.lowdragmc.entitystudio.client.debug;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;

/**
 * <b>One debugger's part of a component's tab</b> — what {@link ComponentDebugger#createSection} builds.
 * The window puts it under a foldable title (the debugger's {@link ComponentDebugger#titleKey}), base
 * class's section first.
 *
 * <p>Lifecycle: built when the tab is — <b>cheaply</b>: a tab is built behind others as often as in
 * front, and following the crosshair across a crowd builds and drops tabs by the dozen, so anything
 * heavy waits for {@link #onShown}. Then {@link #update} on the window's tick while it is in sight,
 * {@link #onHidden} when it goes out of sight (stop anything that costs while nobody looks),
 * {@link #retarget} when the tab moves to the same place on another body, {@link #dispose} when it goes.
 * In sight = its tab in front, its own foldout open and the window not minimised.
 *
 * <p>Every call is guarded by the tab: a section that throws is replaced by a line saying so — and is let
 * go of as if the tab had closed ({@link #onHidden} if it was in sight, then {@link #dispose}) — and the
 * window and its other sections carry on.
 */
public interface DebugSection {

    /** What to put in the window. Built once; the section changes its children, not this. */
    UIElement element();

    /**
     * Brings it up to date — on the window's tick, only while the tab shows.
     *
     * <p>⚠️ After the frame's animation has been joined: a debugger window ticks in
     * {@code RenderFrameEvent.Post} at low priority, after EntityStudio's own join, so a section may
     * read a client component's evaluated state here.
     */
    void update();

    /**
     * Whether it should take the rest of the tab's height — a graph does, a list of numbers does not.
     * A tab with no section that fills scrolls as a whole; a section that fills does its own
     * scrolling.
     */
    default boolean fills() {
        return false;
    }

    /** It came into sight; {@link #update} runs from now until {@link #onHidden}. */
    default void onShown() {
    }

    /**
     * It went out of sight — its tab behind another, its foldout folded, the window minimised or going: let
     * go of anything that costs while unseen.
     */
    default void onHidden() {
    }

    /**
     * The tab now shows the same place on another body (a debugger following the crosshair from one
     * pig to the next). The {@link DebugContext} is already pointing at the new one. Possibly while
     * hidden — so carry the change over, but do not start anything that costs.
     *
     * @return true when it carried on in place; false to be rebuilt
     */
    default boolean retarget() {
        return false;
    }

    /** It is going: undo anything it switched on. */
    default void dispose() {
    }
}
