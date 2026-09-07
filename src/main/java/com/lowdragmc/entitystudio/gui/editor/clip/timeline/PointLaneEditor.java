package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.DrawerHelper;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * A lane of <b>named points in time</b> — and, for a lane that has them, <b>windows</b> with a
 * draggable end — that can be selected, marquee-selected, dragged as a group and deleted: the
 * widget the Notifies lanes, the Sync Markers lane and the montage's Sections lane all are.
 *
 * <p><b>Copied from Photon's {@code SignalTrackEditor}</b>: structure, hit testing, drag
 * bookkeeping and undo shape all follow it. The end-handle drag is Photon's clip edge resize
 * ({@code AnimationTrackEditor.edgeMode} / {@code onClipDrag}, mode 2) applied to a drawn bar:
 * grab within {@code KEY_HIT_PX} of the end, snap the new end against everything but the bar
 * itself, never shorter than zero. ⚠️ A deliberate departure from Photon's "a thing with a size is
 * an element" rule: a window here shares one lane with points and has to take part in the same
 * multi-select, marquee, group drag and copy/paste — its only extra affordance is the end handle,
 * which is a distance hit like the point's own.
 *
 * <p>⚠️ <b>Points are drawn, not elements.</b> An earlier version made each notify a
 * {@code UIElement}; that is what cost it multi-select, marquee and group drag, and gave it a marker
 * that could not be clicked on the frame a rebuild happened, because it had not been laid out yet.
 * Photon says so in one line: <i>"signals are drawn each frame, not built elements → no rebuild
 * needed"</i>. The consequence for tests is that a scenario has to ask the model what is selected
 * rather than count elements — see {@link #selectionOf}.
 *
 * <h2>Why this is a base class rather than two files</h2>
 *
 * <p>Because it was two files for about an hour, and this project has already paid once for two
 * copies of one composition. Everything below is lane mechanics — pixels, hit radii, drag anchors,
 * marquee rectangles, undo snapshots — and none of it knows or cares whether the point it is moving
 * makes something happen when the playhead crosses it. That difference lives entirely in the
 * handful of abstract methods, and it is the only difference there is.
 *
 * @param <T> the document's point type — {@link ClipDocument.Notify}, {@link ClipDocument.Marker}
 *            or {@code MontageDocument.Section}
 */
public abstract class PointLaneEditor<T> extends ClipTrackEditor {

    protected static final int TICK_LINE = 0x66FFFFFF;
    protected static final int TICK_LINE_SELECTED = 0xFFFFFFFF;
    protected static final int POINT_SELECTED = 0xFFFFFFFF;

    /** Everything a lane of draggable points has to remember between frames. */
    public static class PointUIState<T> extends ClipTrackUIState {
        /** Selected points, by identity: an index would move under a drag that re-sorts the list. */
        final Set<T> selected = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        boolean explicitSelection;
        // marquee
        boolean marquee;
        boolean marqueeAdditive;
        float mX0;
        float mY0;
        float mX1;
        float mY1;
        // group drag (time only)
        boolean dragging;
        @Nullable
        T dragAnchor;
        float grabOffset;
        final Map<T, Float> dragOrigins = new HashMap<>();
        @Nullable
        Object dragSnapshot;
        // end-handle drag (a window's duration)
        @Nullable
        T resizing;
    }

    @Override
    public PointUIState<T> createState() {
        return new PointUIState<>();
    }

    // ---- what a concrete lane has to say ------------------------------------------------------

    /** The points on this lane, in time order. */
    protected abstract List<T> points(ClipTimelineContext ctx, ClipTrack track);

    protected abstract float timeOf(T point);

    /** How long the point's window is; zero for a point with none. A lane of pure points never overrides. */
    protected float durationOf(T point) {
        return 0f;
    }

    /** Sets a window's length — the far end of an end-handle drag. Only a lane with windows overrides. */
    protected void resizePoint(TimelineDocument document, T point, float duration) {
    }

    /** Extra entries for the lane's right-click menu — lane management, for a lane that has any. */
    protected void extendLaneMenu(TreeBuilder.Menu menu, ClipTimelineContext ctx, ClipTrack track,
                                  ClipTrackUIState state) {
    }

    /** Shown beside the point while Ctrl is held, and as the first tooltip line. */
    protected abstract String labelOf(T point);

    /**
     * What a copy remembers and a paste puts back — the point's <b>name</b>.
     *
     * <p>Separate from {@link #labelOf} because a lane may draw more than the name: the section
     * lane draws "Intro &gt; Loop", and pasting that back through {@link #relabel} would create a
     * section literally called {@code Intro > Loop}, which then appears in every Next Section
     * dropdown and is written to the file.
     */
    protected String copyLabelOf(T point) {
        return labelOf(point);
    }

    /** Whether the label is drawn without Ctrl — a lane whose points are known by name, like sections. */
    protected boolean alwaysLabelled() {
        return false;
    }

    protected abstract T addPoint(TimelineDocument document, ClipTrack track, float time);

    protected abstract void movePoint(TimelineDocument document, T point, float time);

    protected abstract void removePoint(TimelineDocument document, T point);

    /** The colour of an unselected point. */
    protected abstract int pointColour(ClipTimelineContext ctx, T point);

    /** The whole list, captured for undo. Opaque here; only {@link #restore} reads it. */
    protected abstract Object snapshot(TimelineDocument document);

    protected abstract void restore(TimelineDocument document, Object snapshot);

    /** Whether two snapshots put every point at the same time — "was that a drag or a click". */
    protected abstract boolean sameTimes(Object a, Object b);

    /**
     * A restore on the way through History. ⚠️ Not {@link #restore} alone: the restore rebuilds
     * the points from the snapshot, so the row's selection and the Details pane are holding
     * objects the document no longer contains — and a rename typed into the pane would rewrite
     * the live points' links from a name that is not on screen. Dropped first, then the panels
     * told, the same order {@code SlotTrackEditor.restore} keeps.
     */
    private void undoRestore(ClipTimelineContext ctx, TimelineDocument document, Object snapshot) {
        restore(document, snapshot);
        ctx.dropSelections();
        ctx.state().notifyReloaded();
        ctx.requestRebuild();
    }

    /**
     * One edit made from a Details row: refused while the document is read only, and one history
     * entry when it changed anything — the document's version says whether it did, since every
     * setter leaves the version alone when the value is the one it had.
     */
    protected final void edit(ClipTimelineContext ctx, String key, Runnable mutation) {
        if (!ctx.writable()) {
            return;
        }
        TimelineDocument document = ctx.state().timelineDocument();
        Object before = snapshot(document);
        int version = document.version();
        mutation.run();
        if (document.version() == version) {
            return;
        }
        Object after = snapshot(document);
        ctx.pushApplied(key, () -> undoRestore(ctx, document, after), () -> undoRestore(ctx, document, before));
        ctx.refreshPreview();
    }

    /** The Details rows for exactly one selected point. */
    protected abstract void inspectOne(ClipTimelineContext ctx, ClipTrack track, T point,
                                       com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup group);

    /** Element id prefix and history/menu keys, so the two lanes stay individually addressable. */
    protected abstract String laneId();

    protected abstract String headerId();

    protected abstract String addKey();

    protected abstract String removeKey();

    protected abstract String moveKey();

    /** History label for an end-handle drag. Only meaningful for a lane with windows. */
    protected String resizeKey() {
        return moveKey();
    }

    protected abstract String menuAddKey();

    /** The tooltip's second line: "at 0.250". */
    protected abstract String atKey();

    // ---- header --------------------------------------------------------------------------------

    @Override
    public UIElement buildHeaderContent(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        return labelHeader(headerId(), "es-clip-track-notify", track.displayName(),
                ColorPattern.LIGHT_GRAY.color);
    }

    // ---- lane ----------------------------------------------------------------------------------

    @Override
    @SuppressWarnings("unchecked")
    public UIElement buildLane(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        PointUIState<T> st = (PointUIState<T>) state;
        // ⚠️ The marquee is NOT drawn here — the host draws it over the whole lane column. An
        // overlay texture escapes its own element's overflow scissor, so a rectangle dragged past
        // the bottom of this lane spilled out and was painted over by the rows below it. See
        // ClipTimelineContext.setMarquee.
        UIElement lane = laneShell(ctx, track, laneId(),
                (graphics, x, y, w, h) -> drawPoints(ctx, graphics, track, st, x, y, w, h));
        lane.addEventListener(UIEvents.HOVER_TOOLTIPS, e -> onHoverTooltips(ctx, track, lane, e));
        lane.addEventListener(UIEvents.MOUSE_DOWN, e -> onMouseDown(ctx, track, st, e));
        lane.addEventListener(UIEvents.DOUBLE_CLICK, e -> onDoubleClick(ctx, track, st, e));
        lane.addEventListener(UIEvents.DRAG_SOURCE_UPDATE, e -> {
            if (st.marquee) {
                st.mX1 = e.x;
                st.mY1 = e.y;
                ctx.setMarquee(st.mX0, st.mY0, st.mX1, st.mY1);
            } else if (st.resizing != null) {
                updateResize(ctx, st, e);
            } else if (st.dragging) {
                updateDrag(ctx, st, e);
            }
        });
        lane.addEventListener(UIEvents.DRAG_END, e -> {
            if (st.marquee) {
                finishMarquee(ctx, track, st);
            } else if (st.resizing != null) {
                endResize(ctx, st);
            } else if (st.dragging) {
                endDrag(ctx, track, st);
            }
        });
        return lane;
    }

    // ---- drawing -------------------------------------------------------------------------------

    /**
     * A 1px vertical tick plus a 5×5 square — exactly Photon's signal marker.
     *
     * <p>All {@code drawSolidRect}: a 1-pixel rectangle is one pixel wide at any GUI scale, whereas
     * {@code drawLines} with a width of 1 is a quad that lands across two pixel rows as often as
     * one. That is the whole of "线好粗".
     */
    private void drawPoints(ClipTimelineContext ctx, GuiGraphics graphics, ClipTrack track,
                            PointUIState<T> st, float x, float y, float width, float height) {
        boolean ctrl = Screen.hasControlDown();
        float cy = y + height / 2f;
        for (T point : points(ctx, track)) {
            float sx = ctx.timeToScreenX(timeOf(point));
            float duration = durationOf(point);
            float ex = duration > 0f ? ctx.timeToScreenX(timeOf(point) + duration) : sx;
            if (ex < x - 4 || sx > x + width + 4) {
                continue;
            }
            boolean selected = st.selected.contains(point);
            int colour = selected ? POINT_SELECTED : pointColour(ctx, point);
            if (duration > 0f) {
                // the window: a bar the marker's colour at a third of its alpha, and an end tick
                // an author can grab — Unreal draws a state notify the same way, as a filled span
                // with its name at the start and a handle at the end
                DrawerHelper.drawSolidRect(graphics, sx, cy - 3, Math.max(1f, ex - sx), 6,
                        (colour & 0x00FFFFFF) | 0x55000000);
                DrawerHelper.drawSolidRect(graphics, ex - 0.5f, y + 3, 1, height - 6,
                        selected ? TICK_LINE_SELECTED : TICK_LINE);
            }
            DrawerHelper.drawSolidRect(graphics, sx - 0.5f, y + 2, 1, height - 4,
                    selected ? TICK_LINE_SELECTED : TICK_LINE);
            DrawerHelper.drawSolidRect(graphics, sx - 2.5f, cy - 2.5f, 5, 5, colour);
            if (ctrl || alwaysLabelled()) {
                DrawerHelper.drawText(graphics, labelOf(point), sx + 4, cy - 4, 1f, ColorPattern.WHITE.color);
            }
        }
    }

    /**
     * The hovered point's name and time, through LDLib2's own tooltip layer.
     *
     * <p>⚠️ <b>Not drawn by hand in the overlay.</b> Photon draws its signal tooltip that way
     * ({@code SignalTrackEditor.drawSignalTooltip}) and it has two faults this inherited verbatim.
     * An overlay is painted by the element itself, so anything drawn later — the rows below, a
     * floating panel — covers it. And an {@code overlayTexture} callback runs <b>every frame with
     * the current cursor position whether or not the cursor is anywhere near this element</b>, so a
     * hit test on x alone lit the tooltip from the far side of the editor. {@code HOVER_TOOLTIPS}
     * fires only while this lane is the hovered element, which fixes the second by construction and
     * hands the text to the tooltip layer, which fixes the first.
     */
    private void onHoverTooltips(ClipTimelineContext ctx, ClipTrack track, UIElement lane, UIEvent event) {
        var ui = lane.getModularUI();
        if (ui == null) {
            return;
        }
        T hit = hitPoint(ctx, track, ui.getLastMouseX());
        if (hit == null) {
            hit = hitEnd(ctx, track, ui.getLastMouseX());
        }
        if (hit == null) {
            return;
        }
        event.hoverTooltips = new com.lowdragmc.lowdraglib2.gui.ui.event.HoverTooltips(
                List.of(Component.literal(labelOf(hit)),
                        Component.translatable(atKey(), String.format(Locale.ROOT, "%.3f", timeOf(hit)))),
                null, null, null);
    }

    /** The point within {@link ClipTimelineContext#KEY_HIT_PX} of the cursor's x. */
    @Nullable
    protected T hitPoint(ClipTimelineContext ctx, ClipTrack track, float mouseX) {
        T best = null;
        float bestDist = ClipTimelineContext.KEY_HIT_PX + 1;
        for (T point : points(ctx, track)) {
            float d = Math.abs(mouseX - ctx.timeToScreenX(timeOf(point)));
            if (d < bestDist) {
                bestDist = d;
                best = point;
            }
        }
        return best;
    }

    /** The window whose <b>end</b> is within {@link ClipTimelineContext#KEY_HIT_PX} of the cursor's x. */
    @Nullable
    protected T hitEnd(ClipTimelineContext ctx, ClipTrack track, float mouseX) {
        T best = null;
        float bestDist = ClipTimelineContext.KEY_HIT_PX + 1;
        for (T point : points(ctx, track)) {
            float duration = durationOf(point);
            if (duration <= 0f) {
                continue;
            }
            float d = Math.abs(mouseX - ctx.timeToScreenX(timeOf(point) + duration));
            if (d < bestDist) {
                bestDist = d;
                best = point;
            }
        }
        return best;
    }

    // ---- interaction ---------------------------------------------------------------------------

    private void onMouseDown(ClipTimelineContext ctx, ClipTrack track, PointUIState<T> st, UIEvent e) {
        if (e.button == 1) {
            if (!ctx.writable()) {
                return;
            }
            T hit = hitPoint(ctx, track, e.x);
            TreeBuilder.Menu menu = TreeBuilder.Menu.start();
            if (hit != null) {
                selectOnly(ctx, track, st, hit);
                hitMenuEntries(menu, ctx, track, st, hit);
            } else {
                float at = ctx.snapKeyTime(ctx.xToTime(e.x), e.isCtrlDown());
                addMenuEntries(menu, ctx, track, st, at);
            }
            extendLaneMenu(menu, ctx, track, st);
            ctx.openMenu(e.x, e.y, menu);
            e.stopPropagation();
            return;
        }
        if (e.button != 0) {
            return;
        }
        T hit = hitPoint(ctx, track, e.x);
        if (hit == null && !e.isShiftDown() && !e.isCtrlDown()) {
            // the end of a window is grabbed before empty space is: it is the one handle a bar
            // has that a point does not, and it lives where a marquee would otherwise start
            T end = hitEnd(ctx, track, e.x);
            if (end != null) {
                selectOnly(ctx, track, st, end);
                if (ctx.writable()) {
                    beginResize(ctx, st, end);
                    e.currentElement.startDrag(null, null);
                }
                e.stopPropagation();
                return;
            }
        }
        if (hit != null) {
            if (e.isShiftDown() || e.isCtrlDown()) {
                // toggle membership, no drag — and every other row keeps its own: this is how a
                // selection comes to span tracks, as Persona's does
                ctx.setActiveTrack(track);
                if (!st.selected.remove(hit)) {
                    st.selected.add(hit);
                }
                st.explicitSelection = !st.selected.isEmpty();
                ctx.inspectSelection();
                e.stopPropagation();
                return;
            }
            if (!st.selected.contains(hit)) {
                // a plain click on something new: the timeline's ONE selection is replaced, on
                // every row — a section, a segment or a notify on another track lets go
                ctx.selectItemIn(track);
                st.selected.clear();
                st.selected.add(hit);
            } else {
                // a plain click inside the selection keeps it whole (it may span rows): the drag
                // that follows moves all of it
                ctx.setActiveTrack(track);
            }
            st.explicitSelection = true;
            ctx.inspectSelection();
            if (!ctx.writable()) {
                // selecting a read-only clip's point is fine; moving it is not, and it must not
                // half-work — the document would change and only Save would refuse
                e.stopPropagation();
                return;
            }
            beginDrag(ctx, st, hit, e);
            e.currentElement.startDrag(null, null);
            e.stopPropagation();
        } else {
            ctx.setActiveTrack(track);
            st.marquee = true;
            st.marqueeAdditive = e.isShiftDown() || e.isCtrlDown();
            st.mX0 = e.x;
            st.mX1 = e.x;
            st.mY0 = e.y;
            st.mY1 = e.y;
            e.currentElement.startDrag(null, null);
            e.stopPropagation();
        }
    }

    /** Double-clicking empty lane space adds a point there — Photon's discovery path. */
    private void onDoubleClick(ClipTimelineContext ctx, ClipTrack track, PointUIState<T> st, UIEvent e) {
        if (!ctx.writable() || hitPoint(ctx, track, e.x) != null || hitEnd(ctx, track, e.x) != null) {
            return;
        }
        addAt(ctx, track, st, ctx.snapKeyTime(ctx.xToTime(e.x), e.isCtrlDown()));
        e.stopPropagation();
    }

    private void selectOnly(ClipTimelineContext ctx, ClipTrack track, PointUIState<T> st, T point) {
        ctx.selectItemIn(track);
        st.selected.clear();
        st.selected.add(point);
        st.explicitSelection = true;
        ctx.inspectSelection();
    }

    /**
     * This row's selection <b>and its sibling rows'</b> — the rows this same editor serves, which
     * share one document list (every notify track, whatever their number, is one notify list).
     * A drag moves all of it and Delete takes all of it, which is what a selection spanning
     * tracks means in Persona.
     */
    @SuppressWarnings("unchecked")
    private List<T> selectedAcrossSiblings(ClipTimelineContext ctx) {
        List<T> all = new java.util.ArrayList<>();
        for (ClipTrack row : ctx.rows()) {
            if (row.editor() == this) {
                all.addAll(((PointUIState<T>) ctx.stateOf(row)).selected);
            }
        }
        return all;
    }

    @SuppressWarnings("unchecked")
    private void clearSiblingSelections(ClipTimelineContext ctx) {
        for (ClipTrack row : ctx.rows()) {
            if (row.editor() == this) {
                PointUIState<T> sibling = (PointUIState<T>) ctx.stateOf(row);
                sibling.selected.clear();
                sibling.explicitSelection = false;
            }
        }
    }

    // ---- the timeline-wide selection: what the host asks of every row ----------------------------

    @Override
    @SuppressWarnings("unchecked")
    public boolean selectInRange(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state,
                                 float x0, float x1, boolean additive) {
        PointUIState<T> st = (PointUIState<T>) state;
        if (!additive) {
            st.selected.clear();
        }
        for (T point : points(ctx, track)) {
            float sx = ctx.timeToScreenX(timeOf(point));
            if (sx >= x0 && sx <= x1) {
                st.selected.add(point);
            }
        }
        st.explicitSelection = !st.selected.isEmpty();
        return false;   // drawn, not built
    }

    @Override
    public int subSelectionCount(ClipTrackUIState state) {
        return ((PointUIState<?>) state).selected.size();
    }

    @Override
    @SuppressWarnings("unchecked")
    public void inspectSubSelection(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        inspect(ctx, track, (PointUIState<T>) state);
    }

    // ---- drag ----------------------------------------------------------------------------------

    private void beginDrag(ClipTimelineContext ctx, PointUIState<T> st, T anchor, UIEvent e) {
        st.dragging = true;
        st.dragAnchor = anchor;
        st.grabOffset = ctx.xToTime(e.x) - timeOf(anchor);
        st.dragOrigins.clear();
        // the whole selection, across every track of this kind: dragging one of five moves five
        for (T point : selectedAcrossSiblings(ctx)) {
            st.dragOrigins.put(point, timeOf(point));
        }
        st.dragSnapshot = snapshot(ctx.state().timelineDocument());
        ctx.beginScrub();
    }

    /**
     * Moves the <b>whole selection</b> by the anchor's delta, clamped so the earliest stays at or
     * after zero. Selecting five and dragging one has to move five.
     */
    private void updateDrag(ClipTimelineContext ctx, PointUIState<T> st, UIEvent e) {
        T anchor = st.dragAnchor;
        Float anchorOrigin = anchor == null ? null : st.dragOrigins.get(anchor);
        if (anchorOrigin == null) {
            return;
        }
        // ⚠️ the whole moving selection is excluded: every one of their times is a candidate, and
        // the anchor's is under the cursor, so a point would otherwise snap to itself and stick
        float target = ctx.snapKeyTime(ctx.xToTime(e.x) - st.grabOffset, e.isCtrlDown(),
                st.dragOrigins.keySet());
        float delta = target - anchorOrigin;
        float earliest = Float.MAX_VALUE;
        for (float origin : st.dragOrigins.values()) {
            earliest = Math.min(earliest, origin);
        }
        if (earliest + delta < 0f) {
            delta = -earliest;
        }
        for (var entry : st.dragOrigins.entrySet()) {
            movePoint(ctx.state().timelineDocument(), entry.getKey(), Math.max(0f, entry.getValue() + delta));
        }
        ctx.refreshPreview();
        e.stopPropagation();
    }

    private void endDrag(ClipTimelineContext ctx, ClipTrack track, PointUIState<T> st) {
        T anchor = st.dragAnchor;
        st.dragging = false;
        st.dragAnchor = null;
        st.dragOrigins.clear();
        Object before = st.dragSnapshot;
        st.dragSnapshot = null;
        ctx.endScrub();
        if (before == null) {
            return;
        }
        TimelineDocument document = ctx.state().timelineDocument();
        Object after = snapshot(document);
        if (sameTimes(before, after)) {
            // a click, not a drag — no history entry. And Persona's mouse-up rule
            // (SAnimNotifyTrack::OnMouseButtonUp, SAnimNotifyPanel.cpp:1420-1440): the press kept a
            // selected point's whole group so that a drag could move it; released without one, a
            // plain click means this point alone, whatever else — on any row — was selected with it
            if (anchor != null && totalSelected(ctx) > 1) {
                selectOnly(ctx, track, st, anchor);
            }
            return;
        }
        ctx.pushApplied(moveKey(), () -> undoRestore(ctx, document, after), () -> undoRestore(ctx, document, before));
    }

    /** Everything selected on the whole timeline, of every kind. */
    private static int totalSelected(ClipTimelineContext ctx) {
        int total = 0;
        for (ClipTrack row : ctx.rows()) {
            total += row.editor().subSelectionCount(ctx.stateOf(row));
        }
        return total;
    }

    // ---- end-handle drag (a window's duration) ------------------------------------------------

    private void beginResize(ClipTimelineContext ctx, PointUIState<T> st, T point) {
        st.resizing = point;
        st.dragSnapshot = snapshot(ctx.state().timelineDocument());
        ctx.beginScrub();
    }

    /**
     * Moves the window's end to the cursor — Photon's resize-end ({@code onClipDrag}, mode 2):
     * the start stays, the new end snaps against everything but this window's own edges, and the
     * length never goes below zero, where a window becomes a point again.
     */
    private void updateResize(ClipTimelineContext ctx, PointUIState<T> st, UIEvent e) {
        T point = st.resizing;
        if (point == null) {
            return;
        }
        float end = ctx.snapKeyTime(ctx.xToTime(e.x), e.isCtrlDown(), Set.of(point));
        resizePoint(ctx.state().timelineDocument(), point, Math.max(0f, end - timeOf(point)));
        ctx.refreshPreview();
        e.stopPropagation();
    }

    private void endResize(ClipTimelineContext ctx, PointUIState<T> st) {
        st.resizing = null;
        Object before = st.dragSnapshot;
        st.dragSnapshot = null;
        ctx.endScrub();
        if (before == null) {
            return;
        }
        TimelineDocument document = ctx.state().timelineDocument();
        Object after = snapshot(document);
        if (sameTimes(before, after)) {
            return;   // grabbed and let go
        }
        ctx.pushApplied(resizeKey(), () -> undoRestore(ctx, document, after), () -> undoRestore(ctx, document, before));
    }

    private void finishMarquee(ClipTimelineContext ctx, ClipTrack track, PointUIState<T> st) {
        st.marquee = false;
        ctx.clearMarquee();
        float x0 = Math.min(st.mX0, st.mX1);
        float x1 = Math.max(st.mX0, st.mX1);
        if (x1 - x0 < 3 && Math.abs(st.mY1 - st.mY0) < 3) {
            // a click on empty space: clear and select the row itself
            if (!st.marqueeAdditive) {
                st.selected.clear();
                st.explicitSelection = false;
                ctx.selectTrack(track);
            }
            return;
        }
        // every row the rectangle crossed selects what lies in it — not only the row it started
        // in, which is the difference between a box select and a per-lane one
        ctx.marqueeSelect(st.mX0, st.mY0, st.mX1, st.mY1, st.marqueeAdditive);
    }

    // ---- mutations -----------------------------------------------------------------------------

    /** Adds a point and selects it. Public because the group header owns an add button too. */
    @SuppressWarnings("unchecked")
    public void addAt(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state, float time) {
        PointUIState<T> st = (PointUIState<T>) state;
        TimelineDocument document = ctx.state().timelineDocument();
        Object before = snapshot(document);
        T created = addPoint(document, track, Math.max(0f, time));
        Object after = snapshot(document);
        ctx.pushApplied(addKey(), () -> undoRestore(ctx, document, after), () -> undoRestore(ctx, document, before));
        ctx.selectItemIn(track);
        st.selected.clear();
        st.selected.add(created);
        st.explicitSelection = true;
        ctx.inspectSelection();
        ctx.refreshPreview();
    }

    /** Removes the selection — this row's and its siblings' — as one history entry. */
    private void removeSelected(ClipTimelineContext ctx, PointUIState<T> st) {
        List<T> doomed = selectedAcrossSiblings(ctx);
        if (!ctx.writable() || doomed.isEmpty()) {
            return;
        }
        TimelineDocument document = ctx.state().timelineDocument();
        Object before = snapshot(document);
        for (T point : doomed) {
            removePoint(document, point);
        }
        clearSiblingSelections(ctx);
        Object after = snapshot(document);
        ctx.pushApplied(removeKey(), () -> undoRestore(ctx, document, after), () -> undoRestore(ctx, document, before));
        ctx.clearInspection();
        ctx.refreshPreview();
    }

    @Override
    @SuppressWarnings("unchecked")
    public boolean deleteSelection(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        PointUIState<T> st = (PointUIState<T>) state;
        if (st.selected.isEmpty() && selectedAcrossSiblings(ctx).isEmpty()) {
            return false;
        }
        removeSelected(ctx, st);
        return true;
    }

    @Override
    public boolean hasSubSelection(ClipTrackUIState state) {
        return ((PointUIState<?>) state).explicitSelection;
    }

    @Override
    public boolean clearSubSelection(ClipTrackUIState state) {
        PointUIState<?> st = (PointUIState<?>) state;
        st.selected.clear();
        st.explicitSelection = false;
        return false;   // points are drawn, so nothing has to be rebuilt
    }

    // ---- copy / paste --------------------------------------------------------------------------

    /**
     * One copied point: what it is, and how far it sat after the earliest one copied with it.
     *
     * <p>⚠️ Offsets rather than absolute times, which is what makes pasting two markers a quarter of
     * a second apart give you two markers a quarter of a second apart wherever you put them. Storing
     * absolute times and adding a delta at paste is the same arithmetic done later and one place
     * more to get it wrong.
     */
    protected record Copied(float offset, String label, @Nullable net.minecraft.nbt.CompoundTag extra) {
    }

    /**
     * ⚠️ <b>Static, and shared by every lane of every open clip.</b> That is deliberate: copying a
     * footstep out of one clip and pasting it into another is the reason an author reaches for
     * Ctrl+C at all, and a per-tab clipboard would silently make the useful case the broken one.
     *
     * <p>Keyed by the concrete editor, so a marker cannot be pasted into the notify lane — the two
     * look identical on screen and mean entirely different things, and a paste that silently
     * converted one into the other would be worse than one that does nothing.
     */
    private static final Map<Class<?>, List<Copied>> CLIPBOARD = new HashMap<>();

    /** What a subclass wants remembered beyond name and time; null for a lane with nothing else. */
    @Nullable
    protected net.minecraft.nbt.CompoundTag extraOf(T point) {
        return null;
    }

    /** Puts back what {@link #extraOf} saved, on a point that has just been added. */
    protected void applyExtra(TimelineDocument document, T point, @Nullable net.minecraft.nbt.CompoundTag extra) {
    }

    /** Renames a freshly pasted point to the label it was copied under. */
    protected abstract void relabel(TimelineDocument document, T point, String label);

    @Override
    @SuppressWarnings("unchecked")
    public boolean copySubSelection(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        PointUIState<T> st = (PointUIState<T>) state;
        if (st.selected.isEmpty()) {
            return false;
        }
        float earliest = Float.MAX_VALUE;
        for (T point : st.selected) {
            earliest = Math.min(earliest, timeOf(point));
        }
        List<Copied> copied = new java.util.ArrayList<>();
        for (T point : st.selected) {
            copied.add(new Copied(timeOf(point) - earliest, copyLabelOf(point), extraOf(point)));
        }
        copied.sort(java.util.Comparator.comparingDouble(Copied::offset));
        CLIPBOARD.put(getClass(), copied);
        return true;
    }

    @Override
    @SuppressWarnings("unchecked")
    public boolean pasteSubSelection(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        List<Copied> copied = CLIPBOARD.get(getClass());
        if (copied == null || copied.isEmpty() || !ctx.writable()) {
            return false;
        }
        PointUIState<T> st = (PointUIState<T>) state;
        TimelineDocument document = ctx.state().timelineDocument();
        Object before = snapshot(document);
        float at = Math.max(0f, ctx.playhead());
        ctx.selectItemIn(track);
        st.selected.clear();
        for (Copied entry : copied) {
            T created = addPoint(document, track, at + entry.offset());
            relabel(document, created, entry.label());
            applyExtra(document, created, entry.extra());
            st.selected.add(created);
        }
        st.explicitSelection = true;
        Object after = snapshot(document);
        // ⚠️ ONE history entry for the whole paste. addPoint pushes nothing itself — that is
        // addAt's job, and this deliberately does not call addAt: pasting three markers has to
        // undo as one action, not three.
        ctx.pushApplied(addKey(), () -> undoRestore(ctx, document, after), () -> undoRestore(ctx, document, before));
        ctx.inspectSelection();
        ctx.refreshPreview();
        return true;
    }

    // ---- inspector -----------------------------------------------------------------------------

    /**
     * Pushes the selected point's own fields into the Details pane.
     *
     * <p>Photon's {@code inspectSignal}: whoever selects something says what to show. Before this
     * the pane read a global selection object, which meant it could only ever show one kind of
     * thing and every row kind had to agree on what "selected" meant.
     */
    private void inspect(ClipTimelineContext ctx, ClipTrack track, PointUIState<T> st) {
        if (st.selected.size() != 1) {
            ctx.clearInspection();
            return;
        }
        T point = st.selected.iterator().next();
        ctx.inspectProperty(track, IConfigurable.create(group -> inspectOne(ctx, track, point, group)));
    }

    // ---- menu / extent -------------------------------------------------------------------------

    @Override
    public void buildTrackMenu(TreeBuilder.Menu menu, ClipTimelineContext ctx, ClipTrack track,
                               ClipTrackUIState state) {
        if (!ctx.writable()) {
            return;
        }
        float at = ctx.snapKeyTime(ctx.playhead(), false);
        addMenuEntries(menu, ctx, track, state, at);
        extendLaneMenu(menu, ctx, track, state);
    }

    /** The entries of a right-click <b>on a point</b> — Delete by default; the point is already selected. */
    @SuppressWarnings("unchecked")
    protected void hitMenuEntries(TreeBuilder.Menu menu, ClipTimelineContext ctx, ClipTrack track,
                                  ClipTrackUIState state, T hit) {
        menu.leaf("es.clip.menu.delete", () -> removeSelected(ctx, (PointUIState<T>) state));
    }

    /**
     * The "add here" entries of a lane's menu — one leaf by default; a lane whose points come in
     * kinds (the notify lane) puts submenus here instead.
     *
     * @param at the time the entries add at, already snapped
     */
    protected void addMenuEntries(TreeBuilder.Menu menu, ClipTimelineContext ctx, ClipTrack track,
                                  ClipTrackUIState state, float at) {
        menu.leaf(Component.translatable(menuAddKey(), String.format(Locale.ROOT, "%.3fs", at)),
                () -> addAt(ctx, track, state, at));
    }

    @Override
    public float contentEnd(ClipTimelineContext ctx, ClipTrack track) {
        float end = 0f;
        for (T point : points(ctx, track)) {
            end = Math.max(end, timeOf(point) + durationOf(point));
        }
        return end;
    }

    // ---- test hooks ----------------------------------------------------------------------------

    /**
     * What this lane has selected — <b>the</b> way a scenario can ask, because the points are drawn.
     *
     * <p>An earlier version's tests counted marker <i>elements</i>, which is exactly what a test can
     * do when point markers are elements, and exactly what made "is it selected" answerable by
     * looking at the tree. Drawing them is the right call for the editor and it means a test has to
     * ask the model instead. This is that seam, and it is the only reason it is public.
     */
    @SuppressWarnings("unchecked")
    public static <P> Set<P> selectionOf(ClipTrackUIState state) {
        return ((PointUIState<P>) state).selected;
    }
}
