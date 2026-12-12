package com.lowdragmc.entitystudio.gui.editor;

import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;

/** Inspector rows the editors' Details and Basic Settings panes share. */
public final class DetailsRows {

    private DetailsRows() {}

    /**
     * A labelled row that only reports — no control, so nothing looks editable that is not.
     *
     * <p>The value label needs {@code adaptiveWidth} and a vertical alignment of its own: {@link Configurator}'s
     * constructor gives its name label both, and the inline container is {@code flex(1)}, so a bare Label handed to it
     * is stretched across the row and draws its text at the top-left, beside a name centred in 14 pixels.
     */
    public static Configurator readOnlyRow(String nameKey, Supplier<String> value) {
        Configurator row = new Configurator(nameKey);
        Label label = new Label();
        label.bindDataSource(SupplierDataSource.of(() -> Component.literal(value.get())));
        label.textStyle(style -> style.textColor(ColorPattern.LIGHT_GRAY.color)
                .adaptiveWidth(true)
                .textAlignVertical(Vertical.CENTER));
        label.layout(l -> l.height(14));
        row.addInlineChild(label);
        return row;
    }

    /**
     * {@link #readOnlyRow(String, Supplier)} for words that can run long and carry their own colours — a warning, say:
     * they take what the row has left and wrap onto as many lines as they need, one line centred beside the name.
     */
    public static Configurator readOnlyWrappingRow(String nameKey, Supplier<Component> value) {
        Configurator row = new Configurator(nameKey);
        Label label = new Label();
        label.bindDataSource(SupplierDataSource.of(value));
        label.textStyle(style -> style.textColor(ColorPattern.LIGHT_GRAY.color)
                .adaptiveWidth(false)
                .adaptiveHeight(true)
                .textWrap(TextWrap.WRAP)
                .textAlignVertical(Vertical.CENTER));
        label.layout(l -> {
            l.flex(1);
            l.minWidth(0);
            l.minHeight(14);
        });
        row.addInlineChild(label);
        return row;
    }
}
