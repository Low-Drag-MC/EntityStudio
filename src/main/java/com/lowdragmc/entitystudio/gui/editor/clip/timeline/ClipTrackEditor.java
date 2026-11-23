package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.DrawerHelper;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Draws and drives one kind of timeline row.
 *
 * <p>Photon's {@code TrackEditor}, method for method. The shape is copied rather than designed: the
 * first version invented its own (a {@code rowHeight} scheme in place of
 * {@code buildExpandedLeft/Right}, a shared base class Photon does not have, selection in a global
 * state object) and every one of those "simpler" deviations cost a feature. Anything here that
 * differs from Photon's is a deliberate, stated difference.
 *
 * <p>Stateless singleton. Everything mutable lives in the {@link ClipTrackUIState} the host hands
 * back, which each editor subclasses for its own selection and drag bookkeeping.
 *
 * <p>Anything an author grabs — a notify, a window, a section, a marker, a keyframe in an expanded
 * curve box — is an element, absolutely positioned in its lane and repositioned through
 * {@link ClipTimelineContext#registerLaneItem} on zoom, pan and drag, so a drag never rebuilds the
 * thing under the mouse ({@link PointLaneEditor}). A window is Photon's clip: its two ends change
 * its length and its body moves it. The one drawn thing left is a slot's block
 * ({@code SlotTrackEditor}), whose only affordance is a move.
 *
 * <p>Point markers were once drawn and hit-tested by distance (Photon's {@code SignalTrackEditor}
 * rule), which made the middle of a window nothing at all — a press there cleared the selection.
 * Selection, marquee and group drag do not depend on the choice: the selection lives in each row's
 * state and the marquee starts on the lane's empty space.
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

    /**
     * The header row nearly every editor starts from: a full-height flex row holding one label.
     *
     * <p>Anything after the label — a value readout, an add button — is the editor's own and is
     * added to the row this returns.
     */
    protected static UIElement labelHeader(String id, String styleClass, Component text, int textColor) {
        return labelHeader(id, styleClass, label -> label.setValue(text), textColor);
    }

    /** As the other, with a name read again each time it is shown, for one the row's state decides. */
    protected static UIElement labelHeader(String id, String styleClass, Supplier<Component> text, int textColor) {
        return labelHeader(id, styleClass, label -> label.bindDataSource(SupplierDataSource.of(text)), textColor);
    }

    private static UIElement labelHeader(String id, String styleClass, Consumer<Label> text, int textColor) {
        UIElement row = new UIElement();
        row.setId(id);
        row.addClass(styleClass);
        row.layout(l -> {
            l.flex(1);
            l.heightPercent(100);
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(2);
        });
        Label label = new Label();
        text.accept(label);
        label.textStyle(style -> style.textColor(textColor));
        ClipTimelineContext.styleLabel(label);
        label.layout(l -> l.flex(1).heightPercent(100));
        row.addChild(label);
        return row;
    }

    /** Optional trailing header controls, inserted before the host's own. */
    @Nullable
    public UIElement buildHeaderControls(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        return null;
    }

    /** The collapsed lane: one row high, its content drawn, its interactions its own. */
    public abstract UIElement buildLane(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state);

    /** What a lane paints inside its own background, over the fill and under the playhead. */
    @FunctionalInterface
    protected interface LaneContent {
        void draw(GuiGraphics graphics, float x, float y, float width, float height);
    }

    /**
     * The shell every collapsed lane is: one row high, its own fill, the selection tint, the row's
     * drawing, the playhead on top, and the timeline's shared wheel ({@link ClipTimelineContext#wheel}).
     * The listeners that make a lane do something are the editor's and go on the element this returns.
     *
     * <p>The content is drawn in the background, not the overlay: an overlay texture paints over
     * every child element and escapes the element's own overflow scissor, so a grid drawn there is
     * drawn on top of the keyframes, and a marquee drawn there spills past the lane's bottom edge.
     * Only the playhead belongs on top.
     */
    protected static UIElement laneShell(ClipTimelineContext ctx, ClipTrack track, String id, LaneContent content) {
        UIElement lane = new UIElement();
        lane.setId(id);
        lane.addClass("es-clip-lane");
        lane.layout(l -> {
            l.widthPercent(100);
            l.height(ClipTimelineContext.ROW_HEIGHT);
        });
        lane.setOverflowVisible(false);
        lane.style(style -> style.backgroundTexture((graphics, mx, my, x, y, w, h, partialTick) -> {
                    DrawerHelper.drawSolidRect(graphics, x, y, w, h, ClipTimelineContext.LANE_BG);
                    if (ctx.isTrackSelected(track)) {
                        DrawerHelper.drawSolidRect(graphics, x, y, w, h, ClipTimelineContext.LANE_SELECTED);
                    }
                    content.draw(graphics, x, y, w, h);
                })
                .overlayTexture((graphics, mx, my, x, y, w, h, partialTick) -> ctx.drawPlayhead(graphics, x, y, w, h)));
        lane.addEventListener(UIEvents.MOUSE_WHEEL, ctx::wheel);
        return lane;
    }

    /** Whether this kind of row has an expanded panel at all (decides the expand toggle). */
    public boolean isExpandable() {
        return false;
    }

    /**
     * The expanded panel's header-side content, or null.
     *
     * <p>Expanding adds a second pair of rows, one in each column, not a taller row, as Photon's
     * {@code FXTimelineView} does. Both are the same height and shown together, so the two scrollers
     * stay aligned by construction. A single variable-height row was tried first, and left no left
     * panel to put a channel list in.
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
     * @return true when the host must rebuild to show the change. A point lane returns false: its
     *         items are elements, but each draws its selected look from the row's model every
     *         frame, so letting go of a selection changes no element's existence.
     */
    public boolean clearSubSelection(ClipTrackUIState state) {
        return false;
    }

    /**
     * How many items this row has selected — the timeline's one selection is the sum over its
     * rows, and the Details pane shows an item only when that sum is exactly one.
     */
    public int subSelectionCount(ClipTrackUIState state) {
        return hasSubSelection(state) ? 1 : 0;
    }

    /**
     * A marquee released over the lanes crossed this row: select what lies between the two
     * screen x's — Persona's box select takes every notify on every track it touches.
     *
     * @param additive keep what was selected (Shift / Ctrl held); otherwise start from nothing
     * @return true when the change needs a rebuild, as {@link #clearSubSelection}
     */
    public boolean selectInRange(
            ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state, float x0, float x1, boolean additive) {
        return false;
    }

    /** Pushes this row's one selected item into the Details pane; called only when it is the only one anywhere. */
    public void inspectSubSelection(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {}

    /**
     * Whether this row's child elements no longer match the data.
     *
     * <p>Polled per tick by the host. Two kinds of row answer it: an expanded curve box, whose
     * keyframe and tangent elements are built from the channel; and a point lane, whose notifies,
     * markers and sections are each an element too — {@link PointLaneEditor#isBoxStale} compares its
     * item set with the document's, so a point added, deleted or undone rebuilds while a drag (which
     * only moves what is already there) does not.
     *
     * <p>Takes the context, unlike Photon's, because our rows are derived from the document rather
     * than authored: an editor cannot count what it shows without asking the document.
     */
    public boolean isBoxStale(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        return false;
    }

    /**
     * Copy this row's sub-selection to the editor's clipboard.
     *
     * <p>Photon's {@code copySubSelection}: the host asks the row that owns a selection before
     * falling back to anything of its own.
     *
     * @return false when there is nothing selected here
     */
    public boolean copySubSelection(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        return false;
    }

    /**
     * Paste the clipboard into this row, anchored at the playhead: the earliest copied item lands
     * there and the rest keep their spacing — Photon's rule ({@code pasteSubSelectionAt}), and the
     * only one that makes copying two things worth doing.
     *
     * @return false when the clipboard holds nothing this row can take
     */
    public boolean pasteSubSelection(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        return false;
    }

    /** Entries appended to this row's menu and its lane's right-click-on-empty menu. */
    public void buildTrackMenu(
            TreeBuilder.Menu menu, ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {}

    /** What the Inspector shows when the row itself is selected. Null leaves the Inspector alone. */
    @Nullable
    public IConfigurable trackConfigurator(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        return null;
    }
}
