package com.lowdragmc.entitystudio.gui.editor;

import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import net.minecraft.network.chat.Component;

import java.util.function.Supplier;

/** Inspector rows the editors' Details and Basic Settings panes share. */
public final class DetailsRows {

    private DetailsRows() {
    }

    /**
     * A labelled row that only reports — no control, so nothing looks editable that is not.
     *
     * <p>⚠️ The value label needs {@code adaptiveWidth} and a vertical alignment of its own.
     * {@link Configurator} gives its NAME both ({@code Configurator:68-73}) and the inline container
     * is {@code flex(1)}, so a bare Label handed to it is stretched across the row and draws its
     * text at the top-left of that box — beside a name that is centred in 14 pixels. That is the
     * whole of "the text is not centred".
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
}
