package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;

/**
 * A configurator row that is <b>not a row</b>: one full-width element, no label column.
 *
 * <p>Every LDLib2 configurator is "a name on the left, a widget on the right", which is right for a
 * field and wrong for a <i>list</i>. Rendering a list of things as one configurator each gives every
 * item a label column it has no use for — and then the item's own name has to go somewhere, so it
 * ends up as the button's text with the label saying something like "Edit" beside it. That is how a
 * list of blend profiles came to read "Edit | UpperBody" / "Editing | Hands", with selection
 * announced in words instead of by looking selected.
 *
 * <p>So a list gets one of these and draws its own rows, which can then have a background, a hover
 * state, a selected state and inline buttons like any other list in this editor.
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
