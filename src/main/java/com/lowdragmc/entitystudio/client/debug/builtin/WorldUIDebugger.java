package com.lowdragmc.entitystudio.client.debug.builtin;

import com.lowdragmc.entitystudio.client.debug.ComponentDebugger;
import com.lowdragmc.entitystudio.client.debug.DebugContext;
import com.lowdragmc.entitystudio.client.debug.DebugSection;
import com.lowdragmc.entitystudio.client.prefab.WorldUIs;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;

/**
 * A World UI's section: LDLib2's UI debugger on its interface ({@link InterfaceDebugSection}), outlining on its picture
 * in the world. Nothing for {@code F3 + E}.
 */
public final class WorldUIDebugger implements ComponentDebugger<WorldUIComponent> {

    public static final WorldUIDebugger INSTANCE = new WorldUIDebugger();

    private WorldUIDebugger() {}

    @Override
    public String titleKey() {
        return "es.debugger.section.world_ui";
    }

    @Override
    public DebugSection createSection(DebugContext<WorldUIComponent> context) {
        return new InterfaceDebugSection(() -> {
            WorldUIComponent component = context.local();
            return component == null ? null : WorldUIs.liveInterface(component);
        });
    }
}
