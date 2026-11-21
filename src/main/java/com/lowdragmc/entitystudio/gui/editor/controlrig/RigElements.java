package com.lowdragmc.entitystudio.gui.editor.controlrig;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformElement;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.network.chat.Component;

/**
 * How a rig's elements are shown wherever the editor shows one: the picture and the word for each kind, and the order
 * a rig's elements are listed in. One place, so a bone looks the same in the hierarchy, in a list to pick from and on
 * a pin.
 */
public final class RigElements {

    private RigElements() {}

    public static IGuiTexture icon(RigElementType type) {
        return switch (type) {
            case BONE -> ESIcons.RIG_BONE;
            case NULL -> ESIcons.RIG_NULL;
            case CONTROL -> ESIcons.RIG_CONTROL;
            case CURVE -> ESIcons.RIG_CURVE;
            case SOCKET -> ESIcons.RIG_SOCKET;
            case REFERENCE -> ESIcons.RIG_REFERENCE;
            case CONNECTOR -> ESIcons.RIG_CONNECTOR;
        };
    }

    /** The lang key of a kind's name. */
    public static String typeKey(RigElementType type) {
        return "es.control_rig.element." + type.name().toLowerCase(Locale.ROOT);
    }

    public static Component typeName(RigElementType type) {
        return Component.translatable(typeKey(type));
    }

    /**
     * The elements with nothing above them, in the hierarchy's order: where a tree of the rig starts. An element
     * with several parents is listed under its first.
     */
    public static List<RigElement> roots(RigHierarchy hierarchy) {
        List<RigElement> roots = new ArrayList<>();
        for (int i = 0; i < hierarchy.size(); i++) {
            RigElement element = hierarchy.get(i);
            if (!(element instanceof RigTransformElement transform) || transform.firstParent() == null) {
                roots.add(element);
            }
        }
        return roots;
    }

    /** The elements listed under one: those it is the first parent of, in the hierarchy's order. */
    public static List<RigElement> children(RigElement element) {
        if (!(element instanceof RigTransformElement transform) || transform.childCount() == 0) {
            return List.of();
        }
        List<RigElement> children = new ArrayList<>(transform.childCount());
        for (int i = 0; i < transform.childCount(); i++) {
            RigTransformElement child = transform.child(i);
            if (child.firstParent() == transform && !children.contains(child)) {
                children.add(child);
            }
        }
        children.sort((a, b) -> Integer.compare(a.index(), b.index()));
        return children;
    }

    /** A key as it is said in a row: the element's name, or what stands for none. */
    public static Component describe(RigElementKey key) {
        return key == null || !key.isValid()
                ? Component.translatable("es.ref_picker.none")
                : Component.literal(key.name());
    }
}
