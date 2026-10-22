package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyFunctionBase;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.TextTexture;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * <b>The icons a node's {@link StateTreeNodeBase#getIconName} names</b> — Unreal draws a style's brush
 * ({@code StateTreeEditorStyle|Node.Task} …); here each name is a glyph, drawn in the node's
 * {@link StateTreeNodeBase#getIconColor}. A mod gives its own names a glyph with {@link #register}.
 */
public final class StateTreeNodeIcons {

    private static final Map<String, String> GLYPHS = new ConcurrentHashMap<>(Map.of(
            StateTreeNodeBase.ICON_TASK, "▶",
            StateTreeNodeBase.ICON_TIME, "⌛",
            StateTreeNodeBase.ICON_TEXT, "T",
            StateTreeNodeBase.ICON_MOVEMENT, "➜",
            StateTreeNodeBase.ICON_TAG, "#",
            StateTreePropertyFunctionBase.ICON_FUNCTION, "ƒ"));

    private StateTreeNodeIcons() {
    }

    /** Draws icon {@code name} as {@code glyph}. */
    public static void register(String name, String glyph) {
        GLYPHS.put(name, glyph);
    }

    /** The glyph of a node's icon, or empty for none. */
    public static String glyph(StateTreeNodeBase node) {
        String name = node.getIconName();
        return name == null || name.isEmpty() ? "" : GLYPHS.getOrDefault(name, "");
    }

    /** A node's icon as a texture, or nothing. */
    public static IGuiTexture texture(StateTreeNodeBase node) {
        String glyph = glyph(node);
        return glyph.isEmpty() ? IGuiTexture.EMPTY : new TextTexture(glyph, node.getIconColor());
    }
}
