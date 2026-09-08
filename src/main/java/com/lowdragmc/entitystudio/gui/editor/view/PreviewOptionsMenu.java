package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Menu;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import net.minecraft.network.chat.Component;
import org.joml.Vector2f;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * <b>The viewport's view options, behind one button</b> — Unreal's Snapping dropdown: a menu of
 * ticked and unticked entries rather than a strip of switches.
 *
 * <p>⚠️ It is a menu because a strip does not scale. Three switches with labels already overlapped
 * into an unreadable smear on the scene editor's 16-pixel header, and the header is shared with the
 * projection selector, the root-motion selectors and the clip editor's Key / Reset buttons. One
 * button costs one slot however many options there are.
 *
 * <p>A click toggles one entry and closes the menu, which is what LDLib2's menu does; the button is
 * pressed again for the next one. That is the cost of using the toolkit's menu rather than writing a
 * popup that stays open, and it is the right trade for something an author touches rarely.
 */
public final class PreviewOptionsMenu {

    private PreviewOptionsMenu() {
    }

    /**
     * One entry: a label key, whether it is ticked now, and what to do when it is picked.
     *
     * <p>{@code on} is read when the menu is <b>opened</b>, so an option changed from anywhere else
     * shows the truth rather than this menu's last click.
     */
    public record Option(String nameKey, BooleanSupplier on, Consumer<Boolean> set) {
    }

    /** The button that opens them. Give it an id so a UI test can press the real thing. */
    public static UIElement button(String id, String nameKey, List<Option> options) {
        Button button = new Button();
        button.setText(nameKey, true).setId(id).layout(l -> l.height(14));
        button.style(style -> style.tooltips(Component.translatable(nameKey + ".tips")));
        button.setOnClick(event -> open(button, options));
        return button;
    }

    private static void open(UIElement button, List<Option> options) {
        var ui = button.getModularUI();
        if (ui == null) {
            return;
        }
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        for (Option option : options) {
            boolean on = option.on().getAsBoolean();
            // the tick is the entry's icon — the toolkit's menu has no checkbox of its own, and an
            // icon in that slot is exactly where Unreal draws one
            menu.leaf(on ? Icons.CHECKBOX_MARKED : Icons.CHECKBOX_BLANK,
                    Component.translatable(option.nameKey()), () -> option.set().accept(!on));
        }
        var root = ui.ui.rootElement;
        // under the button rather than at the cursor: it belongs to the button, and a menu that
        // opens over the header hides the very switch it is about
        var at = root.worldToLocalLayoutOffset(
                new Vector2f(button.getPositionX(), button.getPositionY() + button.getSizeHeight()));
        root.addChild(new Menu<>(menu.build(), TreeBuilder.Menu::uiProvider)
                .setHoverTextureProvider(TreeBuilder.Menu::hoverTextureProvider)
                .setOnNodeClicked(TreeBuilder.Menu::handle)
                .layout(layout -> {
                    layout.left(at.x);
                    layout.top(at.y);
                }));
    }
}
