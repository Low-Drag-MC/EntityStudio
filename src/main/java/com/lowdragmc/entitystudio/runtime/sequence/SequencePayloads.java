package com.lowdragmc.entitystudio.runtime.sequence;

import com.lowdragmc.entitystudio.EntityStudio;
import io.netty.handler.codec.DecoderException;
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
 * A server telling the clients near a playback about it (doc 69 §4.4): that it began, where it is whenever a client
 * could not have got there by itself, and that it is over. Only the time is sent, never what the tracks did with it.
 */
public final class SequencePayloads {

    private SequencePayloads() {}

    /** @param entity the network id of the entity the slot stands for */
    public record Bound(UUID binding, int entity) {}

    /** A binding measured from an origin of its own (doc 69 §34). */
    public record Origin(UUID binding, Vec3 position, Quaternionf rotation) {}

    /**
     * @param id       the playback's id on both sides from here on
     * @param replaces the playback whose place it takes, over with this ({@link SequencePlayer#giveWay}); {@link #NONE}
     *                 for none
     * @param preview  whether it is an editor's preview
     * @param ref      the sequence, as the library names it; empty for one sent whole
     * @param inline   the sequence itself, when it has no name a client could look it up by
     * @param viewer   whether the receiving player looks through its cameras
     * @param seed     {@link SequencePlayer#seed}
     * @param bindings who the slots filled on the server stand for
     * @param origins  the bindings measured from an origin of their own, as the server has it
     */
    public record Start(
            int id,
            int replaces,
            boolean preview,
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
            int seed,
            List<Bound> bindings,
            List<Origin> origins)
            implements CustomPacketPayload {

        /** No playback's id. */
        public static final int NONE = -1;

        /** Decoding cap: more than any sequence has bindings is no server's start. */
        private static final int MAX_ORIGINS = 1024;

        public static final Type<Start> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "sequence_start"));

        public static final StreamCodec<FriendlyByteBuf, Start> STREAM_CODEC =
                StreamCodec.of(Start::write, Start::read);

        private static void write(FriendlyByteBuf buffer, Start start) {
            buffer.writeVarInt(start.id);
            buffer.writeVarInt(start.replaces);
            buffer.writeBoolean(start.preview);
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
            buffer.writeVarInt(start.seed);
            buffer.writeVarInt(start.bindings.size());
            for (Bound bound : start.bindings) {
                buffer.writeUUID(bound.binding);
                buffer.writeVarInt(bound.entity);
            }
            buffer.writeVarInt(start.origins.size());
            for (Origin own : start.origins) {
                buffer.writeUUID(own.binding);
                buffer.writeVec3(own.position);
                buffer.writeQuaternion(own.rotation);
            }
        }

        private static Start read(FriendlyByteBuf buffer) {
            int id = buffer.readVarInt();
            int replaces = buffer.readVarInt();
            boolean preview = buffer.readBoolean();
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
            int seed = buffer.readVarInt();
            int count = buffer.readVarInt();
            List<Bound> bindings = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                bindings.add(new Bound(buffer.readUUID(), buffer.readVarInt()));
            }
            int owns = buffer.readVarInt();
            if (owns < 0 || owns > MAX_ORIGINS) {
                throw new DecoderException("a sequence start with " + owns + " origins of bindings");
            }
            List<Origin> origins = new ArrayList<>(owns);
            for (int i = 0; i < owns; i++) {
                origins.add(new Origin(buffer.readUUID(), buffer.readVec3(), buffer.readQuaternion()));
            }
            return new Start(
                    id, replaces, preview, ref, inline, origin, rotation, time, rate, paused, viewer, approach, seeks,
                    seed, bindings, origins);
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
     * A body the server made for a slot while playing, or took away: a slot that is there only part of the time
     * ({@code LifetimeTrack}).
     *
     * @param entity the body's network id; -1 for none any more
     */
    public record Rebind(int id, UUID binding, int entity) implements CustomPacketPayload {

        public static final Type<Rebind> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "sequence_rebind"));

        public static final StreamCodec<FriendlyByteBuf, Rebind> STREAM_CODEC = StreamCodec.of(
                (buffer, rebind) -> {
                    buffer.writeVarInt(rebind.id);
                    buffer.writeUUID(rebind.binding);
                    buffer.writeVarInt(rebind.entity);
                },
                buffer -> new Rebind(buffer.readVarInt(), buffer.readUUID(), buffer.readVarInt()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * Client to server: this client began playing an animation section of a playing on the body it steers, ahead of the
     * server and under its own prediction key — so the server plays it under the same key, and the body's travel rides
     * this client's moves as an ability's montage does ({@code MontageClaims}).
     *
     * @param binding the object the section is under: the body the sending player steers, else it is ignored
     * @param track   which of the object's animation tracks, counted among its animation tracks only
     * @param section which section of that track, in start order
     * @param key     the client's prediction key the section plays under
     * @param position seconds into the animation the client began it at: by its clock, a round trip behind the
     *                 server's, which is where the server plays it from so the two agree
     */
    public record Claim(int id, UUID binding, int track, int section, int key, float position)
            implements CustomPacketPayload {

        public static final Type<Claim> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "sequence_claim"));

        public static final StreamCodec<FriendlyByteBuf, Claim> STREAM_CODEC = StreamCodec.of(
                (buffer, claim) -> {
                    buffer.writeVarInt(claim.id);
                    buffer.writeUUID(claim.binding);
                    buffer.writeVarInt(claim.track);
                    buffer.writeVarInt(claim.section);
                    buffer.writeVarInt(claim.key);
                    buffer.writeFloat(claim.position);
                },
                buffer -> new Claim(
                        buffer.readVarInt(),
                        buffer.readUUID(),
                        buffer.readVarInt(),
                        buffer.readVarInt(),
                        buffer.readVarInt(),
                        buffer.readFloat()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** @param completed it played to its end, rather than being stopped on the way */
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
