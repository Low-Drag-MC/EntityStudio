package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTree;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorStatistics;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextArea;
import com.lowdragmc.lowdraglib2.gui.ui.event.CommandEvents;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import java.util.List;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * <b>The Statistics tab</b> — Unreal's text ({@code StateTreeEditorModeToolkit.cpp:166-179, 589-619}): a line a block,
 * {@code "Name: N nodes"} — counts, not the memory Unreal estimates (doc 52 §3.6) — of the last compile; empty while there is
 * no tree that can run.
 */
final class StateTreeStatisticsPanel extends UIElement {

    private final StateTreeEditorView host;
    private final TextArea text = new ReadOnlyText();
    /** The compile the text was written for. */
    @Nullable
    private StateTree shown;

    private boolean written;

    StateTreeStatisticsPanel(StateTreeEditorView host) {
        this.host = host;
        setId("es_st_statistics");
        layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
            l.paddingAll(4);
        });
        text.setId("es_st_statistics_text");
        text.layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
        });
        text.textAreaStyle(style -> style.textColor(0xFF9A9A9A));
        addChild(text);
        addEventListener(UIEvents.TICK, e -> {
            StateTree compiled = host.document().compiled();
            if (!written || compiled != shown) {
                shown = compiled;
                written = true;
                List<StateTreeEditorStatistics.Line> lines = StateTreeEditorStatistics.lines(compiled);
                String[] out = new String[lines.size()];
                for (int i = 0; i < lines.size(); i++) {
                    out[i] = Component.translatable(
                                    "es.state_tree.statistics.line",
                                    name(lines.get(i)),
                                    lines.get(i).nodes())
                            .getString();
                }
                text.setValue(out, false);
            }
        });
    }

    private static Component name(StateTreeEditorStatistics.Line line) {
        return switch (line.kind()) {
            case TREE_MAX -> Component.translatable("es.state_tree.statistics.tree_max");
            case EVALUATORS -> Component.translatable("es.state_tree.statistics.evaluators");
            case GLOBAL_TASKS -> Component.translatable("es.state_tree.statistics.global_tasks");
            case SHARED_DATA -> Component.translatable("es.state_tree.statistics.shared_data");
            case STATE -> Component.translatable("es.state_tree.statistics.state", line.state());
        };
    }

    /**
     * Unreal's read-only text box: its text selected (mouse, Shift+arrows, Ctrl+A) and copied, never changed — no typing, no
     * Enter / Backspace / Delete, and Cut / Paste / Undo / Redo left to the editor around it.
     */
    private static final class ReadOnlyText extends TextArea {

        @Override
        protected void onCharTyped(UIEvent event) {}

        @Override
        protected void onKeyDown(UIEvent event) {
            switch (event.keyCode) {
                case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_BACKSPACE, GLFW.GLFW_KEY_DELETE -> {
                    if (ownsKey(event)) {
                        event.stopPropagation();
                    }
                }
                default -> super.onKeyDown(event);
            }
        }

        @Override
        protected void onValidateCommand(UIEvent event) {
            if (readOnly(event)) {
                super.onValidateCommand(event);
            }
        }

        @Override
        protected void onExecuteCommand(UIEvent event) {
            if (readOnly(event)) {
                super.onExecuteCommand(event);
            }
        }

        private static boolean readOnly(UIEvent event) {
            return CommandEvents.COPY.equals(event.command) || CommandEvents.SELECT_ALL.equals(event.command);
        }
    }
}
