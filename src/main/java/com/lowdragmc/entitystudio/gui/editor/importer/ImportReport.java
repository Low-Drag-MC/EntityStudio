package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.ScrollerMode;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * <b>What an import said</b>, as a dialog: a summary, then every finding.
 *
 * <p>It used to be a stock dialog, 150 wide, with one unwrapped label per finding — and a finding is
 * a sentence with a file name, a joint name and a reason in it, so every one of them ran out of the
 * box, and the file name in the title did too. Some findings are also made per channel or per key, so
 * a rig with a few dozen animated helpers filled the screen with the same sentence. Here the text
 * wraps inside a box sized for sentences, the list scrolls, and a finding made more than once is one
 * line that says how many times.
 */
public final class ImportReport {

    private static final int WIDTH = 320;
    private static final int LIST_HEIGHT = 200;

    private ImportReport() {}

    /**
     * Findings of one severity and code, in the order they were first made.
     *
     * @param message the first one's text — the others differ only in which clip or joint they name
     */
    public record Line(ImportIssue.Severity severity, String code, String message, int count) {

        /** What the line reads, count and all. */
        public String text() {
            String head = "[" + severity + "] " + code + (count > 1 ? " ×" + count : "");
            return head + ": " + message;
        }
    }

    /** {@code issues} with every repeat of a severity and code folded into the first. */
    public static List<Line> fold(List<ImportIssue> issues) {
        Map<String, Line> lines = new LinkedHashMap<>();
        for (ImportIssue issue : issues) {
            lines.merge(
                    issue.severity() + "/" + issue.code(),
                    new Line(issue.severity(), issue.code(), issue.message(), 1),
                    (first, again) -> new Line(first.severity(), first.code(), first.message(), first.count() + 1));
        }
        return new ArrayList<>(lines.values());
    }

    /**
     * Shows the report over {@code ui}.
     *
     * @param summary what happened, one line each — "Imported 3 clips into …", or why nothing was
     */
    public static Dialog show(
            @Nullable ModularUI ui, Component title, List<Component> summary, List<ImportIssue> issues) {
        Dialog dialog = new Dialog();
        dialog.setId("es_import_report");
        dialog.overlay.layout(layout -> {
            layout.width(WIDTH);
            layout.maxWidthPercent(90);
        });
        dialog.titleBar.addChild(wrapped(title, Horizontal.CENTER).setId("es_import_report_title"));

        UIElement body = new UIElement().layout(layout -> {
            layout.widthPercent(100);
            layout.gapAll(2);
        });
        for (Component line : summary) {
            body.addChild(wrapped(line, Horizontal.LEFT));
        }
        List<Line> lines = fold(issues);
        if (!lines.isEmpty()) {
            ScrollerView list = new ScrollerView();
            list.setId("es_import_report_issues");
            list.scrollerStyle(style -> style.mode(ScrollerMode.VERTICAL).adaptiveHeight(true));
            list.layout(layout -> {
                layout.widthPercent(100);
                layout.maxHeight(LIST_HEIGHT);
            });
            for (Line line : lines) {
                Label label = wrapped(Component.literal(line.text()), Horizontal.LEFT);
                label.textStyle(style -> style.textColor(colorOf(line.severity())));
                list.addScrollViewChild(label);
            }
            body.addChild(list);
        }
        dialog.addContent(body);
        dialog.addButton(new Button()
                .setOnClick(e -> dialog.close())
                .setText("ldlib.gui.tips.confirm")
                .addClass("__confirm-button__"));
        dialog.show(ui);
        return dialog;
    }

    /** A label that wraps inside its parent's width and grows as tall as its text. */
    static Label wrapped(Component text, Horizontal align) {
        Label label = new Label();
        label.textStyle(
                style -> style.textWrap(TextWrap.WRAP).adaptiveHeight(true).textAlignHorizontal(align));
        label.setText(text);
        label.layout(layout -> layout.widthPercent(100));
        return label;
    }

    private static int colorOf(ImportIssue.Severity severity) {
        return switch (severity) {
            case ERROR -> 0xFFFF6B6B;
            case WARNING -> 0xFFFFD166;
            case INFO -> 0xFFB8B8B8;
        };
    }
}
