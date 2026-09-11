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

    /**
     * Several options behind one row, as a submenu.
     *
     * <p>⚠️ The group's row is where the <b>tooltip</b> goes, and that is not a layout preference.
     * The toolkit builds a submenu lazily, as its own {@code Menu}, when the row is hovered — so the
     * rows inside one are not in {@link Menu#getNodeUIs()} of the menu this opens and there is
     * nothing to hang a tooltip on. The sentence that explains a kind belongs to the kind anyway.
     */
    public record Group(String nameKey, List<Option> options) {
    }

    /** The button that opens them. Give it an id so a UI test can press the real thing. */
    public static UIElement button(String id, String nameKey, List<Option> options) {
        return button(id, nameKey, List.of(new Group(nameKey, options)), true);
    }

    /** As above, but each row opens a submenu of its own options. */
    public static UIElement groupedButton(String id, String nameKey, List<Group> groups) {
        return button(id, nameKey, groups, false);
    }

    private static UIElement button(String id, String nameKey, List<Group> groups, boolean flat) {
        Button button = new Button();
        button.setText(nameKey, true).setId(id).layout(l -> l.height(14));
        button.style(style -> style.tooltips(Component.translatable(nameKey + ".tips")));
        button.setOnClick(event -> open(button, groups, flat));
        return button;
    }

    private static void open(UIElement button, List<Group> groups, boolean flat) {
        var ui = button.getModularUI();
        if (ui == null) {
            return;
        }
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        List<String> rowKeys = new java.util.ArrayList<>();
        for (Group group : groups) {
            if (flat) {
                for (Option option : group.options()) {
                    tick(menu, option);
                    rowKeys.add(option.nameKey());
                }
            } else {
                menu.branch(Component.translatable(group.nameKey()), sub -> {
                    for (Option option : group.options()) {
                        tick(sub, option);
                    }
                });
                rowKeys.add(group.nameKey());
            }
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
        explain(opened, rowKeys);
    }

    /**
     * ⚠️ The tick is the entry's icon and the icon is DYNAMIC — the toolkit's menu has no checkbox
     * of its own, and an icon in that slot is where Unreal draws one. Dynamic because the menu no
     * longer closes when an entry is picked: a texture chosen while building would keep showing the
     * state the menu opened with.
     */
    private static void tick(TreeBuilder.Menu menu, Option option) {
        menu.leaf(DynamicTexture.of(() -> option.on().getAsBoolean()
                        ? Icons.CHECKBOX_MARKED : Icons.CHECKBOX_BLANK),
                Component.translatable(option.nameKey()),
                () -> option.set().accept(!option.on().getAsBoolean()));
    }

    /**
     * Hangs each row's {@code .tips} on it.
     *
     * <p>⚠️ Afterwards, off the built rows, because the toolkit's menu takes a name and an icon per
     * entry and has nowhere to put a tooltip. Without this the three sentences an author needs — most
     * of all FX Scrub's, which is the only place that says it re-simulates on every move and that an
     * Editor Seed is what makes two frames comparable — are in the language file with nothing showing
     * them: the switches that used to carry them are gone.
     */
    private static void explain(Menu<Tuple<IGuiTexture, Component>, Runnable> menu, List<String> rowKeys) {
        int index = 0;
        for (UIElement row : menu.getNodeUIs().values()) {
            if (index >= rowKeys.size()) {
                break;
            }
            String tips = rowKeys.get(index++) + ".tips";
            row.style(style -> style.tooltips(Component.translatable(tips)));
        }
    }
}
