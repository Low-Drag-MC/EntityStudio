package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.network.chat.Component;

/**
 * The icons before the sequence editor's row names, one per kind of object, track and channel, each in its kind's
 * colour, so a row's kind is known at a glance.
 *
 * <p>Drawn white by {@code tools/make_sequence_icons.py} as {@code textures/gui/icon/seq_<name>.png}; tinted here.
 */
final class SequenceIcons {

    private SequenceIcons() {}

    /** In GUI units: the size the art is drawn for. */
    static final float SIZE = 10;

    /** Object kind colours. A row under an object is tinted by its own kind, not the object's. */
    private static final int ROLE = 0xFF4FC3F7;

    private static final int SPAWN = 0xFFFFB74D;
    private static final int CAMERA = 0xFFE8C840;
    private static final int LIGHT = 0xFFF2F2F2;

    /** The sequence's own header: what belongs to no object. */
    static final int SEQUENCE = 0xFFBDBDBD;

    private static final Map<String, IGuiTexture> MARKS = new ConcurrentHashMap<>();

    /** {@code 0xAARRGGBB}; also the colour the object is drawn with in the level. */
    static int colourOf(SequenceBinding.Kind kind) {
        return switch (kind) {
            case ROLE -> ROLE;
            case SPAWN -> SPAWN;
            case CAMERA -> CAMERA;
            case LIGHT -> LIGHT;
        };
    }

    static IGuiTexture of(SequenceBinding.Kind kind) {
        return switch (kind) {
            case ROLE -> mark("role", ROLE);
            case SPAWN -> mark("spawn", SPAWN);
            case CAMERA -> mark("camera", CAMERA);
            case LIGHT -> mark("light", LIGHT);
        };
    }

    /** The unknown-row icon for a kind with none drawn. */
    static IGuiTexture of(SequenceRowType type) {
        return mark(DRAWN.contains(type.icon()) ? type.icon() : "unknown", type.tint());
    }

    /** In the colour of the row whose curves they are. */
    static IGuiTexture curves(int colour) {
        return mark("curve", colour);
    }

    /** On the button that has the view flown as a camera. */
    static IGuiTexture pilot(int colour) {
        return mark("pilot", colour);
    }

    /** On the button that leaves an object out of every playing. */
    static IGuiTexture disabled(int colour) {
        return mark("disabled", colour);
    }

    static IGuiTexture sequence() {
        return MARKS.computeIfAbsent(
                "sequence", key -> Icons.icon(EntityStudio.MODID, "sequence").copy());
    }

    /** Must match what {@code tools/make_sequence_icons.py} writes. */
    private static final java.util.Set<String> DRAWN = java.util.Set.of(
            "lifetime",
            "transform",
            "position",
            "facing",
            "roll",
            "animation",
            "property",
            "color",
            "look_at",
            "attach",
            "focus",
            "fx",
            "sound",
            "event",
            "camera_cut",
            "shake",
            "fade",
            "post_effect",
            "weight",
            "parameter",
            "material",
            "custom_data",
            "control_rig",
            "rig_control",
            "unknown");

    private static IGuiTexture mark(String name, int colour) {
        return MARKS.computeIfAbsent(
                name + ":" + colour,
                key -> Icons.icon(EntityStudio.MODID, "seq_" + name).copy().setColor(colour));
    }

    /** Puts {@code icon} first in a row header, with {@code tips} (the kind's name and what it does) as its tooltip. */
    static void lead(UIElement header, IGuiTexture icon, Component... tips) {
        UIElement mark = new UIElement();
        mark.addClass("es-sequence-mark");
        mark.layout(l -> {
            l.width(SIZE);
            l.height(SIZE);
            l.flexShrink(0);
        });
        mark.style(style -> {
            style.backgroundTexture(icon);
            if (tips.length > 0) {
                style.tooltips(tips);
            }
        });
        header.addChildAt(mark, 0);
    }
}
