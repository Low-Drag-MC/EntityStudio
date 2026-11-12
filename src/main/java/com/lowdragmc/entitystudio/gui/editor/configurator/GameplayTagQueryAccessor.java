package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.lowdraglib2.configurator.accessors.TypesAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import java.lang.reflect.Field;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/** Makes a {@link GameplayTagQuery} field render as the {@link GameplayTagQueryConfigurator validated text row}. */
@LDLRegisterClient(name = "es_gameplay_tag_query", registry = "ldlib2:configurator_accessor")
public class GameplayTagQueryAccessor extends TypesAccessor<GameplayTagQuery> {

    public GameplayTagQueryAccessor() {
        super(GameplayTagQuery.class);
    }

    @Override
    public GameplayTagQuery defaultValue(@Nullable Field field, @Nullable Class<?> type) {
        return GameplayTagQuery.EMPTY;
    }

    @Override
    public Configurator create(
            String name,
            Supplier<GameplayTagQuery> supplier,
            Consumer<GameplayTagQuery> consumer,
            boolean forceUpdate,
            @Nullable Field field,
            @Nullable Object owner) {
        return new GameplayTagQueryConfigurator(
                name,
                () -> supplier.get() == null ? "" : supplier.get().write(),
                text -> consumer.accept(GameplayTagQuery.parse(text)),
                forceUpdate);
    }
}
