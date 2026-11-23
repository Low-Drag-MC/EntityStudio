package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import static com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTimelineContext.safeKey;

import com.lowdragmc.entitystudio.core.notify.BoneLocator;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import com.lowdragmc.entitystudio.gui.editor.clip.KeyedDocument;
import com.lowdragmc.entitystudio.gui.editor.view.TransportBar;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.configurator.EditAction;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.ScrollDisplay;
import com.lowdragmc.lowdraglib2.gui.ui.data.ScrollerMode;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Scroller;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.SplitView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import com.lowdragmc.lowdraglib2.gui.ui.event.CommandEvents;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.DrawerHelper;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import com.lowdragmc.lowdraglib2.math.ITransform;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * A timeline — transport bar over a header column and a lane column — for any document with a
 * duration: the clip editor's ({@link ClipTimelineView}) and the montage editor's. What rows it
 * shows is the one thing a subclass says ({@link #buildRoots()}); what the rows do is the row
 * editors' business, through {@link ClipTimelineContext}.
 *
 * <p>Structurally Photon's {@code FXTimelineView}, deliberately: a single immediate-mode canvas
 * that painted everything in one draw call and hit-tested by arithmetic had no event bubbling, no
 * culling, no styling and no scrollbars.
 *
 * <p>Three mechanisms worth knowing:
 *
 * <ol>
 *   <li>Two parallel {@link ScrollerView}s, cross-synced. The header column and the lane column are
 *       separate scrollers with identical row heights, kept level by copying one's scroll value to
 *       the other behind a re-entrancy flag. Only the lane column shows a bar; the header column
 *       reserves the same 8px at the bottom that the horizontal bar occupies, so the two never drift
 *       by a row.</li>
 *   <li>Horizontal pan is a scalar, not layout scroll. {@link #viewStart} is a time, and the
 *       horizontal {@link Scroller} writes it. Nothing is laid out horizontally; lane children are
 *       absolutely positioned and repositioned from it.</li>
 *   <li>{@link #registerLaneItem}: every lane child registers a reposition callback, re-run on zoom,
 *       pan and a drag that mutates a time. That is why a drag needs no rebuild, which would destroy
 *       the element the mouse is dragging.</li>
 * </ol>
 */
public abstract class TimelineView extends UIElement implements ClipTimelineContext {

    /** Tall enough for a {@code Button}, which is 14 by default and no longer overridden. */
    private static final float TRANSPORT_HEIGHT = 18f;

    private static final float RULER_HEIGHT = 14f;
    private static final float HSCROLL_HEIGHT = 8f;
    private static final float ROW_GAP = 1f;
    private static final float MIN_SCALE = 4f;
    private static final float MAX_SCALE = 4000f;
    private static final float DEFAULT_SCALE = 120f;
    /** Of what is in view, how much a notch of the wheel pans. */
    private static final float PAN_STEP = 0.1f;
    /** Extra time past the content so the last item is not flush against the right edge. */
    private static final float CONTENT_PAD = 0.25f;

    private static final float TEXT_SCALE = 0.6f;

    private static final int RULER_BG = 0xFF303030;
    private static final int RULER_TICK = 0xFF5A5A5A;
    private static final int RULER_MAJOR = 0xFF8A8A8A;
    /** How near, in pixels, a key has to be to a feature to snap onto it. */
    private static final float SNAP_PX = 6f;

    private static final int RULER_TEXT = 0xFF9A9A9A;
    private static final int PLAYHEAD = 0xFFFF4444;
    private static final int MARQUEE_FILL = 0x33FFFFFF;
    private static final int MARQUEE_EDGE = 0xFFFFFFFF;

    protected final TimelineState state;
    /** The editor around this timeline: its preview, its Details pane, its history. */
    protected final TimelineHost host;
    /** {@code es_clip} / {@code es_montage}: what the transport's element ids start with. */
    private final String idPrefix;

    private final ScrollerView headerScroller = new ScrollerView();
    private final ScrollerView laneScroller = new ScrollerView();
    private final UIElement headersContainer = new UIElement();
    private final UIElement lanesContainer = new UIElement();
    private final Scroller hScroll = new Scroller.Horizontal();
    private final UIElement ruler = new UIElement();

    /** Per-row UI state, keyed by {@link ClipTrack#key()} so it survives a rebuild. */
    private final Map<String, ClipTrackUIState> states = new LinkedHashMap<>();

    private final List<LaneItem> laneItems = new ArrayList<>();
    private final Map<ClipTrack, UIElement> laneViews = new LinkedHashMap<>();
    private List<ClipTrack> rows = List.of();

    private float scale = DEFAULT_SCALE;
    private float viewStart;
    private boolean syncingScroll;
    private boolean rebuildRequested = true;
    /** What {@link #rowKeys()} said when the rows were last built. */
    private String builtSignature = "";
    /** The fit is deferred until the pane has a width — measuring before layout gives nonsense. */
    private boolean fitted;
    /** The duration the last fit was for; see onTick. */
    private float fittedFor = -1f;

    /** The selection rectangle a row asked for, in screen coordinates. See {@link #setMarquee}. */
    private boolean marquee;

    private float marqueeX0;
    private float marqueeY0;
    private float marqueeX1;
    private float marqueeY1;

    @Nullable
    private ClipTrack selectedTrack;

    @Nullable
    private ClipTrack activeTrack;
    /** Whether playback was running when the current drag began — see {@link #beginScrub}. */
    private boolean scrubWasPlaying;

    protected TimelineView(TimelineState state, TimelineHost host, String idPrefix) {
        this.state = state;
        this.host = host;
        this.idPrefix = idPrefix;
        setId(idPrefix + "_timeline");
        addClass("es-clip-timeline");
        setFocusable(true); // without this ModularUI never sends KEY_DOWN here; see onKeyDown
        layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
            l.flexDirection(FlexDirection.COLUMN);
        });

        addChild(buildTransport());
        addChild(buildBody());

        addEventListener(UIEvents.KEY_DOWN, this::onKeyDown);
        addEventListener(UIEvents.EXECUTE_COMMAND, this::onCommand);
        addEventListener(UIEvents.TICK, e -> onTick());
    }

    // ------------------------------------------------------------------ construction

    private UIElement buildTransport() {
        UIElement bar = new UIElement();
        bar.setId("es.clip.timeline.transport");
        bar.addClass("es-clip-transport");
        bar.layout(l -> {
            l.widthPercent(100);
            l.height(TRANSPORT_HEIGHT);
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(2);
            l.paddingHorizontal(2);
        });

        // Persona's transport, icons not words: to front, step, play / pause, step, to end, speed.
        // Stop is gone with it — Unreal has none either; To Front while paused is what it was.
        TransportBar transport = new TransportBar(
                new TransportBar.Target() {
                    @Override
                    public boolean isPlaying() {
                        return state.isPlaying();
                    }

                    @Override
                    public void play() {
                        host.preview().play();
                    }

                    @Override
                    public void pause() {
                        host.preview().pause();
                    }

                    @Override
                    public void toStart() {
                        setPlayhead(0f);
                        host.preview().refresh();
                    }

                    @Override
                    public boolean canScrub() {
                        return true;
                    }

                    @Override
                    public void toEnd() {
                        setPlayhead(state.timelineDocument().duration());
                        host.preview().refresh();
                    }

                    @Override
                    public void stepBackward() {
                        setPlayhead(state.playhead() - 1f / state.frameRate());
                        host.preview().refresh();
                    }

                    @Override
                    public void stepForward() {
                        setPlayhead(state.playhead() + 1f / state.frameRate());
                        host.preview().refresh();
                    }

                    @Override
                    public float playRate() {
                        return host.preview().playRate();
                    }

                    @Override
                    public void setPlayRate(float rate) {
                        host.preview().setPlayRate(rate);
                    }

                    @Override
                    public boolean canLoop() {
                        return host.preview().canLoop();
                    }

                    @Override
                    public boolean isLooping() {
                        return host.preview().isLooping();
                    }

                    @Override
                    public void setLooping(boolean looping) {
                        host.preview().setLooping(looping);
                    }
                },
                idPrefix);

        Label readout = new Label();
        readout.setId(idPrefix + "_time");
        readout.bindDataSource(SupplierDataSource.of(() -> Component.literal(String.format(
                Locale.ROOT,
                "%.3f / %.3fs  f%d",
                state.playhead(),
                state.timelineDocument().duration(),
                state.frameOf(state.playhead())))));
        readout.textStyle(
                style -> style.textColor(ColorPattern.LIGHT_GRAY.color).textAlignVertical(Vertical.CENTER));
        readout.layout(l -> l.width(104).heightPercent(100));

        Toggle snap = new Toggle();
        snap.noText()
                .setOn(state.snapToFrames(), false)
                .setOnToggleChanged(state::setSnapToFrames)
                .setId(idPrefix + "_snap")
                .layout(l -> {
                    l.width(11);
                    l.height(11);
                });
        // read back every tick: the same setting has a row in Basic Settings, and a toggle that only
        // writes shows its own last click rather than the value
        snap.addEventListener(UIEvents.TICK, e -> snap.setOn(state.snapToFrames(), false));
        snap.style(style -> style.tooltips(Component.translatable("es.clip.snap.tips")));

        UIElement spacer = new UIElement();
        spacer.layout(l -> l.flex(1));

        Button fit = new Button();
        fit.setText("es.clip.transport.fit").setOnClick(e -> fitToClip()).setId(idPrefix + "_fit");
        Button zoomOut = new Button();
        zoomOut.setText("es.clip.transport.zoom_out")
                .setOnClick(e -> zoomBy(1f / 1.4f))
                .setId(idPrefix + "_zoom_out");
        Button zoomIn = new Button();
        zoomIn.setText("es.clip.transport.zoom_in")
                .setOnClick(e -> zoomBy(1.4f))
                .setId(idPrefix + "_zoom_in");

        bar.addChildren(transport, readout, snap, spacer, fit, zoomOut, zoomIn);
        return bar;
    }

    private UIElement buildBody() {
        SplitView.Horizontal split = new SplitView.Horizontal();
        split.setId("es.clip.timeline.split");
        split.layout(l -> {
            l.widthPercent(100);
            l.flex(1);
        });
        split.setPercentage(26);
        split.left(buildHeaderColumn());
        split.right(buildLaneColumn());
        return split;
    }

    private UIElement buildHeaderColumn() {
        UIElement column = new UIElement();
        column.setId("es.clip.timeline.headerColumn");
        column.layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
            l.flexDirection(FlexDirection.COLUMN);
        });

        // matches the ruler's height on the other side so row 0 starts level in both columns
        UIElement rulerSpacer = new UIElement();
        rulerSpacer.setId("es.clip.timeline.rulerSpacer");
        rulerSpacer.layout(l -> {
            l.widthPercent(100);
            l.height(RULER_HEIGHT);
        });
        rulerSpacer.style(style -> style.backgroundTexture(new ColorRectTexture(RULER_BG)));

        headerScroller.scrollerStyle(style -> style.mode(ScrollerMode.VERTICAL)
                .verticalScrollDisplay(ScrollDisplay.NEVER) // only the lane column shows a bar
                .horizontalScrollDisplay(ScrollDisplay.NEVER));
        headerScroller.layout(l -> {
            l.widthPercent(100);
            l.flex(1);
        });
        headersContainer.layout(l -> {
            l.widthPercent(100);
            l.flexDirection(FlexDirection.COLUMN);
            l.gapAll(ROW_GAP);
        });
        headerScroller.addScrollViewChild(headersContainer);
        headerScroller.verticalScroller.setOnValueChanged(v -> syncScroll(headerScroller, laneScroller));

        // reserves exactly the height the horizontal scrollbar takes on the other side
        UIElement hScrollSpacer = new UIElement();
        hScrollSpacer.layout(l -> {
            l.widthPercent(100);
            l.height(HSCROLL_HEIGHT);
        });

        column.addChildren(rulerSpacer, headerScroller, hScrollSpacer);
        return column;
    }

    private UIElement buildLaneColumn() {
        UIElement column = new UIElement();
        column.setId("es.clip.timeline.laneColumn");
        column.layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
            l.flexDirection(FlexDirection.COLUMN);
        });
        // one continuous playhead over the ruler and every lane, so it reads as a single line instead
        // of a segment per row — and the marquee with it: this is the only overlay drawn after every
        // row, so nothing can be painted over it. See setMarquee.
        column.style(style -> style.overlayTexture((graphics, mouseX, mouseY, x, y, w, h, partialTick) -> {
            float lanes = Math.max(0, h - HSCROLL_HEIGHT);
            drawPlayhead(graphics, x, y, w, lanes);
            drawMarquee(graphics, x, y, w, lanes);
        }));

        ruler.setId(idPrefix + "_ruler");
        ruler.addClass("es-clip-ruler");
        ruler.layout(l -> {
            l.widthPercent(100);
            l.height(RULER_HEIGHT);
        });
        ruler.setOverflowVisible(false);
        ruler.style(style -> style.backgroundTexture(this::drawRuler));
        ruler.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button == 0) {
                e.currentElement.startDrag(null, null);
                scrubTo(e);
                e.stopPropagation();
            }
        });
        ruler.addEventListener(UIEvents.DRAG_SOURCE_UPDATE, this::scrubTo);
        ruler.addEventListener(UIEvents.MOUSE_WHEEL, this::wheel);

        laneScroller.scrollerStyle(style -> style.mode(ScrollerMode.VERTICAL)
                .verticalScrollDisplay(ScrollDisplay.AUTO)
                .horizontalScrollDisplay(ScrollDisplay.NEVER));
        laneScroller.layout(l -> {
            l.widthPercent(100);
            l.flex(1);
        });
        lanesContainer.layout(l -> {
            l.widthPercent(100);
            l.flexDirection(FlexDirection.COLUMN);
            l.gapAll(ROW_GAP);
        });
        laneScroller.addScrollViewChild(lanesContainer);
        laneScroller.verticalScroller.setOnValueChanged(v -> syncScroll(laneScroller, headerScroller));

        hScroll.setId(idPrefix + "_hscroll");
        hScroll.headButton.setDisplay(false);
        hScroll.tailButton.setDisplay(false);
        hScroll.setRange(0, 0.0001f)
                .setValue(0f, false)
                .setOnValueChanged(v -> {
                    viewStart = Float.isFinite(v) ? Math.max(0, v) : 0;
                    refreshLaneLayout();
                })
                .layout(l -> {
                    l.widthPercent(100);
                    l.height(HSCROLL_HEIGHT);
                });

        column.addChildren(ruler, laneScroller, hScroll);
        return column;
    }

    /**
     * Copies one column's scroll to the other.
     *
     * <p>The flag is not optional: {@code setValue(..., true)} fires the target's own change
     * handler, which would copy straight back.
     */
    private void syncScroll(ScrollerView from, ScrollerView to) {
        if (syncingScroll) {
            return;
        }
        syncingScroll = true;
        to.verticalScroller.setValue(from.verticalScroller.getValue(), true);
        syncingScroll = false;
    }

    // ------------------------------------------------------------------ per-tick

    /**
     * Photon's per-tick order (without its record poll): scroll extent, structural staleness, then
     * reposition — reposition last, so it runs after anything that rebuilt.
     */
    private void onTick() {
        updateHScroll();
        syncRowStructure();
        if (rebuildRequested) {
            rebuildRequested = false;
            rebuild();
        }
        if (!fitted && laneScroller.viewPort.getContentWidth() > 20f) {
            fitToClip();
        }
        // a document that was empty when it was fitted (a new montage) is fitted again the moment
        // it has any length, or its first content lands out of sight to the right at maximum zoom
        if (fitted && fittedFor <= 0.05f && state.timelineDocument().duration() > 0.05f) {
            fitToClip();
        }
        // every tick, not only on zoom/pan: a box built this frame has not been laid out yet, so its
        // height reads 0 and every keyframe in it hides itself, and nothing else would ask again.
        // Photon re-runs it per tick for the same reason
        refreshLaneLayout();
    }

    /**
     * Rebuilds when the row set, or an expanded box's element set, no longer matches the document.
     *
     * <p>Both are needed. Photon only has the second ({@code syncBoxStructures}) because its tracks
     * are an authored list that cannot change behind the UI's back; ours are derived from the
     * document, so keying a correction on a joint that had none adds a row nobody asked for.
     *
     * <p>A lane's contents are the row's own business, through the same {@code isBoxStale}:
     * a point lane answers true when its item set is not the document's (an add, a delete, a
     * paste, an undo) and false for a drag, which only moves what is already there — so a drag
     * costs no rebuild and an add costs exactly one.
     */
    private void syncRowStructure() {
        String keys = rowKeys();
        if (!keys.equals(builtSignature)) {
            builtSignature = keys;
            rebuildRequested = true;
            return;
        }
        for (ClipTrack track : rows) {
            if (track.editor().isBoxStale(this, track, stateFor(track))) {
                rebuildRequested = true;
                return;
            }
        }
    }

    // ------------------------------------------------------------------ rebuild

    public void requestRebuild() {
        rebuildRequested = true;
    }

    /** Which rows exist right now, as one string. Structure only — see {@link #syncRowStructure}. */
    private String rowKeys() {
        return rowKeys(ClipTrack.flatten(buildRoots(), track -> stateFor(track).expanded));
    }

    private static String rowKeys(List<ClipTrack> rows) {
        StringBuilder out = new StringBuilder();
        for (ClipTrack track : rows) {
            out.append(track.key()).append('\n');
        }
        return out.toString();
    }

    @Override
    public String idPrefix() {
        return idPrefix;
    }

    private void rebuild() {
        laneItems.clear();
        laneViews.clear();
        headersContainer.clearAllChildren();
        lanesContainer.clearAllChildren();

        // forget the state of rows the document no longer has, before the new rows ask for theirs.
        // The map is keyed by name, so otherwise a slot deleted and one created later under the same
        // name inherits the dead one's state, including a selection pointing at a segment that is no
        // longer anywhere. Everything in the tree counts as live, not just what is visible: a row in
        // a collapsed parent still exists and keeps what the author set on it.
        List<ClipTrack> roots = buildRoots(); // once: the live set, the rows and the signature all read it
        Set<String> live = new HashSet<>();
        for (ClipTrack track : ClipTrack.flatten(roots, track -> true)) {
            live.add(track.key());
        }
        states.keySet().retainAll(live);

        rows = ClipTrack.flatten(roots, track -> stateFor(track).expanded);
        builtSignature = rowKeys(rows);
        for (ClipTrack track : rows) {
            addRow(track);
        }
        refreshLaneLayout();
    }

    /**
     * One row: a header and a lane, plus — when it is expanded — a second pair of rows, not a taller
     * row (see {@link ClipTrackEditor#buildExpandedLeft}).
     */
    private void addRow(ClipTrack track) {
        ClipTrackUIState rowState = stateFor(track);
        ClipTrackEditor editor = track.editor();
        UIElement expandedLeft = null;
        UIElement expandedRight = null;
        if (editor.isExpandable()) {
            expandedLeft = expandedWrapper(idPrefix + "_expand_left_" + safeKey(track), rowState);
            UIElement left = editor.buildExpandedLeft(this, track, rowState);
            if (left != null) {
                expandedLeft.addChild(left.layout(l -> l.flex(1)));
            }
            expandedRight = expandedWrapper(idPrefix + "_expand_right_" + safeKey(track), rowState);
            UIElement right = editor.buildExpandedRight(this, track, rowState);
            if (right != null) {
                expandedRight.addChild(right.layout(l -> l.flex(1)));
            }
            // a resize grip at the bottom of both panels; dragging either sets the pair's height
            expandedLeft.addChild(buildResizeGrip(rowState, expandedLeft, expandedRight));
            expandedRight.addChild(buildResizeGrip(rowState, expandedLeft, expandedRight));
            expandedLeft.setDisplay(rowState.expanded);
            expandedRight.setDisplay(rowState.expanded);
        }
        UIElement header = buildHeaderRow(track, rowState, expandedLeft, expandedRight);
        headersContainer.addChild(header);
        UIElement lane = editor.buildLane(this, track, rowState);
        laneViews.put(track, lane);
        lanesContainer.addChild(lane);
        decorateRow(track, header);
        decorateRow(track, lane);
        if (expandedLeft != null) {
            headersContainer.addChild(expandedLeft);
            lanesContainer.addChild(expandedRight);
            decorateRow(track, expandedLeft);
            decorateRow(track, expandedRight);
        }
    }

    /**
     * Handed each element a row is made of, once it is built: its header, its lane and the two halves of its expanded
     * pair. For a timeline that marks rows whole, over whatever each kind of row draws.
     */
    protected void decorateRow(ClipTrack track, UIElement part) {}

    private UIElement expandedWrapper(String id, ClipTrackUIState rowState) {
        UIElement wrapper = new UIElement();
        wrapper.setId(id);
        wrapper.addClass("es-clip-expanded");
        wrapper.layout(l -> {
            l.widthPercent(100);
            l.height(rowState.expandedHeight);
            l.flexDirection(FlexDirection.COLUMN);
        });
        wrapper.setOverflowVisible(false);
        return wrapper;
    }

    /** Drag either panel's bottom edge to set how tall the expanded pair is. */
    private UIElement buildResizeGrip(ClipTrackUIState rowState, UIElement left, UIElement right) {
        UIElement grip = new UIElement();
        grip.addClass("es-clip-expand-resize");
        grip.layout(l -> {
            l.widthPercent(100);
            l.height(4);
        });
        float[] start = new float[2];
        grip.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button != 0) {
                return;
            }
            start[0] = e.y;
            start[1] = rowState.expandedHeight;
            e.currentElement.startDrag(null, null);
            e.stopPropagation();
        });
        grip.addEventListener(UIEvents.DRAG_SOURCE_UPDATE, e -> {
            float height = Math.max(ROW_HEIGHT * 2f, Math.min(400f, start[1] + (e.y - start[0])));
            rowState.expandedHeight = height;
            left.layout(l -> l.height(height));
            if (right != null) {
                right.layout(l -> l.height(height));
            }
            refreshLaneLayout();
        });
        return grip;
    }

    /**
     * The row tree, derived from the document on every rebuild and never stored: a track is a
     * cheap value object and the mutable per-row state is keyed by {@link ClipTrack#key()}, so a
     * rebuild costs the rows nothing they cannot get back. Which rows exist is the whole of what
     * one timeline knows that another does not.
     */
    protected abstract List<ClipTrack> buildRoots();

    // the pair is built together in `addRow`, so `expandedRight` is non-null exactly when
    // `expandedLeft` is — `expandedLeft != null` is the one test, here and there
    private UIElement buildHeaderRow(
            ClipTrack track, ClipTrackUIState rowState, @Nullable UIElement expandedLeft, UIElement expandedRight) {
        UIElement row = new UIElement();
        row.setId(idPrefix + "_header_" + safeKey(track));
        row.addClass("es-clip-track-header");
        row.layout(l -> {
            l.widthPercent(100);
            l.height(ROW_HEIGHT);
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(2);
            l.paddingLeft(2 + track.depth() * 8f);
        });
        row.setOverflowVisible(false);
        // background, hover and selection all come from the stylesheet (`.es-clip-track-header`), so
        // the class is load-bearing. Synced on the row's own tick because selection changes without a
        // rebuild; addClass/removeClass are no-ops when the set already agrees
        row.addEventListener(UIEvents.TICK, e -> {
            if (isTrackSelected(track)) {
                row.addClass("__selected__");
            } else {
                row.removeClass("__selected__");
            }
        });

        // two different expansions, and only one costs a rebuild: a row with children changes which
        // rows exist; a row with a curve box already built both halves of its pair, so opening it is
        // a `setDisplay`, as Photon's toggle does, and does not re-create every element on screen
        boolean hasChildren = !track.children().isEmpty();
        if (hasChildren || expandedLeft != null) {
            Toggle expand = new Toggle();
            expand.noText().setOn(rowState.expanded, false).setOnToggleChanged(on -> {
                rowState.expanded = on;
                if (hasChildren) {
                    requestRebuild();
                } else {
                    expandedLeft.setDisplay(on);
                    expandedRight.setDisplay(on);
                }
            });
            expand.getToggleStyle()
                    .baseTexture(IGuiTexture.EMPTY)
                    .hoverTexture(IGuiTexture.EMPTY)
                    .markTexture(Icons.DOWN_ARROW_NO_BAR_S_LIGHT)
                    .unmarkTexture(Icons.RIGHT_ARROW_NO_BAR_S_LIGHT);
            expand.setId(idPrefix + "_expand_" + safeKey(track)).layout(l -> {
                l.width(9);
                l.height(9);
            });
            row.addChild(expand);
        } else {
            UIElement pad = new UIElement();
            pad.layout(l -> l.width(9));
            row.addChild(pad);
        }
        row.addChild(track.editor().buildHeaderContent(this, track, rowState));
        UIElement controls = track.editor().buildHeaderControls(this, track, rowState);
        if (controls != null) {
            row.addChild(controls);
        }
        row.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button == 0) {
                selectTrack(track);
            } else if (e.button == 1) {
                TreeBuilder.Menu menu = TreeBuilder.Menu.start();
                track.editor().buildTrackMenu(menu, this, track, rowState);
                openMenu(e.x, e.y, menu);
            }
            e.stopPropagation();
        });
        return row;
    }

    /**
     * The row's view state, created by its own editor the first time it is asked for, because the
     * default differs by row kind ({@link GroupTrackEditor#createState}).
     */
    protected ClipTrackUIState stateFor(ClipTrack track) {
        return states.computeIfAbsent(track.key(), k -> track.editor().createState());
    }

    /**
     * Each row's view state under the key {@code rename} gives its old one: for a timeline whose keys say where a row
     * is, after rows were moved, so that a row's state moves with it. Before the rebuild the move asks for.
     */
    protected void renameStates(UnaryOperator<String> rename) {
        Map<String, ClipTrackUIState> renamed = new LinkedHashMap<>();
        states.forEach((key, state) -> renamed.put(rename.apply(key), state));
        states.clear();
        states.putAll(renamed);
    }

    // ------------------------------------------------------------------ horizontal mapping

    @Override
    public float scale() {
        return scale;
    }

    @Override
    public float viewStart() {
        return viewStart;
    }

    @Override
    public float originX() {
        float x = laneScroller.viewPort.getContentX();
        return x != 0 ? x : ruler.getContentX(); // before the first layout pass
    }

    @Override
    public float timeToLocalX(float time) {
        return (time - viewStart) * scale;
    }

    @Override
    public float xToTime(float screenX) {
        return (screenX - originX()) / scale + viewStart;
    }

    @Override
    public float timeToScreenX(float time) {
        return originX() + timeToLocalX(time);
    }

    @Override
    public float majorInterval() {
        return niceInterval(60f / scale);
    }

    /** 1 / 2 / 5 × 10ⁿ — the interval ladder that keeps ruler labels ~60px apart. */
    private static float niceInterval(float raw) {
        if (raw <= 0f) {
            return 1f;
        }
        double pow = Math.pow(10, Math.floor(Math.log10(raw)));
        double n = raw / pow;
        return (float) ((n <= 1 ? 1 : n <= 2 ? 2 : n <= 5 ? 5 : 10) * pow);
    }

    private float laneWidth() {
        return Math.max(1f, laneScroller.viewPort.getContentWidth());
    }

    public void fitToClip() {
        float duration = Math.max(state.timelineDocument().duration(), 0.05f);
        viewStart = 0f;
        scale = clampScale(laneWidth() / (duration + CONTENT_PAD));
        fitted = true;
        fittedFor = duration;
        updateHScroll();
        refreshLaneLayout();
    }

    private static float clampScale(float value) {
        return Math.max(MIN_SCALE, Math.min(MAX_SCALE, value));
    }

    /**
     * On its own the wheel zooms about the cursor; with Shift it scrolls the rows up and down, as the header column's
     * wheel does; with Ctrl it pans along time, as a sideways wheel does. A wheel a modifier turns sideways (Shift on
     * some systems) still counts by its turn.
     */
    @Override
    public void wheel(UIEvent event) {
        float turn = event.deltaY != 0 ? event.deltaY : event.deltaX;
        if (event.isShiftDown()) {
            laneScroller.verticalScroller.scrollByWheel(turn);
        } else if (event.isCtrlDown() || event.deltaY == 0) {
            panBy(turn);
        } else {
            zoomAt(event);
        }
        event.stopPropagation();
    }

    private void zoomAt(UIEvent event) {
        float anchor = xToTime(event.x);
        float factor = event.deltaY > 0 ? 1.15f : 1f / 1.15f;
        scale = clampScale(scale * factor);
        viewStart = Math.max(0f, anchor - (event.x - originX()) / scale);
        updateHScroll();
        refreshLaneLayout();
    }

    /** A notch of the wheel: a tenth of what is in view, earlier for a turn away from you. */
    private void panBy(float turn) {
        if (turn == 0) {
            return;
        }
        viewStart = Math.max(0f, viewStart - Math.signum(turn) * laneWidth() / scale * PAN_STEP);
        updateHScroll();
        refreshLaneLayout();
    }

    private void zoomBy(float factor) {
        float anchor = viewStart + laneWidth() / scale / 2f;
        scale = clampScale(scale * factor);
        viewStart = Math.max(0f, anchor - laneWidth() / scale / 2f);
        updateHScroll();
        refreshLaneLayout();
    }

    private void updateHScroll() {
        float viewWidth = laneWidth();
        if (viewWidth <= 1f) {
            return;
        }
        float visible = viewWidth / scale;
        float total = Math.max(contentEnd() + CONTENT_PAD, visible);
        float maxScroll = Math.max(0f, total - visible);
        viewStart = Math.max(0f, Math.min(viewStart, maxScroll));
        hScroll.setRange(0, maxScroll > 0 ? maxScroll : 0.0001f);
        hScroll.setValue(viewStart, false); // false: do not fire our own handler back at us
        hScroll.setScrollBarSize(Math.max(5f, Math.min(99f, visible / total * 100f)));
    }

    private float contentEnd() {
        float end = state.timelineDocument().duration();
        for (ClipTrack track : rows) {
            end = Math.max(end, track.editor().contentEnd(this, track));
        }
        return end;
    }

    // ------------------------------------------------------------------ playhead

    @Override
    public float playhead() {
        return state.playhead();
    }

    @Override
    public void setPlayhead(float time) {
        state.setPlayhead(time);
    }

    /**
     * A 1-pixel {@code drawSolidRect}, not a line: {@code drawLines} with a width of 1 is a quad that
     * straddles two pixel rows as often as it lands on one, and reads as a smear. Photon draws every
     * straight edge in its timeline as a rect and keeps {@code drawLines} for curves.
     */
    @Override
    public void drawPlayhead(GuiGraphics graphics, float x, float y, float width, float height) {
        float px = timeToScreenX(state.playhead());
        if (px < x || px > x + width) {
            return;
        }
        DrawerHelper.drawSolidRect(graphics, px, y, 1, height, PLAYHEAD);
    }

    // ------------------------------------------------------------------ marquee

    @Override
    public void setMarquee(float x0, float y0, float x1, float y1) {
        marquee = true;
        marqueeX0 = x0;
        marqueeY0 = y0;
        marqueeX1 = x1;
        marqueeY1 = y1;
    }

    @Override
    public void clearMarquee() {
        marquee = false;
    }

    /** Clamped to the lane viewport, so a drag off the bottom edge stops at it rather than at nothing. */
    private void drawMarquee(GuiGraphics graphics, float x, float y, float width, float height) {
        if (!marquee) {
            return;
        }
        float x0 = Math.max(x, Math.min(marqueeX0, marqueeX1));
        float y0 = Math.max(y, Math.min(marqueeY0, marqueeY1));
        float x1 = Math.min(x + width, Math.max(marqueeX0, marqueeX1));
        float y1 = Math.min(y + height, Math.max(marqueeY0, marqueeY1));
        if (x1 <= x0 || y1 <= y0) {
            return;
        }
        DrawerHelper.drawSolidRect(graphics, x0, y0, x1 - x0, y1 - y0, MARQUEE_FILL);
        DrawerHelper.drawBorder(graphics, x0, y0, x1 - x0, y1 - y0, MARQUEE_EDGE, 1);
    }

    @Override
    public float snap(float time, boolean ctrl) {
        return ctrl ? Math.max(0f, time) : state.snap(time);
    }

    @Override
    public float snapKeyTime(float time, boolean ctrl) {
        return snapKeyTime(time, ctrl, null);
    }

    /**
     * Where a dragged key or notify lands: the nearest frame, and anything else already on the
     * timeline — every other key, every notify, the playhead, zero and the document's end.
     *
     * <p>Photon's {@code snapKeyTick}, whose candidates are the whole timeline: every clip's start and
     * end, every keyframe time of every property, every signal, zero and the playhead. Offering only
     * the frame grid, the playhead, zero and the duration snaps a key to a number and never to
     * another key, so lining a rotation key up with the translation key beside it, or with the
     * footstep notify above it, meant hitting the same pixel twice.
     *
     * <p>The frame grid is the base answer, not a candidate: with Snap to Frames on, a key lands on a
     * frame unless something within a few pixels is nearer. Whichever candidate is nearest wins, and
     * Ctrl turns all of it off.
     *
     * @param exclude items that must not snap to themselves; see {@link ClipTimelineContext}
     */
    @Override
    public float snapKeyTime(float time, boolean ctrl, @Nullable Set<?> exclude) {
        float raw = Math.max(0f, time);
        if (ctrl) {
            return raw;
        }
        float tolerance = SNAP_PX / Math.max(1e-4f, scale);
        float[] best = {state.snap(raw), Math.abs(state.snap(raw) - raw)};
        consider(best, raw, tolerance, state.playhead());
        consider(best, raw, tolerance, 0f);
        consider(best, raw, tolerance, state.timelineDocument().duration());
        if (state.timelineDocument() instanceof NotifyDocument lanes) {
            for (ClipDocument.NotifyItem notify : lanes.notifies()) {
                if (exclude == null || !exclude.contains(notify)) {
                    consider(best, raw, tolerance, notify.time());
                    if (notify.isState()) {
                        consider(best, raw, tolerance, notify.endTime()); // a window's close is a landmark too
                    }
                }
            }
        }
        considerMoreSnaps(best, raw, tolerance, exclude);
        return Math.max(0f, best[0]);
    }

    /**
     * A subclass's own snap candidates — the clip timeline's keyframes. {@code best} is
     * {@code {time, distance}}; offer each candidate through {@link #consider}.
     */
    protected void considerMoreSnaps(float[] best, float raw, float tolerance, @Nullable Set<?> exclude) {}

    /** Takes {@code candidate} if it is inside the tolerance and nearer than {@code best}. */
    protected static void consider(float[] best, float raw, float tolerance, float candidate) {
        float d = Math.abs(candidate - raw);
        if (d < best[1] && d <= tolerance) {
            best[1] = d;
            best[0] = candidate;
        }
    }

    /** Every key of a channel as a snap candidate — a clip's curves and corrections, a montage's curves. */
    protected static void considerKeys(
            float[] best, float raw, float tolerance, KeyedDocument.KeyChannel channel, @Nullable Set<?> exclude) {
        for (var key : channel.keys()) {
            if (exclude == null || !exclude.contains(key)) {
                consider(best, raw, tolerance, key.time());
            }
        }
    }

    private void scrubTo(UIEvent event) {
        setPlayhead(snap(xToTime(event.x), event.isCtrlDown()));
    }

    // ------------------------------------------------------------------ ruler

    private void drawRuler(
            GuiGraphics graphics, float mouseX, float mouseY, float x, float y, float w, float h, float partialTick) {
        DrawerHelper.drawSolidRect(graphics, x, y, w, h, RULER_BG);
        float major = majorInterval();
        float minor = major / 5f;
        float end = viewStart + w / scale;
        if (minor * scale >= 4f) {
            for (float t = (float) (Math.ceil(viewStart / minor) * minor); t <= end; t += minor) {
                float sx = timeToScreenX(t);
                if (sx >= x && sx <= x + w) {
                    DrawerHelper.drawSolidRect(graphics, sx, y + h * 0.6f, 1, h * 0.4f, RULER_TICK);
                }
            }
        }
        for (float t = (float) (Math.ceil(viewStart / major) * major); t <= end; t += major) {
            float sx = timeToScreenX(t);
            if (sx < x || sx > x + w) {
                continue;
            }
            DrawerHelper.drawSolidRect(graphics, sx, y, 1, h, RULER_MAJOR);
            DrawerHelper.drawText(graphics, "f" + state.frameOf(t), sx + 2f, y + 2f, TEXT_SCALE, RULER_TEXT, false);
        }
        // the document's own end, which is rarely where a label falls
        float endX = timeToScreenX(state.timelineDocument().duration());
        if (endX >= x && endX <= x + w) {
            DrawerHelper.drawSolidRect(graphics, endX, y, 1, h, ColorPattern.WHITE.color);
        }
    }

    // ------------------------------------------------------------------ keyboard

    /**
     * Delete deletes. The transport keys are the editor's — see {@code ESEditor#initKeymap}.
     *
     * <p>This only arrives because this element is {@code setFocusable(true)}: LDLib2's ModularUI
     * focuses the nearest focusable ancestor of whatever was clicked, and with no focus it dispatches
     * only command events, so a plain {@code KEY_DOWN} listener on a non-focusable element never
     * fires.
     */
    private void onKeyDown(UIEvent event) {
        if (event.keyCode == GLFW.GLFW_KEY_DELETE) {
            // only while this widget has the focus, unlike the transport keys: what is selected
            // depends on where you are, and an editor-wide Delete would empty a timeline selection an
            // author had forgotten about while working in another pane
            deleteSelection();
            event.stopPropagation();
        }
    }

    private void onCommand(UIEvent event) {
        var editor = host.getEditor();
        if (editor == null) {
            return;
        }
        if (CommandEvents.UNDO.equals(event.command)) {
            editor.historyView.undo();
            event.stopPropagation();
        } else if (CommandEvents.REDO.equals(event.command)) {
            editor.historyView.redo();
            event.stopPropagation();
        } else if (CommandEvents.SAVE.equals(event.command)) {
            host.saveDocument();
            event.stopPropagation();
        } else if (CommandEvents.COPY.equals(event.command)) {
            if (routeToRow(row -> row.editor().copySubSelection(this, row, stateFor(row)))) {
                event.stopPropagation();
            }
        } else if (CommandEvents.PASTE.equals(event.command)) {
            if (routeToRow(row -> row.editor().pasteSubSelection(this, row, stateFor(row)))) {
                event.stopPropagation();
            }
        }
    }

    /**
     * Hands a command to whichever row owns the author's attention: the active row, then the
     * highlighted one — the two-reference rule {@link #deleteSelection} explains.
     *
     * <p>Paste asks the active row too, not just a row with a selection: copying two markers,
     * clicking elsewhere in the same lane and pasting has to work, and after a paste the active row
     * is the one pasted into, so a second paste goes to the same place.
     */
    private boolean routeToRow(Predicate<ClipTrack> action) {
        ClipTrack active = activeTrack;
        if (active != null && rows.contains(active) && action.test(active)) {
            return true;
        }
        ClipTrack selected = selectedTrack;
        return selected != null && rows.contains(selected) && selected != active && action.test(selected);
    }

    /**
     * Delete goes to whichever row owns a sub-selection; the highlighted row is only the fallback.
     *
     * <p>Two references and not one, because they mean different things: {@link #activeTrack} is
     * "the row the last click was inside", {@link #selectedTrack} is "the row that is drawn
     * highlighted", and a click on a notify sets the first without setting the second. Asking the
     * active row first is what makes Delete take the notify rather than the whole Notifies row.
     */
    public void deleteSelection() {
        ClipTrack active = activeTrack;
        if (active != null
                && rows.contains(active)
                && active.editor().deleteSelection(this, active, stateFor(active))) {
            // a selection that spans rows of one kind went with the active row (PointLaneEditor
            // gathers its siblings'); rows of other kinds that still hold something go too
            for (ClipTrack track : List.copyOf(rows)) {
                if (track != active && track.editor().hasSubSelection(stateFor(track))) {
                    track.editor().deleteSelection(this, track, stateFor(track));
                }
            }
            return;
        }
        ClipTrack selected = selectedTrack;
        if (selected != null && rows.contains(selected) && selected != active) {
            selected.editor().deleteSelection(this, selected, stateFor(selected));
        }
    }

    // ------------------------------------------------------------------ context: history

    @Override
    public TimelineState state() {
        return state;
    }

    @Override
    public boolean writable() {
        return state.writable;
    }

    @Override
    public void pushEdit(String nameKey, Runnable doFn, Runnable undoFn) {
        var editor = host.getEditor();
        if (editor == null) {
            doFn.run();
            return;
        }
        editor.historyView.pushHistory(Component.translatable(nameKey), EditAction.of(doFn, undoFn));
    }

    @Override
    public void pushApplied(String nameKey, Runnable redo, Runnable undo) {
        var editor = host.getEditor();
        if (editor == null) {
            return;
        }
        editor.historyView.pushHistory(Component.translatable(nameKey), EditAction.of(redo, undo), null, false);
    }

    @Override
    public void pushApplied(String nameKey, Object source, Runnable redo, Runnable undo) {
        var editor = host.getEditor();
        if (editor == null) {
            return;
        }
        // the History view merges an entry into the one before it by source and name
        editor.historyView.pushHistory(Component.translatable(nameKey), EditAction.of(redo, undo), source, false);
    }

    @Override
    public void openMenu(float x, float y, TreeBuilder.Menu menu) {
        var editor = host.getEditor();
        if (editor != null) {
            editor.openMenu(this, x, y, menu);
        }
    }

    // ------------------------------------------------------------------ context: lane items

    @Override
    public void registerLaneItem(UIElement element, Runnable reposition) {
        laneItems.add(new LaneItem(element, reposition));
    }

    @Override
    public void refreshLaneLayout() {
        for (LaneItem item : laneItems) {
            item.reposition().run();
        }
    }

    // ------------------------------------------------------------------ context: selection

    @Override
    public void selectTrack(ClipTrack track) {
        clearSubSelections();
        selectedTrack = track;
        activeTrack = track;
        var configurable = track.editor().trackConfigurator(this, track, stateFor(track));
        if (configurable != null) {
            host.details().inspect(configurable);
        } else {
            clearInspection();
        }
    }

    @Override
    public void setActiveTrack(@Nullable ClipTrack track) {
        activeTrack = track;
        selectedTrack = null; // what is selected is an item inside it, not the row
    }

    @Override
    public void selectItemIn(ClipTrack track) {
        boolean rebuild = false;
        for (ClipTrack other : rows) {
            if (other != track) {
                rebuild |= other.editor().clearSubSelection(stateFor(other));
            }
        }
        if (rebuild) {
            requestRebuild();
        }
        setActiveTrack(track);
    }

    @Override
    public void marqueeSelect(float x0, float y0, float x1, float y1, boolean additive) {
        float top = Math.min(y0, y1);
        float bottom = Math.max(y0, y1);
        float left = Math.min(x0, x1);
        float right = Math.max(x0, x1);
        boolean rebuild = false;
        for (ClipTrack track : rows) {
            UIElement lane = laneViews.get(track);
            boolean crossed = lane != null
                    && lane.isDisplayed()
                    && lane.getPositionY() + lane.getSizeHeight() >= top
                    && lane.getPositionY() <= bottom;
            if (crossed) {
                rebuild |= track.editor().selectInRange(this, track, stateFor(track), left, right, additive);
            } else if (!additive) {
                rebuild |= track.editor().clearSubSelection(stateFor(track));
            }
        }
        selectedTrack = null;
        if (rebuild) {
            requestRebuild();
        }
        inspectSelection();
    }

    @Override
    public void inspectSelection() {
        ClipTrack only = null;
        int total = 0;
        for (ClipTrack track : rows) {
            int count = track.editor().subSelectionCount(stateFor(track));
            if (count > 0) {
                total += count;
                only = track;
            }
        }
        if (total == 1) {
            activeTrack = only;
            only.editor().inspectSubSelection(this, only, stateFor(only));
        } else {
            clearInspection();
        }
    }

    @Override
    public List<ClipTrack> rows() {
        return rows;
    }

    @Override
    public ClipTrackUIState stateOf(ClipTrack track) {
        return stateFor(track);
    }

    /**
     * A row with a sub-selection is not highlighted ({@link ClipTrackEditor#hasSubSelection} says
     * why); Photon's {@code isTrackSelected} has the same clause.
     */
    @Override
    public boolean isTrackSelected(ClipTrack track) {
        return selectedTrack == track && !track.editor().hasSubSelection(stateFor(track));
    }

    /**
     * Drops every row's selection and whatever it pushed into the Details pane — what an undo
     * needs, because a restore replaces the objects the rows and the pane are holding.
     *
     * <p>Without this an undo leaves the Details pane editing a {@code Section} the document no
     * longer contains: renaming it there rewrites the live sections' links from a name not on
     * screen, and every other row of that pane silently does nothing. Likewise a selected segment
     * replaced by the restore refuses every edit, because the document cannot find its slot.
     */
    public void dropSelections() {
        clearSubSelections();
        selectedTrack = null;
        activeTrack = null;
        clearInspection();
        requestRebuild();
    }

    /** Drops every row's sub-selection; rebuilds only if one of them had backing elements. */
    private void clearSubSelections() {
        boolean rebuild = false;
        for (ClipTrack track : rows) {
            rebuild |= track.editor().clearSubSelection(stateFor(track));
        }
        if (rebuild) {
            requestRebuild();
        }
    }

    // ------------------------------------------------------------------ context: inspector

    @Override
    public void inspectProperty(ClipTrack track, IConfigurable configurable) {
        // whatever the previous inspection put the gizmo on goes first; the pane builds the new
        // rows on its next tick, and a row that wants the gizmo asks for it then
        host.preview().focusTransform(null, null);
        host.details().inspect(configurable);
    }

    @Override
    public void clearInspection() {
        host.preview().focusTransform(null, null);
        host.details().inspectDefault();
    }

    // ------------------------------------------------------------------ context: preview / scrub

    @Override
    public void refreshPreview() {
        host.preview().refresh();
    }

    @Override
    @Nullable
    public BoneLocator previewBones() {
        return host.preview().bones();
    }

    @Override
    @Nullable
    public ESObject previewBody() {
        return host.preview().body();
    }

    @Override
    @Nullable
    public Skeleton previewSkeleton() {
        return host.preview().skeleton();
    }

    @Override
    public void focusTransform(@Nullable ITransform target, @Nullable TimelineHost.GizmoDrag drag) {
        host.preview().focusTransform(target, drag);
    }

    @Override
    public void beginScrub() {
        scrubWasPlaying = state.isPlaying();
        if (scrubWasPlaying) {
            host.preview().pause();
        }
    }

    @Override
    public void endScrub() {
        if (scrubWasPlaying) {
            host.preview().play();
        }
        scrubWasPlaying = false;
    }

    // ------------------------------------------------------------------ context: posing

    @Override
    public int keyPosedBones() {
        return host.keyPosedBones();
    }

    /** Whether the viewport holds un-keyed poses — a clip editor's affair; nothing else has any. */
    @Override
    public boolean hasPosedBones() {
        return false;
    }
}
