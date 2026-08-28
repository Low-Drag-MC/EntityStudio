package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import net.minecraft.network.chat.Component;

import java.util.function.Consumer;

/**
 * A configurator row that is just an action button.
 *
 * <p>LDLib2 has no such configurator — every built-in one edits a value — but a details pane needs
 * verbs as well as fields ("delete this sample"), and burying those in a canvas context menu makes
 * them undiscoverable from the pane that lists the thing.
 */
public class ButtonConfigurator extends Configurator {

    public ButtonConfigurator(String name, Consumer<Button> onClick) {
        this(name, name, onClick);
    }

    /**
     * @param name      translation key for the row's label
     * @param buttonText translation key for the button itself
     */
    public ButtonConfigurator(String name, String buttonText, Consumer<Button> onClick) {
        super(name);
        // ⚠️ No height and no minWidth. `Button` already sets height 14, padding 2 and
        // `adaptiveWidth` on its text, so a bare one is "14 tall, as wide as its label" — the 12 here
        // squashed it and the 46 forced it wider than the row when the pane was narrow, which is how
        // its text ended up outside it. maxWidthPercent is the only thing worth saying: a label
        // longer than the row has to be clipped rather than drawn past it.
        Button button = new Button();
        button.setText(buttonText)
                .setOnClick(event -> onClick.accept(button))
                .layout(layout -> layout.maxWidthPercent(100));
        // ⚠️ The clipping belongs to the TEXT, not to the button. Hiding the button's own overflow
        // makes the button responsible for cutting off something it does not own, and a button is a
        // background, a border and a hover state that all want to be drawn whole. Giving the label
        // the button's content width and letting IT clip keeps the button exactly what it was.
        button.text.layout(layout -> layout.widthPercent(100));
        button.text.setOverflowVisible(false);
        addInlineChild(button);
    }

    public ButtonConfigurator setButtonLabel(Component text) {
        for (var child : inlineContainer.getChildren()) {
            if (child instanceof Button button) {
                button.setText(text);
            }
        }
        return this;
    }
}
