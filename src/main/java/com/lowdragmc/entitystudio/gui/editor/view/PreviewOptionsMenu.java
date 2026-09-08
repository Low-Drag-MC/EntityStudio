package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.lowdraglib2.gui.texture.DynamicTexture;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Menu;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Tuple;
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
 * <p>A click ticks one entry and <b>leaves the menu open</b>, so several can be set in one go; it
 * closes when it loses the focus, which is to say when you click anywhere else. That is what
 * {@code Menu.setCloseOnClick(false)} is for, in LDLib2's own words.
 *
 * <p>Each entry carries its option's {@code .tips} — a menu row is where those sentences live now
 * that the switches they used to hang off are gone, and FX Scrub's is the only place that explains
 * what it costs and why an Editor Seed exists.
 */
public final class PreviewOptionsMenu {

    private PreviewOptionsMenu() {
    }

    /**
     * One entry: a label key, whether it is ticked now, and what to do when it is picked.
     *
     * <p>{@code on} is asked <b>every frame the menu is drawn</b>, not once when it opens: the menu
     * stays open across a click, so an entry that showed its state as of opening would tick nothing
     * when picked. It also means an option changed from anywhere else shows the truth.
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
            // ⚠️ The tick is the entry's icon and the icon is DYNAMIC — the toolkit's menu has no
            // checkbox of its own, and an icon in that slot is where Unreal draws one. Dynamic
            // because the menu no longer closes when an entry is picked: a texture chosen while
            // building would keep showing the state the menu opened with.
            menu.leaf(DynamicTexture.of(() -> option.on().getAsBoolean()
                            ? Icons.CHECKBOX_MARKED : Icons.CHECKBOX_BLANK),
                    Component.translatable(option.nameKey()),
                    () -> option.set().accept(!option.on().getAsBoolean()));
        }
        var root = ui.ui.rootElement;
        // under the button rather than at the cursor: it belongs to the button, and a menu that
        // opens over the header hides the very switch it is about
        var at = root.worldToLocalLayoutOffset(
                new Vector2f(button.getPositionX(), button.getPositionY() + button.getSizeHeight()));
        Menu<Tuple<IGuiTexture, Component>, Runnable> opened =
                new Menu<>(menu.build(), TreeBuilder.Menu::uiProvider);
        opened.setHoverTextureProvider(TreeBuilder.Menu::hoverTextureProvider)
                .setOnNodeClicked(TreeBuilder.Menu::handle)
                // ⚠️ Several ticks in one go, which is what a menu of switches is for — LDLib2's own
                // note on this flag says exactly that. It still closes when it loses focus, so
                // clicking anywhere else puts it away.
                .setCloseOnClick(false)
                .layout(layout -> {
                    layout.left(at.x);
                    layout.top(at.y);
                });
        root.addChild(opened);
        explain(opened, options);
    }

    /**
     * Hangs each option's {@code .tips} on its row.
     *
     * <p>⚠️ Afterwards, off the built rows, because the toolkit's menu takes a name and an icon per
     * entry and has nowhere to put a tooltip. Without this the three sentences an author needs — most
     * of all FX Scrub's, which is the only place that says it re-simulates on every move and that an
     * Editor Seed is what makes two frames comparable — are in the language file with nothing showing
     * them: the switches that used to carry them are gone.
     */
    private static void explain(Menu<Tuple<IGuiTexture, Component>, Runnable> menu, List<Option> options) {
        int index = 0;
        for (UIElement row : menu.getNodeUIs().values()) {
            if (index >= options.size()) {
                break;
            }
            String tips = options.get(index++).nameKey() + ".tips";
            row.style(style -> style.tooltips(Component.translatable(tips)));
        }
    }
}
