package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeCompilerLog;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.List;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

/**
 * <b>Compiler Results</b> — Unreal's message log for the compiler ({@code ue-editor.md} §8.4): one line per message, its
 * severity, the state it is about — click it to select that state — the node or transition, and the text. Brought forward
 * by a compile that fails.
 */
final class StateTreeCompilerResultsPanel extends UIElement {

    private final StateTreeEditorView host;
    private final ScrollerView scroller = new ScrollerView();
    private boolean dirty = true;

    StateTreeCompilerResultsPanel(StateTreeEditorView host) {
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
        host.document().onCompiled(() -> dirty = true);
        addEventListener(UIEvents.TICK, e -> {
            if (dirty) {
                dirty = false;
                rebuild();
            }
        });
    }

    private void rebuild() {
        scroller.clearAllScrollViewChildren();
        List<StateTreeCompilerLog.Message> messages = host.document().messages();
        if (messages.isEmpty()) {
            Label none = new Label();
            none.setText(Component.translatable(
                    host.document().compileStatus() == StateTreeDocument.CompileStatus.GOOD
                            ? "es.state_tree.editor.results.none"
                            : "es.state_tree.editor.results.not_compiled"));
            none.textStyle(style -> style.adaptiveWidth(true).textColor(0xFFA0A0A0));
            scroller.addScrollViewChild(none);
            return;
        }
        int index = 0;
        for (StateTreeCompilerLog.Message message : messages) {
            scroller.addScrollViewChild(line(message, index++));
        }
    }

    private UIElement line(StateTreeCompilerLog.Message message, int index) {
        // a message runs onto as many lines as it needs, beside its severity and state on the first
        UIElement line = new UIElement().layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.FLEX_START);
            l.gapAll(4);
            l.paddingHorizontal(2);
        });
        line.setId("es_st_result_" + index);
        Label severity = new Label();
        severity.setText(Component.translatable("es.state_tree.editor.results."
                        + message.severity().name().toLowerCase(Locale.ROOT))
                .withStyle(
                        switch (message.severity()) {
                            case ERROR -> ChatFormatting.RED;
                            case WARNING -> ChatFormatting.GOLD;
                            case INFO -> ChatFormatting.GRAY;
                        }));
        severity.textStyle(style -> style.adaptiveWidth(true));
        line.addChild(StateTreeWidgets.rigid(severity));
        if (message.stateId() != null) {
            Label state = new Label();
            state.setText(Component.literal(message.stateName().isEmpty() ? "None" : message.stateName())
                    .withStyle(ChatFormatting.UNDERLINE, ChatFormatting.AQUA));
            state.textStyle(style -> style.adaptiveWidth(true));
            state.setId("es_st_result_state_" + index);
            state.addEventListener(UIEvents.CLICK, e -> host.document().select(List.of(message.stateId())));
            line.addChild(StateTreeWidgets.rigid(state));
        }
        Label text = StateTreeWidgets.wrap(new Label());
        String where = message.where().isEmpty() || message.where().equals(message.stateName())
                ? ""
                : "'" + message.where() + "': ";
        text.setText(Component.literal(where + message.text()));
        text.textStyle(style -> style.textColor(0xFFE0E0E0));
        line.addChild(text);
        return line;
    }
}
