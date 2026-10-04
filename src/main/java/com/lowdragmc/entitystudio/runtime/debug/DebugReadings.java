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
 * <b>Everything the server read off one component, at one moment</b> — a reading from each
 * {@link ComponentReading} that applies to it and had something to say, base class first.
 *
 * <p>One of these per component per push, rather than one message per reading: a component's
 * sections are drawn one above the other, and two of them from two different ticks would be a picture
 * of a moment that never happened.
 *
 * @param address  which component
 * @param found    whether the server found it at all. {@code false} is its own answer — "there is no
 *                 such component over there" — and not the same as "nothing to say about it"
 * @param readings reading id → that reading; one that found nothing is absent
 */
public record DebugReadings(ComponentAddress address, boolean found, Map<String, Object> readings) {

    public DebugReadings {
        readings = Collections.unmodifiableMap(new LinkedHashMap<>(readings));
    }

    /** What the server says about an address it could not resolve. */
    public static DebugReadings notFound(ComponentAddress address) {
        return new DebugReadings(address, false, Map.of());
    }

    /** One reading, or null when the server had nothing of that kind to say. */
    @Nullable
    @SuppressWarnings("unchecked")
    public <R> R get(ComponentReading<?, R> reading) {
        return (R) readings.get(reading.id());
    }

    /**
     * ⚠️ <b>Each reading is length-prefixed</b>, so one this end has not registered is skipped rather
     * than fatal. Without the length there is no way past a reading nobody here can decode, and a
     * payload that fails to decode is not a blank panel — it is the connection dropped, for a debugging
     * aid.
     */
    public static final StreamCodec<RegistryFriendlyByteBuf, DebugReadings> STREAM_CODEC =
            StreamCodec.of(DebugReadings::write, DebugReadings::read);

    private static void write(RegistryFriendlyByteBuf buffer, DebugReadings value) {
        List<Map.Entry<String, Object>> known = new ArrayList<>(value.readings().size());
        for (Map.Entry<String, Object> entry : value.readings().entrySet()) {
            if (ComponentReadings.byId(entry.getKey()) != null) {
                known.add(entry);
            }
        }
        ComponentAddress.STREAM_CODEC.encode(buffer, value.address());
        buffer.writeBoolean(value.found());
        buffer.writeVarInt(known.size());
        for (Map.Entry<String, Object> entry : known) {
            RegistryFriendlyByteBuf body = new RegistryFriendlyByteBuf(Unpooled.buffer(),
                    buffer.registryAccess());
            try {
                encode(ComponentReadings.byId(entry.getKey()), body, entry.getValue());
                buffer.writeUtf(entry.getKey());
                buffer.writeVarInt(body.readableBytes());
                buffer.writeBytes(body);
            } finally {
                body.release();
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static <R> void encode(ComponentReading<?, R> reading, RegistryFriendlyByteBuf into, Object value) {
        reading.codec().encode(into, (R) value);
    }

    private static DebugReadings read(RegistryFriendlyByteBuf buffer) {
        ComponentAddress address = ComponentAddress.STREAM_CODEC.decode(buffer);
        boolean found = buffer.readBoolean();
        int count = buffer.readVarInt();
        Map<String, Object> readings = new LinkedHashMap<>();
        for (int i = 0; i < count; i++) {
            String id = buffer.readUtf();
            ByteBuf bytes = buffer.readSlice(buffer.readVarInt());
            ComponentReading<?, ?> reading = ComponentReadings.byId(id);
            if (reading == null) {
                WarnOnce.warn("debug-unknown-reading-" + id,
                        "the server sent a debugger reading of '{}', which nothing here registered — skipped", id);
                continue;
            }
            try {
                readings.put(id, reading.codec().decode(new RegistryFriendlyByteBuf(bytes,
                        buffer.registryAccess())));
            } catch (RuntimeException e) {
                // one reading's mistake costs that section, not the others and not the connection
                WarnOnce.warn("debug-decode-" + id, "could not decode the debugger's '{}' reading: {}", id, e);
            }
        }
        return new DebugReadings(address, found, readings);
    }
}
