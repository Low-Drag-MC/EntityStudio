package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.DrawerHelper;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The Notifies lane — Unreal's <i>named</i> notify, the kind that reaches the Animation Blueprint:
 * a notify with no {@code UAnimNotify} object is identified purely by its name, and the runtime
 * calls {@code AnimNotify_<Name>} on the AnimInstance ({@code AnimInstance.cpp:2071-2074}).
 * {@link ClipDocument.Notify} is exactly that shape — a time, a name, free-form args.
 *
 * <p><b>Copied from Photon's {@code SignalTrackEditor}</b>, which is the same widget: a lane of
 * point events that are selected, marquee-selected, dragged in time and deleted. Structure, hit
 * testing, drag bookkeeping and undo shape all follow it.
 *
 * <p>⚠️ <b>Markers are drawn, not elements.</b> The previous version made each notify a
 * {@code UIElement}; that is what cost it multi-select, marquee and group drag, and gave it a marker
 * that could not be clicked on the frame a rebuild happened, because it had not been laid out yet.
 * Photon says so in one line: <i>"signals are drawn each frame, not built elements → no rebuild
 * needed"</i>.
 */
public class NotifyTrackEditor extends ClipTrackEditor {

    public static final NotifyTrackEditor INSTANCE = new NotifyTrackEditor();

    private static final int LANE_BG = 0xFF1A1A1A;
    private static final int LANE_SELECTED = 0x22FFFFFF;
    private static final int MARKER = 0xFF50C878;
    private static final int MARKER_SELECTED = 0xFFFFFFFF;
    private static final int MARKER_FIRING = 0xFFFFE066;
    private static final int TICK_LINE = 0x66FFFFFF;
    private static final int TICK_LINE_SELECTED = 0xFFFFFFFF;

    private NotifyTrackEditor() {
    }

    /** Selection, marquee and group-drag bookkeeping — this editor's own, per Photon. */
    public static class NotifyUIState extends ClipTrackUIState {
        /** Selected notifies, by identity: an index would move under a drag that re-sorts the list. */
        final Set<ClipDocument.Notify> selected =
                java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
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
        ClipDocument.Notify dragAnchor;
        float grabOffset;
        final Map<ClipDocument.Notify, Float> dragOrigins = new HashMap<>();
        @Nullable
        CompoundSnapshot dragSnapshot;
    }

    @Override
    public NotifyUIState createState() {
        return new NotifyUIState();
    }

    // ------------------------------------------------------------------ header

    @Override
    public UIElement buildHeaderContent(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        UIElement row = new UIElement();
        row.setId("es_clip_notify_header");
        row.addClass("es-clip-track-notify");
        row.layout(l -> {
            l.flex(1);
            l.heightPercent(100);
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(2);
        });
        Label label = new Label();
        label.setValue(track.displayName());
        label.textStyle(style -> style.textColor(ColorPattern.LIGHT_GRAY.color));
        ClipTimelineContext.styleLabel(label);
        label.layout(l -> l.flex(1).heightPercent(100));
        row.addChild(label);
        return row;
    }

    // ------------------------------------------------------------------ lane

    @Override
    public UIElement buildLane(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        NotifyUIState st = (NotifyUIState) state;
        UIElement lane = new UIElement();
        lane.setId("es_clip_lane_notify");
        lane.addClass("es-clip-lane");
        lane.layout(l -> {
            l.widthPercent(100);
            l.height(ClipTimelineContext.ROW_HEIGHT);
        });
        lane.setOverflowVisible(false);
        lane.style(style -> style
                // ⚠️ Content in the BACKGROUND; only the playhead and transient overlays on top.
                // The previous version drew its gridlines in the overlay, which paints over
                // everything the lane contains — that is "关键点渲染在线框下面".
                .backgroundTexture((graphics, mx, my, x, y, w, h, partialTick) -> {
                    DrawerHelper.drawSolidRect(graphics, x, y, w, h, LANE_BG);
                    if (ctx.isTrackSelected(track)) {
                        DrawerHelper.drawSolidRect(graphics, x, y, w, h, LANE_SELECTED);
                    }
                    drawNotifies(ctx, graphics, st, x, y, w, h);
                })
                // ⚠️ The marquee is NOT drawn here — the host draws it over the whole lane column.
                // An overlay texture escapes its own element's overflow scissor, so a rectangle
                // dragged past the bottom of this lane spilled out and was painted over by the rows
                // below it. See ClipTimelineContext.setMarquee.
                .overlayTexture((graphics, mx, my, x, y, w, h, partialTick) ->
                        ctx.drawPlayhead(graphics, x, y, w, h)));
        lane.addEventListener(UIEvents.HOVER_TOOLTIPS, e -> onHoverTooltips(ctx, lane, e));
        lane.addEventListener(UIEvents.MOUSE_WHEEL, ctx::zoom);
        lane.addEventListener(UIEvents.MOUSE_DOWN, e -> onMouseDown(ctx, track, st, e));
        lane.addEventListener(UIEvents.DOUBLE_CLICK, e -> onDoubleClick(ctx, track, st, e));
        lane.addEventListener(UIEvents.DRAG_SOURCE_UPDATE, e -> {
            if (st.marquee) {
                st.mX1 = e.x;
                st.mY1 = e.y;
                ctx.setMarquee(st.mX0, st.mY0, st.mX1, st.mY1);
            } else if (st.dragging) {
                updateDrag(ctx, st, e);
            }
        });
        lane.addEventListener(UIEvents.DRAG_END, e -> {
            if (st.marquee) {
                finishMarquee(ctx, track, st);
            } else if (st.dragging) {
                endDrag(ctx, st);
            }
        });
        return lane;
    }

    // ------------------------------------------------------------------ drawing

    /**
     * A 1px vertical tick plus a 5×5 square — exactly Photon's signal marker.
     *
     * <p>All {@code drawSolidRect}: a 1-pixel rectangle is one pixel wide at any GUI scale, whereas
     * {@code drawLines} with a width of 1 is a quad that lands across two pixel rows as often as
     * one. That is the whole of "线好粗".
     */
    private void drawNotifies(ClipTimelineContext ctx, GuiGraphics graphics, NotifyUIState st,
                              float x, float y, float width, float height) {
        boolean ctrl = Screen.hasControlDown();
        float cy = y + height / 2f;
        for (ClipDocument.Notify notify : ctx.state().document.notifies()) {
            float sx = ctx.timeToScreenX(notify.time());
            if (sx < x - 4 || sx > x + width + 4) {
                continue;
            }
            boolean selected = st.selected.contains(notify);
            boolean firing = ctx.state().isNotifyFiring(notify);
            int colour = firing ? MARKER_FIRING : selected ? MARKER_SELECTED : MARKER;
            DrawerHelper.drawSolidRect(graphics, sx - 0.5f, y + 2, 1, height - 4,
                    selected ? TICK_LINE_SELECTED : TICK_LINE);
            DrawerHelper.drawSolidRect(graphics, sx - 2.5f, cy - 2.5f, 5, 5, colour);
            if (ctrl) {
                DrawerHelper.drawText(graphics, notify.id(), sx + 4, cy - 4, 1f, ColorPattern.WHITE.color);
            }
        }
    }

    /**
     * The hovered notify's name and time, through LDLib2's own tooltip layer.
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
    private void onHoverTooltips(ClipTimelineContext ctx, UIElement lane, UIEvent event) {
        var ui = lane.getModularUI();
        if (ui == null) {
            return;
        }
        ClipDocument.Notify hit = hitNotify(ctx, ui.getLastMouseX());
        if (hit == null) {
            return;
        }
        event.hoverTooltips = new com.lowdragmc.lowdraglib2.gui.ui.event.HoverTooltips(
                List.of(Component.literal(hit.id()),
                        Component.translatable("es.clip.notify.at",
                                String.format(Locale.ROOT, "%.3f", hit.time()))),
                null, null, null);
    }

    /** The notify whose marker is within {@link ClipTimelineContext#KEY_HIT_PX} of the cursor's x. */
    @Nullable
    private ClipDocument.Notify hitNotify(ClipTimelineContext ctx, float mouseX) {
        ClipDocument.Notify best = null;
        float bestDist = ClipTimelineContext.KEY_HIT_PX + 1;
        for (ClipDocument.Notify notify : ctx.state().document.notifies()) {
            float d = Math.abs(mouseX - ctx.timeToScreenX(notify.time()));
            if (d < bestDist) {
                bestDist = d;
                best = notify;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ interaction

    private void onMouseDown(ClipTimelineContext ctx, ClipTrack track, NotifyUIState st, UIEvent e) {
        if (e.button == 1) {
            if (!ctx.writable()) {
                return;
            }
            ClipDocument.Notify hit = hitNotify(ctx, e.x);
            TreeBuilder.Menu menu = TreeBuilder.Menu.start();
            if (hit != null) {
                selectOnly(ctx, track, st, hit);
                menu.leaf("es.clip.menu.delete", () -> removeSelected(ctx, st));
            } else {
                float at = ctx.snapKeyTime(ctx.xToTime(e.x), e.isCtrlDown());
                menu.leaf(Component.translatable("es.clip.menu.add_notify",
                        String.format(Locale.ROOT, "%.3fs", at)), () -> addNotify(ctx, track, st, at));
            }
            ctx.openMenu(e.x, e.y, menu);
            e.stopPropagation();
            return;
        }
        if (e.button != 0) {
            return;
        }
        ctx.setActiveTrack(track);
        st.explicitSelection = true;
        ClipDocument.Notify hit = hitNotify(ctx, e.x);
        if (hit != null) {
            if (e.isShiftDown() || e.isCtrlDown()) {   // toggle membership, no drag
                if (!st.selected.remove(hit)) {
                    st.selected.add(hit);
                }
                inspect(ctx, track, st);
                e.stopPropagation();
                return;
            }
            if (!st.selected.contains(hit)) {
                st.selected.clear();
                st.selected.add(hit);
            }
            inspect(ctx, track, st);
            if (!ctx.writable()) {
                // selecting a read-only clip's notify is fine; moving it is not, and it must not
                // half-work — the document would change and only Save would refuse
                e.stopPropagation();
                return;
            }
            beginDrag(ctx, st, hit, e);
            e.currentElement.startDrag(null, null);
            e.stopPropagation();
        } else {
            st.marquee = true;
            st.marqueeAdditive = e.isShiftDown();
            st.mX0 = e.x;
            st.mX1 = e.x;
            st.mY0 = e.y;
            st.mY1 = e.y;
            e.currentElement.startDrag(null, null);
            e.stopPropagation();
        }
    }

    /** Double-clicking empty lane space adds a notify there — Photon's discovery path. */
    private void onDoubleClick(ClipTimelineContext ctx, ClipTrack track, NotifyUIState st, UIEvent e) {
        if (!ctx.writable() || hitNotify(ctx, e.x) != null) {
            return;
        }
        addNotify(ctx, track, st, ctx.snapKeyTime(ctx.xToTime(e.x), e.isCtrlDown()));
        e.stopPropagation();
    }

    private void selectOnly(ClipTimelineContext ctx, ClipTrack track, NotifyUIState st, ClipDocument.Notify notify) {
        st.selected.clear();
        st.selected.add(notify);
        st.explicitSelection = true;
        ctx.setActiveTrack(track);
        inspect(ctx, track, st);
    }

    // ------------------------------------------------------------------ drag

    private void beginDrag(ClipTimelineContext ctx, NotifyUIState st, ClipDocument.Notify anchor, UIEvent e) {
        st.dragging = true;
        st.dragAnchor = anchor;
        st.grabOffset = ctx.xToTime(e.x) - anchor.time();
        st.dragOrigins.clear();
        for (ClipDocument.Notify notify : st.selected) {
            st.dragOrigins.put(notify, notify.time());
        }
        st.dragSnapshot = CompoundSnapshot.of(ctx.state().document);
        ctx.beginScrub();
    }

    /**
     * Moves the <b>whole selection</b> by the anchor's delta, clamped so the earliest stays at or
     * after zero.
     *
     * <p>The previous version moved only the marker under the cursor. Selecting five and dragging
     * one has to move five — that is what "拖拽所有关键点" meant.
     */
    private void updateDrag(ClipTimelineContext ctx, NotifyUIState st, UIEvent e) {
        ClipDocument.Notify anchor = st.dragAnchor;
        Float anchorOrigin = anchor == null ? null : st.dragOrigins.get(anchor);
        if (anchorOrigin == null) {
            return;
        }
        // ⚠️ the whole moving selection is excluded: every one of their times is a candidate, and
        // the anchor's is under the cursor, so a notify would otherwise snap to itself and stick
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
            ctx.state().document.moveNotify(entry.getKey(), Math.max(0f, entry.getValue() + delta));
        }
        ctx.refreshPreview();
        e.stopPropagation();
    }

    private void endDrag(ClipTimelineContext ctx, NotifyUIState st) {
        st.dragging = false;
        st.dragAnchor = null;
        st.dragOrigins.clear();
        CompoundSnapshot before = st.dragSnapshot;
        st.dragSnapshot = null;
        ctx.endScrub();
        if (before == null) {
            return;
        }
        ClipDocument document = ctx.state().document;
        CompoundSnapshot after = CompoundSnapshot.of(document);
        if (before.sameTimesAs(after)) {
            return;   // a click, not a drag — no history entry
        }
        ctx.pushApplied("es.clip.edit.move_notify",
                () -> after.restore(document), () -> before.restore(document));
    }

    private void finishMarquee(ClipTimelineContext ctx, ClipTrack track, NotifyUIState st) {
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
        if (!st.marqueeAdditive) {
            st.selected.clear();
        }
        for (ClipDocument.Notify notify : ctx.state().document.notifies()) {
            float sx = ctx.timeToScreenX(notify.time());
            if (sx >= x0 && sx <= x1) {
                st.selected.add(notify);
            }
        }
        st.explicitSelection = !st.selected.isEmpty();
        inspect(ctx, track, st);
    }

    // ------------------------------------------------------------------ mutations

    /**
     * Adds a notify and selects it.
     *
     * <p>Public because the "Notifies" group header owns an add button too — which is where Unreal
     * puts one ({@code AnimTimelineTrack_Notifies.cpp:42/90}) — but the discoverable path is
     * double-clicking the lane.
     */
    public void addNotify(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state, float time) {
        NotifyUIState st = (NotifyUIState) state;
        ClipDocument document = ctx.state().document;
        CompoundSnapshot before = CompoundSnapshot.of(document);
        ClipDocument.Notify created = document.addNotify(Math.max(0f, time), "event", null);
        CompoundSnapshot after = CompoundSnapshot.of(document);
        ctx.pushApplied("es.clip.edit.add_notify", () -> after.restore(document), () -> before.restore(document));
        st.selected.clear();
        st.selected.add(created);
        st.explicitSelection = true;
        ctx.setActiveTrack(track);
        inspect(ctx, track, st);
        ctx.refreshPreview();
    }

    private void removeSelected(ClipTimelineContext ctx, NotifyUIState st) {
        if (!ctx.writable() || st.selected.isEmpty()) {
            return;
        }
        ClipDocument document = ctx.state().document;
        CompoundSnapshot before = CompoundSnapshot.of(document);
        for (ClipDocument.Notify notify : List.copyOf(st.selected)) {
            document.removeNotify(notify);
        }
        st.selected.clear();
        st.explicitSelection = false;
        CompoundSnapshot after = CompoundSnapshot.of(document);
        ctx.pushApplied("es.clip.edit.remove_notify",
                () -> after.restore(document), () -> before.restore(document));
        ctx.clearInspection();
        ctx.refreshPreview();
    }

    /**
     * The whole notify list, restored wholesale.
     *
     * <p>Snapshot/restore rather than per-notify inverse operations — Photon's shape, and it
     * sidesteps the object-identity trap the previous version fell into: an undo that re-created a
     * notify left every other history entry pointing at an object the document no longer held.
     */
    private record CompoundSnapshot(List<float[]> times, List<String> ids, List<CompoundTag> args) {
        static CompoundSnapshot of(ClipDocument document) {
            List<float[]> times = new ArrayList<>();
            List<String> ids = new ArrayList<>();
            List<CompoundTag> args = new ArrayList<>();
            for (ClipDocument.Notify notify : document.notifies()) {
                times.add(new float[]{notify.time()});
                ids.add(notify.id());
                // ⚠️ copied: the snapshot is what an undo restores, and a live reference to the
                // very compound the author is editing would restore whatever it had become
                args.add(notify.args().copy());
            }
            return new CompoundSnapshot(times, ids, args);
        }

        void restore(ClipDocument document) {
            document.replaceNotifies(times, ids, args);
        }

        boolean sameTimesAs(CompoundSnapshot other) {
            if (times.size() != other.times.size()) {
                return false;
            }
            for (int i = 0; i < times.size(); i++) {
                if (times.get(i)[0] != other.times.get(i)[0]) {
                    return false;
                }
            }
            return true;
        }
    }

    @Override
    public boolean deleteSelection(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        NotifyUIState st = (NotifyUIState) state;
        if (st.selected.isEmpty()) {
            return false;
        }
        removeSelected(ctx, st);
        return true;
    }

    @Override
    public boolean hasSubSelection(ClipTrackUIState state) {
        return ((NotifyUIState) state).explicitSelection;
    }

    @Override
    public boolean clearSubSelection(ClipTrackUIState state) {
        NotifyUIState st = (NotifyUIState) state;
        st.selected.clear();
        st.explicitSelection = false;
        return false;   // markers are drawn, so nothing has to be rebuilt
    }

    // ------------------------------------------------------------------ inspector

    /**
     * Pushes the selected notify's own fields into the Details pane.
     *
     * <p>Photon's {@code inspectSignal}: whoever selects something says what to show. Before this
     * the pane read a global selection object, which meant it could only ever show one kind of
     * thing and every row kind had to agree on what "selected" meant.
     */
    private void inspect(ClipTimelineContext ctx, ClipTrack track, NotifyUIState st) {
        if (st.selected.size() != 1) {
            ctx.clearInspection();
            return;
        }
        ClipDocument.Notify notify = st.selected.iterator().next();
        ClipDocument document = ctx.state().document;
        boolean readOnly = !ctx.writable();
        ctx.inspectProperty(track, IConfigurable.create(group -> {
            group.addConfigurator(new StringConfigurator("es.clip.notify.id",
                    notify::id, value -> {
                        document.setNotifyId(notify, value);
                        ctx.refreshPreview();
                    }, notify.id(), readOnly));
            // ⚠️ A tag field, not a text field. A notify's arguments are a CompoundTag — see
            // ClipEvent — so the author edits NBT here and the Event Graph reads it with KilaGraph's
            // mc/nbt nodes, rather than both ends inventing a way to parse one string.
            var args = new com.lowdragmc.lowdraglib2.configurator.ui.TagConfigurator(
                    "es.clip.notify.args", notify::args,
                    value -> document.setNotifyArgs(notify,
                            value instanceof CompoundTag compound ? compound : new CompoundTag()),
                    new CompoundTag(), false);
            args.setTips(Component.translatable("es.clip.notify.args.tips"));
            args.tagField.setCompoundTagOnly();
            args.tagField.setActive(!readOnly);
            group.addConfigurator(args);
            NumberConfigurator at = new NumberConfigurator("es.clip.notify.time",
                    notify::time, value -> {
                        document.moveNotify(notify, value.floatValue());
                        ctx.refreshPreview();
                    }, notify.time(), readOnly);
            at.setRange(0f, Float.MAX_VALUE);
            group.addConfigurator(at);
        }));
    }

    // ------------------------------------------------------------------ menu / extent

    @Override
    public void buildTrackMenu(TreeBuilder.Menu menu, ClipTimelineContext ctx, ClipTrack track,
                               ClipTrackUIState state) {
        if (!ctx.writable()) {
            return;
        }
        float at = ctx.snapKeyTime(ctx.playhead(), false);
        menu.leaf(Component.translatable("es.clip.menu.add_notify",
                String.format(Locale.ROOT, "%.3fs", at)), () -> addNotify(ctx, track, state, at));
    }

    // ------------------------------------------------------------------ test hooks

    /**
     * What this lane has selected — <b>the</b> way a scenario can ask, because the markers are
     * drawn.
     *
     * <p>Worth spelling out: the previous version's tests counted marker <i>elements</i>, which is
     * exactly what a test can do when point markers are elements, and exactly what made "is it
     * selected" answerable by looking at the tree. Drawing them is the right call for the editor
     * (Photon: <i>"signals are drawn each frame, not built elements"</i>) and it means a test has to
     * ask the model instead. This is that seam, and it is the only reason it is public.
     */
    public static Set<ClipDocument.Notify> selectionOf(ClipTrackUIState state) {
        return ((NotifyUIState) state).selected;
    }

    @Override
    public float contentEnd(ClipTimelineContext ctx, ClipTrack track) {
        float end = 0f;
        for (ClipDocument.Notify notify : ctx.state().document.notifies()) {
            end = Math.max(end, notify.time());
        }
        return end;
    }
}
