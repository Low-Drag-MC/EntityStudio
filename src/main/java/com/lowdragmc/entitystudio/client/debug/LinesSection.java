package com.lowdragmc.entitystudio.client.debug;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>A debugger's {@link ComponentDebugger#describe lines}, as a section</b> — what a debugger that does
 * not build a UI of its own shows in the window, so the window and {@code F3 + E} say the same thing.
 */
public final class LinesSection<C> implements DebugSection {

    /** Null only in a {@link #failed} section, which has nothing to describe. */
    @Nullable
    private final ComponentDebugger<C> debugger;
    @Nullable
    private final DebugContext<C> context;
    private final DebugLinesView rows = new DebugLinesView();

    /**
     * The lines {@code debugger} describes — public, so a debugger with a section of its own can put its
     * text in it too rather than formatting it twice.
     */
    public LinesSection(ComponentDebugger<C> debugger, DebugContext<C> context) {
        this.debugger = debugger;
        this.context = context;
    }

    private LinesSection() {
        this.debugger = null;
        this.context = null;
    }

    /** A section that only says why it is not the one that should be here. */
    public static LinesSection<Object> failed(String why) {
        LinesSection<Object> section = new LinesSection<>();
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
