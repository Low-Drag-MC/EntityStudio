package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipEditorState;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipEditorView;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.ScrollDisplay;
import com.lowdragmc.lowdraglib2.gui.ui.data.ScrollerMode;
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
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The clip timeline — transport bar over a header column and a lane column.
 *
 * <p>Structurally Photon's {@code FXTimelineView}, and deliberately so; the previous version of
 * this widget was a single immediate-mode canvas that painted every row, every item, the header
 * column and the ruler in one draw call and hit-tested by arithmetic. It had no event bubbling, no
 * culling, no styling, and <b>no scrollbars</b>.
 *
 * <h2>The three mechanisms worth knowing</h2>
 *
 * <ol>
 *   <li><b>Two parallel {@link ScrollerView}s, cross-synced.</b> The header column and the lane
 *       column are separate scrollers with identical row heights, kept level by copying one's
 *       scroll value to the other behind a re-entrancy flag. Only the lane column shows a bar; the
 *       header column reserves the same 8px at the bottom that the horizontal bar occupies, so the
 *       two never drift by a row.</li>
 *   <li><b>Horizontal pan is a scalar, not layout scroll.</b> {@link #viewStart} is a time, and the
 *       horizontal {@link Scroller} writes it. Nothing is laid out horizontally; lane children are
 *       absolutely positioned and repositioned from it.</li>
 *   <li><b>{@link #registerLaneItem}.</b> Every lane child registers a reposition callback. Zoom,
 *       pan and a drag that mutates a time all re-run those callbacks. <b>That is why a drag needs
 *       no rebuild</b> — and it has to need none, because a rebuild would destroy the very element
 *       the mouse is dragging.</li>
 * </ol>
 */
public class ClipTimelineView extends UIElement implements ClipTimelineContext {

    /** Tall enough for a {@code Button}, which is 14 by default and no longer overridden. */
    private static final float TRANSPORT_HEIGHT = 18f;
    private static final float RULER_HEIGHT = 14f;
    private static final float HSCROLL_HEIGHT = 8f;
    private static final float ROW_GAP = 1f;
    private static final float MIN_SCALE = 4f;
    private static final float MAX_SCALE = 4000f;
    private static final float DEFAULT_SCALE = 120f;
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

    private final ClipEditorState state;
    private final ClipEditorView view;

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
    /** What {@link #rowSignature()} said when the rows were last built. */
    private String builtSignature = "";
    /** How many times the rows have been rebuilt — a test hook; a rebuild per tick is a bug. */
    private int rebuilds;
    /** The fit is deferred until the pane has a width — measuring before layout gives nonsense. */
    private boolean fitted;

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

    public ClipTimelineView(ClipEditorState state, ClipEditorView view) {
        this.state = state;
        this.view = view;
        setId("es_clip_timeline");
        addClass("es-clip-timeline");
        setFocusable(true);   // without this ModularUI never sends KEY_DOWN here; see onKeyDown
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
        state.addListener(this::onStateChanged);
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

        // ⚠️ No layout override on any button in this bar; see ClipEditorView.buildToolbar.
        Button play = new Button();
        play.setOnClick(e -> togglePlay()).setId("es_clip_play");
        // the label flips live rather than being rebuilt, the way Photon's transport does it
        play.addEventListener(UIEvents.TICK, e -> play.text.setText(Component.translatable(
                state.isPlaying() ? "es.clip.transport.pause" : "es.clip.transport.play")));

        Button stop = new Button();
        stop.setText("es.clip.transport.stop").setOnClick(e -> view.preview().stop())
                .setId("es_clip_stop");

        Label readout = new Label();
        readout.setId("es_clip_time");
        readout.bindDataSource(SupplierDataSource.of(() -> Component.literal(
                String.format(Locale.ROOT, "%.3f / %.3fs  f%d",
                        state.playhead(), state.document.duration(), state.frameOf(state.playhead())))));
        readout.textStyle(style -> style.textColor(ColorPattern.LIGHT_GRAY.color)
                .textAlignVertical(com.lowdragmc.lowdraglib2.gui.ui.data.Vertical.CENTER));
        readout.layout(l -> l.width(104).heightPercent(100));

        Toggle snap = new Toggle();
        snap.noText().setOn(state.snapToFrames(), false).setOnToggleChanged(state::setSnapToFrames)
                .setId("es_clip_snap")
                .layout(l -> {
                    l.width(11);
                    l.height(11);
                });
        // ⚠️ Read back every tick, like the play button's label above. The SAME setting also has a
        // row in Basic Settings, and a toggle that only ever writes shows its own last click rather
        // than the value — two controls over one field, disagreeing.
        snap.addEventListener(UIEvents.TICK, e -> snap.setOn(state.snapToFrames(), false));
        snap.style(style -> style.tooltips(Component.translatable("es.clip.snap.tips")));

        UIElement spacer = new UIElement();
        spacer.layout(l -> l.flex(1));

        Button fit = new Button();
        fit.setText("es.clip.transport.fit").setOnClick(e -> fitToClip()).setId("es_clip_fit");
        Button zoomOut = new Button();
        zoomOut.setText("es.clip.transport.zoom_out")
                .setOnClick(e -> zoomBy(1f / 1.4f)).setId("es_clip_zoom_out");
        Button zoomIn = new Button();
        zoomIn.setText("es.clip.transport.zoom_in")
                .setOnClick(e -> zoomBy(1.4f)).setId("es_clip_zoom_in");

        bar.addChildren(play, stop, readout, snap, spacer, fit, zoomOut, zoomIn);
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
                .verticalScrollDisplay(ScrollDisplay.NEVER)      // only the lane column shows a bar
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
        // ONE continuous playhead over the ruler and every lane, so it reads as a single line
        // instead of a segment per row — and the marquee with it, for the same reason: this is the
        // only overlay drawn after every row, so nothing can be painted over it. See setMarquee.
        column.style(style -> style.overlayTexture((graphics, mouseX, mouseY, x, y, w, h, partialTick) -> {
            float lanes = Math.max(0, h - HSCROLL_HEIGHT);
            drawPlayhead(graphics, x, y, w, lanes);
            drawMarquee(graphics, x, y, w, lanes);
        }));

        ruler.setId("es_clip_ruler");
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
        ruler.addEventListener(UIEvents.MOUSE_WHEEL, this::zoom);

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

        hScroll.setId("es_clip_hscroll");
        hScroll.headButton.setDisplay(false);
        hScroll.tailButton.setDisplay(false);
        hScroll.setRange(0, 0.0001f).setValue(0f, false)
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
     * Photon's per-tick order ({@code FXTimelineView:200-207}): scroll extent, record poll,
     * structural staleness, then reposition — reposition last, so it runs after anything that
     * rebuilt.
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
        // Every tick, not only on zoom/pan. A box built this frame has not been laid out yet, so its
        // height reads 0 and every keyframe in it hides itself — and without a second pass nothing
        // would ask again. Photon re-runs it per tick for the same reason.
        refreshLaneLayout();
    }

    /**
     * Rebuilds when the row SET, or an expanded box's element set, no longer matches the document.
     *
     * <p>Two different things and both are needed. Photon only has the second
     * ({@code syncBoxStructures}) because its tracks are an authored list that cannot change behind
     * the UI's back; ours are <b>derived</b> from the document, so record mode writing a correction
     * on a joint that had none adds a row nobody asked for.
     *
     * <p>⚠️ Neither of them looks at a lane's <i>contents</i>. A lane draws its notifies and its
     * keyframe dots straight from the model every frame, so adding one changes nothing structural
     * and costs no rebuild — which is the whole reason point markers are drawn rather than built.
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

    private void onStateChanged() {
        // the playhead moving is not a structural change; only redraws, which happen anyway
    }

    // ------------------------------------------------------------------ rebuild

    public void requestRebuild() {
        rebuildRequested = true;
    }

    /** Which rows exist right now, as one string. Structure only — see {@link #syncRowStructure}. */
    private String rowKeys() {
        StringBuilder out = new StringBuilder();
        for (ClipTrack track : ClipTrack.flatten(buildRoots(), track -> stateFor(track).expanded)) {
            out.append(track.key()).append('\n');
        }
        return out.toString();
    }

    private void rebuild() {
        rebuilds++;
        laneItems.clear();
        laneViews.clear();
        headersContainer.clearAllChildren();
        lanesContainer.clearAllChildren();

        rows = ClipTrack.flatten(buildRoots(), track -> stateFor(track).expanded);
        builtSignature = rowKeys();
        for (ClipTrack track : rows) {
            addRow(track);
        }
        refreshLaneLayout();
    }

    /**
     * One row: a header and a lane, plus — when it is expanded — <b>a second pair of rows</b>.
     *
     * <p>⚠️ A pair, not a taller row. Photon adds one extra child to each column
     * ({@code FXTimelineView:1052-1059}) and shows or hides both together, so the two independent
     * scrollers stay level by construction. The first version of this file made the single row
     * taller instead, which is why it had nowhere to put a channel list and why an expanded row's
     * label floated in an empty rectangle.
     */
    private void addRow(ClipTrack track) {
        ClipTrackUIState rowState = stateFor(track);
        ClipTrackEditor editor = track.editor();
        UIElement expandedLeft = null;
        UIElement expandedRight = null;
        if (editor.isExpandable()) {
            expandedLeft = expandedWrapper("es_clip_expand_left_" + safeKey(track), rowState);
            UIElement left = editor.buildExpandedLeft(this, track, rowState);
            if (left != null) {
                expandedLeft.addChild(left.layout(l -> l.flex(1)));
            }
            expandedRight = expandedWrapper("es_clip_expand_right_" + safeKey(track), rowState);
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
        headersContainer.addChild(buildHeaderRow(track, rowState, expandedLeft, expandedRight));
        UIElement lane = editor.buildLane(this, track, rowState);
        laneViews.put(track, lane);
        lanesContainer.addChild(lane);
        if (expandedLeft != null) {
            headersContainer.addChild(expandedLeft);
            lanesContainer.addChild(expandedRight);
        }
    }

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

    private static String safeKey(ClipTrack track) {
        return track.key().replace(':', '_').replace(' ', '_');
    }

    /**
     * The row tree: Unreal's roots, in Unreal's order.
     *
     * <p>Notifies / Curves / Additive Layer Tracks, and <b>no row for the animation's own bone
     * curves</b> — {@code AnimModel_AnimSequenceBase.cpp:165-188} creates no root for them either.
     * The fourth root Unreal has, Attributes, is not here: a bone-scoped value of an arbitrary type
     * has no consumer in this project yet, and a row that can be filled in but never read is worse
     * than no row.
     *
     * <p>Derived from the document on every rebuild, never stored: a track is a cheap value object
     * and the mutable per-row state is keyed by {@link ClipTrack#key()}, so a rebuild costs the
     * rows nothing they cannot get back.
     */
    private List<ClipTrack> buildRoots() {
        List<ClipTrack> roots = new ArrayList<>();
        var document = state.document;

        List<ClipTrack> notifyLanes = new ArrayList<>();
        for (int lane = 0; lane < document.notifyLaneCount(); lane++) {
            notifyLanes.add(new NotifyTrack(lane));
        }
        roots.add(new ClipTrack.Group("notifies",
                Component.translatable("es.clip.timeline.notifies"),
                "es.clip.timeline.add_notify", 0,
                notifyLanes,
                writable() ? () -> {
                    ClipTrack lane = new NotifyTrack(0);
                    NotifyTrackEditor.INSTANCE.addNotify(this, lane, stateFor(lane),
                            snapKeyTime(playhead(), false));
                } : null));

        List<ClipTrack> curveRows = new ArrayList<>();
        for (var curve : document.curves()) {
            curveRows.add(new CurveTrack(curve));
        }
        roots.add(new ClipTrack.Group("curves",
                Component.translatable("es.clip.timeline.curves"),
                "es.clip.timeline.add_curve", 0, curveRows,
                writable() ? () -> CurveTrackEditor.INSTANCE.addCurve(this) : null));

        List<ClipTrack> additiveRows = new ArrayList<>();
        for (String joint : document.additiveJoints()) {
            additiveRows.add(AdditiveTrack.Joint.of(document, joint));
        }
        roots.add(new ClipTrack.Group("additive",
                Component.translatable("es.clip.timeline.additive"),
                "es.clip.timeline.add_additive", 0, additiveRows,
                // A joint has to be picked first — from the Skeleton Tree, or by clicking a bone.
                // There is no sensible default: "which bone" is the entire content of the request,
                // and a picker listing sixty-five joints is a worse way to answer it than the tree
                // already open beside this. Nothing happens when nothing is focused, which is what
                // the button's tooltip says.
                writable() ? () -> AdditiveTrackEditor.addJoint(this, state.focusedJoint()) : null));
        // ⚠️ LAST, and its own root rather than a second lane under "Notifies".
        //
        // Its own root because putting a thing that never fires under a heading that means "these
        // fire" is how an author comes to believe a marker does something — Unreal draws markers in
        // its notify panel, but its notify root is not a group with an add-button labelled Notify;
        // ours is.
        //
        // Last because Notifies / Curves / Additive Layer Tracks is Unreal's set in Unreal's order,
        // and a clip using no sync markers should not have the three rows it does use pushed down by
        // two it does not. That is not hypothetical: inserted second, this pushed the correction row
        // past the bottom of the viewport and the authoring scenario stopped being able to click it.
        roots.add(new ClipTrack.Group("sync_markers",
                Component.translatable("es.clip.timeline.sync_markers"),
                "es.clip.timeline.add_marker", 0,
                List.of(new MarkerTrack()),
                writable() ? () -> {
                    ClipTrack lane = new MarkerTrack();
                    MarkerTrackEditor.INSTANCE.addAt(this, lane, stateFor(lane),
                            snapKeyTime(playhead(), false));
                } : null));
        return roots;
    }

    private UIElement buildHeaderRow(ClipTrack track, ClipTrackUIState rowState,
                                     @Nullable UIElement expandedLeft, @Nullable UIElement expandedRight) {
        UIElement row = new UIElement();
        row.setId("es_clip_header_" + safeKey(track));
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
        // Background, hover and selection all come from the stylesheet (`.es-clip-track-header`),
        // so the class is load-bearing rather than decorative. Synced on the row's own tick because
        // selection changes without a rebuild — and addClass/removeClass are no-ops when the set
        // already agrees, so this is a boolean compare per row per tick.
        row.addEventListener(UIEvents.TICK, e -> {
            if (isTrackSelected(track)) {
                row.addClass("__selected__");
            } else {
                row.removeClass("__selected__");
            }
        });

        // ⚠️ Two different expansions, and only one of them costs a rebuild.
        //
        // A row with CHILDREN changes which rows exist, so it has to rebuild. A row with a curve box
        // already built both halves of its pair above, so opening it is a `setDisplay` — Photon's
        // toggle does exactly that ({@code FXTimelineView:1132-1137}) and it is why opening a curve
        // does not tear down and re-create every element on screen.
        boolean hasChildren = !track.children().isEmpty();
        if (hasChildren || expandedLeft != null) {
            Toggle expand = new Toggle();
            expand.noText().setOn(rowState.expanded, false).setOnToggleChanged(on -> {
                rowState.expanded = on;
                if (hasChildren) {
                    requestRebuild();
                } else {
                    expandedLeft.setDisplay(on);
                    if (expandedRight != null) {
                        expandedRight.setDisplay(on);
                    }
                }
            });
            expand.getToggleStyle()
                    .baseTexture(IGuiTexture.EMPTY)
                    .hoverTexture(IGuiTexture.EMPTY)
                    .markTexture(Icons.DOWN_ARROW_NO_BAR_S_LIGHT)
                    .unmarkTexture(Icons.RIGHT_ARROW_NO_BAR_S_LIGHT);
            expand.setId("es_clip_expand_" + safeKey(track))
                    .layout(l -> {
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
     * The row's view state, created by its own editor the first time it is asked for.
     *
     * <p>Through the editor because the default differs by row kind: Unreal shows its three roots
     * open, and a curve closed — a clip with twenty curves that opened as twenty curve boxes would
     * be unusable on arrival.
     */
    private ClipTrackUIState stateFor(ClipTrack track) {
        return states.computeIfAbsent(track.key(), k -> track.editor().createState());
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
        return x != 0 ? x : ruler.getContentX();   // before the first layout pass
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
        float duration = Math.max(state.document.duration(), 0.05f);
        viewStart = 0f;
        scale = clampScale(laneWidth() / (duration + CONTENT_PAD));
        fitted = true;
        updateHScroll();
        refreshLaneLayout();
    }

    private static float clampScale(float value) {
        return Math.max(MIN_SCALE, Math.min(MAX_SCALE, value));
    }

    @Override
    public void zoom(UIEvent event) {
        float anchor = xToTime(event.x);
        float factor = event.deltaY > 0 ? 1.15f : 1f / 1.15f;
        scale = clampScale(scale * factor);
        viewStart = Math.max(0f, anchor - (event.x - originX()) / scale);
        updateHScroll();
        refreshLaneLayout();
        event.stopPropagation();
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
        hScroll.setValue(viewStart, false);   // false: do not fire our own handler back at us
        hScroll.setScrollBarSize(Math.max(5f, Math.min(99f, visible / total * 100f)));
    }

    private float contentEnd() {
        float end = state.document.duration();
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
     * ⚠️ A 1-pixel {@code drawSolidRect}, not a line.
     *
     * <p>{@code drawLines} with a width of 1 is a quad that straddles two pixel rows as often as it
     * lands on one, so every line in the first version of this widget read as two or three pixels
     * of smear. Photon draws every straight edge in its timeline as a rect and keeps
     * {@code drawLines} for curves ({@code FXTimelineView:258}).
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

    /**
     * Where a dragged key or notify lands: the nearest frame, and <b>anything else already on the
     * timeline</b> — every other key, every notify, the playhead, zero and the clip's end.
     *
     * <p>Photon's {@code snapKeyTick} is the shape being copied, and its candidate list is the whole
     * timeline: every clip's start and end, <b>every keyframe time of every property</b>, every
     * signal, plus zero and the playhead ({@code FXTimelineView:1310-1356}). Ours used to offer only
     * the frame grid, the playhead, zero and the duration — which snaps a key to a <i>number</i> and
     * never to another key. Lining a rotation key up with the translation key beside it, or with the
     * footstep notify above it, was then a matter of hitting the same pixel twice.
     *
     * <p>⚠️ The frame grid is the <b>base</b> answer, not a candidate: with Snap to Frames on, a key
     * lands on a frame unless something within a few pixels is worth more. Whichever candidate is
     * nearest wins, and Ctrl turns all of it off.
     *
     * @param exclude items that must not snap to themselves; see {@link ClipTimelineContext}
     */
    @Override
    public float snapKeyTime(float time, boolean ctrl) {
        return snapKeyTime(time, ctrl, null);
    }

    @Override
    public float snapKeyTime(float time, boolean ctrl, @Nullable java.util.Set<?> exclude) {
        float raw = Math.max(0f, time);
        if (ctrl) {
            return raw;
        }
        float tolerance = SNAP_PX / Math.max(1e-4f, scale);
        float[] best = {state.snap(raw), Math.abs(state.snap(raw) - raw)};
        consider(best, raw, tolerance, state.playhead());
        consider(best, raw, tolerance, 0f);
        consider(best, raw, tolerance, state.document.duration());
        for (ClipDocument.Notify notify : state.document.notifies()) {
            if (exclude == null || !exclude.contains(notify)) {
                consider(best, raw, tolerance, notify.time());
                if (notify.isState()) {
                    consider(best, raw, tolerance, notify.endTime());   // a window's close is a landmark too
                }
            }
        }
        for (ClipDocument.Curve curve : state.document.curves()) {
            considerKeys(best, raw, tolerance, curve, exclude);
        }
        for (ClipDocument.AdditiveChannel channel : state.document.additiveChannels()) {
            considerKeys(best, raw, tolerance, channel, exclude);
        }
        return Math.max(0f, best[0]);
    }

    private static void considerKeys(float[] best, float raw, float tolerance,
                                     ClipDocument.KeyChannel channel, @Nullable java.util.Set<?> exclude) {
        for (ClipDocument.Key key : channel.keys()) {
            if (exclude == null || !exclude.contains(key)) {
                consider(best, raw, tolerance, key.time());
            }
        }
    }

    /** Takes {@code candidate} if it is inside the tolerance and nearer than {@code best}. */
    private static void consider(float[] best, float raw, float tolerance, float candidate) {
        float d = Math.abs(candidate - raw);
        if (d < best[1] && d <= tolerance) {
            best[1] = d;
            best[0] = candidate;
        }
    }

    private void scrubTo(UIEvent event) {
        setPlayhead(snap(xToTime(event.x), event.isCtrlDown()));
    }

    private void togglePlay() {
        if (state.isPlaying()) {
            view.preview().pause();
        } else {
            view.preview().play();
        }
    }

    // ------------------------------------------------------------------ ruler

    private void drawRuler(GuiGraphics graphics, float mouseX, float mouseY,
                           float x, float y, float w, float h, float partialTick) {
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
            DrawerHelper.drawText(graphics, "f" + state.frameOf(t), sx + 2f, y + 2f,
                    TEXT_SCALE, RULER_TEXT, false);
        }
        // the clip's own end, which is rarely where a label falls
        float endX = timeToScreenX(state.document.duration());
        if (endX >= x && endX <= x + w) {
            DrawerHelper.drawSolidRect(graphics, endX, y, 1, h, ColorPattern.WHITE.color);
        }
    }

    // ------------------------------------------------------------------ keyboard

    /**
     * Space plays, Delete deletes.
     *
     * <p>These only arrive because this element is {@code setFocusable(true)} and ModularUI focuses
     * the nearest focusable ancestor of whatever was clicked — with no focus it dispatches
     * <i>only</i> command events, and a plain {@code KEY_DOWN} listener never fires
     * ({@code ModularUI.java:1142-1178}). The previous version of this widget had exactly that
     * listener on a non-focusable element, so not one key ever reached it.
     */
    private void onKeyDown(UIEvent event) {
        if (event.keyCode == GLFW.GLFW_KEY_SPACE) {
            togglePlay();
            event.stopPropagation();
        } else if (event.keyCode == GLFW.GLFW_KEY_DELETE) {
            deleteSelection();
            event.stopPropagation();
        } else if (event.keyCode == GLFW.GLFW_KEY_HOME) {
            setPlayhead(0f);
            event.stopPropagation();
        } else if (event.keyCode == GLFW.GLFW_KEY_END) {
            setPlayhead(state.document.duration());
            event.stopPropagation();
        } else if (event.keyCode == GLFW.GLFW_KEY_LEFT || event.keyCode == GLFW.GLFW_KEY_RIGHT) {
            float frame = 1f / state.frameRate();
            setPlayhead(state.playhead() + (event.keyCode == GLFW.GLFW_KEY_LEFT ? -frame : frame));
            event.stopPropagation();
        }
    }

    private void onCommand(UIEvent event) {
        var editor = view.getEditor();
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
            view.saveDocument();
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
     * Hands a command to whichever row owns the author's attention — the same two-reference rule
     * {@link #deleteSelection} uses, and for the same reason: {@link #activeTrack} is "the row the
     * last click was inside" and {@link #selectedTrack} is "the row drawn highlighted", and clicking
     * a notify sets the first without setting the second.
     *
     * <p>⚠️ Paste asks the active row too, not just a row with a selection — copying two markers,
     * clicking elsewhere in the same lane and pasting has to work, and after a paste the active row
     * is the one that was pasted into, which is what makes a second paste go to the same place.
     */
    private boolean routeToRow(java.util.function.Predicate<ClipTrack> action) {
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
        if (active != null && rows.contains(active)
                && active.editor().deleteSelection(this, active, stateFor(active))) {
            return;
        }
        ClipTrack selected = selectedTrack;
        if (selected != null && rows.contains(selected) && selected != active) {
            selected.editor().deleteSelection(this, selected, stateFor(selected));
        }
    }

    // ------------------------------------------------------------------ context: history

    @Override
    public ClipEditorState state() {
        return state;
    }

    @Override
    public boolean writable() {
        return state.writable;
    }

    @Override
    public void pushEdit(String nameKey, Runnable doFn, Runnable undoFn) {
        var editor = view.getEditor();
        if (editor == null) {
            doFn.run();
            return;
        }
        editor.historyView.pushHistory(Component.translatable(nameKey),
                com.lowdragmc.lowdraglib2.configurator.EditAction.of(doFn, undoFn));
    }

    @Override
    public void pushApplied(String nameKey, Runnable redo, Runnable undo) {
        var editor = view.getEditor();
        if (editor == null) {
            return;
        }
        editor.historyView.pushHistory(Component.translatable(nameKey),
                com.lowdragmc.lowdraglib2.configurator.EditAction.of(redo, undo), null, false);
    }

    @Override
    public void openMenu(float x, float y, TreeBuilder.Menu menu) {
        var editor = view.getEditor();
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
            view.details().inspect(configurable);
        } else {
            clearInspection();
        }
    }

    @Override
    public void setActiveTrack(@Nullable ClipTrack track) {
        activeTrack = track;
        selectedTrack = null;   // what is selected is an item inside it, not the row
    }

    /**
     * ⚠️ A row with a sub-selection is <b>not</b> highlighted.
     *
     * <p>Selecting a notify is not selecting the Notifies row, and drawing both is how an author
     * comes to believe Delete will take the row. Photon's {@code isTrackSelected} has the same
     * clause ({@code FXTimelineView:228-235}).
     */
    @Override
    public boolean isTrackSelected(ClipTrack track) {
        return selectedTrack == track && !track.editor().hasSubSelection(stateFor(track));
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
        view.details().inspect(configurable);
    }

    @Override
    public void clearInspection() {
        view.details().inspectDefault();
    }

    // ------------------------------------------------------------------ context: preview / scrub

    @Override
    public void refreshPreview() {
        view.preview().refresh();
    }

    @Override
    public void beginScrub() {
        scrubWasPlaying = state.isPlaying();
        if (scrubWasPlaying) {
            view.preview().pause();
        }
    }

    @Override
    public void endScrub() {
        if (scrubWasPlaying) {
            view.preview().play();
        }
        scrubWasPlaying = false;
    }

    // ------------------------------------------------------------------ context: posing

    @Override
    public int keyPosedBones() {
        return view.keyPosedBones();
    }

    @Override
    public boolean hasPosedBones() {
        return state.document.hasPosedBones();
    }

    // ------------------------------------------------------------------ test hooks

    /** Rows currently on screen, top to bottom — used by the client autotest harness. */
    public List<ClipTrack> visibleRows() {
        return rows;
    }

    /** The lane element of a row — used by the client autotest harness. */
    @Nullable
    public UIElement laneOf(ClipTrack track) {
        return laneViews.get(track);
    }

    /** Total height the rows want, so a test can prove the list overflows its viewport. */
    public float contentHeight() {
        return lanesContainer.getSizeHeight();
    }

    /** The lane viewport's height — compare with {@link #contentHeight()}. */
    public float viewportHeight() {
        return laneScroller.viewPort.getContentHeight();
    }

    /** The vertical scroller, so a test can prove it scrolls to the bottom. */
    public Scroller verticalScroller() {
        return laneScroller.verticalScroller;
    }

    /** @see #rebuilds */
    public int rebuildCount() {
        return rebuilds;
    }

    /**
     * The selection rectangle currently being dragged as {@code {x0, y0, x1, y1}}, or null.
     *
     * <p>A test hook, and the thing worth asking: the marquee is drawn, not built, so a scenario
     * cannot find it in the tree — and whether it is the <b>host</b> that holds it is exactly what
     * decides whether it ends up underneath the rows below its own lane.
     */
    @Nullable
    public float[] marqueeForTest() {
        return marquee ? new float[]{marqueeX0, marqueeY0, marqueeX1, marqueeY1} : null;
    }

    /** Which rows exist, as one string — a test hook, so a spurious rebuild can be diffed. */
    public String rowSignatureForTest() {
        return rowKeys();
    }

    /** A row's UI state — a test hook, so a scenario can assert a selection it just made. */
    public ClipTrackUIState stateForTest(ClipTrack track) {
        return stateFor(track);
    }

    public Scroller horizontalScroller() {
        return hScroll;
    }
}
