package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import java.util.function.Supplier;

/**
 * A row that shows a value and takes none: a label beside the name, re-read every screen tick, for a live number an
 * author watches rather than sets (an Observe Bone's translation, a control's actual alpha). Not a
 * {@code StringConfigurator} with editing disabled: a text box says "type here".
 */
public class ReadoutConfigurator extends Configurator {

    public final Label value = new Label();
    private final Supplier<String> supplier;
    private String shown;

    public ReadoutConfigurator(String name, Supplier<String> supplier) {
        super(name);
        this.supplier = supplier;
        shown = supplier.get();
        value.setText(shown);
        addInlineChild(value);
    }

    @Override
    public void screenTick() {
        super.screenTick();
        String next = supplier.get();
        // set only on change: a label re-laid out every tick is a label nobody can select text in
        if (!next.equals(shown)) {
            shown = next;
            value.setText(next);
        }
    }
}
