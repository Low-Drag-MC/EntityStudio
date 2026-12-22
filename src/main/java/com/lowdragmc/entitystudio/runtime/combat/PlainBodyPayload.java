package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.effects.GameplayCueEvent;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.TagWire;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * What a client is told of a body with no ability system: the tags it holds now, when they changed, and what became of
 * its effects' cues since the last one, in the order it happened. Sent as a {@link Packet}.
 *
 * @param entityId the body
 * @param tags     every tag it holds, its cues' own left out; null when they did not change
 * @param cues     what its cues did
 */
public record PlainBodyPayload(int entityId, @Nullable GameplayTagContainer tags, List<CueStep> cues) {

    /** What a cue did. */
    public enum Step {
        /** Played once and not held: an instant effect, a period's tick. */
        EXECUTED(GameplayCueEvent.EXECUTED),
        /** Going on again, over one already held: a stack landed. */
        AGAIN(GameplayCueEvent.ON_ACTIVE, GameplayCueEvent.WHILE_ACTIVE),
        /** An effect's went on, and is held until it comes off. */
        WENT_ON(GameplayCueEvent.ON_ACTIVE, GameplayCueEvent.WHILE_ACTIVE),
        /** On already as the player came to see the body, and held until it comes off. */
        IS_ON(GameplayCueEvent.WHILE_ACTIVE),
        /** A stack brought its effect a new spec: what it comes off with. Plays nothing. */
        RESTATED,
        CAME_OFF(GameplayCueEvent.REMOVED);

        private static final Step[] VALUES = values();

        /** What it plays, in order. */
        final List<GameplayCueEvent> events;

        Step(GameplayCueEvent... events) {
            this.events = List.of(events);
        }

        /** Whether it is told of a cue the client holds, by id. */
        boolean isHeld() {
            return this == WENT_ON || this == IS_ON || this == RESTATED || this == CAME_OFF;
        }

        private boolean hasTags() {
            return this != RESTATED && this != CAME_OFF;
        }

        private boolean hasParameters() {
            return this != CAME_OFF;
        }
    }

    /**
     * One cue row of an effect, and what it did.
     *
     * @param id         which held one, for the steps that are about one; {@code 0} otherwise
     * @param tags       the row's cue tags; empty where the client knows them by the id
     * @param parameters what it is told, as {@code GameplayCueParameters} writes it; empty for one coming off, which
     *                   is told what it was last stated with
     */
    public record CueStep(Step step, int id, GameplayTagContainer tags, CompoundTag parameters) {}

    /**
     * One of these on the wire, still in bytes. Tags are written by their number in the server's table
     * ({@link TagWire}), which a client takes up on its own thread: read on the network's, a packet right behind the
     * table would be read against the old one. So whoever handles it reads it. Written once for all who are sent it.
     */
    public record Packet(byte[] bytes) implements CustomPacketPayload {

        public static final Type<Packet> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "plain_body"));

        public static final StreamCodec<ByteBuf, Packet> STREAM_CODEC =
                ByteBufCodecs.BYTE_ARRAY.map(Packet::new, Packet::bytes);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        /** On the thread the tag table is taken up on: the client's. */
        public PlainBodyPayload read() {
            return PlainBodyPayload.read(new FriendlyByteBuf(Unpooled.wrappedBuffer(bytes)));
        }
    }

    public Packet write() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeVarInt(entityId);
        buf.writeBoolean(tags != null);
        if (tags != null) {
            writeTags(buf, tags);
        }
        buf.writeVarInt(cues.size());
        for (CueStep cue : cues) {
            buf.writeByte(cue.step.ordinal());
            if (cue.step.isHeld()) {
                buf.writeVarInt(cue.id);
            }
            if (cue.step.hasTags()) {
                writeTags(buf, cue.tags);
            }
            if (cue.step.hasParameters()) {
                buf.writeNbt(cue.parameters);
            }
        }
        byte[] bytes = new byte[buf.readableBytes()];
        buf.readBytes(bytes);
        return new Packet(bytes);
    }

    private static PlainBodyPayload read(FriendlyByteBuf buf) {
        int entityId = buf.readVarInt();
        GameplayTagContainer tags = buf.readBoolean() ? readTags(buf) : null;
        int count = buf.readVarInt();
        // a step is a byte at the least
        if (count < 0 || count > buf.readableBytes()) {
            throw new DecoderException("a plain body's message of " + count + " cue steps");
        }
        List<CueStep> cues = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int ordinal = buf.readUnsignedByte();
            if (ordinal >= Step.VALUES.length) {
                throw new DecoderException("a plain body's cue step " + ordinal);
            }
            Step step = Step.VALUES[ordinal];
            int id = step.isHeld() ? buf.readVarInt() : 0;
            GameplayTagContainer cueTags = step.hasTags() ? readTags(buf) : GameplayTagContainer.EMPTY;
            CompoundTag parameters = step.hasParameters() ? buf.readNbt() : null;
            cues.add(new CueStep(step, id, cueTags, parameters == null ? new CompoundTag() : parameters));
        }
        return new PlainBodyPayload(entityId, tags, cues);
    }

    private static void writeTags(FriendlyByteBuf buf, GameplayTagContainer tags) {
        ESStateBytes bytes = new ESStateBytes(tags.size() * 2 + 1);
        TagWire.write(bytes, tags);
        buf.writeByteArray(bytes.toByteArray());
    }

    private static GameplayTagContainer readTags(FriendlyByteBuf buf) {
        GameplayTagContainer tags = new GameplayTagContainer();
        TagWire.read(ESStateBytes.reading(buf.readByteArray()), tags);
        return tags.frozenCopy();
    }
}
