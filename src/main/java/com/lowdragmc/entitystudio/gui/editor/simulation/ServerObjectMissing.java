package com.lowdragmc.entitystudio.gui.editor.simulation;

import com.lowdragmc.entitystudio.client.debug.DebugHierarchyNode;
import com.lowdragmc.entitystudio.runtime.debug.ObjectAddress;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.IConfigurableHistory;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * The Inspector's server view on something the server does not have, looked for again until it does.
 *
 * @param address the object's; null for a body's row
 */
public record ServerObjectMissing(DebugHierarchyNode row, @Nullable ObjectAddress address, @Nullable UUID revealed)
        implements IConfigurable {

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        var note = new Configurator();
        note.setLabel(Component.translatable("entitystudio.simulation.inspector.server_gone"));
        note.setId("es_runtime_inspector_missing");
        father.addConfigurators(note);
    }

    @Nullable
    @Override
    public IConfigurableHistory createHistoryRecorder() {
        return null;
    }
}
