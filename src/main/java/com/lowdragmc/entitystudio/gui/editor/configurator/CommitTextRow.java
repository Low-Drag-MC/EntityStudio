package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import org.lwjgl.glfw.GLFW;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>A text row that is one edit when it is done</b> — Enter or leaving the field — not one per letter; Escape puts it back.
 * Unreal's Details commit a text box so. ⚠️ LDLib2's string row hands on every keystroke: a name typed there is renamed
 * once a letter, and a name refused part way (taken) leaves the prefix before it. Out of focus the field shows the model's
 * value, so a refused one goes back and a value changed elsewhere shows.
 */
public final class CommitTextRow {

    private CommitTextRow() {
    }

    public static Configurator row(String nameKey, Supplier<String> getter, Consumer<String> committer) {
        Configurator row = new Configurator(nameKey);
        row.addInlineChild(field(getter, committer));
        return row;
    }

    /** The row's field alone, for a line that has more on it. */
    public static TextField field(Supplier<String> getter, Consumer<String> committer) {
        TextField field = new TextField();
        field.setText(getter.get(), false);
        field.layout(l -> l.flex(1));
        boolean[] cancelled = new boolean[1];
        field.addEventListener(UIEvents.BLUR, e -> {
            if (cancelled[0]) {
                cancelled[0] = false;
                field.setText(getter.get(), false);
                return;
            }
            String typed = field.getText().trim();
            if (!typed.equals(getter.get())) {
                committer.accept(typed);
            }
        });
        field.addEventListener(UIEvents.KEY_DOWN, e -> {
            if (e.keyCode == GLFW.GLFW_KEY_ENTER || e.keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                field.blur();
                e.stopPropagation();
            } else if (e.keyCode == GLFW.GLFW_KEY_ESCAPE) {
                cancelled[0] = true;
                field.blur();
                e.stopPropagation();
            }
        });
        field.addEventListener(UIEvents.TICK, e -> {
            if (!field.isFocused() && !field.getText().equals(getter.get())) {
                field.setText(getter.get(), false);
            }
        });
        return field;
    }
}
