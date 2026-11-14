package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.lowdraglib2.configurator.accessors.TypesAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import java.lang.reflect.Field;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * Makes a {@link GameplayTag} field render as the {@link GameplayTagConfigurator picker} — the
 * companion of {@link ChannelNameAccessor}, and the reason a tag is a type on a field rather than
 * a {@code String}: every field that names a tag gets the picker, and none builds its own row.
 *
 * <p>A name that does not parse is refused ({@link GameplayTag#tryOf} gives null) and the field keeps its value; the
 * picker only offers well-formed names, so that path is a hand-edited file's.
 */
@LDLRegisterClient(name = "es_gameplay_tag", registry = "ldlib2:configurator_accessor")
public class GameplayTagAccessor extends TypesAccessor<GameplayTag> {

    public GameplayTagAccessor() {
        super(GameplayTag.class);
    }

    @Override
    public GameplayTag defaultValue(@Nullable Field field, @Nullable Class<?> type) {
        return GameplayTag.NONE;
    }

    @Override
    public Configurator create(
            String name,
            Supplier<GameplayTag> supplier,
            Consumer<GameplayTag> consumer,
            boolean forceUpdate,
            @Nullable Field field,
            @Nullable Object owner) {
        return new GameplayTagConfigurator(
                name,
                () -> supplier.get() == null ? "" : supplier.get().name(),
                value -> {
                    GameplayTag tag = GameplayTag.tryOf(value);
                    if (tag != null) {
                        consumer.accept(tag);
                    }
                },
                forceUpdate);
    }
}
