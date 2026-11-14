package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.lowdraglib2.configurator.accessors.TypesAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import java.lang.reflect.Field;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * Makes a {@link GameplayTagContainer} field render as {@link GameplayTagContainerConfigurator
 * rows of pickers}.
 *
 * <p>Written in place: the container on the field is mutable and other code may hold it (a requirements sub-object
 * hands out its own), so the existing container's contents are set rather than the object replaced, unless the field
 * holds none yet.
 */
@LDLRegisterClient(name = "es_gameplay_tag_container", registry = "ldlib2:configurator_accessor")
public class GameplayTagContainerAccessor extends TypesAccessor<GameplayTagContainer> {

    public GameplayTagContainerAccessor() {
        super(GameplayTagContainer.class);
    }

    @Override
    public GameplayTagContainer defaultValue(@Nullable Field field, @Nullable Class<?> type) {
        return new GameplayTagContainer();
    }

    @Override
    public Configurator create(
            String name,
            Supplier<GameplayTagContainer> supplier,
            Consumer<GameplayTagContainer> consumer,
            boolean forceUpdate,
            @Nullable Field field,
            @Nullable Object owner) {
        // container to container; the in-place write and the immutable-view fallback live in the row, once
        return GameplayTagContainerConfigurator.of(name, supplier, consumer, forceUpdate);
    }
}
