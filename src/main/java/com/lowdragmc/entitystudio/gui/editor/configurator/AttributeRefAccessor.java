package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.lowdraglib2.configurator.accessors.TypesAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import java.lang.reflect.Field;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * Makes an {@link AttributeRef} field render as the attribute picker — the one an effect's modifier and a script's attribute
 * pin use ({@link AttributeConfigurator}), Unreal's {@code FGameplayAttribute} property row: every attribute the editor's
 * library declares, searchable; none is a legal answer, as an empty reference reads nothing.
 */
@LDLRegisterClient(name = "es_attribute_ref", registry = "ldlib2:configurator_accessor")
public class AttributeRefAccessor extends TypesAccessor<AttributeRef> {

    public AttributeRefAccessor() {
        super(AttributeRef.class);
    }

    @Override
    public AttributeRef defaultValue(@Nullable Field field, @Nullable Class<?> type) {
        return AttributeRef.EMPTY;
    }

    @Override
    public Configurator create(
            String name,
            Supplier<AttributeRef> supplier,
            Consumer<AttributeRef> consumer,
            boolean forceUpdate,
            @Nullable Field field,
            @Nullable Object owner) {
        return new AttributeConfigurator(
                name,
                () -> {
                    AttributeRef value = supplier.get();
                    return value == null ? "" : value.id();
                },
                id -> consumer.accept(AttributeRef.of(id)),
                forceUpdate,
                true);
    }
}
