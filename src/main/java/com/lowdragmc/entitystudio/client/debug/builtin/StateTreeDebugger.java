package com.lowdragmc.entitystudio.client.debug.builtin;

import com.lowdragmc.entitystudio.client.debug.ComponentDebugger;
import com.lowdragmc.entitystudio.client.debug.DebugContext;
import com.lowdragmc.entitystudio.client.debug.DebugLine;
import com.lowdragmc.entitystudio.client.debug.DebugSection;
import com.lowdragmc.entitystudio.client.debug.statetree.StateTreeDebugSection;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponent;

import java.util.List;

/**
 * <b>A state tree's section</b> (doc 55) — Unreal's StateTree debugger: the tree in its editor, read only and lit by the run,
 * its timeline and what each tick did, its breakpoints ({@link StateTreeDebugSection}).
 *
 * <p>⚠️ Nothing on {@code F3 + E}: the user's ruling (doc 52 §2.2 #5) — a player rarely carries a tree, and the overlay is
 * about the body under the crosshair; the window is where a tree is debugged.
 */
public final class StateTreeDebugger implements ComponentDebugger<StateTreeComponent> {

    public static final StateTreeDebugger INSTANCE = new StateTreeDebugger();

    private StateTreeDebugger() {
    }

    @Override
    public String titleKey() {
        return "es.debugger.section.state_tree";
    }

    @Override
    public void describeBrief(DebugContext<StateTreeComponent> context, List<DebugLine> into) {
    }

    @Override
    public DebugSection createSection(DebugContext<StateTreeComponent> context) {
        return new StateTreeDebugSection(context);
    }
}
