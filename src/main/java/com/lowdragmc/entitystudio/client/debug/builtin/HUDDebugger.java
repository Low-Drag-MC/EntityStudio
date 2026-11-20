package com.lowdragmc.entitystudio.client.debug.builtin;

import com.lowdragmc.entitystudio.client.debug.ComponentDebugger;
import com.lowdragmc.entitystudio.client.debug.DebugContext;
import com.lowdragmc.entitystudio.client.debug.DebugSection;
import com.lowdragmc.entitystudio.client.prefab.HUDs;
import com.lowdragmc.entitystudio.runtime.prefab.HUDComponent;

/** A HUD's section: LDLib2's UI debugger on its interface ({@link InterfaceDebugSection}). Nothing for {@code F3 + E}. */
public final class HUDDebugger implements ComponentDebugger<HUDComponent> {

    public static final HUDDebugger INSTANCE = new HUDDebugger();

    private HUDDebugger() {}

    @Override
    public String titleKey() {
        return "es.debugger.section.hud";
    }

    @Override
    public DebugSection createSection(DebugContext<HUDComponent> context) {
        return new InterfaceDebugSection(() -> {
            HUDComponent component = context.local();
            return component == null ? null : HUDs.liveInterface(component);
        });
    }
}
