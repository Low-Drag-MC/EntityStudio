package com.lowdragmc.entitystudio.gui.editor.sequence;

import static com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTimelineContext.safeKey;

import com.lowdragmc.entitystudio.gui.editor.clip.KeyedDocument;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTimelineContext;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrack;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrackUIState;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.CurveRowEditor;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Point;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Row;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The curve row under a row of keys: what a position's three numbers, a facing's two or a property's one do between
 * the keys, in the curve box clip and montage curves are edited in ({@link CurveRowEditor}).
 *
 * <p>The keys are the row above's ({@link SequenceRowChannel}): a key dragged here is the same key moved on the lane.
 * Interpolation is each key's own in a sequence, so a picked key has that choice in Details where a clip's has the
 * channel's.
 */
public final class SequenceCurveRowEditor extends CurveRowEditor {

    public static final SequenceCurveRowEditor INSTANCE = new SequenceCurveRowEditor();

    private SequenceCurveRowEditor() {}

    /** Starts open: it sits under a row of keys that starts shut, and opening that row is asking to see the curves. */
    @Override
    public CurveRowUIState createState() {
        CurveRowUIState state = super.createState();
        state.expanded = true;
        return state;
    }

    @Override
    protected KeyedDocument keysOf(ClipTimelineContext ctx) {
        return SequenceEditorState.documentOf(ctx).curveKeys();
    }

    /** Whole-document snapshots, for the reason {@link SequenceDriveRowEditor} gives. */
    @Override
    protected void recordKeyEdit(ClipTimelineContext ctx, String nameKey, Runnable redo, Runnable undo) {
        SequenceDocument document = SequenceEditorState.documentOf(ctx);
        undo.run();
        CompoundTag before = document.snapshot();
        redo.run();
        CompoundTag after = document.snapshot();
        ctx.pushApplied(
                nameKey,
                () -> SequenceSettingsRowEditor.restore(ctx, document, after),
                () -> SequenceSettingsRowEditor.restore(ctx, document, before));
    }

    @Override
    protected boolean interpolatesByChannel() {
        return false;
    }

    /** Synced from the row on every call; null when the row is gone. */
    @Nullable
    public static SequenceRowChannel channelOf(SequenceDocument document, SequenceTracks.CurveRow row) {
        Row keys = row.row(document);
        if (keys == null) {
            return null;
        }
        List<String> fields = SequenceRowTypes.curveFields(keys.type);
        // kept by the document under the row's place: see SequenceDriveRowEditor.channelsOf
        SequenceRowChannel channel = document.curveKeys()
                .externalChannel(
                        row.place(),
                        () -> new SequenceRowChannel(document, () -> row.row(document), fields, keys.type.id()));
        channel.sync();
        return channel;
    }

    @Override
    protected List<CurveRef> curvesOf(ClipTimelineContext ctx, ClipTrack track) {
        if (!(track instanceof SequenceTracks.CurveRow row)) {
            return List.of();
        }
        SequenceDocument document = SequenceEditorState.documentOf(ctx);
        SequenceRowChannel channel = channelOf(document, row);
        Row keys = row.row(document);
        if (channel == null || keys == null) {
            return List.of();
        }
        List<CurveRef> curves = new ArrayList<>(channel.components());
        for (int c = 0; c < channel.components(); c++) {
            curves.add(new CurveRef(
                    channel,
                    c,
                    Component.translatable(SequenceRowTypes.labelOf(keys.type, channel.field(c))),
                    channel.components() <= 1 ? FLOAT_COLOR : AXIS_COLORS[Math.min(c, AXIS_COLORS.length - 1)]));
        }
        return curves;
    }

    /**
     * Faint curves drawn behind the keys of the row above, fitted to the values on every draw: a kept range (as the box
     * below has) would show a key dragged far as a line off the edge.
     */
    public void drawThumbnail(
            ClipTimelineContext ctx,
            GuiGraphics graphics,
            SequenceTracks.CurveRow row,
            float x,
            float y,
            float w,
            float h) {
        List<CurveRef> curves = curvesOf(ctx, row);
        float min = Float.MAX_VALUE;
        float max = -Float.MAX_VALUE;
        for (CurveRef curve : curves) {
            for (KeyedDocument.Key key : curve.channel().keys()) {
                float value = key.value()[curve.component()];
                min = Math.min(min, value);
                max = Math.max(max, value);
            }
        }
        if (min > max) {
            return;
        }
        // at least half a unit each side, so near-equal values draw as a flat line rather than a range
        float pad = Math.max(0.5f, (max - min) * 0.15f);
        for (CurveRef curve : curves) {
            drawPolyline(ctx, graphics, curve, x, y + 1, w, h - 2, min - pad, max + pad, 0x70);
        }
    }

    /**
     * The point's own Details, as when picked on the row of keys above. Not the box's rows for a key: those hold the
     * key object, and this channel's keys are made again whenever the row is read again, so they would change nothing.
     */
    @Override
    protected IConfigurable keyConfigurator(
            ClipTimelineContext ctx, ClipTrack track, CurveRef curve, KeyedDocument.Key key) {
        Point point =
                curve.channel() instanceof SequenceRowChannel channel ? channel.pointOf(channel.indexOf(key)) : null;
        Row row = point == null ? null : point.owner;
        return IConfigurable.create(group -> {
            if (row != null) {
                SequenceRowEditor.KEYED.inspect(ctx, row, point, group);
            }
        });
    }

    @Override
    public UIElement buildHeaderContent(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        UIElement header = labelHeader(
                ctx.idPrefix() + "_curve_header_" + safeKey(track),
                "es-clip-track-curve",
                track.displayName(),
                ColorPattern.LIGHT_GRAY.color);
        Row keys = track instanceof SequenceTracks.CurveRow row ? row.row(SequenceEditorState.documentOf(ctx)) : null;
        SequenceIcons.lead(
                header, SequenceIcons.curves(keys == null ? ColorPattern.LIGHT_GRAY.color : keys.type.tint()));
        return header;
    }
}
