package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;

/**
 * A configurator row that is not a row: one full-width element, no label column.
 *
 * <p>Every LDLib2 configurator is "a name on the left, a widget on the right", which is wrong for a list: one
 * configurator per item gives each a label column it has no use for, and a list of blend profiles came to read
 * "Edit | UpperBody" / "Editing | Hands", with selection announced in words instead of by looking selected. A list
 * gets one of these and draws its own rows, with a background, hover and selected states and inline buttons.
 */
public class PanelConfigurator extends Configurator {

    public PanelConfigurator(UIElement content) {
        // no name: the group above it already says what the list is
        label.setDisplay(false);
        lineContainer.layout(layout -> layout.widthPercent(100));
        content.layout(layout -> layout.widthPercent(100));
        addInlineChild(content);
        inlineContainer.layout(layout -> layout.widthPercent(100));
    }
}
