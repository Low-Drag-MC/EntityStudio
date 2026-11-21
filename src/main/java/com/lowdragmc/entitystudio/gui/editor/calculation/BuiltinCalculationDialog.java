package com.lowdragmc.entitystudio.gui.editor.calculation;

import com.lowdragmc.entitystudio.core.effects.EffectParameter;
import com.lowdragmc.entitystudio.core.effects.Executions;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagLabels;
import com.lowdragmc.entitystudio.gui.editor.effects.EditorEffectLibrary;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * What a calculation registered in Java does, opened from the resource panel: its name, its description, and the
 * parameters it reads. Read-only — the formula is code, which runs as code (doc 71); there is no graph to show.
 */
final class BuiltinCalculationDialog {

    private static final int WIDTH = 260;
    private static final int TEXT_DIM = 0xFF9A9A9A;

    private BuiltinCalculationDialog() {}

    static Dialog show(@Nullable ModularUI ui, String id) {
        Dialog dialog = new Dialog();
        dialog.setId("es_builtin_calculation");
        dialog.overlay.layout(layout -> {
            layout.width(WIDTH);
            layout.maxWidthPercent(90);
        });
        dialog.titleBar.addChild(
                wrapped(Component.literal(EditorEffectLibrary.INSTANCE.nameOf(id)), Horizontal.CENTER, 0xFFFFFFFF));

        UIElement body = new UIElement().layout(layout -> {
            layout.widthPercent(100);
            layout.gapAll(3);
        });
        body.addChild(wrapped(Component.translatable("es.calculation.builtin.what", id), Horizontal.LEFT, TEXT_DIM));
        String descriptionKey = EditorEffectLibrary.calculationNameKey(id) + ".desc";
        body.addChild(wrapped(
                I18n.exists(descriptionKey)
                        ? Component.translatable(descriptionKey)
                        : Component.translatable("es.calculation.builtin.no_description"),
                Horizontal.LEFT,
                0xFFFFFFFF));
        var parameters = Executions.parametersOf(id);
        body.addChild(wrapped(
                Component.translatable(
                        parameters.isEmpty() ? "es.calculation.builtin.reads_nothing" : "es.calculation.builtin.reads"),
                Horizontal.LEFT,
                TEXT_DIM));
        for (EffectParameter parameter : parameters) {
            String name = parameter.tag().name();
            body.addChild(wrapped(
                    Component.literal("  " + GameplayTagLabels.withShortName(name, name) + " — ")
                            .append(Component.translatable(
                                    parameter.whenMissingKey() == null
                                            ? "es.parameter.missing.zero_quiet"
                                            : parameter.whenMissingKey())),
                    Horizontal.LEFT,
                    0xFFFFFFFF));
        }
        dialog.addContent(body);
        dialog.addButton(new Button()
                .setOnClick(e -> dialog.close())
                .setText("ldlib.gui.tips.confirm")
                .addClass("__confirm-button__"));
        dialog.show(ui);
        return dialog;
    }

    private static Label wrapped(Component text, Horizontal align, int color) {
        Label label = new Label();
        label.textStyle(style -> style.textWrap(TextWrap.WRAP)
                .adaptiveHeight(true)
                .textAlignHorizontal(align)
                .textColor(color));
        label.setText(text);
        label.layout(layout -> layout.widthPercent(100));
        return label;
    }
}
