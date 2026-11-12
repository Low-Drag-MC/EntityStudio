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

    /**
     * ⚠️ <b>Never {@link ChannelName#EMPTY}.</b> An unregistered name's bit is 0
     * ({@code CollisionChannels.bit}), and a volume on channel 0 matches nothing and is matched by
     * nothing — it is a volume that does not exist, and it looks exactly like one that does. This is
     * asked when something needs a value and has none, so the answer has to be a real channel; the one
     * the framework itself names is the least surprising, and "can be hit" is at least <i>visible</i>
     * when it is wrong, where a dead volume never is.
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
        // ⚠️⚠️ An empty channel is offered as a row of its own for exactly as long as the field holds
        // one, for the same reason an unregistered name is: the selector must have an entry matching the
        // field. The earlier version answered with the first registered channel instead, so the row read
        // "es:attack" over a field that was EMPTY — the class's own warning inverted. A dead volume that
        // the Inspector describes as a live one is the worst of the three states, because the author's
        // next move is to go looking at the sweep.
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
        return channel.isEmpty() ? "<none>" : channel;
    }
}
