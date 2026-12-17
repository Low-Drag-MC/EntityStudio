package com.lowdragmc.entitystudio.client.bars;

import com.lowdragmc.entitystudio.client.prefab.UIProviders;
import com.lowdragmc.entitystudio.runtime.combat.BarLooks;
import com.lowdragmc.entitystudio.runtime.combat.BarTemplates;
import com.lowdragmc.entitystudio.runtime.combat.StatBarElement;
import com.lowdragmc.entitystudio.runtime.combat.StatBars;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import dev.vfyjxf.taffy.style.AlignContent;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import dev.vfyjxf.taffy.style.TaffyPosition;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * The bar interfaces EntityStudio ships ({@link BarTemplates}), laid out of {@link StatBarElement}s as an interface of
 * one's own would be. A HUD's from the bottom of the screen up, by vanilla's measures: the columns over the hotbar where
 * its hearts and food are, a row across over the experience level, flasks beside the hotbar, arcs round the crosshair.
 * A world one is a column of rows as wide as the bars over a head are drawn.
 */
@OnlyIn(Dist.CLIENT)
public final class BarUIs {

    /** Vanilla's hearts start this far left of the middle of the screen, its food ends as far right. */
    private static final int HOTBAR_HALF = 91;
    /** Ten hearts, or ten shanks of food, overlapping by a pixel. */
    private static final int COLUMN = 81;
    /** From the bottom of the screen to the bottom of vanilla's first row of hearts and food. */
    private static final int COLUMNS_BOTTOM = 30;
    /**
     * Where a row across the hotbar stands: vanilla writes the experience level in the middle, outlined, up to 36 from
     * the bottom — under the columns' first row, which leave the middle free, but not under a row across.
     */
    private static final int ACROSS_BOTTOM = 37;
    /** The offhand slot ends this far out of the middle, and the attack indicator as far on the other side. */
    private static final int BESIDE_HOTBAR = 122;

    private static final int ORB = 44;
    /** The radius of a ring round the crosshair, clear of vanilla's own. */
    private static final int ARC = 12;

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
        UIProviders.register(BarTemplates.HUD_ICONS, component -> icons());
        UIProviders.register(BarTemplates.HUD_WIDE, component -> wide());
        UIProviders.register(BarTemplates.HUD_CELLS, component -> cells());
        UIProviders.register(BarTemplates.HUD_LONG, component -> longBars());
        UIProviders.register(BarTemplates.HUD_ORBS, component -> orbs());
        UIProviders.register(BarTemplates.HUD_CROSSHAIR, component -> crosshair());
        UIProviders.register(BarTemplates.HUD_LINES, component -> lines());
        UIProviders.register(BarTemplates.WORLD_PLAIN, component -> plain());
        UIProviders.register(BarTemplates.WORLD_SEGMENTED, component -> segmented());
        UIProviders.register(BarTemplates.WORLD_HEARTS, component -> hearts());
        UIProviders.register(BarTemplates.WORLD_LINE, component -> line());
        UIProviders.register(BarTemplates.WORLD_POSTURE, component -> posture());
        UIProviders.register(BarTemplates.WORLD_NUMBER, component -> number());
    }

    // HUD

    private static UI columns() {
        return screen(
                left(
                        bar(HEALTH, BarLooks.BAR, ROW).setNumbers(true),
                        bar(STAMINA, BarLooks.BAR, THIN),
                        bar(POISE, BarLooks.BAR, THIN)),
                right(bar(FOOD, BarLooks.BAR, ROW).setNumbers(true), bar(MANA, BarLooks.BAR, THIN)));
    }

    private static UI icons() {
        return screen(
                left(
                        bar(HEALTH, BarLooks.ICONS, ROW),
                        bar(STAMINA, BarLooks.ICONS, ROW),
                        bar(POISE, BarLooks.ICONS, ROW)),
                right(bar(FOOD, BarLooks.ICONS, ROW), bar(MANA, BarLooks.ICONS, ROW)));
    }

    private static UI wide() {
        return screen(across(
                sides(bar(STAMINA, BarLooks.BAR, THIN), bar(MANA, BarLooks.BAR, THIN)),
                sides(bar(FOOD, BarLooks.BAR, THIN), bar(POISE, BarLooks.BAR, THIN)),
                bar(HEALTH, BarLooks.BAR, ROW).setNumbers(true)));
    }

    private static UI cells() {
        return screen(
                left(
                        bar(HEALTH, BarLooks.CELLS, ROW),
                        bar(STAMINA, BarLooks.CELLS, THIN),
                        bar(POISE, BarLooks.CELLS, THIN)),
                right(bar(FOOD, BarLooks.CELLS, ROW), bar(MANA, BarLooks.CELLS, THIN)));
    }

    private static UI longBars() {
        return screen(across(
                sides(),
                sides(bar(FOOD, BarLooks.LONG, 4)),
                bar(HEALTH, BarLooks.LONG, 6).setNumbers(true),
                bar(STAMINA, BarLooks.LONG, 4),
                bar(MANA, BarLooks.LONG, 4),
                bar(POISE, BarLooks.LONG, 4)));
    }

    private static UI orbs() {
        return screen(
                orb(HEALTH, -BESIDE_HOTBAR - ORB),
                orb(MANA, BESIDE_HOTBAR),
                left(bar(STAMINA, BarLooks.BAR, THIN), bar(POISE, BarLooks.BAR, THIN)),
                right(bar(FOOD, BarLooks.BAR, THIN)));
    }

    private static UI crosshair() {
        return screen(
                arc(HEALTH, false),
                arc(STAMINA, true),
                left(bar(MANA, BarLooks.BAR, THIN), bar(POISE, BarLooks.BAR, THIN)),
                right(bar(FOOD, BarLooks.ICONS, ROW)));
    }

    private static UI lines() {
        return screen(
                left(bar(HEALTH, BarLooks.LINE, 2), bar(STAMINA, BarLooks.LINE, 1), bar(POISE, BarLooks.LINE, 1)),
                right(bar(FOOD, BarLooks.LINE, 2), bar(MANA, BarLooks.LINE, 1)));
    }

    /** Stretched over the screen by the HUD; what is in it placed on it. */
    private static UI screen(UIElement... placed) {
        UIElement root = new UIElement();
        root.addChildren(placed);
        return UI.of(root);
    }

    private static UIElement left(StatBarElement... bars) {
        return column(false, COLUMNS_BOTTOM, bars);
    }

    private static UIElement right(StatBarElement... bars) {
        return column(true, COLUMNS_BOTTOM, bars);
    }

    /**
     * Vanilla's left or right column over the hotbar, from {@code bottom} up, the first bar the lowest: each a row of
     * it, so vanilla's armour or air stands over the last, and on the right filling from the outer end as the food
     * does.
     */
    private static UIElement column(boolean right, int bottom, StatBarElement... bars) {
        UIElement column = stack(COLUMN, 1);
        column.layout(layout -> {
            layout.positionType(TaffyPosition.ABSOLUTE);
            layout.leftPercent(50);
            layout.marginLeft(right ? HOTBAR_HALF - COLUMN : -HOTBAR_HALF);
            layout.bottom(bottom);
        });
        for (StatBarElement bar : bars) {
            bar.setVanillaColumn(right ? StatBarElement.VanillaColumn.RIGHT : StatBarElement.VanillaColumn.LEFT);
            bar.setMirrored(right);
            column.addChild(bar);
        }
        return column;
    }

    /** The two sides of the row across, each a column standing on what is across. */
    private static UIElement sides(StatBarElement... bars) {
        return stack(COLUMN, 1, bars);
    }

    /**
     * Rows across the whole hotbar over the experience level, the first bar the lowest, and on them the two columns
     * {@link #sides} made, left and right.
     */
    private static UIElement across(UIElement leftSide, UIElement rightSide, StatBarElement... bars) {
        UIElement across = stack(2 * HOTBAR_HALF, 1);
        across.layout(layout -> {
            layout.positionType(TaffyPosition.ABSOLUTE);
            layout.leftPercent(50);
            layout.marginLeft(-HOTBAR_HALF);
            layout.bottom(ACROSS_BOTTOM);
        });
        for (StatBarElement bar : bars) {
            bar.setVanillaColumn(StatBarElement.VanillaColumn.BOTH);
            across.addChild(bar);
        }
        for (UIElement child : rightSide.getChildren()) {
            if (child instanceof StatBarElement bar) {
                bar.setVanillaColumn(StatBarElement.VanillaColumn.RIGHT);
                bar.setMirrored(true);
            }
        }
        for (UIElement child : leftSide.getChildren()) {
            if (child instanceof StatBarElement bar) {
                bar.setVanillaColumn(StatBarElement.VanillaColumn.LEFT);
            }
        }
        UIElement both = new UIElement();
        both.layout(layout -> {
            layout.flexDirection(FlexDirection.ROW);
            layout.justifyContent(AlignContent.SPACE_BETWEEN);
            layout.alignItems(AlignItems.FLEX_END);
        });
        both.addChildren(leftSide, rightSide);
        across.addChild(both);
        return across;
    }

    /** From the bottom up, a pixel apart, as vanilla's rows are. */
    private static UIElement stack(int width, int gap, StatBarElement... bars) {
        UIElement stack = new UIElement();
        stack.layout(layout -> {
            layout.width(width);
            layout.flexDirection(FlexDirection.COLUMN_REVERSE);
            layout.gapAll(gap);
        });
        stack.addChildren(bars);
        return stack;
    }

    /** Beside the hotbar, {@code fromMiddle} from the middle of the screen to its left edge, on the bottom. */
    private static StatBarElement orb(String value, int fromMiddle) {
        StatBarElement orb =
                new StatBarElement().setBar(value).setLook(BarLooks.ORB).setNumbers(true);
        orb.layout(layout -> {
            layout.positionType(TaffyPosition.ABSOLUTE);
            layout.leftPercent(50);
            layout.marginLeft(fromMiddle);
            layout.bottom(1);
            layout.width(ORB);
            layout.height(ORB);
        });
        return orb;
    }

    /** Beside the crosshair, on its left or its right; shown only while not full. */
    private static StatBarElement arc(String value, boolean right) {
        StatBarElement arc = new StatBarElement()
                .setBar(value)
                .setLook(BarLooks.ARC)
                .setMirrored(right)
                .setHideWhenFull(true);
        arc.layout(layout -> {
            layout.positionType(TaffyPosition.ABSOLUTE);
            layout.leftPercent(50);
            layout.marginLeft(right ? 0 : -ARC);
            layout.topPercent(50);
            layout.marginTop(-ARC);
            layout.width(ARC);
            layout.height(2 * ARC);
        });
        return arc;
    }

    // over a head

    private static UI plain() {
        return rows(
                bar(HEALTH, BarLooks.BAR, 6),
                underFramed(bar(STAMINA, BarLooks.BAR, 4).setHideWhenFull(true)),
                underFramed(bar(MANA, BarLooks.BAR, 4).setHideWhenFull(true)),
                underFramed(bar(POISE, BarLooks.BAR, 4).setHideWhenFull(true)));
    }

    private static UI segmented() {
        return rows(
                bar(HEALTH, BarLooks.SEGMENTED, 14).setNumbers(true),
                underFramed(bar(STAMINA, BarLooks.BAR, 4).setHideWhenFull(true)),
                underFramed(bar(MANA, BarLooks.BAR, 4).setHideWhenFull(true)),
                underFramed(bar(POISE, BarLooks.BAR, 4).setHideWhenFull(true)));
    }

    private static UI hearts() {
        return rows(bar(HEALTH, BarLooks.ICONS, ROW));
    }

    private static UI line() {
        return rows(
                bar(HEALTH, BarLooks.LINE, 2),
                apart(bar(STAMINA, BarLooks.LINE, 1).setHideWhenFull(true)),
                apart(bar(MANA, BarLooks.LINE, 1).setHideWhenFull(true)),
                apart(bar(POISE, BarLooks.LINE, 1).setHideWhenFull(true)));
    }

    private static UI posture() {
        return rows(bar(POISE, BarLooks.POSTURE, 5), underFramed(bar(HEALTH, BarLooks.BAR, 6)));
    }

    private static UI number() {
        return rows(bar(HEALTH, BarLooks.NUMBER, 7));
    }

    /** The first on top, each as wide as the bars over the head are. */
    private static UI rows(StatBarElement... bars) {
        UIElement root = new UIElement();
        root.layout(layout -> {
            layout.widthPercent(100);
            layout.flexDirection(FlexDirection.COLUMN);
        });
        root.addChildren(bars);
        return UI.of(root);
    }

    /** Sharing the frame line of the row above. */
    private static StatBarElement underFramed(StatBarElement bar) {
        bar.layout(layout -> layout.marginTop(-1));
        return bar;
    }

    private static StatBarElement apart(StatBarElement bar) {
        bar.layout(layout -> layout.marginTop(1));
        return bar;
    }

    private static StatBarElement bar(String value, String look, int height) {
        StatBarElement bar = new StatBarElement().setBar(value).setLook(look);
        bar.layout(layout -> {
            layout.widthPercent(100);
            layout.height(height);
            layout.flexShrink(0);
        });
        return bar;
    }
}
