package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import com.lowdragmc.entitystudio.client.fx.FxProperties;
import com.lowdragmc.entitystudio.client.notify.FxDrive;
import com.lowdragmc.entitystudio.client.notify.FxPropertyDrive;
import com.lowdragmc.entitystudio.client.notify.TimedPhotonFxNotify;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;

/**
 * One property animation of one FX notify, as a timeline row (doc 27 §10) — the curves of a
 * {@link FxPropertyDrive}, drawn under the notify track the notify sits on.
 *
 * <p>Here rather than in a view of its own, and under the notify's own track rather than beside the
 * clip's named curves: these keys mean "across this window", so they are only legible next to the
 * window. Photon likewise animates an FX object's properties on the FX's own timeline, and Persona's
 * curve rows are on the animation's.
 *
 * <p>A row per drive, one curve per channel: a scalar property is one curve, a vector three
 * independent ones, because the notify stores them that way (as Photon does). This is the one keyed
 * row in the editor where X may carry a key that Y does not, as Unreal's transform curve can.
 *
 * @param notifyId   the event id, not the item — an undo rebuilds the items
 * @param driveIndex which of the notify's property animations
 * @param label      what to call the row, as of the rebuild that made it
 */
public record FxDriveTrack(int notifyId, int driveIndex, String label) implements ClipTrack {

    @Override
    public String key() {
        return "drive:" + notifyId + ":" + driveIndex;
    }

    @Override
    public Component displayName() {
        // the author's own object and property names, never a translation key — see ClipTrack#displayName
        return Component.literal(label);
    }

    @Override
    public ClipTrackEditor editor() {
        return FxDriveTrackEditor.INSTANCE;
    }

    /** Under a notify track, which is itself under the Notifies group. */
    @Override
    public int depth() {
        return 2;
    }

    /**
     * The rows for every property animation of every FX notify on {@code lane}, in the notifies'
     * order.
     *
     * <p>Keyframed animations only. A colour animation has no curves to draw: it is Photon's own
     * colour or gradient, authored in the Inspector with Photon's control, and a gradient is already a
     * function of the window's {@code 0..1} (doc 27 §10.2.1).
     *
     * <p>Nor a row for a binding that names nothing yet: the Inspector's + adds an empty binding, which
     * would be a nameless row with no curves until both pickers are filled in. It has no channels,
     * which {@code FxDriveTrackEditor} already treats as "no curves to draw".
     */
    public static List<ClipTrack> rowsOf(NotifyDocument document, int lane) {
        List<ClipTrack> rows = new ArrayList<>();
        for (ClipDocument.NotifyItem item : document.notifies()) {
            if (item.track() != lane || !(item.instance() instanceof TimedPhotonFxNotify notify)) {
                continue;
            }
            List<FxDrive> drives = notify.drives();
            for (int i = 0; i < drives.size(); i++) {
                if (drives.get(i) instanceof FxPropertyDrive curves && curves.channelCount() > 0) {
                    rows.add(new FxDriveTrack(item.id(), i, labelOf(notify, curves)));
                }
            }
        }
        return rows;
    }

    /**
     * {@code "<notify> / <object> / <property>"} — three names because all three vary: one notify may
     * animate two objects, and two notifies on one track may animate the same one.
     */
    private static String labelOf(TimedPhotonFxNotify notify, FxDrive drive) {
        return notify.displayLabel() + " / " + drive.object() + " / " + FxProperties.propertyLabel(drive.property());
    }
}
