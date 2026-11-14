package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;

/**
 * Row layout tweaks for the blueprint editor's inspectors, which are narrow panes (the Details
 * column is ~22% of the editor) carrying rows whose names are not short.
 */
public final class ConfiguratorLayouts {

    private ConfiguratorLayouts() {}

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
}
