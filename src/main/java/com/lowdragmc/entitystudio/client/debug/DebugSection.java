package com.lowdragmc.entitystudio.client.debug;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;

/**
 * <b>One debugger's part of a component's tab</b> — what {@link ComponentDebugger#createSection} builds.
 * The window puts it under a foldable title (the debugger's {@link ComponentDebugger#titleKey}), base
 * class's section first.
 *
 * <p>Lifecycle: built when its tab is opened — <b>cheaply</b>, as a tab may be opened behind others and a
 * section folded away, so anything heavy waits for {@link #onShown}. Then {@link #update} on the window's tick
 * while it is in sight, {@link #onHidden} when it goes out of sight (stop anything that costs while nobody
 * looks), {@link #dispose} when it goes — the tab closed, by hand or because its component is gone. In sight =
 * its tab in front, its own foldout open and the window not minimised. A section is for one component: when
 * that is replaced at the same place — its mount rebuilt (the prefab saved), its body replaced under its id (a
 * respawn) — the section is disposed and built again against the new one.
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

    /** It is going: undo anything it switched on. */
    default void dispose() {
    }
}
