package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import org.jetbrains.annotations.Nullable;

/**
 * Draws and drives one kind of timeline row.
 *
 * <p><b>This is Photon's {@code TrackEditor}, method for method</b>
 * ({@code photon/gui/editor/view/timeline/TrackEditor.java}). The shape is copied rather than
 * designed: the first version of this file invented its own — a {@code rowHeight} scheme in place of
 * {@code buildExpandedLeft/Right}, a shared base class Photon does not have, selection hoisted into
 * a global state object instead of each editor's own — and every one of those "simpler" deviations
 * cost a feature. Anything here that differs from Photon's is a deliberate, stated difference.
 *
 * <p>Stateless singleton. Everything mutable lives in the {@link ClipTrackUIState} the host hands
 * back, and <b>each editor subclasses that state</b> to hold its own selection and drag bookkeeping.
 *
 * <h2>What is an element and what is drawn</h2>
 *
 * <p>Photon's actual rule, which is narrower than "anything clickable is an element":
 *
 * <blockquote><b>A point marker is drawn and hit-tested by distance. Only a thing with a size an
 * author drags the edges of — a clip — or a thing that needs 2-D precision inside a graph — a
 * keyframe in an expanded curve box — is an element.</b></blockquote>
 *
 * <p>{@code SignalTrackEditor} says so in as many words: <i>"signals are drawn each frame, not built
 * elements → no rebuild needed"</i>. Making point markers elements is what cost the first version
 * its multi-select, its marquee, its group drag, and gave it a marker that flickers because it has
 * to be laid out before it can be clicked.
 */
public abstract class ClipTrackEditor {

    /** Per-row UI state of this editor's own type. */
    public ClipTrackUIState createState() {
        return new ClipTrackUIState();
    }

    /**
     * The middle of the header row — a label, a name field, a value readout.
     *
     * <p>The indent, the expand toggle and the row menu are the host's.
     */
    public abstract UIElement buildHeaderContent(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state);

    /** Optional trailing header controls, inserted before the host's own. */
    @Nullable
    public UIElement buildHeaderControls(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        return null;
    }

    /** The collapsed lane: one row high, its content drawn, its interactions its own. */
    public abstract UIElement buildLane(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state);

    /** Whether this kind of row has an expanded panel at all (decides the expand toggle). */
    public boolean isExpandable() {
        return false;
    }

    /**
     * The expanded panel's header-side content, or null.
     *
     * <p>⚠️ Expanding adds a <b>second pair of rows</b>, one in each column, not a taller row —
     * {@code FXTimelineView:1052-1059}. Both are the same height and are shown together, so the two
     * scrollers stay aligned by construction. The first version of this file replaced the pair with
     * a single variable-height row, which is why it had no left panel to put a channel list in.
     */
    @Nullable
    public UIElement buildExpandedLeft(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        return null;
    }

    /** The expanded panel's lane-side content (the curve box), or null. */
    @Nullable
    public UIElement buildExpandedRight(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        return null;
    }

    /** Latest time this row has content at — feeds the horizontal scroll extent. */
    public float contentEnd(ClipTimelineContext ctx, ClipTrack track) {
        return 0f;
    }

    /**
     * Delete this row's sub-selection.
     *
     * @return false when there is none, which lets the host fall through to the row itself
     */
    public boolean deleteSelection(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        return false;
    }

    /**
     * Whether the author has an explicit sub-selection that should suppress the whole-row highlight.
     *
     * <p>Selecting a notify is not selecting the Notifies row, and drawing both as selected is how
     * an author comes to believe Delete will take the row.
     */
    public boolean hasSubSelection(ClipTrackUIState state) {
        return false;
    }

    /**
     * Clear it.
     *
     * @return true when the cleared selection had backing elements, so the host must rebuild.
     *         Drawn markers need no rebuild — that is the point of drawing them.
     */
    public boolean clearSubSelection(ClipTrackUIState state) {
        return false;
    }

    /**
     * Whether the expanded box's child elements no longer match the data.
     *
     * <p>Polled per tick by the host, and <b>only for the expanded box</b> — the collapsed lane
     * draws itself from the model every frame and therefore can never be stale.
     *
     * <p>Takes the context, unlike Photon's, because our rows are <b>derived from the document</b>
     * rather than authored: an editor cannot count what it shows without asking the document what it
     * shows.
     */
    public boolean isBoxStale(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        return false;
    }

    /**
     * Copy this row's sub-selection to the editor's clipboard.
     *
     * <p>Photon's {@code copySubSelection}: the host asks the row that owns a selection before
     * falling back to anything of its own ({@code FXTimelineView:1739}).
     *
     * @return false when there is nothing selected here
     */
    public boolean copySubSelection(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        return false;
    }

    /**
     * Paste the clipboard into this row, <b>anchored at the playhead</b> — the earliest copied item
     * lands there and the rest keep their spacing, which is Photon's rule
     * ({@code pasteSubSelectionAt}) and the only one that makes copying two things worth doing.
     *
     * @return false when the clipboard holds nothing this row can take
     */
    public boolean pasteSubSelection(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        return false;
    }

    /** Entries appended to this row's menu and its lane's right-click-on-empty menu. */
    public void buildTrackMenu(TreeBuilder.Menu menu, ClipTimelineContext ctx, ClipTrack track,
                               ClipTrackUIState state) {
    }

    /** What the Inspector shows when the row itself is selected. Null leaves the Inspector alone. */
    @Nullable
    public IConfigurable trackConfigurator(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        return null;
    }

}
