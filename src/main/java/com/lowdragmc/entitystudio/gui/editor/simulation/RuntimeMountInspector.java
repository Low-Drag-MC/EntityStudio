package com.lowdragmc.entitystudio.gui.editor.simulation;

import com.lowdragmc.entitystudio.client.debug.DebugHierarchyNode;
import com.lowdragmc.entitystudio.client.simulation.ClientSimulation;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationState;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.IConfigurableHistory;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

/**
 * The Inspector on a mount of a body (doc 63 §11.19): which prefab it wears there, and how — the how changed here, on the
 * server (§11.24), on a body of the sandbox or the player themselves.
 */
public final class RuntimeMountInspector implements IConfigurable {

    /** How long a change asked for is shown before the copy here says it was made: the server may refuse it. */
    private static final long ASKED_MILLIS = 2000;

    private final DebugHierarchyNode row;
    private final ESMount mount;
    /** The flags last asked of the server, shown until the copy here has them; -1 for none. */
    private int asked = -1;

    private long askedAt;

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
        whereRow.setLabel(Component.translatable("es.simulation.inspector.mount", mount.id()));
        whereRow.inlineContainer.setDisplay(false);
        whereRow.setTips(Component.translatable("es.simulation.inspector.mount.tips"));
        whereRow.setId("es_runtime_mount_where");
        var prefabRow = new Configurator();
        prefabRow.setLabel(Component.translatable(
                "es.simulation.inspector.mount.prefab", mount.prefab().toString()));
        prefabRow.inlineContainer.setDisplay(false);
        prefabRow.setId("es_runtime_mount_prefab");
        father.addConfigurators(whereRow, prefabRow);
        for (Configurator worn : MountDialog.wornRows(this::flags, this::ask, this::editable, "es_runtime_mount_")) {
            father.addConfigurators(worn);
        }
    }

    /** As the copy here wears it now, or as last asked while the server has not said. */
    private int flags() {
        ESMount now = worn();
        int live = now == null ? mount.flags() : now.flags();
        if (asked >= 0 && (asked == live || System.currentTimeMillis() - askedAt > ASKED_MILLIS)) {
            asked = -1;
        }
        return asked >= 0 ? asked : live;
    }

    private void ask(int flags) {
        Entity body = row.resolveEntity();
        ESMount now = worn();
        if (body == null || now == null) {
            return;
        }
        asked = flags;
        askedAt = System.currentTimeMillis();
        ClientSimulation.requestMount(body.getId(), new ESMount(now.id(), now.prefab(), flags));
    }

    /** While simulating, on a body of the sandbox or the player themselves — what the server takes. */
    private boolean editable() {
        Entity body = row.resolveEntity();
        return body != null
                && worn() != null
                && SimulationState.active()
                && ClientSimulation.canRequest()
                && (!(body instanceof Player) || body == Minecraft.getInstance().player);
    }

    @Nullable
    private ESMount worn() {
        Entity body = row.resolveEntity();
        if (body == null) {
            return null;
        }
        for (ESMount each : IESEntity.of(body).esMounts()) {
            if (each.id().equals(mount.id())) {
                return each;
            }
        }
        return null;
    }

    @Nullable
    @Override
    public IConfigurableHistory createHistoryRecorder() {
        return null;
    }
}
