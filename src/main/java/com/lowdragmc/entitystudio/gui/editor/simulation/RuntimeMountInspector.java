package com.lowdragmc.entitystudio.gui.editor.simulation;

import com.lowdragmc.entitystudio.client.debug.DebugHierarchyNode;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.IConfigurableHistory;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/** The Inspector on a mount of a body (doc 63 §11.19): which prefab it wears there, and how. Read only. */
public final class RuntimeMountInspector implements IConfigurable {

    private final DebugHierarchyNode row;
    private final ESMount mount;

    public RuntimeMountInspector(DebugHierarchyNode row, ESMount mount) {
        this.row = row;
        this.mount = mount;
    }

    public DebugHierarchyNode row() {
        return row;
    }

    public ESMount mount() {
        return mount;
    }

    @Override
    public String getConfigurableName() {
        return mount.id();
    }

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        var whereRow = new Configurator();
        whereRow.setLabel(Component.translatable("entitystudio.simulation.inspector.mount", mount.id()));
        whereRow.inlineContainer.setDisplay(false);
        whereRow.setTips(Component.translatable("entitystudio.simulation.inspector.mount.tips"));
        whereRow.setId("es_runtime_mount_where");
        var prefabRow = new Configurator();
        prefabRow.setLabel(Component.translatable(
                "entitystudio.simulation.inspector.mount.prefab", mount.prefab().toString()));
        prefabRow.inlineContainer.setDisplay(false);
        prefabRow.setId("es_runtime_mount_prefab");
        father.addConfigurators(
                whereRow,
                prefabRow,
                flag("control", ESMountFlags.CONTROL),
                flag("hide_host_render", ESMountFlags.HIDE_HOST_RENDER),
                flag("hide_self_render", ESMountFlags.HIDE_SELF_RENDER),
                flag("fit_host", ESMountFlags.FIT_HOST));
    }

    private BooleanConfigurator flag(String name, int bit) {
        var row = new BooleanConfigurator(
                "entitystudio.simulation.inspector.mount." + name,
                () -> (mount.flags() & bit) != 0,
                on -> {},
                false,
                false);
        row.inlineContainer.setActive(false);
        row.setId("es_runtime_mount_" + name);
        return row;
    }

    @Nullable
    @Override
    public IConfigurableHistory createHistoryRecorder() {
        return null;
    }
}
