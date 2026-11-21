package com.lowdragmc.entitystudio.gui.editor.controlrig.graph;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigCurveElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformElement;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigNodeKinds;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * What something of the rig dragged onto one of its graphs makes there: a variable, the node that reads it or the
 * node that sets it; a function, the node that calls it; an element, a node that reads or writes that element, with
 * the element already named on its pin.
 *
 * <p>For an element the nodes offered are the ones that are about that one element and nothing else, by what the
 * element is: any element with a place has its transform to get and to set; a control has its own value as well,
 * read by the node for the kind of value it holds; a curve has its number.
 */
public final class RigDropNodes {

    private RigDropNodes() {}

    /** A variable of the rig being dragged, by name. */
    public record DraggedVariable(String name) {}

    /** A function of the rig being dragged, by name. */
    public record DraggedFunction(String name) {}

    /**
     * A node a drop can make.
     *
     * @param label what the menu calls it
     * @param kind  the node's kind, and what it names
     * @param pin   the pin to write {@code value} on once the node is made, or null for none
     */
    public record Offer(Component label, String kind, String ref, @Nullable String pin, @Nullable Object value) {}

    public static List<Offer> forVariable(String name) {
        return List.of(
                new Offer(
                        Component.translatable("es.rig.node.get_variable.named", name),
                        RigNodeKinds.GET_VARIABLE,
                        name,
                        null,
                        null),
                new Offer(
                        Component.translatable("es.rig.node.set_variable.named", name),
                        RigNodeKinds.SET_VARIABLE,
                        name,
                        null,
                        null));
    }

    public static Offer forFunction(String name) {
        return new Offer(Component.literal(name), RigNodeKinds.CALL, name, null, null);
    }

    /**
     * The nodes for an element of the rig.
     *
     * @param hierarchy the rig's elements, to know what the element is; with none, or without the element in it,
     *                  only what its key says is gone by
     */
    public static List<Offer> forElement(RigElementKey key, @Nullable RigHierarchy hierarchy) {
        List<Offer> offers = new ArrayList<>();
        RigElement element = hierarchy == null ? null : hierarchy.find(key);
        boolean channel = element instanceof RigControlElement control && control.isAnimationChannel();
        boolean placed = element == null ? key.type().hasTransform() : element instanceof RigTransformElement;
        if (placed && !channel) {
            offers.add(unit("hierarchy.get_transform", "item", key));
            offers.add(unit("hierarchy.set_transform", "item", key));
        }
        if (element instanceof RigControlElement control) {
            String value = valueOf(control.settings().controlType);
            offers.add(unit("control.get_" + value, "control", key.name()));
            if (!value.equals("transform")) {
                // a control that is a transform is set as any element's transform is
                offers.add(unit("control.set_" + value, "control", key.name()));
            }
        }
        if (element instanceof RigCurveElement) {
            offers.add(unit("hierarchy.get_curve_value", "curve", key.name()));
            offers.add(unit("hierarchy.set_curve_value", "curve", key.name()));
        }
        return offers;
    }

    /** What the nodes that read and set a control of a type are called after {@code control.get_}. */
    static String valueOf(RigControlType type) {
        return switch (type) {
            case BOOL -> "bool";
            case FLOAT, SCALE_FLOAT -> "float";
            case INTEGER -> "integer";
            case VECTOR2D -> "vector2d";
            case POSITION, SCALE -> "vector";
            // angles, which the nodes for a vector would read as a place
            case ROTATOR -> "rotator";
            case TRANSFORM, TRANSFORM_NO_SCALE, EULER_TRANSFORM -> "transform";
        };
    }

    private static Offer unit(String id, String pin, Object value) {
        return new Offer(RigGraphNode.unitName(id), RigNodeKinds.UNIT, id, pin, value);
    }
}
