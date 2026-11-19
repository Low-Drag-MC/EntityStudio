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
 * The marks the sequence editor's rows carry before their names, so that a kind of row is known at a glance and not
 * by reading down a column of words: one for each kind of object a sequence has, one for each kind of track and
 * channel, each in its kind's colour.
 *
 * <p>Drawn by {@code tools/make_sequence_icons.py}, white, as {@code textures/gui/icon/seq_<name>.png}; tinted here.
 */
final class SequenceIcons {

    private SequenceIcons() {}

    /** The side of a mark in a row's header, in GUI units: the size it is drawn for. */
    static final float SIZE = 10;

    /** The colours the kinds of object are told apart by; a row under one is drawn in its own kind's. */
    private static final int ROLE = 0xFF4FC3F7;

    private static final int SPAWN = 0xFFFFB74D;
    private static final int CAMERA = 0xFFE8C840;
    private static final int LIGHT = 0xFFF2F2F2;

    /** The sequence's own header: what belongs to no object. */
    static final int SEQUENCE = 0xFFBDBDBD;

    private static final Map<String, IGuiTexture> MARKS = new ConcurrentHashMap<>();

    /** The colour of a kind of object, {@code 0xAARRGGBB}: its mark's, and what is drawn of it in the level. */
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

    /** The mark of a kind of row, in the kind's colour; the mark of a row nothing knows for a kind with none drawn. */
    static IGuiTexture of(SequenceRowType type) {
        return mark(DRAWN.contains(type.id()) ? type.id() : "unknown", type.tint());
    }

    /** The mark of a row of curves, in the colour of the row whose curves they are. */
    static IGuiTexture curves(int colour) {
        return mark("curve", colour);
    }

    /** The mark of the sequence's own header. */
    static IGuiTexture sequence() {
        return MARKS.computeIfAbsent(
                "sequence", key -> Icons.icon(EntityStudio.MODID, "sequence").copy());
    }

    /** The kinds a mark is drawn for: what {@code tools/make_sequence_icons.py} writes. */
    private static final java.util.Set<String> DRAWN = java.util.Set.of(
            "transform",
            "position",
            "facing",
            "roll",
            "animation",
            "property",
            "color",
            "look_at",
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
            "unknown");

    private static IGuiTexture mark(String name, int colour) {
        return MARKS.computeIfAbsent(
                name + ":" + colour,
                key -> Icons.icon(EntityStudio.MODID, "seq_" + name).copy().setColor(colour));
    }

    /**
     * Puts {@code icon} before everything else in a row's header, saying {@code tips} when it is pointed at: what the
     * kind of row is called, and what it does.
     */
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
