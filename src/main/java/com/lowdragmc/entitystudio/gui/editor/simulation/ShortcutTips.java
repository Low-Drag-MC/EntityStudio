package com.lowdragmc.entitystudio.gui.editor.simulation;

import com.lowdragmc.lowdraglib2.editor.keymap.KeyChord;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/** A tooltip ending in the key its action is bound to now, as a menu entry's does: the keymap can be changed. */
final class ShortcutTips {

    private ShortcutTips() {
    }

    static void keep(UIElement element, Editor editor, String tips, ResourceLocation action) {
        KeyChord[] shown = {null};
        Runnable refresh = () -> {
            KeyChord chord = editor.getKeymap().bindingsOf(action).primary();
            if (!chord.equals(shown[0])) {
                shown[0] = chord;
                element.style(style -> style.tooltips(
                        Component.translatable(tips).append(editor.getKeymap().shortcutHint(action))));
            }
        };
        refresh.run();
        element.addEventListener(UIEvents.TICK, e -> refresh.run());
    }
}
