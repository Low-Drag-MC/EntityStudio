package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.ScrollDisplay;
import com.lowdragmc.lowdraglib2.gui.ui.data.ScrollerMode;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.DrawerHelper;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import dev.vfyjxf.taffy.style.TaffyPosition;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * A row whose content is <b>float curves</b> — Unreal's {@code FAnimTimelineTrack_Curve}, which is
 * the base of both timeline rows that hold keys: {@code FAnimTimelineTrack_FloatCurve} (the Curves
 * column) and {@code FAnimTimelineTrack_TransformCurve} / {@code _VectorCurve} (Additive Layer
 * Tracks). Sharing them is Unreal's own structure, not a shortcut: the base holds
 * {@code TArray<const FRichCurve*> Curves}, a per-index colour and a per-index name, and the two
 * subclasses differ only in <i>which</i> curves they hand it
 * ({@code AnimTimelineTrack_Curve.h:19-46}, {@code AnimTimelineTrack_TransformCurve.cpp:22-37}).
 *
 * <p>The <b>interaction</b> is Photon's {@code AnimationTrackEditor}, method for method: a collapsed
 * lane of drawn dots, an expanded pair whose left half lists the curves and whose right half is a
 * graph with real keyframe elements, marquee selection, group drag, and a record poll.
 *
 * <h2>What is an element and what is drawn</h2>
 *
 * <blockquote>A point marker on a <b>collapsed</b> lane is drawn and hit-tested by distance. A
 * keyframe inside the <b>expanded</b> graph is an element, because it is positioned in two
 * dimensions and needs its own drag.</blockquote>
 *
 * <p>That is Photon's actual rule and the first version of this editor had it backwards, which is
 * where the flicker came from: an element cannot be clicked on the frame it was created, because it
 * has not been laid out yet.
 *
 * <h2>⚠️ A key belongs to a channel, not to a component</h2>
 *
 * <p>Unreal's transform curve is nine <i>independent</i> {@code FRichCurve}s, so Translation.X may
 * carry a key where Translation.Y does not. Ours cannot: a {@link ClipDocument.KeyChannel} is glTF's
 * shape — one time array, {@code components()} values per key — because that is what
 * {@link com.lowdragmc.entitystudio.core.clip.Track} and the file format store.
 *
 * <p>The consequence is visible and worth knowing: dragging the X dot sideways moves Y and Z with
 * it, because they are the same key. Dragging it up and down moves X alone. Splitting them would
 * mean three tracks per vector on disk, which is a data-format change and not a UI one.
 */
public abstract class CurveRowEditor extends ClipTrackEditor {

    /** X / Y / Z, the way Unreal colours a transform curve ({@code TransformCurve.cpp:39-49}). */
    protected static final int[] AXIS_COLORS = {0xFFE05050, 0xFF50C878, 0xFF5080E0};
    /** A single unnamed float curve — Unreal uses the curve's own colour; ours have none. */
    protected static final int FLOAT_COLOR = 0xFFE0C060;

    private static final int LANE_BG = 0xFF1A1A1A;
    private static final int LANE_SELECTED = 0x22FFFFFF;
    private static final int BOX_BG = 0xFF101010;
    private static final int GRID = 0x22FFFFFF;
    private static final int MIDLINE = 0x33FFFFFF;
    private static final int KEY_COLOR = 0xFFE0A030;
    private static final int KEY_SELECTED = 0xFFFFFFFF;
    private static final int HANDLE_COLOR = 0xFF60D060;

    /** Hit box of a keyframe / handle element; a smaller square is drawn centred inside it. */
    private static final float KEY_ELEM_SIZE = ClipTimelineContext.KEY_HIT_PX * 2;
    /** Sampling step of a curve polyline, in pixels. */
    private static final float POLY_STEP_PX = 2f;
    /** Two keys may not be dragged closer together than this — {@link ClipDocument} rejects a tie. */
    private static final float MIN_KEY_GAP = ClipDocument.TIME_EPSILON * 4f;

    // ------------------------------------------------------------------ the row's curves

    /**
     * One drawable/editable curve: a component of a channel, with what to call it and what colour to
     * draw it. Unreal's {@code GetCurveColor(i)} / {@code GetFullCurveName(i)} in one object.
     */
    public record CurveRef(ClipDocument.KeyChannel channel, int component, Component label, int color) {
    }

    /** Which curves this row shows. Rebuilt from the document on demand — never cached. */
    protected abstract List<CurveRef> curvesOf(ClipTimelineContext ctx, ClipTrack track);

    /** Whether the author may edit these curves at all (a read-only clip says no). */
    protected boolean editable(ClipTimelineContext ctx, ClipTrack track) {
        return ctx.writable();
    }

    // ------------------------------------------------------------------ state

    public static class CurveRowUIState extends ClipTrackUIState {
        /** Index into {@link #curvesOf} that the graph shows alone, or -1 for all of them. */
        int soloCurve = -1;
        /** Selected keys as {@code curveIndex<<32 | keyIndex} — by index, because a snapshot
         *  restore builds new {@link ClipDocument.Key} objects and an object reference would dangle. */
        final Set<Long> selectedKeys = new HashSet<>();
        /** The primary key; tangent handles appear only when the selection is exactly this one. */
        int selCurve = -1;
        int selKey = -1;
        /** True once the author clicked something inside this row — suppresses the row highlight. */
        boolean explicitSelection;
        /** The graph's vertical extent. View state: the document has no opinion about it. */
        float rangeMin = -1f;
        float rangeMax = 1f;
        boolean rangeFitted;

        // drag
        int dragCurve = -1;
        int dragKey = -1;
        /** 0 = the key itself, 1 = its in-handle, 2 = its out-handle. */
        int dragHandle;
        boolean groupDrag;
        @Nullable
        Map<ClipDocument.KeyChannel, List<ClipDocument.KeySnapshot>> dragSnapshot;
        final Map<Long, Vector2f> dragOrigins = new HashMap<>();

        // marquee
        boolean marquee;
        boolean marqueeAdditive;
        float mX0;
        float mY0;
        float mX1;
        float mY1;

        /** Key count of the graph at its last build; a mismatch means its elements are stale. */
        long builtSignature;

        // record mode
        /** Last value seen per curve — the reference the poll diffs the live pose against. */
        final Map<Integer, Float> recordLast = new HashMap<>();
        /** Last polled playhead; a change means the time moved, so nothing may be written. */
        float recordLastTime = Float.NaN;
        @Nullable
        Map<ClipDocument.KeyChannel, List<ClipDocument.KeySnapshot>> recordSnapshot;
        boolean recordDirty;
    }

    @Override
    public CurveRowUIState createState() {
        return new CurveRowUIState();
    }

    @Override
    public boolean isExpandable() {
        return true;
    }

    private static long encode(int curve, int key) {
        return ((long) curve << 32) | (key & 0xffffffffL);
    }

    private static int curveOf(long id) {
        return (int) (id >>> 32);
    }

    private static int keyOf(long id) {
        return (int) id;
    }

    /** Shift or Ctrl: toggle membership rather than replace the selection. */
    private static boolean additive(UIEvent e) {
        return e.isShiftDown() || e.isCtrlDown();
    }

    // ------------------------------------------------------------------ collapsed lane

    @Override
    public UIElement buildLane(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        CurveRowUIState st = (CurveRowUIState) state;
        UIElement lane = new UIElement();
        lane.setId("es_clip_lane_" + safeKey(track));
        lane.addClass("es-clip-lane");
        lane.layout(l -> {
            l.widthPercent(100);
            l.height(ClipTimelineContext.ROW_HEIGHT);
        });
        lane.setOverflowVisible(false);
        lane.style(style -> style
                // ⚠️ Content in the BACKGROUND. The overlay paints over every child element, so a
                // grid drawn there is a grid drawn on top of the keyframes — which is exactly what
                // "关键点渲染在 track 的线框下面" was.
                .backgroundTexture((graphics, mx, my, x, y, w, h, partialTick) -> {
                    DrawerHelper.drawSolidRect(graphics, x, y, w, h, LANE_BG);
                    if (ctx.isTrackSelected(track)) {
                        DrawerHelper.drawSolidRect(graphics, x, y, w, h, LANE_SELECTED);
                    }
                    drawLaneContent(ctx, graphics, track, st, x, y, w, h);
                })
                .overlayTexture((graphics, mx, my, x, y, w, h, partialTick) ->
                        ctx.drawPlayhead(graphics, x, y, w, h)));
        lane.addEventListener(UIEvents.MOUSE_WHEEL, ctx::zoom);
        lane.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button == 0) {
                ctx.selectTrack(track);
            } else if (e.button == 1) {
                TreeBuilder.Menu menu = TreeBuilder.Menu.start();
                buildTrackMenu(menu, ctx, track, st);
                ctx.openMenu(e.x, e.y, menu);
                e.stopPropagation();
            }
        });
        lane.addEventListener(UIEvents.DOUBLE_CLICK, e -> onLaneDoubleClick(ctx, track, st, e));
        return lane;
    }

    /**
     * The collapsed row: a faint preview of each curve plus a dot per key.
     *
     * <p>Both, because they answer different questions. The dots say <i>where</i> the keys are — the
     * thing an author scans a timeline for. The preview says what the curve <i>does</i> between
     * them, which is what Unreal draws in its outliner row and what a row of bare diamonds cannot
     * tell you.
     */
    protected void drawLaneContent(ClipTimelineContext ctx, GuiGraphics graphics, ClipTrack track,
                                   CurveRowUIState st, float x, float y, float width, float height) {
        List<CurveRef> curves = curvesOf(ctx, track);
        float[] range = laneRange(ctx, curves);
        for (CurveRef curve : curves) {
            drawPolyline(ctx, graphics, curve, x, y + 1, width, height - 2, range[0], range[1], 0x66);
        }
        for (CurveRef curve : curves) {
            for (ClipDocument.Key key : curve.channel().keys()) {
                float kx = ctx.timeToScreenX(key.time());
                if (kx < x || kx > x + width) {
                    continue;
                }
                DrawerHelper.drawSolidRect(graphics, kx - 1.5f, y + height / 2f - 1.5f, 3, 3, KEY_COLOR);
            }
        }
    }

    /** Vertical extent that fits every key of the row, with a little air. Only used by the lane. */
    private float[] laneRange(ClipTimelineContext ctx, List<CurveRef> curves) {
        float min = Float.MAX_VALUE;
        float max = -Float.MAX_VALUE;
        for (CurveRef curve : curves) {
            for (ClipDocument.Key key : curve.channel().keys()) {
                float v = key.value()[curve.component()];
                min = Math.min(min, v);
                max = Math.max(max, v);
            }
        }
        if (min > max) {
            return new float[]{-1f, 1f};
        }
        float pad = Math.max(1e-3f, (max - min) * 0.15f);
        return new float[]{min - pad, max + pad};
    }

    /**
     * Double-clicking the collapsed lane opens the row and selects the nearest key.
     *
     * <p>Photon's discovery path ({@code AnimationTrackEditor:516-580}). It is deliberately the
     * <i>only</i> thing a collapsed lane does with a double-click: <b>adding</b> a key happens in
     * the graph, where the author can see what value they are adding — which is the whole of
     * complaint 4.
     */
    private void onLaneDoubleClick(ClipTimelineContext ctx, ClipTrack track, CurveRowUIState st, UIEvent e) {
        List<CurveRef> curves = curvesOf(ctx, track);
        int bestCurve = -1;
        int bestKey = -1;
        float bestDist = ClipTimelineContext.KEY_HIT_PX + 1;
        for (int c = 0; c < curves.size(); c++) {
            List<ClipDocument.Key> keys = curves.get(c).channel().keys();
            for (int k = 0; k < keys.size(); k++) {
                float d = Math.abs(e.x - ctx.timeToScreenX(keys.get(k).time()));
                if (d < bestDist) {
                    bestDist = d;
                    bestCurve = c;
                    bestKey = k;
                }
            }
        }
        st.expanded = true;
        if (bestCurve >= 0) {
            st.selectedKeys.clear();
            st.selectedKeys.add(encode(bestCurve, bestKey));
            st.selCurve = bestCurve;
            st.selKey = bestKey;
            st.explicitSelection = true;
            ctx.setActiveTrack(track);
        }
        ctx.requestRebuild();
        e.stopPropagation();
    }

    // ------------------------------------------------------------------ expanded left: the curve list

    @Override
    public UIElement buildExpandedLeft(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        CurveRowUIState st = (CurveRowUIState) state;
        ScrollerView scroller = new ScrollerView();
        scroller.setId("es_clip_curve_list_" + safeKey(track));
        scroller.addClass("es-clip-curve-list");
        scroller.getLayout().widthPercent(100);   // height comes from the host wrapper's flex(1)
        scroller.scrollerStyle(s -> s.mode(ScrollerMode.VERTICAL)
                .verticalScrollDisplay(ScrollDisplay.AUTO)
                .horizontalScrollDisplay(ScrollDisplay.NEVER));
        scroller.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button == 0) {
                st.soloCurve = -1;   // empty space below the rows: show every curve again
                ctx.refreshLaneLayout();
            }
            e.stopPropagation();
        });

        UIElement list = new UIElement();
        list.layout(l -> {
            l.widthPercent(100);
            l.flexDirection(FlexDirection.COLUMN);
            l.gapAll(1);
            l.paddingAll(1);
        });
        List<CurveRef> curves = curvesOf(ctx, track);
        for (int i = 0; i < curves.size(); i++) {
            list.addChild(buildCurveRow(ctx, track, st, curves.get(i), i));
        }
        scroller.addScrollViewChild(list);
        return scroller;
    }

    /** One line of the curve list: a colour chip, the name, and the value at the playhead. */
    private UIElement buildCurveRow(ClipTimelineContext ctx, ClipTrack track, CurveRowUIState st,
                                    CurveRef curve, int index) {
        UIElement row = new UIElement();
        row.setId("es_clip_curve_row_" + safeKey(track) + "_" + index);
        row.addClass("es-clip-curve-row");
        row.layout(l -> {
            l.widthPercent(100);
            l.height(11);
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(2);
            l.paddingLeft(2);
        });
        row.addEventListener(UIEvents.TICK, e -> {
            if (st.soloCurve == index) {
                row.addClass("__selected__");
            } else {
                row.removeClass("__selected__");
            }
        });
        row.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button == 0) {
                // click the row you are already soloing to go back to all of them
                st.soloCurve = st.soloCurve == index ? -1 : index;
                st.selectedKeys.clear();
                st.selCurve = -1;
                st.selKey = -1;
                ctx.setActiveTrack(track);
                ctx.inspectProperty(track, channelConfigurator(ctx, track, curve.channel()));
                ctx.requestRebuild();
                e.stopPropagation();
            }
        });

        UIElement chip = new UIElement();
        chip.layout(l -> {
            l.width(3);
            l.heightPercent(100);
        });
        chip.style(style -> style.backgroundTexture(
                new com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture(curve.color())));

        Label label = new Label();
        label.setValue(curve.label());
        label.textStyle(style -> style.textColor(ColorPattern.LIGHT_GRAY.color));
        ClipTimelineContext.styleLabel(label);
        label.layout(l -> l.flex(1).heightPercent(100));

        Label value = new Label();
        value.bindDataSource(com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource.of(
                () -> Component.literal(String.format(Locale.ROOT, "%.3f",
                        ctx.state().document.sampleComponent(curve.channel(), curve.component(),
                                ctx.playhead())))));
        value.textStyle(style -> style.textColor(ColorPattern.GRAY.color));
        ClipTimelineContext.styleLabel(value);
        value.layout(l -> l.width(30).heightPercent(100));

        row.addChildren(chip, label, value);
        return row;
    }

    // ------------------------------------------------------------------ expanded right: the graph

    @Override
    public UIElement buildExpandedRight(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        CurveRowUIState st = (CurveRowUIState) state;
        List<CurveRef> curves = curvesOf(ctx, track);
        fitRangeOnce(st, curves);

        UIElement container = new UIElement();
        container.setId("es_clip_curve_box_" + safeKey(track));
        container.addClass("es-clip-curve-box");
        container.layout(l -> l.widthPercent(100));   // height from the host wrapper's flex(1)
        container.setOverflowVisible(false);

        UIElement box = new UIElement();
        box.layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
        });
        box.style(style -> style
                .backgroundTexture((graphics, mx, my, x, y, w, h, partialTick) ->
                        drawGraph(ctx, graphics, track, st, x, y, w, h))
                .overlayTexture((graphics, mx, my, x, y, w, h, partialTick) -> {
                    ctx.drawPlayhead(graphics, x, y, w, h);
                    drawKeyTooltip(ctx, graphics, track, st, mx, my, x, y, w, h);
                    if (st.marquee) {
                        drawMarquee(graphics, st);
                    }
                }));
        container.addChild(box);

        for (int c = 0; c < curves.size(); c++) {
            if (!shows(st, c)) {
                continue;
            }
            for (int k = 0; k < curves.get(c).channel().keyCount(); k++) {
                box.addChild(buildKeyElement(ctx, track, st, c, k, box));
            }
        }
        // two handle elements that float to whichever single key is selected — in first, out on top
        box.addChild(buildHandleElement(ctx, track, st, 1, box));
        box.addChild(buildHandleElement(ctx, track, st, 2, box));
        st.builtSignature = boxSignature(ctx, track, st);

        container.addEventListener(UIEvents.MOUSE_DOWN, e -> onGraphMouseDown(ctx, track, st, e));
        container.addEventListener(UIEvents.DOUBLE_CLICK, e -> onGraphDoubleClick(ctx, track, st, e));
        container.addEventListener(UIEvents.DRAG_SOURCE_UPDATE, e -> {
            if (st.marquee) {
                st.mX1 = e.x;
                st.mY1 = e.y;
            } else {
                onDrag(ctx, track, st, e);
            }
        });
        container.addEventListener(UIEvents.DRAG_END, e -> {
            if (st.marquee) {
                finishMarquee(ctx, track, st, box);
            } else {
                onDragEnd(ctx, track, st);
            }
        });
        container.addEventListener(UIEvents.MOUSE_WHEEL, e -> onGraphWheel(ctx, st, e));
        return container;
    }

    /** Whether the graph is currently drawing curve {@code index}. */
    private static boolean shows(CurveRowUIState st, int index) {
        return st.soloCurve < 0 || st.soloCurve == index;
    }

    /** Grows the range to fit every key the first time the graph is opened, never after. */
    private void fitRangeOnce(CurveRowUIState st, List<CurveRef> curves) {
        if (st.rangeFitted) {
            return;
        }
        st.rangeFitted = true;
        float min = Float.MAX_VALUE;
        float max = -Float.MAX_VALUE;
        for (CurveRef curve : curves) {
            for (ClipDocument.Key key : curve.channel().keys()) {
                float v = key.value()[curve.component()];
                min = Math.min(min, v);
                max = Math.max(max, v);
            }
        }
        if (min > max) {
            return;
        }
        float pad = Math.max(0.5f, (max - min) * 0.1f);
        st.rangeMin = Math.min(st.rangeMin, min - pad);
        st.rangeMax = Math.max(st.rangeMax, max + pad);
    }

    private void drawGraph(ClipTimelineContext ctx, GuiGraphics graphics, ClipTrack track,
                           CurveRowUIState st, float x, float y, float width, float height) {
        DrawerHelper.drawSolidRect(graphics, x, y, width, height, BOX_BG);
        // gridlines on the ruler's own interval, so a column in the graph is the column above it
        float major = ctx.majorInterval();
        if (major > 0) {
            float end = ctx.viewStart() + width / ctx.scale();
            for (double t = Math.floor(ctx.viewStart() / major) * major; t <= end; t += major) {
                if (t < 0) {
                    continue;
                }
                float gx = ctx.timeToScreenX((float) t);
                if (gx >= x && gx <= x + width) {
                    DrawerHelper.drawSolidRect(graphics, gx, y, 1, height, GRID);
                }
            }
        }
        DrawerHelper.drawSolidRect(graphics, x, valueToY(0f, y, height, st), width, 1, MIDLINE);
        DrawerHelper.drawText(graphics, String.format(Locale.ROOT, "%.2f", st.rangeMax),
                x + 2, y + 1, 1f, ColorPattern.GRAY.color);
        DrawerHelper.drawText(graphics, String.format(Locale.ROOT, "%.2f", st.rangeMin),
                x + 2, y + height - 9, 1f, ColorPattern.GRAY.color);

        List<CurveRef> curves = curvesOf(ctx, track);
        for (int c = 0; c < curves.size(); c++) {
            if (shows(st, c)) {
                drawPolyline(ctx, graphics, curves.get(c), x, y, width, height, st.rangeMin, st.rangeMax, 0xFF);
            }
        }
        // the lines from the selected key to its handles; the handle squares themselves are elements
        if (handleActive(ctx, track, st)) {
            CurveRef curve = curves.get(st.selCurve);
            ClipDocument.Key key = curve.channel().key(st.selKey);
            float kx = ctx.timeToScreenX(key.time());
            float ky = valueToY(key.value()[curve.component()], y, height, st);
            drawHandleLine(ctx, graphics, key, curve, true, kx, ky, y, height, st);
            drawHandleLine(ctx, graphics, key, curve, false, kx, ky, y, height, st);
        }
    }

    /**
     * One curve as a polyline.
     *
     * <p>⚠️ {@code drawLines}, not a chain of rects — this is the one thing in the whole timeline
     * that is genuinely a line rather than a straight edge, and Photon keeps the same split
     * ({@code AnimationTrackEditor:1246}). Width 0.5 because a 1-wide quad reads as two pixels.
     */
    private void drawPolyline(ClipTimelineContext ctx, GuiGraphics graphics, CurveRef curve,
                              float x, float y, float width, float height,
                              float min, float max, int alpha) {
        ClipDocument.KeyChannel channel = curve.channel();
        if (channel.keyCount() == 0) {
            return;
        }
        ClipDocument document = ctx.state().document;
        float start = ctx.viewStart();
        float end = start + width / ctx.scale();
        // uniform samples PLUS every key time in view: a STEP channel's riser is vertical only if
        // both sides of the key are sampled, and a uniform grid straddles it
        java.util.TreeSet<Float> times = new java.util.TreeSet<>();
        float step = POLY_STEP_PX / Math.max(1e-4f, ctx.scale());
        for (float t = start; t <= end; t += step) {
            times.add(t);
        }
        times.add(end);
        for (ClipDocument.Key key : channel.keys()) {
            if (key.time() >= start && key.time() <= end) {
                times.add(key.time());
                times.add(Math.nextDown(key.time()));
            }
        }
        List<Vector2f> points = new ArrayList<>(times.size());
        for (float t : times) {
            points.add(new Vector2f(ctx.timeToScreenX(t),
                    valueToY(document.sampleComponent(channel, curve.component(), t), y, height, min, max)));
        }
        int color = (curve.color() & 0x00FFFFFF) | (alpha << 24);
        DrawerHelper.drawLines(graphics, points, color, color, 0.5f);
    }

    private void drawHandleLine(ClipTimelineContext ctx, GuiGraphics graphics, ClipDocument.Key key,
                                CurveRef curve, boolean incoming, float kx, float ky,
                                float y, float height, CurveRowUIState st) {
        Vector2f handle = handlePoint(ctx, key, curve, incoming, y, height, st);
        DrawerHelper.drawLines(graphics, List.of(new Vector2f(kx, ky), handle),
                HANDLE_COLOR, HANDLE_COLOR, 0.3f);
    }

    /**
     * Where a tangent handle sits on screen.
     *
     * <p>A tangent is a slope in <b>value per second</b> (glTF's convention, and what
     * {@link ClipDocument#setKeyTangent} stores), so the handle is drawn a fixed distance in time
     * away from its key and offset vertically by {@code slope × that distance}. The distance is a
     * third of the neighbouring gap, which is what makes the handle stay grabbable whatever the
     * zoom and whatever the units.
     */
    private Vector2f handlePoint(ClipTimelineContext ctx, ClipDocument.Key key, CurveRef curve,
                                 boolean incoming, float y, float height, CurveRowUIState st) {
        float dt = handleSpan(curve.channel(), key, incoming);
        float slope = (incoming ? key.inTangent() : key.outTangent())[curve.component()];
        float t = key.time() + (incoming ? -dt : dt);
        float v = key.value()[curve.component()] + slope * (incoming ? -dt : dt);
        return new Vector2f(ctx.timeToScreenX(t), valueToY(v, y, height, st));
    }

    private static float handleSpan(ClipDocument.KeyChannel channel, ClipDocument.Key key, boolean incoming) {
        int index = channel.indexOf(key);
        int other = incoming ? index - 1 : index + 1;
        if (index < 0 || other < 0 || other >= channel.keyCount()) {
            return 0.1f;
        }
        return Math.max(1e-3f, Math.abs(channel.key(other).time() - key.time()) / 3f);
    }

    private void drawKeyTooltip(ClipTimelineContext ctx, GuiGraphics graphics, ClipTrack track,
                                CurveRowUIState st, float mx, float my,
                                float x, float y, float width, float height) {
        long hit = hitKey(ctx, track, st, y, height, mx, my);
        if (hit < 0) {
            return;
        }
        CurveRef curve = curvesOf(ctx, track).get(curveOf(hit));
        ClipDocument.Key key = curve.channel().key(keyOf(hit));
        String text = String.format(Locale.ROOT, "%.3fs  %.3f", key.time(), key.value()[curve.component()]);
        int tw = Minecraft.getInstance().font.width(text);
        float tx = mx + 6 + tw > x + width ? mx - 6 - tw : mx + 6;
        float ty = Math.max(y, my - 10);
        DrawerHelper.drawSolidRect(graphics, tx - 1, ty - 1, tw + 2, 10, ColorPattern.BLACK.color);
        DrawerHelper.drawText(graphics, text, tx, ty, 1f, ColorPattern.WHITE.color);
    }

    private void drawMarquee(GuiGraphics graphics, CurveRowUIState st) {
        float x = Math.min(st.mX0, st.mX1);
        float y = Math.min(st.mY0, st.mY1);
        float w = Math.abs(st.mX1 - st.mX0);
        float h = Math.abs(st.mY1 - st.mY0);
        DrawerHelper.drawSolidRect(graphics, x, y, w, h, 0x33FFFFFF);
        DrawerHelper.drawBorder(graphics, x, y, w, h, ColorPattern.WHITE.color, 1);
    }

    // ------------------------------------------------------------------ value ↔ pixel

    private static float valueToY(float value, float boxY, float boxH, float min, float max) {
        return boxY + boxH * (1f - (value - min) / (max - min));
    }

    private static float valueToY(float value, float boxY, float boxH, CurveRowUIState st) {
        return valueToY(value, boxY, boxH, st.rangeMin, st.rangeMax);
    }

    private static float yToValue(float mouseY, float boxY, float boxH, CurveRowUIState st) {
        return st.rangeMin + (st.rangeMax - st.rangeMin) * (1f - (mouseY - boxY) / boxH);
    }

    // ------------------------------------------------------------------ keyframe elements

    private UIElement buildKeyElement(ClipTimelineContext ctx, ClipTrack track, CurveRowUIState st,
                                      int curveIndex, int keyIndex, UIElement box) {
        UIElement el = new UIElement();
        el.setId("es_clip_key_" + safeKey(track) + "_" + curveIndex + "_" + keyIndex);
        el.addClass("es-clip-key");
        el.layout(l -> {
            l.positionType(TaffyPosition.ABSOLUTE);
            l.width(KEY_ELEM_SIZE);
            l.height(KEY_ELEM_SIZE);
        });
        el.setDisplay(false);   // until the first reposition knows where it goes
        el.style(style -> style.overlayTexture((graphics, mx, my, x, y, w, h, partialTick) -> {
            boolean selected = st.selectedKeys.contains(encode(curveIndex, keyIndex));
            DrawerHelper.drawSolidRect(graphics, x + w / 2f - 2, y + h / 2f - 2, 4, 4,
                    selected ? KEY_SELECTED : KEY_COLOR);
        }));
        el.addEventListener(UIEvents.MOUSE_DOWN,
                e -> onKeyMouseDown(ctx, track, st, curveIndex, keyIndex, el, e));
        el.addEventListener(UIEvents.DRAG_SOURCE_UPDATE, e -> onDrag(ctx, track, st, e));
        el.addEventListener(UIEvents.DRAG_END, e -> {
            onDragEnd(ctx, track, st);
            e.stopPropagation();
        });
        ctx.registerLaneItem(el, () -> repositionKey(ctx, track, st, el, box, curveIndex, keyIndex));
        return el;
    }

    /**
     * Puts a keyframe element where its {@code (time, value)} says.
     *
     * <p>Registered as a lane item, so zoom, pan <b>and a drag that mutates the model</b> all move it
     * without a rebuild. That is the whole reason a drag does not flicker: rebuilding would destroy
     * the element the mouse is currently holding.
     */
    private void repositionKey(ClipTimelineContext ctx, ClipTrack track, CurveRowUIState st,
                               UIElement el, UIElement box, int curveIndex, int keyIndex) {
        List<CurveRef> curves = curvesOf(ctx, track);
        if (curveIndex >= curves.size() || !shows(st, curveIndex)) {
            el.setDisplay(false);
            return;
        }
        CurveRef curve = curves.get(curveIndex);
        if (keyIndex >= curve.channel().keyCount()) {
            el.setDisplay(false);
            return;
        }
        float boxW = box.getContentWidth();
        float boxH = box.getContentHeight();
        if (boxH < 1f) {
            el.setDisplay(false);   // not laid out yet; the per-tick refresh will ask again
            return;
        }
        ClipDocument.Key key = curve.channel().key(keyIndex);
        // relative to the BOX, taken from the box itself rather than assuming the box's content
        // origin equals the lane viewport's — they agree today and would silently drift apart the
        // first time the expanded panel grows a border or a left gutter
        float kx = ctx.timeToScreenX(key.time()) - box.getContentX();
        float ky = boxH * (1f - (key.value()[curve.component()] - st.rangeMin)
                / (st.rangeMax - st.rangeMin));
        el.setDisplay(kx >= -KEY_ELEM_SIZE && kx <= boxW + KEY_ELEM_SIZE);
        el.layout(l -> {
            l.left(kx - KEY_ELEM_SIZE / 2f);
            l.top(ky - KEY_ELEM_SIZE / 2f);
        });
    }

    private void onKeyMouseDown(ClipTimelineContext ctx, ClipTrack track, CurveRowUIState st,
                                int curveIndex, int keyIndex, UIElement el, UIEvent e) {
        ctx.setActiveTrack(track);
        st.explicitSelection = true;
        if (e.button == 1) {
            if (editable(ctx, track)) {
                removeKey(ctx, track, st, curveIndex, keyIndex);
            }
            e.stopPropagation();
            return;
        }
        if (e.button != 0) {
            return;
        }
        e.stopPropagation();
        long id = encode(curveIndex, keyIndex);
        if (additive(e)) {   // toggle membership, no drag
            if (!st.selectedKeys.remove(id)) {
                st.selectedKeys.add(id);
            }
            st.selCurve = curveIndex;
            st.selKey = keyIndex;
            inspectSelection(ctx, track, st);
            ctx.refreshLaneLayout();
            return;
        }
        // ⚠️ Keep the selection when grabbing one of its members. Replacing it here is what made the
        // previous version drag one marker out of five.
        if (!st.selectedKeys.contains(id)) {
            st.selectedKeys.clear();
            st.selectedKeys.add(id);
        }
        st.selCurve = curveIndex;
        st.selKey = keyIndex;
        inspectSelection(ctx, track, st);
        if (!editable(ctx, track)) {
            return;   // selecting a read-only clip's key is fine; moving it is not
        }
        beginDrag(ctx, track, st, curveIndex, keyIndex, 0);
        ctx.refreshLaneLayout();
        el.startDrag(null, null);
    }

    // ------------------------------------------------------------------ tangent handles

    private UIElement buildHandleElement(ClipTimelineContext ctx, ClipTrack track, CurveRowUIState st,
                                         int which, UIElement box) {
        UIElement el = new UIElement();
        el.setId("es_clip_tangent_" + safeKey(track) + "_" + which);
        el.addClass("es-clip-tangent");
        el.layout(l -> {
            l.positionType(TaffyPosition.ABSOLUTE);
            l.width(KEY_ELEM_SIZE);
            l.height(KEY_ELEM_SIZE);
        });
        el.setDisplay(false);
        el.style(style -> style.overlayTexture((graphics, mx, my, x, y, w, h, partialTick) ->
                DrawerHelper.drawSolidRect(graphics, x + w / 2f - 1.5f, y + h / 2f - 1.5f, 3, 3, HANDLE_COLOR)));
        el.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button != 0 || !editable(ctx, track) || !handleActive(ctx, track, st)) {
                return;
            }
            ctx.setActiveTrack(track);
            beginDrag(ctx, track, st, st.selCurve, st.selKey, which);
            el.startDrag(null, null);
            e.stopPropagation();
        });
        el.addEventListener(UIEvents.DRAG_SOURCE_UPDATE, e -> onDrag(ctx, track, st, e));
        el.addEventListener(UIEvents.DRAG_END, e -> {
            onDragEnd(ctx, track, st);
            e.stopPropagation();
        });
        ctx.registerLaneItem(el, () -> repositionHandle(ctx, track, st, el, box, which));
        return el;
    }

    /** Handles apply to exactly one selected key, on a CUBIC channel the graph is showing. */
    private boolean handleActive(ClipTimelineContext ctx, ClipTrack track, CurveRowUIState st) {
        if (st.selectedKeys.size() != 1 || st.selCurve < 0 || !shows(st, st.selCurve)) {
            return false;
        }
        List<CurveRef> curves = curvesOf(ctx, track);
        if (st.selCurve >= curves.size()) {
            return false;
        }
        ClipDocument.KeyChannel channel = curves.get(st.selCurve).channel();
        return channel.interp() == Interpolation.CUBIC && st.selKey >= 0 && st.selKey < channel.keyCount();
    }

    private void repositionHandle(ClipTimelineContext ctx, ClipTrack track, CurveRowUIState st,
                                  UIElement el, UIElement box, int which) {
        if (!handleActive(ctx, track, st)) {
            el.setDisplay(false);
            return;
        }
        float boxH = box.getContentHeight();
        if (boxH < 1f) {
            el.setDisplay(false);
            return;
        }
        CurveRef curve = curvesOf(ctx, track).get(st.selCurve);
        ClipDocument.Key key = curve.channel().key(st.selKey);
        Vector2f point = handlePoint(ctx, key, curve, which == 1, box.getContentY(), boxH, st);
        float left = point.x - box.getContentX() - KEY_ELEM_SIZE / 2f;
        float top = point.y - box.getContentY() - KEY_ELEM_SIZE / 2f;
        el.setDisplay(true);
        el.layout(l -> {
            l.left(left);
            l.top(top);
        });
    }

    // ------------------------------------------------------------------ graph interaction

    private void onGraphMouseDown(ClipTimelineContext ctx, ClipTrack track, CurveRowUIState st, UIEvent e) {
        if (e.button == 1) {
            TreeBuilder.Menu menu = TreeBuilder.Menu.start();
            buildTrackMenu(menu, ctx, track, st);
            ctx.openMenu(e.x, e.y, menu);
            e.stopPropagation();
            return;
        }
        if (e.button != 0) {
            return;
        }
        ctx.setActiveTrack(track);
        st.explicitSelection = true;
        // keys and handles are elements and consumed their own press, so this is empty space
        st.marquee = true;
        st.marqueeAdditive = additive(e);
        st.mX0 = e.x;
        st.mX1 = e.x;
        st.mY0 = e.y;
        st.mY1 = e.y;
        e.currentElement.startDrag(null, null);
        e.stopPropagation();
    }

    /**
     * Double-clicking empty graph space adds a key <b>there</b> — at that time, at that value.
     *
     * <p>This is complaint 4's answer. A key is added where the author points, on the curve nearest
     * the cursor, and not by a row menu that has to guess which of nine curves was meant.
     */
    private void onGraphDoubleClick(ClipTimelineContext ctx, ClipTrack track, CurveRowUIState st, UIEvent e) {
        if (!editable(ctx, track)) {
            return;
        }
        UIElement box = e.currentElement;
        float by = box.getContentY();
        float bh = box.getContentHeight();
        if (bh < 1f) {
            return;
        }
        List<CurveRef> curves = curvesOf(ctx, track);
        if (curves.isEmpty()) {
            return;
        }
        float time = Math.max(0f, ctx.xToTime(e.x));
        float value = yToValue(e.y, by, bh, st);
        int target = st.soloCurve >= 0 ? st.soloCurve : nearestCurve(ctx, track, st, time, e.y, by, bh);
        CurveRef curve = curves.get(target);
        ClipDocument document = ctx.state().document;

        Map<ClipDocument.KeyChannel, List<ClipDocument.KeySnapshot>> before = snapshot(curves);
        // the other components of this key keep the value they already had at this instant, so
        // adding an X key does not yank Y and Z to zero
        float[] seed = new float[curve.channel().components()];
        for (int c = 0; c < seed.length; c++) {
            seed[c] = document.sampleComponent(curve.channel(), c, time);
        }
        seed[curve.component()] = value;
        ClipDocument.Key created = document.insertKey(curve.channel(), ctx.snapKeyTime(time, e.isCtrlDown()), seed);
        Map<ClipDocument.KeyChannel, List<ClipDocument.KeySnapshot>> after = snapshot(curves);

        st.selectedKeys.clear();
        st.selCurve = target;
        st.selKey = curve.channel().indexOf(created);
        st.selectedKeys.add(encode(target, st.selKey));
        st.explicitSelection = true;
        ctx.setActiveTrack(track);
        pushKeyEdit(ctx, "es.clip.edit.add_key", before, after, true);
        ctx.requestRebuild();   // a new key means a new element
        ctx.refreshPreview();
        noteRecordingEdit(ctx, track, st);
        e.stopPropagation();
    }

    /** Which curve the cursor is nearest to at that time — Photon's rule for a multi-axis graph. */
    private int nearestCurve(ClipTimelineContext ctx, ClipTrack track, CurveRowUIState st,
                             float time, float mouseY, float boxY, float boxH) {
        List<CurveRef> curves = curvesOf(ctx, track);
        ClipDocument document = ctx.state().document;
        int best = 0;
        float bestDist = Float.MAX_VALUE;
        for (int c = 0; c < curves.size(); c++) {
            CurveRef curve = curves.get(c);
            float cy = valueToY(document.sampleComponent(curve.channel(), curve.component(), time),
                    boxY, boxH, st);
            float d = Math.abs(mouseY - cy);
            if (d < bestDist) {
                bestDist = d;
                best = c;
            }
        }
        return best;
    }

    /** Shift + wheel scales the value axis; a plain wheel is the timeline's own zoom. */
    private void onGraphWheel(ClipTimelineContext ctx, CurveRowUIState st, UIEvent e) {
        if (!e.isShiftDown()) {
            ctx.zoom(e);
            return;
        }
        float factor = e.deltaY > 0 ? 1f / 1.1f : 1.1f;
        float center = (st.rangeMin + st.rangeMax) / 2f;
        float half = Math.max(1e-3f, (st.rangeMax - st.rangeMin) / 2f * factor);
        st.rangeMin = center - half;
        st.rangeMax = center + half;
        ctx.refreshLaneLayout();
        e.stopPropagation();
    }

    /** The key under the cursor in the graph, encoded, or -1. */
    private long hitKey(ClipTimelineContext ctx, ClipTrack track, CurveRowUIState st,
                        float boxY, float boxH, float mx, float my) {
        List<CurveRef> curves = curvesOf(ctx, track);
        for (int c = 0; c < curves.size(); c++) {
            if (!shows(st, c)) {
                continue;
            }
            CurveRef curve = curves.get(c);
            for (int k = 0; k < curve.channel().keyCount(); k++) {
                ClipDocument.Key key = curve.channel().key(k);
                float kx = ctx.timeToScreenX(key.time());
                float ky = valueToY(key.value()[curve.component()], boxY, boxH, st);
                if (Math.abs(mx - kx) <= ClipTimelineContext.KEY_HIT_PX
                        && Math.abs(my - ky) <= ClipTimelineContext.KEY_HIT_PX) {
                    return encode(c, k);
                }
            }
        }
        return -1;
    }

    private void finishMarquee(ClipTimelineContext ctx, ClipTrack track, CurveRowUIState st, UIElement box) {
        st.marquee = false;
        float x0 = Math.min(st.mX0, st.mX1);
        float y0 = Math.min(st.mY0, st.mY1);
        float x1 = Math.max(st.mX0, st.mX1);
        float y1 = Math.max(st.mY0, st.mY1);
        if (x1 - x0 < 3 && y1 - y0 < 3) {
            if (!st.marqueeAdditive) {   // a click on empty space clears and selects the row
                st.selectedKeys.clear();
                st.selCurve = -1;
                st.selKey = -1;
                st.explicitSelection = false;
                ctx.selectTrack(track);
                ctx.refreshLaneLayout();
            }
            return;
        }
        if (!st.marqueeAdditive) {
            st.selectedKeys.clear();
        }
        float by = box.getContentY();
        float bh = box.getContentHeight();
        List<CurveRef> curves = curvesOf(ctx, track);
        for (int c = 0; c < curves.size(); c++) {
            if (!shows(st, c)) {
                continue;
            }
            CurveRef curve = curves.get(c);
            for (int k = 0; k < curve.channel().keyCount(); k++) {
                ClipDocument.Key key = curve.channel().key(k);
                float kx = ctx.timeToScreenX(key.time());
                float ky = valueToY(key.value()[curve.component()], by, bh, st);
                if (kx >= x0 && kx <= x1 && ky >= y0 && ky <= y1) {
                    st.selectedKeys.add(encode(c, k));
                }
            }
        }
        if (st.selectedKeys.size() == 1) {
            long id = st.selectedKeys.iterator().next();
            st.selCurve = curveOf(id);
            st.selKey = keyOf(id);
        }
        st.explicitSelection = !st.selectedKeys.isEmpty();
        inspectSelection(ctx, track, st);
        ctx.refreshLaneLayout();
    }

    // ------------------------------------------------------------------ drag

    private void beginDrag(ClipTimelineContext ctx, ClipTrack track, CurveRowUIState st,
                           int curveIndex, int keyIndex, int handle) {
        List<CurveRef> curves = curvesOf(ctx, track);
        st.dragCurve = curveIndex;
        st.dragKey = keyIndex;
        st.dragHandle = handle;
        st.dragSnapshot = snapshot(curves);
        st.groupDrag = handle == 0 && st.selectedKeys.size() > 1;
        st.dragOrigins.clear();
        for (long id : st.selectedKeys) {
            int c = curveOf(id);
            int k = keyOf(id);
            if (c < curves.size() && k < curves.get(c).channel().keyCount()) {
                ClipDocument.Key key = curves.get(c).channel().key(k);
                st.dragOrigins.put(id, new Vector2f(key.time(), key.value()[curves.get(c).component()]));
            }
        }
        ctx.beginScrub();
    }

    private void onDrag(ClipTimelineContext ctx, ClipTrack track, CurveRowUIState st, UIEvent e) {
        if (st.dragSnapshot == null || st.dragCurve < 0) {
            return;
        }
        UIElement box = e.currentElement.getParent();
        if (box == null) {
            return;
        }
        float by = box.getContentY();
        float bh = box.getContentHeight();
        if (bh < 1f) {
            return;
        }
        List<CurveRef> curves = curvesOf(ctx, track);
        if (st.dragCurve >= curves.size()) {
            return;
        }
        CurveRef curve = curves.get(st.dragCurve);
        ClipDocument document = ctx.state().document;
        if (st.dragHandle == 0 && st.groupDrag) {
            groupMove(ctx, track, st, e, by, bh);
        } else if (st.dragHandle == 0) {
            if (st.dragKey >= curve.channel().keyCount()) {
                return;
            }
            ClipDocument.Key key = curve.channel().key(st.dragKey);
            float time = ctx.snapKeyTime(ctx.xToTime(e.x), e.isCtrlDown());
            float lo = st.dragKey > 0 ? curve.channel().key(st.dragKey - 1).time() + MIN_KEY_GAP : 0f;
            float hi = st.dragKey < curve.channel().keyCount() - 1
                    ? curve.channel().key(st.dragKey + 1).time() - MIN_KEY_GAP : Float.MAX_VALUE;
            document.moveKey(curve.channel(), key, Math.max(lo, Math.min(hi, time)));
            document.setKeyValue(curve.channel(), key, curve.component(), yToValue(e.y, by, bh, st));
        } else {
            if (st.dragKey >= curve.channel().keyCount()) {
                return;
            }
            ClipDocument.Key key = curve.channel().key(st.dragKey);
            boolean incoming = st.dragHandle == 1;
            float dt = handleSpan(curve.channel(), key, incoming);
            // the handle is a point; the tangent is the slope from the key to it
            float dv = yToValue(e.y, by, bh, st) - key.value()[curve.component()];
            float slope = dv / (incoming ? -dt : dt);
            document.setKeyTangent(key, incoming, curve.component(), slope);
        }
        ctx.refreshLaneLayout();
        ctx.refreshPreview();
        e.stopPropagation();
    }

    /**
     * Moves the <b>whole selection</b> by the anchor's delta.
     *
     * <p>The snapshot is restored first, so a drag never compounds: every frame recomputes from
     * where the keys were when the mouse went down. Clamped so no selected key crosses a
     * <i>non</i>-selected neighbour, which is what keeps the times strictly ascending —
     * {@link com.lowdragmc.entitystudio.core.clip.Track} refuses anything else.
     */
    private void groupMove(ClipTimelineContext ctx, ClipTrack track, CurveRowUIState st,
                           UIEvent e, float boxY, float boxH) {
        Vector2f anchor = st.dragOrigins.get(encode(st.dragCurve, st.dragKey));
        if (anchor == null || st.dragSnapshot == null) {
            return;
        }
        ClipDocument document = ctx.state().document;
        for (var entry : st.dragSnapshot.entrySet()) {
            document.restoreKeys(entry.getKey(), entry.getValue());
        }
        List<CurveRef> curves = curvesOf(ctx, track);
        float dTime = ctx.snapKeyTime(ctx.xToTime(e.x), e.isCtrlDown()) - anchor.x;
        float dValue = yToValue(e.y, boxY, boxH, st) - anchor.y;
        float lo = -Float.MAX_VALUE;
        float hi = Float.MAX_VALUE;
        for (long id : st.selectedKeys) {
            int c = curveOf(id);
            int k = keyOf(id);
            Vector2f origin = st.dragOrigins.get(id);
            if (origin == null || c >= curves.size()) {
                continue;
            }
            ClipDocument.KeyChannel channel = curves.get(c).channel();
            lo = Math.max(lo, -origin.x);   // never before zero
            if (k - 1 >= 0 && !st.selectedKeys.contains(encode(c, k - 1))) {
                lo = Math.max(lo, channel.key(k - 1).time() + MIN_KEY_GAP - origin.x);
            }
            if (k + 1 < channel.keyCount() && !st.selectedKeys.contains(encode(c, k + 1))) {
                hi = Math.min(hi, channel.key(k + 1).time() - MIN_KEY_GAP - origin.x);
            }
        }
        dTime = lo <= hi ? Math.max(lo, Math.min(hi, dTime)) : lo;
        for (long id : st.selectedKeys) {
            int c = curveOf(id);
            int k = keyOf(id);
            Vector2f origin = st.dragOrigins.get(id);
            if (origin == null || c >= curves.size() || k >= curves.get(c).channel().keyCount()) {
                continue;
            }
            CurveRef curve = curves.get(c);
            ClipDocument.Key key = curve.channel().key(k);
            document.moveKey(curve.channel(), key, origin.x + dTime);
            document.setKeyValue(curve.channel(), key, curve.component(), origin.y + dValue);
        }
        e.stopPropagation();
    }

    private void onDragEnd(ClipTimelineContext ctx, ClipTrack track, CurveRowUIState st) {
        Map<ClipDocument.KeyChannel, List<ClipDocument.KeySnapshot>> before = st.dragSnapshot;
        st.dragSnapshot = null;
        st.dragCurve = -1;
        st.dragKey = -1;
        st.dragHandle = 0;
        st.groupDrag = false;
        st.dragOrigins.clear();
        ctx.endScrub();
        if (before == null) {
            return;
        }
        pushKeyEdit(ctx, "es.clip.edit.move_key", before, snapshot(curvesOf(ctx, track)), false);
        noteRecordingEdit(ctx, track, st);
    }

    // ------------------------------------------------------------------ mutations

    private void removeKey(ClipTimelineContext ctx, ClipTrack track, CurveRowUIState st,
                           int curveIndex, int keyIndex) {
        List<CurveRef> curves = curvesOf(ctx, track);
        if (curveIndex >= curves.size()) {
            return;
        }
        ClipDocument.KeyChannel channel = curves.get(curveIndex).channel();
        if (keyIndex >= channel.keyCount()) {
            return;
        }
        Map<ClipDocument.KeyChannel, List<ClipDocument.KeySnapshot>> before = snapshot(curves);
        ctx.state().document.removeKey(channel, channel.key(keyIndex));
        st.selectedKeys.clear();
        st.selCurve = -1;
        st.selKey = -1;
        pushKeyEdit(ctx, "es.clip.edit.remove_key", before, snapshot(curves), true);
        ctx.requestRebuild();
        ctx.refreshPreview();
        ctx.clearInspection();
    }

    @Override
    public boolean deleteSelection(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        CurveRowUIState st = (CurveRowUIState) state;
        if (st.selectedKeys.isEmpty()) {
            return false;   // nothing of ours is selected: let the host try the row itself
        }
        if (!editable(ctx, track)) {
            return true;    // ours IS selected, and it is read-only — consumed, not passed on
        }
        List<CurveRef> curves = curvesOf(ctx, track);
        Map<ClipDocument.KeyChannel, List<ClipDocument.KeySnapshot>> before = snapshot(curves);
        // gather the Key objects first: removing by index would invalidate every later index
        List<ClipDocument.Key> doomed = new ArrayList<>();
        Map<ClipDocument.Key, ClipDocument.KeyChannel> owners = new IdentityHashMap<>();
        for (long id : st.selectedKeys) {
            int c = curveOf(id);
            int k = keyOf(id);
            if (c < curves.size() && k < curves.get(c).channel().keyCount()) {
                ClipDocument.KeyChannel channel = curves.get(c).channel();
                ClipDocument.Key key = channel.key(k);
                if (owners.put(key, channel) == null) {
                    doomed.add(key);
                }
            }
        }
        for (ClipDocument.Key key : doomed) {
            ctx.state().document.removeKey(owners.get(key), key);
        }
        st.selectedKeys.clear();
        st.selCurve = -1;
        st.selKey = -1;
        st.explicitSelection = false;
        pushKeyEdit(ctx, "es.clip.edit.remove_key", before, snapshot(curves), true);
        ctx.requestRebuild();
        ctx.refreshPreview();
        ctx.clearInspection();
        return true;
    }

    /**
     * Every channel this row touches, snapshotted.
     *
     * <p>Keyed by <b>identity</b> and de-duplicated: nine curves of an additive correction are three
     * channels, and snapshotting one of them three times would make undo restore it three times.
     */
    private Map<ClipDocument.KeyChannel, List<ClipDocument.KeySnapshot>> snapshot(List<CurveRef> curves) {
        Map<ClipDocument.KeyChannel, List<ClipDocument.KeySnapshot>> out = new IdentityHashMap<>();
        for (CurveRef curve : curves) {
            out.computeIfAbsent(curve.channel(), CurveRowEditor::snapshotOne);
        }
        return out;
    }

    private static List<ClipDocument.KeySnapshot> snapshotOne(ClipDocument.KeyChannel channel) {
        List<ClipDocument.KeySnapshot> out = new ArrayList<>(channel.keyCount());
        for (ClipDocument.Key key : channel.keys()) {
            out.add(new ClipDocument.KeySnapshot(key.time(), key.value().clone(),
                    key.inTangent().clone(), key.outTangent().clone()));
        }
        return out;
    }

    /**
     * Records an already-applied key edit.
     *
     * @param structural whether the number of keys changed — those redo/undo steps must rebuild,
     *                   because the elements standing for the keys are created at build time
     */
    private void pushKeyEdit(ClipTimelineContext ctx, String nameKey,
                             Map<ClipDocument.KeyChannel, List<ClipDocument.KeySnapshot>> before,
                             Map<ClipDocument.KeyChannel, List<ClipDocument.KeySnapshot>> after,
                             boolean structural) {
        if (sameKeys(before, after)) {
            return;   // a click, not a drag
        }
        ClipDocument document = ctx.state().document;
        ctx.pushApplied(nameKey,
                () -> applySnapshot(ctx, document, after, structural),
                () -> applySnapshot(ctx, document, before, structural));
    }

    private void applySnapshot(ClipTimelineContext ctx, ClipDocument document,
                               Map<ClipDocument.KeyChannel, List<ClipDocument.KeySnapshot>> snapshot,
                               boolean structural) {
        for (var entry : snapshot.entrySet()) {
            document.restoreKeys(entry.getKey(), entry.getValue());
        }
        if (structural) {
            ctx.requestRebuild();
        } else {
            ctx.refreshLaneLayout();
        }
        ctx.refreshPreview();
    }

    private static boolean sameKeys(Map<ClipDocument.KeyChannel, List<ClipDocument.KeySnapshot>> a,
                                    Map<ClipDocument.KeyChannel, List<ClipDocument.KeySnapshot>> b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (var entry : a.entrySet()) {
            List<ClipDocument.KeySnapshot> other = b.get(entry.getKey());
            if (other == null || other.size() != entry.getValue().size()) {
                return false;
            }
            for (int i = 0; i < other.size(); i++) {
                ClipDocument.KeySnapshot x = entry.getValue().get(i);
                ClipDocument.KeySnapshot y = other.get(i);
                if (x.time() != y.time() || !java.util.Arrays.equals(x.value(), y.value())
                        || !java.util.Arrays.equals(x.inTangent(), y.inTangent())
                        || !java.util.Arrays.equals(x.outTangent(), y.outTangent())) {
                    return false;
                }
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ host contract

    @Override
    public float contentEnd(ClipTimelineContext ctx, ClipTrack track) {
        float end = 0f;
        for (CurveRef curve : curvesOf(ctx, track)) {
            end = Math.max(end, curve.channel().endTime());
        }
        return end;
    }

    @Override
    public boolean hasSubSelection(ClipTrackUIState state) {
        return ((CurveRowUIState) state).explicitSelection;
    }

    @Override
    public boolean clearSubSelection(ClipTrackUIState state) {
        CurveRowUIState st = (CurveRowUIState) state;
        st.selectedKeys.clear();
        st.selCurve = -1;
        st.selKey = -1;
        st.explicitSelection = false;
        return false;   // handles hide themselves on the next reposition; no rebuild needed
    }

    /**
     * Whether the graph's element set still matches the data.
     *
     * <p>Only the key <b>count</b>, because that is all the elements depend on — a key that moved is
     * repositioned, not rebuilt. Polled per tick so a key written by the record poll, or by an undo,
     * grows an element without anyone having to remember to ask.
     *
     * <p>⚠️ {@link #isExpandable()} is part of the condition, and leaving it out was a real bug the
     * idle-rebuild check caught. {@code expanded} means two different things depending on the row:
     * "the graph is open" for a curve row, "the child rows are shown" for the additive <i>joint</i>
     * row, which has no graph at all. Without this clause that row's {@code builtSignature} stays 0
     * forever, never matches, and the whole timeline rebuilds every single tick — every element
     * thrown away and remade sixty times a second, which looks like nothing and is wrong in every
     * other way.
     */
    @Override
    public boolean isBoxStale(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        CurveRowUIState st = (CurveRowUIState) state;
        return isExpandable() && st.expanded && boxSignature(ctx, track, st) != st.builtSignature;
    }

    private long boxSignature(ClipTimelineContext ctx, ClipTrack track, CurveRowUIState st) {
        long h = 1;
        for (CurveRef curve : curvesOf(ctx, track)) {
            h = h * 31 + curve.channel().keyCount();
        }
        return h * 31 + st.soloCurve;
    }

    // ------------------------------------------------------------------ test hooks

    /** How many keys this row has selected — a test hook; see {@code NotifyTrackEditor.selectionOf}. */
    public static int selectedKeyCount(ClipTrackUIState state) {
        return ((CurveRowUIState) state).selectedKeys.size();
    }

    /** The graph's value extent — a test hook, so a scenario can convert a value to a pixel. */
    public static float[] valueRange(ClipTrackUIState state) {
        CurveRowUIState st = (CurveRowUIState) state;
        return new float[]{st.rangeMin, st.rangeMax};
    }

    // ------------------------------------------------------------------ inspector

    /** What the Details pane shows for a selected key, or for the row's channel when none is. */
    private void inspectSelection(ClipTimelineContext ctx, ClipTrack track, CurveRowUIState st) {
        List<CurveRef> curves = curvesOf(ctx, track);
        if (st.selectedKeys.size() != 1 || st.selCurve < 0 || st.selCurve >= curves.size()) {
            ctx.clearInspection();
            return;
        }
        CurveRef curve = curves.get(st.selCurve);
        if (st.selKey < 0 || st.selKey >= curve.channel().keyCount()) {
            ctx.clearInspection();
            return;
        }
        ctx.inspectProperty(track, keyConfigurator(ctx, track, curve, curve.channel().key(st.selKey)));
    }

    /**
     * A keyframe's own fields.
     *
     * <p>Pushed by whoever selected it, rather than read out of a shared "what is selected" object.
     * That seam is Photon's {@code inspectProperty}, and it is why a notify, a key and a bone can
     * each show completely different rows without the pane knowing any of them exist.
     */
    private IConfigurable keyConfigurator(ClipTimelineContext ctx, ClipTrack track,
                                          CurveRef curve, ClipDocument.Key key) {
        ClipDocument document = ctx.state().document;
        ClipDocument.KeyChannel channel = curve.channel();
        boolean readOnly = !editable(ctx, track);
        return IConfigurable.create(group -> {
            var time = new com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator("es.clip.key.time",
                    key::time, value -> {
                        document.moveKey(channel, key, value.floatValue());
                        ctx.refreshPreview();
                    }, key.time(), readOnly);
            time.setRange(0f, Float.MAX_VALUE);
            group.addConfigurator(time);
            for (int c = 0; c < channel.components(); c++) {
                final int component = c;
                group.addConfigurator(new com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator(
                        componentKey(channel, c), () -> key.value()[component], value -> {
                    document.setKeyValue(channel, key, component, value.floatValue());
                    ctx.refreshPreview();
                }, key.value()[component], readOnly));
            }
            group.addConfigurator(interpConfigurator(ctx, channel, readOnly));
        });
    }

    /** What the pane shows for a whole channel: how it interpolates, and how many keys it has. */
    protected IConfigurable channelConfigurator(ClipTimelineContext ctx, ClipTrack track,
                                                ClipDocument.KeyChannel channel) {
        boolean readOnly = !editable(ctx, track);
        return IConfigurable.create(group -> group.addConfigurator(interpConfigurator(ctx, channel, readOnly)));
    }

    private SelectorConfigurator<Interpolation> interpConfigurator(ClipTimelineContext ctx,
                                                                   ClipDocument.KeyChannel channel,
                                                                   boolean readOnly) {
        SelectorConfigurator<Interpolation> interp = new SelectorConfigurator<>("es.clip.channel.interp",
                channel::interp, value -> {
            ctx.state().document.setInterpolation(channel, value);
            ctx.refreshLaneLayout();
            ctx.refreshPreview();
        }, channel.interp(), readOnly, List.of(Interpolation.values()), Interpolation::name);
        interp.setTips(Component.translatable("es.clip.channel.interp.tips"));
        return interp;
    }

    /** The label for one component of a key — an additive rotation is degrees, not a quaternion. */
    protected static String componentKey(ClipDocument.KeyChannel channel, int component) {
        if (channel instanceof ClipDocument.Channel base) {
            return "es.clip.key." + base.path().name().toLowerCase(Locale.ROOT) + "." + axis(component);
        }
        if (channel instanceof ClipDocument.AdditiveChannel additive) {
            return "es.clip.key.additive." + additive.path().name().toLowerCase(Locale.ROOT)
                    + "." + axis(component);
        }
        return "es.clip.curve.value";
    }

    protected static String axis(int component) {
        return switch (component) {
            case 0 -> "x";
            case 1 -> "y";
            case 2 -> "z";
            default -> "w";
        };
    }

    static String safeKey(ClipTrack track) {
        return track.key().replace(':', '_').replace(' ', '_').replace('.', '_');
    }

    // ------------------------------------------------------------------ record mode

    /**
     * The live value the author may have just changed, per curve, or null when this row has no live
     * subject. Record mode is <b>polling</b>: it compares this against what the curve would produce
     * and keys the difference — the same shape as Photon's {@code pollRecording}, and the reason a
     * gizmo drag in the viewport needs no callback into the timeline at all.
     */
    @Nullable
    protected float[] captureLive(ClipTimelineContext ctx, ClipTrack track) {
        return null;
    }

    @Override
    public void beginRecording(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        CurveRowUIState st = (CurveRowUIState) state;
        st.recordLast.clear();
        st.recordDirty = false;
        st.recordSnapshot = snapshot(curvesOf(ctx, track));
        st.recordLastTime = ctx.playhead();
        reference(ctx, track, st);
    }

    @Override
    public void endRecording(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        CurveRowUIState st = (CurveRowUIState) state;
        var before = st.recordSnapshot;
        st.recordSnapshot = null;
        st.recordLast.clear();
        if (!st.recordDirty || before == null) {
            return;
        }
        st.recordDirty = false;
        pushKeyEdit(ctx, "es.clip.edit.record", before, snapshot(curvesOf(ctx, track)), true);
    }

    @Override
    public void pollRecording(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        CurveRowUIState st = (CurveRowUIState) state;
        if (!editable(ctx, track)) {
            return;
        }
        float[] live = captureLive(ctx, track);
        if (live == null) {
            return;
        }
        float time = ctx.playhead();
        // ⚠️ The playhead moved: re-reference and write nothing. Only a change made while the time
        // stands still is the author moving something; a change while it moves is the animation
        // playing, and keying that would overwrite the clip with itself, frame by frame.
        if (time != st.recordLastTime) {
            st.recordLastTime = time;
            reference(ctx, track, st);
            return;
        }
        List<CurveRef> curves = curvesOf(ctx, track);
        ClipDocument document = ctx.state().document;
        boolean changed = false;
        boolean structural = false;
        for (int c = 0; c < curves.size() && c < live.length; c++) {
            Float last = st.recordLast.get(c);
            if (last == null) {
                st.recordLast.put(c, live[c]);
                continue;
            }
            if (Math.abs(live[c] - last) <= RECORD_EPSILON) {
                continue;
            }
            CurveRef curve = curves.get(c);
            // a change that still matches what the curve produces was caused by editing the curve,
            // not by the author touching the subject — keying it would be keying our own output
            float sampled = document.sampleComponent(curve.channel(), curve.component(), time);
            if (curve.channel().keyCount() > 0 && Math.abs(live[c] - sampled) <= RECORD_EPSILON) {
                st.recordLast.put(c, live[c]);
                continue;
            }
            // ⚠️ The WHOLE channel is keyed, not just the component that moved. A key holds every
            // component (see the class comment), so writing one and sampling the rest from the
            // curve is the only way to leave the others where they were — and for a rotation it is
            // also the only correct thing: three euler angles are one decomposition, and writing
            // one of them against a stale other two reconstructs a different orientation.
            float[] value = new float[curve.channel().components()];
            for (int i = 0; i < value.length; i++) {
                int sibling = curveIndexOf(curves, curve.channel(), i);
                value[i] = sibling >= 0 && sibling < live.length
                        ? live[sibling]
                        : document.sampleComponent(curve.channel(), i, time);
            }
            structural |= document.keyAt(curve.channel(), time) == null;
            document.insertKey(curve.channel(), time, value);
            changed = true;
        }
        if (changed) {
            st.recordDirty = true;
            ctx.refreshPreview();
            reference(ctx, track, st);
            if (structural) {
                ctx.requestRebuild();
            }
        }
    }

    /** Per-channel difference below which record mode considers nothing to have moved. */
    protected static final float RECORD_EPSILON = 1e-4f;

    /** Which curve of the row is {@code (channel, component)}, or -1. */
    private int curveIndexOf(List<CurveRef> curves, ClipDocument.KeyChannel channel, int component) {
        for (int i = 0; i < curves.size(); i++) {
            if (curves.get(i).channel() == channel && curves.get(i).component() == component) {
                return i;
            }
        }
        return -1;
    }

    private void reference(ClipTimelineContext ctx, ClipTrack track, CurveRowUIState st) {
        float[] live = captureLive(ctx, track);
        if (live == null) {
            return;
        }
        for (int c = 0; c < live.length; c++) {
            st.recordLast.put(c, live[c]);
        }
    }

    /** After the timeline itself changed a curve, re-reference so the next poll does not re-key it. */
    private void noteRecordingEdit(ClipTimelineContext ctx, ClipTrack track, CurveRowUIState st) {
        if (ctx.isRecording(track)) {
            reference(ctx, track, st);
            st.recordLastTime = ctx.playhead();
        }
    }
}
