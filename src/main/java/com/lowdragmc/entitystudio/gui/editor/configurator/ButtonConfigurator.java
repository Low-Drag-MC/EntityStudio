package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;

/**
 * A configurator row that is just an action button. LDLib2 has none (every built-in one edits a value), but a details
 * pane needs verbs as well as fields ("delete this sample"), and a canvas context menu hides them from the pane that
 * lists the thing.
 */
public class ButtonConfigurator extends Configurator {

    private final Button button;

    public ButtonConfigurator(String name, Consumer<Button> onClick) {
        this(name, name, onClick);
    }

    /**
     * @param name      translation key for the row's label
     * @param buttonText translation key for the button itself
     */
    public ButtonConfigurator(String name, String buttonText, Consumer<Button> onClick) {
        super(name);
        // no height and no minWidth: Button already sets height 14, padding 2 and adaptiveWidth on its text. A
        // height of 12 squashed it and a minWidth of 46 forced it wider than a narrow row, its text outside it. Only
        // maxWidthPercent, so a label longer than the row is clipped rather than drawn past it
        Button button = new Button();
        button.setText(buttonText)
                .setOnClick(event -> onClick.accept(button))
                .layout(layout -> layout.maxWidthPercent(100));
        // the text clips, not the button: the button's background, border and hover state must be drawn whole, so
        // the label gets the button's content width and hides its own overflow
        button.text.layout(layout -> layout.widthPercent(100));
        button.text.setOverflowVisible(false);
        addInlineChild(button);
        this.button = button;
    }

    /** The button itself: for an id of its own, which the row's is not. */
    public Button button() {
        return button;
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
