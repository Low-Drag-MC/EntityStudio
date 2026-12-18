package com.lowdragmc.entitystudio.client.bars;

import com.lowdragmc.entitystudio.client.prefab.UIProviders;
import com.lowdragmc.entitystudio.runtime.combat.BarTemplates;
import com.lowdragmc.entitystudio.runtime.combat.StatBarElement;
import com.lowdragmc.entitystudio.runtime.combat.StatBars;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import dev.vfyjxf.taffy.style.FlexDirection;
import dev.vfyjxf.taffy.style.TaffyPosition;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * The bar interfaces EntityStudio ships ({@link BarTemplates}), laid out of {@link StatBarElement}s as an interface of
 * one's own would be. The HUD's from the bottom of the screen up, by vanilla's measures: two columns over the hotbar
 * where its hearts and food are. The one over a head is a column of rows as wide as the bars over a head are drawn.
 */
@OnlyIn(Dist.CLIENT)
public final class BarUIs {

    /** Vanilla's hearts start this far left of the middle of the screen, its food ends as far right. */
    private static final int HOTBAR_HALF = 91;
    /** Ten hearts, or ten shanks of food, overlapping by a pixel. */
    private static final int COLUMN = 81;
    /**
     * From the bottom of the screen to the bottom of vanilla's first row of hearts and food. Vanilla writes the
     * experience level in the middle, between the columns.
     */
    private static final int COLUMNS_BOTTOM = 30;

    /** A row as tall as vanilla's hearts, with room for the value written on it. */
    private static final int ROW = 9;

    private static final int THIN = 5;

    private static final String HEALTH = StatBars.HEALTH.id();
    private static final String FOOD = StatBars.FOOD.id();
    private static final String STAMINA = StatBars.STAMINA.id();
    private static final String MANA = StatBars.MANA.id();
    private static final String POISE = StatBars.POISE.id();

    private static boolean registered;

    private BarUIs() {}

    public static synchronized void register() {
        if (registered) {
            return;
        }
        registered = true;
        UIProviders.register(BarTemplates.HUD_COLUMNS, component -> columns());
        UIProviders.register(BarTemplates.WORLD_PLAIN, component -> plain());
    }

    private static UI columns() {
        UIElement root = new UIElement();
        root.addChildren(
                column(false, bar(HEALTH, ROW).setNumbers(true), bar(STAMINA, THIN), bar(POISE, THIN)),
                column(true, bar(FOOD, ROW).setNumbers(true), bar(MANA, THIN)));
        return UI.of(root);
    }

    /**
     * Vanilla's left or right column over the hotbar, the first bar the lowest and the rest a pixel apart, as vanilla's
     * rows are: each a row of it, so vanilla's armour or air stands over the last, and on the right filling from the
     * outer end as the food does.
     */
    private static UIElement column(boolean right, StatBarElement... bars) {
        UIElement column = new UIElement();
        column.layout(layout -> {
            layout.positionType(TaffyPosition.ABSOLUTE);
            layout.leftPercent(50);
            layout.marginLeft(right ? HOTBAR_HALF - COLUMN : -HOTBAR_HALF);
            layout.bottom(COLUMNS_BOTTOM);
            layout.width(COLUMN);
            layout.flexDirection(FlexDirection.COLUMN_REVERSE);
            layout.gapAll(1);
        });
        for (StatBarElement bar : bars) {
            bar.setVanillaColumn(right ? StatBarElement.VanillaColumn.RIGHT : StatBarElement.VanillaColumn.LEFT);
            bar.setMirrored(right);
            column.addChild(bar);
        }
        return column;
    }

    // over a head

    /** The first on top, each as wide as the bars over the head are; the rest share the frame line of the one above. */
    private static UI plain() {
        UIElement root = new UIElement();
        root.layout(layout -> {
            layout.widthPercent(100);
            layout.flexDirection(FlexDirection.COLUMN);
        });
        root.addChildren(
                bar(HEALTH, 6),
                underFramed(bar(STAMINA, 4).setHideWhenFull(true)),
                underFramed(bar(MANA, 4).setHideWhenFull(true)),
                underFramed(bar(POISE, 4).setHideWhenFull(true)));
        return UI.of(root);
    }

    private static StatBarElement underFramed(StatBarElement bar) {
        bar.layout(layout -> layout.marginTop(-1));
        return bar;
    }

    /** A bar of the default look. */
    private static StatBarElement bar(String value, int height) {
        StatBarElement bar = new StatBarElement().setBar(value);
        bar.layout(layout -> {
            layout.widthPercent(100);
            layout.height(height);
            layout.flexShrink(0);
        });
        return bar;
    }
}
