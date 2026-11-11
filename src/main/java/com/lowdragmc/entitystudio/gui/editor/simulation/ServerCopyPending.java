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

/** The Inspector waiting for the server's copy of an object, or told the server has no such object. */
public final class ServerCopyPending implements IConfigurable {

    private final DebugHierarchyNode row;
    private final ObjectAddress address;
    /** The component to open the copy at once it comes. */
    @Nullable
    private final UUID revealed;
    private final boolean gone;

    public ServerCopyPending(DebugHierarchyNode row, ObjectAddress address, @Nullable UUID revealed, boolean gone) {
        this.row = row;
        this.address = address;
        this.revealed = revealed;
        this.gone = gone;
    }

    public DebugHierarchyNode row() {
        return row;
    }

    public ObjectAddress address() {
        return address;
    }

    @Nullable
    public UUID revealed() {
        return revealed;
    }

    public boolean gone() {
        return gone;
    }

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        var note = new Configurator();
        note.setLabel(Component.translatable(gone ? "entitystudio.simulation.inspector.server_gone"
                : "entitystudio.simulation.inspector.server_waiting"));
        note.setId("es_runtime_inspector_pending");
        father.addConfigurators(note);
    }

    @Nullable
    @Override
    public IConfigurableHistory createHistoryRecorder() {
        return null;
    }
}
