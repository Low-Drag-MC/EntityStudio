package com.lowdragmc.entitystudio.client.debug;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;

/**
 * <b>One debugger's part of a component's tab</b> — what {@link ComponentDebugger#createSection} builds.
 * The window puts it under a foldable title (the debugger's {@link ComponentDebugger#titleKey}), base
 * class's section first.
 *
 * <p>Lifecycle: built when the tab is, {@link #update} on the window's tick while the tab is the one
 * showing, {@link #retarget} when the tab moves to the same place on another body, {@link #dispose}
 * when it goes.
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

    /**
     * The tab now shows the same place on another body (a debugger following the crosshair from one
     * pig to the next). The {@link DebugContext} is already pointing at the new one.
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
