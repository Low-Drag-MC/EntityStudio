package com.lowdragmc.entitystudio.gui.editor.controlrig;

import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeWidgets;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

/**
 * What the rig's last compiling said, a line each: how bad, and the text. A line about a node is underlined, and a
 * click on it brings that node's graph forward with the node selected and in view, which is how something wrong is
 * found without hunting the canvas for the mark on it.
 *
 * <p>The rig is compiled again after every change to any of its graphs, so this is always about the rig as it now
 * stands.
 */
final class RigCompilerResultsPanel extends UIElement {

    private final ControlRigEditorView host;
    private final ScrollerView scroller = new ScrollerView();
    private int shown = -1;

    RigCompilerResultsPanel(ControlRigEditorView host) {
        this.host = host;
        layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
        });
        scroller.layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
        });
        addChild(scroller);
        addEventListener(UIEvents.TICK, e -> {
            int compiled = host.document().compileCount();
            if (compiled != shown) {
                shown = compiled;
                rebuild();
            }
        });
    }

    private void rebuild() {
        scroller.clearAllScrollViewChildren();
        List<ControlRigDocument.Message> messages = host.document().messages();
        if (messages.isEmpty()) {
            Label none = new Label();
            none.setText(Component.translatable("es.control_rig.editor.results.none"));
            none.textStyle(style -> style.adaptiveWidth(true).textColor(0xFFA0A0A0));
            none.setId("es_rig_result_none");
            scroller.addScrollViewChild(none);
            return;
        }
        int index = 0;
        for (ControlRigDocument.Message message : messages) {
            scroller.addScrollViewChild(line(message, index++));
        }
    }

    private UIElement line(ControlRigDocument.Message message, int index) {
        UIElement line = new UIElement().layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.FLEX_START);
            l.gapAll(4);
            l.paddingHorizontal(2);
        });
        line.setId("es_rig_result_" + index);
        Label severity = new Label();
        severity.setText(Component.translatable(
                        message.error()
                                ? "es.control_rig.editor.results.error"
                                : "es.control_rig.editor.results.warning")
                .withStyle(message.error() ? ChatFormatting.RED : ChatFormatting.GOLD));
        severity.textStyle(style -> style.adaptiveWidth(true));
        line.addChild(StateTreeWidgets.rigid(severity));
        Label text = StateTreeWidgets.wrap(new Label());
        if (message.node() != null || message.graph() != null) {
            text.setText(Component.literal(message.text()).withStyle(ChatFormatting.UNDERLINE));
            text.addEventListener(UIEvents.CLICK, e -> host.reveal(message));
        } else {
            text.setText(Component.literal(message.text()));
        }
        text.textStyle(style -> style.textColor(0xFFE0E0E0));
        line.addChild(text);
        return line;
    }
}
