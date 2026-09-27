package com.lowdragmc.entitystudio.runtime.debug;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * <b>Everything the server said about one body, at one moment</b> — a reading from each
 * {@link DebugCategory} that had something to say, in registration order.
 *
 * <p>One of these per watched body per push, rather than one message per category: the surfaces draw
 * a body's categories side by side, and two of them from two different ticks would be a picture of a
 * moment that never happened.
 *
 * @param entityId which body, so a client can match it to what it is looking at
 * @param readings category id → that category's reading; a category that found nothing is absent
 */
public record DebugReading(int entityId, Map<String, Object> readings) {

    public DebugReading {
        readings = Collections.unmodifiableMap(new LinkedHashMap<>(readings));
    }

    /** One category's reading, or null when the server found nothing of that kind on the body. */
    @Nullable
    @SuppressWarnings("unchecked")
    public <R> R get(DebugCategory<R> category) {
        return (R) readings.get(category.id());
    }

    /**
     * ⚠️ <b>Each reading is length-prefixed</b>, so a category one end has not registered is skipped
     * rather than fatal. Without the length there is no way past a reading nobody here can decode,
     * and a payload that fails to decode is not a blank panel — it is the connection dropped, for a
     * debugging aid.
     */
    public static final StreamCodec<RegistryFriendlyByteBuf, DebugReading> STREAM_CODEC =
            StreamCodec.of(DebugReading::write, DebugReading::read);

    private static void write(RegistryFriendlyByteBuf buffer, DebugReading value) {
        List<Map.Entry<String, Object>> known = new ArrayList<>(value.readings().size());
        for (Map.Entry<String, Object> entry : value.readings().entrySet()) {
            if (DebugCategories.byId(entry.getKey()) != null) {
                known.add(entry);
            }
        }
        buffer.writeVarInt(value.entityId());
        buffer.writeVarInt(known.size());
        for (Map.Entry<String, Object> entry : known) {
            RegistryFriendlyByteBuf body = new RegistryFriendlyByteBuf(Unpooled.buffer(),
                    buffer.registryAccess());
            try {
                encode(DebugCategories.byId(entry.getKey()), body, entry.getValue());
                buffer.writeUtf(entry.getKey());
                buffer.writeVarInt(body.readableBytes());
                buffer.writeBytes(body);
            } finally {
                body.release();
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static <R> void encode(DebugCategory<R> category, RegistryFriendlyByteBuf into, Object reading) {
        category.codec().encode(into, (R) reading);
    }

    private static DebugReading read(RegistryFriendlyByteBuf buffer) {
        int entityId = buffer.readVarInt();
        int count = buffer.readVarInt();
        Map<String, Object> readings = new LinkedHashMap<>();
        for (int i = 0; i < count; i++) {
            String id = buffer.readUtf();
            ByteBuf bytes = buffer.readSlice(buffer.readVarInt());
            DebugCategory<?> category = DebugCategories.byId(id);
            if (category == null) {
                WarnOnce.warn("debug-unknown-category-" + id,
                        "the server sent a debugger reading of '{}', which nothing here registered — skipped", id);
                continue;
            }
            try {
                readings.put(id, category.codec().decode(new RegistryFriendlyByteBuf(bytes,
                        buffer.registryAccess())));
            } catch (RuntimeException e) {
                // one category's mistake costs that category's panel, not the others' and not the
                // connection
                WarnOnce.warn("debug-decode-" + id, "could not decode the debugger's '{}' reading: {}", id, e);
            }
        }
        return new DebugReading(entityId, readings);
    }
}
