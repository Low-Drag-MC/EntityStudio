package com.lowdragmc.entitystudio.gui.editor.simulation;

import com.lowdragmc.lowdraglib2.editor.keymap.KeyChord;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.HoverTooltips;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/** A tooltip ending in the key its action is bound to now, as a menu entry's does: the keymap can be changed. */
public final class ShortcutTips {

    private ShortcutTips() {}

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

    /**
     * For an element made before it is in an editor (a timeline row, a tab's toolbar), and one that may be greyed out
     * (which is not ticked): the key is looked up as it is hovered, the plain tooltip the fallback until there is an
     * editor to ask.
     */
    public static void onHover(
            UIElement element, Supplier<@Nullable Editor> editor, String tips, ResourceLocation action) {
        element.style(style -> style.tooltips(Component.translatable(tips)));
        element.addEventListener(UIEvents.HOVER_TOOLTIPS, e -> {
            Editor now = editor.get();
            if (now != null) {
                e.hoverTooltips = new HoverTooltips(
                        List.of(Component.translatable(tips)
                                .append(now.getKeymap().shortcutHint(action))),
                        null,
                        null,
                        null);
            }
        });
    }
}
