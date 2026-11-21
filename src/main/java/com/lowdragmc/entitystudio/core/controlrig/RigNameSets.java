package com.lowdragmc.entitystudio.core.controlrig;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.rigvm.RigUnit;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * The sets of names a rig node's text pin can be one of ({@link RigUnit.Pin#choices}): which of the rig's controls,
 * which of its curves, which shape of the shape library. A node says which set its pin's text is from, and whoever
 * shows the node offers the names of that set rather than a box to type one in.
 *
 * <p>The names are constants so that an annotation can use them; {@link #of} is what a set holds for one rig.
 *
 * @implNote Unreal marks such a pin with a widget's name ({@code meta = (CustomWidget = "ControlName")},
 *     {@code RigUnit_GetControlTransform.h:29}; likewise {@code "CurveName"}, {@code "ShapeName"}), and the editor
 *     draws the list for it.
 */
public final class RigNameSets {

    private RigNameSets() {}

    /** The names of the rig's controls. */
    public static final String CONTROL = "control";

    /** The names of the rig's curves. */
    public static final String CURVE = "curve";

    /** The names of the shapes a control can be drawn as ({@link RigShapeLibrary}). */
    public static final String SHAPE = "shape";

    /**
     * The names in a set, in the order a list should offer them.
     *
     * @param hierarchy the rig's elements; null where there is no rig, and a set that is of a rig's elements is
     *                  then not known
     * @return the names, or null for a set that is not known here, whose pin is typed as text
     */
    @Nullable
    public static List<String> of(String set, @Nullable RigHierarchy hierarchy) {
        return switch (set) {
            case CONTROL -> hierarchy == null ? null : named(hierarchy, RigElementType.CONTROL);
            case CURVE -> hierarchy == null ? null : named(hierarchy, RigElementType.CURVE);
            case SHAPE -> List.copyOf(RigShapeLibrary.names());
            default -> null;
        };
    }

    private static List<String> named(RigHierarchy hierarchy, RigElementType type) {
        List<String> names = new ArrayList<>();
        for (int i = 0, n = hierarchy.size(); i < n; i++) {
            RigElement element = hierarchy.get(i);
            if (element.key().type() == type) {
                names.add(element.key().name());
            }
        }
        return names;
    }
}
