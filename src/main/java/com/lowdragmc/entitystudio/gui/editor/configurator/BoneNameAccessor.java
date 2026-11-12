package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.lowdraglib2.configurator.accessors.TypesAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import java.lang.reflect.Field;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * Makes a {@link BoneName} field render as a {@link BoneNameConfigurator} — a text box that takes
 * a bone dragged off a skeleton tree — the companion of {@link ESObjectRefAccessor}, and the reason
 * {@code BoneName} is a type rather than a {@code String}.
 */
@LDLRegisterClient(name = "es_bone_name", registry = "ldlib2:configurator_accessor")
public class BoneNameAccessor extends TypesAccessor<BoneName> {

    public BoneNameAccessor() {
        super(BoneName.class);
    }

    @Override
    public BoneName defaultValue(@Nullable Field field, @Nullable Class<?> type) {
        return BoneName.EMPTY;
    }

    @Override
    public Configurator create(
            String name,
            Supplier<BoneName> supplier,
            Consumer<BoneName> consumer,
            boolean forceUpdate,
            @Nullable Field field,
            @Nullable Object owner) {
        return new BoneNameConfigurator(
                name,
                () -> supplier.get() == null ? "" : supplier.get().name(),
                value -> consumer.accept(BoneName.of(value)),
                forceUpdate);
    }
}
