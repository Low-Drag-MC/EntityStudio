package com.lowdragmc.entitystudio.gui.editor.simulation;

import com.lowdragmc.entitystudio.client.debug.DebugHierarchyNode;
import com.lowdragmc.entitystudio.client.debug.DebugNames;
import com.lowdragmc.entitystudio.client.simulation.ClientSimulation;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.IConfigurableHistory;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import java.util.function.DoubleConsumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * The Inspector on a body of the running world (doc 63 §11.19): where it is, its yaw and its pitch, read off the side the
 * switch shows. ⚠️ Written to the server whichever it is, at once, and this client's copy placed too: a row reads its
 * value back every tick, and one a tick behind what was typed would type over it.
 */
public final class RuntimeEntityInspector implements IConfigurable {

    private final DebugHierarchyNode row;
    private final RuntimeCopy copy;
    private final Entity entity;

    public RuntimeEntityInspector(DebugHierarchyNode row, RuntimeCopy copy, Entity entity) {
        this.row = row;
        this.copy = copy;
        this.entity = entity;
    }

    public DebugHierarchyNode row() {
        return row;
    }

    public RuntimeCopy copy() {
        return copy;
    }

    public Entity entity() {
        return entity;
    }

    /** Still the body: a dying one is, till it is taken out of its level. */
    public boolean isCurrent() {
        return !entity.isRemoved() && (copy == RuntimeCopy.SERVER || row.resolveEntity() == entity);
    }

    @Override
    public String getConfigurableName() {
        return DebugNames.entity(entity);
    }

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        String key = copy == RuntimeCopy.SERVER
                ? "entitystudio.simulation.inspector.server_copy"
                : "entitystudio.simulation.inspector.client_copy";
        var whereRow = new Configurator();
        whereRow.setLabel(Component.translatable(key, DebugNames.entity(entity) + "  #" + entity.getId()));
        whereRow.inlineContainer.setDisplay(false);
        whereRow.setTips(Component.translatable("entitystudio.simulation.inspector.entity.tips"));
        whereRow.setId("es_runtime_entity_where");
        father.addConfigurators(
                whereRow,
                number("x", entity::getX, x -> move(x, entity.getY(), entity.getZ(), yaw(), pitch())),
                number("y", entity::getY, y -> move(entity.getX(), y, entity.getZ(), yaw(), pitch())),
                number("z", entity::getZ, z -> move(entity.getX(), entity.getY(), z, yaw(), pitch())),
                number(
                        "yaw",
                        this::yaw,
                        yaw -> move(entity.getX(), entity.getY(), entity.getZ(), (float) yaw, pitch())),
                number(
                                "pitch",
                                this::pitch,
                                pitch -> move(entity.getX(), entity.getY(), entity.getZ(), yaw(), (float) pitch))
                        .setRange(-90, 90));
    }

    private float yaw() {
        return Simulations.yawOf(entity);
    }

    private float pitch() {
        return Simulations.pitchOf(entity);
    }

    private static NumberConfigurator number(String name, Supplier<Number> read, DoubleConsumer write) {
        var row = new NumberConfigurator(
                "entitystudio.simulation.inspector.entity." + name,
                read,
                value -> write.accept(value.doubleValue()),
                0.0,
                true);
        row.setId("es_runtime_entity_" + name);
        return row;
    }

    /** ⚠️ A body this client predicts is placed here whichever side is shown: the server's frames would not bring it. */
    private void move(double x, double y, double z, float yaw, float pitch) {
        Vec3 at = new Vec3(x, y, z);
        ServerSide.moveBody(entity.getId(), at, yaw, pitch);
        Entity here = copy == RuntimeCopy.CLIENT ? entity : row.resolveEntity();
        if (here != null && (copy == RuntimeCopy.CLIENT || ClientSimulation.drivesItself(here))) {
            Simulations.moveTo(here, at, yaw, pitch);
        }
    }

    @Nullable
    @Override
    public IConfigurableHistory createHistoryRecorder() {
        return null;
    }
}
