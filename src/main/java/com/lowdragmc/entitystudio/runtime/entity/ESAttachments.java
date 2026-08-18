package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.EntityStudio;
import net.minecraft.network.codec.ByteBufCodecs;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.util.function.Supplier;

/**
 * Where an entity's {@link ESMounts} live.
 *
 * <p>A NeoForge data attachment rather than {@code SynchedEntityData} or a payload of our own,
 * because it is the only one of the three that works on an entity we do not own. {@code
 * SynchedEntityData} accessors are declared per entity class, and the whole point of
 * {@link IESEntity} is that <i>any</i> entity — a pig, a boat, the player — can carry EntityStudio
 * content.
 *
 * <p>It replicates for free: {@code Entity.setData} sends to everyone tracking the entity, plus the
 * holder itself when that holder is a {@code ServerPlayer} (NeoForge handles the "a player does not
 * track themselves" case explicitly), and new trackers get it in the initial pairing data. So the
 * mod still ships zero packets of its own.
 *
 * <p>{@code copyOnDeath} because a player who respawns is still wearing whatever they were wearing;
 * losing it on death would be a bug nobody would think to look for.
 */
public final class ESAttachments {

    private static final DeferredRegister<AttachmentType<?>> TYPES =
            DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, EntityStudio.MODID);

    /** Not driving anything. Zero is a real entity id, so the empty value cannot be zero. */
    public static final int NOBODY = -1;

    public static final Supplier<AttachmentType<ESMounts>> MOUNTS = TYPES.register("mounts",
            () -> AttachmentType.builder(() -> ESMounts.EMPTY)
                    .serialize(ESMounts.CODEC, mounts -> !mounts.isEmpty())
                    .sync(ESMounts.STREAM_CODEC)
                    .copyOnDeath()
                    .build());

    /**
     * The entity a player is driving, by network id, or {@link #NOBODY}.
     *
     * <p><b>Synced but not serialized</b>, which is the whole statement about what possession is: a
     * runtime relationship, not authored data and not something a save file should remember. A
     * player who logs out has released whatever they were driving, and a world that loaded with
     * somebody already possessing a boss would be a bug with no obvious cause.
     *
     * <p>Synced because the client is the half that needs it most — it decides where the camera
     * points and whose keystrokes to forward — and because a player's own attachments reach that
     * player for free (NeoForge adds the holder to its own tracker list, since a player does not
     * track themselves). So the downstream half of possession costs no packet.
     *
     * <p>Read it with {@code getExistingDataOrNull}: {@code getData} materialises the default and
     * sends a sync packet, which on a hot path is a packet per entity per tick.
     */
    public static final Supplier<AttachmentType<Integer>> POSSESSED = TYPES.register("possessed",
            () -> AttachmentType.builder(() -> NOBODY)
                    // to the driver alone. Everyone tracking a player would otherwise get a packet
                    // about who that player is driving, which is nobody else's business and nothing
                    // else's input
                    .sync((holder, to) -> holder == to, ByteBufCodecs.VAR_INT)
                    .build());

    private ESAttachments() {
    }

    public static void register(IEventBus modEventBus) {
        TYPES.register(modEventBus);
    }
}
