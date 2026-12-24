package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.EntityStudio;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * "I could not apply what you sent me for this entity — send me the whole thing."
 *
 * <p>The cost of deltas. A whole state is idempotent and any later one supersedes it; a missed delta leaves its field
 * wrong until that field changes again, which may be never. So a delta channel needs a way back.
 *
 * <p>Sent only when a message could not be applied even after the tree had its tick to appear, when more came before
 * that tick than are held, or when a component that refused broadcasts asks to catch up. In the ordinary case (a client
 * joining, a mount arriving) the queue on the handle covers it, since messages are applied after the same tick's tree
 * build.
 *
 * <p>Rate limited per entity on the asking side ({@code ESEntityRuntime.requestResync}) and answered only for entities
 * the asker is already told about, so a client that lies learns nothing it could not already see.
 */
public record ESStateResyncPayload(int entityId) implements CustomPacketPayload {

    public static final Type<ESStateResyncPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "state_resync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ESStateResyncPayload> STREAM_CODEC =
            StreamCodec.composite(ByteBufCodecs.VAR_INT, ESStateResyncPayload::entityId, ESStateResyncPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
