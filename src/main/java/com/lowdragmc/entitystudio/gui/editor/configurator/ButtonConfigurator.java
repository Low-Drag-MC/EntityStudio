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
        Button button = new Button();
        button.setText(buttonText)
                .setOnClick(event -> onClick.accept(button))
                .layout(layout -> {
                    layout.height(12);
                    layout.minWidth(46);
                });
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
