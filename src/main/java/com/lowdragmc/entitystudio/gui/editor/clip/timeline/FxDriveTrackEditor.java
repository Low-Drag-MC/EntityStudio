package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import static com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTimelineContext.safeKey;

import com.lowdragmc.entitystudio.client.fx.FxProperties;
import com.lowdragmc.entitystudio.client.notify.FxPropertyDrive;
import com.lowdragmc.entitystudio.client.notify.TimedPhotonFxNotify;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import com.lowdragmc.entitystudio.gui.editor.clip.FxDriveChannel;
import com.lowdragmc.entitystudio.gui.editor.clip.KeyedDocument;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The row that draws and edits an FX notify's property animation (doc 27 §10) — a
 * {@link CurveRowEditor} whose curves come off the notify rather than out of the document.
 *
 * <p>Everything about editing keys is inherited (thumbnail, graph, drag, marquee, copy/paste, undo
 * snapshots); this class supplies which curves the row shows ({@link FxDriveChannel}, one per
 * channel of the drive) and what to call them, as the named-curve and additive rows do.
 *
 * <p>No add and no remove on this row. Which properties a window animates is chosen in the
 * Inspector, where the FX's objects and properties can be browsed; a row exists because a binding
 * does. Removing the row would mean removing the binding, and a row's delete key means "delete the
 * selected keys" everywhere else in this editor.
 */
public class FxDriveTrackEditor extends CurveRowEditor {

    public static final FxDriveTrackEditor INSTANCE = new FxDriveTrackEditor();

    private FxDriveTrackEditor() {}

    @Override
    protected List<CurveRef> curvesOf(ClipTimelineContext ctx, ClipTrack track) {
        if (!(track instanceof FxDriveTrack row)) {
            return List.of();
        }
        NotifyDocument notifies = NotifyDocument.of(ctx);
        TimedPhotonFxNotify notify = notifyOf(notifies, row);
        FxPropertyDrive drive = driveOf(notify, row);
        if (drive == null) {
            return List.of();
        }
        KeyedDocument document = ClipTimelineContext.curveDocument(ctx);
        List<CurveRef> curves = new ArrayList<>(drive.channelCount());
        for (int c = 0; c < drive.channelCount(); c++) {
            final int channel = c;
            String label = channelLabel(drive, c);
            // kept by the document, not made here: a row is rebuilt with the timeline, and a channel
            // is identity to the undo stack (see KeyedDocument)
            FxDriveChannel view = document.externalChannel(
                    track.key() + ":" + c,
                    () -> new FxDriveChannel(notifies, row.notifyId(), row.driveIndex(), channel, label));
            view.sync();
            curves.add(new CurveRef(view, 0, Component.literal(label), colorOf(drive, c)));
        }
        return curves;
    }

    /**
     * X / Y / Z for a vector and the plain curve colour for a scalar — the axis colours, as Unreal's
     * transform curve colours do. Nothing here is wider than three: a colour is the one property that
     * is, and it is not keyframed ({@code FxColorDrive}), so it has no row.
     */
    private static int colorOf(FxPropertyDrive drive, int channel) {
        if (drive.channelCount() <= 1) {
            return FLOAT_COLOR;
        }
        return AXIS_COLORS[Math.min(channel, AXIS_COLORS.length - 1)];
    }

    private static String channelLabel(FxPropertyDrive drive, int channel) {
        String property = FxProperties.propertyLabel(drive.property());
        return drive.channelCount() > 1 ? property + "." + axis(channel) : property;
    }

    @Nullable
    private static TimedPhotonFxNotify notifyOf(NotifyDocument document, FxDriveTrack row) {
        for (ClipDocument.NotifyItem item : document.notifies()) {
            if (item.id() == row.notifyId() && item.instance() instanceof TimedPhotonFxNotify notify) {
                return notify;
            }
        }
        return null;
    }

    /**
     * The keyframed animation this row draws, or null: the notify was deleted or its binding list
     * shortened under an open row, or the row's entry is a colour now, which has no curves (the
     * property picker can turn one into the other).
     */
    @Nullable
    private static FxPropertyDrive driveOf(@Nullable TimedPhotonFxNotify notify, FxDriveTrack row) {
        if (notify == null || row.driveIndex() >= notify.drives().size()) {
            return null;
        }
        return notify.drives().get(row.driveIndex()) instanceof FxPropertyDrive drive && drive.channelCount() > 0
                ? drive
                : null;
    }

    // ------------------------------------------------------------------ header

    @Override
    public UIElement buildHeaderContent(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        return labelHeader(
                ctx.idPrefix() + "_drive_header_" + safeKey(track),
                "es-clip-track-curve",
                track.displayName(),
                ColorPattern.LIGHT_GRAY.color);
    }
}
