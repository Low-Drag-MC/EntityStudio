package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentRefType;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.lowdraglib2.configurator.accessors.TypesAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import java.lang.reflect.Field;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * Makes an {@link ESComponentRef} field render as the "drag a component here" reference row — the
 * companion of {@link ESObjectRefAccessor}, so a component that wants to point at another
 * component (not merely its object) declares a field and gets the row. Which kind it takes comes off the field's
 * {@link ESComponentRefType}.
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
    public Configurator create(
            String name,
            Supplier<ESComponentRef> supplier,
            Consumer<ESComponentRef> consumer,
            boolean forceUpdate,
            @Nullable Field field,
            @Nullable Object owner) {
        Supplier<ESObject> root = () -> owner instanceof ESComponent component && component.owner() != null
                ? component.owner().root()
                : null;
        Supplier<ESComponentRef> getter = () -> supplier.get() == null ? new ESComponentRef() : supplier.get();
        Consumer<ESComponent> setter = component -> consumer.accept(new ESComponentRef(component));
        ESComponentRefType kind = field == null ? null : field.getAnnotation(ESComponentRefType.class);
        return kind == null
                ? InspectorFields.componentRef(name, getter, setter, root)
                : InspectorFields.componentRef(name, List.of(kind.value()), getter, setter, root);
    }
}
