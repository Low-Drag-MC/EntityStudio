package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.core.collision.ChannelName;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.lowdraglib2.configurator.accessors.TypesAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * Makes a {@link ChannelName} field render as a dropdown of the registered collision channels — the companion of
 * {@link BoneNameAccessor}, and the reason {@code ChannelName} is a type rather than a {@code String}.
 *
 * <p>Built at draw time, not once: channels are a registry a third party adds to.
 *
 * <p>A value nothing registered is kept as a candidate of its own. Otherwise the selector would have no entry matching
 * the field and would write its first entry back the moment the row was drawn, silently retyping an asset's channel
 * because the mod that defined it is not installed.
 */
@LDLRegisterClient(name = "es_channel_name", registry = "ldlib2:configurator_accessor")
public class ChannelNameAccessor extends TypesAccessor<ChannelName> {

    public ChannelNameAccessor() {
        super(ChannelName.class);
    }

    /**
     * Never {@link ChannelName#EMPTY}: an unregistered name's bit is 0 ({@code CollisionChannels.bit}), and a volume on
     * channel 0 matches nothing and is matched by nothing, yet looks exactly like one that works. So a real channel,
     * the one the framework itself names: "can be hit" is at least visible when it is wrong, where a dead volume never
     * is.
     */
    @Override
    public ChannelName defaultValue(@Nullable Field field, @Nullable Class<?> type) {
        return ChannelName.of(CollisionChannels.HURT_ID);
    }

    @Override
    public Configurator create(
            String name,
            Supplier<ChannelName> supplier,
            Consumer<ChannelName> consumer,
            boolean forceUpdate,
            @Nullable Field field,
            @Nullable Object owner) {
        ChannelName current = supplier.get();
        String id = current == null ? "" : current.id();
        List<String> candidates = new ArrayList<>(CollisionChannels.ids());
        // an empty or unregistered value is offered as a row of its own while the field holds it: the selector must
        // have an entry matching the field. Showing the first registered channel instead described a dead (EMPTY)
        // volume as a live one, which sends the author looking at the sweep
        if (!candidates.contains(id)) {
            candidates.add(id);
        }
        return new SelectorConfigurator<>(
                name,
                () -> {
                    ChannelName value = supplier.get();
                    return value == null ? id : value.id();
                },
                chosen -> consumer.accept(ChannelName.of(chosen)),
                id,
                forceUpdate,
                candidates,
                ChannelNameAccessor::label);
    }

    /** An empty id has no name to draw, and a blank row would read as a missing control. */
    private static String label(String channel) {
        return channel.isEmpty() ? "es.collision.channel.none" : channel;
    }
}
