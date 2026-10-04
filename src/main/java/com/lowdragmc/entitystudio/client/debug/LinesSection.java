package com.lowdragmc.entitystudio.client.debug;

import com.lowdragmc.entitystudio.runtime.debug.DebugLine;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>A debugger's {@link ComponentDebugger#describe lines}, as a section</b> — what a debugger that does
 * not build a UI of its own shows in the window, so the window and {@code F3 + E} say the same thing.
 */
public final class LinesSection<C> implements DebugSection {

    /** One line's height. */
    public static final int ROW_HEIGHT = DebugLinesView.ROW_HEIGHT;

    @Nullable
    private final ComponentDebugger<C> debugger;
    @Nullable
    private final DebugContext<C> context;
    private final DebugLinesView rows = new DebugLinesView();

    /**
     * The lines {@code debugger} describes — public, so a debugger with a section of its own can put its
     * text in it too rather than formatting it twice.
     */
    public LinesSection(@Nullable ComponentDebugger<C> debugger, @Nullable DebugContext<C> context) {
        this.debugger = debugger;
        this.context = context;
    }

    /** A section that only says why it is not the one that should be here. */
    public static LinesSection<Object> failed(String why) {
        LinesSection<Object> section = new LinesSection<>(null, null);
        section.rows.show(List.of(new DebugLine("  " + why, DebugLine.BAD)));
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
        rows.show(lines);
    }

    @Override
    public boolean retarget() {
        // nothing of its own to carry over — the next update reads the new body
        return true;
    }

    /** The text it shows, one line to a line — for a test. */
    public String textForTests() {
        return rows.text();
    }
}
