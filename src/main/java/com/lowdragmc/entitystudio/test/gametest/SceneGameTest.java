package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.scene.SceneBackground;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditing;
import com.lowdragmc.entitystudio.runtime.scene.SceneFile;
import com.lowdragmc.entitystudio.runtime.scene.SceneObjects;
import com.lowdragmc.entitystudio.runtime.scene.SceneRecovery;
import com.lowdragmc.entitystudio.runtime.scene.SceneSettings;
import com.lowdragmc.entitystudio.runtime.scene.SceneTerrain;
import com.lowdragmc.entitystudio.runtime.simulation.PlayerTrips;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationMode;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationNetwork;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationPayloads;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationStage;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.ConnectionProtocol;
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
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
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

    /** A scene never saved, made of {@code terrain}; its unsaved changes kept under {@link #keptFor} the player. */
    @Nullable
    private static SandboxLevel open(ServerPlayer player, SceneSettings settings, SceneTerrain terrain) {
        return open(player, settings, new SceneEditing.Contents(terrain, SceneObjects.read(new ListTag())));
    }

    @Nullable
    private static SandboxLevel open(ServerPlayer player, SceneSettings settings, SceneEditing.Contents contents) {
        return SceneEditing.open(player, Optional.empty(), settings, contents, keptFor(player), false);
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

    private static final BoundingBox SMALL =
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
                    assertEq(helper, "putting it down a step", 1, SceneEditing.revision(player));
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
}
