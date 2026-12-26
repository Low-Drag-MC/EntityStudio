package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import com.lowdragmc.entitystudio.mixin.ChunkMapAccessor;
import com.lowdragmc.entitystudio.mixin.PersistentEntitySectionManagerAccessor;
import com.lowdragmc.entitystudio.mixin.ServerLevelEntitiesAccessor;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PreMount;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.entitystudio.runtime.scene.SceneBackground;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditing;
import com.lowdragmc.entitystudio.runtime.scene.SceneRecovery;
import com.lowdragmc.entitystudio.runtime.scene.SceneSettings;
import com.lowdragmc.entitystudio.runtime.scene.SceneTerrain;
import com.lowdragmc.entitystudio.runtime.simulation.PreMounts;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxPurpose;
import com.lowdragmc.entitystudio.runtime.simulation.Sandboxes;
import com.lowdragmc.entitystudio.runtime.simulation.ServerWideValues;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationMode;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationNetwork;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationPayloads;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationSnapshot;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationStage;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationTweaks;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import io.netty.channel.embedded.EmbeddedChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundTickingStatePacket;
import net.minecraft.network.protocol.game.ClientboundTickingStepPacket;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ServerTickRateManager;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.ServerOpListEntry;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.entity.ChunkEntities;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.payload.SyncAttachmentsPayload;
import net.neoforged.neoforge.network.registration.ChannelAttributes;

/**
 * A simulation's sandbox, and the player going in and coming back out as they were (doc 63 §5.1–§5.3).
 *
 * <p>The prefab is an empty one. A mock player's connection negotiated no channels, and a mount is a synced
 * attachment, so {@link #player} declares the one that carries it, as a client's {@code c:register} does.
 */
@GameTestHolder(EntityStudio.MODID)
public final class SimulationGameTest {

    /** Sandboxes are the server's: kept apart from the other tests' mock players and levels. */
    private static final String BATCH = "es_simulation";

    private static final ResourceLocation EMPTY = ResourceLocation.fromNamespaceAndPath("estest", "sim_empty");
    private static final ResourceLocation WALKER = ResourceLocation.fromNamespaceAndPath("estest", "sim_walker");
    private static final ResourceLocation PLAYED = ResourceLocation.fromNamespaceAndPath("estest", "sim_played");
    /**
     * A sandbox closes once its chunk system is idle, and that work is on worker threads, by the clock — while a
     * GameTest server does not sleep between ticks.
     */
    private static final int CLOSE_TICKS = 20_000;

    private static void register() {
        Prefabs.register(EMPTY, () -> new ESObject("Empty"));
    }

    private static ServerPlayer player(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        Set<ResourceLocation> channels =
                ChannelAttributes.getOrCreateCommonChannels(player.connection.getConnection(), ConnectionProtocol.PLAY);
        channels.add(SyncAttachmentsPayload.TYPE.id());
        Vec3 at = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 2, 1)));
        player.teleportTo(helper.getLevel(), at.x, at.y, at.z, 30f, 10f);
        return player;
    }

    private static void leave(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    private static Path folder(MinecraftServer server, ResourceKey<Level> key) {
        return DimensionType.getStorageFolder(key, server.getWorldPath(LevelResource.ROOT));
    }

    private static void succeedWhenGone(GameTestHelper helper, ResourceKey<Level> sandbox) {
        helper.succeedWhen(() -> assertGone(helper, sandbox));
    }

    private static void assertGone(GameTestHelper helper, ResourceKey<Level> sandbox) {
        MinecraftServer server = helper.getLevel().getServer();
        assertTrue(helper, "the sandbox is unloaded", server.getLevel(sandbox) == null);
        assertTrue(helper, "and its folder deleted", !Files.exists(folder(server, sandbox)));
    }

    private static boolean near(Vec3 a, Vec3 b) {
        return a.distanceToSqr(b) < 1e-4;
    }

    private static <T extends Entity> List<? extends T> placed(SandboxLevel sandbox, Class<T> type) {
        return sandbox.getEntities(EntityTypeTest.forClass(type), e -> true);
    }

    private static void command(ServerPlayer player, String command) {
        player.server
                .getCommands()
                .performPrefixedCommand(player.createCommandSourceStack().withPermission(4), command);
    }

    /** Everything the simulation did to the player is undone, and nothing of the sandbox outlives it. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void placingAPrefabAndStoppingPutsThePlayerBackAsTheyWere(GameTestHelper helper) {
        register();
        ServerPlayer player = player(helper);
        ServerLevel home = player.serverLevel();
        Vec3 stood = player.position();
        GameType mode = player.gameMode.getGameModeForPlayer();
        player.getInventory().setItem(0, new ItemStack(Items.DIAMOND, 3));
        player.setHealth(7f);
        player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 600, 1));
        player.addTag("before");

        SandboxLevel sandbox = Simulations.start(player, EMPTY, SimulationMode.PLACE_PROP, SimulationStage.FLAT);
        ResourceKey<Level> key;
        try {
            assertTrue(helper, "a sandbox was made", sandbox != null);
            key = sandbox.dimension();
            assertTrue(
                    helper,
                    "it is one of the server's levels",
                    helper.getLevel().getServer().getLevel(key) == sandbox);
            assertTrue(helper, "the player is in it", player.level() == sandbox);
            assertTrue(helper, "at its start", near(player.position(), sandbox.start()));
            assertEq(helper, "watching", GameType.SPECTATOR, player.gameMode.getGameModeForPlayer());
        } catch (RuntimeException e) {
            leave(helper, player);
            throw e;
        }
        helper.startSequence()
                // an entity is in view once its chunk's status has caught up with the load, a tick later
                .thenWaitUntil(() -> assertEq(
                        helper,
                        "one prop placed",
                        1,
                        placed(sandbox, StudioEntity.class).size()))
                .thenExecute(() -> {
                    try {
                        assertEq(
                                helper,
                                "carrying the prefab",
                                EMPTY,
                                placed(sandbox, StudioEntity.class).getFirst().prefabRef());
                        assertTrue(
                                helper,
                                "a living body would be a studio_living",
                                placed(sandbox, StudioLivingEntity.class).isEmpty());

                        player.getInventory().clearContent();
                        player.setHealth(2f);
                        player.addEffect(new MobEffectInstance(MobEffects.POISON, 600));
                        player.addTag("during");

                        ServerPlayer back = Simulations.stop(player);
                        assertTrue(helper, "the same player", back == player);
                        assertTrue(helper, "home", player.level() == home);
                        assertTrue(helper, "where they stood", near(player.position(), stood));
                        assertEq(helper, "facing as they did", 30f, player.getYRot(), 1e-3f);
                        assertEq(
                                helper,
                                "their diamonds",
                                3,
                                player.getInventory().getItem(0).getCount());
                        assertEq(helper, "their health", 7f, player.getHealth(), 1e-3f);
                        assertTrue(helper, "their effect", player.hasEffect(MobEffects.MOVEMENT_SPEED));
                        assertTrue(helper, "not the simulation's", !player.hasEffect(MobEffects.POISON));
                        assertEq(helper, "their tags", Set.of("before"), player.getTags());
                        assertEq(helper, "their game mode", mode, player.gameMode.getGameModeForPlayer());
                        assertTrue(helper, "no longer simulating", !Simulations.isSimulating(player));
                        assertTrue(
                                helper,
                                "nothing left of it on them",
                                player.getExistingDataOrNull(ESAttachments.SIMULATION) == null);
                    } finally {
                        leave(helper, player);
                    }
                })
                .thenWaitUntil(() -> assertGone(helper, key))
                // a level dropped at runtime: a table kept per level that still held it would leak a world a run
                .thenExecute(() -> assertTrue(
                        helper,
                        "and nothing of EntityStudio's holds on to it",
                        ESLevelRuntime.existing(sandbox) == null))
                .thenSucceed();
    }

    /**
     * What a client sends amiss through the editor's change packet is let go of, never thrown and never half done (doc
     * 63 §11.24): an empty id that {@code ESMount} itself refuses, a prefab nobody has, a body of another level, a
     * mount not worn, a place out of reach. A good one after them still does what it says.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void whatAnEditorSendsAmissIsLetGoOf(GameTestHelper helper) {
        register();
        ServerPlayer player = player(helper);
        Entity outside = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(3, 2, 3));
        SandboxLevel sandbox = Simulations.start(player, EMPTY, SimulationMode.PLACE_PROP, SimulationStage.FLAT);
        helper.startSequence()
                .thenWaitUntil(() -> assertEq(
                        helper,
                        "the start's own body",
                        1,
                        placed(sandbox, StudioEntity.class).size()))
                .thenExecute(() -> {
                    try {
                        op(player);
                        Entity body = placed(sandbox, StudioEntity.class).getFirst();
                        List<ESMount> before = List.copyOf(IESEntity.of(body).esMounts());
                        ResourceLocation nobodys = ResourceLocation.fromNamespaceAndPath("estest", "no_such_prefab");
                        for (var amiss : List.of(
                                SimulationPayloads.Change.place(EMPTY, sandbox.start(), "", ESMountFlags.ADDITIVE),
                                SimulationPayloads.Change.place(
                                        EMPTY, sandbox.start().add(500, 0, 0), "far", ESMountFlags.ADDITIVE),
                                SimulationPayloads.Change.place(nobodys, sandbox.start(), "x", ESMountFlags.ADDITIVE),
                                SimulationPayloads.Change.mount(body.getId(), EMPTY, "", ESMountFlags.ADDITIVE),
                                SimulationPayloads.Change.mount(body.getId(), nobodys, "x", ESMountFlags.ADDITIVE),
                                SimulationPayloads.Change.mount(outside.getId(), EMPTY, "x", ESMountFlags.ADDITIVE),
                                SimulationPayloads.Change.unmount(body.getId(), "not worn"),
                                SimulationPayloads.Change.unmount(outside.getId(), ESMount.BODY))) {
                            SimulationNetwork.apply(player, amiss);
                        }
                        assertEq(
                                helper,
                                "nothing put down",
                                1,
                                placed(sandbox, StudioEntity.class).size());
                        assertEq(
                                helper,
                                "nothing changed on the body",
                                before,
                                IESEntity.of(body).esMounts());
                        assertTrue(
                                helper,
                                "nothing on the pig outside",
                                IESEntity.of(outside).esMounts().isEmpty());
                        SimulationNetwork.apply(
                                player, SimulationPayloads.Change.mount(body.getId(), EMPTY, "hat", ESMountFlags.SKIN));
                        assertTrue(
                                helper,
                                "a good one after them",
                                IESEntity.of(body).esMounts().contains(new ESMount("hat", EMPTY, ESMountFlags.SKIN)));
                        Simulations.stop(player);
                    } finally {
                        deop(player);
                        outside.discard();
                        leave(helper, player);
                    }
                })
                .thenWaitUntil(() -> assertGone(helper, sandbox.dimension()))
                .thenSucceed();
    }

    /**
     * What the editor drops wears what its dialog said (doc 63 §11.24, §11.25): a body put down under the id and the way
     * asked for; a prefab put on a body in the sandbox, or on the player themselves, the same id again worn otherwise and
     * not twice; taken off again, a body's own too, the body staying. Nothing outside the sandbox, and no id an author
     * could not have meant.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void whatTheEditorDropsWearsWhatItWasAsked(GameTestHelper helper) {
        register();
        ServerPlayer player = player(helper);
        Entity outside = EntityType.PIG.create(helper.getLevel());
        SandboxLevel sandbox = Simulations.start(player, EMPTY, SimulationMode.PLACE_PROP, SimulationStage.FLAT);
        helper.startSequence()
                .thenWaitUntil(() -> assertEq(
                        helper,
                        "the start's own body",
                        1,
                        placed(sandbox, StudioEntity.class).size()))
                .thenExecute(() -> {
                    try {
                        Entity dropped = Simulations.placeAt(
                                sandbox,
                                new ESMount("shell", EMPTY, ESMountFlags.SKIN),
                                sandbox.start().add(3, 0, 0),
                                player.getEyePosition());
                        assertEq(
                                helper,
                                "put down wearing it as asked, nothing else",
                                List.of(new ESMount("shell", EMPTY, ESMountFlags.SKIN)),
                                IESEntity.of(dropped).esMounts());

                        Entity body = placed(sandbox, StudioEntity.class).stream()
                                .filter(e -> e != dropped)
                                .findFirst()
                                .orElseThrow();
                        assertTrue(
                                helper,
                                "nothing for one who may not simulate",
                                !Simulations.wear(player, body, new ESMount("wings", EMPTY, ESMountFlags.ADDITIVE)));
                        op(player);
                        assertTrue(
                                helper,
                                "put on a body",
                                Simulations.wear(player, body, new ESMount("wings", EMPTY, ESMountFlags.ADDITIVE)));
                        assertTrue(
                                helper,
                                "the same id again",
                                Simulations.wear(player, body, new ESMount("wings", EMPTY, ESMountFlags.LOGIC)));
                        assertEq(
                                helper,
                                "worn otherwise, once",
                                List.of(new ESMount("wings", EMPTY, ESMountFlags.LOGIC)),
                                IESEntity.of(body).esMounts().stream()
                                        .filter(m -> m.id().equals("wings"))
                                        .toList());
                        // an empty one no mount can have at all
                        assertTrue(helper, "no empty id", !Simulations.isMountId(""));
                        for (String id : List.of("  ", " wings", "x".repeat(Simulations.MOUNT_ID_MAX + 1))) {
                            assertTrue(
                                    helper,
                                    "no mount '" + id + "'",
                                    !Simulations.wear(player, body, new ESMount(id, EMPTY, ESMountFlags.ADDITIVE)));
                        }
                        assertTrue(
                                helper,
                                "nothing of an unknown prefab",
                                !Simulations.wear(
                                        player,
                                        body,
                                        new ESMount(
                                                "nothing",
                                                ResourceLocation.fromNamespaceAndPath("estest", "no_such_prefab"),
                                                ESMountFlags.ADDITIVE)));
                        assertTrue(
                                helper,
                                "on themselves",
                                Simulations.wear(player, player, new ESMount("hat", EMPTY, ESMountFlags.ADDITIVE)));
                        assertTrue(
                                helper,
                                "nothing outside the sandbox",
                                outside != null
                                        && !Simulations.wear(
                                                player, outside, new ESMount("hat", EMPTY, ESMountFlags.ADDITIVE)));

                        assertTrue(helper, "taken off", Simulations.takeOff(player, body, "wings"));
                        assertTrue(
                                helper,
                                "gone, the body still there",
                                body.isAlive()
                                        && IESEntity.of(body).esMounts().stream()
                                                .noneMatch(m -> m.id().equals("wings")));
                        assertTrue(helper, "not twice", !Simulations.takeOff(player, body, "wings"));
                        // its own too, the last it wears: the body stays, wearing nothing
                        assertTrue(helper, "its own taken off too", Simulations.takeOff(player, body, ESMount.BODY));
                        assertTrue(
                                helper,
                                "the body still there, wearing nothing",
                                body.isAlive() && IESEntity.of(body).esMounts().isEmpty());
                        assertTrue(
                                helper,
                                "something put on it again",
                                Simulations.wear(player, body, new ESMount("again", EMPTY, ESMountFlags.ADDITIVE)));
                        assertTrue(helper, "off themselves", Simulations.takeOff(player, player, "hat"));
                        // "body" on what is not a studio body is a name like any, and comes off as any
                        assertTrue(
                                helper,
                                "a 'body' on themselves",
                                Simulations.wear(
                                        player, player, new ESMount(ESMount.BODY, EMPTY, ESMountFlags.ADDITIVE)));
                        assertTrue(
                                helper,
                                "comes off, they stay",
                                Simulations.takeOff(player, player, ESMount.BODY) && player.isAlive());
                        Simulations.stop(player);
                    } finally {
                        deop(player);
                        leave(helper, player);
                    }
                })
                .thenWaitUntil(() -> assertGone(helper, sandbox.dimension()))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aLivingPlacementIsAStudioLiving(GameTestHelper helper) {
        register();
        ServerPlayer player = player(helper);
        SandboxLevel sandbox = Simulations.start(player, EMPTY, SimulationMode.PLACE_LIVING, SimulationStage.FLAT);
        helper.startSequence()
                .thenWaitUntil(() -> assertEq(
                        helper,
                        "one living body",
                        1,
                        placed(sandbox, StudioLivingEntity.class).size()))
                .thenExecute(() -> {
                    try {
                        Entity body = placed(sandbox, StudioLivingEntity.class).getFirst();
                        assertTrue(
                                helper, "in front of the start", body.position().distanceTo(sandbox.start()) > 4);
                        assertEq(helper, "facing it", sandbox.startYaw() + 180f, body.getYRot(), 1e-3f);
                        Simulations.stop(player);
                    } finally {
                        leave(helper, player);
                    }
                })
                .thenWaitUntil(() -> assertGone(helper, sandbox.dimension()))
                .thenSucceed();
    }

    /**
     * The Game view and the body's Inspector put a body somewhere (doc 63 §11.19): there, facing so and looking so —
     * kept by a body its mover drives, whose own facing and pitch the mover writes back over it every tick. A mover
     * that keeps its body upright (Should Remain Vertical, a character's default) turns any pitch back, as Unreal's
     * does: this one lets it tip.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aBodyPutSomewhereKeepsItsFacingAndPitch(GameTestHelper helper) {
        register();
        Prefabs.register(WALKER, () -> {
            ESObject root = new ESObject("Walker");
            CharacterMovementComponent mover = new CharacterMovementComponent();
            mover.settings().get(CharacterMovementSettings.TYPE).shouldRemainVertical = false;
            root.addComponent(mover);
            return root;
        });
        ServerPlayer player = player(helper);
        SandboxLevel sandbox = Simulations.start(player, WALKER, SimulationMode.PLACE_LIVING, SimulationStage.FLAT);
        Vec3[] to = new Vec3[1];
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "a living body its mover drives",
                        placed(sandbox, StudioLivingEntity.class).size() == 1
                                && ESEntityRuntime.drivingMover(placed(sandbox, StudioLivingEntity.class)
                                                .getFirst())
                                        != null))
                .thenExecute(() -> {
                    Entity body = placed(sandbox, StudioLivingEntity.class).getFirst();
                    to[0] = body.position().add(2, 0, 1);
                    Simulations.moveTo(body, to[0], 90f, 30f);
                })
                .thenIdle(10)
                .thenExecute(() -> {
                    try {
                        Entity body = placed(sandbox, StudioLivingEntity.class).getFirst();
                        assertTrue(helper, "where it was put", body.position().distanceTo(to[0]) < 1e-3);
                        assertEq(helper, "facing so", 90f, Mth.wrapDegrees(body.getYRot()), 1e-3f);
                        assertEq(helper, "looking down so", 30f, body.getXRot(), 1e-3f);
                        assertEq(
                                helper,
                                "its mover too",
                                30f,
                                ESEntityRuntime.drivingMover(body).state().pitch,
                                1e-3f);
                        Simulations.moveTo(body, to[0], 90f, -120f);
                        assertEq(helper, "no further up than straight up", -90f, body.getXRot(), 1e-3f);
                        Simulations.stop(player);
                    } finally {
                        leave(helper, player);
                    }
                })
                .thenWaitUntil(() -> assertGone(helper, sandbox.dimension()))
                .thenSucceed();
    }

    /**
     * The player put somewhere by the editor (doc 63 §11.21), vanilla moving them: as {@code /tp} does it, their client
     * told — a position set on the server alone, the next move it sent would take back.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aPlayerPutSomewhereIsToldWhere(GameTestHelper helper) {
        register();
        ServerPlayer player = player(helper);
        SandboxLevel sandbox = Simulations.start(player, EMPTY, SimulationMode.PLAY, SimulationStage.FLAT);
        EmbeddedChannel channel =
                (EmbeddedChannel) player.connection.getConnection().channel();
        Vec3[] to = new Vec3[1];
        helper.startSequence()
                .thenExecute(() -> {
                    assertTrue(helper, "a sandbox was made", sandbox != null);
                    assertTrue(
                            helper,
                            "vanilla moves them: what they wear has no controls",
                            ESEntityRuntime.drivingMover(player) == null);
                    channel.outboundMessages().clear();
                    to[0] = player.position().add(3, 1, -2);
                    Simulations.moveTo(player, to[0], 45f, 20f);
                    assertTrue(helper, "there", near(player.position(), to[0]));
                    assertEq(helper, "facing so", 45f, player.getYRot(), 1e-3f);
                    assertEq(helper, "looking down so", 20f, player.getXRot(), 1e-3f);
                })
                // what a tick sends goes out at its end
                .thenIdle(1)
                .thenExecute(() -> {
                    try {
                        ClientboundPlayerPositionPacket told = null;
                        for (Object sent : channel.outboundMessages()) {
                            if (sent instanceof ClientboundPlayerPositionPacket position) {
                                told = position;
                            }
                        }
                        assertTrue(
                                helper,
                                "their client told where",
                                told != null
                                        && near(new Vec3(told.getX(), told.getY(), told.getZ()), to[0])
                                        && told.getRelativeArguments().isEmpty());
                        Simulations.stop(player);
                    } finally {
                        leave(helper, player);
                    }
                })
                .thenWaitUntil(() -> assertGone(helper, sandbox.dimension()))
                .thenSucceed();
    }

    /** The player put somewhere while what they wear drives them: placed by its mover, facing so, as any body it drives. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aPlayerTheirMoverDrivesIsPlacedByIt(GameTestHelper helper) {
        register();
        Prefabs.register(PLAYED, () -> {
            ESObject root = new ESObject("Played");
            root.addComponent(new PlayerInputComponent());
            root.addComponent(new CharacterMovementComponent());
            return root;
        });
        ServerPlayer player = player(helper);
        SandboxLevel sandbox = Simulations.start(player, PLAYED, SimulationMode.PLAY, SimulationStage.FLAT);
        Vec3[] to = new Vec3[1];
        helper.startSequence()
                .thenWaitUntil(() ->
                        assertTrue(helper, "their mover drives them", ESEntityRuntime.drivingMover(player) != null))
                .thenExecute(() -> {
                    to[0] = player.position().add(-2, 0, 3);
                    Simulations.moveTo(player, to[0], 120f, 0f);
                    assertTrue(helper, "there at once", near(player.position(), to[0]));
                    assertEq(
                            helper,
                            "facing so",
                            120f,
                            Mth.wrapDegrees(ESEntityRuntime.drivingMover(player).state().yaw),
                            1e-3f);
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    try {
                        assertTrue(helper, "and still there", near(player.position(), to[0]));
                        Simulations.stop(player);
                    } finally {
                        leave(helper, player);
                    }
                })
                .thenWaitUntil(() -> assertGone(helper, sandbox.dimension()))
                .thenSucceed();
    }

    /** A dead player is not healed from the editor: alive again on the death screen, vanilla would refuse the Respawn. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aDeadPlayerIsNotHealedFromTheEditor(GameTestHelper helper) {
        register();
        ServerPlayer player = player(helper);
        SandboxLevel sandbox = Simulations.start(player, EMPTY, SimulationMode.PLACE_PROP, SimulationStage.FLAT);
        try {
            assertTrue(helper, "a sandbox was made", sandbox != null);
            // not kill(): moved into the sandbox, a mock player is changing dimension till its client says otherwise —
            // invulnerable — and it never does
            player.setHealth(0f);
            assertTrue(helper, "dead", player.isDeadOrDying());
            SimulationTweaks.heal(player);
            SimulationTweaks.setHealth(player, 10f);
            assertTrue(helper, "still dead", player.isDeadOrDying());
            // respawned on the way out: a new player
            player = Simulations.stop(player);
        } finally {
            leave(helper, player);
        }
        if (sandbox == null) {
            helper.succeed();
        } else {
            succeedWhenGone(helper, sandbox.dimension());
        }
    }

    /** What the editor asks for on every save during a simulation: {@code /es reload} for the sandbox. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void reloadingBuildsTheSandboxsTreesAgain(GameTestHelper helper) {
        register();
        ServerPlayer player = player(helper);
        SandboxLevel sandbox = Simulations.start(player, EMPTY, SimulationMode.PLACE_PROP, SimulationStage.FLAT);
        Object[] built = new Object[1];
        helper.startSequence()
                .thenWaitUntil(() -> {
                    var props = placed(sandbox, StudioEntity.class);
                    assertTrue(
                            helper,
                            "the prop's tree is built",
                            !props.isEmpty() && props.getFirst().esInstance(ESMount.BODY) != null);
                    built[0] = props.getFirst().esInstance(ESMount.BODY);
                })
                .thenExecute(() -> {
                    try {
                        assertTrue(helper, "a simulating player can reload", Simulations.reload(player));
                    } catch (RuntimeException e) {
                        leave(helper, player);
                        throw e;
                    }
                })
                .thenWaitUntil(() -> {
                    var now = placed(sandbox, StudioEntity.class).getFirst().esInstance(ESMount.BODY);
                    assertTrue(helper, "built again, from scratch", now != null && now != built[0]);
                })
                .thenExecute(() -> {
                    Simulations.stop(player);
                    assertTrue(helper, "one not simulating has nothing to reload", !Simulations.reload(player));
                    leave(helper, player);
                })
                .thenWaitUntil(() -> assertGone(helper, sandbox.dimension()))
                .thenSucceed();
    }

    /** Not {@code PlayerList.op}: on a GameTest server that gives level 0, and simulating takes 2. */
    private static void op(ServerPlayer player) {
        player.server.getPlayerList().getOps().add(new ServerOpListEntry(player.getGameProfile(), 2, false));
    }

    private static void deop(ServerPlayer player) {
        player.server.getPlayerList().getOps().remove(player.getGameProfile());
    }

    /** What the editor may change on the server is in one's own sandbox, and only for one who may simulate. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void ownSandboxIsOnlyForOneWhoMaySimulateInIt(GameTestHelper helper) {
        register();
        ServerPlayer player = player(helper);
        SandboxLevel sandbox = Simulations.start(player, EMPTY, SimulationMode.PLACE_PROP, SimulationStage.FLAT);
        try {
            assertTrue(helper, "one who may not simulate has none", Simulations.ownSandbox(player) == null);
            op(player);
            assertTrue(helper, "one who may has the one they stand in", Simulations.ownSandbox(player) == sandbox);
            Simulations.stop(player);
            assertTrue(helper, "and none once home", Simulations.ownSandbox(player) == null);
        } finally {
            deop(player);
            leave(helper, player);
        }
        succeedWhenGone(helper, sandbox.dimension());
    }

    /** Played, the prefab is worn alone, in survival; what they wore before comes back after. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void playingWearsThePrefabInPlaceOfWhatTheyWore(GameTestHelper helper) {
        register();
        ServerPlayer player = player(helper);
        IESEntity.of(player).addESMount(new ESMount("hat", EMPTY, ESMountFlags.ADDITIVE));
        SandboxLevel sandbox = Simulations.start(player, EMPTY, SimulationMode.PLAY, SimulationStage.FLAT);
        try {
            assertEq(helper, "playing", GameType.SURVIVAL, player.gameMode.getGameModeForPlayer());
            assertEq(
                    helper,
                    "wearing the prefab and nothing else",
                    List.of(new ESMount(Simulations.MOUNT_ID, EMPTY, ESMountFlags.ADDITIVE)),
                    IESEntity.of(player).esMounts());
            Simulations.stop(player);
            assertEq(
                    helper,
                    "the hat is back, alone",
                    List.of(new ESMount("hat", EMPTY, ESMountFlags.ADDITIVE)),
                    IESEntity.of(player).esMounts());
        } finally {
            leave(helper, player);
        }
        succeedWhenGone(helper, sandbox.dimension());
    }

    /**
     * Played, a prefab is worn as it says (its root's Worn As: the built-in player, Skin, so vanilla's model is not
     * drawn under it), unless the editor asked for another way for this run.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void playingWearsThePrefabAsItSaysUnlessAskedOtherwise(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        MinecraftServer server = player.server;
        SandboxLevel sandbox = Simulations.start(player, PlayerPrefab.ID, SimulationMode.PLAY, SimulationStage.FLAT);
        SandboxLevel asked;
        try {
            assertEq(
                    helper,
                    "worn as the prefab says",
                    List.of(new ESMount(Simulations.MOUNT_ID, PlayerPrefab.ID, ESMountFlags.SKIN)),
                    IESEntity.of(player).esMounts());
            Simulations.stop(player);
            asked = Simulations.start(
                    player,
                    PlayerPrefab.ID,
                    SimulationMode.PLAY,
                    SimulationStage.FLAT,
                    SimulationStage.Options.NONE.withWornAs(ESMountFlags.ADDITIVE));
            assertEq(
                    helper,
                    "worn as the editor asked",
                    List.of(new ESMount(Simulations.MOUNT_ID, PlayerPrefab.ID, ESMountFlags.ADDITIVE)),
                    IESEntity.of(player).esMounts());
            Simulations.stop(player);
        } finally {
            leave(helper, player);
        }
        ResourceKey<Level> first = sandbox.dimension();
        ResourceKey<Level> second = asked.dimension();
        // both, or the second can still be closing when the next test in the batch runs
        helper.succeedWhen(() -> {
            assertGone(helper, first);
            assertGone(helper, second);
            assertTrue(
                    helper,
                    "nothing of theirs left open",
                    Sandboxes.all(server).stream()
                            .noneMatch(level -> level.owner().equals(player.getUUID())));
        });
    }

    private static final ResourceLocation HELD = ResourceLocation.fromNamespaceAndPath("estest", "sim_held");

    /**
     * A weapon worn over a body (doc 76 §9.20): its Pre-mounts, the body and a hat, then itself on the main hand; one
     * that names no prefab there is is left out.
     */
    private static void registerHeld() {
        register();
        Prefabs.register(HELD, () -> {
            ESObject root = new ESObject("Held");
            root.setPreMounts(List.of(
                    new PreMount(ESMount.BODY, EMPTY.toString(), ESMountFlags.SKIN),
                    new PreMount("lost", "estest:sim_nobody", ESMountFlags.ADDITIVE),
                    new PreMount("head", EMPTY.toString(), ESMountFlags.ADDITIVE)));
            root.setPreMountedAs("mainhand");
            return root;
        });
    }

    private static final List<ESMount> HELD_WORN = List.of(
            new ESMount(ESMount.BODY, EMPTY, ESMountFlags.SKIN),
            new ESMount("head", EMPTY, ESMountFlags.ADDITIVE),
            new ESMount("mainhand", HELD, ESMountFlags.ADDITIVE));

    /** Played, a prefab's Pre-mounts go on first, in order, then it on its own mount; what they wore comes back. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void playingPutsThePreMountsOnFirst(GameTestHelper helper) {
        registerHeld();
        ServerPlayer player = player(helper);
        IESEntity.of(player).addESMount(new ESMount("hat", EMPTY, ESMountFlags.ADDITIVE));
        SandboxLevel sandbox = Simulations.start(player, HELD, SimulationMode.PLAY, SimulationStage.FLAT);
        try {
            assertEq(
                    helper,
                    "⭐ the body and the hat, then the weapon on the main hand; the one with no prefab left out",
                    HELD_WORN,
                    IESEntity.of(player).esMounts());
            Simulations.stop(player);
            assertEq(
                    helper,
                    "what they wore is back, alone",
                    List.of(new ESMount("hat", EMPTY, ESMountFlags.ADDITIVE)),
                    IESEntity.of(player).esMounts());
        } finally {
            leave(helper, player);
        }
        succeedWhenGone(helper, sandbox.dimension());
    }

    /**
     * Placed, with one of its Pre-mounts the body, the body put down wears them and the prefab on its own mount, worn
     * as the prefab says: the Worn As picked for a run is Play's.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void placingPutsThePreMountsOnTheBody(GameTestHelper helper) {
        registerHeld();
        ServerPlayer player = player(helper);
        SandboxLevel sandbox = Simulations.start(
                player,
                HELD,
                SimulationMode.PLACE_PROP,
                SimulationStage.FLAT,
                new SimulationStage.Options(Optional.empty(), Optional.empty(), ESMountFlags.SKIN));
        helper.startSequence()
                .thenWaitUntil(() -> assertEq(
                        helper,
                        "one prop placed",
                        1,
                        placed(sandbox, StudioEntity.class).size()))
                .thenExecute(() -> {
                    try {
                        assertEq(
                                helper,
                                "⭐ wearing them all, in order",
                                HELD_WORN,
                                IESEntity.of(placed(sandbox, StudioEntity.class).getFirst())
                                        .esMounts());
                        Simulations.stop(player);
                    } finally {
                        leave(helper, player);
                    }
                })
                .thenWaitUntil(() -> assertGone(helper, sandbox.dimension()))
                .thenSucceed();
    }

    private static final ResourceLocation HATTED = ResourceLocation.fromNamespaceAndPath("estest", "sim_hatted");

    /**
     * Placed, with none of its Pre-mounts the body, the prefab is the body as it always was — a mob's brain and mover
     * drive only from there — and they are worn over it; its own id, not one, goes unused.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void placingWithNoPreMountOnTheBodyKeepsThePrefabTheBody(GameTestHelper helper) {
        register();
        Prefabs.register(HATTED, () -> {
            ESObject root = new ESObject("Hatted");
            root.setPreMounts(List.of(new PreMount("head", EMPTY.toString(), ESMountFlags.ADDITIVE)));
            root.setPreMountedAs("not one ");
            return root;
        });
        ServerPlayer player = player(helper);
        SandboxLevel sandbox = Simulations.start(player, HATTED, SimulationMode.PLACE_PROP, SimulationStage.FLAT);
        helper.startSequence()
                .thenWaitUntil(() -> assertEq(
                        helper,
                        "one prop placed",
                        1,
                        placed(sandbox, StudioEntity.class).size()))
                .thenExecute(() -> {
                    try {
                        assertEq(
                                helper,
                                "⭐ it the body, the hat over it",
                                List.of(ESMount.body(HATTED), new ESMount("head", EMPTY, ESMountFlags.ADDITIVE)),
                                IESEntity.of(placed(sandbox, StudioEntity.class).getFirst())
                                        .esMounts());
                        Simulations.stop(player);
                    } finally {
                        leave(helper, player);
                    }
                })
                .thenWaitUntil(() -> assertGone(helper, sandbox.dimension()))
                .thenSucceed();
    }

    /** Respawned the way the death screen's button does it: at the sandbox's start, still simulating. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void dyingInTheSandboxRespawnsAtItsStart(GameTestHelper helper) {
        register();
        ServerPlayer player = player(helper);
        ServerLevel home = player.serverLevel();
        SandboxLevel sandbox = Simulations.start(player, EMPTY, SimulationMode.PLACE_PROP, SimulationStage.FLAT);
        player.teleportTo(sandbox, 40, -60, 40, 0f, 0f);
        player.setHealth(0f);
        player.connection.handleClientCommand(
                new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
        ServerPlayer reborn = player.connection.player;
        try {
            assertTrue(helper, "a new player", reborn != player);
            assertTrue(helper, "in the sandbox", reborn.level() == sandbox);
            assertTrue(helper, "at its start", near(reborn.position(), sandbox.start()));
            assertTrue(helper, "still simulating", Simulations.isSimulating(reborn));
            Simulations.stop(reborn);
            assertTrue(helper, "and stopping takes them home", reborn.level() == home);
        } finally {
            leave(helper, reborn);
        }
        succeedWhenGone(helper, sandbox.dimension());
    }

    /**
     * Stopped while dead: respawned first, and the connection serves the new player — {@code PlayerList.respawn}
     * leaves that to its caller. Left on the corpse, the move home would move the corpse and the live player would stay
     * behind, listed beside a second player of the same id.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void stoppingWhileDeadRespawnsFirstAndTheConnectionFollows(GameTestHelper helper) {
        register();
        ServerPlayer player = player(helper);
        ServerLevel home = player.serverLevel();
        Vec3 stood = player.position();
        MinecraftServer server = helper.getLevel().getServer();
        SandboxLevel sandbox = Simulations.start(player, EMPTY, SimulationMode.PLACE_PROP, SimulationStage.FLAT);
        player.setHealth(0f);
        ServerPlayer back = Simulations.stop(player);
        try {
            assertTrue(helper, "a new player", back != player);
            assertTrue(helper, "the one its connection serves", back.connection.player == back);
            // by identity: a respawned player keeps the entity id, and Entity.equals compares ids
            assertTrue(
                    helper,
                    "the one the server lists, alone",
                    server.getPlayerList().getPlayer(back.getUUID()) == back
                            && server.getPlayerList().getPlayers().stream().noneMatch(listed -> listed == player));
            assertTrue(helper, "alive", back.isAlive());
            assertTrue(helper, "home, where they stood", back.level() == home && near(back.position(), stood));
            assertTrue(helper, "no longer simulating", !Simulations.isSimulating(back));
        } finally {
            leave(helper, back);
        }
        succeedWhenGone(helper, sandbox.dimension());
    }

    /** The grid, the cursor and an open container empty into the inventory as the player leaves a level. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void theGridAndTheCursorAreInsideTheSnapshot(GameTestHelper helper) {
        register();
        ServerPlayer player = player(helper);
        player.inventoryMenu.getCraftSlots().setItem(0, new ItemStack(Items.APPLE));
        player.containerMenu.setCarried(new ItemStack(Items.BREAD));
        SandboxLevel sandbox = Simulations.start(player, EMPTY, SimulationMode.PLACE_PROP, SimulationStage.FLAT);
        try {
            player.inventoryMenu.getCraftSlots().setItem(0, new ItemStack(Items.GOLD_NUGGET));
            player.containerMenu.setCarried(new ItemStack(Items.IRON_NUGGET));
            Simulations.stop(player);
            assertEq(
                    helper,
                    "the apple from the grid came home",
                    1,
                    player.getInventory().countItem(Items.APPLE));
            assertEq(
                    helper,
                    "and the bread from the cursor",
                    1,
                    player.getInventory().countItem(Items.BREAD));
            assertEq(
                    helper,
                    "nothing from the sandbox's grid",
                    0,
                    player.getInventory().countItem(Items.GOLD_NUGGET));
            assertEq(helper, "nor from its cursor", 0, player.getInventory().countItem(Items.IRON_NUGGET));
            assertTrue(
                    helper,
                    "the grid and the cursor are empty",
                    player.inventoryMenu.getCraftSlots().isEmpty()
                            && player.containerMenu.getCarried().isEmpty());
        } finally {
            leave(helper, player);
        }
        succeedWhenGone(helper, sandbox.dimension());
    }

    /** A Nether portal works out its destination before the trip, and that builds a portal in the real Nether. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void noPortalWorksInASandbox(GameTestHelper helper) {
        register();
        ServerPlayer player = player(helper);
        var outside = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(3, 2, 3));
        var thrownOutside = EntityType.SNOWBALL.create(helper.getLevel());
        SandboxLevel sandbox = Simulations.start(player, EMPTY, SimulationMode.PLACE_PROP, SimulationStage.FLAT);
        var inside = EntityType.PIG.create(sandbox);
        var thrownInside = EntityType.SNOWBALL.create(sandbox);
        var portal = Blocks.NETHER_PORTAL.defaultBlockState();
        try {
            inside.moveTo(sandbox.start());
            sandbox.addFreshEntity(inside);
            assertTrue(helper, "outside, a pig may use a portal", outside.canUsePortal(false));
            assertTrue(helper, "inside, it may not", !inside.canUsePortal(false));
            assertTrue(helper, "nor may the player", !player.canUsePortal(false));
            // a thrown projectile says yes without asking Entity's canUsePortal: it is the process that is refused
            portal.entityInside(helper.getLevel(), helper.absolutePos(new BlockPos(3, 2, 3)), thrownOutside);
            assertTrue(
                    helper, "outside, a snowball in a portal starts through it", thrownOutside.portalProcess != null);
            portal.entityInside(sandbox, BlockPos.containing(sandbox.start()), thrownInside);
            assertTrue(helper, "inside, it does not", thrownInside.portalProcess == null);
            Simulations.stop(player);
            assertTrue(helper, "home, the player may again", player.canUsePortal(false));
        } finally {
            outside.discard();
            inside.discard();
            thrownOutside.discard();
            thrownInside.discard();
            leave(helper, player);
        }
        succeedWhenGone(helper, sandbox.dimension());
    }

    /** Only the simulating player passes the wall on their trip — not what another mod moves along with them. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aPetFollowingTheTripStaysHome(GameTestHelper helper) {
        register();
        ServerPlayer player = player(helper);
        var pet = helper.spawnWithNoFreeWill(EntityType.WOLF, new BlockPos(2, 2, 2));
        boolean[] tried = {false};
        Consumer<PlayerEvent.PlayerChangedDimensionEvent> follow = event -> {
            if (event.getEntity() == player && player.level() instanceof SandboxLevel into) {
                tried[0] = true;
                pet.changeDimension(new DimensionTransition(
                        into, player.position(), Vec3.ZERO, 0f, 0f, DimensionTransition.DO_NOTHING));
            }
        };
        NeoForge.EVENT_BUS.addListener(
                EventPriority.NORMAL, false, PlayerEvent.PlayerChangedDimensionEvent.class, follow);
        SandboxLevel sandbox = null;
        try {
            sandbox = Simulations.start(player, EMPTY, SimulationMode.PLACE_PROP, SimulationStage.FLAT);
            assertTrue(helper, "a mod tried to bring the pet along", tried[0]);
            assertTrue(helper, "the pet stayed home", pet.level() == helper.getLevel() && !pet.isRemoved());
            Simulations.stop(player);
        } finally {
            NeoForge.EVENT_BUS.unregister(follow);
            pet.discard();
            leave(helper, player);
        }
        succeedWhenGone(helper, sandbox.dimension());
    }

    /**
     * {@code AttributeInstance.load} only adds the saved modifiers: what was added inside comes off, what the save
     * never holds (equipment's) is kept, a base changed inside goes back.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void modifiersAddedInTheSandboxComeOff(GameTestHelper helper) {
        register();
        ServerPlayer player = player(helper);
        var held = ResourceLocation.fromNamespaceAndPath("estest", "sim_held");
        var added = ResourceLocation.fromNamespaceAndPath("estest", "sim_added");
        var linked = ResourceLocation.fromNamespaceAndPath("estest", "sim_linked");
        var damage = player.getAttribute(Attributes.ATTACK_DAMAGE);
        var maxHealth = player.getAttribute(Attributes.MAX_HEALTH);
        var speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        var armor = player.getAttribute(Attributes.ARMOR);
        damage.addTransientModifier(new AttributeModifier(held, 2, AttributeModifier.Operation.ADD_VALUE));
        double health = maxHealth.getValue();
        double armorBase = armor.getBaseValue();
        SandboxLevel sandbox = Simulations.start(player, EMPTY, SimulationMode.PLACE_PROP, SimulationStage.FLAT);
        try {
            maxHealth.addPermanentModifier(new AttributeModifier(added, 10, AttributeModifier.Operation.ADD_VALUE));
            speed.addTransientModifier(
                    new AttributeModifier(linked, 0.5, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            armor.setBaseValue(armorBase + 7);
            Simulations.stop(player);
            assertTrue(helper, "the permanent one added inside is gone", !maxHealth.hasModifier(added));
            assertEq(helper, "max health as it was", health, maxHealth.getValue(), 1e-9);
            assertTrue(helper, "the transient one added inside is gone", !speed.hasModifier(linked));
            assertTrue(helper, "what equipment gave before is kept", damage.hasModifier(held));
            assertEq(helper, "a base changed inside is put back", armorBase, armor.getBaseValue(), 1e-9);
        } finally {
            damage.removeModifier(held);
            leave(helper, player);
        }
        succeedWhenGone(helper, sandbox.dimension());
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void nothingGoesInOrOutButTheSimulation(GameTestHelper helper) {
        register();
        ServerPlayer player = player(helper);
        ServerPlayer stranger = player(helper);
        ServerLevel home = player.serverLevel();
        SandboxLevel sandbox = Simulations.start(player, EMPTY, SimulationMode.PLACE_PROP, SimulationStage.FLAT);
        var pig = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(3, 2, 3));
        try {
            Entity left = player.changeDimension(
                    new DimensionTransition(home, Vec3.ZERO, Vec3.ZERO, 0f, 0f, DimensionTransition.DO_NOTHING));
            assertTrue(helper, "the player cannot walk out", left == null && player.level() == sandbox);
            command(player, "execute in " + home.dimension().location() + " run tp @s 0 100 0");
            assertTrue(helper, "nor be teleported out", player.level() == sandbox);
            Entity went = pig.changeDimension(new DimensionTransition(
                    sandbox, sandbox.start(), Vec3.ZERO, 0f, 0f, DimensionTransition.DO_NOTHING));
            assertTrue(helper, "a pig cannot walk in", went == null && pig.level() == helper.getLevel());
            command(stranger, "execute in " + sandbox.dimension().location() + " run tp @s 0 -60 0");
            assertTrue(helper, "nor another player be teleported in", stranger.level() == home);
            Simulations.stop(player);
            assertTrue(helper, "the simulation's own way out works", player.level() == home);
        } finally {
            pig.discard();
            leave(helper, player);
            leave(helper, stranger);
        }
        succeedWhenGone(helper, sandbox.dimension());
    }

    /** Started again mid-simulation: the running one is stopped first, so what is snapshotted is the real player. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void startingAgainStopsTheRunningSimulationFirst(GameTestHelper helper) {
        register();
        ServerPlayer player = player(helper);
        ServerLevel home = player.serverLevel();
        Vec3 stood = player.position();
        player.getInventory().setItem(0, new ItemStack(Items.DIAMOND, 2));
        SandboxLevel[] sandboxes = new SandboxLevel[3];
        helper.startSequence()
                .thenExecute(() -> {
                    try {
                        sandboxes[0] =
                                Simulations.start(player, EMPTY, SimulationMode.PLACE_PROP, SimulationStage.FLAT);
                        player.getInventory().clearContent();
                        sandboxes[1] =
                                Simulations.start(player, EMPTY, SimulationMode.PLACE_LIVING, SimulationStage.FLAT);
                        assertTrue(helper, "a second sandbox", sandboxes[1] != null && sandboxes[1] != sandboxes[0]);
                        assertTrue(helper, "the player in it", player.level() == sandboxes[1]);
                        assertTrue(helper, "the first closing", sandboxes[0].isClosing());
                        assertEq(
                                helper,
                                "the new mode running",
                                SimulationMode.PLACE_LIVING,
                                Simulations.snapshot(player).mode());
                        Simulations.stop(player);
                        assertTrue(
                                helper,
                                "home, where they stood before the first",
                                player.level() == home && near(player.position(), stood));
                        assertEq(
                                helper,
                                "with what they had before it",
                                2,
                                player.getInventory().getItem(0).getCount());
                    } catch (RuntimeException e) {
                        leave(helper, player);
                        throw e;
                    }
                })
                .thenWaitUntil(() -> {
                    assertGone(helper, sandboxes[0].dimension());
                    assertGone(helper, sandboxes[1].dimension());
                })
                .thenExecute(() -> {
                    try {
                        sandboxes[2] =
                                Simulations.start(player, EMPTY, SimulationMode.PLACE_PROP, SimulationStage.FLAT);
                        // NeoForge keeps a tick-time entry per dimension key for good
                        assertEq(
                                helper,
                                "a free name is used again",
                                sandboxes[0].dimension().location(),
                                sandboxes[2].dimension().location());
                        Simulations.stop(player);
                    } finally {
                        leave(helper, player);
                    }
                })
                .thenWaitUntil(() -> assertGone(helper, sandboxes[2].dimension()))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void twoPlayersSimulateApart(GameTestHelper helper) {
        register();
        ServerPlayer one = player(helper);
        ServerPlayer two = player(helper);
        ServerLevel home = one.serverLevel();
        SandboxLevel first = Simulations.start(one, EMPTY, SimulationMode.PLACE_PROP, SimulationStage.FLAT);
        SandboxLevel second = Simulations.start(two, EMPTY, SimulationMode.PLAY, SimulationStage.FLAT);
        try {
            assertTrue(helper, "a sandbox each", first != second && one.level() == first && two.level() == second);
            assertTrue(
                    helper,
                    "each its owner's",
                    first.owner().equals(one.getUUID()) && second.owner().equals(two.getUUID()));
            Simulations.stop(one);
            assertTrue(helper, "one stopping takes only them home", one.level() == home && two.level() == second);
            assertTrue(helper, "the other still simulating", Simulations.isSimulating(two) && !second.isClosing());
            Simulations.stop(two);
            assertTrue(helper, "then the other", two.level() == home);
        } finally {
            leave(helper, one);
            leave(helper, two);
        }
        helper.succeedWhen(() -> {
            assertGone(helper, first.dimension());
            assertGone(helper, second.dimension());
        });
    }

    /** Woken before the snapshot, as {@code /tp} wakes a sleeper: the real bed is free, and stays free. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aSleeperIsWokenAndTheBedFreed(GameTestHelper helper) {
        register();
        ServerPlayer player = player(helper);
        BlockPos foot = new BlockPos(1, 2, 3);
        BlockPos head = foot.south();
        var bed = Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.SOUTH);
        helper.setBlock(foot, bed.setValue(BedBlock.PART, BedPart.FOOT));
        helper.setBlock(head, bed.setValue(BedBlock.PART, BedPart.HEAD));
        player.startSleeping(helper.absolutePos(head));
        assertTrue(
                helper,
                "asleep, the bed taken",
                player.isSleeping() && helper.getBlockState(head).getValue(BedBlock.OCCUPIED));
        SandboxLevel sandbox = Simulations.start(player, EMPTY, SimulationMode.PLACE_PROP, SimulationStage.FLAT);
        try {
            assertTrue(helper, "awake in the sandbox", player.level() == sandbox && !player.isSleeping());
            assertTrue(helper, "the bed freed", !helper.getBlockState(head).getValue(BedBlock.OCCUPIED));
            Simulations.stop(player);
            assertTrue(helper, "awake at home", player.level() == helper.getLevel() && !player.isSleeping());
            assertTrue(helper, "the bed still free", !helper.getBlockState(head).getValue(BedBlock.OCCUPIED));
        } finally {
            leave(helper, player);
        }
        succeedWhenGone(helper, sandbox.dimension());
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void theCommandsStartAndStop(GameTestHelper helper) {
        register();
        ServerPlayer player = player(helper);
        ServerLevel home = player.serverLevel();
        try {
            command(player, "es sim start estest:sim_missing");
            assertTrue(helper, "a prefab the server cannot read is refused", !Simulations.isSimulating(player));
            command(player, "es sim start " + EMPTY + " place_living");
            SimulationSnapshot running = Simulations.snapshot(player);
            assertTrue(
                    helper,
                    "a named mode is used",
                    running != null
                            && running.mode() == SimulationMode.PLACE_LIVING
                            && player.level() instanceof SandboxLevel);
            command(player, "es sim start " + EMPTY + " nonsense");
            assertTrue(helper, "an unknown mode changes nothing", Simulations.snapshot(player) == running);
            command(player, "es sim stop");
            assertTrue(helper, "stop takes them home", player.level() == home && !Simulations.isSimulating(player));
            command(player, "es sim start " + EMPTY);
            assertEq(
                    helper,
                    "no mode: Play as Player, whatever is on it",
                    SimulationMode.PLAY,
                    Simulations.snapshot(player).mode());
            assertEq(
                    helper,
                    "no stage: superflat",
                    SimulationStage.FLAT,
                    Simulations.snapshot(player).stage());
            command(player, "es sim stop");
            assertTrue(helper, "home again", player.level() == home);
            command(player, "es sim start " + EMPTY + " place_prop nowhere");
            assertTrue(helper, "an unknown stage is refused", !Simulations.isSimulating(player));
            command(player, "es sim start " + EMPTY + " place_prop world");
            assertTrue(
                    helper,
                    "a named stage is used",
                    Simulations.snapshot(player) != null
                            && Simulations.snapshot(player).stage() == SimulationStage.WORLD
                            && player.level() instanceof SandboxLevel copy
                            && copy.source() == home);
            command(player, "es sim stop");
            assertTrue(helper, "and home from it", player.level() == home);
        } finally {
            leave(helper, player);
        }
        helper.succeedWhen(() -> assertTrue(
                helper,
                "no sandbox of theirs is left",
                Sandboxes.all(helper.getLevel().getServer()).stream()
                        .noneMatch(sandbox -> sandbox.owner().equals(player.getUUID()))));
    }

    /**
     * A trip another mod refuses: a start changes nothing; a stop leaves them simulating where they are; a logout keeps
     * the snapshot in the save for the next login, and the sandbox closes anyway.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aRefusedTripLeavesNothingHalfDone(GameTestHelper helper) {
        register();
        ServerPlayer player = player(helper);
        ServerLevel home = player.serverLevel();
        Vec3 stood = player.position();
        GameType mode = player.gameMode.getGameModeForPlayer();
        player.getInventory().setItem(0, new ItemStack(Items.EMERALD, 3));
        boolean[] refusing = {true};
        Consumer<EntityTravelToDimensionEvent> wall = event -> {
            if (refusing[0] && event.getEntity() == player) {
                event.setCanceled(true);
            }
        };
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, EntityTravelToDimensionEvent.class, wall);
        MinecraftServer server = helper.getLevel().getServer();
        SandboxLevel sandbox;
        try {
            assertTrue(
                    helper,
                    "a refused start says so",
                    Simulations.start(player, EMPTY, SimulationMode.PLAY, SimulationStage.FLAT) == null);
            assertTrue(
                    helper,
                    "and changed nothing",
                    player.level() == home
                            && near(player.position(), stood)
                            && player.gameMode.getGameModeForPlayer() == mode
                            && !Simulations.isSimulating(player)
                            && player.getInventory().getItem(0).getCount() == 3);
            var made = Sandboxes.all(server).stream()
                    .filter(level -> level.owner().equals(player.getUUID()))
                    .toList();
            assertTrue(
                    helper,
                    "and the sandbox it made is closing",
                    made.size() == 1 && made.getFirst().isClosing());

            refusing[0] = false;
            sandbox = Simulations.start(player, EMPTY, SimulationMode.PLACE_PROP, SimulationStage.FLAT);
            refusing[0] = true;
            ServerPlayer still = Simulations.stop(player);
            assertTrue(
                    helper,
                    "a refused stop leaves them simulating where they are",
                    still == player
                            && player.level() == sandbox
                            && Simulations.isSimulating(player)
                            && !sandbox.isClosing());

            leave(helper, player);
            assertTrue(
                    helper, "a refused logout keeps the snapshot for the next login", Simulations.isSimulating(player));
            assertTrue(helper, "and closes the sandbox anyway", sandbox.isClosing());
        } finally {
            NeoForge.EVENT_BUS.unregister(wall);
            if (server.getPlayerList().getPlayer(player.getUUID()) == player) {
                leave(helper, player);
            }
        }
        ResourceKey<Level> key = sandbox.dimension();
        helper.succeedWhen(() -> {
            assertGone(helper, key);
            assertTrue(
                    helper,
                    "nothing of theirs left open",
                    Sandboxes.all(server).stream()
                            .noneMatch(level -> level.owner().equals(player.getUUID())));
        });
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void leavingTheServerMidSimulationIsUndoneBeforeTheSave(GameTestHelper helper) {
        register();
        ServerPlayer player = player(helper);
        ServerLevel home = player.serverLevel();
        player.getInventory().setItem(0, new ItemStack(Items.EMERALD, 5));
        SandboxLevel sandbox = Simulations.start(player, EMPTY, SimulationMode.PLACE_PROP, SimulationStage.FLAT);
        player.getInventory().clearContent();
        leave(helper, player);
        assertTrue(helper, "home", player.level() == home);
        assertEq(
                helper,
                "with their emeralds",
                5,
                player.getInventory().getItem(0).getCount());
        assertTrue(helper, "no longer simulating", !Simulations.isSimulating(player));
        succeedWhenGone(helper, sandbox.dimension());
    }

    /** A crash mid-simulation: the snapshot was saved with the player, the sandbox is gone. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aSnapshotFoundAtLoginIsPutBack(GameTestHelper helper) {
        register();
        ServerPlayer player = player(helper);
        GameRules rules = player.server.getGameRules();
        boolean keep = rules.getBoolean(GameRules.RULE_KEEPINVENTORY);
        try {
            Vec3 stood = player.position();
            player.getInventory().setItem(0, new ItemStack(Items.GOLD_INGOT, 4));
            CompoundTag before = player.saveWithoutId(new CompoundTag());
            ResourceKey<Level> gone = ResourceKey.create(
                    Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "sim/crashed"));
            // and a game rule the simulation changed, saved with the world as it was changed
            CompoundTag serverWide = new CompoundTag();
            serverWide.putBoolean(ServerWideValues.gameRuleKey(GameRules.RULE_KEEPINVENTORY), keep);
            rules.getRule(GameRules.RULE_KEEPINVENTORY).set(!keep, player.server);
            player.setData(
                    ESAttachments.SIMULATION,
                    new SimulationSnapshot(
                            before,
                            Map.of(),
                            helper.getLevel().dimension(),
                            stood,
                            player.getYRot(),
                            player.getXRot(),
                            EMPTY,
                            SimulationMode.PLACE_PROP,
                            SimulationStage.FLAT,
                            Optional.empty(),
                            gone,
                            serverWide));
            player.getInventory().clearContent();
            player.teleportTo(helper.getLevel(), stood.x + 6, stood.y, stood.z + 6, 0f, 0f);

            NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedInEvent(player));

            assertTrue(helper, "where they stood before", near(player.position(), stood));
            assertEq(
                    helper,
                    "with their gold",
                    4,
                    player.getInventory().getItem(0).getCount());
            assertEq(helper, "the game rule as it was", keep, rules.getBoolean(GameRules.RULE_KEEPINVENTORY));
            assertTrue(helper, "and the snapshot used up", !Simulations.isSimulating(player));
        } finally {
            rules.getRule(GameRules.RULE_KEEPINVENTORY).set(keep, player.server);
            leave(helper, player);
        }
        helper.succeed();
    }

    /**
     * What the whole server shares, changed from the editor's runtime tools (doc 63 §11.20): kept the first time — a
     * second change does not overwrite the original — and put back when the simulation stops. Changed and put back
     * within one tick: every test on the server shares these.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void whatTheServerSharesComesBackWhenTheSimulationStops(GameTestHelper helper) {
        register();
        ServerPlayer player = player(helper);
        MinecraftServer server = player.server;
        Difficulty difficulty = server.getWorldData().getDifficulty();
        Difficulty other = difficulty == Difficulty.HARD ? Difficulty.EASY : Difficulty.HARD;
        // never peaceful, which clears every level's monsters
        Difficulty third =
                difficulty != Difficulty.EASY && other != Difficulty.EASY ? Difficulty.EASY : Difficulty.NORMAL;
        float rate = server.tickRateManager().tickrate();
        boolean keep = server.getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY);
        SandboxLevel sandbox = Simulations.start(player, EMPTY, SimulationMode.PLACE_PROP, SimulationStage.FLAT);
        try {
            assertTrue(helper, "a sandbox was made", sandbox != null);
            // twice, and not back: what comes back is the first original, not the last
            SimulationTweaks.setDifficulty(player, third);
            SimulationTweaks.setDifficulty(player, other);
            SimulationTweaks.setSpeed(player, 0.5f);
            SimulationTweaks.setGameRule(player, GameRules.RULE_KEEPINVENTORY, !keep);
            SimulationTweaks.setGameRule(player, GameRules.RULE_KEEPINVENTORY, keep);
            SimulationTweaks.setGameRule(player, GameRules.RULE_KEEPINVENTORY, !keep);
            assertEq(
                    helper,
                    "the difficulty changed",
                    other,
                    server.getWorldData().getDifficulty());
            assertEq(
                    helper, "half the speed", rate / 2, server.tickRateManager().tickrate(), 1e-4f);
            assertEq(helper, "the rule changed", !keep, server.getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY));
            assertEq(
                    helper,
                    "three kept",
                    3,
                    Simulations.snapshot(player).serverWide().size());
            Simulations.stop(player);
            assertEq(
                    helper,
                    "the difficulty back",
                    difficulty,
                    server.getWorldData().getDifficulty());
            assertEq(helper, "the speed back", rate, server.tickRateManager().tickrate(), 1e-4f);
            assertEq(
                    helper,
                    "the rule back, as it was before the first change",
                    keep,
                    server.getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY));
            // a click the server only gets to after the end: nothing would put it back
            SimulationTweaks.setDifficulty(player, other);
            SimulationTweaks.setSpeed(player, 0.5f);
            assertEq(
                    helper,
                    "not simulating: the difficulty left alone",
                    difficulty,
                    server.getWorldData().getDifficulty());
            assertEq(helper, "and the speed", rate, server.tickRateManager().tickrate(), 1e-4f);
        } finally {
            server.setDifficulty(difficulty, true);
            server.tickRateManager().setTickRate(rate);
            server.getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(keep, server);
            leave(helper, player);
        }
        if (sandbox == null) {
            helper.succeed();
        } else {
            succeedWhenGone(helper, sandbox.dimension());
        }
    }

    /** Logged out mid-simulation: what the whole server shares is put back as they go, before the world is saved. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void whatTheServerSharesComesBackAtALogout(GameTestHelper helper) {
        register();
        ServerPlayer player = player(helper);
        MinecraftServer server = player.server;
        Difficulty difficulty = server.getWorldData().getDifficulty();
        Difficulty other = difficulty == Difficulty.HARD ? Difficulty.EASY : Difficulty.HARD;
        SandboxLevel sandbox = Simulations.start(player, EMPTY, SimulationMode.PLACE_PROP, SimulationStage.FLAT);
        boolean left = false;
        try {
            assertTrue(helper, "a sandbox was made", sandbox != null);
            SimulationTweaks.setDifficulty(player, other);
            assertEq(
                    helper,
                    "the difficulty changed",
                    other,
                    server.getWorldData().getDifficulty());
            leave(helper, player);
            left = true;
            assertEq(
                    helper,
                    "back as they logged out",
                    difficulty,
                    server.getWorldData().getDifficulty());
        } finally {
            server.setDifficulty(difficulty, true);
            if (!left) {
                leave(helper, player);
            }
        }
        succeedWhenGone(helper, sandbox.dimension());
    }

    /**
     * A respawn leaves the corpse with the snapshot and the sandbox it died in: an editor still holding on to it gets no
     * sandbox there, and changes nothing the whole server shares — nothing would ever put it back.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aRespawnsCorpseHasNoSandboxAndChangesNothingShared(GameTestHelper helper) {
        register();
        ServerPlayer corpse = player(helper);
        MinecraftServer server = corpse.server;
        Difficulty difficulty = server.getWorldData().getDifficulty();
        Difficulty other = difficulty == Difficulty.HARD ? Difficulty.EASY : Difficulty.HARD;
        op(corpse);
        SandboxLevel sandbox = Simulations.start(corpse, EMPTY, SimulationMode.PLACE_PROP, SimulationStage.FLAT);
        corpse.setHealth(0f);
        corpse.connection.handleClientCommand(
                new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
        ServerPlayer reborn = corpse.connection.player;
        try {
            assertTrue(helper, "a new player", reborn != corpse);
            assertTrue(helper, "theirs is the sandbox", Simulations.ownSandbox(reborn) == sandbox);
            assertTrue(
                    helper,
                    "the corpse still has its snapshot and its level",
                    Simulations.isSimulating(corpse) && corpse.level() == sandbox);
            assertTrue(helper, "but no sandbox of its own", Simulations.ownSandbox(corpse) == null);
            SimulationTweaks.setDifficulty(corpse, other);
            assertEq(
                    helper,
                    "and changes nothing shared",
                    difficulty,
                    server.getWorldData().getDifficulty());
            Simulations.stop(reborn);
        } finally {
            server.setDifficulty(difficulty, true);
            deop(reborn);
            leave(helper, reborn);
        }
        succeedWhenGone(helper, sandbox.dimension());
    }

    /** What the whole server shares, kept in a snapshot, comes through a save; a snapshot that changed none has no field. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void whatTheServerSharesIsKeptThroughASave(GameTestHelper helper) {
        SimulationSnapshot kept =
                SimulationSnapshot.NONE.keeping(ServerWideValues.DIFFICULTY, StringTag.valueOf("hard"));
        Tag saved = SimulationSnapshot.CODEC.encodeStart(NbtOps.INSTANCE, kept).getOrThrow();
        assertEq(
                helper,
                "read back",
                "hard",
                SimulationSnapshot.CODEC
                        .parse(NbtOps.INSTANCE, saved)
                        .getOrThrow()
                        .serverWide()
                        .getString(ServerWideValues.DIFFICULTY));
        Tag bare = SimulationSnapshot.CODEC
                .encodeStart(NbtOps.INSTANCE, SimulationSnapshot.NONE)
                .getOrThrow();
        assertTrue(helper, "no field for none", bare instanceof CompoundTag tag && !tag.contains("server_wide"));
        assertTrue(
                helper,
                "and read back as none",
                SimulationSnapshot.CODEC
                        .parse(NbtOps.INSTANCE, bare)
                        .getOrThrow()
                        .serverWide()
                        .isEmpty());
        helper.succeed();
    }

    /** The time and the weather the editor sets are the sandbox's own: the overworld's stay as they are. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void theTimeAndTheWeatherSetAreTheSandboxsOwn(GameTestHelper helper) {
        register();
        ServerPlayer player = player(helper);
        ServerLevel overworld = player.server.overworld();
        long time = overworld.getDayTime();
        boolean raining = overworld.getLevelData().isRaining();
        SandboxLevel sandbox = Simulations.start(player, EMPTY, SimulationMode.PLACE_PROP, SimulationStage.FLAT);
        try {
            assertTrue(helper, "a sandbox was made", sandbox != null);
            long night = Math.floorMod(time, 24000) < 12000 ? 18000 : 6000;
            SimulationTweaks.Weather weather =
                    raining ? SimulationTweaks.Weather.CLEAR : SimulationTweaks.Weather.THUNDER;
            SimulationTweaks.setTimeOfDay(sandbox, night);
            SimulationTweaks.setWeather(sandbox, weather);
            assertEq(helper, "the sandbox's time set", night, SimulationTweaks.timeOfDay(sandbox));
            assertEq(helper, "its weather", weather, SimulationTweaks.weather(sandbox));
            assertEq(helper, "the overworld's time as it was", time, overworld.getDayTime());
            assertEq(
                    helper, "and its weather", raining, overworld.getLevelData().isRaining());
            sandbox.setDayTimePerTick(4f);
            assertTrue(helper, "a day length of its own", overworld.getDayTimePerTick() != 4f);
            Simulations.stop(player);
        } finally {
            leave(helper, player);
        }
        succeedWhenGone(helper, sandbox.dimension());
    }

    /** Logged in with their sandbox still open — a logout whose move home was refused: put back, and it closes. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aSandboxStillOpenAtLoginIsClosed(GameTestHelper helper) {
        register();
        ServerPlayer player = player(helper);
        ServerLevel home = player.serverLevel();
        SandboxLevel sandbox = Simulations.start(player, EMPTY, SimulationMode.PLACE_PROP, SimulationStage.FLAT);
        try {
            NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedInEvent(player));
            assertTrue(helper, "home", player.level() == home && !Simulations.isSimulating(player));
            assertTrue(helper, "the sandbox closing", sandbox.isClosing());
        } finally {
            leave(helper, player);
        }
        succeedWhenGone(helper, sandbox.dimension());
    }

    /**
     * A copy of the world (doc 63 §6): entered where the player stands, with what is around them — a block placed this
     * very tick, a pig — and nothing done in it reaches the world.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aCopyOfTheWorldHasWhatIsAroundThePlayer(GameTestHelper helper) {
        register();
        ServerPlayer player = player(helper);
        ServerLevel home = player.serverLevel();
        Vec3 stood = player.position();
        BlockPos marker = helper.absolutePos(new BlockPos(2, 2, 2));
        helper.setBlock(new BlockPos(2, 2, 2), Blocks.DIAMOND_BLOCK);
        // stood on something: put in the air, the world's pig fell for the ticks it ran before its copy was looked
        // at, and the two were compared a few hundredths apart
        helper.setBlock(new BlockPos(3, 1, 3), Blocks.STONE);
        var pig = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(3, 2, 3));
        SandboxLevel sandbox = Simulations.start(player, EMPTY, SimulationMode.PLAY, SimulationStage.WORLD);
        Entity[] copy = new Entity[1];
        List<CompletableFuture<? extends ChunkEntities<?>>> reread = new ArrayList<>();
        helper.startSequence()
                .thenExecute(() -> {
                    try {
                        assertTrue(
                                helper,
                                "in a copy of the world",
                                sandbox != null
                                        && player.level() == sandbox
                                        && sandbox.source() == home
                                        && sandbox.dimensionType() == home.dimensionType());
                        assertTrue(
                                helper,
                                "where they stood, looking as they did",
                                near(player.position(), stood)
                                        && Math.abs(player.getYRot() - 30f) < 1e-3f
                                        && Math.abs(player.getXRot() - 10f) < 1e-3f);
                        assertEq(helper, "the world's clock", home.getDayTime(), sandbox.getDayTime());
                        assertEq(
                                helper,
                                "a block placed this tick, before anything was saved",
                                Blocks.DIAMOND_BLOCK,
                                sandbox.getBlockState(marker).getBlock());
                    } catch (RuntimeException e) {
                        pig.discard();
                        leave(helper, player);
                        throw e;
                    }
                })
                .thenWaitUntil(() -> {
                    copy[0] = sandbox.getEntity(pig.getUUID());
                    assertTrue(helper, "the pig, copied", copy[0] != null);
                })
                .thenExecute(() -> {
                    try {
                        assertTrue(
                                helper,
                                "a copy where the pig is (copy at " + copy[0].position() + ", the pig at "
                                        + pig.position() + ", ticked " + copy[0].tickCount + " / " + pig.tickCount
                                        + ")",
                                copy[0] != pig && copy[0].position().distanceTo(pig.position()) < 1e-3);
                        sandbox.setBlockAndUpdate(marker, Blocks.AIR.defaultBlockState());
                        copy[0].discard();
                        // its chunk's entities read again: the copy's own record, not the world's pig. Not joined:
                        // they are read into entities on the server thread
                        sandbox.save(null, false, false);
                        reread.add(((PersistentEntitySectionManagerAccessor)
                                        ((ServerLevelEntitiesAccessor) (Object) sandbox).entitystudio$entityManager())
                                .entitystudio$permanentStorage()
                                .loadEntities(new ChunkPos(pig.blockPosition())));
                        assertEq(
                                helper,
                                "the world keeps its block",
                                Blocks.DIAMOND_BLOCK,
                                home.getBlockState(marker).getBlock());
                        assertTrue(helper, "and its pig", pig.isAlive() && pig.level() == home);
                    } catch (RuntimeException e) {
                        pig.discard();
                        leave(helper, player);
                        throw e;
                    }
                })
                // an assertion above fails the test but not the sequence, whose next step runs in the same tick: an
                // empty list here would crash the whole server rather than report it
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "read again",
                        !reread.isEmpty() && reread.getFirst().isDone()))
                .thenExecute(() -> {
                    try {
                        assertTrue(
                                helper,
                                "a copy gone stays gone",
                                reread.getFirst()
                                        .join()
                                        .getEntities()
                                        .noneMatch(entity -> entity instanceof Entity loaded
                                                && loaded.getUUID().equals(pig.getUUID())));
                        Simulations.stop(player);
                        assertTrue(helper, "home", player.level() == home && near(player.position(), stood));
                    } finally {
                        pig.discard();
                        leave(helper, player);
                    }
                })
                .thenWaitUntil(() -> assertGone(helper, sandbox.dimension()))
                .thenSucceed();
    }

    /**
     * A chunk the copy has not loaded is the world's when it is asked for — as it was the moment the copy was made, though
     * world generation still holds it (it was generated this very tick); once the copy has changed and saved it, the copy
     * reads its own, and the world's is as it was.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aChunkTheCopyChangesIsItsOwnFromThenOn(GameTestHelper helper) {
        register();
        ServerPlayer player = player(helper);
        ServerLevel home = player.serverLevel();
        ChunkPos far = new ChunkPos(player.chunkPosition().x + 40, player.chunkPosition().z);
        BlockPos gold =
                far.getMiddleBlockPosition(helper.absolutePos(BlockPos.ZERO).getY());
        home.setBlockAndUpdate(gold, Blocks.GOLD_BLOCK.defaultBlockState());
        SandboxLevel sandbox = Simulations.start(player, EMPTY, SimulationMode.PLACE_PROP, SimulationStage.WORLD);
        try {
            ChunkMap own = sandbox.getChunkSource().chunkMap;
            assertTrue(
                    helper,
                    "not in the copy's own storage",
                    own.read(far).join().isEmpty());
            assertTrue(
                    helper,
                    "but read from the world's",
                    ((ChunkMapAccessor) own).entitystudio$readChunk(far).join().isPresent());
            assertEq(
                    helper,
                    "with the world's gold in it",
                    Blocks.GOLD_BLOCK,
                    sandbox.getBlockState(gold).getBlock());
            sandbox.setBlockAndUpdate(gold, Blocks.AIR.defaultBlockState());
            sandbox.save(null, true, false);
            assertTrue(
                    helper,
                    "changed and saved, the copy has its own",
                    own.read(far).join().isPresent());
            assertEq(
                    helper,
                    "and the world's gold is where it was",
                    Blocks.GOLD_BLOCK,
                    home.getBlockState(gold).getBlock());
            Simulations.stop(player);
        } finally {
            home.setBlockAndUpdate(gold, Blocks.AIR.defaultBlockState());
            leave(helper, player);
        }
        succeedWhenGone(helper, sandbox.dimension());
    }

    /** Died in a copy entered in mid-air: back on the floor under the start, not up there to fall again. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void dyingInACopyRespawnsOnTheFloorUnderTheStart(GameTestHelper helper) {
        register();
        ServerPlayer player = player(helper);
        Vec3 hovering = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 8, 1)));
        player.teleportTo(helper.getLevel(), hovering.x, hovering.y, hovering.z, 30f, 10f);
        SandboxLevel sandbox = Simulations.start(player, EMPTY, SimulationMode.PLACE_PROP, SimulationStage.WORLD);
        player.setHealth(0f);
        player.connection.handleClientCommand(
                new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
        ServerPlayer reborn = player.connection.player;
        try {
            BlockPos feet = reborn.blockPosition();
            assertTrue(helper, "in the copy", reborn.level() == sandbox);
            assertTrue(
                    helper,
                    "under the start: " + reborn.position(),
                    feet.getX() == BlockPos.containing(hovering).getX()
                            && feet.getZ() == BlockPos.containing(hovering).getZ()
                            && reborn.getY() < hovering.y - 1);
            assertTrue(
                    helper,
                    "standing on its floor",
                    !sandbox.getBlockState(feet.below())
                            .getCollisionShape(sandbox, feet.below())
                            .isEmpty());
            Simulations.stop(reborn);
            assertTrue(
                    helper,
                    "home, where they hovered",
                    reborn.level() == helper.getLevel() && near(reborn.position(), hovering));
        } finally {
            leave(helper, reborn);
        }
        succeedWhenGone(helper, sandbox.dimension());
    }

    /**
     * Placed in a copy, the prefab stands in front of the player on the copy's ground — here a wall the world has where
     * it would stand, which it is set on top of rather than inside.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aPrefabPlacedInACopyStandsOnItsGround(GameTestHelper helper) {
        register();
        ServerPlayer player = player(helper);
        ServerLevel home = player.serverLevel();
        Vec3 ahead = player.position()
                .add(Vec3.directionFromRotation(0f, player.getYRot()).scale(5));
        BlockPos wall = BlockPos.containing(ahead);
        home.setBlockAndUpdate(wall, Blocks.STONE.defaultBlockState());
        home.setBlockAndUpdate(wall.above(), Blocks.STONE.defaultBlockState());
        SandboxLevel sandbox = Simulations.start(player, EMPTY, SimulationMode.PLACE_LIVING, SimulationStage.WORLD);
        helper.startSequence()
                .thenWaitUntil(() -> assertEq(
                        helper,
                        "one living body",
                        1,
                        placed(sandbox, StudioLivingEntity.class).size()))
                .thenExecute(() -> {
                    try {
                        Entity body = placed(sandbox, StudioLivingEntity.class).getFirst();
                        Vec3 flat = new Vec3(body.getX() - sandbox.start().x, 0, body.getZ() - sandbox.start().z);
                        assertTrue(
                                helper,
                                "in front of the player: " + flat,
                                flat.length() > 4
                                        && flat.length() < 6
                                        && flat.normalize().dot(Vec3.directionFromRotation(0f, sandbox.startYaw()))
                                                > 0.9);
                        assertEq(helper, "up out of the wall, onto it", wall.above(2), body.blockPosition());
                        BlockPos feet = body.blockPosition();
                        assertTrue(
                                helper,
                                "not inside anything",
                                sandbox.getBlockState(feet)
                                        .getCollisionShape(sandbox, feet)
                                        .isEmpty());
                        Simulations.stop(player);
                    } finally {
                        home.setBlockAndUpdate(wall, Blocks.AIR.defaultBlockState());
                        home.setBlockAndUpdate(wall.above(), Blocks.AIR.defaultBlockState());
                        leave(helper, player);
                    }
                })
                .thenWaitUntil(() -> assertGone(helper, sandbox.dimension()))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aSandboxHasItsOwnClockAndFlatGround(GameTestHelper helper) {
        ServerPlayer owner = player(helper);
        MinecraftServer server = helper.getLevel().getServer();
        SandboxLevel sandbox = Sandboxes.create(server, SimulationStage.FLAT, SimulationMode.PLAY, owner);
        try {
            long overworldTime = server.overworld().getDayTime();
            assertEq(helper, "noon", 6000L, sandbox.getDayTime());
            sandbox.setDayTime(18000);
            assertEq(helper, "its clock moved", 18000L, sandbox.getDayTime());
            assertEq(
                    helper,
                    "the world's did not",
                    overworldTime,
                    server.overworld().getDayTime());
            assertTrue(helper, "a flat sky", sandbox.isFlat());
            BlockPos start = BlockPos.containing(sandbox.start());
            assertEq(
                    helper,
                    "standing on grass",
                    Blocks.GRASS_BLOCK,
                    sandbox.getBlockState(start.below()).getBlock());
            assertTrue(helper, "with air above", sandbox.getBlockState(start).isAir());
            assertEq(
                    helper,
                    "bedrock under it all",
                    Blocks.BEDROCK,
                    sandbox.getBlockState(start.below(4)).getBlock());
        } finally {
            Sandboxes.close(sandbox);
            leave(helper, owner);
        }
        succeedWhenGone(helper, sandbox.dimension());
    }

    /**
     * What is in the sandbox's own queue as it closes is run, and while its chunks can still be read: the last step of
     * an entity chunk's load may be there (C2ME puts it there), and the close waits for it. A chunk asked for off the
     * server thread is Minecraft's way into that queue; a read from a closed storage never ends.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aClosingSandboxRunsItsTasksWhileItsStorageIsOpen(GameTestHelper helper) {
        ServerPlayer owner = player(helper);
        MinecraftServer server = helper.getLevel().getServer();
        SandboxLevel sandbox = Sandboxes.create(server, SimulationStage.FLAT, SimulationMode.PLAY, owner);
        ChunkMapAccessor chunks = (ChunkMapAccessor) sandbox.getChunkSource().chunkMap;
        int[] queued = {0};
        List<CompletableFuture<?>> reads = new ArrayList<>();
        // every tick, ahead of the sandboxes' own: the last one queued is still there as it closes
        Consumer<ServerTickEvent.Post> eachTick = event -> {
            if (server.getLevel(sandbox.dimension()) == sandbox) {
                queued[0]++;
                CompletableFuture.supplyAsync(
                                () -> sandbox.getChunkSource().getChunkFuture(999, 999, ChunkStatus.FULL, false))
                        .join()
                        .thenRun(() -> reads.add(chunks.entitystudio$readChunk(new ChunkPos(999, 999))));
            }
        };
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, false, ServerTickEvent.Post.class, eachTick);
        Sandboxes.close(sandbox);
        leave(helper, owner);
        helper.startSequence()
                .thenWaitUntil(() -> assertGone(helper, sandbox.dimension()))
                .thenExecute(() -> {
                    NeoForge.EVENT_BUS.unregister(eachTick);
                    assertTrue(helper, "asked while it closed", queued[0] > 0);
                    assertEq(helper, "every task run", queued[0], reads.size());
                })
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "every one of them with its storage open",
                        reads.stream().allMatch(CompletableFuture::isDone)))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aDroppedBodyLivesByWhatItWears(GameTestHelper helper) {
        assertTrue(helper, "nothing on it: a prop", !Simulations.placedAlive(new ESObject("x")));
        ESObject controls = new ESObject("controls");
        ESObject child = new ESObject("child");
        child.addComponent(new PlayerInputComponent());
        controls.addChild(child);
        assertTrue(helper, "someone's controls, anywhere in it: living", Simulations.placedAlive(controls));
        ESObject brain = new ESObject("brain");
        brain.addComponent(new AIControllerComponent());
        assertTrue(helper, "a brain: living", Simulations.placedAlive(brain));
        ESObject abilities = new ESObject("abilities");
        abilities.addComponent(new AbilitySystemComponent());
        assertTrue(helper, "abilities alone: living", Simulations.placedAlive(abilities));
        helper.succeed();
    }

    /**
     * Placed, the prefab's own mount id is used only when one of its Pre-mounts is the body: only then is one that is
     * not an id said to be left out.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aPlacedBodyMindsItsOwnIdOnlyUnderAnother(GameTestHelper helper) {
        register();
        ESObject hatted = new ESObject("Hatted");
        hatted.setPreMounts(List.of(new PreMount("head", EMPTY.toString(), ESMountFlags.ADDITIVE)));
        hatted.setPreMountedAs("not one ");
        List<PreMounts.Issue> leftOut = new ArrayList<>();
        Simulations.placed(HATTED, hatted, leftOut);
        assertEq(helper, "⭐ the body itself: its own id unused, nothing said", List.of(), leftOut);
        ESObject held = new ESObject("Held");
        held.setPreMounts(List.of(new PreMount(ESMount.BODY, EMPTY.toString(), ESMountFlags.SKIN)));
        held.setPreMountedAs("not one ");
        Simulations.placed(HELD, held, leftOut);
        assertEq(
                helper,
                "⭐ over another body: said",
                List.of(new PreMounts.Issue(PreMounts.OWN, PreMounts.Problem.BAD_ID, "not one ")),
                leftOut);
        helper.succeed();
    }

    /**
     * A start where vanilla's {@code /tp} puts nobody, or past the border the sandbox will have (the edit level's, for
     * a scene being edited), is refused before anything changes; otherwise a chunk is made out there and the player
     * put past the border. Above the build height is a place, as for {@code /tp}.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aStartOutOfTheWorldIsRefused(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        MinecraftServer server = helper.getLevel().getServer();
        try {
            for (Vec3 out : List.of(
                    new Vec3(1e9, 70, 0),
                    new Vec3(0, 70, -1e9),
                    new Vec3(0, 1e9, 0),
                    new Vec3(0, -1e9, 0),
                    new Vec3(30_000_000.5, 70, 0))) {
                assertTrue(helper, "refused: " + out, refusedToStartAt(player, out));
            }
            assertTrue(helper, "nothing made for any", nothingOf(server, player));
            assertTrue(
                    helper,
                    "and nobody went anywhere",
                    !Simulations.isSimulating(player) && player.level() == helper.getLevel());
            SceneEditing.Spot above =
                    new SceneEditing.Spot(new Vec3(0.5, helper.getLevel().getMaxBuildHeight() + 100, 0.5), 0f, 0f);
            assertTrue(
                    helper,
                    "above the build height, a place",
                    Simulations.isStartSpot(player, SimulationStage.SCENE, above));
            // let past the spot check, it fails for want of a scene being edited: the others failed on their spots
            SandboxLevel started = Simulations.start(
                    player,
                    SimulationPayloads.NO_PREFAB,
                    SimulationMode.PLAY,
                    SimulationStage.SCENE,
                    SimulationStage.Options.from(above));
            assertTrue(helper, "a start from there let past it", started == null);
        } catch (RuntimeException e) {
            leave(helper, player);
            throw e;
        }
        // a scene being edited: its edit level's border, which a world's may have made small
        BoundingBox bounds =
                new BoundingBox(-8, SceneBackground.FLAT_SURFACE_Y, -8, 7, SceneBackground.FLAT_SURFACE_Y + 8, 7);
        SandboxLevel edit =
                SceneGameTest.open(player, new SceneSettings(SceneBackground.FLAT, bounds, 6000), SceneTerrain.EMPTY);
        if (edit == null) {
            leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        ResourceKey<Level> key = edit.dimension();
        try {
            edit.getWorldBorder().setCenter(0, 0);
            edit.getWorldBorder().setSize(32);
            double y = SceneBackground.FLAT_SURFACE_Y + 1;
            SceneEditing.Spot inside = new SceneEditing.Spot(new Vec3(8, y, 8), 0f, 0f);
            assertTrue(
                    helper,
                    "inside its border, a place",
                    Simulations.isStartSpot(player, SimulationStage.SCENE, inside));
            assertTrue(helper, "past it, refused", refusedToStartAt(player, new Vec3(40, y, 0)));
            assertTrue(helper, "still editing it", SceneEditing.editLevel(player) == edit);
            assertTrue(helper, "nothing made", nothingOf(server, player));
        } finally {
            leave(helper, SceneEditing.close(player));
            SceneRecovery.delete(SceneGameTest.keptFor(player));
        }
        helper.succeedWhen(() -> assertGone(helper, key));
    }

    /** Whether starting {@code player}'s scene played from {@code at} is refused as no place to start. */
    private static boolean refusedToStartAt(ServerPlayer player, Vec3 at) {
        SceneEditing.Spot spot = new SceneEditing.Spot(at, 0f, 0f);
        if (Simulations.isStartSpot(player, SimulationStage.SCENE, spot)) {
            return false;
        }
        try {
            Simulations.start(
                    player,
                    SimulationPayloads.NO_PREFAB,
                    SimulationMode.PLAY,
                    SimulationStage.SCENE,
                    SimulationStage.Options.from(spot));
            return false;
        } catch (IllegalArgumentException expected) {
            return true;
        }
    }

    /** Whether no simulation sandbox of {@code player}'s is there. */
    private static boolean nothingOf(MinecraftServer server, ServerPlayer player) {
        return Sandboxes.all(server).stream()
                .noneMatch(level -> level.purpose() == SandboxPurpose.SIMULATION
                        && level.owner().equals(player.getUUID()));
    }

    /**
     * What the server says of its ticks (a pause, a Frame Skip, the Resume as a simulation stops into an edit level,
     * anyone's {@code /tick}) goes to every player, so one in a frozen sandbox is told after it, each time, that their
     * level stands still: their client goes by what it heard last.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void oneInAFrozenSandboxIsToldItStandsStillAfterTheServersTicks(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        BoundingBox bounds =
                new BoundingBox(-8, SceneBackground.FLAT_SURFACE_Y, -8, 7, SceneBackground.FLAT_SURFACE_Y + 8, 7);
        SandboxLevel edit =
                SceneGameTest.open(player, new SceneSettings(SceneBackground.FLAT, bounds, 6000), SceneTerrain.EMPTY);
        if (edit == null) {
            leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        ResourceKey<Level> key = edit.dimension();
        EmbeddedChannel channel =
                (EmbeddedChannel) player.connection.getConnection().channel();
        ServerTickRateManager rates = helper.getLevel().getServer().tickRateManager();
        List<ClientboundTickingStatePacket> states = new ArrayList<>();
        List<ClientboundTickingStepPacket> steps = new ArrayList<>();
        helper.startSequence()
                // what arriving sent goes out at the end of its tick
                .thenIdle(1)
                .thenExecute(() -> {
                    channel.outboundMessages().clear();
                    // within the one step: a server left frozen would stop the GameTests with it
                    try {
                        rates.setFrozen(true);
                        rates.stepGameIfPaused(1);
                    } finally {
                        rates.setFrozen(false);
                    }
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    try {
                        for (Object sent : channel.outboundMessages()) {
                            if (sent instanceof ClientboundTickingStatePacket state) {
                                states.add(state);
                            } else if (sent instanceof ClientboundTickingStepPacket step) {
                                steps.add(step);
                            }
                        }
                        assertTrue(
                                helper,
                                "told the server goes on",
                                states.stream().anyMatch(state -> !state.isFrozen()));
                        assertTrue(helper, "and steps a tick", steps.stream().anyMatch(step -> step.tickSteps() > 0));
                        assertTrue(
                                helper,
                                "told last that their level stands still",
                                states.getLast().isFrozen());
                        assertEq(helper, "and steps nothing", 0, steps.getLast().tickSteps());
                    } finally {
                        leave(helper, SceneEditing.close(player));
                        SceneRecovery.delete(SceneGameTest.keptFor(player));
                    }
                })
                .thenWaitUntil(() -> assertGone(helper, key))
                .thenSucceed();
    }
}
