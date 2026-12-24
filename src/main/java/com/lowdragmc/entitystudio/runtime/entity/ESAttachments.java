package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.ability.VanillaMobEffectHolds;
import com.lowdragmc.entitystudio.runtime.ai.perception.TeamAgent;
import com.lowdragmc.entitystudio.runtime.collision.BodyState;
import com.lowdragmc.entitystudio.runtime.collision.VanillaHits;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditSnapshot;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationSnapshot;
import com.mojang.serialization.Codec;
import java.util.function.Supplier;
import net.minecraft.network.codec.ByteBufCodecs;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * EntityStudio's data attachments on entities, first of all where an entity's {@link ESMounts} live.
 *
 * <p>Mounts are a NeoForge data attachment rather than {@code SynchedEntityData} or a payload of our own, because only
 * an attachment works on an entity we do not own: {@code SynchedEntityData} accessors are declared per entity class,
 * and through {@link IESEntity} any entity can carry EntityStudio content.
 *
 * <p>It replicates for free: {@code Entity.setData} sends to everyone tracking the entity, plus the holder when it is a
 * {@code ServerPlayer} (NeoForge handles "a player does not track themselves"), and new trackers get it in the pairing
 * data. So mounts need no packet of our own. {@code copyOnDeath}, because a player who respawns is still wearing what
 * they wore.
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
     * The saved state of the components on an entity's mounts ({@link MountStates}), on any entity wearing one. Made
     * with the first tree the server builds for it. Not sent: a client's trees take state as it replicates. Not
     * {@code copyOnDeath}: a respawned player's trees start again, as a new body's do.
     */
    public static final Supplier<AttachmentType<MountStates>> STATE =
            TYPES.register("state", () -> AttachmentType.builder(MountStates::new)
                    .serialize(MountStates.SERIALIZER)
                    .build());

    /**
     * Where an entity was put from outside while its read state still waits for its trees
     * ({@link MountStates#placedFromOutside}): that state has it where it was saved, its mover's facing too, hence the
     * yaw and pitch. Saved, so a body in a frozen level, which never ticks, keeps it till it does.
     */
    public static final Supplier<AttachmentType<MountStates.Placed>> PLACED =
            TYPES.register("placed", () -> AttachmentType.builder(() -> MountStates.Placed.ORIGIN)
                    .serialize(MountStates.Placed.CODEC)
                    .build());

    /**
     * An entity's collision state as a body (doc 41 §3.4) — its own switch, a preset override and the
     * cached mask of its live volumes. Neither saved nor sent: collision state is derived on each
     * side, as Unreal's is (doc 41 §12).
     */
    public static final Supplier<AttachmentType<BodyState>> BODY =
            TYPES.register("body", () -> AttachmentType.builder(BodyState::new).build());

    /**
     * Where an entity's own aiming last met something — an arrow's flight, a player's swing — so the
     * damage that follows in the same tick can name the part (doc 41 §8.5). Neither saved nor sent.
     */
    public static final Supplier<AttachmentType<VanillaHits.Aimed>> AIMED = TYPES.register(
            "aimed", () -> AttachmentType.builder(() -> VanillaHits.Aimed.NONE).build());

    /**
     * The vanilla potion effects gameplay effects gave an entity, and at what level — saved with it, because vanilla
     * saves its effects and gameplay effects are not saved ({@code VanillaMobEffectHolds}). Not sent: it is the
     * server's bookkeeping.
     */
    public static final Supplier<AttachmentType<VanillaMobEffectHolds.Given>> GIVEN_MOB_EFFECTS =
            TYPES.register("given_mob_effects", () -> AttachmentType.builder(() -> VanillaMobEffectHolds.Given.NONE)
                    .serialize(VanillaMobEffectHolds.Given.CODEC, given -> !given.isEmpty())
                    .build());

    /**
     * Whether an ability system has started this body at its attribute sets' health ({@code VanillaAttributeBridge}):
     * once, the first time one is on it. Saved, so a loaded body keeps the health it was saved with. Not sent: the
     * server's bookkeeping.
     *
     * <p>Not {@code copyOnDeath}, which NeoForge also applies to a mob's conversion: a zombie turned drowned has the
     * drowned's bases, so it starts again. A respawned player has the old one's bases ({@code ServerPlayer.restoreFrom})
     * and is given the mark with them ({@code VanillaAttributeBridge.Events}).
     */
    public static final Supplier<AttachmentType<Boolean>> VITALS_STARTED =
            TYPES.register("vitals_started", () -> AttachmentType.builder(() -> Boolean.FALSE)
                    .serialize(Codec.BOOL, started -> started)
                    .build());

    /**
     * The ceiling the sets gave this body when an ability system last loaded on it: the sets' {@code es:max_health} at
     * the authored level ({@code VanillaAttributeBridge.startVitals}). Minecraft saves the ceiling's base, and that base
     * also holds what play did to it, a level gained or a permanent change; this tells an author's change to the sets
     * apart from those, so a set edited or another prefab put on moves the ceiling by its difference and keeps the rest.
     * Saved, as {@link #VITALS_STARTED} is and with it; not sent.
     */
    public static final Supplier<AttachmentType<Float>> VITALS_SETS_MAX_HEALTH =
            TYPES.register("vitals_sets_max_health", () -> AttachmentType.builder(() -> Float.NaN)
                    .serialize(Codec.FLOAT, max -> !Float.isNaN(max))
                    .build());

    /**
     * Whether a player has been through their first join ({@code DefaultPlayerBody}): set then, whatever it decided, so
     * the built-in player is put on once and never again. Saved; {@code copyOnDeath}, or every respawn would be a first
     * join. Not sent.
     */
    public static final Supplier<AttachmentType<Boolean>> FIRST_JOIN_DONE =
            TYPES.register("first_join_done", () -> AttachmentType.builder(() -> Boolean.FALSE)
                    .serialize(Codec.BOOL, done -> done)
                    .copyOnDeath()
                    .build());

    /**
     * The team of an entity with no team agent of its own to answer for it (a vanilla mob, a player;
     * {@code Teams.setTeam}), as the team's tag. Saved, so a summoned mob is on its summoner's side after a reload too;
     * {@code copyOnDeath}, which also carries it across a mob's conversion and a player's respawn. Sent, so a client's
     * own sweep (its sparks) and a graph asking on it leave out the same bodies as the server; Lyra replicates its team
     * ids for the same reason.
     */
    public static final Supplier<AttachmentType<GameplayTag>> TEAM =
            TYPES.register("team", () -> AttachmentType.builder(() -> TeamAgent.NO_TEAM)
                    .serialize(GameplayTag.CODEC, GameplayTag::isValid)
                    .sync(ByteBufCodecs.STRING_UTF8.map(GameplayTag::of, GameplayTag::name))
                    .copyOnDeath()
                    .build());

    /**
     * A simulating player's self before the simulation (doc 63 §5.2). Saved, so a quit or a crash mid-simulation is
     * undone at the next login; {@code copyOnDeath}, so dying in the sandbox does not lose it. Not sent.
     */
    public static final Supplier<AttachmentType<SimulationSnapshot>> SIMULATION =
            TYPES.register("simulation", () -> AttachmentType.builder(() -> SimulationSnapshot.NONE)
                    .serialize(SimulationSnapshot.CODEC, snapshot -> !snapshot.isNone())
                    .copyOnDeath()
                    .build());

    /** The same for a player editing a scene in its edit level (doc 65 §10.3). */
    public static final Supplier<AttachmentType<SceneEditSnapshot>> SCENE_EDIT =
            TYPES.register("scene_edit", () -> AttachmentType.builder(() -> SceneEditSnapshot.NONE)
                    .serialize(SceneEditSnapshot.CODEC, snapshot -> !snapshot.isNone())
                    .copyOnDeath()
                    .build());

    /** A player as they were before going into a preview of a scene, and which preview (doc 65 §10.25). */
    public static final Supplier<AttachmentType<SceneEditSnapshot>> SCENE_PREVIEW =
            TYPES.register("scene_preview", () -> AttachmentType.builder(() -> SceneEditSnapshot.NONE)
                    .serialize(SceneEditSnapshot.CODEC, snapshot -> !snapshot.isNone())
                    .copyOnDeath()
                    .build());

    /**
     * The mounts an entity was given for being of its kind, as they were given ({@link DefaultMounts}), so one taken off
     * since is not put on again. Saved; {@code copyOnDeath}, or a respawned player would be given back what they took
     * off. Not sent.
     */
    public static final Supplier<AttachmentType<ESMounts>> DEFAULT_MOUNTS_GIVEN =
            TYPES.register("default_mounts_given", () -> AttachmentType.builder(() -> ESMounts.EMPTY)
                    .serialize(ESMounts.CODEC, mounts -> !mounts.isEmpty())
                    .copyOnDeath()
                    .build());

    private ESAttachments() {}

    public static void register(IEventBus modEventBus) {
        TYPES.register(modEventBus);
    }
}
