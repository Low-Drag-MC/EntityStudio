package com.lowdragmc.entitystudio.runtime.sequence;

import com.lowdragmc.entitystudio.EntityStudio;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

/**
 * A server telling the clients near a playback about it (doc 69 §4.4): that it began, where it is whenever that is not
 * where a client would have got to by itself, and that it is over. The time, never what the tracks did with it.
 */
public final class SequencePayloads {

    private SequencePayloads() {}

    /**
     * @param binding the slot
     * @param entity  the network id of the entity it stands for
     */
    public record Bound(UUID binding, int entity) {}

    /**
     * @param id       the playback, as both sides name it from here on
     * @param ref      the sequence, as the library names it; empty for one sent whole
     * @param inline   the sequence itself, when it has no name a client could look it up by
     * @param viewer   whether the receiving player looks through its cameras
     * @param bindings who the slots filled on the server stand for
     */
    public record Start(
            int id,
            String ref,
            @Nullable CompoundTag inline,
            Vec3 origin,
            Quaternionf rotation,
            float time,
            float rate,
            boolean paused,
            boolean viewer,
            float approach,
            int seeks,
            List<Bound> bindings)
            implements CustomPacketPayload {

        public static final Type<Start> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "sequence_start"));

        public static final StreamCodec<FriendlyByteBuf, Start> STREAM_CODEC =
                StreamCodec.of(Start::write, Start::read);

        private static void write(FriendlyByteBuf buffer, Start start) {
            buffer.writeVarInt(start.id);
            buffer.writeUtf(start.ref);
            buffer.writeNbt(start.inline);
            buffer.writeVec3(start.origin);
            buffer.writeQuaternion(start.rotation);
            buffer.writeFloat(start.time);
            buffer.writeFloat(start.rate);
            buffer.writeBoolean(start.paused);
            buffer.writeBoolean(start.viewer);
            buffer.writeFloat(start.approach);
            buffer.writeVarInt(start.seeks);
            buffer.writeVarInt(start.bindings.size());
            for (Bound bound : start.bindings) {
                buffer.writeUUID(bound.binding);
                buffer.writeVarInt(bound.entity);
            }
        }

        private static Start read(FriendlyByteBuf buffer) {
            int id = buffer.readVarInt();
            String ref = buffer.readUtf();
            CompoundTag inline = buffer.readNbt();
            Vec3 origin = buffer.readVec3();
            Quaternionf rotation = buffer.readQuaternion();
            float time = buffer.readFloat();
            float rate = buffer.readFloat();
            boolean paused = buffer.readBoolean();
            boolean viewer = buffer.readBoolean();
            float approach = buffer.readFloat();
            int seeks = buffer.readVarInt();
            int count = buffer.readVarInt();
            List<Bound> bindings = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                bindings.add(new Bound(buffer.readUUID(), buffer.readVarInt()));
            }
            return new Start(id, ref, inline, origin, rotation, time, rate, paused, viewer, approach, seeks, bindings);
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Where the server's playback is now: sent when it was paused, resumed, moved or changed speed. */
    public record State(int id, float time, float rate, boolean paused, int seeks) implements CustomPacketPayload {

        public static final Type<State> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "sequence_state"));

        public static final StreamCodec<FriendlyByteBuf, State> STREAM_CODEC = StreamCodec.of(
                (buffer, state) -> {
                    buffer.writeVarInt(state.id);
                    buffer.writeFloat(state.time);
                    buffer.writeFloat(state.rate);
                    buffer.writeBoolean(state.paused);
                    buffer.writeVarInt(state.seeks);
                },
                buffer -> new State(
                        buffer.readVarInt(),
                        buffer.readFloat(),
                        buffer.readFloat(),
                        buffer.readBoolean(),
                        buffer.readVarInt()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * The server's playback is over.
     *
     * @param completed whether it played to its end, rather than being stopped on the way
     */
    public record Stop(int id, boolean completed) implements CustomPacketPayload {

        public static final Type<Stop> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "sequence_stop"));

        public static final StreamCodec<FriendlyByteBuf, Stop> STREAM_CODEC = StreamCodec.of(
                (buffer, stop) -> {
                    buffer.writeVarInt(stop.id);
                    buffer.writeBoolean(stop.completed);
                },
                buffer -> new Stop(buffer.readVarInt(), buffer.readBoolean()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }
}
