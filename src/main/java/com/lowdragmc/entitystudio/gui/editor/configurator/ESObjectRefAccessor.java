package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.lowdraglib2.configurator.accessors.TypesAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import java.lang.reflect.Field;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * Makes an {@link ESObjectRef} field render as the "drag a Hierarchy row here" reference row.
 *
 * <p>This one needs something the type cannot supply either: a reference resolves against a tree,
 * and which tree is a property of the component that owns the field. LDLib2 passes the field's
 * owner to the accessor, so the search root is {@code owner.owner().root()} — the object's own
 * prefab root, which is the only tree a reference is ever allowed to name.
 */
@LDLRegisterClient(name = "es_object_ref", registry = "ldlib2:configurator_accessor")
public class ESObjectRefAccessor extends TypesAccessor<ESObjectRef> {

    public ESObjectRefAccessor() {
        super(ESObjectRef.class);
    }

    @Override
    public ESObjectRef defaultValue(@Nullable Field field, @Nullable Class<?> type) {
        return new ESObjectRef();
    }

    @Override
    public Configurator create(
            String name,
            Supplier<ESObjectRef> supplier,
            Consumer<ESObjectRef> consumer,
            boolean forceUpdate,
            @Nullable Field field,
            @Nullable Object owner) {
        Supplier<ESObject> root = () -> owner instanceof ESComponent component && component.owner() != null
                ? component.owner().root()
                : null;
        return InspectorFields.objectRef(
                name,
                () -> supplier.get() == null ? new ESObjectRef() : supplier.get(),
                object -> consumer.accept(new ESObjectRef(object)),
                root);
    }
}
