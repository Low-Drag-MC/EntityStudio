package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.scene.SceneBackground;
import com.lowdragmc.entitystudio.runtime.scene.SceneChunkGenerator;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditing;
import com.lowdragmc.entitystudio.runtime.scene.SceneFile;
import com.lowdragmc.entitystudio.runtime.scene.SceneRecovery;
import com.lowdragmc.entitystudio.runtime.scene.SceneSettings;
import com.lowdragmc.entitystudio.runtime.scene.SceneTerrain;
import com.lowdragmc.entitystudio.runtime.simulation.PlayerTrips;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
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
    /** A level closes once its chunk system is idle, by the clock, while a GameTest server does not sleep. */
    private static final int CLOSE_TICKS = 20_000;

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

    /** A scene never saved, made of {@code terrain}; its unsaved blocks kept under {@link #keptFor} the player. */
    @Nullable
    private static SandboxLevel open(ServerPlayer player, SceneSettings settings, SceneTerrain terrain) {
        return SceneEditing.open(player, Optional.empty(), settings, terrain, keptFor(player), false);
    }

    /** Each test's own: a test that leaves with blocks unsaved deletes what was kept. */
    private static String keptFor(ServerPlayer player) {
        return "gametest+" + player.getUUID();
    }

    private static Path folder(MinecraftServer server, ResourceKey<Level> key) {
        return DimensionType.getStorageFolder(key, server.getWorldPath(LevelResource.ROOT));
    }

    private static void assertGone(GameTestHelper helper, ResourceKey<Level> key) {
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
     * Laid over a chunk being made, a block entity the background left on one of the scene's cells goes with the
     * background's block there; the scene's own are left to be built with the chunk.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theBackgroundsBlockEntitiesGiveWayToTheScenes(GameTestHelper helper) {
        BoundingBox bounds = build(helper);
        ServerLevel level = helper.getLevel();
        SceneTerrain terrain = SceneTerrain.capture(level, bounds);
        BlockPos stone = helper.absolutePos(new BlockPos(0, 1, 0));
        BlockPos chest = helper.absolutePos(new BlockPos(1, 2, 1));
        ProtoChunk generating = new ProtoChunk(
                new ChunkPos(stone),
                UpgradeData.EMPTY,
                level,
                level.registryAccess().registryOrThrow(Registries.BIOME),
                null);
        generating.setBlockState(stone, Blocks.CHEST.defaultBlockState(), false);
        generating.setBlockEntity(new ChestBlockEntity(stone, Blocks.CHEST.defaultBlockState()));
        assertTrue(helper, "the background's chest is there to begin with", generating.getBlockEntity(stone) != null);

        terrain.overlay(generating);

        assertEq(
                helper,
                "the scene's block",
                Blocks.STONE,
                generating.getBlockState(stone).getBlock());
        assertTrue(
                helper,
                "the background's chest gone with its block",
                generating.getBlockEntity(stone) == null && generating.getBlockEntityNbt(stone) == null);
        if (new ChunkPos(chest).equals(generating.getPos())) {
            CompoundTag kept = generating.getBlockEntityNbt(chest);
            assertTrue(
                    helper,
                    "the scene's chest left to be built, full",
                    kept != null && kept.toString().contains("minecraft:diamond"));
        }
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

    /**
     * Respawned in an edit level as it was gone into: creative and flying. A background naming an edit level for its
     * terrain makes the overworld's instead — never an edit level made of an edit level.
     */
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
            assertTrue(
                    helper,
                    "a background of an edit level's terrain is the overworld's",
                    !(new SceneBackground(SceneBackground.Kind.TERRAIN, key).generator(player.server)
                            instanceof SceneChunkGenerator));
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
                    SceneTerrain restored = SceneEditing.readKept(back.server, kept);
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
}
