package com.lowdragmc.entitystudio.gui.editor.controlrig.graph;

import java.util.List;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;

/**
 * A rig's graphs as the rig is running them, for the canvas to draw on its nodes and to be told what to do from
 * their menu: which nodes ran and how long each took, where the rig is stopped, the values being watched, and what
 * the rig said as it ran. A node is named as the canvas knows it, by its id in the graph being drawn.
 *
 * <p>There is one of these for a rig, whichever of its graphs is drawn: a function's graph shows the function's
 * nodes as every call of it ran them, taken together.
 */
public interface RigGraphRun {

    /**
     * Whether there is a run to show: a rig running that was made from the graphs as they now stand. While there is
     * not (nothing to run it on, a graph changed a moment ago), nothing else here says anything.
     */
    boolean isShown();

    /** Whether each node's time is to be drawn under it. */
    boolean showsTimes();

    void setShowsTimes(boolean shown);

    /** Whether the nodes that did not run are to be drawn dimmed: while the rig is stopped, or its times are shown. */
    default boolean dimsWhatDidNotRun() {
        return isShown() && (isHalted() || showsTimes());
    }

    /** Whether a node ran on the last frame. A node worked out when the rig was compiled counts as having run. */
    boolean ran(UUID node);

    /**
     * What to write under a node while times are shown: how long it takes a frame and how often it ran. Null for a
     * node with nothing to say.
     */
    @Nullable
    String timeLabel(UUID node);

    /** How slow a node is beside the slowest, from 0 to 1. */
    float heat(UUID node);

    // ------------------------------------------------------------------------------------------------ stopping

    /** Whether the rig is being stopped somewhere, whether or not it got that far this frame. */
    boolean isStopping();

    /** Whether the rig stopped partway this frame: what the viewport shows is the rig as far as it got. */
    boolean isHalted();

    /** Whether the rig is stopped after this node: it is the last that ran, or the one the stop was asked for. */
    boolean isHaltedAt(UUID node);

    /** Whether the rig is stopped inside the function this node calls. */
    boolean isCallingWhereHalted(UUID node);

    /** Whether the rig can be stopped after a node: one that takes no part in what runs cannot be. */
    boolean canRunTo(UUID node);

    /** Stops the rig after a node from the next frame on: the node runs, and nothing after it. */
    void runTo(UUID node);

    /** Runs the next node, and stops again after it. */
    void stepForwards();

    /** Lets the rig run through again. */
    void resume();

    // -------------------------------------------------------------------------------------------------- values

    boolean isWatched(UUID node, String pin);

    void setWatched(UUID node, String pin, boolean watched);

    /**
     * The values to write beside a node, a line each: those of its outputs that are watched, or every output it has
     * a value for when {@code all}.
     */
    List<String> valueLines(UUID node, boolean all);

    // ------------------------------------------------------------------------------------------------ messages

    /** What the rig said from a node as it ran, the worst of it; null for nothing. */
    @Nullable
    RigGraphHost.NodeMessage saidBy(UUID node);
}
