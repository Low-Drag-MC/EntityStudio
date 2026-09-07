package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.DrawerHelper;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import dev.vfyjxf.taffy.style.TaffyPosition;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTimelineContext.safeKey;

/**
 * A lane of <b>named points in time</b> — and, for a lane that has them, <b>windows</b> with two
 * draggable ends — that can be selected, marquee-selected, dragged as a group and deleted: the
 * widget the Notifies lanes, the Sync Markers lane and the montage's Sections lane all are.
 *
 * <p><b>Every point and every window is an element</b>, laid out absolutely in the lane and
 * repositioned through {@link ClipTimelineContext#registerLaneItem} — Photon's clip
 * ({@code ClipTrackEditor.createClipElement}), and Persona's {@code SAnimNotifyNode}. The rules are
 * theirs:
 *
 * <ul>
 *   <li>a window's two ends, {@link #EDGE_PX} wide, change its length — the left end moves the
 *       start with the end fixed, the right end the end with the start fixed
 *       ({@code SAnimNotifyNode::DurationHandleHitTest}); the body between them <b>selects and
 *       moves</b>; a point is all body;</li>
 *   <li>selection happens on mouse-down; Ctrl / Shift toggle membership and start no drag; a
 *       plain click inside a multi-selection keeps it whole for the drag and narrows to the one
 *       point on release (Persona's mouse-up rule);</li>
 *   <li>a box select starts on the lane's empty space only — an item stops the press — and takes
 *       every item whose extent it crosses, on every row it crosses;</li>
 *   <li>the right button on an item is the item's menu, on empty space the lane's "add here".</li>
 * </ul>
 *
 * <p>An earlier version drew the points instead and hit-tested them by distance from the cursor,
 * which made the middle of a window nothing at all: a press there fell through to the lane, became
 * an empty box select and cleared the selection. It was drawn because a first element version had
 * lost multi-select, marquee and group drag, and had a marker that could not be clicked on the
 * frame a rebuild made it. Those are answered here without giving the elements up: the selection
 * lives in the model ({@link PointUIState#selected}), the marquee is the lane's, a drag moves
 * every selected item by repositioning — never rebuilding — and the lane rebuilds itself only when
 * its item <b>set</b> changes ({@link #isBoxStale}), not on a drag.
 *
 * <h2>Why this is a base class rather than two files</h2>
 *
 * <p>Because it was two files for about an hour, and this project has already paid once for two
 * copies of one composition. Everything below is lane mechanics — pixels, grab zones, drag anchors,
 * marquee rectangles, undo snapshots — and none of it knows or cares whether the point it is moving
 * makes something happen when the playhead crosses it. That difference lives entirely in the
 * handful of abstract methods, and it is the only difference there is.
 *
 * @param <T> the document's point type — {@link ClipDocument.NotifyItem}, {@link ClipDocument.Marker}
 *            or {@code MontageDocument.Section}
 */
public abstract class PointLaneEditor<T> extends ClipTrackEditor {

    /** A point's 1px stem, dimmed until it is selected. */
    private static final int TICK_LINE = 0x66FFFFFF;
    /** Selected: the stem, the marker square and a window's border all go plain white. */
    private static final int SELECTED = 0xFFFFFFFF;
    /** A point marker's element: the 5px square with two pixels of grab either side. */
    public static final float POINT_WIDTH = 9f;
    /** Photon's {@code EDGE_PX}: pixels from a window's end that count as a resize grab. */
    public static final float EDGE_PX = 4f;
    /** A window is never narrower than this on screen, or it could not be grabbed at all. */
    private static final float MIN_WINDOW_WIDTH = 2f;

    private static final int DRAG_MOVE = 0;
    private static final int DRAG_LEFT = 1;
    private static final int DRAG_RIGHT = 2;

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
        // an end drag (a window's start or end)
        @Nullable
        T resizing;
        int resizeMode;
        float resizeFixedEnd;
        float resizeGrabOffset;
        /** The points the lane's elements were built for — a different set means a rebuild. */
        final Set<T> built = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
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

    /** Sets a window's length — the far end of an end drag. Only a lane with windows overrides. */
    protected void resizePoint(TimelineDocument document, T point, float duration) {
    }

    /** The shortest a window may be dragged to — what the document itself clamps at. */
    protected float minDuration() {
        return 0f;
    }

    /** Extra entries for the lane's right-click menu — lane management, for a lane that has any. */
    protected void extendLaneMenu(TreeBuilder.Menu menu, ClipTimelineContext ctx, ClipTrack track,
                                  ClipTrackUIState state) {
    }

    /** Inside a window; beside a point while Ctrl is held; the first tooltip line. */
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

    /** Whether a point's label is drawn without Ctrl — a lane whose points are known by name, like sections. */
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
     * Two lists of times (or of durations) compared pairwise — the whole of what every
     * {@link #sameTimes} does, once. A different length is a different set of points, which is a
     * change by definition.
     */
    protected static boolean sameFloats(List<Float> a, List<Float> b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            if (!a.get(i).equals(b.get(i))) {
                return false;
            }
        }
        return true;
    }

    /**
     * A restore on the way through History — <b>the only way a lane restores</b>, whatever the entry
     * is (a drag, an add, a paste, a track operation, an edit typed into the Details pane).
     *
     * <p>⚠️ Not {@link #restore} alone: the restore rebuilds the points from the snapshot, so the
     * row's selection and the Details pane are holding objects the document no longer contains — and
     * a rename typed into the pane would rewrite the live points' links from a name that is not on
     * screen. Dropped first, then the panels told, the same order {@code SlotTrackEditor.restore}
     * keeps. {@code dropSelections} clears the inspection itself, so nothing here does it twice.
     *
     * <p>The notify lane used to keep a second version of this that only cleared the inspection: the
     * <i>row's</i> identity-keyed selection survived the restore still holding the old items, and the
     * next Delete pushed a history entry for notifies the document had already let go of.
     */
    protected final void undoRestore(ClipTimelineContext ctx, TimelineDocument document, Object snapshot) {
        restore(document, snapshot);
        ctx.dropSelections();
        ctx.state().notifyReloaded();
        ctx.requestRebuild();
        ctx.refreshPreview();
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

    /** History label for an end drag. Only meaningful for a lane with windows. */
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

    /**
     * The lane: empty space that starts a box select, takes the "add here" menu and adds on a
     * double click — and one child element per point, which stop every press of their own.
     */
    @Override
    @SuppressWarnings("unchecked")
    public UIElement buildLane(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        PointUIState<T> st = (PointUIState<T>) state;
        // ⚠️ The marquee is NOT drawn here — the host draws it over the whole lane column. An
        // overlay texture escapes its own element's overflow scissor, so a rectangle dragged past
        // the bottom of this lane spilled out and was painted over by the rows below it. See
        // ClipTimelineContext.setMarquee.
        UIElement lane = laneShell(ctx, track, laneId(), (graphics, x, y, w, h) -> { });
        lane.addEventListener(UIEvents.MOUSE_DOWN, e -> onLaneMouseDown(ctx, track, st, e));
        lane.addEventListener(UIEvents.DOUBLE_CLICK, e -> onLaneDoubleClick(ctx, track, st, e));
        lane.addEventListener(UIEvents.DRAG_SOURCE_UPDATE, e -> {
            if (st.marquee) {
                st.mX1 = e.x;
                st.mY1 = e.y;
                ctx.setMarquee(st.mX0, st.mY0, st.mX1, st.mY1);
            }
        });
        lane.addEventListener(UIEvents.DRAG_END, e -> {
            if (st.marquee) {
                finishMarquee(ctx, track, st);
            }
        });
        st.built.clear();
        int index = 0;
        for (T point : points(ctx, track)) {
            lane.addChild(createItem(ctx, track, st, point, index++));
            st.built.add(point);
        }
        return lane;
    }

    /**
     * The lane is stale when its item <b>set</b> is not the document's — a point added by the menu,
     * a paste, a Delete, an undo, a notify moved to another track. Polled by the host every tick;
     * a drag re-sorts the list without changing the set, so it costs no rebuild.
     */
    @Override
    @SuppressWarnings("unchecked")
    public boolean isBoxStale(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        PointUIState<T> st = (PointUIState<T>) state;
        List<T> now = points(ctx, track);
        if (now.size() != st.built.size()) {
            return true;
        }
        for (T point : now) {
            if (!st.built.contains(point)) {
                return true;
            }
        }
        return false;
    }

    // ---- an item ------------------------------------------------------------------------------

    /**
     * One point or window as an element: absolutely positioned, repositioned by the host on zoom,
     * pan and drag, drawn every frame from the model so a selection or a colour change costs no
     * rebuild either.
     */
    private UIElement createItem(ClipTimelineContext ctx, ClipTrack track, PointUIState<T> st, T point, int index) {
        UIElement element = new UIElement();
        // ⚠️ NOT under the lane's own id: a test finds the lanes by that prefix, and an item id
        // that started with it read as one more lane
        element.setId(ctx.idPrefix() + "_item_" + safeKey(track) + "_" + index);
        element.addClass("es-clip-lane-item");
        element.setOverflowVisible(false);
        element.layout(l -> {
            l.positionType(TaffyPosition.ABSOLUTE);
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
        });
        Runnable reposition = () -> layoutItem(ctx, element, point);
        reposition.run();
        ctx.registerLaneItem(element, reposition);
        element.style(style -> style
                .backgroundTexture((graphics, mx, my, x, y, w, h, partialTick) ->
                        drawItem(ctx, st, point, graphics, x, y, w, h))
                .overlayTexture((graphics, mx, my, x, y, w, h, partialTick) ->
                        drawItemOverlay(ctx, point, graphics, mx, my, x, y, w, h, partialTick)));
        if (durationOf(point) > 0f) {
            // the name inside the bar, as Photon's clip label and Persona's state node: live on the
            // model, clipped by the bar, rolled on hover when it does not fit
            Label label = new Label();
            label.bindDataSource(SupplierDataSource.of(() -> Component.literal(labelOf(point))));
            label.textStyle(style -> style.textColor(ColorPattern.WHITE.color));
            ClipTimelineContext.styleLabel(label);
            label.layout(l -> l.flex(1).heightPercent(100).marginLeft(3));
            element.addChild(label);
        }
        element.addEventListener(UIEvents.HOVER_TOOLTIPS, e -> onItemTooltips(point, e));
        element.addEventListener(UIEvents.MOUSE_DOWN, e -> onItemMouseDown(ctx, track, st, point, element, e));
        // a double click on an item is not a double click on the lane's empty space
        element.addEventListener(UIEvents.DOUBLE_CLICK, UIEvent::stopPropagation);
        element.addEventListener(UIEvents.DRAG_SOURCE_UPDATE, e -> {
            if (st.resizing != null) {
                updateResize(ctx, st, e);
            } else if (st.dragging) {
                updateDrag(ctx, st, e);
            }
        });
        element.addEventListener(UIEvents.DRAG_END, e -> {
            if (st.resizing != null) {
                endResize(ctx, track, st);
            } else if (st.dragging) {
                endDrag(ctx, track, st);
            }
        });
        return element;
    }

    /**
     * Where the element sits, from the model: a window from its start to its end, a point centred
     * on its time. Lane-local x, which is what {@code layout.left} wants.
     */
    private void layoutItem(ClipTimelineContext ctx, UIElement element, T point) {
        float duration = durationOf(point);
        float start = ctx.timeToLocalX(timeOf(point));
        if (duration > 0f) {
            float width = Math.max(MIN_WINDOW_WIDTH, duration * ctx.scale());
            element.layout(l -> {
                l.left(start);
                l.top(2f);
                l.width(width);
                l.height(ClipTimelineContext.ROW_HEIGHT - 4f);
            });
        } else {
            element.layout(l -> {
                l.left(start - POINT_WIDTH / 2f);
                l.top(1f);
                l.width(POINT_WIDTH);
                l.height(ClipTimelineContext.ROW_HEIGHT - 2f);
            });
        }
    }

    /**
     * A window: a bar in the point's colour at a third of its alpha with a 1px border, and a white
     * border over it while selected (Photon's clip). A point: a 1px tick plus a 5×5 square — exactly
     * Photon's signal marker.
     *
     * <p>All {@code drawSolidRect}: a 1-pixel rectangle is one pixel wide at any GUI scale, whereas
     * {@code drawLines} with a width of 1 is a quad that lands across two pixel rows as often as
     * one. That is the whole of "线好粗".
     */
    private void drawItem(ClipTimelineContext ctx, PointUIState<T> st, T point, GuiGraphics graphics,
                          float x, float y, float width, float height) {
        boolean selected = st.selected.contains(point);
        int colour = selected ? SELECTED : pointColour(ctx, point);
        if (durationOf(point) > 0f) {
            int fill = (pointColour(ctx, point) & 0x00FFFFFF) | 0x55000000;
            DrawerHelper.drawSolidRect(graphics, x, y, width, height, fill);
            DrawerHelper.drawBorder(graphics, x, y, width, height, pointColour(ctx, point), 1);
            if (selected) {
                DrawerHelper.drawBorder(graphics, x, y, width, height, SELECTED, 1);
            }
            return;
        }
        float cx = x + width / 2f;
        float cy = y + height / 2f;
        DrawerHelper.drawSolidRect(graphics, cx - 0.5f, y + 1, 1, height - 2,
                selected ? SELECTED : TICK_LINE);
        DrawerHelper.drawSolidRect(graphics, cx - 2.5f, cy - 2.5f, 5, 5, colour);
    }

    /**
     * Over the item: a point's label beside it (with Ctrl, or always for a lane that says so), and
     * Photon's left-right arrow at the cursor while it is over one of a window's ends.
     */
    private void drawItemOverlay(ClipTimelineContext ctx, T point, GuiGraphics graphics,
                                 float mx, float my, float x, float y, float width, float height, float partialTick) {
        if (durationOf(point) <= 0f) {
            if (Screen.hasControlDown() || alwaysLabelled()) {
                DrawerHelper.drawText(graphics, labelOf(point), x + width / 2f + 4, y + height / 2f - 4, 1f,
                        ColorPattern.WHITE.color);
            }
            return;
        }
        if (!ctx.writable() || mx < x || mx > x + width || my < y || my > y + height) {
            return;
        }
        float edge = edgeWidth(width);
        if (mx <= x + edge || mx >= x + width - edge) {
            Icons.ARROW_LEFT_RIGHT.draw(graphics, mx, my, mx - 5, my - 5, 10, 10, partialTick);
        }
    }

    /** {@link #EDGE_PX}, or a third of a narrow window so its middle can always be grabbed. */
    private static float edgeWidth(float width) {
        return Math.min(EDGE_PX, width / 3f);
    }

    /**
     * The item's name and time, through LDLib2's own tooltip layer.
     *
     * <p>⚠️ <b>Not drawn by hand in the overlay.</b> Photon draws its signal tooltip that way
     * ({@code SignalTrackEditor.drawSignalTooltip}) and it has two faults: an overlay is painted by
     * the element itself, so anything drawn later covers it, and an {@code overlayTexture} callback
     * runs every frame whether or not the cursor is near. {@code HOVER_TOOLTIPS} fires only while
     * this item is the hovered element and hands the text to the tooltip layer.
     */
    private void onItemTooltips(T point, UIEvent event) {
        event.hoverTooltips = new com.lowdragmc.lowdraglib2.gui.ui.event.HoverTooltips(
                List.of(Component.literal(labelOf(point)),
                        Component.translatable(atKey(), String.format(Locale.ROOT, "%.3f", timeOf(point)))),
                null, null, null);
    }

    // ---- interaction: an item -------------------------------------------------------------------

    /**
     * Photon's clip press ({@code ClipTrackEditor.createClipElement}): the right button is the
     * item's menu; Ctrl / Shift toggle membership and start nothing; a plain press selects on the
     * way down and then decides, from where in the element it landed, whether the drag that follows
     * moves the item or one of a window's ends.
     */
    private void onItemMouseDown(ClipTimelineContext ctx, ClipTrack track, PointUIState<T> st, T point,
                                 UIElement element, UIEvent e) {
        if (e.button == 1) {
            if (ctx.writable()) {
                selectOnly(ctx, track, st, point);
                TreeBuilder.Menu menu = TreeBuilder.Menu.start();
                hitMenuEntries(menu, ctx, track, st, point);
                extendLaneMenu(menu, ctx, track, st);
                ctx.openMenu(e.x, e.y, menu);
            }
            e.stopPropagation();
            return;
        }
        if (e.button != 0) {
            return;
        }
        if (e.isShiftDown() || e.isCtrlDown()) {
            // toggle membership, no drag — and every other row keeps its own: this is how a
            // selection comes to span tracks, as Persona's does
            ctx.setActiveTrack(track);
            if (!st.selected.remove(point)) {
                st.selected.add(point);
            }
            st.explicitSelection = !st.selected.isEmpty();
            ctx.inspectSelection();
            e.stopPropagation();
            return;
        }
        if (!st.selected.contains(point)) {
            // a plain click on something new: the timeline's ONE selection is replaced, on
            // every row — a section, a segment or a notify on another track lets go
            ctx.selectItemIn(track);
            st.selected.clear();
            st.selected.add(point);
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
        int mode = dragModeAt(element, point, e.x);
        if (mode == DRAG_MOVE) {
            beginDrag(ctx, st, point, e);
        } else {
            beginResize(ctx, st, point, mode, e);
        }
        element.startDrag(null, null);
        e.stopPropagation();
    }

    /** Photon's {@code dragMode}: the left {@link #EDGE_PX} of a window, its right, or the body. A point is all body. */
    private int dragModeAt(UIElement element, T point, float mouseX) {
        if (durationOf(point) <= 0f) {
            return DRAG_MOVE;
        }
        float width = element.getSizeWidth();
        float local = mouseX - element.getPositionX();
        float edge = edgeWidth(width);
        if (local <= edge) {
            return DRAG_LEFT;
        }
        return local >= width - edge ? DRAG_RIGHT : DRAG_MOVE;
    }

    // ---- interaction: the lane's empty space ---------------------------------------------------

    private void onLaneMouseDown(ClipTimelineContext ctx, ClipTrack track, PointUIState<T> st, UIEvent e) {
        if (e.button == 1) {
            if (!ctx.writable()) {
                return;
            }
            TreeBuilder.Menu menu = TreeBuilder.Menu.start();
            float at = ctx.snapKeyTime(ctx.xToTime(e.x), e.isCtrlDown());
            addMenuEntries(menu, ctx, track, st, at);
            extendLaneMenu(menu, ctx, track, st);
            ctx.openMenu(e.x, e.y, menu);
            e.stopPropagation();
            return;
        }
        if (e.button != 0) {
            return;
        }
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

    /** Double-clicking empty lane space adds a point there — Photon's discovery path. */
    private void onLaneDoubleClick(ClipTimelineContext ctx, ClipTrack track, PointUIState<T> st, UIEvent e) {
        if (!ctx.writable()) {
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

    /** The box crossed this row: every window whose span and every point whose marker lies in it. */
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
            float duration = durationOf(point);
            float from = duration > 0f ? sx : sx - POINT_WIDTH / 2f;
            float to = duration > 0f ? ctx.timeToScreenX(timeOf(point) + duration) : sx + POINT_WIDTH / 2f;
            if (to >= x0 && from <= x1) {
                st.selected.add(point);
            }
        }
        st.explicitSelection = !st.selected.isEmpty();
        return false;   // selection is drawn from the model every frame; nothing to rebuild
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
     * after zero, and repositions every item — no rebuild, which would destroy the element under
     * the mouse. Selecting five and dragging one has to move five.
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
        ctx.refreshLaneLayout();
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

    // ---- an end drag (a window's start or end) ----------------------------------------------------

    private void beginResize(ClipTimelineContext ctx, PointUIState<T> st, T point, int mode, UIEvent e) {
        st.resizing = point;
        st.resizeMode = mode;
        st.resizeFixedEnd = timeOf(point) + durationOf(point);
        st.resizeGrabOffset = ctx.xToTime(e.x) - timeOf(point);
        st.dragSnapshot = snapshot(ctx.state().timelineDocument());
        ctx.beginScrub();
    }

    /**
     * Photon's {@code onClipDrag}: the right end follows the cursor with the start fixed; the left
     * end follows it with the <b>end</b> fixed, so the window shortens from the front — the new
     * edge snaps against everything but this window's own edges, and the length never goes below
     * what the document allows ({@link #minDuration}).
     */
    private void updateResize(ClipTimelineContext ctx, PointUIState<T> st, UIEvent e) {
        T point = st.resizing;
        if (point == null) {
            return;
        }
        TimelineDocument document = ctx.state().timelineDocument();
        if (st.resizeMode == DRAG_RIGHT) {
            float end = ctx.snapKeyTime(ctx.xToTime(e.x), e.isCtrlDown(), Set.of(point));
            resizePoint(document, point, Math.max(minDuration(), end - timeOf(point)));
        } else {
            float start = ctx.snapKeyTime(ctx.xToTime(e.x) - st.resizeGrabOffset, e.isCtrlDown(), Set.of(point));
            start = Math.max(0f, Math.min(start, st.resizeFixedEnd - minDuration()));
            movePoint(document, point, start);
            resizePoint(document, point, Math.max(minDuration(), st.resizeFixedEnd - start));
        }
        ctx.refreshLaneLayout();
        ctx.refreshPreview();
        e.stopPropagation();
    }

    private void endResize(ClipTimelineContext ctx, ClipTrack track, PointUIState<T> st) {
        T point = st.resizing;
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
            // grabbed and let go: a click on one of the window's ends, which is a click on the
            // window — Persona's mouse-up rule applies as it does to a click on the body
            if (point != null && totalSelected(ctx) > 1) {
                selectOnly(ctx, track, st, point);
            }
            return;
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
        ctx.requestRebuild();   // a new item is a new element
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
        ctx.requestRebuild();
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
        return false;   // the items draw their selection from the model, so nothing has to be rebuilt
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
        ctx.requestRebuild();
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
     * What this lane has selected — the model's answer, which is the one that counts: the items
     * draw their selected look from this set every frame, so an element that looks selected and
     * is not in it cannot exist.
     */
    @SuppressWarnings("unchecked")
    public static <P> Set<P> selectionOf(ClipTrackUIState state) {
        return ((PointUIState<P>) state).selected;
    }
}
