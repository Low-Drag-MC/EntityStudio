package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * One bone, as a row of a list — Unreal's {@code TArray<FBoneReference>} where the array holds
 * nothing but bones ({@code FAnimNode_OrientationWarping::SpineBones} and its {@code IKFootBones}).
 *
 * <p>A row type for a single field, because every other list on these nodes is a row list: that gives
 * the author add/remove/reorder controls and a bone field to drag a bone onto from the Skeleton
 * panel. A {@code ;}-separated String in a text box would be the only list typed by hand, and the
 * only one that could not say a name is not on the rig.
 */
public final class WarpBoneRow {

    /** The bone this row names. */
    @Configurable(name = "es.warp_bone.bone", tips = "es.warp_bone.bone.tips")
    public BoneName bone = BoneName.EMPTY;

    public static WarpBoneRow parse(String text) {
        return SettingsRowCodec.parse(text, new WarpBoneRow());
    }

    /** The non-blank bone names of a packed list ({@code ;}-separated rows). */
    public static java.util.List<String> names(String packed) {
        java.util.List<String> names = new java.util.ArrayList<>();
        if (packed == null || packed.isBlank()) {
            return names;
        }
        for (String part : packed.split(";")) {
            if (!part.isBlank()) {
                String name = parse(part.trim()).bone.name();
                if (!name.isEmpty()) {
                    names.add(name);
                }
            }
        }
        return names;
    }

    public static String write(WarpBoneRow row) {
        return SettingsRowCodec.write(row);
    }

    public WarpBoneRow copy() {
        return parse(write(this));
    }
}
