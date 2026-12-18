package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.style.LayoutStyle;

/**
 * Row layout tweaks for the blueprint editor's inspectors, which are narrow panes (the Details
 * column is ~22% of the editor) carrying rows whose names are not short.
 */
public final class ConfiguratorLayouts {

    private ConfiguratorLayouts() {}

    /** What {@link #fitName} keeps for a value that is not a checkbox, in percent of the row. */
    public static final float VALUE_SHARE = 40f;

    /**
     * A name at its own width while the row has room for it, and cut short, rolling on hover, when it has not, so the
     * value, a pin switch and the help icon after it stay in the row however long the name. A value with a size of its
     * own keeps it (a checkbox; number boxes that each keep a width; a group header's buttons), any other
     * {@link #VALUE_SHARE} of the row. Rows whose names fit look as they did.
     *
     * <p>Without it the name takes its whole width and the value the rest, which for a long name is nothing: a
     * checkbox squeezed to two pixels, three number boxes run out past the pane.
     */
    public static <T extends Configurator> T fitName(T configurator) {
        configurator.label.textStyle(style -> style.textWrap(TextWrap.HOVER_ROLL));
        configurator.label.setOverflowVisible(false);
        configurator.label.layout(layout -> {
            layout.flexShrink(1);
            layout.minWidth(0);
        });
        boolean sized = configurator instanceof BooleanConfigurator
                || configurator instanceof ConfiguratorGroup
                || configurator.inlineContainer.getChildren().stream().anyMatch(Configurator.class::isInstance);
        if (sized) {
            configurator.inlineContainer.layout(LayoutStyle::minWidthAuto);
        } else {
            configurator.inlineContainer.layout(layout -> layout.minWidthPercent(VALUE_SHARE));
        }
        return configurator;
    }

    /** {@link #fitName} for a row and, when it is a group, its header and every row under it. */
    public static <T extends Configurator> T fitNames(T configurator) {
        fitName(configurator);
        if (configurator instanceof ConfiguratorGroup group) {
            for (Configurator row : group.getConfigurators()) {
                fitNames(row);
            }
        }
        return configurator;
    }

    /**
     * Lets a long row label share the row rather than squeezing the value widget out of it.
     *
     * <p>{@link Configurator}'s label is {@code adaptiveWidth}: it takes its text's width and the value widget gets
     * the rest, so "Root Motion Mode" in a 200px pane leaves the selector a few pixels wide. Here the label becomes an
     * equal flex partner, clipped and rolling on hover.
     */
    public static <T extends Configurator> T shrinkLabel(T configurator) {
        configurator.label.textStyle(style -> {
            style.adaptiveWidth(false);
            style.textWrap(TextWrap.HOVER_ROLL);
        });
        configurator.label.setOverflowVisible(false);
        configurator.label.layout(layout -> {
            layout.flex(1);
            layout.minWidth(0);
        });
        return configurator;
    }

    /**
     * The row's name takes {@code percent} of the row, clipped and rolling on hover, and its value the rest: rows given
     * the same share have their values start in one column, however long each name is.
     */
    public static <T extends Configurator> T labelShare(T configurator, float percent) {
        configurator.label.textStyle(style -> {
            style.adaptiveWidth(false);
            style.textWrap(TextWrap.HOVER_ROLL);
        });
        configurator.label.setOverflowVisible(false);
        configurator.label.layout(layout -> {
            layout.widthPercent(percent);
            layout.flexShrink(0);
        });
        return configurator;
    }

    /**
     * {@link #labelShare}, until the row is too narrow for its value to keep {@code valueMinWidth}: then the name gives
     * way, and the value keeps that much. Without it, in a narrow pane the share leaves the value a few pixels, and a
     * value that cannot be that narrow (an element's slot, three number boxes) runs out under the row's tip icon.
     */
    public static <T extends Configurator> T labelShare(T configurator, float percent, float valueMinWidth) {
        labelShare(configurator, percent);
        configurator.label.layout(layout -> {
            layout.flexShrink(1);
            layout.minWidth(0);
        });
        configurator.inlineContainer.layout(layout -> layout.minWidth(valueMinWidth));
        return configurator;
    }
}
