package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.MountOverrides;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.scene.SceneBackground;
import com.lowdragmc.entitystudio.runtime.scene.SceneClip;
import com.lowdragmc.entitystudio.runtime.scene.SceneClips;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditing;
import com.lowdragmc.entitystudio.runtime.scene.SceneFile;
import com.lowdragmc.entitystudio.runtime.scene.SceneLoader;
import com.lowdragmc.entitystudio.runtime.scene.SceneObjects;
import com.lowdragmc.entitystudio.runtime.scene.ScenePlacing;
import com.lowdragmc.entitystudio.runtime.scene.SceneRecovery;
import com.lowdragmc.entitystudio.runtime.scene.SceneSettings;
import com.lowdragmc.entitystudio.runtime.scene.SceneTerrain;
import com.lowdragmc.entitystudio.runtime.simulation.EntityData;
import com.lowdragmc.entitystudio.runtime.simulation.PlayerTrips;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import com.lowdragmc.entitystudio.runtime.simulation.Sandboxes;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationMode;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationNetwork;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationPayloads;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationStage;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.ServerOpListEntry;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.payload.SyncAttachmentsPayload;
import net.neoforged.neoforge.network.registration.ChannelAttributes;
import org.jetbrains.annotations.Nullable;

/** A scene's terrain, and its edit level: made of it, frozen, entered and left as the player was (doc 65 §10.3). */
@GameTestHolder(EntityStudio.MODID)
public final class SceneGameTest {

    /** Edit levels are the server's: kept apart from the other tests' mock players and levels. */
    private static final String BATCH = "es_scene";

    /**
     * The tests building a body's tree from the server's library as {@link MountOverridesGameTest#installLamp} installs
     * it: apart from the batch's others, some of which install a library of their own, which would take the lamp away
     * from a tree still to be built.
     */
    private static final String LAMP_BATCH = "es_scene_lamp";
    /** A level closes once its chunk system is idle, by the clock, while a GameTest server does not sleep. */
    static final int CLOSE_TICKS = 20_000;

    static ServerPlayer player(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        Set<ResourceLocation> channels =
                ChannelAttributes.getOrCreateCommonChannels(player.connection.getConnection(), ConnectionProtocol.PLAY);
        channels.add(SyncAttachmentsPayload.TYPE.id());
        Vec3 at = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 2, 1)));
        player.teleportTo(helper.getLevel(), at.x, at.y, at.z, 30f, 10f);
        return player;
    }

    static void leave(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    /** A scene never saved, made of {@code terrain}; its unsaved changes kept under {@link #keptFor} the player. */
    @Nullable
    static SandboxLevel open(ServerPlayer player, SceneSettings settings, SceneTerrain terrain) {
        return open(player, settings, new SceneEditing.Contents(terrain, SceneObjects.read(new ListTag())));
    }

    @Nullable
    static SandboxLevel open(ServerPlayer player, SceneSettings settings, SceneEditing.Contents contents) {
        return SceneEditing.open(player, Optional.empty(), settings, contents, keptFor(player), false);
    }

    /** Each test's own: a test that leaves with blocks unsaved deletes what was kept. */
    static String keptFor(ServerPlayer player) {
        return "gametest+" + player.getUUID();
    }

    private static Path folder(MinecraftServer server, ResourceKey<Level> key) {
        return DimensionType.getStorageFolder(key, server.getWorldPath(LevelResource.ROOT));
    }

    static void assertGone(GameTestHelper helper, ResourceKey<Level> key) {
        MinecraftServer server = helper.getLevel().getServer();
        assertTrue(helper, "the edit level is unloaded", server.getLevel(key) == null);
        assertTrue(helper, "and its folder deleted", !Files.exists(folder(server, key)));
    }

    /** A small build at the test's origin: stone floor, a chest with something in it, a lamp; air above. */
    private static BoundingBox build(GameTestHelper helper) {
        for (int x = 0; x < 3; x++) {
            for (int z = 0; z < 3; z++) {
                helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
            }
        }
        helper.setBlock(new BlockPos(1, 2, 1), Blocks.CHEST);
        if (helper.getBlockEntity(new BlockPos(1, 2, 1)) instanceof ChestBlockEntity chest) {
            chest.setItem(0, new ItemStack(Items.DIAMOND, 5));
        }
        helper.setBlock(new BlockPos(0, 2, 0), Blocks.GLOWSTONE);
        return BoundingBox.fromCorners(
                helper.absolutePos(new BlockPos(0, 1, 0)), helper.absolutePos(new BlockPos(2, 4, 2)));
    }

    /** What is inside the bounds comes back as it was written, block entities and all; nothing outside is the scene's. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void terrainComesBackAsItWasWritten(GameTestHelper helper) {
        BoundingBox bounds = build(helper);
        ServerLevel level = helper.getLevel();
        CompoundTag written = SceneTerrain.capture(level, bounds).write(level.registryAccess());
        SceneTerrain read = SceneTerrain.read(written, level.registryAccess());

        BlockPos.betweenClosedStream(bounds)
                .forEach(pos -> assertEq(helper, "the block at " + pos, level.getBlockState(pos), read.blockAt(pos)));
        BlockPos chest = helper.absolutePos(new BlockPos(1, 2, 1));
        CompoundTag saved = read.blockEntityAt(chest);
        assertTrue(helper, "the chest's save came back", saved != null);
        assertTrue(helper, "with the diamonds in it", saved.toString().contains("minecraft:diamond"));
        BlockPos outside = helper.absolutePos(new BlockPos(3, 1, 0));
        if (outside.getX() >> 4 == bounds.maxX() >> 4 && outside.getZ() >> 4 == bounds.minZ() >> 4) {
            assertEq(
                    helper,
                    "a cell of the same section outside the bounds",
                    SceneTerrain.OUTSIDE,
                    read.blockAt(outside));
        }
        assertEq(
                helper,
                "a section the bounds do not touch has nothing",
                SceneTerrain.OUTSIDE,
                read.blockAt(outside.offset(64, 0, 0)));
        helper.succeed();
    }

    /**
     * A section all one block — the air high above a build — only partly inside the bounds: the cells outside them are
     * not the scene's, and the level's own section is left as it was. (A palette with no room for {@link
     * SceneTerrain#OUTSIDE} is where 1.21.1's container copy goes wrong: the copy grows the level's container instead.)
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aSectionOfOneBlockPartlyInsideIsCapturedAlone(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos above = helper.absolutePos(new BlockPos(0, 40, 0));
        BlockPos sectionOrigin = new BlockPos(above.getX() & ~15, above.getY() & ~15, above.getZ() & ~15);
        var section = level.getChunkAt(sectionOrigin).getSection(level.getSectionIndex(sectionOrigin.getY()));
        assertTrue(helper, "the section above the test is all air, as the test needs", section.hasOnlyAir());
        BoundingBox bounds = BoundingBox.fromCorners(sectionOrigin.offset(4, 4, 4), sectionOrigin.offset(8, 8, 8));

        SceneTerrain captured = SceneTerrain.capture(level, bounds);
        SceneTerrain read = SceneTerrain.read(captured.write(level.registryAccess()), level.registryAccess());
        for (SceneTerrain terrain : new SceneTerrain[] {captured, read}) {
            assertEq(
                    helper,
                    "inside the bounds, the air",
                    Blocks.AIR.defaultBlockState(),
                    terrain.blockAt(sectionOrigin.offset(6, 6, 6)));
            assertEq(helper, "outside them, not the scene's", SceneTerrain.OUTSIDE, terrain.blockAt(sectionOrigin));
        }
        assertTrue(
                helper,
                "the level's section left as it was",
                section.hasOnlyAir() && level.getBlockState(sectionOrigin).isAir());
        helper.succeed();
    }

    /**
     * The scene is on its background where it was captured, its chest still full; the background around it; the level
     * frozen; the player in creative, flying — and back as they were when it closes, the level gone.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void anEditLevelIsTheSceneOnItsBackgroundAndFrozen(GameTestHelper helper) {
        BoundingBox bounds = build(helper);
        ServerLevel home = helper.getLevel();
        SceneTerrain terrain = SceneTerrain.capture(home, bounds);
        ServerPlayer player = player(helper);
        Vec3 stood = player.position();
        GameType mode = player.gameMode.getGameModeForPlayer();
        player.getInventory().setItem(0, new ItemStack(Items.EMERALD, 2));

        SceneSettings settings = new SceneSettings(SceneBackground.FLAT, bounds, 6000);
        SandboxLevel level = open(player, settings, terrain);
        ResourceKey<Level> key;
        try {
            assertTrue(helper, "an edit level was made", level != null);
            key = level.dimension();
            assertTrue(helper, "the player is in it", player.level() == level);
            assertEq(helper, "in creative", GameType.CREATIVE, player.gameMode.getGameModeForPlayer());
            assertTrue(helper, "flying", player.getAbilities().flying);
            assertTrue(helper, "nothing runs in it", !level.tickRateManager().runsNormally());
            assertTrue(helper, "while the world goes on", home.tickRateManager().runsNormally());
            BlockPos.betweenClosedStream(bounds)
                    .forEach(pos -> assertEq(
                            helper, "the scene's block at " + pos, home.getBlockState(pos), level.getBlockState(pos)));
            BlockPos chest = helper.absolutePos(new BlockPos(1, 2, 1));
            assertTrue(
                    helper,
                    "the chest made with its diamonds",
                    level.getBlockEntity(chest) instanceof ChestBlockEntity made
                            && made.getItem(0).is(Items.DIAMOND)
                            && made.getItem(0).getCount() == 5);
            BlockPos away = new BlockPos(bounds.maxX() + 40, SceneBackground.FLAT_SURFACE_Y, bounds.maxZ() + 40);
            assertEq(
                    helper,
                    "the background's grass away from it",
                    Blocks.GRASS_BLOCK,
                    level.getBlockState(away).getBlock());
            Pig pig = EntityType.PIG.create(level);
            pig.moveTo(Vec3.atBottomCenterOf(away.above()));
            level.addFreshEntity(pig);
            assertTrue(
                    helper, "an entity in it is frozen", level.tickRateManager().isEntityFrozen(pig));
        } catch (RuntimeException e) {
            leave(helper, player);
            throw e;
        }
        ServerPlayer back = SceneEditing.close(player);
        try {
            assertTrue(helper, "no longer editing", !SceneEditing.isEditing(back));
            assertTrue(helper, "home", back.level() == home);
            assertTrue(helper, "where they stood", back.position().distanceToSqr(stood) < 1e-4);
            assertEq(helper, "in their own game mode", mode, back.gameMode.getGameModeForPlayer());
            assertTrue(
                    helper,
                    "with their emeralds",
                    back.getInventory().getItem(0).is(Items.EMERALD));
        } finally {
            leave(helper, back);
        }
        helper.succeedWhen(() -> assertGone(helper, key));
    }

    /** Respawned in an edit level as it was gone into: creative and flying. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void respawnedInItAsItWasGoneInto(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        BoundingBox bounds =
                new BoundingBox(-8, SceneBackground.FLAT_SURFACE_Y, -8, 7, SceneBackground.FLAT_SURFACE_Y + 8, 7);
        SandboxLevel level = open(player, new SceneSettings(SceneBackground.FLAT, bounds, 6000), SceneTerrain.EMPTY);
        if (level == null) {
            leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        ResourceKey<Level> key = level.dimension();
        ServerPlayer reborn = player;
        try {
            player.setGameMode(GameType.SURVIVAL);
            reborn = PlayerTrips.respawn(player);
            assertTrue(helper, "respawned in the edit level", reborn.level() == level);
            assertEq(helper, "in creative again", GameType.CREATIVE, reborn.gameMode.getGameModeForPlayer());
            assertTrue(helper, "flying again", reborn.getAbilities().flying);
        } finally {
            leave(helper, reborn);
        }
        helper.succeedWhen(() -> assertGone(helper, key));
    }

    /** A block placed and broken: each a step; undone, redone, the level's blocks follow, its revision counting. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void blockChangesAreStepsThatUndoAndRedo(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        BoundingBox bounds =
                new BoundingBox(-8, SceneBackground.FLAT_SURFACE_Y, -8, 7, SceneBackground.FLAT_SURFACE_Y + 8, 7);
        SandboxLevel level = open(player, new SceneSettings(SceneBackground.FLAT, bounds, 6000), SceneTerrain.EMPTY);
        if (level == null) {
            leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        ResourceKey<Level> key = level.dimension();
        BlockPos at = new BlockPos(0, SceneBackground.FLAT_SURFACE_Y + 1, 0);
        int[] revision = new int[1];
        helper.startSequence()
                .thenExecute(() -> {
                    revision[0] = SceneEditing.revision(player);
                    level.setBlockAndUpdate(at, Blocks.OAK_PLANKS.defaultBlockState());
                })
                .thenIdle(1)
                .thenExecute(() ->
                        assertEq(helper, "the placing was a step", revision[0] + 1, SceneEditing.revision(player)))
                .thenExecute(() -> assertTrue(helper, "step 1 undone", SceneEditing.undo(player, 1)))
                .thenExecute(() -> assertTrue(
                        helper,
                        "the block is gone again",
                        level.getBlockState(at).isAir()))
                .thenIdle(1)
                .thenExecute(() -> assertEq(
                        helper,
                        "the undo itself made no step, only counted",
                        revision[0] + 2,
                        SceneEditing.revision(player)))
                .thenExecute(() -> assertTrue(helper, "and redone", SceneEditing.redo(player, 1)))
                .thenExecute(() -> assertEq(
                        helper,
                        "the planks are back",
                        Blocks.OAK_PLANKS,
                        level.getBlockState(at).getBlock()))
                .thenExecute(() -> assertTrue(helper, "a step never made is not there", !SceneEditing.undo(player, 99)))
                .thenExecute(() -> leave(helper, player))
                .thenWaitUntil(() -> assertTrue(helper, "logging out took them out", !SceneEditing.isEditing(player)))
                .thenExecute(() -> SceneRecovery.delete(keptFor(player)))
                .thenWaitUntil(() -> assertGone(helper, key))
                .thenSucceed();
    }

    /**
     * A block written into the chunk itself, as a building mod writes many at once, is a step as one placed is. Water
     * a chunk's generation left to settle, flowing as the chunk starts ticking, is no step: the level being made.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void whatIsBuiltIsAStepWhatGenerationSettlesIsNot(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        BoundingBox bounds =
                new BoundingBox(-8, SceneBackground.FLAT_SURFACE_Y, -8, 7, SceneBackground.FLAT_SURFACE_Y + 8, 7);
        SandboxLevel level = open(player, new SceneSettings(SceneBackground.FLAT, bounds, 6000), SceneTerrain.EMPTY);
        if (level == null) {
            leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        ResourceKey<Level> key = level.dimension();
        BlockPos written = new BlockPos(0, SceneBackground.FLAT_SURFACE_Y + 1, 0);
        BlockPos water = new BlockPos(4, SceneBackground.FLAT_SURFACE_Y + 1, 4);
        int[] revision = new int[1];
        helper.startSequence()
                .thenExecute(() -> {
                    revision[0] = SceneEditing.revision(player);
                    level.getChunkAt(written).setBlockState(written, Blocks.STONE.defaultBlockState(), false);
                })
                .thenIdle(1)
                .thenExecute(() -> assertEq(
                        helper,
                        "a block written to the chunk is a step",
                        revision[0] + 1,
                        SceneEditing.revision(player)))
                .thenExecute(() -> level.setBlockAndUpdate(water, Blocks.WATER.defaultBlockState()))
                .thenIdle(1)
                .thenExecute(() -> {
                    revision[0] = SceneEditing.revision(player);
                    assertTrue(
                            helper,
                            "the water still, the level frozen",
                            level.getBlockState(water.east()).isAir());
                    // as a chunk read from its save is given what its generation left to settle: a loaded chunk's
                    // markPosForPostprocessing only warns
                    var chunk = level.getChunkAt(water);
                    chunk.addPackedPostProcess(
                            ProtoChunk.packOffsetCoordinates(water), chunk.getSectionIndex(water.getY()));
                    chunk.postProcessGeneration();
                    assertTrue(
                            helper,
                            "the water flowed as the chunk settled",
                            level.getFluidState(water.east()).is(FluidTags.WATER));
                })
                .thenIdle(1)
                .thenExecute(() -> assertEq(helper, "and that was no step", revision[0], SceneEditing.revision(player)))
                .thenExecute(() -> leave(helper, player))
                .thenExecute(() -> SceneRecovery.delete(keptFor(player)))
                .thenWaitUntil(() -> assertGone(helper, key))
                .thenSucceed();
    }

    /**
     * Leaving the world with blocks unsaved keeps them; a level made of what was kept is unsaved from the start, so
     * leaving it keeps them again. A save leaves nothing kept once its file is written — not when only read — and
     * bounds grown after it, over blocks the file lacks, are unsaved again.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void leavingWithBlocksUnsavedKeepsThem(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        BoundingBox bounds =
                new BoundingBox(-8, SceneBackground.FLAT_SURFACE_Y, -8, 7, SceneBackground.FLAT_SURFACE_Y + 8, 7);
        SceneSettings settings = new SceneSettings(SceneBackground.FLAT, bounds, 6000);
        String kept = keptFor(player);
        BlockPos at = new BlockPos(0, SceneBackground.FLAT_SURFACE_Y + 1, 0);
        // the bounds grown after opening, as the editor says: what is built there is kept too
        BlockPos beyond = new BlockPos(0, SceneBackground.FLAT_SURFACE_Y + 12, 0);
        BoundingBox grown = new BoundingBox(-8, SceneBackground.FLAT_SURFACE_Y, -8, 7, beyond.getY(), 7);
        ServerPlayer[] others = new ServerPlayer[3];
        SandboxLevel level = open(player, settings, SceneTerrain.EMPTY);
        if (level == null) {
            leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        helper.startSequence()
                .thenExecute(() -> {
                    SceneEditing.settingsChanged(player, settings.withBounds(grown), kept);
                    level.setBlockAndUpdate(at, Blocks.OAK_PLANKS.defaultBlockState());
                    level.setBlockAndUpdate(beyond, Blocks.GLASS.defaultBlockState());
                })
                .thenIdle(1)
                .thenExecute(() -> leave(helper, player))
                .thenExecute(() -> {
                    CompoundTag file = SceneRecovery.read(kept);
                    assertTrue(helper, "kept when the world was left", file != null);
                    SceneTerrain terrain = SceneTerrain.read(
                            SceneFile.terrain(file), helper.getLevel().registryAccess());
                    assertEq(
                            helper,
                            "the planks in it",
                            Blocks.OAK_PLANKS,
                            terrain.blockAt(at).getBlock());
                    assertEq(
                            helper,
                            "and the glass in the grown bounds",
                            Blocks.GLASS,
                            terrain.blockAt(beyond).getBlock());
                    assertEq(
                            helper,
                            "with the bounds the editor last said",
                            grown,
                            SceneFile.settings(file).bounds());
                })
                .thenExecute(() -> {
                    ServerPlayer back = player(helper);
                    SceneEditing.Contents restored = SceneEditing.readKept(back.server, kept);
                    SceneRecovery.delete(kept);
                    SandboxLevel again = SceneEditing.open(
                            back, Optional.empty(), settings.withBounds(grown), restored, keptFor(back), true);
                    assertTrue(helper, "made of what was kept", again != null);
                    assertEq(
                            helper,
                            "the planks back",
                            Blocks.OAK_PLANKS,
                            again.getBlockState(at).getBlock());
                    leave(helper, back);
                    assertTrue(
                            helper,
                            "untouched, still unsaved: kept again on leaving",
                            SceneRecovery.exists(keptFor(back)));
                    SceneRecovery.delete(keptFor(back));
                })
                .thenExecute(() -> {
                    for (int i = 0; i < 3; i++) {
                        others[i] = player(helper);
                        SandboxLevel built = open(others[i], settings, SceneTerrain.EMPTY);
                        assertTrue(helper, "another level was made", built != null);
                        built.setBlockAndUpdate(at, Blocks.STONE.defaultBlockState());
                    }
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    // read for a save whose file was never written: still unsaved
                    assertTrue(helper, "read", SceneEditing.captureTerrain(others[0], bounds) != null);
                    leave(helper, others[0]);
                    assertTrue(helper, "a save that failed: kept", SceneRecovery.exists(keptFor(others[0])));
                    SceneRecovery.delete(keptFor(others[0]));

                    SceneEditing.Captured read = SceneEditing.captureTerrain(others[1], bounds);
                    SceneEditing.saved(others[1], Optional.empty(), read.revision(), settings, keptFor(others[1]));
                    leave(helper, others[1]);
                    assertTrue(helper, "saved: nothing kept", !SceneRecovery.exists(keptFor(others[1])));

                    read = SceneEditing.captureTerrain(others[2], bounds);
                    SceneEditing.saved(others[2], Optional.empty(), read.revision(), settings, keptFor(others[2]));
                    SceneEditing.settingsChanged(others[2], settings.withBounds(grown), keptFor(others[2]));
                    leave(helper, others[2]);
                    assertTrue(
                            helper,
                            "the bounds grown after saving, over blocks the file lacks: kept",
                            SceneRecovery.exists(keptFor(others[2])));
                    SceneRecovery.delete(keptFor(others[2]));
                })
                .thenSucceed();
    }

    /**
     * A block entity of the scene's whose chunk is not ticking yet waits as a save, not built: saving the scene keeps
     * it all the same, the chest's diamonds with it.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aBlockEntityNotYetBuiltIsSavedWithTheScene(GameTestHelper helper) {
        BoundingBox bounds = build(helper);
        SceneTerrain terrain = SceneTerrain.capture(helper.getLevel(), bounds);
        ServerPlayer player = player(helper);
        SandboxLevel level = open(player, new SceneSettings(SceneBackground.FLAT, bounds, 6000), terrain);
        if (level == null) {
            leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        ResourceKey<Level> key = level.dimension();
        BlockPos chest = helper.absolutePos(new BlockPos(1, 2, 1));
        try {
            assertTrue(
                    helper,
                    "the chest is still a save waiting in its chunk, as the test needs",
                    !level.getChunkAt(chest).getBlockEntities().containsKey(chest)
                            && level.getChunkAt(chest).getBlockEntitiesPos().contains(chest));
            CompoundTag saved = SceneTerrain.capture(level, bounds).blockEntityAt(chest);
            assertTrue(helper, "saved with the scene", saved != null);
            assertTrue(helper, "with the diamonds in it", saved.toString().contains("minecraft:diamond"));
        } finally {
            leave(helper, player);
        }
        helper.succeedWhen(() -> assertGone(helper, key));
    }

    static final BoundingBox SMALL =
            new BoundingBox(-8, SceneBackground.FLAT_SURFACE_Y, -8, 7, SceneBackground.FLAT_SURFACE_Y + 8, 7);

    /** NaN when it is not there: an assertion fails, nothing throws. */
    private static double xOf(ServerLevel level, UUID id) {
        Entity entity = level.getEntity(id);
        return entity == null ? Double.NaN : entity.getX();
    }

    private static CompoundTag pigAt(ServerLevel level, double x, double y, double z) {
        Pig pig = EntityType.PIG.create(level);
        pig.moveTo(x, y, z, 0f, 0f);
        return SceneObjects.save(pig);
    }

    /**
     * An entity made in the edit level — as an egg hatches one — moved by the editor, taken out: each a step that undoes
     * and redoes, the same object coming back, and what a save reads of the scene following. Made the tick the level is
     * opened, which here is before its chunk is shown: no lookup by id finds it then, and it is a step all the same.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void objectsComeAndGoAsSteps(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        SandboxLevel level = open(player, new SceneSettings(SceneBackground.FLAT, SMALL, 6000), SceneTerrain.EMPTY);
        if (level == null) {
            leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        ResourceKey<Level> key = level.dimension();
        double y = SceneBackground.FLAT_SURFACE_Y + 1;
        Pig made = EntityType.PIG.create(level);
        made.moveTo(0.5, y, 0.5, 0f, 0f);
        UUID id = made.getUUID();
        int[] revision = new int[1];
        helper.startSequence()
                .thenExecute(() -> {
                    revision[0] = SceneEditing.revision(player);
                    level.addFreshEntity(made);
                })
                .thenIdle(1)
                .thenWaitUntil(() -> assertTrue(helper, "its chunk shown", level.getEntity(id) != null))
                .thenExecute(() -> {
                    assertEq(helper, "putting it down was a step", revision[0] + 1, SceneEditing.revision(player));
                    assertEq(
                            helper,
                            "a save has it",
                            1,
                            SceneEditing.captureTerrain(player, SMALL).objects().size());
                    assertTrue(helper, "undone", SceneEditing.undo(player, 1));
                    assertTrue(helper, "it is gone", level.getEntity(id) == null);
                    assertEq(
                            helper,
                            "and a save has nothing",
                            0,
                            SceneEditing.captureTerrain(player, SMALL).objects().size());
                    assertTrue(helper, "redone", SceneEditing.redo(player, 1));
                    assertTrue(helper, "back, the same object", level.getEntity(id) instanceof Pig);
                })
                .thenExecute(() -> {
                    // what the editor's Move does: the body noted as it is, then put there
                    Entity body = level.getEntity(id);
                    assertTrue(helper, "there to move", body != null);
                    SceneEditing.entityChanging(level, body.getId());
                    Simulations.moveTo(body, new Vec3(3.5, y, 3.5), 90f, 0f);
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    assertTrue(helper, "moved", Math.abs(xOf(level, id) - 3.5) < 1e-6);
                    assertTrue(helper, "moving it was step 2", SceneEditing.undo(player, 2));
                    assertTrue(helper, "back where it stood", Math.abs(xOf(level, id) - 0.5) < 1e-6);
                })
                .thenExecute(() -> {
                    // what the editor's Delete does
                    Entity body = level.getEntity(id);
                    assertTrue(helper, "there to take out", body != null);
                    SceneEditing.entityChanging(level, body.getId());
                    body.discard();
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    assertTrue(helper, "taken out", level.getEntity(id) == null);
                    assertTrue(helper, "taking it out was step 3", SceneEditing.undo(player, 3));
                    assertTrue(helper, "put back", level.getEntity(id) instanceof Pig);
                })
                .thenExecute(() -> leave(helper, player))
                .thenExecute(() -> SceneRecovery.delete(keptFor(player)))
                .thenWaitUntil(() -> assertGone(helper, key))
                .thenSucceed();
    }

    /**
     * The editor's Add Entity in a scene's edit level: an entity of the type, made as a summoned one is, put down where
     * asked — one of the scene's objects, and a step. A type no command may summon, one there is not, a place out of
     * reach: nothing.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void anEntityOfAnyTypeIsAddedAsAStep(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        SandboxLevel level = open(player, new SceneSettings(SceneBackground.FLAT, SMALL, 6000), SceneTerrain.EMPTY);
        if (level == null) {
            leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        ResourceKey<Level> key = level.dimension();
        Vec3 at = new Vec3(2.5, SceneBackground.FLAT_SURFACE_Y + 1, 2.5);
        ResourceLocation cowType = BuiltInRegistries.ENTITY_TYPE.getKey(EntityType.COW);
        Entity[] cow = new Entity[1];
        helper.startSequence()
                .thenExecute(() -> {
                    op(player);
                    try {
                        SimulationNetwork.spawn(player, BuiltInRegistries.ENTITY_TYPE.getKey(EntityType.PLAYER), at);
                        SimulationNetwork.spawn(player, ResourceLocation.fromNamespaceAndPath("estest", "none"), at);
                        SimulationNetwork.spawn(player, cowType, at.add(500, 0, 0));
                    } finally {
                        deop(player);
                    }
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    // anything put down, seen or not, would have been a step
                    assertEq(helper, "nothing put down", 0, SceneEditing.revision(player));
                    op(player);
                    try {
                        SimulationNetwork.spawn(player, cowType, at);
                    } finally {
                        deop(player);
                    }
                })
                .thenWaitUntil(() -> {
                    List<Cow> found = level.getEntitiesOfClass(Cow.class, AABB.ofSize(at, 2, 2, 2));
                    assertEq(helper, "a cow where asked", 1, found.size());
                    cow[0] = found.getFirst();
                })
                .thenExecute(() -> {
                    assertTrue(
                            helper,
                            "made as a summoned one is",
                            cow[0].getType() == EntityType.COW
                                    && ((Cow) cow[0])
                                                    .getAttribute(Attributes.FOLLOW_RANGE)
                                                    .getModifier(
                                                            ResourceLocation.withDefaultNamespace("random_spawn_bonus"))
                                            != null);
                })
                // a step is made at the tick's end: the cow can be found in the very tick it was put down
                .thenWaitUntil(() -> assertEq(helper, "putting it down a step", 1, SceneEditing.revision(player)))
                .thenExecute(() -> {
                    ListTag saved = SceneEditing.captureTerrain(player, SMALL).objects();
                    assertEq(helper, "the scene has it", 1, saved.size());
                    assertEq(
                            helper,
                            "that one",
                            cow[0].getUUID(),
                            saved.getCompound(0).getUUID(Entity.UUID_TAG));
                    assertTrue(helper, "undone", SceneEditing.undo(player, 1));
                    assertTrue(helper, "gone", cow[0].isRemoved());
                })
                .thenExecute(() -> leave(helper, player))
                .thenExecute(() -> SceneRecovery.delete(keptFor(player)))
                .thenWaitUntil(() -> assertGone(helper, key))
                .thenSucceed();
    }

    private static void op(ServerPlayer player) {
        player.server.getPlayerList().getOps().add(new ServerOpListEntry(player.getGameProfile(), 2, false));
    }

    private static void deop(ServerPlayer player) {
        player.server.getPlayerList().getOps().remove(player.getGameProfile());
    }

    /**
     * A scene's objects, as its file has them, are made with their chunks — not as steps, the scene being as it was —
     * and a save reads back those inside the bounds.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void objectsAreMadeWithTheirChunksAndSaved(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        double y = SceneBackground.FLAT_SURFACE_Y + 1;
        CompoundTag inside = pigAt(helper.getLevel(), 1.5, y, 1.5);
        CompoundTag outside = pigAt(helper.getLevel(), 30.5, y, 1.5);
        ListTag file = new ListTag();
        file.add(inside);
        file.add(outside);
        SandboxLevel level = open(
                player,
                new SceneSettings(SceneBackground.FLAT, SMALL, 6000),
                new SceneEditing.Contents(SceneTerrain.EMPTY, SceneObjects.read(file)));
        if (level == null) {
            leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        ResourceKey<Level> key = level.dimension();
        UUID insideId = inside.getUUID(Entity.UUID_TAG);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(
                        helper, "made with its chunk, the same object", level.getEntity(insideId) instanceof Pig))
                .thenIdle(1)
                .thenExecute(() -> {
                    assertEq(helper, "not a step: the scene as it was", 0, SceneEditing.revision(player));
                    ListTag saved = SceneEditing.captureTerrain(player, SMALL).objects();
                    assertEq(helper, "only the one inside the bounds saved", 1, saved.size());
                    assertEq(helper, "that one", insideId, saved.getCompound(0).getUUID(Entity.UUID_TAG));
                })
                .thenExecute(() -> leave(helper, player))
                .thenWaitUntil(() -> assertGone(helper, key))
                .thenSucceed();
    }

    /**
     * Play on a scene runs a copy of its edit level as it stands, unsaved changes and all, the player in it as they
     * play; what is done there stays there, and Stop goes back into the edit level as it was.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aSceneIsSimulatedOnACopyOfItsEditLevel(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        SandboxLevel edit = open(player, new SceneSettings(SceneBackground.FLAT, SMALL, 6000), SceneTerrain.EMPTY);
        if (edit == null) {
            leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        ResourceKey<Level> editKey = edit.dimension();
        BlockPos at = new BlockPos(0, SceneBackground.FLAT_SURFACE_Y + 1, 0);
        edit.setBlockAndUpdate(at, Blocks.OAK_PLANKS.defaultBlockState());
        ServerPlayer[] now = {player};
        Object[] sim = new Object[1];
        helper.startSequence()
                .thenIdle(1)
                .thenExecute(() -> {
                    SandboxLevel copy = Simulations.start(
                            player, SimulationPayloads.NO_PREFAB, SimulationMode.PLAY, SimulationStage.SCENE);
                    assertTrue(helper, "a simulation of the scene", copy != null && copy != edit);
                    sim[0] = copy.dimension();
                    assertTrue(helper, "copied from the edit level", copy.source() == edit);
                    assertTrue(helper, "the player in it", player.level() == copy);
                    assertEq(helper, "playing", GameType.SURVIVAL, player.gameMode.getGameModeForPlayer());
                    assertTrue(helper, "it runs", copy.tickRateManager().runsNormally());
                    assertTrue(helper, "still editing the scene", SceneEditing.isEditing(player));
                    assertEq(
                            helper,
                            "the unsaved planks in it",
                            Blocks.OAK_PLANKS,
                            copy.getBlockState(at).getBlock());
                    copy.setBlockAndUpdate(at, Blocks.AIR.defaultBlockState());
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    now[0] = Simulations.stop(player);
                    assertTrue(helper, "back in the edit level", now[0].level() == edit);
                    assertEq(helper, "in creative again", GameType.CREATIVE, now[0].gameMode.getGameModeForPlayer());
                    assertEq(
                            helper,
                            "the edit level as it was",
                            Blocks.OAK_PLANKS,
                            edit.getBlockState(at).getBlock());
                    assertTrue(helper, "the copy's change no step of the scene's", SceneEditing.revision(now[0]) == 1);
                })
                .thenWaitUntil(() -> {
                    @SuppressWarnings("unchecked")
                    ResourceKey<Level> copyKey = (ResourceKey<Level>) sim[0];
                    assertGone(helper, copyKey);
                })
                .thenExecute(() -> leave(helper, now[0]))
                .thenExecute(() -> SceneRecovery.delete(keptFor(now[0])))
                .thenWaitUntil(() -> assertGone(helper, editKey))
                .thenSucceed();
    }

    /**
     * Leaving the world while simulating a scene goes all the way home: out of the simulation into the edit level, out
     * of the edit level into the world, the player as they were before either.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void leavingFromASceneSimulationGoesAllTheWayHome(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        ResourceKey<Level> home = player.level().dimension();
        GameType mode = player.gameMode.getGameModeForPlayer();
        player.getInventory().setItem(0, new ItemStack(Items.EMERALD, 2));
        SandboxLevel edit = open(player, new SceneSettings(SceneBackground.FLAT, SMALL, 6000), SceneTerrain.EMPTY);
        if (edit == null) {
            leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        ResourceKey<Level> editKey = edit.dimension();
        SandboxLevel copy =
                Simulations.start(player, SimulationPayloads.NO_PREFAB, SimulationMode.WATCH, SimulationStage.SCENE);
        if (copy == null) {
            leave(helper, player);
            helper.fail("a simulation of the scene was made");
            return;
        }
        ResourceKey<Level> copyKey = copy.dimension();
        assertEq(helper, "watching", GameType.SPECTATOR, player.gameMode.getGameModeForPlayer());
        leave(helper, player);
        assertTrue(helper, "simulating no more", !Simulations.isSimulating(player));
        assertTrue(helper, "editing no more", !SceneEditing.isEditing(player));
        assertEq(helper, "home", home, player.level().dimension());
        assertEq(helper, "in their own game mode", mode, player.gameMode.getGameModeForPlayer());
        assertEq(
                helper,
                "their things back",
                Items.EMERALD,
                player.getInventory().getItem(0).getItem());
        helper.succeedWhen(() -> {
            assertGone(helper, copyKey);
            assertGone(helper, editKey);
        });
    }

    /**
     * An edit level closed while a simulation of it is still there stays till that is gone: the copy reads its chunks
     * through to the edit level's save, a chunk it saves as it unloads too, and a read from a closed save never comes
     * back — the server thread waiting on it for good.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void anEditLevelOutlivesItsSimulation(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        SandboxLevel edit = open(player, new SceneSettings(SceneBackground.FLAT, SMALL, 6000), SceneTerrain.EMPTY);
        if (edit == null) {
            leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        ResourceKey<Level> editKey = edit.dimension();
        SandboxLevel copy =
                Simulations.start(player, SimulationPayloads.NO_PREFAB, SimulationMode.WATCH, SimulationStage.SCENE);
        if (copy == null) {
            leave(helper, player);
            helper.fail("a simulation of the scene was made");
            return;
        }
        ResourceKey<Level> copyKey = copy.dimension();
        MinecraftServer server = helper.getLevel().getServer();
        helper.startSequence()
                .thenExecute(() -> Sandboxes.close(edit))
                // long past what an idle level takes to go
                .thenIdle(40)
                .thenExecute(() -> {
                    assertTrue(helper, "the copy still there", server.getLevel(copyKey) == copy);
                    assertTrue(helper, "the edit level waits for it", server.getLevel(editKey) == edit);
                })
                .thenExecute(() -> leave(helper, player))
                .thenWaitUntil(() -> {
                    assertGone(helper, copyKey);
                    assertGone(helper, editKey);
                })
                .thenSucceed();
    }

    /** Dying in a simulation of a scene comes back in the simulation, not in the frozen edit level behind it. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void dyingInASceneSimulationComesBackInIt(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        SandboxLevel edit = open(player, new SceneSettings(SceneBackground.FLAT, SMALL, 6000), SceneTerrain.EMPTY);
        if (edit == null) {
            leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        ResourceKey<Level> editKey = edit.dimension();
        ServerPlayer reborn = player;
        try {
            SandboxLevel copy =
                    Simulations.start(player, SimulationPayloads.NO_PREFAB, SimulationMode.PLAY, SimulationStage.SCENE);
            assertTrue(helper, "a simulation of the scene", copy != null);
            reborn = PlayerTrips.respawn(player);
            assertTrue(helper, "back in the simulation", reborn.level() == copy);
            assertTrue(helper, "still simulating", Simulations.isSimulating(reborn));
        } finally {
            leave(helper, reborn);
        }
        helper.succeedWhen(() -> assertGone(helper, editKey));
    }

    /**
     * The scene's bounds stay loaded while it is edited — the player away in a simulation of it, too: an object there is
     * still in the level to be undone, and the save follows. Bounds moved are held instead.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void theScenesBoundsStayLoadedWhileItIsEdited(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        SceneSettings settings = new SceneSettings(SceneBackground.FLAT, SMALL, 6000);
        SandboxLevel edit = open(player, settings, SceneTerrain.EMPTY);
        if (edit == null) {
            leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        ResourceKey<Level> editKey = edit.dimension();
        Pig made = EntityType.PIG.create(edit);
        made.moveTo(0.5, SceneBackground.FLAT_SURFACE_Y + 1, 0.5, 0f, 0f);
        UUID id = made.getUUID();
        ServerPlayer[] now = {player};
        helper.startSequence()
                .thenExecute(() -> edit.addFreshEntity(made))
                .thenIdle(1)
                .thenWaitUntil(() -> assertTrue(helper, "its chunk shown", edit.getEntity(id) != null))
                .thenExecute(() -> assertTrue(
                        helper,
                        "simulating",
                        Simulations.start(
                                        player,
                                        SimulationPayloads.NO_PREFAB,
                                        SimulationMode.WATCH,
                                        SimulationStage.SCENE)
                                != null))
                // long past what the chunks of a level nobody is in take to unload
                .thenIdle(100)
                .thenExecute(() -> {
                    assertTrue(
                            helper,
                            "the bounds still loaded",
                            edit.getChunkSource().hasChunk(0, 0));
                    assertTrue(helper, "the pig still there", edit.getEntity(id) instanceof Pig);
                    assertTrue(helper, "undone from the simulation", SceneEditing.undo(player, 1));
                    assertTrue(helper, "taken out", edit.getEntity(id) == null);
                    now[0] = Simulations.stop(player);
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    assertTrue(helper, "back in the edit level", now[0].level() == edit);
                    assertTrue(helper, "not come back with its chunk", edit.getEntity(id) == null);
                    assertEq(
                            helper,
                            "nor in a save",
                            0,
                            SceneEditing.captureTerrain(now[0], SMALL).objects().size());
                    BoundingBox far = new BoundingBox(-8, SMALL.minY(), -8, 400, SMALL.maxY(), 7);
                    SceneEditing.settingsChanged(now[0], settings.withBounds(far), keptFor(now[0]));
                })
                .thenWaitUntil(() -> assertTrue(
                        helper, "bounds moved are held", edit.getChunkSource().hasChunk(25, 0)))
                .thenExecute(() -> leave(helper, now[0]))
                .thenExecute(() -> SceneRecovery.delete(keptFor(now[0])))
                .thenWaitUntil(() -> assertGone(helper, editKey))
                .thenSucceed();
    }

    /**
     * Nothing is hurt in an edit level, frozen as it is — a mob killed would lie there dying for good, its loot new
     * objects; {@code /kill} takes an object out as the editor's Delete does, a step that undoes.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void nothingIsHurtInAnEditLevel(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        SandboxLevel edit = open(player, new SceneSettings(SceneBackground.FLAT, SMALL, 6000), SceneTerrain.EMPTY);
        if (edit == null) {
            leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        ResourceKey<Level> key = edit.dimension();
        Vec3 at = new Vec3(1.5, SceneBackground.FLAT_SURFACE_Y + 1, 1.5);
        Pig made = EntityType.PIG.create(edit);
        made.moveTo(at.x, at.y, at.z, 0f, 0f);
        UUID id = made.getUUID();
        helper.startSequence()
                .thenExecute(() -> edit.addFreshEntity(made))
                .thenIdle(1)
                .thenWaitUntil(() -> assertTrue(helper, "its chunk shown", edit.getEntity(id) != null))
                .thenExecute(() -> {
                    assertEq(helper, "putting it down a step", 1, SceneEditing.revision(player));
                    made.hurt(edit.damageSources().playerAttack(player), 5f);
                    assertEq(helper, "a hit hurts it not", made.getMaxHealth(), made.getHealth(), 1e-6f);
                    made.kill();
                    assertTrue(helper, "killed, it is taken out", made.isRemoved());
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    assertEq(helper, "taking it out a step, the hit none", 2, SceneEditing.revision(player));
                    assertTrue(
                            helper,
                            "nothing dropped",
                            edit.getEntitiesOfClass(
                                            Entity.class, AABB.ofSize(at, 8, 8, 8), e -> !(e instanceof ServerPlayer))
                                    .isEmpty());
                    assertTrue(helper, "undone", SceneEditing.undo(player, 2));
                    assertTrue(
                            helper,
                            "back, unhurt",
                            edit.getEntity(id) instanceof Pig pig && pig.getHealth() == pig.getMaxHealth());
                })
                .thenExecute(() -> leave(helper, player))
                .thenExecute(() -> SceneRecovery.delete(keptFor(player)))
                .thenWaitUntil(() -> assertGone(helper, key))
                .thenSucceed();
    }

    /**
     * A body's data changed from the Inspector (doc 65 §10.12): read without its UUID; the parts changed alone, what it
     * moved on to since it was read kept, its UUID kept whatever is asked; a step that undoes. A player's refused, as
     * {@code /data} refuses it, and one not there.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void anEntitysDataIsChangedAPartAtATime(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        SandboxLevel edit = open(player, new SceneSettings(SceneBackground.FLAT, SMALL, 6000), SceneTerrain.EMPTY);
        if (edit == null) {
            leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        ResourceKey<Level> key = edit.dimension();
        Pig made = EntityType.PIG.create(edit);
        made.moveTo(1.5, SceneBackground.FLAT_SURFACE_Y + 1, 1.5, 0f, 0f);
        UUID id = made.getUUID();
        helper.startSequence()
                .thenExecute(() -> edit.addFreshEntity(made))
                .thenIdle(1)
                .thenWaitUntil(() -> assertTrue(helper, "its chunk shown", edit.getEntity(id) != null))
                .thenExecute(() -> {
                    assertEq(helper, "putting it down a step", 1, SceneEditing.revision(player));
                    CompoundTag read = EntityData.read(made);
                    assertTrue(
                            helper,
                            "read without its UUID",
                            !read.contains(Entity.UUID_TAG) && read.contains("Health"));
                    CompoundTag changed = read.copy();
                    changed.putFloat("Health", 4f);
                    changed.putByte("NoAI", (byte) 1);
                    changed.putIntArray(Entity.UUID_TAG, new int[] {1, 2, 3, 4});
                    List<EntityData.Edit> edits = EntityData.diff(read, changed);
                    assertTrue(
                            helper,
                            "refused to one the editor is not for",
                            EntityData.edit(player, made.getId(), edits).isPresent());
                    // moved on since it was read
                    made.setAirSupply(100);
                    op(player);
                    Optional<Component> refused = EntityData.edit(player, made.getId(), edits);
                    deop(player);
                    assertTrue(helper, "made", refused.isEmpty());
                    assertEq(helper, "its health the one asked", 4f, made.getHealth(), 1e-6f);
                    assertTrue(helper, "no AI, as asked", made.isNoAi());
                    assertTrue(helper, "its UUID kept", made.getUUID().equals(id));
                    assertEq(helper, "its air as it moved on to", 100, made.getAirSupply());
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    assertEq(helper, "a step", 2, SceneEditing.revision(player));
                    List<EntityData.Edit> heal = List.of(new EntityData.Edit(List.of("Health"), FloatTag.valueOf(1f)));
                    op(player);
                    boolean playersRefused =
                            EntityData.edit(player, player.getId(), heal).isPresent();
                    boolean goneRefused = EntityData.edit(player, -1, heal).isPresent();
                    deop(player);
                    assertTrue(helper, "a player's refused", playersRefused);
                    assertTrue(helper, "one not there refused", goneRefused);
                    assertTrue(helper, "undone", SceneEditing.undo(player, 2));
                    assertTrue(
                            helper,
                            "back as it was",
                            edit.getEntity(id) instanceof Pig pig
                                    && pig.getHealth() == pig.getMaxHealth()
                                    && !pig.isNoAi());
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    // made again by the undo; where it is moved as the gizmo moves it
                    Entity pig = edit.getEntity(id);
                    CompoundTag now = EntityData.read(pig);
                    CompoundTag far = now.copy();
                    far.put("Pos", doubles(pig.getX() + 500, pig.getY(), pig.getZ()));
                    CompoundTag gone = now.copy();
                    gone.remove("Pos");
                    CompoundTag near = now.copy();
                    near.put("Pos", doubles(pig.getX() + 2, pig.getY(), pig.getZ()));
                    double x = pig.getX();
                    op(player);
                    boolean farRefused = EntityData.edit(player, pig.getId(), EntityData.diff(now, far))
                            .isPresent();
                    boolean goneRefused = EntityData.edit(player, pig.getId(), EntityData.diff(now, gone))
                            .isPresent();
                    boolean nearMade = EntityData.edit(player, pig.getId(), EntityData.diff(now, near))
                            .isEmpty();
                    deop(player);
                    assertTrue(helper, "moved out of reach: refused", farRefused);
                    assertTrue(helper, "where it is taken out: refused", goneRefused);
                    assertTrue(helper, "moved within reach: made", nearMade);
                    assertEq(helper, "two blocks on", x + 2, pig.getX(), 1e-6);
                })
                .thenExecute(() -> leave(helper, player))
                .thenExecute(() -> SceneRecovery.delete(keptFor(player)))
                .thenWaitUntil(() -> assertGone(helper, key))
                .thenSucceed();
    }

    /**
     * A prefab body's component state is the scene's like the rest of its data, though in the frozen edit level nothing
     * is ever on a tree to hold it (doc 65 §10.17): read, changed, undone, redone and saved as it was put there — once
     * lost to the prefab's defaults the first time the scene was saved again.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aBodysComponentStateIsKeptInAFrozenScene(GameTestHelper helper) {
        StudioEntity source = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        ESGameTestHelpers.giveBlueprintReading(source, "Charge").animContext().setFloat("Charge", 3.5f);
        ESGameTestHelpers.tick(source);
        CompoundTag saved = source.saveWithoutId(new CompoundTag());
        saved.remove(Entity.UUID_TAG);
        source.discard();
        Tag state = ESGameTestHelpers.savedState(saved);

        ServerPlayer player = player(helper);
        SandboxLevel edit = open(player, new SceneSettings(SceneBackground.FLAT, SMALL, 6000), SceneTerrain.EMPTY);
        if (edit == null) {
            leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        ResourceKey<Level> key = edit.dimension();
        StudioEntity made = ESEntities.STUDIO_ENTITY.get().create(edit);
        made.load(saved);
        made.moveTo(1.5, SceneBackground.FLAT_SURFACE_Y + 1, 1.5, 0f, 0f);
        UUID id = made.getUUID();
        helper.startSequence()
                .thenExecute(() -> edit.addFreshEntity(made))
                .thenIdle(1)
                .thenWaitUntil(() -> assertTrue(helper, "its chunk shown", edit.getEntity(id) != null))
                .thenExecute(() -> {
                    assertTrue(helper, "no tree here to hold its state", ESEntityRuntime.of(made) == null);
                    CompoundTag read = EntityData.read(made);
                    assertEq(helper, "read as it was put there", state, ESGameTestHelpers.savedState(read));
                    CompoundTag changed = read.copy();
                    blueprintSlot(changed).putFloat("speed", 2.5f);
                    op(player);
                    Optional<Component> refused = EntityData.edit(player, made.getId(), EntityData.diff(read, changed));
                    deop(player);
                    assertTrue(helper, "made", refused.isEmpty());
                    assertEq(
                            helper,
                            "read back as changed",
                            2.5f,
                            blueprintSlot(EntityData.read(made)).getFloat("speed"),
                            1e-6f);
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    assertEq(helper, "a step", 2, SceneEditing.revision(player));
                    assertEq(
                            helper,
                            "a save has it as changed",
                            2.5f,
                            blueprintSlot(savedObject(player, id)).getFloat("speed"),
                            1e-6f);
                    assertTrue(helper, "undone", SceneEditing.undo(player, 2));
                    assertEq(
                            helper,
                            "made again as it was",
                            state,
                            ESGameTestHelpers.savedState(EntityData.read(edit.getEntity(id))));
                    assertTrue(helper, "redone", SceneEditing.redo(player, 2));
                    assertEq(
                            helper,
                            "and again as changed",
                            2.5f,
                            blueprintSlot(EntityData.read(edit.getEntity(id))).getFloat("speed"),
                            1e-6f);
                })
                .thenExecute(() -> leave(helper, player))
                .thenExecute(() -> SceneRecovery.delete(keptFor(player)))
                .thenWaitUntil(() -> assertGone(helper, key))
                .thenSucceed();
    }

    /**
     * A component added to a prefab in the scene and one of its own taken off (doc 65 §10.19): a step, named as the
     * Runtime pane and the Inspector name it, that undoes and redoes; what a save of the scene reads; the server's tree
     * of it as it says, once the level runs.
     */
    @GameTest(template = "empty", batch = LAMP_BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void partsGivenAPrefabInTheSceneAreAStep(GameTestHelper helper) {
        ESObject template = MountOverridesGameTest.installLamp();
        ControllerComponent controller = template.getComponent(ControllerComponent.class);
        WalkForwardComponent walk = template.getComponent(WalkForwardComponent.class);
        WalkForwardComponent second = new WalkForwardComponent();
        second.setSpeed(4f);
        MountOverrides changed = MountOverrides.NONE
                .removingComponent(template.uuid(), controller.id())
                .addingComponent(template.uuid(), walk.id(), ESObject.writeComponent(second))
                .after(MountOverrides.NONE);
        String mount = MountOverridesGameTest.MOUNT;
        ServerPlayer player = player(helper);
        SandboxLevel edit = open(player, new SceneSettings(SceneBackground.FLAT, SMALL, 6000), SceneTerrain.EMPTY);
        if (edit == null) {
            leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        ResourceKey<Level> key = edit.dimension();
        StudioEntity made = ESEntities.STUDIO_ENTITY.get().create(edit);
        IESEntity.of(made).addESMount(new ESMount(mount, MountOverridesGameTest.LAMP, ESMountFlags.REPLACE));
        made.moveTo(1.5, SceneBackground.FLAT_SURFACE_Y + 1, 1.5, 0f, 0f);
        UUID id = made.getUUID();
        helper.startSequence()
                .thenExecute(() -> edit.addFreshEntity(made))
                .thenIdle(1)
                .thenWaitUntil(() -> assertTrue(helper, "its chunk shown", edit.getEntity(id) != null))
                .thenExecute(() -> {
                    op(player);
                    Optional<Component> refused = EntityData.setOverrides(
                            player,
                            made.getId(),
                            mount,
                            changed,
                            "es.scene.history.add_component",
                            WalkForwardComponent.TYPE);
                    deop(player);
                    assertTrue(helper, "made", refused.isEmpty());
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    assertEq(helper, "a step", 2, SceneEditing.revision(player));
                    StudioEntity read = ESEntities.STUDIO_ENTITY.get().create(edit);
                    read.load(savedObject(player, id));
                    assertEq(
                            helper,
                            "a save has it",
                            changed,
                            IESEntity.of(read).esMount(mount).overrides());
                    assertTrue(helper, "undone", SceneEditing.undo(player, 2));
                    assertTrue(
                            helper,
                            "made again changing nothing",
                            IESEntity.of(edit.getEntity(id))
                                    .esMount(mount)
                                    .overrides()
                                    .isEmpty());
                    assertTrue(helper, "redone", SceneEditing.redo(player, 2));
                    Entity again = edit.getEntity(id);
                    assertEq(
                            helper,
                            "and again changing it",
                            changed,
                            IESEntity.of(again).esMount(mount).overrides());
                    // a running level builds its tree as the mount says
                    ESLevelRuntime.tick(again);
                    PrefabInstance built = ESEntityRuntime.instance(again, mount);
                    assertTrue(helper, "its tree built", built != null);
                    ESObject root = built.root();
                    assertTrue(
                            helper, "its controller taken off", root.getComponent(ControllerComponent.class) == null);
                    assertEq(
                            helper,
                            "a walk added",
                            2,
                            MountOverridesGameTest.walksOn(root).size());
                })
                .thenExecute(() -> leave(helper, player))
                .thenExecute(() -> SceneRecovery.delete(keptFor(player)))
                .thenWaitUntil(() -> assertGone(helper, key))
                .thenSucceed();
    }

    /**
     * A prefab's values set for the scene from the Inspector (doc 65 §10.18): what the body's mount changes of it, a
     * step that undoes and redoes, what a save of the scene reads — by one who may edit the scene, of a mount the body
     * wears.
     */
    @GameTest(template = "empty", batch = LAMP_BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aPrefabsValuesSetForTheSceneAreAStep(GameTestHelper helper) {
        ESObject template = MountOverridesGameTest.installLamp();
        MountOverrides walking = MountOverridesGameTest.walkingAt(template, 3f).after(MountOverrides.NONE);
        String mount = MountOverridesGameTest.MOUNT;
        ServerPlayer player = player(helper);
        SandboxLevel edit = open(player, new SceneSettings(SceneBackground.FLAT, SMALL, 6000), SceneTerrain.EMPTY);
        if (edit == null) {
            leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        ResourceKey<Level> key = edit.dimension();
        StudioEntity made = ESEntities.STUDIO_ENTITY.get().create(edit);
        IESEntity.of(made).addESMount(new ESMount(mount, MountOverridesGameTest.LAMP, ESMountFlags.REPLACE));
        made.moveTo(1.5, SceneBackground.FLAT_SURFACE_Y + 1, 1.5, 0f, 0f);
        UUID id = made.getUUID();
        helper.startSequence()
                .thenExecute(() -> edit.addFreshEntity(made))
                .thenIdle(1)
                .thenWaitUntil(() -> assertTrue(helper, "its chunk shown", edit.getEntity(id) != null))
                .thenExecute(() -> {
                    assertEq(helper, "putting it down a step", 1, SceneEditing.revision(player));
                    boolean refusedToAnyone = EntityData.setOverrides(player, made.getId(), mount, walking, null, "")
                            .isPresent();
                    op(player);
                    boolean refusedWithNoMount = EntityData.setOverrides(
                                    player, made.getId(), "wings", walking, null, "")
                            .isPresent();
                    Optional<Component> refused =
                            EntityData.setOverrides(player, made.getId(), mount, walking, null, "");
                    deop(player);
                    assertTrue(helper, "refused to one who may not edit scenes", refusedToAnyone);
                    assertTrue(helper, "refused for a mount it does not wear", refusedWithNoMount);
                    assertTrue(helper, "made", refused.isEmpty());
                    assertEq(
                            helper,
                            "its mount changes it",
                            walking,
                            IESEntity.of(made).esMount(mount).overrides());
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    assertEq(helper, "a step", 2, SceneEditing.revision(player));
                    StudioEntity read = ESEntities.STUDIO_ENTITY.get().create(edit);
                    read.load(savedObject(player, id));
                    assertEq(
                            helper,
                            "a save has it",
                            walking,
                            IESEntity.of(read).esMount(mount).overrides());
                    assertTrue(helper, "undone", SceneEditing.undo(player, 2));
                    assertTrue(
                            helper,
                            "made again changing nothing",
                            IESEntity.of(edit.getEntity(id))
                                    .esMount(mount)
                                    .overrides()
                                    .isEmpty());
                    assertTrue(helper, "redone", SceneEditing.redo(player, 2));
                    assertEq(
                            helper,
                            "and again changing it",
                            walking,
                            IESEntity.of(edit.getEntity(id)).esMount(mount).overrides());
                })
                .thenExecute(() -> leave(helper, player))
                .thenExecute(() -> SceneRecovery.delete(keptFor(player)))
                .thenWaitUntil(() -> assertGone(helper, key))
                .thenSucceed();
    }

    /** The saved state of the blueprint {@code ESGameTestHelpers.giveBlueprintReading} puts on a body. */
    private static CompoundTag blueprintSlot(CompoundTag save) {
        return ESGameTestHelpers.savedState(save)
                .getCompound(MoverPrefabs.MOUNT)
                .getCompound("0");
    }

    /** {@code id}'s object as a save of the scene reads it now. */
    private static CompoundTag savedObject(ServerPlayer player, UUID id) {
        for (Tag object : SceneEditing.captureTerrain(player, SMALL).objects()) {
            if (object instanceof CompoundTag save
                    && save.hasUUID(Entity.UUID_TAG)
                    && save.getUUID(Entity.UUID_TAG).equals(id)) {
                return save;
            }
        }
        return new CompoundTag();
    }

    /**
     * What rides an object is part of it: the editor's Delete on the object takes the rider with it, and on the rider
     * changes the object — each a step that puts the rider back on.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aRiderIsPartOfWhatItRides(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        SandboxLevel edit = open(player, new SceneSettings(SceneBackground.FLAT, SMALL, 6000), SceneTerrain.EMPTY);
        if (edit == null) {
            leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        ResourceKey<Level> key = edit.dimension();
        Pig pig = EntityType.PIG.create(edit);
        pig.moveTo(2.5, SceneBackground.FLAT_SURFACE_Y + 1, 2.5, 0f, 0f);
        Zombie rider = EntityType.ZOMBIE.create(edit);
        rider.moveTo(2.5, SceneBackground.FLAT_SURFACE_Y + 1, 2.5, 0f, 0f);
        rider.startRiding(pig, true);
        UUID pigId = pig.getUUID();
        UUID riderId = rider.getUUID();
        helper.startSequence()
                .thenExecute(() -> edit.tryAddFreshEntityWithPassengers(pig))
                .thenIdle(1)
                .thenWaitUntil(() -> assertTrue(helper, "its chunk shown", edit.getEntity(pigId) != null))
                .thenExecute(() -> {
                    assertEq(helper, "the pig and its rider one step", 1, SceneEditing.revision(player));
                    remove(player, edit.getEntity(riderId));
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    assertTrue(helper, "the rider gone", edit.getEntity(riderId) == null);
                    assertEq(helper, "the pig changed: a step", 2, SceneEditing.revision(player));
                    ListTag saved = SceneEditing.captureTerrain(player, SMALL).objects();
                    assertEq(helper, "one object", 1, saved.size());
                    assertTrue(
                            helper, "riding it no more", !saved.getCompound(0).contains("Passengers"));
                    assertTrue(helper, "undone", SceneEditing.undo(player, 2));
                    assertTrue(helper, "riding again", ridesThePig(edit, riderId, pigId));
                    remove(player, edit.getEntity(pigId));
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    assertTrue(helper, "the pig gone", edit.getEntity(pigId) == null);
                    assertTrue(helper, "and its rider with it", edit.getEntity(riderId) == null);
                    assertEq(
                            helper,
                            "nothing in a save",
                            0,
                            SceneEditing.captureTerrain(player, SMALL).objects().size());
                    assertTrue(helper, "undone", SceneEditing.undo(player, 3));
                    assertTrue(helper, "both back, riding", ridesThePig(edit, riderId, pigId));
                })
                .thenExecute(() -> leave(helper, player))
                .thenExecute(() -> SceneRecovery.delete(keptFor(player)))
                .thenWaitUntil(() -> assertGone(helper, key))
                .thenSucceed();
    }

    /** What the editor's Delete sends. */
    private static void remove(ServerPlayer player, @Nullable Entity entity) {
        if (entity == null) {
            return;
        }
        op(player);
        try {
            SimulationNetwork.apply(player, SimulationPayloads.Change.remove(entity.getId()));
        } finally {
            deop(player);
        }
    }

    private static boolean ridesThePig(ServerLevel level, UUID rider, UUID pig) {
        Entity riding = level.getEntity(rider);
        return riding != null
                && riding.getVehicle() != null
                && riding.getVehicle().getUUID().equals(pig);
    }

    // ---- imports (doc 65 §10.10)

    private static ListTag ints(int x, int y, int z) {
        ListTag list = new ListTag();
        list.add(IntTag.valueOf(x));
        list.add(IntTag.valueOf(y));
        list.add(IntTag.valueOf(z));
        return list;
    }

    private static ListTag doubles(double x, double y, double z) {
        ListTag list = new ListTag();
        list.add(DoubleTag.valueOf(x));
        list.add(DoubleTag.valueOf(y));
        list.add(DoubleTag.valueOf(z));
        return list;
    }

    /**
     * Two by one by two, in vanilla's structure NBT: stone at (0, 0, 0), stairs facing north at (1, 0, 0), a chest
     * facing north with two diamonds at (0, 0, 1), air at (1, 0, 1) — and a pig standing in the air.
     */
    private static CompoundTag twoByTwo() {
        CompoundTag structure = new CompoundTag();
        NbtUtils.addCurrentDataVersion(structure);
        structure.put("size", ints(2, 1, 2));
        ListTag palette = new ListTag();
        palette.add(NbtUtils.writeBlockState(Blocks.STONE.defaultBlockState()));
        palette.add(NbtUtils.writeBlockState(Blocks.OAK_STAIRS.defaultBlockState()));
        palette.add(NbtUtils.writeBlockState(Blocks.CHEST.defaultBlockState()));
        palette.add(NbtUtils.writeBlockState(Blocks.AIR.defaultBlockState()));
        structure.put("palette", palette);
        ListTag blocks = new ListTag();
        int[][] cells = {{0, 0, 0, 0}, {1, 0, 0, 1}, {0, 0, 1, 2}, {1, 0, 1, 3}};
        for (int[] cell : cells) {
            CompoundTag block = new CompoundTag();
            block.put("pos", ints(cell[0], cell[1], cell[2]));
            block.putInt("state", cell[3]);
            if (cell[3] == 2) {
                CompoundTag chest = new CompoundTag();
                chest.putString("id", "minecraft:chest");
                ListTag items = new ListTag();
                CompoundTag diamonds = new CompoundTag();
                diamonds.putByte("Slot", (byte) 0);
                diamonds.putString("id", "minecraft:diamond");
                diamonds.putInt("count", 2);
                items.add(diamonds);
                chest.put("Items", items);
                block.put("nbt", chest);
            }
            blocks.add(block);
        }
        structure.put("blocks", blocks);
        CompoundTag pig = new CompoundTag();
        ListTag pos = new ListTag();
        pos.add(DoubleTag.valueOf(1.5));
        pos.add(DoubleTag.valueOf(0));
        pos.add(DoubleTag.valueOf(1.5));
        pig.put("pos", pos);
        pig.put("blockPos", ints(1, 0, 1));
        CompoundTag pigSave = new CompoundTag();
        pigSave.putString("id", "minecraft:pig");
        pig.put("nbt", pigSave);
        ListTag entities = new ListTag();
        entities.add(pig);
        structure.put("entities", entities);
        return structure;
    }

    private static SceneClip twoByTwoClip(GameTestHelper helper) {
        return SceneClip.of(
                "two_by_two",
                helper.getLevel().getServer().getStructureManager().readStructure(twoByTwo()),
                null);
    }

    /**
     * {@code clip} pasted into the player's edit level and all in now, its step made — as a save, an undo or a simulation
     * has it before going on. @return null when it went in, else why not
     */
    @Nullable
    static Component pasteNow(
            ServerPlayer player,
            SceneClip clip,
            BlockPos at,
            Rotation rotation,
            Mirror mirror,
            boolean entities,
            boolean air) {
        CompletableFuture<Component> pasting = SceneEditing.paste(player, clip, at, rotation, mirror, entities, air);
        SceneEditing.settle(player);
        return pasting.getNow(Component.literal("not all in"));
    }

    /** Whether the clip has {@code block} at the cell {@code at}, from its smallest corner. */
    private static boolean clipHas(SceneClip clip, BlockPos at, Block block) {
        BlockState state = clip.cells().at(at.getX(), at.getY(), at.getZ());
        return state != null && state.is(block);
    }

    /** The clip's cells that are its, air included. */
    private static int clipCells(SceneClip clip) {
        int[] count = {0};
        for (int x = 0; x < clip.size().getX(); x++) {
            for (int y = 0; y < clip.size().getY(); y++) {
                for (int z = 0; z < clip.size().getZ(); z++) {
                    if (clip.cells().at(x, y, z) != null) {
                        count[0]++;
                    }
                }
            }
        }
        return count[0];
    }

    @Nullable
    private static Pig pigNear(ServerLevel level, Vec3 at) {
        List<Pig> pigs = level.getEntitiesOfClass(Pig.class, AABB.ofSize(at, 0.5, 2, 0.5));
        return pigs.isEmpty() ? null : pigs.getFirst();
    }

    /**
     * A clip pasted turned a quarter clockwise, the box it fills starting where asked: each block where the turn takes
     * it and turned with it, the chest's contents with it, its pig a new object — all one step that undoes and redoes.
     * Pasted again without its air, the blocks where it has air stay.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aClipIsPastedTurnedAsOneStep(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        SandboxLevel level = open(player, new SceneSettings(SceneBackground.FLAT, SMALL, 6000), SceneTerrain.EMPTY);
        if (level == null) {
            leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        ResourceKey<Level> key = level.dimension();
        int y = SceneBackground.FLAT_SURFACE_Y + 1;
        SceneClip clip = twoByTwoClip(helper);
        // a quarter clockwise takes (x, z) to (-z, x): the box from (-1, 0) to (0, 1), its smallest corner put at (2,
        // 2)
        BlockPos stone = new BlockPos(3, y, 2);
        BlockPos stairs = new BlockPos(3, y, 3);
        BlockPos chest = new BlockPos(2, y, 2);
        BlockPos air = new BlockPos(2, y, 3);
        Vec3 pigAt = new Vec3(2.5, y, 3.5);
        // pasted again at (-6, -6), without its air: glass where the clip has air
        BlockPos glass = new BlockPos(-6, y, -5);
        // the glass is step 1, the paste step 2
        int pasteStep = 2;
        int[] revision = new int[1];
        helper.startSequence()
                .thenExecute(() -> {
                    level.setBlockAndUpdate(air, Blocks.GLASS.defaultBlockState());
                    level.setBlockAndUpdate(glass, Blocks.GLASS.defaultBlockState());
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    revision[0] = SceneEditing.revision(player);
                    assertTrue(
                            helper,
                            "pasted",
                            pasteNow(
                                            player,
                                            clip,
                                            new BlockPos(2, y, 2),
                                            Rotation.CLOCKWISE_90,
                                            Mirror.NONE,
                                            true,
                                            true)
                                    == null);
                    assertEq(
                            helper,
                            "stone",
                            Blocks.STONE,
                            level.getBlockState(stone).getBlock());
                    assertEq(
                            helper,
                            "the stairs turned with it",
                            Direction.EAST,
                            level.getBlockState(stairs).getValue(StairBlock.FACING));
                    assertEq(
                            helper,
                            "the chest turned with it",
                            Direction.EAST,
                            level.getBlockState(chest).getValue(ChestBlock.FACING));
                    assertTrue(
                            helper,
                            "its diamonds in it",
                            level.getBlockEntity(chest) instanceof ChestBlockEntity box
                                    && box.getItem(0).is(Items.DIAMOND)
                                    && box.getItem(0).getCount() == 2);
                    assertTrue(helper, "its air too", level.getBlockState(air).isAir());
                })
                .thenIdle(1)
                .thenWaitUntil(
                        () -> assertTrue(helper, "its pig where the turn takes it", pigNear(level, pigAt) != null))
                .thenExecute(() -> {
                    assertEq(helper, "one step", revision[0] + 1, SceneEditing.revision(player));
                    assertTrue(helper, "undone", SceneEditing.undo(player, pasteStep));
                    assertTrue(
                            helper, "the stone gone", level.getBlockState(stone).isAir());
                    assertEq(
                            helper,
                            "the glass back",
                            Blocks.GLASS,
                            level.getBlockState(air).getBlock());
                    assertTrue(helper, "the pig gone", pigNear(level, pigAt) == null);
                    assertTrue(helper, "redone", SceneEditing.redo(player, pasteStep));
                    assertEq(
                            helper,
                            "the stone back",
                            Blocks.STONE,
                            level.getBlockState(stone).getBlock());
                    assertTrue(
                            helper,
                            "without its air",
                            pasteNow(
                                            player,
                                            clip,
                                            new BlockPos(-6, y, -6),
                                            Rotation.CLOCKWISE_90,
                                            Mirror.NONE,
                                            false,
                                            false)
                                    == null);
                    assertEq(
                            helper,
                            "the glass stays",
                            Blocks.GLASS,
                            level.getBlockState(glass).getBlock());
                    assertEq(
                            helper,
                            "the stone there",
                            Blocks.STONE,
                            level.getBlockState(new BlockPos(-5, y, -6)).getBlock());
                })
                .thenIdle(1)
                .thenExecute(() ->
                        assertTrue(helper, "no pig asked for, none", pigNear(level, new Vec3(-5.5, y, -4.5)) == null))
                .thenExecute(() -> leave(helper, player))
                .thenExecute(() -> SceneRecovery.delete(keptFor(player)))
                .thenWaitUntil(() -> assertGone(helper, key))
                .thenSucceed();
    }

    /**
     * A scene written out as {@code .nbt} and as {@code .schem}, read back as clips: its blocks where they were in the
     * bounds, its object with them. Files a clip cannot be read from, or too big for one, are turned down.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aSceneIsExportedAndReadBack(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        SandboxLevel level = open(player, new SceneSettings(SceneBackground.FLAT, SMALL, 6000), SceneTerrain.EMPTY);
        if (level == null) {
            leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        ResourceKey<Level> key = level.dimension();
        MinecraftServer server = helper.getLevel().getServer();
        int y = SceneBackground.FLAT_SURFACE_Y + 1;
        Pig pig = EntityType.PIG.create(level);
        pig.moveTo(1.5, y, 1.5, 0f, 0f);
        helper.startSequence()
                .thenExecute(() -> {
                    level.setBlockAndUpdate(new BlockPos(0, y, 0), Blocks.STONE.defaultBlockState());
                    level.addFreshEntity(pig);
                })
                .thenWaitUntil(() -> assertTrue(helper, "its chunk shown", level.getEntity(pig.getUUID()) != null))
                .thenExecute(() -> {
                    try {
                        Path dir = Files.createTempDirectory("es_scene_export");
                        // the bounds start at (-8, -61, -8): the stone is (8, 1, 8) of them
                        BlockPos inBounds = new BlockPos(8, 1, 8);
                        for (String name : List.of("arena.nbt", "arena.schem")) {
                            Path file = dir.resolve(name);
                            assertTrue(helper, "written: " + name, SceneEditing.export(player, file) == null);
                            SceneClip clip = SceneClips.read(server, file);
                            assertEq(
                                    helper,
                                    name + ": as big as the bounds",
                                    16,
                                    clip.size().getX());
                            assertTrue(
                                    helper, name + ": the stone where it was", clipHas(clip, inBounds, Blocks.STONE));
                            assertEq(helper, name + ": the pig with it", 1, clip.entityCount());
                        }
                        Path text = Files.writeString(dir.resolve("notes.txt"), "not a structure");
                        assertTrue(helper, "a file it cannot read turned down", refused(server, text));
                        CompoundTag huge = new CompoundTag();
                        huge.put("size", ints(2000, 1, 2000));
                        Path big = dir.resolve("huge.nbt");
                        NbtIo.writeCompressed(huge, big);
                        assertTrue(helper, "too big turned down", refused(server, big));
                    } catch (Exception e) {
                        helper.fail("exporting and reading back: " + e);
                    }
                })
                .thenExecute(() -> leave(helper, player))
                .thenExecute(() -> SceneRecovery.delete(keptFor(player)))
                .thenWaitUntil(() -> assertGone(helper, key))
                .thenSucceed();
    }

    private static boolean refused(MinecraftServer server, Path file) {
        try {
            SceneClips.read(server, file);
            return false;
        } catch (SceneClips.Refused refused) {
            return true;
        }
    }

    /**
     * Files no clip can be made of are turned down before their cells are, saying why (doc 65 §10.10): a {@code .nbt}
     * two million across — no more cells than a paste takes, and a paste of it would hold a quarter of a million chunk
     * columns loaded; one whose two negative sides make a positive volume; a {@code .schem} a thousand across; a
     * {@code .litematic} whose two regions lie an int apart, their box wrapping round to nine by nine the other way.
     * A small {@code .schem} reads.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void filesNoClipCanBeMadeOfAreTurnedDown(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        Component tooWide =
                Component.translatable("es.scene.import.too_wide", Integer.toString(SceneSettings.MAX_WIDTH));
        try {
            Path dir = Files.createTempDirectory("es_scene_sizes");
            assertEq(
                    helper,
                    "a small one read",
                    null,
                    refusalOf(server, written(dir, "small.schem", spongeOf(2, 1, 2))));
            assertEq(
                    helper,
                    "two million across",
                    tooWide,
                    refusalOf(server, written(dir, "long.nbt", structureOfSize(2_000_000, 1, 1))));
            assertEq(
                    helper,
                    "two sides negative",
                    Component.translatable("es.scene.import.empty"),
                    refusalOf(server, written(dir, "inside_out.nbt", structureOfSize(-10, 1, -10))));
            assertEq(
                    helper,
                    "a thousand across",
                    tooWide,
                    refusalOf(server, written(dir, "wide.schem", spongeOf(1000, 1, 1))));
            assertEq(
                    helper,
                    "two regions an int apart",
                    tooWide,
                    refusalOf(server, written(dir, "apart.litematic", regionsAnIntApart())));
        } catch (IOException e) {
            helper.fail("writing the files: " + e);
            return;
        }
        helper.succeed();
    }

    /** Why {@code file} is turned down, or null when a clip is read from it. */
    @Nullable
    private static Component refusalOf(MinecraftServer server, Path file) {
        try {
            SceneClips.read(server, file);
            return null;
        } catch (SceneClips.Refused refused) {
            return refused.reason();
        }
    }

    private static Path written(Path dir, String name, CompoundTag tag) throws IOException {
        Path file = dir.resolve(name);
        NbtIo.writeCompressed(tag, file);
        return file;
    }

    /** Vanilla's structure NBT of no blocks, saying it is {@code x} by {@code y} by {@code z}. */
    private static CompoundTag structureOfSize(int x, int y, int z) {
        CompoundTag structure = new CompoundTag();
        NbtUtils.addCurrentDataVersion(structure);
        structure.put("size", ints(x, y, z));
        structure.put("palette", new ListTag());
        structure.put("blocks", new ListTag());
        structure.put("entities", new ListTag());
        return structure;
    }

    /** A Sponge version 3 file of stone, {@code width} by {@code height} by {@code length}. */
    private static CompoundTag spongeOf(int width, int height, int length) {
        CompoundTag palette = new CompoundTag();
        palette.putInt("minecraft:stone", 0);
        CompoundTag blocks = new CompoundTag();
        blocks.put("Palette", palette);
        // entry 0 each, a varint of a byte
        blocks.putByteArray("Data", new byte[width * height * length]);
        CompoundTag body = new CompoundTag();
        body.putInt("Version", 3);
        NbtUtils.addCurrentDataVersion(body);
        body.putShort("Width", (short) width);
        body.putShort("Height", (short) height);
        body.putShort("Length", (short) length);
        body.put("Blocks", blocks);
        CompoundTag file = new CompoundTag();
        file.put("Schematic", body);
        return file;
    }

    /** A Litematica file of two regions a cell each, one at the least x and z an int has, one near the most. */
    private static CompoundTag regionsAnIntApart() {
        CompoundTag regions = new CompoundTag();
        regions.put("near", litematicaRegion(Integer.MIN_VALUE, Integer.MIN_VALUE));
        regions.put("far", litematicaRegion(Integer.MAX_VALUE - 9, Integer.MAX_VALUE - 9));
        CompoundTag file = new CompoundTag();
        file.put("Regions", regions);
        return file;
    }

    private static CompoundTag litematicaRegion(int x, int z) {
        CompoundTag position = new CompoundTag();
        position.putInt("x", x);
        position.putInt("y", 0);
        position.putInt("z", z);
        CompoundTag size = new CompoundTag();
        size.putInt("x", 1);
        size.putInt("y", 1);
        size.putInt("z", 1);
        CompoundTag region = new CompoundTag();
        region.put("Position", position);
        region.put("Size", size);
        return region;
    }

    /**
     * A paste no scene could hold is turned down at once, saying why, nothing of it going in (doc 65 §10.10, §10.20):
     * a clip 600 across, no more cells than a paste takes; one whose two negative sides make a positive volume, which
     * went in throwing part-way; one put at the last block an int has, whose box would wrap round it; one past the
     * world border. A small one goes in.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aPasteNoSceneCouldHoldIsTurnedDownAtOnce(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        SandboxLevel level = open(player, new SceneSettings(SceneBackground.FLAT, SMALL, 6000), SceneTerrain.EMPTY);
        if (level == null) {
            leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        ResourceKey<Level> key = level.dimension();
        int y = SceneBackground.FLAT_SURFACE_Y + 1;
        Component border = Component.translatable("es.scene.paste.border");
        helper.startSequence()
                .thenIdle(1)
                .thenExecute(() -> {
                    assertEq(
                            helper,
                            "a small one goes in",
                            null,
                            pasteNow(
                                    player,
                                    stones(2, 1, 2),
                                    new BlockPos(0, y, 0),
                                    Rotation.NONE,
                                    Mirror.NONE,
                                    true,
                                    true));
                    assertEq(
                            helper,
                            "its stone",
                            Blocks.STONE,
                            level.getBlockState(new BlockPos(1, y, 1)).getBlock());
                    assertEq(
                            helper,
                            "600 across",
                            Component.translatable(
                                    "es.scene.import.too_wide", Integer.toString(SceneSettings.MAX_WIDTH)),
                            pasteTurnedDown(player, stones(600, 1, 1), new BlockPos(0, y, 0)));
                    assertEq(
                            helper,
                            "two sides negative",
                            Component.translatable("es.scene.import.empty"),
                            pasteTurnedDown(player, stones(-10, 1, -10), new BlockPos(0, y, 0)));
                    assertEq(
                            helper,
                            "at the last x an int has",
                            border,
                            pasteTurnedDown(player, stones(2, 1, 2), new BlockPos(Integer.MAX_VALUE, y, 0)));
                    assertEq(
                            helper,
                            "past the world border",
                            border,
                            pasteTurnedDown(player, stones(2, 1, 2), new BlockPos(30_000_000, y, 0)));
                    assertTrue(helper, "nothing going in", !ScenePlacing.busy(level));
                })
                .thenExecute(() -> leave(helper, player))
                .thenExecute(() -> SceneRecovery.delete(keptFor(player)))
                .thenWaitUntil(() -> assertGone(helper, key))
                .thenSucceed();
    }

    /** A clip of stone {@code x} by {@code y} by {@code z}: sides of none or less too, as a file may say. */
    private static SceneClip stones(int x, int y, int z) {
        return SceneClip.of(
                "stones",
                new Vec3i(x, y, z),
                new BlockState[] {Blocks.STONE.defaultBlockState()},
                new int[Math.max(0, x * y * z)],
                Map.of(),
                List.of());
    }

    /** Why {@code clip} pasted at {@code at} is turned down there and then; null when it is not — going in, or in. */
    @Nullable
    private static Component pasteTurnedDown(ServerPlayer player, SceneClip clip, BlockPos at) {
        return SceneEditing.paste(player, clip, at, Rotation.NONE, Mirror.NONE, true, true)
                .getNow(null);
    }

    private static ChestBlockEntity chestWith(SandboxLevel level, BlockPos at, ItemStack item) {
        level.setBlockAndUpdate(at, Blocks.CHEST.defaultBlockState());
        ChestBlockEntity chest = (ChestBlockEntity) level.getBlockEntity(at);
        chest.setItem(0, item);
        return chest;
    }

    private static boolean holds(SandboxLevel level, BlockPos at, ItemStack item) {
        return level.getBlockEntity(at) instanceof ChestBlockEntity chest
                && ItemStack.isSameItemSameComponents(chest.getItem(0), item)
                && chest.getItem(0).getCount() == item.getCount();
    }

    /**
     * A paste over chests: what is there kept for the undo whole — not emptied — and nothing spilled into the scene.
     * Without its air, a chest where it has air is left alone, its things in it.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aPasteOverChestsKeepsWhatWasInThem(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        SandboxLevel level = open(player, new SceneSettings(SceneBackground.FLAT, SMALL, 6000), SceneTerrain.EMPTY);
        if (level == null) {
            leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        ResourceKey<Level> key = level.dimension();
        int y = SceneBackground.FLAT_SURFACE_Y + 1;
        SceneClip clip = twoByTwoClip(helper);
        // unturned at (2, 2): its chest at (2, 3), its air at (3, 3)
        BlockPos underChest = new BlockPos(2, y, 3);
        BlockPos underAir = new BlockPos(3, y, 3);
        ItemStack gold = new ItemStack(Items.GOLD_INGOT, 1);
        ItemStack emeralds = new ItemStack(Items.EMERALD, 3);
        int[] pasteStep = new int[1];
        helper.startSequence()
                .thenExecute(() -> {
                    chestWith(level, underChest, gold);
                    chestWith(level, underAir, emeralds);
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    pasteStep[0] = SceneEditing.revision(player) + 1;
                    assertTrue(
                            helper,
                            "pasted",
                            pasteNow(player, clip, new BlockPos(2, y, 2), Rotation.NONE, Mirror.NONE, false, true)
                                    == null);
                    assertTrue(
                            helper,
                            "its chest, its diamonds",
                            holds(level, underChest, new ItemStack(Items.DIAMOND, 2)));
                    assertTrue(helper, "its air", level.getBlockState(underAir).isAir());
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    assertTrue(
                            helper,
                            "nothing spilled",
                            level.getEntitiesOfClass(ItemEntity.class, new AABB(underChest).inflate(4))
                                    .isEmpty());
                    assertTrue(helper, "undone", SceneEditing.undo(player, pasteStep[0]));
                    assertTrue(helper, "the gold back in its chest", holds(level, underChest, gold));
                    assertTrue(helper, "the emeralds back in theirs", holds(level, underAir, emeralds));
                    assertTrue(
                            helper,
                            "without its air",
                            pasteNow(player, clip, new BlockPos(2, y, 2), Rotation.NONE, Mirror.NONE, false, false)
                                    == null);
                    assertTrue(helper, "the chest where it has air left alone", holds(level, underAir, emeralds));
                })
                .thenExecute(() -> leave(helper, player))
                .thenExecute(() -> SceneRecovery.delete(keptFor(player)))
                .thenWaitUntil(() -> assertGone(helper, key))
                .thenSucceed();
    }

    /**
     * A world's region read with its entities waits for its chunks to bring them in: a world left behind has unloaded
     * them, and an entity unloaded is in no lookup. A region wider than a scene is turned down.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aRegionsEntitiesAreLoadedBeforeItIsRead(GameTestHelper helper) {
        ServerLevel world = helper.getLevel();
        BlockPos near = helper.absolutePos(BlockPos.ZERO);
        ChunkPos far = new ChunkPos(
                SectionPos.blockToSectionCoord(near.getX()) + 60, SectionPos.blockToSectionCoord(near.getZ()));
        BlockPos column = far.getMiddleBlockPosition(0);
        UUID[] stand = new UUID[1];
        BlockPos[] at = new BlockPos[1];
        @SuppressWarnings("unchecked")
        CompletableFuture<SceneClip>[] reading = new CompletableFuture[1];
        helper.startSequence()
                .thenExecute(() -> world.setChunkForced(far.x, far.z, true))
                .thenWaitUntil(() -> assertTrue(helper, "its entities in", world.areEntitiesLoaded(far.toLong())))
                .thenExecute(() -> {
                    int y = world.getHeight(Heightmap.Types.MOTION_BLOCKING, column.getX(), column.getZ());
                    at[0] = new BlockPos(column.getX(), y, column.getZ());
                    ArmorStand put = EntityType.ARMOR_STAND.create(world);
                    put.moveTo(at[0].getX() + 0.5, y, at[0].getZ() + 0.5, 0f, 0f);
                    world.addFreshEntity(put);
                    stand[0] = put.getUUID();
                    world.setChunkForced(far.x, far.z, false);
                })
                .thenWaitUntil(() ->
                        assertTrue(helper, "unloaded, its entities saved", !world.areEntitiesLoaded(far.toLong())))
                .thenExecute(() -> {
                    reading[0] = SceneClips.regionWhenLoaded(
                            world,
                            new BoundingBox(
                                    at[0].getX() - 2,
                                    at[0].getY(),
                                    at[0].getZ() - 2,
                                    at[0].getX() + 2,
                                    at[0].getY() + 2,
                                    at[0].getZ() + 2),
                            true);
                    assertTrue(helper, "waiting, not read as it is", !reading[0].isDone());
                })
                .thenWaitUntil(() -> assertTrue(helper, "read", reading[0].isDone()))
                .thenExecute(() -> {
                    assertEq(
                            helper,
                            "its armor stand in it",
                            1,
                            reading[0].join().entityCount());
                    CompletableFuture<SceneClip> wide = SceneClips.regionWhenLoaded(
                            world,
                            new BoundingBox(
                                    near.getX(), near.getY(), near.getZ(), near.getX() + 600, near.getY(), near.getZ()),
                            false);
                    assertTrue(helper, "too wide: turned down", wide.isCompletedExceptionally());
                })
                .thenExecute(() -> {
                    Entity left = world.getEntity(stand[0]);
                    if (left != null) {
                        left.discard();
                    }
                })
                .thenSucceed();
    }

    /** A world's region read as it is, blocks and entities; an edit level's is no world's, and is turned down. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aRegionOfAWorldIsAClip(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        BlockPos gold = helper.absolutePos(new BlockPos(1, 1, 1));
        helper.getLevel().setBlockAndUpdate(gold, Blocks.GOLD_BLOCK.defaultBlockState());
        ArmorStand stand = helper.spawn(EntityType.ARMOR_STAND, new BlockPos(2, 1, 1));
        SandboxLevel level = open(player, new SceneSettings(SceneBackground.FLAT, SMALL, 6000), SceneTerrain.EMPTY);
        if (level == null) {
            stand.discard();
            leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        try {
            SceneClip clip = SceneClips.region(
                    helper.getLevel(),
                    new BoundingBox(gold.getX(), gold.getY(), gold.getZ(), gold.getX() + 1, gold.getY(), gold.getZ()),
                    true);
            assertEq(helper, "two blocks", 2, clipCells(clip));
            assertTrue(helper, "the gold first", clipHas(clip, BlockPos.ZERO, Blocks.GOLD_BLOCK));
            assertEq(helper, "the armor stand with them", 1, clip.entityCount());
            boolean turnedDown;
            try {
                SceneClips.region(level, SMALL, false);
                turnedDown = false;
            } catch (SceneClips.Refused refused) {
                turnedDown = true;
            }
            assertTrue(helper, "an edit level is no world to read", turnedDown);
        } catch (SceneClips.Refused refused) {
            helper.fail("read: " + refused.getMessage());
        } finally {
            stand.discard();
            leave(helper, player);
            SceneRecovery.delete(keptFor(player));
        }
        ResourceKey<Level> key = level.dimension();
        helper.succeedWhen(() -> assertGone(helper, key));
    }

    /**
     * A new scene started from the world: an edit level that is a copy of it, the player where they stood — its blocks
     * read from the world, its entities the scene's objects, what is done there the copy's alone. Unsaved from the
     * start: leaving keeps it.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aSceneStartedFromTheWorldIsACopyOfIt(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        ServerLevel world = helper.getLevel();
        BlockPos gold = helper.absolutePos(new BlockPos(2, 1, 2));
        world.setBlockAndUpdate(gold, Blocks.GOLD_BLOCK.defaultBlockState());
        ArmorStand stand = helper.spawn(EntityType.ARMOR_STAND, new BlockPos(3, 1, 3));
        BlockPos at = player.blockPosition();
        BoundingBox bounds = new BoundingBox(
                at.getX() - 8, at.getY() - 4, at.getZ() - 8, at.getX() + 8, at.getY() + 8, at.getZ() + 8);
        SandboxLevel copy = SceneEditing.openFromWorld(
                player, new SceneSettings(SceneBackground.FLAT, bounds, 6000), keptFor(player));
        if (copy == null) {
            stand.discard();
            leave(helper, player);
            helper.fail("an edit level was made of the world");
            return;
        }
        ResourceKey<Level> key = copy.dimension();
        helper.startSequence()
                .thenExecute(() -> {
                    assertTrue(helper, "a copy of the world", copy.source() == world);
                    assertTrue(
                            helper,
                            "the player in it, where they stood",
                            player.level() == copy && player.blockPosition().equals(at));
                    assertEq(
                            helper,
                            "the world's gold in it",
                            Blocks.GOLD_BLOCK,
                            copy.getBlockState(gold).getBlock());
                })
                .thenWaitUntil(() ->
                        assertTrue(helper, "the world's armor stand in it", copy.getEntity(stand.getUUID()) != null))
                .thenExecute(() -> {
                    assertEq(helper, "nothing done yet", 0, SceneEditing.revision(player));
                    // the batch's other tests stand nearby: theirs may be in the bounds too
                    ListTag objects =
                            SceneEditing.captureTerrain(player, bounds).objects();
                    boolean has = false;
                    for (int i = 0; i < objects.size(); i++) {
                        has |= objects.getCompound(i).getUUID(Entity.UUID_TAG).equals(stand.getUUID());
                    }
                    assertTrue(helper, "the armor stand one of its objects", has);
                    copy.setBlockAndUpdate(gold, Blocks.STONE.defaultBlockState());
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    assertEq(helper, "a step", 1, SceneEditing.revision(player));
                    assertEq(
                            helper,
                            "the world's gold as it was",
                            Blocks.GOLD_BLOCK,
                            world.getBlockState(gold).getBlock());
                    leave(helper, player);
                    CompoundTag kept = SceneRecovery.read(keptFor(player));
                    assertTrue(helper, "unsaved from the start: kept when left", kept != null);
                    SceneRecovery.delete(keptFor(player));
                    stand.discard();
                })
                .thenWaitUntil(() -> assertGone(helper, key))
                .thenSucceed();
    }

    /**
     * Closing, the trip home refused — another mod cancelling the dimension change: still editing, and in the edit
     * level as it has them, in creative with what they took up there — not their own game mode and inventory in it.
     * Nothing refusing, the next close takes them home and puts them back.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aCloseRefusedItsTripHomeLeavesThemAsTheLevelHasThem(GameTestHelper helper) {
        ServerLevel home = helper.getLevel();
        ServerPlayer player = player(helper);
        player.setGameMode(GameType.SURVIVAL);
        player.getInventory().setItem(0, new ItemStack(Items.EMERALD, 2));
        SandboxLevel level = open(player, new SceneSettings(SceneBackground.FLAT, SMALL, 6000), SceneTerrain.EMPTY);
        if (level == null) {
            leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        ResourceKey<Level> key = level.dimension();
        player.getInventory().setItem(1, new ItemStack(Items.STICK));
        int[] asked = new int[1];
        Consumer<EntityTravelToDimensionEvent> veto = event -> {
            if (event.getEntity() == player) {
                asked[0]++;
                event.setCanceled(true);
            }
        };
        NeoForge.EVENT_BUS.addListener(veto);
        ServerPlayer refused;
        try {
            refused = SceneEditing.close(player);
        } finally {
            NeoForge.EVENT_BUS.unregister(veto);
        }
        ServerPlayer back;
        try {
            assertTrue(helper, "the trip home was asked for, and refused", asked[0] > 0);
            assertTrue(helper, "still editing", SceneEditing.isEditing(refused));
            assertTrue(helper, "in the edit level", refused.level() == level);
            assertEq(helper, "in creative still", GameType.CREATIVE, refused.gameMode.getGameModeForPlayer());
            assertTrue(
                    helper,
                    "holding what they took up there",
                    refused.getInventory().getItem(1).is(Items.STICK));
            back = SceneEditing.close(refused);
            assertTrue(helper, "nothing refusing: home", !SceneEditing.isEditing(back) && back.level() == home);
            assertEq(helper, "in their own game mode", GameType.SURVIVAL, back.gameMode.getGameModeForPlayer());
            assertTrue(
                    helper,
                    "with their emeralds",
                    back.getInventory().getItem(0).is(Items.EMERALD));
            assertTrue(
                    helper,
                    "and not the edit level's stick",
                    back.getInventory().getItem(1).isEmpty());
        } catch (RuntimeException e) {
            leave(helper, refused);
            throw e;
        }
        leave(helper, back);
        helper.succeedWhen(() -> assertGone(helper, key));
    }

    /**
     * Riding changed by a command, which the History does not hear of ({@code /ride}): a save has each entity once —
     * a rider inside what it rides, not on its own as well, and one let off on its own again.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void ridingChangedByACommandIsSavedOnce(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        SandboxLevel edit = open(player, new SceneSettings(SceneBackground.FLAT, SMALL, 6000), SceneTerrain.EMPTY);
        if (edit == null) {
            leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        ResourceKey<Level> key = edit.dimension();
        Pig pig = EntityType.PIG.create(edit);
        pig.moveTo(2.5, SceneBackground.FLAT_SURFACE_Y + 1, 2.5, 0f, 0f);
        Zombie zombie = EntityType.ZOMBIE.create(edit);
        zombie.moveTo(-2.5, SceneBackground.FLAT_SURFACE_Y + 1, -2.5, 0f, 0f);
        UUID pigId = pig.getUUID();
        UUID zombieId = zombie.getUUID();
        helper.startSequence()
                .thenExecute(() -> {
                    edit.addFreshEntity(pig);
                    edit.addFreshEntity(zombie);
                })
                .thenIdle(1)
                .thenWaitUntil(() -> assertTrue(helper, "the pig shown", edit.getEntity(pigId) != null))
                .thenWaitUntil(() -> assertTrue(helper, "the zombie shown", edit.getEntity(zombieId) != null))
                .thenExecute(() -> {
                    ListTag saved = SceneEditing.captureTerrain(player, SMALL).objects();
                    assertEq(helper, "two objects to begin with", 2, saved.size());
                    assertTrue(
                            helper,
                            "/ride the zombie mount the pig",
                            edit.getEntity(zombieId).startRiding(edit.getEntity(pigId), true));
                    assertTrue(helper, "riding it", ridesThePig(edit, zombieId, pigId));
                    saved = SceneEditing.captureTerrain(player, SMALL).objects();
                    assertEq(helper, "one object: the pig", 1, saved.size());
                    assertEq(helper, "the zombie saved once", 1, timesSaved(saved, zombieId));
                    ListTag riders = saved.getCompound(0).getList("Passengers", Tag.TAG_COMPOUND);
                    assertTrue(
                            helper,
                            "inside the pig's save",
                            riders.size() == 1
                                    && riders.getCompound(0)
                                            .getUUID(Entity.UUID_TAG)
                                            .equals(zombieId));
                    edit.getEntity(zombieId).stopRiding();
                    assertTrue(
                            helper,
                            "/ride the zombie dismount",
                            edit.getEntity(zombieId).getVehicle() == null);
                    saved = SceneEditing.captureTerrain(player, SMALL).objects();
                    assertEq(helper, "two objects again", 2, saved.size());
                    assertEq(helper, "the zombie saved once, on its own", 1, timesSaved(saved, zombieId));
                    assertEq(helper, "the pig once", 1, timesSaved(saved, pigId));
                })
                .thenExecute(() -> leave(helper, player))
                .thenExecute(() -> SceneRecovery.delete(keptFor(player)))
                .thenWaitUntil(() -> assertGone(helper, key))
                .thenSucceed();
    }

    /** How many times {@code id} is in {@code saves}, the riders inside them counted too. */
    private static int timesSaved(ListTag saves, UUID id) {
        int times = 0;
        for (int i = 0; i < saves.size(); i++) {
            CompoundTag save = saves.getCompound(i);
            if (save.hasUUID(Entity.UUID_TAG) && save.getUUID(Entity.UUID_TAG).equals(id)) {
                times++;
            }
            times += timesSaved(save.getList("Passengers", Tag.TAG_COMPOUND), id);
        }
        return times;
    }

    /**
     * A scene whose file cannot be read — damaged, or written by a newer build — or is gone has no contents to open:
     * made a level of nothing, the next save would write that over the file. One never saved is a level of nothing.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aSceneWhoseFileCannotBeReadHasNoContents(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        BlockPos stone = helper.absolutePos(new BlockPos(1, 1, 1));
        level.setBlockAndUpdate(stone, Blocks.STONE.defaultBlockState());
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(
                EntityStudio.MODID,
                "gametest/unreadable_" + UUID.randomUUID().toString().substring(0, 8));
        Path file = SceneLoader.fileFor(id).toPath();
        try {
            assertTrue(
                    helper,
                    "a scene never saved: a level of nothing",
                    SceneEditing.readContents(server, Optional.empty()) != null);
            CompoundTag scene = SceneFile.compose(
                    SceneSettings.DEFAULT,
                    SceneTerrain.capture(level, new BoundingBox(stone)).write(level.registryAccess()),
                    new ListTag());
            assertTrue(helper, "the scene written", SceneFile.write(file.toFile(), scene));
            SceneEditing.Contents read = SceneEditing.readContents(server, Optional.of(id));
            assertTrue(
                    helper,
                    "read as written",
                    read != null && read.terrain().blockAt(stone).is(Blocks.STONE));
            Files.write(file, new byte[] {1, 2, 3, 4});
            assertTrue(helper, "damaged: nothing", SceneEditing.readContents(server, Optional.of(id)) == null);
            CompoundTag newer = scene.copy();
            newer.putInt(SceneFile.VERSION_KEY, SceneFile.VERSION + 1);
            assertTrue(helper, "a newer build's written", SceneFile.write(file.toFile(), newer));
            assertTrue(helper, "a newer build's: nothing", SceneEditing.readContents(server, Optional.of(id)) == null);
            Files.delete(file);
            assertTrue(helper, "gone: nothing", SceneEditing.readContents(server, Optional.of(id)) == null);
        } catch (IOException e) {
            helper.fail("the scene's file could not be changed: " + e);
        } finally {
            try {
                Files.deleteIfExists(file);
            } catch (IOException e) {
                EntityStudio.LOGGER.warn("[es] a test's scene was left behind: {}", id, e);
            }
        }
        helper.succeed();
    }

    /**
     * A step's id counts in its own edit level, 1 the first of every level: asked by the id of the level it was made
     * in, a step of a level gone — what an editor left holding its old History asks — is refused, the level the player
     * is in untouched. That level's own step of the same id is not.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aStepIsUndoneOnlyInTheLevelItWasMadeIn(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        SceneSettings settings = new SceneSettings(SceneBackground.FLAT, SMALL, 6000);
        SandboxLevel first = open(player, settings, SceneTerrain.EMPTY);
        if (first == null) {
            leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        ResourceKey<Level> firstKey = first.dimension();
        UUID firstId = SceneEditing.levelId(player);
        BlockPos at = new BlockPos(0, SceneBackground.FLAT_SURFACE_Y + 1, 0);
        SandboxLevel[] second = new SandboxLevel[1];
        UUID[] secondId = new UUID[1];
        helper.startSequence()
                .thenExecute(() -> first.setBlockAndUpdate(at, Blocks.OAK_PLANKS.defaultBlockState()))
                .thenIdle(1)
                .thenExecute(() -> {
                    assertTrue(helper, "the first level has an id", firstId != null);
                    assertEq(helper, "its step 1 made", 1, SceneEditing.revision(player));
                    second[0] = open(player, settings, SceneTerrain.EMPTY);
                    assertTrue(
                            helper,
                            "straight into a second level",
                            second[0] != null && second[0] != first && player.level() == second[0]);
                    secondId[0] = SceneEditing.levelId(player);
                    assertTrue(helper, "of another id", secondId[0] != null && !secondId[0].equals(firstId));
                    second[0].setBlockAndUpdate(at, Blocks.GLASS.defaultBlockState());
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    assertEq(helper, "its own step 1 made", 1, SceneEditing.revision(player));
                    assertTrue(helper, "the first level's step 1 refused", !SceneEditing.undo(player, firstId, 1));
                    assertTrue(helper, "and not redone either", !SceneEditing.redo(player, firstId, 1));
                    assertEq(helper, "nothing counted", 1, SceneEditing.revision(player));
                    assertTrue(
                            helper,
                            "the glass still there",
                            second[0].getBlockState(at).is(Blocks.GLASS));
                    assertTrue(helper, "its own step 1 undone", SceneEditing.undo(player, secondId[0], 1));
                    assertTrue(
                            helper,
                            "the glass gone",
                            second[0].getBlockState(at).isAir());
                })
                .thenExecute(() -> leave(helper, player))
                .thenExecute(() -> SceneRecovery.delete(keptFor(player)))
                .thenWaitUntil(() -> {
                    assertGone(helper, firstKey);
                    assertGone(helper, second[0].dimension());
                })
                .thenSucceed();
    }
}
