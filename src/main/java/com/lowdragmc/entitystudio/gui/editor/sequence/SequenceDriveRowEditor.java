package com.lowdragmc.entitystudio.gui.editor.sequence;

import static com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTimelineContext.safeKey;

import com.lowdragmc.entitystudio.client.fx.FxProperties;
import com.lowdragmc.entitystudio.client.notify.FxDrive;
import com.lowdragmc.entitystudio.client.notify.FxPropertyDrive;
import com.lowdragmc.entitystudio.gui.editor.clip.FxDriveChannel;
import com.lowdragmc.entitystudio.gui.editor.clip.KeyedDocument;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTimelineContext;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrack;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrackUIState;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.CurveRowEditor;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Point;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Row;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Slot;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The row that draws and edits what an effect section does to one property of its effect: the curve box the clip and
 * montage timelines have, graph and tangents and all ({@link CurveRowEditor}), over curves kept on the section.
 *
 * <p>What a montage's timeline has under a Timed Photon FX notify ({@code FxDriveTrackEditor}), with a section's
 * length where that has the notify's window: the curves are kept over the section's own 0 to 1, so a section moved or
 * stretched takes them with it, and drawn in the sequence's seconds ({@link FxDriveChannel}).
 *
 * <p>No add and no remove on the row: which properties a section animates is chosen in Details, where the effect's
 * objects and properties can be browsed, and a row is there because an entry of that list is.
 */
public final class SequenceDriveRowEditor extends CurveRowEditor {

    public static final SequenceDriveRowEditor INSTANCE = new SequenceDriveRowEditor();

    private SequenceDriveRowEditor() {}

    @Override
    protected KeyedDocument keysOf(ClipTimelineContext ctx) {
        return SequenceEditorState.documentOf(ctx).curveKeys();
    }

    /**
     * As the whole sequence before and after, which is how every other edit of a sequence is remembered: a step that
     * put keys back into a view would find the view standing for nothing once another step had made the document's
     * rows again.
     */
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
    protected List<CurveRef> curvesOf(ClipTimelineContext ctx, ClipTrack track) {
        if (!(track instanceof SequenceTracks.DriveRow row)) {
            return List.of();
        }
        SequenceDocument document = SequenceEditorState.documentOf(ctx);
        List<FxDriveChannel> channels = channelsOf(document, row);
        FxPropertyDrive drive = driveOf(document, row);
        if (drive == null) {
            return List.of();
        }
        List<CurveRef> curves = new ArrayList<>(channels.size());
        for (int c = 0; c < channels.size(); c++) {
            curves.add(new CurveRef(
                    channels.get(c),
                    0,
                    // from the animation as it is now, not the view's own name: aimed at another property as wide, the
                    // view is the one it was
                    Component.literal(channelLabel(drive, c)),
                    channels.size() <= 1 ? FLOAT_COLOR : AXIS_COLORS[Math.min(c, AXIS_COLORS.length - 1)]));
        }
        return curves;
    }

    /**
     * The curves of what {@code row} stands for as the timeline edits them, one a channel of the property, read again
     * from the section if it has changed under them; none when the section or its animation is gone.
     */
    public static List<FxDriveChannel> channelsOf(SequenceDocument document, SequenceTracks.DriveRow row) {
        FxPropertyDrive drive = driveOf(document, row);
        if (drive == null) {
            return List.of();
        }
        List<FxDriveChannel> channels = new ArrayList<>(drive.channelCount());
        for (int c = 0; c < drive.channelCount(); c++) {
            final int channel = c;
            String label = channelLabel(drive, c);
            // Kept by the document, not made here: a row is made again with the timeline, and a channel is identity to
            // whatever edits keys.
            //
            // And kept under where the row is and nothing of what it animates, though the row's own key has both.
            // An animation aimed at another object keeps its curves (FxDriveRows.rebound), and a second view of the
            // same curves would be told of every edit too and write its own, older keys back over them: whichever of
            // the two the document came to first won, and the edit was lost half the time.
            FxDriveChannel view = document.curveKeys()
                    .externalChannel(
                            row.place() + ":" + c,
                            () -> new FxDriveChannel(new SectionWindow(document, row), channel, label));
            view.sync();
            channels.add(view);
        }
        return channels;
    }

    /** The keyframed animation {@code row} stands for as it is now; null when it, or its section, is gone. */
    @Nullable
    private static FxPropertyDrive driveOf(SequenceDocument document, SequenceTracks.DriveRow row) {
        SectionWindow window = new SectionWindow(document, row);
        return window.get() == null ? null : window.drive();
    }

    private static String channelLabel(FxPropertyDrive drive, int channel) {
        String property = FxProperties.propertyLabel(drive.property());
        return drive.channelCount() > 1 ? property + "." + axis(channel) : property;
    }

    @Override
    public UIElement buildHeaderContent(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        return labelHeader(
                ctx.idPrefix() + "_drive_header_" + safeKey(track),
                "es-clip-track-curve",
                track.displayName(),
                ColorPattern.LIGHT_GRAY.color);
    }

    /**
     * An effect section as what a curve is measured across, found again by where it is each time it is wanted: an undo
     * makes every row and point of the document again.
     */
    private static final class SectionWindow implements Supplier<FxDriveChannel.Window>, FxDriveChannel.Window {

        private final SequenceDocument document;

        @Nullable
        private final Slot slot;

        private final int index;
        private final int pointIndex;
        private final int driveIndex;

        /** The section as of the last {@link #get}. */
        @Nullable
        private Point point;

        SectionWindow(SequenceDocument document, SequenceTracks.DriveRow row) {
            this.document = document;
            this.slot = row.slot();
            this.index = row.index();
            this.pointIndex = row.point();
            this.driveIndex = row.drive();
        }

        @Override
        @Nullable
        public FxDriveChannel.Window get() {
            point = null;
            // by its id: the slot object too is made again by an undo
            Slot now = slot == null ? null : document.slot(slot.id);
            List<Row> rows = slot == null ? document.rows() : now == null ? List.of() : now.rows;
            if (index < rows.size() && rows.get(index).type == SequenceRowTypes.FX) {
                List<Point> points = rows.get(index).points;
                point = pointIndex < points.size() ? points.get(pointIndex) : null;
            }
            return point == null ? null : this;
        }

        @Override
        public float start() {
            return point == null ? 0f : point.time;
        }

        @Override
        public float length() {
            return point == null ? 0f : point.duration;
        }

        @Override
        @Nullable
        public FxPropertyDrive drive() {
            if (point == null) {
                return null;
            }
            List<FxDrive> drives = SequenceRowTypes.drivesOf(point);
            return driveIndex < drives.size() && drives.get(driveIndex) instanceof FxPropertyDrive drive ? drive : null;
        }

        @Override
        public void write(FxPropertyDrive drive) {
            if (point == null) {
                return;
            }
            List<FxDrive> drives = new ArrayList<>(SequenceRowTypes.drivesOf(point));
            if (driveIndex < drives.size()) {
                drives.set(driveIndex, drive);
                point.values.put(SequenceRowTypes.DRIVES, List.copyOf(drives));
                document.touch();
            }
        }
    }
}
