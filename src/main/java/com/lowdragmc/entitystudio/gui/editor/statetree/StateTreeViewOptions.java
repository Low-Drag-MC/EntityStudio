package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.gui.texture.DynamicTexture;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.Style;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Menu;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import dev.vfyjxf.taffy.style.FlexDirection;
import dev.vfyjxf.taffy.style.TaffyPosition;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Tuple;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * <b>The States view's view options</b> — Unreal's combo in the States header ({@code SStateTreeView.cpp:125-143, 605-695}): a
 * small panel over the settings ({@link StateTreeEditorSettings}) — State View: Display Node, State Height, Node Height;
 * Details View: Display Count. A flag row's button names the flags that are on and opens a menu of them that stays open, one
 * flag per click (Unreal's {@code SEnumComboBox}). The panel goes when the focus leaves it and its menu.
 */
final class StateTreeViewOptions extends UIElement {

    private static final float WIDTH = 280;

    /** The open flag menu, while there is one. */
    @Nullable
    private UIElement flagMenu;

    /**
     * Unreal's eye button: no tooltip, as Unreal's has none — a face of its own and the height of "+ Add State" beside it,
     * its icon recoloured by the theme (white on ore's light face vanished).
     */
    static Button button() {
        Button[] button = new Button[1];
        button[0] = StateTreeWidgets.iconButton(Icons.EYE, null, 14, e -> new StateTreeViewOptions().open(button[0]));
        button[0].setId("es_st_view_options");
        return button[0];
    }

    private StateTreeViewOptions() {
        setId("es_st_view_options_panel");
        setFocusable(true);
        layout(l -> {
            l.width(WIDTH);
            l.flexDirection(FlexDirection.COLUMN);
            l.paddingAll(2);
        });
        // the theme's popup panel, as LDLib2's own colour picker — not a dark fill of its own
        addClass("panel_bg");

        ConfiguratorGroup stateView = new ConfiguratorGroup("es.state_tree.editor.view.state_view", false);
        stateView.addConfigurators(flagsRow(
                "es.state_tree.editor.view.display_node",
                "es.state_tree.editor.view.display_node.tips",
                "es_st_view_display_node",
                StateTreeEditorSettings.NODE_BITS,
                StateTreeEditorSettings::displayNode,
                StateTreeEditorSettings::toggleDisplayNode));
        stateView.addConfigurators(heightRow(
                "es.state_tree.editor.view.state_height",
                "es.state_tree.editor.view.state_height.tips",
                "es_st_view_state_height",
                StateTreeEditorSettings.DEFAULT_STATE_HEIGHT,
                true));
        stateView.addConfigurators(heightRow(
                "es.state_tree.editor.view.node_height",
                "es.state_tree.editor.view.node_height.tips",
                "es_st_view_node_height",
                StateTreeEditorSettings.DEFAULT_NODE_HEIGHT,
                false));
        ConfiguratorGroup detailsView = new ConfiguratorGroup("es.state_tree.editor.view.details_view", false);
        detailsView.addConfigurators(flagsRow(
                "es.state_tree.editor.view.display_count",
                "es.state_tree.editor.view.display_count.tips",
                "es_st_view_display_count",
                StateTreeEditorSettings.COUNT_BITS,
                StateTreeEditorSettings::displayCount,
                StateTreeEditorSettings::toggleDisplayCount));
        addChildren(stateView, detailsView);

        // a press inside gives the focus to the panel, or to the field pressed (LDLib2 focuses the nearest focusable):
        // the
        // panel goes once the focus is outside it and outside its open flag menu
        addEventListener(UIEvents.TICK, e -> {
            boolean menuOpen = flagMenu != null && flagMenu.getParent() != null;
            if (!menuOpen && !isFocused() && !isChildFocused()) {
                removeSelf();
            }
        });
    }

    private void open(UIElement under) {
        var mui = under.getModularUI();
        if (mui == null) {
            return;
        }
        var root = mui.ui.rootElement;
        // under the button, its right edge on the button's: the button sits at the header's right end
        var at = root.worldToLocalLayoutOffset(new Vector2f(
                under.getPositionX() + under.getSizeWidth() - WIDTH, under.getPositionY() + under.getSizeHeight()));
        Style.importantPipeline(getLayout(), l -> l.positionType(TaffyPosition.ABSOLUTE)
                .left(Math.max(0, at.x))
                .top(at.y));
        root.addChild(this);
        focus();
    }

    /** A flags row: its name, and the button that says which are on and opens their menu. */
    private Configurator flagsRow(
            String nameKey, String tipsKey, String id, int[] bits, IntSupplier value, IntConsumer toggle) {
        Configurator row = new Configurator(nameKey);
        row.setTips(tipsKey);
        // the row's width, its words from the left and rolling on hover when they do not fit
        Button button = StateTreeWidgets.fit(new Button());
        button.setId(id);
        button.textStyle(style -> style.textAlignHorizontal(Horizontal.LEFT));
        button.layout(l -> {
            l.height(14);
            l.paddingHorizontal(3);
        });
        int[] shown = {-1};
        Runnable show = () -> {
            int now = value.getAsInt();
            if (now != shown[0]) {
                shown[0] = now;
                button.setText(StateTreeEditorSettings.flagsText(bits, now));
                button.style(style -> style.tooltips(StateTreeEditorSettings.flagsTooltip(bits, now)));
            }
        };
        show.run();
        button.addEventListener(UIEvents.TICK, e -> show.run());
        button.setOnClick(e -> openFlagMenu(button, bits, value, toggle));
        row.addInlineChild(button);
        return row;
    }

    /** Unreal's bit-flag menu: one check entry per flag, a click switching it, the menu left open. */
    private void openFlagMenu(UIElement under, int[] bits, IntSupplier value, IntConsumer toggle) {
        var mui = under.getModularUI();
        if (mui == null) {
            return;
        }
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        for (int bit : bits) {
            menu.leaf(
                    DynamicTexture.of(
                            () -> (value.getAsInt() & bit) != 0 ? Icons.CHECKBOX_MARKED : Icons.CHECKBOX_BLANK),
                    StateTreeEditorSettings.flagName(bit),
                    () -> toggle.accept(bit));
        }
        var root = mui.ui.rootElement;
        var at = root.worldToLocalLayoutOffset(
                new Vector2f(under.getPositionX(), under.getPositionY() + under.getSizeHeight()));
        Menu<Tuple<IGuiTexture, Component>, Runnable> opened = new Menu<>(menu.build(), TreeBuilder.Menu::uiProvider);
        opened.setHoverTextureProvider(TreeBuilder.Menu::hoverTextureProvider)
                .setOnNodeClicked(TreeBuilder.Menu::handle)
                .setCloseOnClick(false)
                .layout(l -> {
                    l.left(at.x);
                    l.top(at.y);
                });
        root.addChild(opened);
        int index = 0;
        for (UIElement entry : opened.getNodeUIs().values()) {
            if (index < bits.length) {
                Component name = StateTreeEditorSettings.flagName(bits[index++]);
                entry.style(style -> style.tooltips(Component.translatable("es.state_tree.editor.view.toggle", name)));
            }
        }
        flagMenu = opened;
    }

    /** A height, at least Unreal's 8 and with no top (Unreal's {@code ClampMin} alone). */
    private static Configurator heightRow(String nameKey, String tipsKey, String id, float fallback, boolean state) {
        NumberConfigurator row = new NumberConfigurator(
                nameKey,
                () -> state ? StateTreeEditorSettings.stateHeight() : StateTreeEditorSettings.nodeHeight(),
                number -> {
                    if (state) {
                        StateTreeEditorSettings.setStateHeight(number.floatValue());
                    } else {
                        StateTreeEditorSettings.setNodeHeight(number.floatValue());
                    }
                },
                fallback,
                true);
        row.setRange(StateTreeEditorSettings.MIN_HEIGHT, Float.MAX_VALUE);
        row.setTips(tipsKey);
        row.setId(id);
        return row;
    }
}
