package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * One bone, as a row of a list — Unreal's {@code TArray<FBoneReference>} where the array holds
 * nothing but bones ({@code FAnimNode_OrientationWarping::SpineBones} and its {@code IKFootBones}).
 *
 * <p>A row type for a single field looks like ceremony and is not: every other list on these nodes
 * is a row list, which is what gives an author the add/remove/reorder controls and a bone field they
 * can drag a bone onto from the Skeleton panel. A plain {@code ;}-separated String in a text box
 * would be the only list on any of these nodes that had to be typed by hand, and the only one that
 * could not tell the author a name is not on the rig.
 */
public final class WarpBoneRow {

    /** The bone this row names. */
    @Configurable(name = "es.warp_bone.bone", tips = "es.warp_bone.bone.tips")
    public BoneName bone = BoneName.EMPTY;

    public static WarpBoneRow parse(String text) {
        return SettingsRowCodec.parse(text, new WarpBoneRow());
    }

    public static String write(WarpBoneRow row) {
        return SettingsRowCodec.write(row);
    }

    public WarpBoneRow copy() {
        return parse(write(this));
    }
}
