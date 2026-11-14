package com.lowdragmc.entitystudio.gui.editor.montage;

import static com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTimelineContext.safeKey;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.gui.editor.DetailsRows;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimAssetNodes;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTimelineContext;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrack;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrackEditor;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrackUIState;
import com.lowdragmc.entitystudio.gui.editor.configurator.ButtonConfigurator;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.HoverTooltips;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.DrawerHelper;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * One slot's row: its segments as blocks — Persona's {@code SAnimSegmentsPanel}, as it behaves in
 * 5.8 (doc 24 §4.9.4): a block is moved, never resized; dragging it past its neighbour
 * reorders the two ({@code CollapseAnimSegments} runs on every drag frame); a clip is added by
 * dropping it from the library onto the row; the clip range, rate and loops are in the Details.
 * A block turns orange when its range runs past the clip it names ({@code IsPlayLengthOutOfDate}).
 *
 * <p>Blocks are drawn, not elements — the one lane left that way: the only affordance is the move,
 * which is a range hit and a drag. The notify, section and marker lanes are elements
 * ({@code PointLaneEditor}); a block could follow the same shape if it ever grows a second gesture.
 */
public class SlotTrackEditor extends ClipTrackEditor {

    public static final SlotTrackEditor INSTANCE = new SlotTrackEditor();

    private static final int BLOCK = 0xFF3C8D5A;
    private static final int BLOCK_STALE = 0xFFC27A2A;
    private static final int BLOCK_SELECTED_EDGE = 0xFFFFFFFF;
    private static final int BLOCK_EDGE = 0xFF1A1A1A;

    private SlotTrackEditor() {}

    /** What a slot row remembers between frames: which block is selected, and the drag in flight. */
    public static final class SlotUIState extends ClipTrackUIState {
        @Nullable
        MontageDocument.Segment selected;

        boolean dragging;
        float grabOffset;

        @Nullable
        CompoundTag dragSnapshot;
        /**
         * When each clip reference the lane draws last failed to resolve. A miss is what costs:
         * {@code AssetLookup.findByRef} falls back to a scan of the whole library by name, and the
         * lane draws every frame, so a segment whose clip was deleted was a full scan per segment per
         * frame. A miss is believed for a second before it is asked again.
         */
        final Map<String, Long> missingSince = new HashMap<>();
    }

    private static final long MISSING_CLIP_RETRY_NANOS = 1_000_000_000L;

    @Nullable
    private static Clip clipOf(SlotUIState st, String ref) {
        Long since = st.missingSince.get(ref);
        long now = System.nanoTime();
        if (since != null && now - since < MISSING_CLIP_RETRY_NANOS) {
            return null;
        }
        Clip clip = AssetLookup.findByRef(ClipResource.INSTANCE, ref);
        if (clip == null) {
            st.missingSince.put(ref, now);
        } else {
            st.missingSince.remove(ref);
        }
        return clip;
    }

    @Override
    public ClipTrackUIState createState() {
        return new SlotUIState();
    }

    private static MontageDocument doc(ClipTimelineContext ctx) {
        return MontageEditorState.documentOf(ctx);
    }

    @Nullable
    private static MontageDocument.Slot slotOf(ClipTimelineContext ctx, ClipTrack track) {
        return track instanceof SlotTrack slotTrack ? doc(ctx).slotNamed(slotTrack.slotName()) : null;
    }

    private static List<MontageDocument.Segment> segments(ClipTimelineContext ctx, ClipTrack track) {
        MontageDocument.Slot slot = slotOf(ctx, track);
        return slot == null ? List.of() : slot.segments();
    }

    // ---- header ----

    @Override
    public UIElement buildHeaderContent(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        UIElement row = new UIElement();
        row.setId(ctx.idPrefix() + "_slot_header_" + safeKey(track));
        row.addClass("es-clip-track-notify");
        row.layout(l -> {
            l.flex(1);
            l.heightPercent(100);
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(2);
        });
        Label label = new Label();
        String name = track instanceof SlotTrack slotTrack ? slotTrack.slotName() : "";
        boolean previewed = name.equals(doc(ctx).previewSlot());
        label.setValue(Component.literal(previewed ? name + " ●" : name));
        label.textStyle(style -> style.textColor(previewed ? ColorPattern.WHITE.color : ColorPattern.LIGHT_GRAY.color));
        ClipTimelineContext.styleLabel(label);
        label.layout(l -> l.flex(1).heightPercent(100));
        row.addChild(label);
        return row;
    }

    // ---- lane ----

    @Override
    public UIElement buildLane(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        SlotUIState st = (SlotUIState) state;
        UIElement lane = laneShell(
                ctx,
                track,
                ctx.idPrefix() + "_lane_slot_" + safeKey(track),
                (graphics, x, y, w, h) -> drawSegments(ctx, graphics, track, st, x, y, w, h));
        lane.addEventListener(UIEvents.HOVER_TOOLTIPS, e -> onHoverTooltips(ctx, track, lane, e));
        lane.addEventListener(UIEvents.MOUSE_DOWN, e -> onMouseDown(ctx, track, st, e));
        lane.addEventListener(UIEvents.DRAG_SOURCE_UPDATE, e -> {
            if (st.dragging) {
                updateDrag(ctx, st, e);
            }
        });
        lane.addEventListener(UIEvents.DRAG_END, e -> {
            if (st.dragging) {
                endDrag(ctx, st);
            }
        });
        // a clip tile from the library, dropped on the row: Persona's only way to add a segment
        lane.addEventListener(UIEvents.DRAG_PERFORM, e -> onDrop(ctx, track, st, e));
        return lane;
    }

    private void drawSegments(
            ClipTimelineContext ctx,
            GuiGraphics graphics,
            ClipTrack track,
            SlotUIState st,
            float x,
            float y,
            float width,
            float height) {
        for (MontageDocument.Segment segment : segments(ctx, track)) {
            float x0 = ctx.timeToScreenX(segment.startPos());
            float x1 = ctx.timeToScreenX(segment.endPos());
            if (x1 < x - 1 || x0 > x + width + 1) {
                continue;
            }
            boolean selected = segment == st.selected;
            Clip clip = clipOf(st, segment.clipRef());
            boolean stale = clip == null || segment.toSegment().isPlayLengthOutOfDate(clip.duration());
            float w = Math.max(1f, x1 - x0);
            DrawerHelper.drawSolidRect(graphics, x0, y + 2, w, height - 4, stale ? BLOCK_STALE : BLOCK);
            DrawerHelper.drawBorder(graphics, x0, y + 2, w, height - 4, selected ? BLOCK_SELECTED_EDGE : BLOCK_EDGE, 1);
            if (w > 24f) {
                String name = clip == null ? AssetLookup.displayName(segment.clipRef()) : clip.name();
                DrawerHelper.drawText(graphics, name, x0 + 3, y + height / 2f - 4, 1f, ColorPattern.WHITE.color);
            }
        }
    }

    @Nullable
    private static MontageDocument.Segment segmentAt(ClipTimelineContext ctx, ClipTrack track, float mouseX) {
        float time = ctx.xToTime(mouseX);
        List<MontageDocument.Segment> segments = segments(ctx, track);
        for (int i = segments.size() - 1; i >= 0; i--) {
            MontageDocument.Segment segment = segments.get(i);
            if (time >= segment.startPos() && time <= segment.endPos()) {
                return segment;
            }
        }
        return null;
    }

    private void onHoverTooltips(ClipTimelineContext ctx, ClipTrack track, UIElement lane, UIEvent event) {
        var ui = lane.getModularUI();
        if (ui == null) {
            return;
        }
        MontageDocument.Segment hit = segmentAt(ctx, track, ui.getLastMouseX());
        if (hit == null) {
            return;
        }
        event.hoverTooltips = new HoverTooltips(
                List.of(
                        Component.literal(AssetLookup.displayName(hit.clipRef())),
                        Component.translatable(
                                "es.montage.segment.at",
                                String.format(Locale.ROOT, "%.3f", hit.startPos()),
                                String.format(Locale.ROOT, "%.3f", hit.endPos()))),
                null,
                null,
                null);
    }

    // ---- interaction ----

    private void onMouseDown(ClipTimelineContext ctx, ClipTrack track, SlotUIState st, UIEvent e) {
        MontageDocument.Slot slot = slotOf(ctx, track);
        if (slot == null) {
            return;
        }
        if (e.button == 1) {
            if (!ctx.writable()) {
                return;
            }
            MontageDocument.Segment hit = segmentAt(ctx, track, e.x);
            TreeBuilder.Menu menu = TreeBuilder.Menu.start();
            if (hit != null) {
                select(ctx, track, st, hit);
                menu.leaf("es.montage.menu.delete_segment", () -> removeSegment(ctx, st, hit));
                menu.leaf("es.montage.menu.reset_segment", () -> resetSegment(ctx, track, hit));
            }
            slotMenu(menu, ctx, slot);
            ctx.openMenu(e.x, e.y, menu);
            e.stopPropagation();
            return;
        }
        if (e.button != 0) {
            return;
        }
        MontageDocument.Segment hit = segmentAt(ctx, track, e.x);
        if (hit == null) {
            st.selected = null;
            ctx.selectTrack(track);
            e.stopPropagation();
            return;
        }
        select(ctx, track, st, hit);
        if (ctx.writable()) {
            st.dragging = true;
            st.grabOffset = ctx.xToTime(e.x) - hit.startPos();
            st.dragSnapshot = doc(ctx).snapshot();
            ctx.beginScrub();
            e.currentElement.startDrag(null, null);
        }
        e.stopPropagation();
    }

    private void select(ClipTimelineContext ctx, ClipTrack track, SlotUIState st, MontageDocument.Segment segment) {
        st.selected = segment;
        ctx.selectItemIn(track); // a plain click: the notify or the section that was selected lets go
        ctx.inspectProperty(track, IConfigurable.create(group -> inspectSegment(ctx, track, segment, group)));
    }

    /** The box select crossed this row: the first block inside the range is the one (a slot selects one block). */
    @Override
    public boolean selectInRange(
            ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state, float x0, float x1, boolean additive) {
        SlotUIState st = (SlotUIState) state;
        MontageDocument.Slot slot = slotOf(ctx, track);
        if (slot == null) {
            return false;
        }
        for (MontageDocument.Segment segment : slot.segments()) {
            float start = ctx.timeToScreenX(segment.startPos());
            float end = ctx.timeToScreenX(segment.endPos());
            if (end >= x0 && start <= x1) {
                st.selected = segment;
                return false;
            }
        }
        if (!additive) {
            st.selected = null;
        }
        return false;
    }

    @Override
    public void inspectSubSelection(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        MontageDocument.Segment segment = ((SlotUIState) state).selected;
        if (segment != null) {
            ctx.inspectProperty(track, IConfigurable.create(group -> inspectSegment(ctx, track, segment, group)));
        }
    }

    private void updateDrag(ClipTimelineContext ctx, SlotUIState st, UIEvent e) {
        MontageDocument.Segment segment = st.selected;
        if (segment == null) {
            return;
        }
        // not snapped below zero: the frame grid clamps at 0, and a block dragged left of the first
        // one has to ask for a negative start, which is what puts it first (see
        // MontageDocument.moveSegment). Clamping here made the two tie at 0 and never swap
        float raw = ctx.xToTime(e.x) - st.grabOffset;
        float target = raw <= 0f ? raw : ctx.snap(raw, e.isCtrlDown());
        doc(ctx).moveSegment(segment, target);
        ctx.refreshPreview();
        e.stopPropagation();
    }

    private void endDrag(ClipTimelineContext ctx, SlotUIState st) {
        st.dragging = false;
        CompoundTag before = st.dragSnapshot;
        st.dragSnapshot = null;
        ctx.endScrub();
        if (before != null) {
            push(ctx, "es.montage.edit.move_segment", before);
        }
    }

    /** A clip from the library: a segment the length of the clip, wherever the collapse puts it. */
    private void onDrop(ClipTimelineContext ctx, ClipTrack track, SlotUIState st, UIEvent e) {
        MontageDocument.Slot slot = slotOf(ctx, track);
        Object payload = e.dragHandler == null ? null : e.dragHandler.draggingObject;
        String ref = AnimAssetNodes.clipRefOf(payload);
        if (slot == null || ref == null || !ctx.writable()) {
            return;
        }
        Clip clip = AssetLookup.findByRef(ClipResource.INSTANCE, ref);
        if (clip == null) {
            return;
        }
        CompoundTag before = doc(ctx).snapshot();
        MontageDocument.Segment added = doc(ctx).addSegment(slot, ref, clip.duration(), ctx.xToTime(e.x));
        push(ctx, "es.montage.edit.add_segment", before);
        select(ctx, track, st, added);
        ctx.refreshPreview();
        e.stopPropagation();
    }

    private void removeSegment(ClipTimelineContext ctx, SlotUIState st, MontageDocument.Segment segment) {
        CompoundTag before = doc(ctx).snapshot();
        if (doc(ctx).removeSegment(segment)) {
            st.selected = null;
            push(ctx, "es.montage.edit.remove_segment", before);
            ctx.clearInspection();
            ctx.refreshPreview();
        }
    }

    private void resetSegment(ClipTimelineContext ctx, ClipTrack track, MontageDocument.Segment segment) {
        Clip clip = AssetLookup.findByRef(ClipResource.INSTANCE, segment.clipRef());
        if (clip == null) {
            return;
        }
        CompoundTag before = doc(ctx).snapshot();
        doc(ctx).resetSegmentLength(segment, clip.duration());
        push(ctx, "es.montage.edit.segment", before);
        ctx.refreshPreview();
        // the rows are rebuilt, not left to catch up: a value row reads its supplier only when told
        // to (LDLib2's ValueConfigurator polls under forceUpdate alone), so after a reset the End
        // Time field went on showing what the author had typed until the block was clicked again
        ctx.inspectProperty(track, IConfigurable.create(group -> inspectSegment(ctx, track, segment, group)));
    }

    // ---- slots ----

    private void slotMenu(TreeBuilder.Menu menu, ClipTimelineContext ctx, MontageDocument.Slot slot) {
        menu.leaf("es.montage.menu.new_slot", () -> addSlot(ctx));
        if (doc(ctx).slots().size() > 1) {
            menu.leaf("es.montage.menu.delete_slot", () -> {
                CompoundTag before = doc(ctx).snapshot();
                if (doc(ctx).removeSlot(slot)) {
                    push(ctx, "es.montage.edit.remove_slot", before);
                    ctx.clearInspection();
                }
            });
        }
        menu.leaf("es.montage.menu.duplicate_slot", () -> {
            CompoundTag before = doc(ctx).snapshot();
            doc(ctx).duplicateSlot(slot);
            push(ctx, "es.montage.edit.duplicate_slot", before);
        });
        menu.leaf("es.montage.menu.preview_slot", () -> {
            ((MontageEditorState) ctx.state()).setPreviewSlot(slot.name());
            ctx.requestRebuild(); // the header's mark moved
        });
    }

    /** Persona's "New Slot" — the group header's "+" and the row menu both end here. */
    public void addSlot(ClipTimelineContext ctx) {
        if (!ctx.writable()) {
            return;
        }
        CompoundTag before = doc(ctx).snapshot();
        doc(ctx).addSlot(null);
        push(ctx, "es.montage.edit.add_slot", before);
    }

    @Override
    public void buildTrackMenu(
            TreeBuilder.Menu menu, ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        MontageDocument.Slot slot = slotOf(ctx, track);
        if (slot != null && ctx.writable()) {
            slotMenu(menu, ctx, slot);
        }
    }

    /** The row itself selected: the slot's name and whether the preview listens on it. */
    @Override
    @Nullable
    public IConfigurable trackConfigurator(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        MontageDocument.Slot slot = slotOf(ctx, track);
        if (slot == null) {
            return null;
        }
        boolean readOnly = !ctx.writable();
        return IConfigurable.create(group -> {
            group.addConfigurator(new StringConfigurator(
                    "es.montage.slot.name",
                    slot::name,
                    value -> {
                        if (readOnly) {
                            return;
                        }
                        CompoundTag before = doc(ctx).snapshot();
                        if (doc(ctx).renameSlot(slot, value)) {
                            push(ctx, "es.montage.edit.rename_slot", before);
                        }
                    },
                    slot.name(),
                    false));
            BooleanConfigurator preview = new BooleanConfigurator(
                    "es.montage.slot.preview",
                    () -> slot.name().equals(doc(ctx).previewSlot()),
                    on -> {
                        if (on) {
                            ((MontageEditorState) ctx.state()).setPreviewSlot(slot.name());
                            ctx.requestRebuild();
                        }
                    },
                    slot.name().equals(doc(ctx).previewSlot()),
                    false);
            preview.setTips(Component.translatable("es.montage.slot.preview.tips"));
            group.addConfigurator(preview);
        });
    }

    // ---- a segment's details ----

    /**
     * The segment's rows. Start Time / End Time are the window of the clip this segment
     * plays, Play Rate its speed, Loop Count its repeats — Unreal's {@code FAnimSegment}, field for
     * field — and the segment's length on the track follows from the three:
     * {@code loops × (end − start) / |rate|}. That derived length is shown as a live row, because
     * "End Time got shorter and the block shrank" reads as "it got faster" until the arithmetic is
     * in front of you. Starting Position is derived too (the segments before it decide it), so it
     * is a live row as well rather than a number field nobody can type into.
     */
    private void inspectSegment(
            ClipTimelineContext ctx, ClipTrack track, MontageDocument.Segment segment, ConfiguratorGroup group) {
        MontageDocument document = doc(ctx);
        boolean readOnly = !ctx.writable();
        group.addConfigurator(
                InspectorFields.assetRef("es.montage.segment.clip", ESAssetKinds.CLIP, segment::clipRef, ref -> {
                    if (readOnly) {
                        return;
                    }
                    Clip clip = AssetLookup.findByRef(ClipResource.INSTANCE, ref);
                    CompoundTag before = document.snapshot();
                    document.setSegmentClip(segment, ref, clip == null ? segment.animEnd() : clip.duration());
                    push(ctx, "es.montage.edit.segment", before);
                    ctx.refreshPreview();
                }));
        var start = DetailsRows.readOnlyRow(
                "es.montage.segment.start", () -> String.format(Locale.ROOT, "%.3f s", segment.startPos()));
        start.setTips(Component.translatable("es.montage.segment.start.tips"));
        group.addConfigurator(start);
        // the 5th argument is forceUpdate, not read-only: segmentEdit refuses a read-only document
        NumberConfigurator animStart = new NumberConfigurator(
                "es.montage.segment.anim_start",
                segment::animStart,
                value -> segmentEdit(
                        ctx,
                        track,
                        segment,
                        () -> document.setSegmentRange(segment, value.floatValue(), segment.animEnd())),
                segment.animStart(),
                false);
        animStart.setRange(0f, Float.MAX_VALUE);
        animStart.setTips(Component.translatable("es.montage.segment.anim_start.tips"));
        group.addConfigurator(animStart);
        NumberConfigurator animEnd = new NumberConfigurator(
                "es.montage.segment.anim_end",
                segment::animEnd,
                value -> segmentEdit(
                        ctx,
                        track,
                        segment,
                        () -> document.setSegmentRange(segment, segment.animStart(), value.floatValue())),
                segment.animEnd(),
                false);
        animEnd.setRange(0f, Float.MAX_VALUE);
        animEnd.setTips(Component.translatable("es.montage.segment.anim_end.tips"));
        group.addConfigurator(animEnd);
        NumberConfigurator rate = new NumberConfigurator(
                "es.montage.segment.play_rate",
                segment::playRate,
                value -> segmentEdit(ctx, track, segment, () -> {
                    document.setSegmentPlayRate(segment, value.floatValue());
                    return true; // any rate is taken (a near-zero one reads as 1)
                }),
                segment.playRate(),
                false);
        rate.setTips(Component.translatable("es.montage.segment.play_rate.tips"));
        group.addConfigurator(rate);
        NumberConfigurator loops = new NumberConfigurator(
                "es.montage.segment.loop_count",
                segment::loopCount,
                value -> segmentEdit(ctx, track, segment, () -> {
                    document.setSegmentLoopCount(segment, value.intValue());
                    return true;
                }),
                segment.loopCount(),
                false);
        loops.setRange(1, 1000);
        loops.setTips(Component.translatable("es.montage.segment.loop_count.tips"));
        group.addConfigurator(loops);
        var length = DetailsRows.readOnlyRow(
                "es.montage.segment.length",
                () -> String.format(
                        Locale.ROOT,
                        "%.3f s  =  %d × (%.3f − %.3f) ÷ %.2f",
                        segment.length(),
                        segment.loopCount(),
                        segment.animEnd(),
                        segment.animStart(),
                        Math.abs(segment.playRate())));
        length.setTips(Component.translatable("es.montage.segment.length.tips"));
        group.addConfigurator(length);
        if (!readOnly) {
            ButtonConfigurator reset = new ButtonConfigurator(
                    "es.montage.segment.reset",
                    "es.montage.segment.reset.button",
                    button -> resetSegment(ctx, track, segment));
            reset.setId("es_montage_segment_reset");
            group.addConfigurator(reset);
        }
    }

    /**
     * One edit from a segment row. {@code mutation} answers whether the document took the value:
     * refused (an end before the start), the row is rebuilt to show what the document has, or it
     * would go on showing what was typed. Only when refused, not whenever nothing changed: the row
     * commits on every keystroke, and "0." is the value the document already holds while "0.3" is
     * being typed — rebuilding then took the caret away after the first character.
     */
    private void segmentEdit(
            ClipTimelineContext ctx, ClipTrack track, MontageDocument.Segment segment, BooleanSupplier mutation) {
        if (!ctx.writable()) {
            return;
        }
        CompoundTag before = doc(ctx).snapshot();
        boolean taken = mutation.getAsBoolean();
        if (!taken) {
            ctx.inspectProperty(track, IConfigurable.create(group -> inspectSegment(ctx, track, segment, group)));
            return;
        }
        push(ctx, "es.montage.edit.segment", before);
        ctx.refreshPreview();
    }

    /** One history entry for whatever changed since {@code before}; nothing when nothing did. */
    private static void push(ClipTimelineContext ctx, String key, CompoundTag before) {
        MontageDocument document = doc(ctx);
        CompoundTag after = document.snapshot();
        if (before.equals(after)) {
            return;
        }
        ctx.pushApplied(key, () -> restore(ctx, after), () -> restore(ctx, before));
        ctx.requestRebuild(); // a slot may have come or gone; a segment redraws anyway
    }

    private static void restore(ClipTimelineContext ctx, CompoundTag tag) {
        doc(ctx).restore(tag);
        // before anything is told: the restore rebuilt every slot, segment and section from a tag,
        // so this row's selection and the Details pane hold objects the document no longer contains,
        // and every edit made through them would silently do nothing
        ctx.dropSelections();
        ctx.state().notifyReloaded();
        ctx.requestRebuild();
    }

    // ---- selection plumbing ----

    @Override
    public boolean deleteSelection(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        SlotUIState st = (SlotUIState) state;
        if (st.selected == null || !ctx.writable()) {
            return false;
        }
        removeSegment(ctx, st, st.selected);
        return true;
    }

    @Override
    public boolean hasSubSelection(ClipTrackUIState state) {
        return ((SlotUIState) state).selected != null;
    }

    @Override
    public boolean clearSubSelection(ClipTrackUIState state) {
        ((SlotUIState) state).selected = null;
        return false;
    }

    @Override
    public float contentEnd(ClipTimelineContext ctx, ClipTrack track) {
        MontageDocument.Slot slot = slotOf(ctx, track);
        return slot == null ? 0f : slot.length();
    }
}
