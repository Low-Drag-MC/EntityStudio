package com.lowdragmc.entitystudio.gui.editor.controlrig;

import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigDebugger;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigGraphNode;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeWidgets;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * What there is to report of the rig, a line each: how bad, and the text. First what its last compiling said, then
 * what the rig in the viewport has said as it ran (a node that could not find its bone, a value a node printed),
 * each of those with the event it was said in. A line about a node is underlined, and a click on it brings that
 * node's graph forward with the node selected and in view, which is how something wrong is found without hunting
 * the canvas for the mark on it.
 *
 * <p>The rig is compiled again after every change to any of its graphs, so this is always about the rig as it now
 * stands.
 */
final class RigCompilerResultsPanel extends UIElement {

    private final ControlRigEditorView host;
    private final ScrollerView scroller = new ScrollerView();
    private int shown = -1;
    private int shownSaid = -2;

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
            int said = host.debug().saidVersion();
            if (compiled != shown || said != shownSaid) {
                shown = compiled;
                shownSaid = said;
                rebuild();
            }
        });
    }

    private void rebuild() {
        scroller.clearAllScrollViewChildren();
        List<ControlRigDocument.Message> messages = host.document().messages();
        List<RigDebugger.Said> said = host.debug().said();
        if (messages.isEmpty() && said.isEmpty()) {
            Label none = new Label();
            none.setText(Component.translatable("es.control_rig.editor.results.none"));
            // a few lines of it: wrapped to the pane, which may be narrow
            none.textStyle(style -> style.textWrap(TextWrap.WRAP)
                    .adaptiveWidth(false)
                    .adaptiveHeight(true)
                    .textColor(0xFFA0A0A0));
            none.layout(l -> l.widthPercent(100).paddingHorizontal(2));
            none.setId("es_rig_result_none");
            scroller.addScrollViewChild(none);
            return;
        }
        int index = 0;
        for (ControlRigDocument.Message message : messages) {
            Runnable reveal = message.node() != null || message.graph() != null ? () -> host.reveal(message) : null;
            scroller.addScrollViewChild(line(
                    "es_rig_result_" + index++,
                    Component.translatable(
                                    message.error()
                                            ? "es.control_rig.editor.results.error"
                                            : "es.control_rig.editor.results.warning")
                            .withStyle(message.error() ? ChatFormatting.RED : ChatFormatting.GOLD),
                    message.text(),
                    reveal));
        }
        int saidIndex = 0;
        for (RigDebugger.Said each : said) {
            RigDebugger.Node node = each.node();
            Runnable reveal = node != null && host.document().drawnAt(node) != null ? () -> host.reveal(node) : null;
            // with the event it was said in: the same node says one thing putting the rig together and another solving
            String text = each.event().isEmpty()
                    ? each.text()
                    : RigGraphNode.eventName(each.event()).getString() + ": " + each.text();
            scroller.addScrollViewChild(line("es_rig_said_" + saidIndex++, severity(each.severity()), text, reveal));
        }
    }

    private static Component severity(RigContext.Severity severity) {
        return switch (severity) {
            case ERROR ->
                Component.translatable("es.control_rig.editor.results.error").withStyle(ChatFormatting.RED);
            case WARNING ->
                Component.translatable("es.control_rig.editor.results.warning").withStyle(ChatFormatting.GOLD);
            case INFO ->
                Component.translatable("es.control_rig.editor.results.info").withStyle(ChatFormatting.AQUA);
        };
    }

    private UIElement line(String id, Component severity, String said, @Nullable Runnable reveal) {
        UIElement line = new UIElement().layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.FLEX_START);
            l.gapAll(4);
            l.paddingHorizontal(2);
        });
        line.setId(id);
        Label label = new Label();
        label.setText(severity);
        label.textStyle(style -> style.adaptiveWidth(true));
        line.addChild(StateTreeWidgets.rigid(label));
        Label text = StateTreeWidgets.wrap(new Label());
        if (reveal != null) {
            text.setText(Component.literal(said).withStyle(ChatFormatting.UNDERLINE));
            text.addEventListener(UIEvents.CLICK, e -> reveal.run());
        } else {
            text.setText(Component.literal(said));
        }
        text.textStyle(style -> style.textColor(0xFFE0E0E0));
        line.addChild(text);
        return line;
    }
}
