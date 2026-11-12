package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.kilagraph.graph.util.NodeDescriptionUI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.ScrollerMode;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;

/**
 * <b>The two things every declaration picker shows</b> — a row of its list, and the window its help icon opens — for
 * the event list ({@link ESEventDocs}), the movement input list ({@link MoveInputDocs}) and the movement mode list
 * ({@link EsMovementTypeHandles}). What each says is theirs; how it is drawn is one thing.
 */
final class DeclarationDocs {

    private DeclarationDocs() {}

    /** One row: the name, kept inside the box and rolled on hover as every list's is; the rest in the tooltip. */
    static Label row(Component text, List<Component> tooltip) {
        Label row = new Label();
        row.textStyle(style -> style.textWrap(TextWrap.HOVER_ROLL)
                .textAlignHorizontal(Horizontal.LEFT)
                .textAlignVertical(Vertical.CENTER));
        row.setOverflowVisible(false);
        row.setText(text);
        if (!tooltip.isEmpty()) {
            row.style(style -> style.tooltips(tooltip.toArray(Component[]::new)));
        }
        return row;
    }

    /** A description in a window of its own over the editor, scrolling once it is taller than {@code maxHeight}. */
    static Dialog show(
            String titleKey,
            String bodyId,
            float width,
            float maxHeight,
            Consumer<NodeDescriptionUI> writer,
            UIElement from) {
        Dialog dialog = new Dialog();
        dialog.setTitle(titleKey);
        dialog.setClickOutsideClose(true);
        dialog.overlay.layout(layout -> {
            layout.width(width);
            layout.maxWidthPercent(90);
        });
        ScrollerView body = new ScrollerView();
        body.scrollerStyle(style -> style.mode(ScrollerMode.VERTICAL).adaptiveHeight(true));
        body.layout(layout -> {
            layout.widthPercent(100);
            layout.maxHeight(maxHeight);
        });
        NodeDescriptionUI ui = NodeDescriptionUI.create();
        writer.accept(ui);
        body.addScrollViewChild(ui.build());
        body.setId(bodyId);
        dialog.addContent(body);
        dialog.addButton(new Button().setOnClick(e -> dialog.close()).setText("ldlib.gui.tips.confirm"));
        dialog.show(from.getModularUI());
        return dialog;
    }
}
