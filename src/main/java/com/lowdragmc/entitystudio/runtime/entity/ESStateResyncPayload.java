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
 * <p><b>The cost of going from whole-state messages to deltas.</b> A whole state is idempotent: a
 * copy that could not apply one can hold it and try again, and any later one supersedes it anyway.
 * A delta cannot be superseded — if a copy misses one, the field it carried is wrong until that
 * field changes again, which may be never. So a delta channel needs a way back, and this is it.
 *
 * <p>Only ever sent when a message named a slot this side does not have <i>and</i> the tree it
 * belongs to has had a tick to appear. In the ordinary case — a client joining, a mount arriving —
 * the queue on the handle covers it and this is never sent at all, because the message is applied
 * after the same tick's tree build rather than on arrival.
 *
 * <p>Rate limited per entity on the asking side ({@code ESEntityInstances.Handle.requestResync}) and
 * answered only for entities the asker is actually tracking, so a client that lies about it learns
 * nothing it could not already see.
 */
public record ESStateResyncPayload(int entityId) implements CustomPacketPayload {

    public static final Type<ESStateResyncPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "state_resync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ESStateResyncPayload> STREAM_CODEC =
            StreamCodec.composite(ByteBufCodecs.VAR_INT, ESStateResyncPayload::entityId,
                    ESStateResyncPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
