package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;

/**
 * Row layout tweaks for the blueprint editor's inspectors, which are narrow panes (the Details
 * column is ~22% of the editor) carrying rows whose names are not short.
 */
public final class ConfiguratorLayouts {

    private ConfiguratorLayouts() {
    }

    /**
     * Lets a long row label share the row rather than squeezing the value widget out of it.
     *
     * <p>{@link Configurator}'s label is {@code adaptiveWidth}, i.e. it takes exactly as much
     * width as its text and the value widget gets the remainder. That is the right default for
     * short names, but "Root Motion Mode" in a 200px pane leaves the selector a few pixels wide and
     * the current value invisible. Here the label becomes an equal flex partner instead, clipped
     * and rolling on hover so the full name is still readable.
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
