package com.lowdragmc.entitystudio.client.debug;

import com.lowdragmc.entitystudio.runtime.debug.DebugLine;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>Lines of a debugger, as labels</b> — one label a line, in the line's colour.
 *
 * <p>⚠️ <b>Labels are kept, not rebuilt.</b> A reading arrives five times a second and a mover's section
 * is forty lines; clearing and re-adding forty elements each time re-lays the whole tab out for what is
 * usually one changed number. {@link #show} writes the lines into the labels already there and adds or
 * drops only the difference in count.
 */
public class DebugLinesView extends UIElement {

    /** One line's height — the text's and a pixel of air. */
    public static final int ROW_HEIGHT = 11;

    /** The lines the labels show, so an unchanged line costs a comparison and nothing else. */
    private final List<DebugLine> shown = new ArrayList<>();

    public DebugLinesView() {
        layout(l -> l.widthPercent(100).flexDirection(FlexDirection.COLUMN));
        addClass("es-debug-lines");
    }

    /** Shows these lines, reusing the labels already there. */
    public void show(List<DebugLine> lines) {
        List<UIElement> labels = getChildren();
        for (int i = 0; i < lines.size(); i++) {
            DebugLine line = lines.get(i);
            if (i < shown.size()) {
                if (!shown.get(i).equals(line)) {
                    write((Label) labels.get(i), line);
                    shown.set(i, line);
                }
            } else {
                Label label = new Label();
                label.layout(l -> l.height(ROW_HEIGHT));
                write(label, line);
                addChild(label);
                shown.add(line);
            }
        }
        while (shown.size() > lines.size()) {
            int last = shown.size() - 1;
            removeChild(labels.get(last));
            shown.remove(last);
        }
    }

    private static void write(Label label, DebugLine line) {
        label.setValue(Component.literal(line.text()));
        label.textStyle(style -> style.textColor(line.colour()));
    }

    /** The text it shows, one line to a line — for a test. */
    public String text() {
        StringBuilder text = new StringBuilder();
        for (DebugLine line : shown) {
            text.append(line.text()).append('\n');
        }
        return text.toString();
    }
}
