package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.lowdraglib2.configurator.accessors.TypesAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Makes an {@link ESComponentRef} field render as the "drag a component here" reference row — the
 * companion of {@link ESObjectRefAccessor}, so a component that wants to point at another
 * component (not merely its object) declares a field and gets the row.
 */
@LDLRegisterClient(name = "es_component_ref", registry = "ldlib2:configurator_accessor")
public class ESComponentRefAccessor extends TypesAccessor<ESComponentRef> {

    public ESComponentRefAccessor() {
        super(ESComponentRef.class);
    }

    @Override
    public ESComponentRef defaultValue(@Nullable Field field, @Nullable Class<?> type) {
        return new ESComponentRef();
    }

    @Override
    public Configurator create(String name, Supplier<ESComponentRef> supplier, Consumer<ESComponentRef> consumer,
                               boolean forceUpdate, @Nullable Field field, @Nullable Object owner) {
        Supplier<ESObject> root = () -> owner instanceof ESComponent component && component.owner() != null
                ? component.owner().root()
                : null;
        return InspectorFields.componentRef(name,
                () -> supplier.get() == null ? new ESComponentRef() : supplier.get(),
                component -> consumer.accept(new ESComponentRef(component)),
                root);
    }
}
