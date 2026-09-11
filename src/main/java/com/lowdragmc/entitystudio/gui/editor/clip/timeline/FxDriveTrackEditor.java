package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import com.lowdragmc.entitystudio.client.fx.FxProperties;
import com.lowdragmc.entitystudio.client.fx.FxPropertyTypes;
import com.lowdragmc.entitystudio.client.notify.FxPropertyDrive;
import com.lowdragmc.entitystudio.client.notify.TimedPhotonFxNotify;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import com.lowdragmc.entitystudio.gui.editor.clip.FxDriveChannel;
import com.lowdragmc.entitystudio.gui.editor.clip.KeyedDocument;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

import static com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTimelineContext.safeKey;

/**
 * The row that draws and edits an FX notify's property animation (doc 27 §10) — a
 * {@link CurveRowEditor} whose curves come off the notify rather than out of the document.
 *
 * <p>Everything about <i>editing</i> keys is inherited: the collapsed thumbnail, the graph, the
 * drag, the marquee, copy/paste, the undo snapshots. All this class supplies is which curves the row
 * shows ({@link FxDriveChannel}, one per channel of the drive) and what to call them — which is the
 * same division of labour the named-curve row and the additive row already have.
 *
 * <p>⚠️ No <b>add</b> and no <b>remove</b> on this row. Which properties a window animates is chosen
 * in the Inspector, where the FX's objects and properties can be browsed; a row exists because a
 * binding does. Removing the row would mean removing the binding, and a timeline row's delete key
 * means "delete the selected keys" everywhere else in this editor.
 */
public class FxDriveTrackEditor extends CurveRowEditor {

    public static final FxDriveTrackEditor INSTANCE = new FxDriveTrackEditor();

    private FxDriveTrackEditor() {
    }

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
            // ⚠️ Kept by the document, not made here: a row is a value object rebuilt every time the
            // timeline rebuilds, and a channel is identity to the undo stack. See KeyedDocument.
            FxDriveChannel view = document.externalChannel(track.key() + ":" + c,
                    () -> new FxDriveChannel(notifies, row.notifyId(), row.driveIndex(), channel, label));
            view.sync();
            curves.add(new CurveRef(view, 0, Component.literal(label), colorOf(drive, c)));
        }
        return curves;
    }

    /** Alpha and intensity, after the three {@link #AXIS_COLORS} that double as R / G / B. */
    private static final int[] COLOR_EXTRAS = {0xFFD0D0D0, 0xFFE0E0A0};

    /**
     * X / Y / Z for a vector, R / G / B / A (/ intensity) for a colour, and the plain curve colour
     * for a scalar — the axis colours serve both, as Unreal's transform curve colours do.
     */
    private static int colorOf(FxPropertyDrive drive, int channel) {
        if (drive.channelCount() <= 1) {
            return FLOAT_COLOR;
        }
        return channel < AXIS_COLORS.length ? AXIS_COLORS[channel]
                : COLOR_EXTRAS[Math.min(channel - AXIS_COLORS.length, COLOR_EXTRAS.length - 1)];
    }

    private static String channelLabel(FxPropertyDrive drive, int channel) {
        String property = FxProperties.propertyLabel(drive.property());
        return drive.channelCount() > 1 ? property + "." + channelName(drive, channel) : property;
    }

    /**
     * What one curve of a multi-channel property is called.
     *
     * <p>A colour is the one property wider than three, and it is the components of a colour rather
     * than of a vector — an author reading {@code startColor.y} would have to work out that y is
     * green (doc 27 §10.2).
     */
    private static String channelName(FxPropertyDrive drive, int channel) {
        if (drive.channelCount() < FxPropertyTypes.COLOR_CHANNELS) {
            return axis(channel);
        }
        return switch (channel) {
            case 0 -> "r";
            case 1 -> "g";
            case 2 -> "b";
            case 3 -> "a";
            default -> "intensity";
        };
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
     * shortened under an open row — or the row's entry is a <b>colour</b> now, which has no curves
     * (the property picker can turn one into the other).
     */
    @Nullable
    private static FxPropertyDrive driveOf(@Nullable TimedPhotonFxNotify notify, FxDriveTrack row) {
        if (notify == null || row.driveIndex() >= notify.drives().size()) {
            return null;
        }
        return notify.drives().get(row.driveIndex()) instanceof FxPropertyDrive drive
                && drive.channelCount() > 0 ? drive : null;
    }

    // ------------------------------------------------------------------ header

    @Override
    public UIElement buildHeaderContent(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        return labelHeader(ctx.idPrefix() + "_drive_header_" + safeKey(track), "es-clip-track-curve",
                track.displayName(), ColorPattern.LIGHT_GRAY.color);
    }
}
