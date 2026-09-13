package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.core.collision.ChannelName;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.lowdraglib2.configurator.accessors.TypesAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Makes a {@link ChannelName} field render as a dropdown of the <b>registered</b> collision
 * channels — the companion of {@link BoneNameAccessor}, and the reason {@code ChannelName} is a type
 * rather than a {@code String} (see there for the report).
 *
 * <p>⚠️ Built at draw time, not once: channels are a registry a third party adds to, so the list is
 * whatever is registered when the row appears.
 *
 * <p>⚠️⚠️ A value nothing registered is <b>kept as a candidate of its own</b> rather than dropped.
 * Without that the selector would have no entry matching the field and would write its first entry
 * back the moment the row was drawn — an editor silently retyping an asset's channel because the mod
 * that defined it is not installed. It is shown, it can be chosen again, and it stays in the file.
 */
@LDLRegisterClient(name = "es_channel_name", registry = "ldlib2:configurator_accessor")
public class ChannelNameAccessor extends TypesAccessor<ChannelName> {

    public ChannelNameAccessor() {
        super(ChannelName.class);
    }

    @Override
    public ChannelName defaultValue(@Nullable Field field, @Nullable Class<?> type) {
        return ChannelName.EMPTY;
    }

    @Override
    public Configurator create(String name, Supplier<ChannelName> supplier, Consumer<ChannelName> consumer,
                               boolean forceUpdate, @Nullable Field field, @Nullable Object owner) {
        ChannelName current = supplier.get();
        String id = current == null ? "" : current.id();
        List<String> candidates = new ArrayList<>(CollisionChannels.ids());
        if (!id.isEmpty() && !candidates.contains(id)) {
            candidates.add(id);
        }
        String fallback = candidates.isEmpty() ? "" : candidates.getFirst();
        return new SelectorConfigurator<>(name,
                () -> {
                    ChannelName value = supplier.get();
                    return value == null || value.id().isEmpty() ? fallback : value.id();
                },
                chosen -> consumer.accept(ChannelName.of(chosen)),
                fallback, forceUpdate, candidates, channel -> channel);
    }
}
