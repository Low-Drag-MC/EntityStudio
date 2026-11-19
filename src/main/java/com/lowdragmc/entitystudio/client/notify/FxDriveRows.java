package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.client.fx.FxPickers;
import com.lowdragmc.entitystudio.client.fx.FxPropertyTypes;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.photon.client.fx.timeline.AnimatedPropertyType;
import com.lowdragmc.photon.client.fx.timeline.property.ColorPropertyType;
import com.lowdragmc.photon.client.gameobject.FXObject;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Inspector rows for a list of {@link FxDrive}s: which FX properties something animates over its length, and for a
 * colour the colour itself. Shared by a Timed Photon FX notify's window and a sequence's effect section.
 *
 * <p>A numeric row is two pickers (object, property); its curves are drawn on the timeline beside the other keys,
 * where the length is visible (owner's decision: the binding list here, the keys there). A colour row also carries
 * Photon's own colour control ({@link FxColorDrive}), since a colour has no curves to draw.
 */
public final class FxDriveRows {

    private FxDriveRows() {}

    /**
     * @param fx     the FX whose objects and properties the pickers browse
     * @param drives the current list, read again every tick
     * @param set    takes the list whenever a row is added, removed, moved or retargeted. A colour changed in place by
     *               its control does not come through here: the control edits the drive it was built on
     */
    public static ArrayConfiguratorGroup<FxDrive> build(
            Supplier<String> fx, Supplier<List<FxDrive>> drives, Consumer<List<FxDrive>> set) {
        // Expanded, because the + that adds a binding is inside the fold and nothing else says anything can be
        // animated. Re-read every tick (LDLib2's forceUpdate), because the list changes from outside: a key dragged on
        // the timeline replaces its drive, and an undo replaces the lot. A row holding the object it was built with
        // would hand that stale copy back on its next picker change, throwing away every key drawn since.
        ArrayConfiguratorGroup<FxDrive> rows = new ArrayConfiguratorGroup<>(
                "es.notify.drives", false, drives, (get, change) -> driveRow(fx, get, change), true);
        rows.setAddDefault(() -> new FxPropertyDrive("", "", null));
        rows.setCanAdd(true);
        rows.setCanRemove(true);
        rows.setCanReorder(true);
        rows.setOnUpdate(list -> set.accept(List.copyOf(list)));
        rows.addButton.setId("es_notify_drive_add");
        rows.removeButton.setId("es_notify_drive_remove");
        return rows;
    }

    private static Configurator driveRow(Supplier<String> fx, Supplier<FxDrive> get, Consumer<FxDrive> set) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        row.setCanCollapse(false);
        fillDriveRow(fx, row, get, set);
        return row;
    }

    /**
     * The two pickers, and for a colour the colour control. Rebuilt by the row itself ({@link #retarget}), not by the
     * list: LDLib2's {@code ArrayConfiguratorGroup} only rebuilds an entry whose object stops matching the list's, and
     * the setter that put the new drive in the list put it on the entry too.
     */
    private static void fillDriveRow(
            Supplier<String> fx, ConfiguratorGroup row, Supplier<FxDrive> get, Consumer<FxDrive> set) {
        FxPickers.addObjectPicker(
                row,
                "es.notify.drive_object",
                fx,
                () -> get.get().object(),
                value -> retarget(fx, row, get, set, value, get.get().property()));
        FxPickers.addPropertyPicker(
                row,
                "es.notify.drive_property",
                fx,
                () -> get.get().object(),
                () -> get.get().property(),
                value -> retarget(fx, row, get, set, get.get().object(), value));
        // Photon's own control, built from Photon's annotation on the drive's field
        if (get.get() instanceof FxColorDrive color) {
            ConfiguratorParser.createConfigurators(row, color);
        }
    }

    /**
     * Retargets the row's drive, and rebuilds the row whenever the drive object changes, not only its kind: LDLib2
     * binds a control to the instance it was built from ({@code ConfiguratorParser} closes over it), and every retarget
     * of a colour row returns a new {@code FxColorDrive}, so a row left standing would keep Photon's colour control
     * wired to the discarded drive. Compared by identity, because {@link #rebound} returns the same object when nothing
     * moved.
     */
    private static void retarget(
            Supplier<String> fx,
            ConfiguratorGroup row,
            Supplier<FxDrive> get,
            Consumer<FxDrive> set,
            String object,
            String property) {
        FxDrive before = get.get();
        FxDrive after = rebound(fx.get(), before, object, property);
        set.accept(after);
        if (before != after) {
            row.removeAllConfigurators();
            fillDriveRow(fx, row, get, set);
        }
    }

    /**
     * The drive retargeted to fit its new property: a colour becomes a colour drive carrying Photon's own function;
     * anything else becomes one curve per channel, stepped if the property is discrete. A new drive is seeded from the
     * FX's authored value, so the change is invisible until the author edits it.
     *
     * <p>The same channel count keeps the curves, and so does a property the FX cannot resolve: an FX that failed to
     * load, or whose slot was renamed, would otherwise throw away an envelope the moment its row was touched.
     */
    private static FxDrive rebound(String fx, FxDrive drive, String object, String property) {
        String to = property == null ? "" : property;
        if (drive.object().equals(object) && drive.property().equals(to)) {
            return drive;
        }
        FXObject target = FxPropertyTypes.authored(fx, object);
        AnimatedPropertyType type = target == null ? null : FxPropertyTypes.find(target.getFXObjectType(), to);
        if (type instanceof ColorPropertyType color) {
            return drive instanceof FxColorDrive kept
                    ? kept.retargeted(object, to)
                    : FxColorDrive.seeded(object, to, color.captureHDRColor(target), color.isHDR(target));
        }
        float[] authored = FxPropertyTypes.capture(fx, object, to);
        if (authored == null || (drive instanceof FxPropertyDrive curves && authored.length == curves.channelCount())) {
            return drive.retargeted(object, to);
        }
        return FxPropertyDrive.seeded(
                object,
                to,
                authored,
                FxPropertyTypes.stepped(fx, object, to) ? Interpolation.STEP : Interpolation.LINEAR);
    }
}
