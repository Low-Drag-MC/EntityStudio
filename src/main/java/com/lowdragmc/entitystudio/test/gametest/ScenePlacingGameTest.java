package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.MountStates;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.BuiltInPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.preload.ESPreload;
import com.lowdragmc.entitystudio.runtime.preload.PreloadHandle;
import com.lowdragmc.entitystudio.runtime.scene.PlaceSceneTask;
import com.lowdragmc.entitystudio.runtime.scene.SceneAnchor;
import com.lowdragmc.entitystudio.runtime.scene.SceneBackground;
import com.lowdragmc.entitystudio.runtime.scene.SceneClip;
import com.lowdragmc.entitystudio.runtime.scene.SceneClips;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditing;
import com.lowdragmc.entitystudio.runtime.scene.SceneFile;
import com.lowdragmc.entitystudio.runtime.scene.SceneLoader;
import com.lowdragmc.entitystudio.runtime.scene.SceneObjects;
import com.lowdragmc.entitystudio.runtime.scene.ScenePlacement;
import com.lowdragmc.entitystudio.runtime.scene.ScenePlacements;
import com.lowdragmc.entitystudio.runtime.scene.ScenePlacing;
import com.lowdragmc.entitystudio.runtime.scene.ScenePreviews;
import com.lowdragmc.entitystudio.runtime.scene.SceneRecovery;
import com.lowdragmc.entitystudio.runtime.scene.SceneSettings;
import com.lowdragmc.entitystudio.runtime.scene.SceneTerrain;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTask;
import com.lowdragmc.entitystudio.runtime.script.ScriptTaskHost;
import com.lowdragmc.entitystudio.runtime.simulation.PlayerTrips;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxPurpose;
import com.lowdragmc.entitystudio.runtime.simulation.Sandboxes;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationMode;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationPayloads;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationStage;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;
import net.minecraft.ResourceLocationException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.entity.animal.Chicken;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.LeashFenceKnotEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.entity.vehicle.Minecart;
import net.minecraft.world.entity.vehicle.MinecartChest;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.ScaffoldingBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * A scene put into a world, pasted into another scene, and played (doc 65 §10.20): where its blocks and objects go
 * turned, what a world leaves out or keeps for later, what the placement notes, and that a large one goes in over several
 * ticks as one step of an edit level's History.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ScenePlacingGameTest {

    private static final String BATCH = "es_scene_place";
    private static final int TICKS = 4_000;

    private ScenePlacingGameTest() {}

    /** What {@link #smallScene} wrote: its id, and the ids of its objects. */
    private record Small(ResourceLocation id, UUID pig, UUID anchor, UUID zombie, UUID stand, UUID body) {}

    /**
     * A 3×2×3 scene built in the test's own area and written as a scene file: stone at its corner, stairs and a chest
     * with two diamonds facing north beside it; a pig, an anchor named {@code boss_spot} facing south, a zombie kept for
     * later, an armor stand only the editor has, and a prefab body with a mover facing south.
     */
    private static Small smallScene(GameTestHelper helper) {
        return smallScene(helper, false);
    }

    /** {@link #smallScene(GameTestHelper)}, its anchor the spawn when {@code spawn}. */
    private static Small smallScene(GameTestHelper helper, boolean spawn) {
        ServerLevel level = helper.getLevel();
        BlockPos base = helper.absolutePos(new BlockPos(0, 2, 0));
        level.setBlockAndUpdate(base, Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(
                base.east(), Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.NORTH));
        BlockPos chestAt = base.south();
        level.setBlockAndUpdate(chestAt, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH));
        if (level.getBlockEntity(chestAt) instanceof ChestBlockEntity chest) {
            chest.setItem(0, new ItemStack(Items.DIAMOND, 2));
        }
        Pig pig = put(level, EntityType.PIG.create(level), base, 1.5, 0, 1.5);
        SceneAnchor anchor = put(level, ESEntities.SCENE_ANCHOR.get().create(level), base, 0.5, 0, 2.5);
        anchor.setCustomName(Component.literal("boss_spot"));
        Zombie zombie = put(level, EntityType.ZOMBIE.create(level), base, 2.5, 0, 0.5);
        zombie.addTag(SceneObjects.SPAWN_LATER);
        ArmorStand stand = put(level, EntityType.ARMOR_STAND.create(level), base, 2.5, 0, 2.5);
        stand.addTag(SceneObjects.EDITOR_ONLY);
        StudioEntity body = put(level, ESEntities.STUDIO_ENTITY.get().create(level), base, 1.5, 1, 0.5);
        MovementComponent mover = MoverPrefabs.give(body);
        assertTrue(helper, "the body has a mover", mover != null);
        ESGameTestHelpers.tick(body);
        mover.state().yaw = 0f;
        BoundingBox bounds = BoundingBox.fromCorners(base, base.offset(2, 1, 2));
        ListTag objects = new ListTag();
        for (Entity entity : List.<Entity>of(pig, anchor, zombie, stand, body)) {
            objects.add(SceneObjects.save(entity));
        }
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(
                EntityStudio.MODID,
                "gametest/placing_" + UUID.randomUUID().toString().substring(0, 8));
        boolean written = SceneFile.write(
                SceneLoader.fileFor(id),
                SceneFile.compose(
                        SceneSettings.DEFAULT
                                .withBounds(bounds)
                                .withSpawn(spawn ? Optional.of(anchor.getUUID()) : Optional.empty()),
                        SceneTerrain.capture(level, bounds).write(level.registryAccess()),
                        objects));
        assertTrue(helper, "the scene written", written);
        Small small = new Small(id, pig.getUUID(), anchor.getUUID(), zombie.getUUID(), stand.getUUID(), body.getUUID());
        for (Entity entity : List.<Entity>of(pig, anchor, zombie, stand, body)) {
            entity.discard();
        }
        return small;
    }

    /** {@code entity} at {@code base} and the offsets, facing south — in no level: only saved. */
    private static <T extends Entity> T put(ServerLevel level, T entity, BlockPos base, double x, double y, double z) {
        entity.moveTo(base.getX() + x, base.getY() + y, base.getZ() + z, 0f, 0f);
        if (entity instanceof StudioEntity) {
            level.addFreshEntity(entity);
        }
        return entity;
    }

    private static void delete(ResourceLocation id) {
        try {
            Files.deleteIfExists(SceneLoader.fileFor(id).toPath());
        } catch (IOException e) {
            EntityStudio.LOGGER.warn("[es] a test's scene was left behind: {}", id, e);
        }
    }

    private static <T extends Entity> List<T> near(ServerLevel level, Class<T> type, Vec3 at) {
        return level.getEntitiesOfClass(type, AABB.ofSize(at, 0.6, 2, 0.6));
    }

    private static boolean keeps(ScenePlacement placement, UUID object) {
        return placement.later().stream().anyMatch(kept -> kept.id().equals(object));
    }

    /**
     * Put into a world turned a quarter clockwise, its box from (10, -60, 10): each block where the turn takes it and
     * turned with it — the chest with its diamonds, the container it was put over emptied, nothing spilled; the pig
     * there with a UUID of its own; the anchor a point of the placement, turned, no entity; the stand left out; the
     * zombie kept with the placement and brought in once; the body with the mover facing where the turn has it, though
     * its saved state had it facing south.
     *
     * <p>A quarter clockwise takes a cell (x, z) to (-z, x) and a point (x, z) to (1 - z, x); the box (0..2, 0..2) to
     * (-2..0, 0..2), so the clip's origin goes to (12, -60, 10).
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = TICKS)
    @PrefixGameTestTemplate(false)
    public static void aSceneIsPutIntoAWorldTurnedAndPlayed(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        Small scene = smallScene(helper);
        ServerPlayer owner = helper.makeMockServerPlayerInLevel();
        SandboxLevel world = Sandboxes.create(server, SimulationStage.FLAT, SimulationMode.PLAY, owner);
        BlockPos stone = new BlockPos(12, -60, 10);
        BlockPos stairs = new BlockPos(12, -60, 11);
        BlockPos chest = new BlockPos(11, -60, 10);
        // nobody stands in it: its bodies tick, and it stays loaded, as a player near them would have it
        world.setChunkForced(0, 0, true);
        // a chest with gold where the stone goes: built over, it is emptied rather than spilt
        world.setBlockAndUpdate(stone, Blocks.CHEST.defaultBlockState());
        if (world.getBlockEntity(stone) instanceof ChestBlockEntity box) {
            box.setItem(0, new ItemStack(Items.GOLD_INGOT, 3));
        }
        @SuppressWarnings("unchecked")
        CompletableFuture<ScenePlacement>[] placing = new CompletableFuture[1];
        ScenePlacement[] placed = new ScenePlacement[1];
        helper.startSequence()
                .thenExecute(() -> placing[0] = ScenePlacing.place(
                        world, scene.id(), new BlockPos(10, -60, 10), Rotation.CLOCKWISE_90, Mirror.NONE))
                .thenWaitUntil(() -> assertTrue(helper, "all in", placing[0].isDone()))
                .thenExecute(() -> {
                    placed[0] = placing[0].join();
                    assertEq(
                            helper,
                            "stone",
                            Blocks.STONE,
                            world.getBlockState(stone).getBlock());
                    assertEq(
                            helper,
                            "the stairs turned with it",
                            Direction.EAST,
                            world.getBlockState(stairs).getValue(StairBlock.FACING));
                    BlockState chestState = world.getBlockState(chest);
                    assertTrue(
                            helper,
                            "the chest turned with it",
                            chestState.is(Blocks.CHEST) && chestState.getValue(ChestBlock.FACING) == Direction.EAST);
                    assertTrue(
                            helper,
                            "its diamonds in it",
                            world.getBlockEntity(chest) instanceof ChestBlockEntity box
                                    && box.getItem(0).is(Items.DIAMOND)
                                    && box.getItem(0).getCount() == 2);
                    assertTrue(
                            helper,
                            "nothing spilled",
                            world.getEntitiesOfClass(ItemEntity.class, new AABB(stone).inflate(6))
                                    .isEmpty());
                    List<Pig> pigs = near(world, Pig.class, new Vec3(11.5, -60, 11.5));
                    assertEq(helper, "the pig where the turn takes it", 1, pigs.size());
                    assertTrue(
                            helper,
                            "with a UUID of its own",
                            !pigs.getFirst().getUUID().equals(scene.pig()));
                    assertEq(
                            helper,
                            "noted as the scene's pig",
                            pigs.getFirst().getUUID(),
                            placed[0].objects().get(scene.pig()));
                    assertTrue(
                            helper,
                            "no anchor entity",
                            world.getEntitiesOfClass(SceneAnchor.class, new AABB(stone).inflate(8))
                                    .isEmpty());
                    ScenePlacement.Anchor spot = placed[0].anchor("boss_spot").orElse(null);
                    assertTrue(
                            helper,
                            "the anchor a point of it",
                            spot != null && spot.id().equals(scene.anchor()));
                    assertEq(helper, "where the turn takes it", 10.5, spot.pos().x, 1e-6);
                    assertEq(helper, "where the turn takes it", 10.5, spot.pos().z, 1e-6);
                    assertEq(helper, "facing a quarter round from south", 90f, spot.yaw(), 1e-3f);
                    assertTrue(
                            helper,
                            "no stand: only the editor has it",
                            world.getEntitiesOfClass(ArmorStand.class, new AABB(stone).inflate(8))
                                    .isEmpty());
                    assertTrue(
                            helper,
                            "no zombie yet",
                            world.getEntitiesOfClass(Zombie.class, new AABB(stone).inflate(8))
                                    .isEmpty());
                    assertTrue(helper, "kept for later", keeps(placed[0], scene.zombie()));
                    assertTrue(
                            helper,
                            "listed in the level",
                            ScenePlacements.of(world).get(placed[0].id()).orElse(null) == placed[0]);
                    Optional<Entity> zombie = placed[0].spawn(world, scene.zombie());
                    assertTrue(
                            helper,
                            "brought in where the turn takes it",
                            zombie.isPresent() && zombie.get().position().distanceTo(new Vec3(12.5, -60, 12.5)) < 1e-3);
                    assertTrue(
                            helper,
                            "and its mark not with it",
                            !zombie.get().getTags().contains(SceneObjects.SPAWN_LATER));
                    assertTrue(
                            helper,
                            "brought in once",
                            placed[0].spawn(world, scene.zombie()).isEmpty());
                })
                // the body's trees built, then its saved state poured in a tick later
                .thenIdle(3)
                .thenExecute(() -> {
                    Entity body = world.getEntity(placed[0].objects().get(scene.body()));
                    MovementComponent mover = body == null ? null : ESEntityRuntime.mover(body);
                    assertTrue(helper, "the body with its mover", mover != null);
                    assertEq(helper, "facing where the turn has it", 90f, mover.state().yaw, 1e-3f);
                })
                .thenExecute(() -> {
                    delete(scene.id());
                    Sandboxes.close(world);
                    server.getPlayerList().remove(owner);
                })
                .thenSucceed();
    }

    /**
     * A 3×2×1 scene — stone, air, stone, nothing over them; a pig over the air, an anchor {@code spot} there, a pig kept
     * for later — written as a scene file.
     */
    private static ResourceLocation rowScene(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = helper.absolutePos(new BlockPos(0, 2, 0));
        level.setBlockAndUpdate(base, Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(base.east(), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(base.east(2), Blocks.STONE.defaultBlockState());
        Pig pig = put(level, EntityType.PIG.create(level), base, 1.5, 0, 0.5);
        SceneAnchor anchor = put(level, ESEntities.SCENE_ANCHOR.get().create(level), base, 1.5, 0, 0.5);
        anchor.setCustomName(Component.literal("spot"));
        Pig kept = put(level, EntityType.PIG.create(level), base, 1.5, 1, 0.5);
        kept.addTag(SceneObjects.SPAWN_LATER);
        BoundingBox bounds = BoundingBox.fromCorners(base, base.offset(2, 1, 0));
        ListTag objects = new ListTag();
        for (Entity entity : List.<Entity>of(pig, anchor, kept)) {
            objects.add(SceneObjects.save(entity));
        }
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(
                EntityStudio.MODID,
                "gametest/rows_" + UUID.randomUUID().toString().substring(0, 8));
        assertTrue(
                helper,
                "the scene written",
                SceneFile.write(
                        SceneLoader.fileFor(id),
                        SceneFile.compose(
                                SceneSettings.DEFAULT.withBounds(bounds),
                                SceneTerrain.capture(level, bounds).write(level.registryAccess()),
                                objects)));
        return id;
    }

    /**
     * The same three blocks put in three times, over glass, dirt and grass, each as asked (doc 65 §10.26): every block
     * takes the glass, the dirt and the grass; all but the air keeps the chest standing where the scene has air, its
     * gold in it; only where there is room keeps the glass and the dirt, and puts its stone where the grass was. Without
     * its entities: no pig, none kept for later — and its anchor all the same. What a cell it leaves as it is had
     * scheduled is still scheduled; what a cell it put a block in had is not.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = TICKS)
    @PrefixGameTestTemplate(false)
    public static void aSceneGoesInOverWhatIsThereAsItsOptionsSay(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ResourceLocation scene = rowScene(helper);
        ServerPlayer owner = helper.makeMockServerPlayerInLevel();
        SandboxLevel world = Sandboxes.create(server, SimulationStage.FLAT, SimulationMode.PLAY, owner);
        world.setChunkForced(0, 0, true);
        int y = -60;
        int[] rows = {2, 5, 8};
        for (int z : rows) {
            world.setBlockAndUpdate(new BlockPos(2, y, z), Blocks.GLASS.defaultBlockState());
            world.setBlockAndUpdate(new BlockPos(3, y, z), Blocks.DIRT.defaultBlockState());
            world.setBlockAndUpdate(new BlockPos(4, y - 1, z), Blocks.GRASS_BLOCK.defaultBlockState());
            world.setBlockAndUpdate(new BlockPos(4, y, z), Blocks.SHORT_GRASS.defaultBlockState());
        }
        BlockPos chest = new BlockPos(3, y, 5);
        world.setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState());
        if (world.getBlockEntity(chest) instanceof ChestBlockEntity box) {
            box.setItem(0, new ItemStack(Items.GOLD_INGOT, 3));
        }
        // ticks a while off, as a pressed button's or a fire's: on two cells each placement leaves, two it builds over
        BlockPos dirtBuiltOver = new BlockPos(3, y, 2);
        BlockPos glassKept = new BlockPos(2, y, 8);
        BlockPos grassBuiltOver = new BlockPos(4, y, 8);
        world.scheduleTick(dirtBuiltOver, Blocks.DIRT, 400);
        world.scheduleTick(chest, Blocks.CHEST, 400);
        world.scheduleTick(glassKept, Blocks.GLASS, 400);
        world.scheduleTick(grassBuiltOver, Blocks.SHORT_GRASS, 400);
        ScenePlacing.Options[] asked = {
            ScenePlacing.Options.DEFAULT,
            ScenePlacing.Options.DEFAULT.withBlocks(ScenePlacing.BlockMode.SKIP_AIR),
            ScenePlacing.Options.DEFAULT
                    .withBlocks(ScenePlacing.BlockMode.KEEP_EXISTING)
                    .withEntities(false)
        };
        List<CompletableFuture<ScenePlacement>> placing = new ArrayList<>();
        helper.startSequence()
                .thenExecute(() -> {
                    for (int i = 0; i < rows.length; i++) {
                        placing.add(ScenePlacing.place(
                                world, scene, new BlockPos(2, y, rows[i]), Rotation.NONE, Mirror.NONE, asked[i]));
                    }
                })
                .thenWaitUntil(
                        () -> assertTrue(helper, "all in", placing.stream().allMatch(CompletableFuture::isDone)))
                .thenExecute(() -> {
                    ScenePlacement all = placing.get(0).join();
                    ScenePlacement skipAir = placing.get(1).join();
                    ScenePlacement keep = placing.get(2).join();
                    assertEq(helper, "every block: stone over the glass", Blocks.STONE, block(world, 2, y, 2));
                    assertEq(helper, "every block: its air over the dirt", Blocks.AIR, block(world, 3, y, 2));
                    assertEq(helper, "every block: stone over the grass", Blocks.STONE, block(world, 4, y, 2));
                    assertEq(helper, "all but air: stone over the glass", Blocks.STONE, block(world, 2, y, 5));
                    assertEq(helper, "all but air: the chest stays", Blocks.CHEST, block(world, 3, y, 5));
                    assertTrue(
                            helper,
                            "and keeps its gold",
                            world.getBlockEntity(chest) instanceof ChestBlockEntity box
                                    && box.getItem(0).is(Items.GOLD_INGOT)
                                    && box.getItem(0).getCount() == 3);
                    assertEq(helper, "all but air: stone over the grass", Blocks.STONE, block(world, 4, y, 5));
                    assertEq(helper, "only where there is room: the glass stays", Blocks.GLASS, block(world, 2, y, 8));
                    assertEq(helper, "only where there is room: the dirt stays", Blocks.DIRT, block(world, 3, y, 8));
                    assertEq(
                            helper,
                            "only where there is room: stone for the grass",
                            Blocks.STONE,
                            block(world, 4, y, 8));
                    for (ScenePlacement withEntities : List.of(all, skipAir)) {
                        assertEq(
                                helper,
                                "its pig placed",
                                1,
                                withEntities.objects().size());
                        assertTrue(
                                helper,
                                "and in the world",
                                withEntities
                                        .entity(
                                                world,
                                                withEntities
                                                        .objects()
                                                        .keySet()
                                                        .iterator()
                                                        .next())
                                        .isPresent());
                        assertEq(
                                helper,
                                "its pig kept for later",
                                1,
                                withEntities.later().size());
                    }
                    assertTrue(
                            helper, "without entities: no pig", keep.objects().isEmpty());
                    assertTrue(
                            helper,
                            "none in the world",
                            near(world, Pig.class, new Vec3(3.5, y, 8.5)).isEmpty());
                    assertTrue(helper, "none kept for later", keep.later().isEmpty());
                    assertTrue(
                            helper,
                            "its anchor all the same",
                            keep.anchor("spot").isPresent());
                    assertEq(
                            helper,
                            "where it is put",
                            3.5,
                            keep.anchor("spot").get().pos().x,
                            1e-6);
                    assertEq(
                            helper,
                            "where it is put",
                            8.5,
                            keep.anchor("spot").get().pos().z,
                            1e-6);
                    assertTrue(
                            helper,
                            "the chest left standing still has its tick",
                            world.getBlockTicks().hasScheduledTick(chest, Blocks.CHEST));
                    assertTrue(
                            helper,
                            "the glass left standing still has its tick",
                            world.getBlockTicks().hasScheduledTick(glassKept, Blocks.GLASS));
                    assertTrue(
                            helper,
                            "the dirt built over has none",
                            !world.getBlockTicks().hasScheduledTick(dirtBuiltOver, Blocks.DIRT));
                    assertTrue(
                            helper,
                            "the grass built over has none",
                            !world.getBlockTicks().hasScheduledTick(grassBuiltOver, Blocks.SHORT_GRASS));
                })
                .thenExecute(() -> {
                    delete(scene);
                    Sandboxes.close(world);
                    server.getPlayerList().remove(owner);
                })
                .thenSucceed();
    }

    private static Block block(Level level, int x, int y, int z) {
        return level.getBlockState(new BlockPos(x, y, z)).getBlock();
    }

    /**
     * Placements kept, found and let go of (doc 65 §10.26): two of the same scene, one over the other's edge — each pig
     * found with its placement the moment it joins the level, before it ever ticks; where both are, the newer first; the
     * scene's, the newer first; a box touching only the second; the zombie kept for later with the one that brought it
     * in, the moment it joins too. The first released: gone from every lookup and from the saved table, twice is not twice; still read — its
     * anchor there — but bringing nothing more in; what it put in the world still there. The second released too, a
     * third is numbered after it: a released number is never another's.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = TICKS)
    @PrefixGameTestTemplate(false)
    public static void aPlacementIsFoundTillItIsReleased(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        Small scene = smallScene(helper);
        ServerPlayer owner = helper.makeMockServerPlayerInLevel();
        SandboxLevel world = Sandboxes.create(server, SimulationStage.FLAT, SimulationMode.PLAY, owner);
        world.setChunkForced(0, 0, true);
        List<CompletableFuture<ScenePlacement>> placing = new ArrayList<>();
        List<Boolean> knownOnJoining = new ArrayList<>();
        Consumer<EntityJoinLevelEvent> joining = event -> {
            if (event.getLevel() == world
                    && (event.getEntity() instanceof Pig || event.getEntity() instanceof Zombie)) {
                knownOnJoining.add(
                        ScenePlacements.of(world).placementOf(event.getEntity()).isPresent());
            }
        };
        helper.startSequence()
                .thenExecute(() -> {
                    NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, EntityJoinLevelEvent.class, joining);
                    placing.add(
                            ScenePlacing.place(world, scene.id(), new BlockPos(2, -60, 2), Rotation.NONE, Mirror.NONE));
                    placing.add(
                            ScenePlacing.place(world, scene.id(), new BlockPos(4, -60, 2), Rotation.NONE, Mirror.NONE));
                })
                .thenWaitUntil(
                        () -> assertTrue(helper, "both in", placing.stream().allMatch(CompletableFuture::isDone)))
                .thenExecute(() -> {
                    assertEq(
                            helper,
                            "each pig known to its placement as it joined",
                            List.of(true, true),
                            knownOnJoining);
                    ScenePlacements placements = ScenePlacements.of(world);
                    ScenePlacement first = placing.get(0).join();
                    ScenePlacement second = placing.get(1).join();
                    assertEq(helper, "numbered in turn", first.id() + 1, second.id());
                    assertEq(
                            helper,
                            "where both are, the newer first",
                            List.of(second, first),
                            placements.at(new BlockPos(4, -60, 3)));
                    assertEq(helper, "where only the first is", List.of(first), placements.at(new BlockPos(3, -60, 3)));
                    assertEq(
                            helper,
                            "the scene's, the newer first",
                            List.of(second, first),
                            placements.ofScene(scene.id()));
                    assertEq(
                            helper,
                            "a box touching only the second",
                            List.of(second),
                            placements.touching(new BoundingBox(6, -64, 0, 9, -50, 9)));
                    Entity firstPig = world.getEntity(first.objects().get(scene.pig()));
                    Entity secondPig = world.getEntity(second.objects().get(scene.pig()));
                    assertTrue(helper, "both pigs in", firstPig != null && secondPig != null);
                    assertEq(helper, "the first's pig", Optional.of(first), placements.placementOf(firstPig));
                    assertEq(helper, "the second's pig", Optional.of(second), placements.placementOf(secondPig));
                    List<Entity> zombies = second.spawn(world, kept -> true);
                    NeoForge.EVENT_BUS.unregister(joining);
                    assertEq(helper, "the second's zombie brought in", 1, zombies.size());
                    assertEq(helper, "known to it as it joined, too", List.of(true, true, true), knownOnJoining);
                    assertEq(
                            helper,
                            "and found with it",
                            Optional.of(second),
                            placements.placementOf(zombies.getFirst()));

                    assertTrue(helper, "released", placements.release(first.id()));
                    assertTrue(helper, "not twice", !placements.release(first.id()));
                    assertTrue(
                            helper, "kept no more", placements.get(first.id()).isEmpty());
                    assertTrue(helper, "marked released", first.released());
                    assertEq(
                            helper,
                            "where both were, only the second",
                            List.of(second),
                            placements.at(new BlockPos(4, -60, 3)));
                    assertEq(helper, "the scene's, only the second", List.of(second), placements.ofScene(scene.id()));
                    assertTrue(
                            helper,
                            "its pig with none",
                            placements.placementOf(firstPig).isEmpty());
                    assertTrue(helper, "and in the world still", world.getEntity(firstPig.getUUID()) != null);
                    assertTrue(
                            helper,
                            "its anchor still read",
                            first.anchor("boss_spot").isPresent());
                    assertTrue(helper, "nothing kept for later", first.later().isEmpty());
                    assertTrue(
                            helper,
                            "nothing brought in",
                            first.spawn(world, scene.zombie()).isEmpty());
                    ListTag saved = placements
                            .save(new CompoundTag(), world.registryAccess())
                            .getList("placements", Tag.TAG_COMPOUND);
                    assertEq(helper, "saved: the second alone", 1, saved.size());
                    assertEq(
                            helper,
                            "saved: the second alone",
                            second.id(),
                            saved.getCompound(0).getInt("id"));
                    // the newest let go of too: a number taken by none kept is still not given again
                    assertTrue(helper, "the second released", placements.release(second.id()));
                    placing.add(
                            ScenePlacing.place(world, scene.id(), new BlockPos(2, -60, 8), Rotation.NONE, Mirror.NONE));
                })
                .thenWaitUntil(
                        () -> assertTrue(helper, "the third in", placing.get(2).isDone()))
                .thenExecute(() -> {
                    assertEq(
                            helper,
                            "numbered after the second, though neither is kept",
                            placing.get(1).join().id() + 1,
                            placing.get(2).join().id());
                    delete(scene.id());
                    Sandboxes.close(world);
                    server.getPlayerList().remove(owner);
                })
                .thenSucceed();
    }

    /**
     * Placed keeping no record (doc 65 §10.27), a placement is only what was handed back: no number, in no lookup — not
     * where it is, not by its scene, not by its pig — and nothing of it noted in the level's table or saved; yet read
     * as any — its anchor there — and its zombie kept for later brought in from it, into its own level alone, one of its
     * objects from then on and found by nothing either. No record to let go of.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = TICKS)
    @PrefixGameTestTemplate(false)
    public static void aPlacementKeepingNoRecordIsOnlyHandedBack(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        Small scene = smallScene(helper);
        ServerPlayer owner = helper.makeMockServerPlayerInLevel();
        SandboxLevel world = Sandboxes.create(server, SimulationStage.FLAT, SimulationMode.PLAY, owner);
        world.setChunkForced(0, 0, true);
        List<CompletableFuture<ScenePlacement>> placing = new ArrayList<>();
        helper.startSequence()
                .thenExecute(() -> placing.add(ScenePlacing.place(
                        world,
                        scene.id(),
                        new BlockPos(2, -60, 2),
                        Rotation.NONE,
                        Mirror.NONE,
                        ScenePlacing.Options.DEFAULT.withRecord(false))))
                .thenWaitUntil(() -> assertTrue(helper, "in", placing.getFirst().isDone()))
                .thenExecute(() -> {
                    ScenePlacement placed = placing.getFirst().join();
                    ScenePlacements placements = ScenePlacements.of(world);
                    assertTrue(helper, "no record", !placed.recorded() && !placed.released());
                    assertEq(helper, "no number", 0, placed.id());
                    assertTrue(
                            helper,
                            "not where it is",
                            placements.at(new BlockPos(3, -60, 3)).isEmpty());
                    assertTrue(
                            helper,
                            "not by its scene",
                            placements.ofScene(scene.id()).isEmpty());
                    assertTrue(helper, "none kept at all", placements.all().isEmpty());
                    Entity pig = world.getEntity(placed.objects().get(scene.pig()));
                    assertTrue(helper, "its pig in", pig != null);
                    assertTrue(
                            helper,
                            "not by its pig",
                            placements.placementOf(pig).isEmpty());
                    assertTrue(
                            helper,
                            "its anchor read",
                            placed.anchor("boss_spot").isPresent());
                    assertTrue(helper, "its zombie kept for later", keeps(placed, scene.zombie()));
                    assertTrue(
                            helper,
                            "not into another level",
                            placed.spawn(helper.getLevel(), scene.zombie()).isEmpty());
                    assertTrue(helper, "and kept still", keeps(placed, scene.zombie()));
                    Entity zombie = placed.spawn(world, scene.zombie()).orElse(null);
                    assertTrue(helper, "brought in", zombie != null && !zombie.isRemoved());
                    assertEq(
                            helper,
                            "one of its objects now",
                            zombie.getUUID(),
                            placed.objects().get(scene.zombie()));
                    assertTrue(
                            helper,
                            "found by nothing either",
                            placements.placementOf(zombie).isEmpty());
                    assertTrue(helper, "no record to let go of", !placed.release());
                    assertTrue(helper, "nothing noted in the table", !placements.isDirty());
                    assertTrue(
                            helper,
                            "nor saved",
                            placements
                                    .save(new CompoundTag(), world.registryAccess())
                                    .getList("placements", Tag.TAG_COMPOUND)
                                    .isEmpty());
                })
                .thenExecute(() -> {
                    delete(scene.id());
                    Sandboxes.close(world);
                    server.getPlayerList().remove(owner);
                })
                .thenSucceed();
    }

    /**
     * Asked to, a scene clears its box before it goes in (doc 65 §10.27): the pig standing there, the minecart with its
     * diamond, the gold lying there, a boat tied to a fence post outside, the knot on a post inside go — and not an item
     * comes of any of them while it goes in or just after: not the diamond, not the boat's lead, not the lead of the pig
     * outside tied to that knot, which is let go of. The villager in it goes, its bed outside free again. The player in
     * its box stays, and the boat it sits in; the pig it was told to spare stays (§10.28), and the minecart it sits in,
     * and the chicken on its back; a pig a block outside stays. The same scene put in unasked leaves the pig in its box
     * as it was. Each brings its own pig in all the same. In the test's own level, where a player can be.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = TICKS)
    @PrefixGameTestTemplate(false)
    public static void aSceneClearsItsBoxFirstWhenAsked(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ResourceLocation scene = roomScene(helper);
        for (int x = 4; x <= 16; x++) {
            for (int z = 4; z <= 20; z++) {
                helper.setBlock(x, 9, z, Blocks.STONE);
                for (int y = 10; y <= 12; y++) {
                    helper.setBlock(x, y, z, Blocks.AIR);
                }
            }
        }
        // each box five cells along x, three along z: x 8 to 12 and z 8 to 10, cleared; z 14 to 16, not
        BlockPos cleared = helper.absolutePos(new BlockPos(8, 10, 8));
        BlockPos left = helper.absolutePos(new BlockPos(8, 10, 14));
        BoundingBox clearedBox = BoundingBox.fromCorners(cleared, cleared.offset(4, 1, 2));
        AABB around = AABB.of(clearedBox).inflate(4);
        Pig standing = stillPig(helper, 8.5, 10, 8.5);
        Vec3 goldAt = helper.absoluteVec(new Vec3(9.5, 10.2, 8.5));
        ItemEntity gold = new ItemEntity(level, goldAt.x, goldAt.y, goldAt.z, new ItemStack(Items.GOLD_INGOT));
        gold.setNeverPickUp();
        level.addFreshEntity(gold);
        MinecartChest cart = helper.spawn(EntityType.CHEST_MINECART, new Vec3(11.5, 10, 8.5));
        cart.setItem(0, new ItemStack(Items.DIAMOND));
        Boat carrying = helper.spawn(EntityType.BOAT, new Vec3(10.5, 10, 10.5));
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        Vec3 aboard = helper.absoluteVec(new Vec3(10.5, 10, 10.5));
        player.moveTo(aboard.x, aboard.y, aboard.z);
        assertTrue(helper, "the player aboard", player.startRiding(carrying, true));
        Minecart sparedIn = helper.spawn(EntityType.MINECART, new Vec3(12.5, 10, 8.5));
        Pig spared = stillPig(helper, 12.5, 10, 8.5);
        assertTrue(helper, "the spared pig in its minecart", spared.startRiding(sparedIn, true));
        Chicken sparedOn = helper.spawn(EntityType.CHICKEN, new Vec3(12.5, 10, 8.5));
        sparedOn.setNoAi(true);
        assertTrue(helper, "a chicken on its back", sparedOn.startRiding(spared, true));
        // a boat in the box tied to a post outside it, a pig outside tied to a post in it
        helper.setBlock(8, 10, 12, Blocks.OAK_FENCE);
        LeashFenceKnotEntity knotOut =
                LeashFenceKnotEntity.getOrCreateKnot(level, helper.absolutePos(new BlockPos(8, 10, 12)));
        Boat tiedIn = helper.spawn(EntityType.BOAT, new Vec3(8.5, 10, 10.5));
        tiedIn.setLeashedTo(knotOut, true);
        helper.setBlock(12, 10, 10, Blocks.OAK_FENCE);
        LeashFenceKnotEntity knotIn =
                LeashFenceKnotEntity.getOrCreateKnot(level, helper.absolutePos(new BlockPos(12, 10, 10)));
        Pig tiedOut = stillPig(helper, 14.5, 10, 10.5);
        tiedOut.setLeashedTo(knotIn, true);
        Villager villager = helper.spawn(EntityType.VILLAGER, new Vec3(9.5, 10, 9.5));
        villager.setNoAi(true);
        BlockPos bed = helper.absolutePos(new BlockPos(6, 10, 6));
        BlockState foot = Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.NORTH);
        level.setBlockAndUpdate(bed.south(), foot);
        level.setBlockAndUpdate(bed, foot.setValue(BedBlock.PART, BedPart.HEAD));
        Pig outside = stillPig(helper, 13.5, 10, 8.5);
        Pig stays = stillPig(helper, 10.5, 10, 15.5);
        List<ItemEntity> spilled = new ArrayList<>();
        Consumer<EntityJoinLevelEvent> spilling = event -> {
            if (event.getLevel() == level
                    && event.getEntity() instanceof ItemEntity item
                    && around.contains(item.position())) {
                spilled.add(item);
            }
        };
        List<CompletableFuture<ScenePlacement>> placing = new ArrayList<>();
        helper.startSequence()
                // a bed is a home once the level has noted it, which it does a little after the block goes in
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "the bed a home",
                        level.getPoiManager().getType(bed).isPresent()))
                .thenExecute(() -> {
                    assertTrue(
                            helper,
                            "the villager's",
                            level.getPoiManager()
                                    .take(home -> home.is(PoiTypes.HOME), (home, at) -> at.equals(bed), bed, 1)
                                    .isPresent());
                    villager.getBrain().setMemory(MemoryModuleType.HOME, GlobalPos.of(level.dimension(), bed));
                    // set on what carries them by now, and in the box: only being spared keeps them
                    assertTrue(
                            helper,
                            "the spared pig, and the chicken on its back, in the box",
                            clearedBox.isInside(spared.blockPosition())
                                    && clearedBox.isInside(sparedOn.blockPosition()));
                    NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, EntityJoinLevelEvent.class, spilling);
                    placing.add(ScenePlacing.place(
                            level,
                            scene,
                            cleared,
                            Rotation.NONE,
                            Mirror.NONE,
                            ScenePlacing.Options.DEFAULT.withClearEntities(true).withSpared(spared)));
                    placing.add(ScenePlacing.place(level, scene, left, Rotation.NONE, Mirror.NONE));
                })
                .thenWaitUntil(
                        () -> assertTrue(helper, "both in", placing.stream().allMatch(CompletableFuture::isDone)))
                // a tied one drops its lead the tick after what held it is gone
                .thenIdle(2)
                .thenExecute(() -> {
                    NeoForge.EVENT_BUS.unregister(spilling);
                    ScenePlacement clearing = placing.get(0).join();
                    ScenePlacement leaving = placing.get(1).join();
                    assertTrue(helper, "the pig standing in it gone", standing.isRemoved());
                    assertTrue(helper, "the minecart gone", cart.isRemoved());
                    assertTrue(helper, "the gold gone", gold.isRemoved());
                    assertTrue(helper, "the boat tied outside gone", tiedIn.isRemoved());
                    assertTrue(helper, "the knot in it gone", knotIn.isRemoved());
                    assertTrue(helper, "the pig tied to it let go of", !tiedOut.isRemoved() && !tiedOut.isLeashed());
                    assertTrue(helper, "nothing spilled: " + spilled, spilled.isEmpty());
                    assertTrue(helper, "the villager gone", villager.isRemoved());
                    assertEq(
                            helper,
                            "its bed free again",
                            1,
                            level.getPoiManager().getFreeTickets(bed));
                    assertTrue(
                            helper, "the player stays, aboard", !player.isRemoved() && player.getVehicle() == carrying);
                    assertTrue(helper, "and the boat", !carrying.isRemoved());
                    assertTrue(
                            helper,
                            "the spared pig stays, in its minecart",
                            !spared.isRemoved() && spared.getVehicle() == sparedIn && !sparedIn.isRemoved());
                    assertTrue(
                            helper,
                            "and the chicken on its back",
                            !sparedOn.isRemoved() && sparedOn.getVehicle() == spared);
                    assertTrue(helper, "a pig a block outside stays", !outside.isRemoved());
                    assertTrue(helper, "unasked, the pig in its box stays", !stays.isRemoved());
                    for (ScenePlacement placement : List.of(clearing, leaving)) {
                        assertEq(
                                helper,
                                "its own pig placed",
                                1,
                                placement.objects().size());
                        assertEq(
                                helper,
                                "and in",
                                1,
                                placement.loaded(level, entity -> true).size());
                    }
                    for (ScenePlacement placement : List.of(clearing, leaving)) {
                        placement.loaded(level, entity -> true).forEach(Entity::discard);
                        placement.release();
                    }
                    player.stopRiding();
                    level.getServer().getPlayerList().remove(player);
                    for (Entity entity :
                            List.<Entity>of(carrying, sparedOn, spared, sparedIn, outside, stays, tiedOut, knotOut)) {
                        entity.discard();
                    }
                    delete(scene);
                })
                .thenSucceed();
    }

    /**
     * A 5×2×3 scene — stone at its corner, air the rest; a pig in its middle, standing still — written as a scene
     * file.
     */
    private static ResourceLocation roomScene(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = helper.absolutePos(new BlockPos(0, 2, 0));
        BoundingBox bounds = BoundingBox.fromCorners(base, base.offset(4, 1, 2));
        for (BlockPos pos : BlockPos.betweenClosed(base, base.offset(4, 1, 2))) {
            level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        }
        level.setBlockAndUpdate(base, Blocks.STONE.defaultBlockState());
        Pig pig = put(level, EntityType.PIG.create(level), base, 2.5, 0, 1.5);
        pig.setNoAi(true);
        ListTag objects = new ListTag();
        objects.add(SceneObjects.save(pig));
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(
                EntityStudio.MODID,
                "gametest/room_" + UUID.randomUUID().toString().substring(0, 8));
        assertTrue(
                helper,
                "the scene written",
                SceneFile.write(
                        SceneLoader.fileFor(id),
                        SceneFile.compose(
                                SceneSettings.DEFAULT.withBounds(bounds),
                                SceneTerrain.capture(level, bounds).write(level.registryAccess()),
                                objects)));
        return id;
    }

    /** A pig at the test's {@code x, y, z}, standing still. */
    private static Pig stillPig(GameTestHelper helper, double x, double y, double z) {
        Pig pig = helper.spawn(EntityType.PIG, new Vec3(x, y, z));
        pig.setNoAi(true);
        return pig;
    }

    /** A pig at {@code x, y, z} of {@code level}, standing still in the air. */
    private static Pig floatingPig(ServerLevel level, double x, double y, double z) {
        Pig pig = EntityType.PIG.create(level);
        pig.moveTo(x, y, z, 0f, 0f);
        pig.setNoAi(true);
        pig.setNoGravity(true);
        level.addFreshEntity(pig);
        return pig;
    }

    /**
     * A scene going in over several ticks clears its box twice (doc 65 §10.27): what stood in it is gone while its
     * blocks are still going in, and what came into it meanwhile is gone once they are in. The flat ground and the air
     * over it, 128 across.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = TICKS)
    @PrefixGameTestTemplate(false)
    public static void aLargeSceneClearsItsBoxTwice(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer owner = helper.makeMockServerPlayerInLevel();
        SandboxLevel world = Sandboxes.create(server, SimulationStage.FLAT, SimulationMode.PLAY, owner);
        world.setChunkForced(0, 0, true);
        BoundingBox ground = new BoundingBox(0, -64, 0, 127, -59, 127);
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(
                EntityStudio.MODID,
                "gametest/large_clear_" + UUID.randomUUID().toString().substring(0, 8));
        SceneFile.write(
                SceneLoader.fileFor(id),
                SceneFile.compose(
                        SceneSettings.DEFAULT.withBounds(ground),
                        SceneTerrain.capture(world, ground).write(world.registryAccess()),
                        new ListTag()));
        // the box from (0, -30, 0): bedrock, dirt, dirt, grass, then the two of air the pigs float in
        BlockPos first = new BlockPos(0, -30, 0);
        BlockPos last = new BlockPos(127, -27, 127);
        Pig[] there = new Pig[1];
        Pig[] cameIn = new Pig[1];
        boolean[] goneWhileGoingIn = {false};
        @SuppressWarnings("unchecked")
        CompletableFuture<ScenePlacement>[] placing = new CompletableFuture[1];
        helper.startSequence()
                .thenWaitUntil(() ->
                        assertTrue(helper, "its entities read in", world.areEntitiesLoaded(ChunkPos.asLong(0, 0))))
                .thenExecute(() -> {
                    there[0] = floatingPig(world, 8.5, -26, 8.5);
                    placing[0] = ScenePlacing.place(
                            world,
                            id,
                            first,
                            Rotation.NONE,
                            Mirror.NONE,
                            ScenePlacing.Options.DEFAULT.withClearEntities(true));
                })
                .thenWaitUntil(() -> {
                    boolean done = placing[0].isDone();
                    boolean partly = world.getBlockState(first).is(Blocks.BEDROCK)
                            && !world.getBlockState(last).is(Blocks.GRASS_BLOCK);
                    if (!done && partly) {
                        goneWhileGoingIn[0] |= there[0].isRemoved();
                        if (cameIn[0] == null) {
                            cameIn[0] = floatingPig(world, 4.5, -26, 4.5);
                        }
                    }
                    assertTrue(helper, "all in", done);
                })
                .thenExecute(() -> {
                    assertTrue(helper, "what stood in it gone while its blocks went in", goneWhileGoingIn[0]);
                    assertTrue(helper, "one came in meanwhile", cameIn[0] != null);
                    assertTrue(helper, "and is gone too", cameIn[0].isRemoved());
                    placing[0].join().release();
                    delete(id);
                    Sandboxes.close(world);
                    server.getPlayerList().remove(owner);
                })
                .thenSucceed();
    }

    /**
     * {@code /es scene place} as its arguments say (doc 65 §10.26, §10.27): all but its air, its record kept, the glass
     * where it has air left; every block, the pig in its box cleared first, no record kept; a blocks argument it does
     * not know refused, nothing placed. {@code /es scene placements release} lets the kept one go, once.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = TICKS)
    @PrefixGameTestTemplate(false)
    public static void theCommandPlacesAsItsArgumentsSay(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ResourceLocation scene = rowScene(helper);
        ServerPlayer owner = helper.makeMockServerPlayerInLevel();
        SandboxLevel world = Sandboxes.create(server, SimulationStage.FLAT, SimulationMode.PLAY, owner);
        world.setChunkForced(0, 0, true);
        int y = -60;
        world.setBlockAndUpdate(new BlockPos(3, y, 2), Blocks.GLASS.defaultBlockState());
        Pig inTheWay = EntityType.PIG.create(world);
        inTheWay.moveTo(3.5, y, 5.5, 0f, 0f);
        inTheWay.setNoAi(true);
        world.addFreshEntity(inTheWay);
        CommandSourceStack source =
                server.createCommandSourceStack().withLevel(world).withSuppressedOutput();
        CommandDispatcher<CommandSourceStack> commands = server.getCommands().getDispatcher();
        boolean[] refused = new boolean[1];
        helper.startSequence()
                .thenExecute(() -> {
                    assertEq(
                            helper,
                            "placing all but its air",
                            1,
                            run(
                                    commands,
                                    source,
                                    "es scene place " + scene + " 2 " + y + " 2 none none skip_air true"));
                    assertEq(
                            helper,
                            "placing it clearing first, keeping no record",
                            1,
                            run(
                                    commands,
                                    source,
                                    "es scene place " + scene + " 2 " + y + " 5 none none all true true false"));
                    try {
                        commands.execute("es scene place " + scene + " 2 " + y + " 8 none none nowhere", source);
                    } catch (CommandSyntaxException expected) {
                        refused[0] = true;
                    }
                })
                .thenWaitUntil(() -> assertTrue(helper, "all in", !ScenePlacing.busy(world)))
                .thenExecute(() -> {
                    ScenePlacements placements = ScenePlacements.of(world);
                    List<ScenePlacement> kept = placements.at(new BlockPos(2, y, 2));
                    assertEq(helper, "all but its air, kept", 1, kept.size());
                    assertEq(helper, "its stone in", Blocks.STONE, block(world, 2, y, 2));
                    assertEq(helper, "the glass where it has air", Blocks.GLASS, block(world, 3, y, 2));
                    assertTrue(
                            helper,
                            "no record of the other",
                            placements.at(new BlockPos(2, y, 5)).isEmpty());
                    assertEq(helper, "yet its stone in", Blocks.STONE, block(world, 2, y, 5));
                    assertTrue(helper, "the pig in its box cleared", inTheWay.isRemoved());
                    assertTrue(
                            helper,
                            "and its own pig in",
                            !near(world, Pig.class, new Vec3(3.5, y, 5.5)).isEmpty());
                    assertTrue(helper, "a blocks argument it does not know refused", refused[0]);
                    assertEq(helper, "and nothing placed", Blocks.AIR, block(world, 2, y, 8));
                    int id = kept.getFirst().id();
                    assertEq(helper, "released", 1, run(commands, source, "es scene placements release " + id));
                    assertEq(helper, "not twice", 0, run(commands, source, "es scene placements release " + id));
                    assertTrue(helper, "kept no more", placements.get(id).isEmpty());
                })
                .thenExecute(() -> {
                    delete(scene);
                    Sandboxes.close(world);
                    server.getPlayerList().remove(owner);
                })
                .thenSucceed();
    }

    /** {@code command} run as {@code source}: what it returned. */
    private static int run(CommandDispatcher<CommandSourceStack> commands, CommandSourceStack source, String command) {
        try {
            return commands.execute(command, source);
        } catch (CommandSyntaxException e) {
            throw new GameTestAssertException("refused: " + command + ": " + e.getMessage());
        }
    }

    /**
     * A scene with a great many blocks goes in a slice a tick: seen part in — its lowest layer's first cells there, its
     * top layer's last not yet — and then whole.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = TICKS)
    @PrefixGameTestTemplate(false)
    public static void aLargeSceneGoesInOverSeveralTicks(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer owner = helper.makeMockServerPlayerInLevel();
        SandboxLevel world = Sandboxes.create(server, SimulationStage.FLAT, SimulationMode.PLAY, owner);
        // the flat ground itself, 128 across: bedrock, two of dirt, grass — and sand on a slab in its lowest two
        // layers.
        // Whole blocks go in first, so the sand goes in ticks before the slab under it: put off, its fall never comes
        BoundingBox ground = new BoundingBox(0, -64, 0, 127, -61, 127);
        world.setBlock(new BlockPos(5, -64, 5), Blocks.SMOOTH_STONE_SLAB.defaultBlockState(), Block.UPDATE_CLIENTS);
        world.setBlock(new BlockPos(5, -63, 5), Blocks.SAND.defaultBlockState(), Block.UPDATE_CLIENTS);
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(
                EntityStudio.MODID,
                "gametest/large_" + UUID.randomUUID().toString().substring(0, 8));
        SceneFile.write(
                SceneLoader.fileFor(id),
                SceneFile.compose(
                        SceneSettings.DEFAULT.withBounds(ground),
                        SceneTerrain.capture(world, ground).write(world.registryAccess()),
                        new ListTag()));
        BlockPos first = new BlockPos(0, -30, 0);
        BlockPos last = new BlockPos(127, -27, 127);
        boolean[] partly = {false};
        @SuppressWarnings("unchecked")
        CompletableFuture<ScenePlacement>[] placing = new CompletableFuture[1];
        helper.startSequence()
                .thenExecute(() -> placing[0] = ScenePlacing.place(world, id, first, Rotation.NONE, Mirror.NONE))
                .thenWaitUntil(() -> {
                    boolean firstIn = world.getBlockState(first).is(Blocks.BEDROCK);
                    boolean lastIn = world.getBlockState(last).is(Blocks.GRASS_BLOCK);
                    partly[0] |= firstIn && !lastIn;
                    assertTrue(helper, "all in", placing[0].isDone());
                })
                .thenExecute(() -> {
                    assertTrue(helper, "seen part in", partly[0]);
                    assertEq(
                            helper,
                            "the first corner",
                            Blocks.BEDROCK,
                            world.getBlockState(first).getBlock());
                    assertEq(
                            helper,
                            "the last corner",
                            Blocks.GRASS_BLOCK,
                            world.getBlockState(last).getBlock());
                    assertEq(
                            helper,
                            "the dirt between",
                            Blocks.DIRT,
                            world.getBlockState(new BlockPos(64, -29, 64)).getBlock());
                })
                // past when a fall scheduled as the sand went in would have come
                .thenIdle(10)
                .thenExecute(() -> {
                    assertEq(
                            helper,
                            "the slab under it",
                            Blocks.SMOOTH_STONE_SLAB,
                            world.getBlockState(new BlockPos(5, -30, 5)).getBlock());
                    assertEq(
                            helper,
                            "the sand still on it",
                            Blocks.SAND,
                            world.getBlockState(new BlockPos(5, -29, 5)).getBlock());
                    delete(id);
                    Sandboxes.close(world);
                    server.getPlayerList().remove(owner);
                })
                .thenSucceed();
    }

    /** {@code bounds} of {@code level} as a scene file of its blocks alone: @return its id */
    private static ResourceLocation blocksScene(
            GameTestHelper helper, ServerLevel level, BoundingBox bounds, String name) {
        return terrainScene(helper, bounds, SceneTerrain.capture(level, bounds).write(level.registryAccess()), name);
    }

    /** A scene file of {@code bounds} and {@code terrain}, as {@link SceneTerrain#write} writes it, and no objects. */
    private static ResourceLocation terrainScene(
            GameTestHelper helper, BoundingBox bounds, CompoundTag terrain, String name) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(
                EntityStudio.MODID,
                "gametest/" + name + "_" + UUID.randomUUID().toString().substring(0, 8));
        assertTrue(
                helper,
                "the scene written",
                SceneFile.write(
                        SceneLoader.fileFor(id),
                        SceneFile.compose(SceneSettings.DEFAULT.withBounds(bounds), terrain, new ListTag())));
        return id;
    }

    /** How many chunks from {@code min} to {@code max} each way are loaded whole: none loaded by asking. */
    private static int chunksLoaded(ServerLevel level, int min, int max) {
        int loaded = 0;
        for (int x = min; x <= max; x++) {
            for (int z = min; z <= max; z++) {
                if (level.getChunkSource().getChunkNow(x, z) != null) {
                    loaded++;
                }
            }
        }
        return loaded;
    }

    /** Whether each chunk from ({@code minX}, {@code minZ}) to ({@code maxX}, {@code maxZ}) ticks, its entities in. */
    private static boolean ticking(ServerLevel level, int minX, int minZ, int maxX, int maxZ) {
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                long chunk = ChunkPos.asLong(x, z);
                if (!level.getChunkSource().isPositionTicking(chunk) || !level.areEntitiesLoaded(chunk)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Why {@code placing} was turned down before anything went in; null when it was not — going in, or in. */
    @Nullable
    private static Component refusedAtOnce(CompletableFuture<?> placing) {
        return placing.handle((done, failed) -> {
                    Throwable why = failed instanceof CompletionException wrapped && wrapped.getCause() != null
                            ? wrapped.getCause()
                            : failed;
                    return why instanceof ScenePlacing.Refused refused ? refused.reason() : null;
                })
                .getNow(null);
    }

    /**
     * Two placements over the same chunks each hold them: a layer of grass, in a few ticks, and the flat ground over it,
     * 128 across, still going in after. A few ticks after the first is done — past those a chunk read for a block
     * stays held for — every chunk the second holds is loaded: its box's columns, and the ring round them for its
     * edges. Keyed by the chunk alone, its tickets were the first's, and went with them. Fresh chunks nobody stands in:
     * nothing else holds them.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = TICKS)
    @PrefixGameTestTemplate(false)
    public static void twoPlacementsOverTheSameChunksEachHoldThem(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer owner = helper.makeMockServerPlayerInLevel();
        SandboxLevel world = Sandboxes.create(server, SimulationStage.FLAT, SimulationMode.PLAY, owner);
        ResourceLocation ground =
                blocksScene(helper, world, new BoundingBox(0, -64, 0, 127, -61, 127), "shared_ground");
        ResourceLocation grass = blocksScene(helper, world, new BoundingBox(0, -61, 0, 129, -61, 129), "shared_grass");
        // the ground's box from (1024, -30, 1024) and the grass's a block wider each way under it: both hold chunks 63
        // to 72 each way — the ground its box's 64 to 71, and those round them for its edges
        BlockPos groundAt = new BlockPos(1024, -30, 1024);
        BlockPos grassAt = new BlockPos(1023, -40, 1023);
        ScenePlacing.Options noRecord = ScenePlacing.Options.DEFAULT.withRecord(false);
        List<CompletableFuture<ScenePlacement>> placing = new ArrayList<>();
        helper.startSequence()
                .thenExecute(() -> {
                    assertEq(helper, "none of the chunks loaded yet", 0, chunksLoaded(world, 63, 72));
                    placing.add(ScenePlacing.place(world, grass, grassAt, Rotation.NONE, Mirror.NONE, noRecord));
                    placing.add(ScenePlacing.place(world, ground, groundAt, Rotation.NONE, Mirror.NONE, noRecord));
                })
                .thenWaitUntil(
                        () -> assertTrue(helper, "the grass in", placing.get(0).isDone()))
                .thenIdle(3)
                .thenExecute(() -> {
                    assertTrue(helper, "the grass in whole", !placing.get(0).isCompletedExceptionally());
                    assertTrue(
                            helper, "the ground still going in", !placing.get(1).isDone());
                    assertEq(helper, "every chunk the ground holds loaded", 100, chunksLoaded(world, 63, 72));
                })
                .thenWaitUntil(
                        () -> assertTrue(helper, "the ground in", placing.get(1).isDone()))
                .thenExecute(() -> {
                    assertEq(helper, "its far corner", Blocks.GRASS_BLOCK, block(world, 1151, -27, 1151));
                    delete(ground);
                    delete(grass);
                    Sandboxes.close(world);
                    server.getPlayerList().remove(owner);
                })
                .thenSucceed();
    }

    /**
     * Scaffolding put in a slice asks for its tick the next one: put off, it stands till what it rests on is in. A scene
     * of the air over the ground, 128 across, a barrel every eight blocks each way and scaffolding on each, put into
     * the ground where it ticks — nothing left where the barrels go: the scene's air clears the ground, the scaffolding
     * goes in with the air, slices before the barrels, which have block entities, go in last. Seen standing before its
     * barrel was in; once all is in, each stands on its barrel, and none was dropped.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = TICKS)
    @PrefixGameTestTemplate(false)
    public static void scaffoldingPutInASliceStandsTillWhatItRestsOnIsIn(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer owner = helper.makeMockServerPlayerInLevel();
        SandboxLevel world = Sandboxes.create(server, SimulationStage.FLAT, SimulationMode.PLAY, owner);
        // the ground it goes into, x 256 to 383, ticks as one a player stands by does
        for (int x = 16; x <= 23; x++) {
            for (int z = 0; z <= 7; z++) {
                world.setChunkForced(x, z, true);
            }
        }
        List<BlockPos> posts = new ArrayList<>();
        for (int x = 3; x < 128; x += 8) {
            for (int z = 3; z < 128; z += 8) {
                posts.add(new BlockPos(x, 0, z));
            }
        }
        BlockState scaffolding = Blocks.SCAFFOLDING
                .defaultBlockState()
                .setValue(ScaffoldingBlock.DISTANCE, 0)
                .setValue(ScaffoldingBlock.BOTTOM, false);
        int y = -64;
        BlockPos at = new BlockPos(256, y, 0);
        BlockPos firstOn = at.offset(posts.getFirst()).above();
        ResourceLocation[] scene = new ResourceLocation[1];
        boolean[] partly = {false};
        @SuppressWarnings("unchecked")
        CompletableFuture<ScenePlacement>[] placing = new CompletableFuture[1];
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "the ground ticking", ticking(world, 15, -1, 24, 8)))
                .thenExecute(() -> {
                    for (BlockPos post : posts) {
                        world.setBlock(post.atY(-60), Blocks.BARREL.defaultBlockState(), Block.UPDATE_CLIENTS);
                        world.setBlock(post.atY(-59), scaffolding, Block.UPDATE_CLIENTS);
                        world.setBlock(at.offset(post), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                    }
                    scene[0] = blocksScene(helper, world, new BoundingBox(0, -60, 0, 127, -57, 127), "scaffolding");
                    placing[0] = ScenePlacing.place(
                            world,
                            scene[0],
                            at,
                            Rotation.NONE,
                            Mirror.NONE,
                            ScenePlacing.Options.DEFAULT.withRecord(false));
                })
                .thenWaitUntil(() -> {
                    partly[0] |= world.getBlockState(firstOn).is(Blocks.SCAFFOLDING)
                            && !world.getBlockState(firstOn.below()).is(Blocks.BARREL);
                    assertTrue(helper, "all in", placing[0].isDone());
                })
                // past when a tick it asked for, not put off, would have come
                .thenIdle(3)
                .thenExecute(() -> {
                    assertTrue(helper, "seen standing before its barrel was in", partly[0]);
                    long standing = posts.stream()
                            .filter(post ->
                                    world.getBlockState(at.offset(post).above()).is(Blocks.SCAFFOLDING))
                            .count();
                    assertEq(helper, "every scaffolding standing", (long) posts.size(), standing);
                    assertTrue(helper, "each on its barrel", posts.stream().allMatch(post -> world.getBlockState(
                                    at.offset(post))
                            .is(Blocks.BARREL)));
                    assertTrue(
                            helper,
                            "none dropped",
                            world.getEntitiesOfClass(ItemEntity.class, new AABB(256, y, 0, 384, y + 8, 128))
                                    .isEmpty());
                    delete(scene[0]);
                    Sandboxes.close(world);
                    server.getPlayerList().remove(owner);
                })
                .thenSucceed();
    }

    /**
     * A placement starved by an older one keeps its sand up: its blocks' ticks are put off whether it had a slice that
     * tick or not. The flat ground, 128 across, on a layer of slabs, sand in each of its layers every eight blocks along
     * every row, on a slab of its own — whole blocks go in first, so all its sand goes in before any slab, and any slice
     * of them some. Put in where it ticks while an older placement waits for its chunks' entities, read in the next
     * tick: seen putting sand in one tick and none the next, the older one taking that tick's slice — and once all is
     * in, every sand is where it was put. Its own batch: another test's placement older than both would take their
     * slices before either.
     */
    @GameTest(template = "empty", batch = BATCH + "_starved", timeoutTicks = TICKS)
    @PrefixGameTestTemplate(false)
    public static void aStarvedPlacementsSandStaysUp(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer owner = helper.makeMockServerPlayerInLevel();
        SandboxLevel world = Sandboxes.create(server, SimulationStage.FLAT, SimulationMode.PLAY, owner);
        for (int x = 0; x <= 7; x++) {
            for (int z = 0; z <= 7; z++) {
                world.setChunkForced(x, z, true);
            }
        }
        BlockState slab = Blocks.SMOOTH_STONE_SLAB.defaultBlockState();
        // the starved one's sand in the ground, in every row of each layer, each layer's at z of its own
        List<BlockPos> sand = new ArrayList<>();
        for (int layer = 1; layer <= 3; layer++) {
            for (int x = 0; x < 128; x++) {
                for (int z = 2 * layer - 1; z < 128; z += 8) {
                    sand.add(new BlockPos(x, -64 + layer, z));
                }
            }
        }
        BlockPos starvedAt = new BlockPos(0, -30, 0);
        // the older one: the ground 96 across at (2048, -30, 2048), holding chunks 127 to 134 each way
        BlockPos olderAt = new BlockPos(2048, -30, 2048);
        ResourceLocation[] scenes = new ResourceLocation[2];
        List<CompletableFuture<ScenePlacement>> placing = new ArrayList<>();
        // its sand two looks ago and one ago
        int[] seen = {-1, -1};
        boolean[] starvedSeen = {false};
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "the ground ticking", ticking(world, -1, -1, 8, 8)))
                .thenExecute(() -> {
                    scenes[0] = blocksScene(helper, world, new BoundingBox(0, -64, 0, 95, -61, 95), "older");
                    for (int x = 0; x < 128; x++) {
                        for (int z = 0; z < 128; z++) {
                            world.setBlock(new BlockPos(x, -64, z), slab, Block.UPDATE_CLIENTS);
                        }
                    }
                    for (BlockPos pos : sand) {
                        world.setBlock(pos.below(), slab, Block.UPDATE_CLIENTS);
                        world.setBlock(pos, Blocks.SAND.defaultBlockState(), Block.UPDATE_CLIENTS);
                    }
                    scenes[1] = blocksScene(helper, world, new BoundingBox(0, -64, 0, 127, -61, 127), "starved");
                    // loaded now, their entities read in no sooner than the next tick: the older one waits for them
                    for (int x = 127; x <= 134; x++) {
                        for (int z = 127; z <= 134; z++) {
                            world.getChunk(x, z);
                        }
                    }
                    ScenePlacing.Options noRecord = ScenePlacing.Options.DEFAULT.withRecord(false);
                    placing.add(ScenePlacing.place(world, scenes[0], olderAt, Rotation.NONE, Mirror.NONE, noRecord));
                    placing.add(ScenePlacing.place(world, scenes[1], starvedAt, Rotation.NONE, Mirror.NONE, noRecord));
                })
                .thenWaitUntil(() -> {
                    int in = sandIn(world, sand, starvedAt);
                    // a slice of it puts sand in, a slice being 256 cells at least: sand in one tick and, its sand not
                    // all in, none the next is a tick it had no slice, what it put in the one before unsupported
                    if (seen[0] >= 0 && seen[1] > seen[0] && seen[1] < sand.size() && in <= seen[1]) {
                        starvedSeen[0] = true;
                    }
                    seen[0] = seen[1];
                    seen[1] = in;
                    assertTrue(helper, "both in", placing.stream().allMatch(CompletableFuture::isDone));
                })
                // past when a fall scheduled as its sand went in would have come
                .thenIdle(5)
                .thenExecute(() -> {
                    assertTrue(
                            helper, "seen standing still, its sand part in, while the older went in", starvedSeen[0]);
                    assertEq(helper, "every sand where it was put", sand.size(), sandIn(world, sand, starvedAt));
                    delete(scenes[0]);
                    delete(scenes[1]);
                    Sandboxes.close(world);
                    server.getPlayerList().remove(owner);
                })
                .thenSucceed();
    }

    /** How many of {@code sand}, spots of the ground from y -64, are sand where a scene of it was put at {@code at}. */
    private static int sandIn(ServerLevel level, List<BlockPos> sand, BlockPos at) {
        int in = 0;
        for (BlockPos pos : sand) {
            if (level.getBlockState(at.offset(pos.getX(), pos.getY() + 64, pos.getZ()))
                    .is(Blocks.SAND)) {
                in++;
            }
        }
        return in;
    }

    /**
     * A placement stopped part-way leaves the containers it did not reach full: each is emptied only as its own cell is
     * written. A jigsaw whose save names no name a block can have — as a block entity of another mod's that throws as
     * it is loaded — and a chest after it, put over a chest with gold: the jigsaw goes in and throws, the placement is
     * given up, and the chest it never reached keeps its gold.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = TICKS)
    @PrefixGameTestTemplate(false)
    public static void aPlacementStoppedPartWayLeavesTheContainersItDidNotReachFull(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer owner = helper.makeMockServerPlayerInLevel();
        SandboxLevel world = Sandboxes.create(server, SimulationStage.FLAT, SimulationMode.PLAY, owner);
        world.setChunkForced(0, 0, true);
        // the scene: a jigsaw, then a chest along x — block entities both, the last to go in, in that order
        BlockPos from = new BlockPos(0, -60, 8);
        BoundingBox bounds = BoundingBox.fromCorners(from, from.east());
        world.setBlock(from, Blocks.JIGSAW.defaultBlockState(), Block.UPDATE_CLIENTS);
        world.setBlock(from.east(), Blocks.CHEST.defaultBlockState(), Block.UPDATE_CLIENTS);
        CompoundTag terrain = SceneTerrain.capture(world, bounds).write(world.registryAccess());
        ListTag saves = terrain.getList("block_entities", Tag.TAG_COMPOUND);
        int broken = 0;
        for (int i = 0; i < saves.size(); i++) {
            CompoundTag save = saves.getCompound(i).getCompound("data");
            if (save.getString("id").equals("minecraft:jigsaw")) {
                save.putString("name", "Not A Name");
                broken++;
            }
        }
        assertEq(helper, "the jigsaw's save broken", 1, broken);
        ResourceLocation scene = terrainScene(helper, bounds, terrain, "stopped");
        BlockPos jigsawAt = new BlockPos(2, -60, 2);
        BlockPos chestAt = jigsawAt.east();
        world.setBlock(chestAt, Blocks.CHEST.defaultBlockState(), Block.UPDATE_CLIENTS);
        if (world.getBlockEntity(chestAt) instanceof ChestBlockEntity chest) {
            chest.setItem(0, new ItemStack(Items.GOLD_INGOT, 3));
        }
        @SuppressWarnings("unchecked")
        CompletableFuture<ScenePlacement>[] placing = new CompletableFuture[1];
        helper.startSequence()
                .thenExecute(() -> placing[0] = ScenePlacing.place(
                        world,
                        scene,
                        jigsawAt,
                        Rotation.NONE,
                        Mirror.NONE,
                        ScenePlacing.Options.DEFAULT.withRecord(false)))
                .thenWaitUntil(() -> assertTrue(helper, "stopped", placing[0].isDone()))
                .thenExecute(() -> {
                    Throwable why = placing[0]
                            .handle((done, failed) ->
                                    failed instanceof CompletionException wrapped ? wrapped.getCause() : failed)
                            .join();
                    assertTrue(
                            helper,
                            "given up on what the jigsaw threw, not cancelled: " + why,
                            why instanceof ResourceLocationException);
                    assertTrue(
                            helper,
                            "the jigsaw went in",
                            world.getBlockState(jigsawAt).is(Blocks.JIGSAW));
                    assertTrue(
                            helper,
                            "the chest it never reached keeps its gold",
                            world.getBlockEntity(chestAt) instanceof ChestBlockEntity chest
                                    && chest.getItem(0).is(Items.GOLD_INGOT)
                                    && chest.getItem(0).getCount() == 3);
                    delete(scene);
                    Sandboxes.close(world);
                    server.getPlayerList().remove(owner);
                })
                .thenSucceed();
    }

    /**
     * A scene no world can hold where it is put is turned down at once, saying why, and nothing of it goes in: a scene
     * file 600 across, which nothing it is read through stops; one whose bounds span more than an int counts, which an
     * int has as none across; one put 30 million out, past the world border; at the last block an int has along x, and
     * up, where its box would wrap round; a block past a border made small. A block inside that border, it goes in.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = TICKS)
    @PrefixGameTestTemplate(false)
    public static void aSceneNoWorldCanHoldWhereItIsPutIsTurnedDownAtOnce(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ResourceLocation row = rowScene(helper);
        ServerPlayer owner = helper.makeMockServerPlayerInLevel();
        SandboxLevel world = Sandboxes.create(server, SimulationStage.FLAT, SimulationMode.PLAY, owner);
        world.setChunkForced(0, 0, true);
        CompoundTag nothing = SceneTerrain.EMPTY.write(world.registryAccess());
        ResourceLocation wide = terrainScene(helper, new BoundingBox(0, -60, 0, 599, -60, 0), nothing, "wide");
        ResourceLocation endless = terrainScene(
                helper, new BoundingBox(Integer.MIN_VALUE, -60, 0, Integer.MAX_VALUE, -60, 0), nothing, "endless");
        Component border = Component.translatable("es.scene.paste.border");
        @SuppressWarnings("unchecked")
        CompletableFuture<ScenePlacement>[] inside = new CompletableFuture[1];
        helper.startSequence()
                .thenExecute(() -> {
                    assertEq(
                            helper,
                            "600 across",
                            Component.translatable(
                                    "es.scene.import.too_wide", Integer.toString(SceneSettings.MAX_WIDTH)),
                            refusedAtOnce(place(world, wide, new BlockPos(0, -60, 0))));
                    assertEq(
                            helper,
                            "more than an int across",
                            Component.translatable("es.scene.import.empty"),
                            refusedAtOnce(place(world, endless, new BlockPos(0, -60, 0))));
                    assertEq(
                            helper,
                            "30 million out",
                            border,
                            refusedAtOnce(place(world, row, new BlockPos(30_000_000, -60, 0))));
                    assertEq(
                            helper,
                            "at the last x an int has",
                            border,
                            refusedAtOnce(place(world, row, new BlockPos(Integer.MAX_VALUE, -60, 0))));
                    assertEq(
                            helper,
                            "at the last y an int has",
                            Component.translatable(
                                    "es.scene.paste.height",
                                    Integer.toString(world.getMinBuildHeight()),
                                    Integer.toString(world.getMaxBuildHeight() - 1)),
                            refusedAtOnce(place(world, row, new BlockPos(0, Integer.MAX_VALUE, 0))));
                    // 16 blocks each way of 0: the row, three across, fits from x 13 and not from 14
                    world.getWorldBorder().setSize(32);
                    assertEq(
                            helper,
                            "a block past a border made small",
                            border,
                            refusedAtOnce(place(world, row, new BlockPos(14, -60, 0))));
                    assertTrue(helper, "nothing going in", !ScenePlacing.busy(world));
                    inside[0] = place(world, row, new BlockPos(13, -60, 0));
                    assertEq(helper, "a block inside it, not turned down", null, refusedAtOnce(inside[0]));
                })
                .thenWaitUntil(() -> assertTrue(helper, "in", inside[0].isDone()))
                .thenExecute(() -> {
                    assertTrue(helper, "in whole", !inside[0].isCompletedExceptionally());
                    assertEq(helper, "its stone at the border", Blocks.STONE, block(world, 15, -60, 0));
                    delete(row);
                    delete(wide);
                    delete(endless);
                    Sandboxes.close(world);
                    server.getPlayerList().remove(owner);
                })
                .thenSucceed();
    }

    /** {@code scene} put into {@code level} at {@code at} as it is, keeping no record. */
    private static CompletableFuture<ScenePlacement> place(ServerLevel level, ResourceLocation scene, BlockPos at) {
        return ScenePlacing.place(
                level, scene, at, Rotation.NONE, Mirror.NONE, ScenePlacing.Options.DEFAULT.withRecord(false));
    }

    /**
     * Place Scene at a location that is no number fails at once: a NaN would be the block at 0, an Infinity the last an
     * int has, whose box would wrap round it. At a number, the same scene goes in.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = TICKS)
    @PrefixGameTestTemplate(false)
    public static void placeSceneAtALocationThatIsNoNumberFails(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ResourceLocation scene = rowScene(helper);
        ServerPlayer owner = helper.makeMockServerPlayerInLevel();
        SandboxLevel world = Sandboxes.create(server, SimulationStage.FLAT, SimulationMode.PLAY, owner);
        world.setChunkForced(0, 0, true);
        boolean[] placedAtANumber = {false};
        helper.startSequence()
                .thenExecute(() -> {
                    for (Vector3f at : List.of(
                            new Vector3f(Float.NaN, -60, 2),
                            new Vector3f(Float.POSITIVE_INFINITY, -60, 2),
                            new Vector3f(2, -60, Float.NEGATIVE_INFINITY))) {
                        String[] heard = {"nothing"};
                        PlaceSceneTask task = placeTask(world, scene, at);
                        task.onFailed.add(none -> heard[0] = "failed");
                        task.onPlaced.add(placed -> heard[0] = "placed");
                        task.activate();
                        assertEq(helper, "On Failed at once at " + at, "failed", heard[0]);
                    }
                    assertTrue(helper, "nothing going in", !ScenePlacing.busy(world));
                    PlaceSceneTask task = placeTask(world, scene, new Vector3f(2, -60, 2));
                    task.onPlaced.add(placed -> placedAtANumber[0] = true);
                    task.activate();
                })
                .thenWaitUntil(() -> assertTrue(helper, "at a number, On Placed", placedAtANumber[0]))
                .thenExecute(() -> {
                    delete(scene);
                    Sandboxes.close(world);
                    server.getPlayerList().remove(owner);
                })
                .thenSucceed();
    }

    /** Place Scene of {@code scene} at {@code at} as a script in {@code level} runs it, keeping no record. */
    private static PlaceSceneTask placeTask(ServerLevel level, ResourceLocation scene, Vector3f at) {
        ScriptTaskHost host = new ScriptTaskHost() {
            @Override
            public boolean beginTask(ScriptTask task) {
                task.activate();
                return true;
            }

            @Override
            public void endTask(ScriptTask task) {}

            @Override
            public boolean hasTask(ScriptTask task) {
                return false;
            }

            @Override
            public void fireTask(NodeModel node, Object extra) {}
        };
        return PlaceSceneTask.placeScene(
                host,
                ScriptContext.inLevel(level, null),
                scene.toString(),
                at,
                Rotation.NONE,
                Mirror.NONE,
                ScenePlacing.BlockMode.ALL,
                true,
                false,
                false);
    }

    /** A large clip pasted into a scene goes in over several ticks, and is one step of its History, undone whole. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = SceneGameTest.CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aLargePasteIsOneStep(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer player = SceneGameTest.player(helper);
        SandboxLevel level = SceneGameTest.open(
                player, new SceneSettings(SceneBackground.FLAT, SceneGameTest.SMALL, 6000), SceneTerrain.EMPTY);
        if (level == null) {
            SceneGameTest.leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        ResourceKey<Level> key = level.dimension();
        // the flat background's own ground, 96 across, as a clip
        BoundingBox ground =
                new BoundingBox(-48, SceneBackground.FLAT_SURFACE_Y - 3, -48, 47, SceneBackground.FLAT_SURFACE_Y, 47);
        SceneClip clip = SceneClip.ofScene("ground", SceneTerrain.capture(level, ground), ground, new ListTag());
        BlockPos at = new BlockPos(-48, SceneBackground.FLAT_SURFACE_Y + 20, -48);
        BlockPos far = at.offset(95, 3, 95);
        int[] before = new int[1];
        @SuppressWarnings("unchecked")
        CompletableFuture<Component>[] pasting = new CompletableFuture[1];
        helper.startSequence()
                .thenIdle(1)
                .thenExecute(() -> {
                    before[0] = SceneEditing.revision(player);
                    pasting[0] = SceneEditing.paste(player, clip, at, Rotation.NONE, Mirror.NONE, true, true);
                })
                .thenIdle(1)
                .thenExecute(() -> assertTrue(helper, "not all in a tick", !pasting[0].isDone()))
                .thenWaitUntil(() -> assertTrue(helper, "all in", pasting[0].isDone()))
                .thenIdle(1)
                .thenExecute(() -> {
                    assertTrue(helper, "pasted", pasting[0].join() == null);
                    assertEq(
                            helper,
                            "the far corner",
                            Blocks.GRASS_BLOCK,
                            level.getBlockState(far).getBlock());
                    assertEq(helper, "one step", before[0] + 1, SceneEditing.revision(player));
                    // the level's first step
                    assertTrue(helper, "undone", SceneEditing.undo(player, 1));
                    assertTrue(
                            helper,
                            "all of it",
                            level.getBlockState(far).isAir()
                                    && level.getBlockState(at).isAir());
                })
                .thenExecute(() -> SceneGameTest.leave(helper, player))
                .thenExecute(() -> SceneRecovery.delete(SceneGameTest.keptFor(player)))
                .thenWaitUntil(() -> SceneGameTest.assertGone(helper, key))
                .thenSucceed();
    }

    /**
     * Another scene imported into one edited is a copy of all of it: its anchor an anchor, its marked objects as marked
     * — each a new object of this scene — one step.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = SceneGameTest.CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void anImportedSceneKeepsItsAnchorsAndMarks(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        Small scene = smallScene(helper);
        ServerPlayer player = SceneGameTest.player(helper);
        SandboxLevel level = SceneGameTest.open(
                player, new SceneSettings(SceneBackground.FLAT, SceneGameTest.SMALL, 6000), SceneTerrain.EMPTY);
        if (level == null) {
            delete(scene.id());
            SceneGameTest.leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        ResourceKey<Level> key = level.dimension();
        int y = SceneBackground.FLAT_SURFACE_Y + 1;
        AABB around = new AABB(new BlockPos(0, y, 0)).inflate(6);
        int[] before = new int[1];
        helper.startSequence()
                .thenIdle(1)
                .thenExecute(() -> {
                    before[0] = SceneEditing.revision(player);
                    SceneClip clip;
                    try {
                        clip = SceneClips.scene(server, scene.id());
                    } catch (SceneClips.Refused refused) {
                        throw new IllegalStateException(refused);
                    }
                    assertTrue(helper, "read as a scene", clip.isScene());
                    assertTrue(
                            helper,
                            "imported",
                            SceneGameTest.pasteNow(
                                            player, clip, new BlockPos(0, y, 0), Rotation.NONE, Mirror.NONE, true, true)
                                    == null);
                })
                // what a chunk's entities are read with, by the IO worker, comes in its time: till then none is looked
                // up
                .thenWaitUntil(() -> assertEq(
                        helper,
                        "five objects in",
                        5,
                        level.getEntitiesOfClass(Entity.class, around, entity -> !(entity instanceof ServerPlayer))
                                .size()))
                .thenExecute(() -> {
                    assertEq(
                            helper,
                            "its stone",
                            Blocks.STONE,
                            level.getBlockState(new BlockPos(0, y, 0)).getBlock());
                    List<SceneAnchor> anchors = level.getEntitiesOfClass(SceneAnchor.class, around);
                    assertTrue(
                            helper,
                            "its anchor an anchor, named",
                            anchors.size() == 1
                                    && anchors.getFirst().hasCustomName()
                                    && "boss_spot"
                                            .equals(anchors.getFirst()
                                                    .getCustomName()
                                                    .getString()));
                    assertTrue(
                            helper,
                            "a new object",
                            !anchors.getFirst().getUUID().equals(scene.anchor()));
                    List<ArmorStand> stands = level.getEntitiesOfClass(ArmorStand.class, around);
                    assertTrue(
                            helper,
                            "the stand there, still only the editor's",
                            stands.size() == 1 && stands.getFirst().getTags().contains(SceneObjects.EDITOR_ONLY));
                    List<Zombie> zombies = level.getEntitiesOfClass(Zombie.class, around);
                    assertTrue(
                            helper,
                            "the zombie there, still for later",
                            zombies.size() == 1 && zombies.getFirst().getTags().contains(SceneObjects.SPAWN_LATER));
                    assertEq(helper, "one step", before[0] + 1, SceneEditing.revision(player));
                })
                .thenExecute(() -> {
                    delete(scene.id());
                    SceneGameTest.leave(helper, player);
                })
                .thenExecute(() -> SceneRecovery.delete(SceneGameTest.keptFor(player)))
                .thenWaitUntil(() -> SceneGameTest.assertGone(helper, key))
                .thenSucceed();
    }

    /**
     * Played, a scene starts the player at its spawn anchor wearing its player prefab, and is as a world it is put into
     * has it: the stand-in and the one for later not in its copy, the anchor and the rest there, a placement noting them
     * — the one for later brought in by it. Watched, it starts where the player stands, wearing nothing.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = SceneGameTest.CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void playingASceneIsAsAWorldHasIt(GameTestHelper helper) {
        registerPlayedAs();
        ServerPlayer player = SceneGameTest.player(helper);
        SceneSettings settings = new SceneSettings(SceneBackground.FLAT, SceneGameTest.SMALL, 6000);
        SandboxLevel edit = SceneGameTest.open(player, settings, SceneTerrain.EMPTY);
        if (edit == null) {
            SceneGameTest.leave(helper, player);
            helper.fail("an edit level was made");
            return;
        }
        ResourceKey<Level> editKey = edit.dimension();
        int y = SceneBackground.FLAT_SURFACE_Y + 1;
        SceneAnchor anchor = ESEntities.SCENE_ANCHOR.get().create(edit);
        anchor.moveTo(4.5, y, -3.5, 90f, 0f);
        anchor.setCustomName(Component.literal("start"));
        Pig standIn = EntityType.PIG.create(edit);
        standIn.moveTo(-2.5, y, 2.5, 0f, 0f);
        standIn.addTag(SceneObjects.EDITOR_ONLY);
        Zombie boss = EntityType.ZOMBIE.create(edit);
        boss.moveTo(2.5, y, 2.5, 0f, 0f);
        boss.addTag(SceneObjects.SPAWN_LATER);
        Cow cow = EntityType.COW.create(edit);
        cow.moveTo(-3.5, y, -3.5, 0f, 0f);
        ServerPlayer[] now = {player};
        Object[] copyKey = new Object[1];
        helper.startSequence()
                .thenExecute(() -> {
                    edit.addFreshEntity(anchor);
                    edit.addFreshEntity(standIn);
                    edit.addFreshEntity(boss);
                    edit.addFreshEntity(cow);
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    // watched: where the player stands, the anchor named or not, as nothing
                    SceneEditing.settingsChanged(
                            player,
                            settings.withSpawn(Optional.of(anchor.getUUID())).withPlayer(Optional.of(PLAYED_AS)),
                            SceneGameTest.keptFor(player));
                    Vec3 stood = player.position();
                    SandboxLevel watched = Simulations.start(
                            player, SimulationPayloads.NO_PREFAB, SimulationMode.WATCH, SimulationStage.SCENE);
                    assertTrue(helper, "watching", watched != null);
                    assertTrue(
                            helper, "where the player stood", player.position().distanceTo(stood) < 1e-3);
                    assertTrue(helper, "wearing nothing", !wears(player, PLAYED_AS));
                    now[0] = Simulations.stop(player);
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    SandboxLevel copy = Simulations.start(
                            now[0], SimulationPayloads.NO_PREFAB, SimulationMode.PLAY, SimulationStage.SCENE);
                    assertTrue(helper, "playing", copy != null);
                    copyKey[0] = copy.dimension();
                    assertTrue(
                            helper,
                            "started at the spawn anchor",
                            now[0].position().distanceTo(new Vec3(4.5, y, -3.5)) < 1e-3);
                    assertEq(helper, "facing as it does", 90f, now[0].getYRot(), 1e-3f);
                    assertTrue(helper, "as the scene's player prefab", wears(now[0], PLAYED_AS));
                    ScenePlacement placement =
                            ScenePlacements.of(copy).all().stream().findFirst().orElse(null);
                    assertTrue(helper, "placed as a world has it", placement != null);
                    assertTrue(
                            helper,
                            "the anchor a point of it",
                            placement.anchor("start").isPresent());
                    assertTrue(
                            helper,
                            "the cow one of its objects",
                            placement.objects().containsKey(cow.getUUID()));
                    assertTrue(helper, "not the stand-in", !placement.objects().containsKey(standIn.getUUID()));
                    assertTrue(helper, "the boss kept for later", keeps(placement, boss.getUUID()));
                })
                .thenWaitUntil(() -> {
                    SandboxLevel copy = copyOf(helper, copyKey[0]);
                    assertTrue(helper, "the cow in the copy", copy.getEntity(cow.getUUID()) != null);
                    assertTrue(helper, "the anchor in the copy", copy.getEntity(anchor.getUUID()) != null);
                    // the stand-in's and the boss's chunks read in too: else their not being there says nothing
                    assertTrue(
                            helper,
                            "the stand-in's and the boss's chunks read in",
                            copy.areEntitiesLoaded(ChunkPos.asLong(-1, 0))
                                    && copy.areEntitiesLoaded(ChunkPos.asLong(0, 0)));
                })
                .thenExecute(() -> {
                    SandboxLevel copy = copyOf(helper, copyKey[0]);
                    assertTrue(helper, "no stand-in in the copy", copy.getEntity(standIn.getUUID()) == null);
                    assertTrue(helper, "no boss yet", copy.getEntity(boss.getUUID()) == null);
                    ScenePlacement placement =
                            ScenePlacements.of(copy).all().iterator().next();
                    Optional<Entity> brought = placement.spawn(copy, boss.getUUID());
                    assertTrue(
                            helper,
                            "the boss brought in where it stood",
                            brought.isPresent() && brought.get().position().distanceTo(new Vec3(2.5, y, 2.5)) < 1e-3);
                    assertTrue(helper, "the edit level still has them all", edit.getEntity(standIn.getUUID()) != null);
                    now[0] = Simulations.stop(now[0]);
                    assertTrue(helper, "back as themselves", !wears(now[0], PLAYED_AS));
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    // started from the camera (doc 65 §10.23): there, looking its way, over the spawn anchor
                    SceneEditing.Spot camera = new SceneEditing.Spot(new Vec3(-5.25, y + 6, 6.75), -120f, 30f);
                    SandboxLevel copy = Simulations.start(
                            now[0],
                            SimulationPayloads.NO_PREFAB,
                            SimulationMode.PLAY,
                            SimulationStage.SCENE,
                            SimulationStage.Options.from(camera));
                    assertTrue(helper, "playing from the camera", copy != null);
                    assertTrue(
                            helper,
                            "started where the camera is, not at the spawn anchor",
                            now[0].position().distanceTo(camera.pos()) < 1e-3);
                    assertEq(helper, "looking its way", -120f, now[0].getYRot(), 1e-3f);
                    assertEq(helper, "and up or down as it does", 30f, now[0].getXRot(), 1e-3f);
                    boolean refused = false;
                    try {
                        Simulations.start(
                                now[0],
                                SimulationPayloads.NO_PREFAB,
                                SimulationMode.PLAY,
                                SimulationStage.SCENE,
                                SimulationStage.Options.from(
                                        new SceneEditing.Spot(new Vec3(Double.NaN, y, 0), 0f, 0f)));
                    } catch (IllegalArgumentException expected) {
                        refused = true;
                    }
                    assertTrue(helper, "a spot that is no place refused", refused);
                    assertTrue(helper, "and the simulation running untouched", Simulations.isSimulating(now[0]));
                    now[0] = Simulations.stop(now[0]);
                })
                .thenExecute(() -> SceneGameTest.leave(helper, now[0]))
                .thenExecute(() -> SceneRecovery.delete(SceneGameTest.keptFor(now[0])))
                .thenWaitUntil(() -> SceneGameTest.assertGone(helper, editKey))
                .thenSucceed();
    }

    /**
     * A scene preloaded is read once and kept, and what its objects wear is preloaded with it: the scene, and the prefab
     * its body wears.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = TICKS)
    @PrefixGameTestTemplate(false)
    public static void aScenePreloadsWhatItsObjectsWear(GameTestHelper helper) {
        Small scene = smallScene(helper);
        PreloadHandle handle =
                ESPreload.server().preload(ESAssetKinds.SCENE, scene.id().toString());
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "preloaded", handle.isDone()))
                .thenExecute(() -> {
                    // the scene, then the prefab it walks to — and what that prefab's components name, if anything
                    assertTrue(
                            helper,
                            "the scene and the prefab its body wears: " + handle.loaded(),
                            handle.loaded() >= 2);
                    SceneClip first =
                            ESAssets.server().get(ESAssetKinds.SCENE, scene.id().toString());
                    assertTrue(
                            helper,
                            "kept: the same one placing it reads",
                            first != null
                                    && first
                                            == ESAssets.server()
                                                    .get(
                                                            ESAssetKinds.SCENE,
                                                            scene.id().toString()));
                    handle.release();
                    delete(scene.id());
                })
                .thenSucceed();
    }

    private static SandboxLevel copyOf(GameTestHelper helper, Object key) {
        @SuppressWarnings("unchecked")
        ResourceKey<Level> copyKey = (ResourceKey<Level>) key;
        return (SandboxLevel) helper.getLevel().getServer().getLevel(copyKey);
    }

    /** A prefab to play as, or to put into a sandbox. */
    private static final ResourceLocation PLAYED_AS =
            ResourceLocation.fromNamespaceAndPath("estest", "scene_played_as");

    private static void registerPlayedAs() {
        BuiltInPrefabs.register(PLAYED_AS, () -> new ESObject("PlayedAs"));
    }

    private static boolean wears(Entity entity, ResourceLocation prefab) {
        return IESEntity.of(entity).esMounts().stream()
                .anyMatch(mount -> mount.id().equals(Simulations.MOUNT_ID)
                        && mount.prefab().equals(prefab));
    }

    /**
     * A prefab simulated on a scene's file (doc 65 §10.22): a sandbox made of the scene as it is saved — its stone, its
     * pig and its anchor; no stand, which only the editor has, and no zombie yet, kept for later — noted as placed
     * there, as a world the scene is put into notes it. Played, the player is put at its spawn anchor wearing the prefab.
     * Placed — by the command — on a scene with no spawn anchor, the player is on the floor at the middle of its bounds
     * and the prefab in front of them. A scene with no file is refused before anything changes.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = SceneGameTest.CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aPrefabIsSimulatedOnASceneFile(GameTestHelper helper) {
        registerPlayedAs();
        Small spawned = smallScene(helper, true);
        Small plain = smallScene(helper, false);
        BlockPos base = helper.absolutePos(new BlockPos(0, 2, 0));
        ServerPlayer[] now = {SceneGameTest.player(helper)};
        Object[] sandboxKey = new Object[1];
        List<ResourceKey<Level>> made = new ArrayList<>();
        helper.startSequence()
                .thenExecute(() -> {
                    ResourceLocation missing =
                            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "gametest/no_such_scene");
                    boolean refused = false;
                    try {
                        Simulations.start(
                                now[0],
                                PLAYED_AS,
                                SimulationMode.PLAY,
                                SimulationStage.SCENE_FILE,
                                SimulationStage.Options.scene(missing));
                    } catch (IllegalArgumentException expected) {
                        refused = true;
                    }
                    assertTrue(helper, "a scene with no file refused", refused);
                    assertTrue(
                            helper,
                            "and nothing changed",
                            !Simulations.isSimulating(now[0]) && now[0].level() == helper.getLevel());
                    SandboxLevel sandbox = Simulations.start(
                            now[0],
                            PLAYED_AS,
                            SimulationMode.PLAY,
                            SimulationStage.SCENE_FILE,
                            SimulationStage.Options.scene(spawned.id()));
                    assertTrue(helper, "simulating on the scene", sandbox != null && now[0].level() == sandbox);
                    sandboxKey[0] = sandbox.dimension();
                    made.add(sandbox.dimension());
                    assertTrue(
                            helper,
                            "at its spawn anchor",
                            now[0].position()
                                            .distanceTo(
                                                    Vec3.atLowerCornerOf(base).add(0.5, 0, 2.5))
                                    < 1e-3);
                    assertTrue(helper, "wearing the prefab", wears(now[0], PLAYED_AS));
                    assertEq(
                            helper,
                            "its stone there",
                            Blocks.STONE,
                            sandbox.getBlockState(base).getBlock());
                    ScenePlacement placement = ScenePlacements.of(sandbox).all().stream()
                            .findFirst()
                            .orElse(null);
                    assertTrue(
                            helper,
                            "noted as placed",
                            placement != null && placement.scene().equals(spawned.id()));
                    assertTrue(
                            helper,
                            "its anchor a point of it",
                            placement.anchor("boss_spot").isPresent());
                    assertEq(
                            helper,
                            "its pig one of its objects, itself",
                            spawned.pig(),
                            placement.objects().get(spawned.pig()));
                    assertTrue(helper, "its zombie kept for later", keeps(placement, spawned.zombie()));
                    assertTrue(helper, "not its stand", !placement.objects().containsKey(spawned.stand()));
                })
                .thenWaitUntil(() -> {
                    SandboxLevel sandbox = copyOf(helper, sandboxKey[0]);
                    assertTrue(helper, "its pig in it", sandbox.getEntity(spawned.pig()) != null);
                    assertTrue(helper, "its anchor in it", sandbox.getEntity(spawned.anchor()) != null);
                    // the stand's and the zombie's chunks read in too: else their not being there says nothing
                    assertTrue(
                            helper,
                            "its chunks' entities read in",
                            sandbox.areEntitiesLoaded(ChunkPos.asLong(base))
                                    && sandbox.areEntitiesLoaded(ChunkPos.asLong(base.offset(2, 0, 0)))
                                    && sandbox.areEntitiesLoaded(ChunkPos.asLong(base.offset(2, 0, 2))));
                })
                .thenExecute(() -> {
                    SandboxLevel sandbox = copyOf(helper, sandboxKey[0]);
                    assertTrue(helper, "no stand", sandbox.getEntity(spawned.stand()) == null);
                    assertTrue(helper, "no zombie yet", sandbox.getEntity(spawned.zombie()) == null);
                    now[0] = Simulations.stop(now[0]);
                    assertTrue(helper, "back", !Simulations.isSimulating(now[0]));
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    now[0].server
                            .getCommands()
                            .performPrefixedCommand(
                                    now[0].createCommandSourceStack().withPermission(4),
                                    "es sim start " + PLAYED_AS + " place_prop scene_file " + plain.id());
                    assertTrue(
                            helper,
                            "placing on the scene",
                            Simulations.isSimulating(now[0]) && now[0].level() instanceof SandboxLevel);
                    SandboxLevel sandbox = (SandboxLevel) now[0].level();
                    made.add(sandbox.dimension());
                    sandboxKey[0] = sandbox.dimension();
                    int x = base.getX() + 1;
                    int z = base.getZ() + 1;
                    int floor = sandbox.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                    assertTrue(
                            helper,
                            "on the floor at the middle of its bounds: " + now[0].position() + ", floor " + floor,
                            now[0].position().distanceTo(new Vec3(x + 0.5, floor, z + 0.5)) < 1e-3);
                    assertTrue(helper, "and not wearing it", !wears(now[0], PLAYED_AS));
                })
                // put where its chunk's entities may still be being read: found once they are
                .thenWaitUntil(() -> {
                    SandboxLevel sandbox = copyOf(helper, sandboxKey[0]);
                    Vec3 start = sandbox.start();
                    assertEq(
                            helper,
                            "the prefab put in front",
                            1,
                            sandbox.getEntitiesOfClass(StudioEntity.class, AABB.ofSize(start.add(0, 0, 5), 3, 32, 3))
                                    .size());
                })
                .thenExecute(() -> now[0] = Simulations.stop(now[0]))
                .thenExecute(() -> {
                    delete(spawned.id());
                    delete(plain.id());
                    SceneGameTest.leave(helper, now[0]);
                })
                .thenWaitUntil(() -> made.forEach(key -> SceneGameTest.assertGone(helper, key)))
                .thenSucceed();
    }

    /**
     * A scene previewed for a prefab to be simulated on it (doc 65 §10.25): a frozen level of it, the player a spectator
     * at its spawn anchor; a simulation on it goes from the preview — at a spot picked there — and back into it; one on
     * another stage leaves the preview first, for home; closed, the player is home as they were; logging out puts them
     * back home too. A scene that does not read is refused before anything changes.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = SceneGameTest.CLOSE_TICKS)
    @PrefixGameTestTemplate(false)
    public static void aPrefabIsSimulatedFromAScenesPreview(GameTestHelper helper) {
        registerPlayedAs();
        Small scene = smallScene(helper, true);
        BlockPos base = helper.absolutePos(new BlockPos(0, 2, 0));
        Vec3 anchorAt = Vec3.atLowerCornerOf(base).add(0.5, 0, 2.5);
        ServerPlayer[] now = {SceneGameTest.player(helper)};
        ResourceKey<Level> home = now[0].level().dimension();
        Vec3 stood = now[0].position();
        GameType mode = now[0].gameMode.getGameModeForPlayer();
        List<ResourceKey<Level>> made = new ArrayList<>();
        Object[] previewKey = new Object[1];
        helper.startSequence()
                .thenExecute(() -> {
                    boolean refused = false;
                    try {
                        ScenePreviews.open(
                                now[0],
                                ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "gametest/no_such_scene"));
                    } catch (IllegalArgumentException expected) {
                        refused = true;
                    }
                    assertTrue(helper, "a scene that does not read refused", refused);
                    assertTrue(
                            helper,
                            "and nothing changed",
                            !ScenePreviews.isPreviewing(now[0])
                                    && now[0].level().dimension() == home);
                    SandboxLevel preview = ScenePreviews.open(now[0], scene.id());
                    assertTrue(helper, "previewing", preview != null && now[0].level() == preview);
                    made.add(preview.dimension());
                    previewKey[0] = preview.dimension();
                    assertTrue(helper, "a preview's level", preview.purpose() == SandboxPurpose.SCENE_PREVIEW);
                    assertTrue(helper, "frozen", preview.tickRateManager().isFrozen());
                    // the game mode itself: a GameTest's mock player says it is no spectator whatever its mode
                    assertTrue(
                            helper, "a spectator in it", now[0].gameMode.getGameModeForPlayer() == GameType.SPECTATOR);
                    assertTrue(helper, "at the spawn anchor", now[0].position().distanceTo(anchorAt) < 1e-3);
                    assertEq(helper, "of the scene", Optional.of(scene.id()), ScenePreviews.sceneOf(now[0]));
                    assertEq(
                            helper,
                            "its stone there",
                            Blocks.STONE,
                            preview.getBlockState(base).getBlock());
                    assertTrue(
                            helper,
                            "the same scene again: where they are",
                            ScenePreviews.open(now[0], scene.id()) == preview);
                    // a spectator flown out of the world dies of it: back into the preview
                    now[0] = PlayerTrips.respawn(now[0]);
                    assertTrue(
                            helper,
                            "respawned in the preview, a spectator, still previewing",
                            now[0].level() == preview
                                    && now[0].gameMode.getGameModeForPlayer() == GameType.SPECTATOR
                                    && ScenePreviews.isPreviewing(now[0]));
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    // straight across to another scene's preview, and back: the way home kept, the one left closing
                    Small other = smallScene(helper, false);
                    SandboxLevel first = copyOf(helper, previewKey[0]);
                    SandboxLevel across = ScenePreviews.open(now[0], other.id());
                    assertTrue(helper, "across to another scene's", across != null && now[0].level() == across);
                    made.add(across.dimension());
                    assertTrue(helper, "the first one closing", first.isClosing());
                    assertEq(helper, "of that scene", Optional.of(other.id()), ScenePreviews.sceneOf(now[0]));
                    SandboxLevel back = ScenePreviews.open(now[0], scene.id());
                    assertTrue(helper, "and back across", back != null && now[0].level() == back);
                    made.add(back.dimension());
                    assertTrue(helper, "that one closing", across.isClosing());
                    previewKey[0] = back.dimension();
                    delete(other.id());
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    // a spot picked in the preview: the scene's coordinates are the simulation's
                    SceneEditing.Spot picked =
                            new SceneEditing.Spot(Vec3.atLowerCornerOf(base).add(1.5, 3, 1.5), 45f, 10f);
                    SandboxLevel sandbox = Simulations.start(
                            now[0],
                            PLAYED_AS,
                            SimulationMode.PLAY,
                            SimulationStage.SCENE_FILE,
                            new SimulationStage.Options(Optional.of(scene.id()), Optional.of(picked)));
                    assertTrue(helper, "simulating from the preview", sandbox != null && now[0].level() == sandbox);
                    made.add(sandbox.dimension());
                    assertTrue(helper, "at the spot picked", now[0].position().distanceTo(picked.pos()) < 1e-3);
                    assertEq(helper, "looking its way", 45f, now[0].getYRot(), 1e-3f);
                    assertTrue(helper, "still previewing, the way back", ScenePreviews.isPreviewing(now[0]));
                    now[0] = Simulations.stop(now[0]);
                    assertTrue(
                            helper,
                            "stopped: back in the preview, not home",
                            now[0].level() == copyOf(helper, previewKey[0]));
                    assertTrue(
                            helper,
                            "a spectator there again",
                            now[0].gameMode.getGameModeForPlayer() == GameType.SPECTATOR);
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    SandboxLevel flat = Simulations.start(now[0], PLAYED_AS, SimulationMode.PLAY, SimulationStage.FLAT);
                    assertTrue(helper, "simulating on another stage", flat != null && now[0].level() == flat);
                    made.add(flat.dimension());
                    assertTrue(helper, "the preview left first", !ScenePreviews.isPreviewing(now[0]));
                    now[0] = Simulations.stop(now[0]);
                    assertTrue(
                            helper,
                            "stopped: home as they stood",
                            now[0].level().dimension() == home
                                    && now[0].position().distanceTo(stood) < 1e-3);
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    SandboxLevel again = ScenePreviews.open(now[0], scene.id());
                    assertTrue(helper, "previewing again", again != null);
                    made.add(again.dimension());
                    // a trip home another mod refuses: still there, the way home kept for another try
                    ServerPlayer refusedFor = now[0];
                    Consumer<EntityTravelToDimensionEvent> wall = event -> {
                        if (event.getEntity() == refusedFor) {
                            event.setCanceled(true);
                        }
                    };
                    NeoForge.EVENT_BUS.addListener(
                            EventPriority.LOWEST, false, EntityTravelToDimensionEvent.class, wall);
                    try {
                        now[0] = ScenePreviews.close(now[0]);
                        assertTrue(
                                helper,
                                "a refused trip home: still in the preview, still previewing, still a spectator",
                                now[0].level() == again
                                        && ScenePreviews.isPreviewing(now[0])
                                        && !again.isClosing()
                                        && now[0].gameMode.getGameModeForPlayer() == GameType.SPECTATOR);
                    } finally {
                        NeoForge.EVENT_BUS.unregister(wall);
                    }
                    now[0] = ScenePreviews.close(now[0]);
                    assertTrue(
                            helper,
                            "closed: home as they stood, as they were",
                            !ScenePreviews.isPreviewing(now[0])
                                    && now[0].level().dimension() == home
                                    && now[0].position().distanceTo(stood) < 1e-3
                                    && now[0].gameMode.getGameModeForPlayer() == mode);
                    SandboxLevel last = ScenePreviews.open(now[0], scene.id());
                    assertTrue(helper, "and once more", last != null);
                    made.add(last.dimension());
                    // logging out mid-simulation: put back into the preview, then the preview put back home
                    SandboxLevel running = Simulations.start(
                            now[0],
                            PLAYED_AS,
                            SimulationMode.PLAY,
                            SimulationStage.SCENE_FILE,
                            SimulationStage.Options.scene(scene.id()));
                    assertTrue(helper, "simulating from it once more", running != null);
                    made.add(running.dimension());
                    NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedOutEvent(now[0]));
                    assertTrue(
                            helper,
                            "logging out: home as they stood, as they were, neither simulating nor previewing",
                            !Simulations.isSimulating(now[0])
                                    && !ScenePreviews.isPreviewing(now[0])
                                    && now[0].level().dimension() == home
                                    && now[0].position().distanceTo(stood) < 1e-3
                                    && now[0].gameMode.getGameModeForPlayer() == mode);
                })
                .thenExecute(() -> {
                    delete(scene.id());
                    SceneGameTest.leave(helper, now[0]);
                })
                .thenWaitUntil(() -> made.forEach(key -> SceneGameTest.assertGone(helper, key)))
                .thenSucceed();
    }

    /**
     * A body put somewhere from outside — the editor's tools, a placement — before the state it was saved with is on its
     * trees faces where it was put once it is, not where the state had it; and so after a save in between, as a frozen
     * level's body has it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyPutSomewhereBeforeItsStateIsOnFacesWhereItWasPut(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        MovementComponent mover = MoverPrefabs.give(entity);
        assertTrue(helper, "the body has a mover", mover != null);
        ESGameTestHelpers.tick(entity);
        mover.state().yaw = 0f;
        var saved = entity.saveWithoutId(new CompoundTag());
        Vec3 at = entity.position();
        entity.discard();

        StudioEntity loaded = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        loaded.load(saved);
        Simulations.moveTo(loaded, at, 90f, 0f);
        ESLevelRuntime.tick(loaded);
        MountStates.applyPending(loaded);
        MovementComponent back = ESEntityRuntime.mover(loaded);
        assertTrue(helper, "the loaded body has a mover", back != null);
        assertEq(helper, "facing where it was put", 90f, back.state().yaw, 1e-3f);

        StudioEntity again = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        again.load(saved);
        Simulations.moveTo(again, at, -90f, 0f);
        var savedWaiting = again.saveWithoutId(new CompoundTag());
        again.discard();
        StudioEntity third = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        third.load(savedWaiting);
        ESLevelRuntime.tick(third);
        MountStates.applyPending(third);
        MovementComponent thirdMover = ESEntityRuntime.mover(third);
        assertTrue(helper, "the third body has a mover", thirdMover != null);
        assertEq(helper, "facing where it was put before the save", -90f, thirdMover.state().yaw, 1e-3f);
        helper.succeed();
    }
}
