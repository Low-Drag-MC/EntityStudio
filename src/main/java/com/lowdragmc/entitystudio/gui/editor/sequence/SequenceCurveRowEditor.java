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
 * The row under a row of keys that has its curves: what a position's three numbers, a facing's two or a property's one
 * do between the keys, in the curve box a clip's and a montage's curves are edited in ({@link CurveRowEditor}) — the
 * graph, a key dragged up and down as well as along, a double click for a key where the curve is, and the two handles
 * of a key that eases.
 *
 * <p>The keys are the row above's ({@link SequenceRowChannel}): a key dragged here is the same key moved on the lane,
 * and one put from the level appears here. How a key goes on to the next is each key's own in a sequence, so a picked
 * key has that choice in Details where a clip's has the channel's.
 */
public final class SequenceCurveRowEditor extends CurveRowEditor {

    public static final SequenceCurveRowEditor INSTANCE = new SequenceCurveRowEditor();

    private SequenceCurveRowEditor() {}

    /**
     * Open from the first: the row is itself under a row that starts shut, and is there for its box — opening the row
     * of keys is asking to see the curves.
     */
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

    /** As the whole sequence before and after, for the reason {@link SequenceDriveRowEditor} gives. */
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

    /**
     * The row's numbers as the curve box edits them, read again from the row if anything else has changed it; null
     * when the row is gone.
     */
    @Nullable
    public static SequenceRowChannel channelOf(SequenceDocument document, SequenceTracks.CurveRow row) {
        Row keys = row.row(document);
        if (keys == null) {
            return null;
        }
        List<String> fields = SequenceRowTypes.curveFields(keys.type);
        // Kept by the document, under where the row is: a row is made again with the timeline, and a channel is
        // identity to whatever edits keys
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
     * The row's curves, faintly, across a lane {@code h} high: what the row of keys above draws behind its keys. Fitted
     * to what the numbers reach each time it is drawn — the box below keeps the range its author left it at, and a
     * thumbnail that kept one too would show a key dragged far as a line off its edge.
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
        // never closer than half a unit either side: numbers that are all but the same are a flat line, not a range
        float pad = Math.max(0.5f, (max - min) * 0.15f);
        for (CurveRef curve : curves) {
            drawPolyline(ctx, graphics, curve, x, y + 1, w, h - 2, min - pad, max + pad, 0x70);
        }
    }

    /**
     * A key picked in the box is shown in Details as its point is when picked on the row of keys above: the same
     * rows — its time, each number under its own name and within its own limits, how it goes on to the next — changing
     * the point itself, each change a step of History.
     *
     * <p>Not the box's own rows for a key. Those hold the key object, and a key of this channel is a view: the keys
     * are made again whenever the row is read again, and rows holding the old one would then change nothing.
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
        // in the colour of the row whose curves they are
        SequenceIcons.lead(
                header, SequenceIcons.curves(keys == null ? ColorPattern.LIGHT_GRAY.color : keys.type.tint()));
        return header;
    }
}
