package com.lowdragmc.entitystudio.client.debug;

import com.lowdragmc.entitystudio.runtime.debug.DebugLine;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>A debugger's {@link ComponentDebugger#describe lines}, as a section</b> — what a debugger that does
 * not build a UI of its own shows in the window, so the window and {@code F3 + E} say the same thing.
 *
 * <p>⚠️ <b>Labels are kept, not rebuilt.</b> A reading arrives five times a second and a mover's
 * section is forty lines; clearing and re-adding forty elements each time re-lays the whole tab out
 * for what is usually one changed number. Each update writes the lines into the labels already there
 * and adds or drops only the difference in count.
 */
public final class LinesSection<C> implements DebugSection {

    /** One line's height — the text's and a pixel of air. */
    public static final int ROW_HEIGHT = 11;

    @Nullable
    private final ComponentDebugger<C> debugger;
    @Nullable
    private final DebugContext<C> context;
    private final UIElement rows = new UIElement();
    /** The lines the labels show, so an unchanged line costs a comparison and nothing else. */
    private final List<DebugLine> shown = new ArrayList<>();

    LinesSection(@Nullable ComponentDebugger<C> debugger, @Nullable DebugContext<C> context) {
        this.debugger = debugger;
        this.context = context;
        rows.layout(l -> l.widthPercent(100).flexDirection(FlexDirection.COLUMN));
        rows.addClass("es-debug-lines");
    }

    /** A section that only says why it is not the one that should be here. */
    static LinesSection<Object> failed(String why) {
        LinesSection<Object> section = new LinesSection<>(null, null);
        section.show(List.of(new DebugLine("  " + why, DebugLine.BAD)));
        return section;
    }

    @Override
    public UIElement element() {
        return rows;
    }

    @Override
    public void update() {
        if (debugger == null || context == null) {
            return;
        }
        List<DebugLine> lines = new ArrayList<>();
        ComponentDebuggers.describe(debugger, context, lines);
        show(lines);
    }

    @Override
    public boolean retarget() {
        // nothing of its own to carry over — the next update reads the new body
        return true;
    }

    private void show(List<DebugLine> lines) {
        List<UIElement> labels = rows.getChildren();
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
                rows.addChild(label);
                shown.add(line);
            }
        }
        while (shown.size() > lines.size()) {
            int last = shown.size() - 1;
            rows.removeChild(labels.get(last));
            shown.remove(last);
        }
    }

    private static void write(Label label, DebugLine line) {
        label.setValue(Component.literal(line.text()));
        label.textStyle(style -> style.textColor(line.colour()));
    }

    /** The text it shows, one line to a line — for a test. */
    public String textForTests() {
        StringBuilder text = new StringBuilder();
        for (DebugLine line : shown) {
            text.append(line.text()).append('\n');
        }
        return text.toString();
    }
}
