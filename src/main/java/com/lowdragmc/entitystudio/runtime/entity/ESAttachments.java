package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.EntityStudio;
import java.util.function.Supplier;
import net.minecraft.network.codec.ByteBufCodecs;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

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

    public static final Supplier<AttachmentType<ESMounts>> MOUNTS =
            TYPES.register("mounts", () -> AttachmentType.builder(() -> ESMounts.EMPTY)
                    .serialize(ESMounts.CODEC, mounts -> !mounts.isEmpty())
                    .sync(ESMounts.STREAM_CODEC)
                    .copyOnDeath()
                    .build());

    /**
     * An entity's collision state as a body (doc 41 §3.4) — its own switch, a preset override and the
     * cached mask of its live volumes. Neither saved nor sent: collision state is derived on each
     * side, as Unreal's is (doc 41 §12).
     */
    public static final Supplier<AttachmentType<com.lowdragmc.entitystudio.runtime.collision.BodyState>> BODY =
            TYPES.register(
                    "body", () -> AttachmentType.builder(com.lowdragmc.entitystudio.runtime.collision.BodyState::new)
                            .build());

    /**
     * Where an entity's own aiming last met something — an arrow's flight, a player's swing — so the
     * damage that follows in the same tick can name the part (doc 41 §8.5). Neither saved nor sent.
     */
    public static final Supplier<AttachmentType<com.lowdragmc.entitystudio.runtime.collision.VanillaHits.Aimed>> AIMED =
            TYPES.register("aimed", () -> AttachmentType.builder(
                            () -> com.lowdragmc.entitystudio.runtime.collision.VanillaHits.Aimed.NONE)
                    .build());

    /**
     * The vanilla potion effects gameplay effects gave an entity, and at what level — saved with it, because vanilla
     * saves its effects and gameplay effects are not saved ({@code VanillaMobEffectHolds}). Not sent: it is the
     * server's bookkeeping.
     */
    public static final Supplier<AttachmentType<com.lowdragmc.entitystudio.runtime.ability.VanillaMobEffectHolds.Given>>
            GIVEN_MOB_EFFECTS = TYPES.register("given_mob_effects", () -> AttachmentType.builder(
                    () -> com.lowdragmc.entitystudio.runtime.ability.VanillaMobEffectHolds.Given.NONE)
            .serialize(
                    com.lowdragmc.entitystudio.runtime.ability.VanillaMobEffectHolds.Given.CODEC,
                    given -> !given.isEmpty())
            .build());

    /**
     * Whether an ability system has started this body at its attribute sets' health ({@code VanillaAttributeBridge}) —
     * once, the first time one is on it. Saved, so a body loaded from a save keeps the health it was saved with rather
     * than starting over. Not sent: the server's bookkeeping.
     *
     * <p>⚠️ Not {@code copyOnDeath}, which NeoForge also copies to a mob's conversion — a zombie turned drowned has the
     * drowned's bases, so it starts again. A respawned player has the old one's bases ({@code ServerPlayer.restoreFrom})
     * and is given the mark with them ({@code VanillaAttributeBridge.Events}).
     */
    public static final Supplier<AttachmentType<Boolean>> VITALS_STARTED =
            TYPES.register("vitals_started", () -> AttachmentType.builder(() -> Boolean.FALSE)
                    .serialize(com.mojang.serialization.Codec.BOOL, started -> started)
                    .build());

    /**
     * The team of an entity that has no team agent of its own to answer for it — a vanilla mob, a player
     * ({@code Teams.setTeam}), as the team's tag. Saved with it, so a summoned mob is on its summoner's side after a reload too;
     * {@code copyOnDeath}, which also carries it across a mob's conversion (a zombie drowned) and a player's respawn.
     * Sent, so that a client's own sweep — its sparks — and a graph asking on it leave the same bodies out as the server
     * (Lyra replicates its team ids for the same reason).
     */
    public static final Supplier<AttachmentType<com.lowdragmc.entitystudio.core.tags.GameplayTag>> TEAM =
            TYPES.register("team", () -> AttachmentType.builder(
                            () -> com.lowdragmc.entitystudio.runtime.ai.perception.TeamAgent.NO_TEAM)
                    .serialize(
                            com.lowdragmc.entitystudio.core.tags.GameplayTag.CODEC,
                            com.lowdragmc.entitystudio.core.tags.GameplayTag::isValid)
                    .sync(ByteBufCodecs.STRING_UTF8.map(
                            com.lowdragmc.entitystudio.core.tags.GameplayTag::of,
                            com.lowdragmc.entitystudio.core.tags.GameplayTag::name))
                    .copyOnDeath()
                    .build());

    /**
     * A simulating player's self before the simulation (doc 63 §5.2). Saved, so a quit or a crash mid-simulation is
     * undone at the next login; {@code copyOnDeath}, so dying in the sandbox does not lose it. Not sent.
     */
    public static final Supplier<AttachmentType<com.lowdragmc.entitystudio.runtime.simulation.SimulationSnapshot>>
            SIMULATION = TYPES.register("simulation", () -> AttachmentType.builder(
                    () -> com.lowdragmc.entitystudio.runtime.simulation.SimulationSnapshot.NONE)
            .serialize(
                    com.lowdragmc.entitystudio.runtime.simulation.SimulationSnapshot.CODEC,
                    snapshot -> !snapshot.isNone())
            .copyOnDeath()
            .build());

    private ESAttachments() {}

    public static void register(IEventBus modEventBus) {
        TYPES.register(modEventBus);
    }
}
