package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.BuiltInPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.scene.SceneAnchor;
import com.lowdragmc.entitystudio.runtime.scene.SceneFile;
import com.lowdragmc.entitystudio.runtime.scene.SceneLoader;
import com.lowdragmc.entitystudio.runtime.scene.SceneObjects;
import com.lowdragmc.entitystudio.runtime.scene.ScenePlacement;
import com.lowdragmc.entitystudio.runtime.scene.ScenePlacing;
import com.lowdragmc.entitystudio.runtime.scene.SceneSettings;
import com.lowdragmc.entitystudio.runtime.scene.SceneTerrain;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceOrigin;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayer;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayerComponent;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePreviewScene;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import com.lowdragmc.entitystudio.runtime.simulation.Sandboxes;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationMode;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationStage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A scene's sequence player (doc 69 §31): put into a world with its scene, it plays its sequence there of its own
 * accord, cast with the scene's objects as placed and laid out on its anchor; a script plays and stops it; a body
 * loaded again does not play it again.
 */
@GameTestHolder(EntityStudio.MODID)
public final class SequencePlayerComponentGameTest {

    private static final String BATCH = "sequence_player";

    private static final String CUTSCENE = "estest:scene_cutscene";

    private static final ResourceLocation DIRECTOR =
            ResourceLocation.fromNamespaceAndPath("estest", "scene_sequence_director");

    private SequencePlayerComponentGameTest() {}

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aScenesSequencePlayerPlaysOnTheScenesObjectsWhereverItIsPut(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        // the hero a step back from where it is laid out, the boss a step ahead
        Sequences.define(
                CUTSCENE,
                Sequence.builder()
                        .duration(1f)
                        .role("hero", tracks -> tracks.transform(keys -> keys.at(0f, 0f, 0f, -1f)))
                        .role("boss", tracks -> tracks.transform(keys -> keys.at(0f, 0f, 0f, 1f)))
                        .build());
        BlockPos base = helper.absolutePos(new BlockPos(0, 2, 0));
        ArmorStand hero = sceneObject(EntityType.ARMOR_STAND.create(level), base, 1.5, 0.5, 0f);
        Zombie boss = sceneObject(EntityType.ZOMBIE.create(level), base, 2.5, 0.5, 0f);
        boss.addTag(SceneObjects.SPAWN_LATER);
        SceneAnchor spot = sceneObject(ESEntities.SCENE_ANCHOR.get().create(level), base, 1.5, 2.5, 90f);
        spot.setCustomName(Component.literal("cut_spot"));
        BuiltInPrefabs.register(DIRECTOR, () -> {
            ESObject root = new ESObject("Director");
            SequencePlayerComponent player = root.addComponent(new SequencePlayerComponent());
            player.setSequenceRef(CUTSCENE);
            player.setRoleObject("hero", hero.getUUID());
            player.setRoleObject("boss", boss.getUUID());
            player.setOriginObject(spot.getUUID());
            player.setViewers(SequencePlayerComponent.Viewers.NOBODY);
            return root;
        });
        StudioEntity director = sceneObject(ESEntities.STUDIO_ENTITY.get().create(level), base, 0.5, 0.5, 0f);
        director.setPrefabRef(DIRECTOR);
        level.addFreshEntity(director);
        BoundingBox bounds = BoundingBox.fromCorners(base, base.offset(3, 1, 3));
        ListTag objects = new ListTag();
        for (Entity entity : List.<Entity>of(director, hero, boss, spot)) {
            objects.add(SceneObjects.save(entity));
        }
        director.discard();
        ResourceLocation scene = ResourceLocation.fromNamespaceAndPath(
                EntityStudio.MODID,
                "gametest/cutscene_" + UUID.randomUUID().toString().substring(0, 8));
        assertTrue(
                helper,
                "the scene written",
                SceneFile.write(
                        SceneLoader.fileFor(scene),
                        SceneFile.compose(
                                SceneSettings.DEFAULT.withBounds(bounds),
                                SceneTerrain.capture(level, bounds).write(level.registryAccess()),
                                objects)));

        ServerPlayer owner = helper.makeMockServerPlayerInLevel();
        SandboxLevel world = Sandboxes.create(server, SimulationStage.FLAT, SimulationMode.PLAY, owner);
        // nobody stands in it: its bodies tick, and it stays loaded, as a player near them would have it
        world.setChunkForced(0, 0, true);
        @SuppressWarnings("unchecked")
        CompletableFuture<ScenePlacement>[] placing = new CompletableFuture[1];
        ScenePlacement[] placed = new ScenePlacement[1];
        SequencePlayer[] first = new SequencePlayer[1];
        CompoundTag[] directorSave = new CompoundTag[1];
        helper.startSequence()
                .thenExecute(() -> placing[0] =
                        ScenePlacing.place(world, scene, new BlockPos(2, -60, 2), Rotation.NONE, Mirror.NONE))
                .thenWaitUntil(() -> assertTrue(helper, "all in", placing[0].isDone()))
                .thenExecute(() -> placed[0] = placing[0].join())
                .thenWaitUntil(() -> {
                    List<SequencePlayer> playing = Sequences.playing(world);
                    assertEq(helper, "⭐ it plays of its own accord, once", 1, playing.size());
                    first[0] = playing.getFirst();
                })
                .thenExecute(() -> {
                    Entity heroIn = placed[0].entity(world, hero.getUUID()).orElse(null);
                    assertTrue(
                            helper,
                            "⭐ the scene's hero, as placed, plays the hero",
                            heroIn != null && first[0].entity("hero") == heroIn);
                    Entity bossIn = first[0].entity("boss");
                    assertTrue(
                            helper,
                            "⭐ the boss the scene kept for later is brought in to play the boss",
                            bossIn instanceof Zombie
                                    && placed[0].entity(world, boss.getUUID()).orElse(null) == bossIn
                                    && placed[0].later().isEmpty());
                    ScenePlacement.Anchor anchor = placed[0].anchor("cut_spot").orElseThrow();
                    assertTrue(
                            helper,
                            "⭐ laid out on the scene's anchor where it was put: "
                                    + first[0].origin().position() + " for " + anchor.pos(),
                            first[0].origin().position().distanceTo(anchor.pos()) < 1e-3
                                    && Math.abs(Mth.wrapDegrees(
                                                    first[0].origin().yaw() - anchor.yaw()))
                                            < 0.01f);
                    Vec3 mark = first[0].origin().toLevel(0f, 0f, -1f);
                    assertTrue(
                            helper,
                            "the hero where the sequence has it: " + heroIn.position() + " for " + mark,
                            heroIn.position().distanceTo(mark) < 1e-3);
                    Entity directorIn = directorIn(world, placed[0], director.getUUID());
                    SequencePlayerComponent player = playerOf(directorIn);
                    assertTrue(
                            helper,
                            "playing, as its script sees it",
                            player.isPlaying() && player.getPlayback() == first[0]);
                    // a script asks: it plays again from the top, what it played before stopped
                    SequencePlayer again = player.play();
                    assertTrue(
                            helper,
                            "⭐ played again by a script, from the start",
                            again != null && again != first[0] && first[0].isFinished() && again.time() < 0.1f);
                    player.stop();
                    assertTrue(helper, "⭐ and stopped by one", again.isFinished() && !player.isPlaying());
                    // the placement's record let go of: the body is no longer found through the level's table, but
                    // the placement it came in with is still read
                    assertTrue(helper, "released", placed[0].release());
                    SequencePlayer released = player.play();
                    assertTrue(
                            helper,
                            "⭐ played after its placement is released, still on the scene's hero",
                            released != null && released.entity("hero") == heroIn);
                    player.stop();
                    // a body loaded again (a chunk come back, a world reopened) does not play again of itself
                    directorSave[0] = directorIn.saveWithoutId(new CompoundTag());
                    directorSave[0].putString(
                            Entity.ID_TAG,
                            EntityType.getKey(directorIn.getType()).toString());
                    directorIn.discard();
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    Entity back = EntityType.loadEntityRecursive(directorSave[0], world, entity -> entity);
                    assertTrue(helper, "loaded again", back != null && world.addFreshEntity(back));
                })
                .thenIdle(10)
                .thenExecute(() -> {
                    assertTrue(
                            helper,
                            "⭐ a body loaded again does not play it again",
                            Sequences.playing(world).isEmpty());
                    try {
                        Files.deleteIfExists(SceneLoader.fileFor(scene).toPath());
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                    Sandboxes.close(world);
                    server.getPlayerList().remove(owner);
                })
                .thenSucceed();
    }

    /**
     * Played round twice, a role measured from where it starts (doc 69 §34) goes round from where it began the first
     * round, as the editor's preview loops: a step back is one step back after both rounds, not two.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aRoleMeasuredFromItsStartGoesRoundFromWhereItFirstStood(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        String cutscene = "estest:scene_step_back";
        Sequences.define(
                cutscene,
                Sequence.builder()
                        .duration(0.5f)
                        .role(
                                "hero",
                                tracks -> tracks.transform(keys -> keys.at(0f, 0f, 0f, 0f)
                                        .at(0.5f, 0f, 0f, -1f)
                                        .fromStart()))
                        .build());
        BlockPos base = helper.absolutePos(new BlockPos(0, 2, 0));
        ArmorStand hero = sceneObject(EntityType.ARMOR_STAND.create(level), base, 1.5, 1.5, 0f);
        ResourceLocation prefab = ResourceLocation.fromNamespaceAndPath("estest", "scene_step_back_director");
        BuiltInPrefabs.register(prefab, () -> {
            ESObject root = new ESObject("Director");
            SequencePlayerComponent player = root.addComponent(new SequencePlayerComponent());
            player.setSequenceRef(cutscene);
            player.setRoleObject("hero", hero.getUUID());
            player.setLoops(2);
            player.setViewers(SequencePlayerComponent.Viewers.NOBODY);
            return root;
        });
        StudioEntity director = sceneObject(ESEntities.STUDIO_ENTITY.get().create(level), base, 0.5, 0.5, 0f);
        director.setPrefabRef(prefab);
        level.addFreshEntity(director);
        BoundingBox bounds = BoundingBox.fromCorners(base, base.offset(3, 1, 3));
        ListTag objects = new ListTag();
        for (Entity entity : List.<Entity>of(director, hero)) {
            objects.add(SceneObjects.save(entity));
        }
        director.discard();
        ResourceLocation scene = ResourceLocation.fromNamespaceAndPath(
                EntityStudio.MODID,
                "gametest/step_back_" + UUID.randomUUID().toString().substring(0, 8));
        assertTrue(
                helper,
                "the scene written",
                SceneFile.write(
                        SceneLoader.fileFor(scene),
                        SceneFile.compose(
                                SceneSettings.DEFAULT.withBounds(bounds),
                                SceneTerrain.capture(level, bounds).write(level.registryAccess()),
                                objects)));
        ServerPlayer owner = helper.makeMockServerPlayerInLevel();
        SandboxLevel world = Sandboxes.create(server, SimulationStage.FLAT, SimulationMode.PLAY, owner);
        world.setChunkForced(0, 0, true);
        @SuppressWarnings("unchecked")
        CompletableFuture<ScenePlacement>[] placing = new CompletableFuture[1];
        SequencePlayer[] first = new SequencePlayer[1];
        Vec3[] stood = new Vec3[1];
        Entity[] heroIn = new Entity[1];
        UUID heroRole = SequenceBinding.idOf("hero");
        helper.startSequence()
                .thenExecute(() -> placing[0] =
                        ScenePlacing.place(world, scene, new BlockPos(2, -60, 2), Rotation.NONE, Mirror.NONE))
                .thenWaitUntil(() -> assertTrue(helper, "all in", placing[0].isDone()))
                .thenWaitUntil(() -> {
                    List<SequencePlayer> playing = Sequences.playing(world);
                    assertEq(helper, "the first round plays", 1, playing.size());
                    first[0] = playing.getFirst();
                    stood[0] = first[0].originOf(heroRole).position();
                    heroIn[0] = first[0].entity("hero");
                    assertTrue(helper, "the scene's hero plays the hero", heroIn[0] != null);
                    assertTrue(
                            helper,
                            "measured from where the hero stands",
                            first[0].originOf(heroRole) != first[0].origin());
                })
                .thenWaitUntil(() -> {
                    List<SequencePlayer> playing = Sequences.playing(world);
                    assertTrue(helper, "the second round plays", playing.size() == 1 && playing.getFirst() != first[0]);
                    Vec3 again = playing.getFirst().originOf(heroRole).position();
                    assertTrue(
                            helper,
                            "⭐ the second round measured from where the first began: " + again + " for " + stood[0],
                            again.distanceTo(stood[0]) < 1e-3);
                })
                .thenWaitUntil(() -> assertTrue(
                        helper, "both rounds over", Sequences.playing(world).isEmpty()))
                .thenExecute(() -> {
                    // facing south: a step back is north, -Z
                    Vec3 back = stood[0].add(0, 0, -1);
                    assertTrue(
                            helper,
                            "⭐ one step back after both rounds, not two: " + heroIn[0].position() + " for " + back,
                            heroIn[0].position().subtract(back).horizontalDistance() < 1e-2);
                    try {
                        Files.deleteIfExists(SceneLoader.fileFor(scene).toPath());
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                    Sandboxes.close(world);
                    server.getPlayerList().remove(owner);
                })
                .thenSucceed();
    }

    /**
     * Played round for ever, a role measured from where it starts begins every round where it began the first, as with
     * a set number of rounds: three rounds in it is back where it first stood, not a step further back each round.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void playedRoundForEverARoleMeasuredFromItsStartBeginsEachRoundWhereItFirstStood(
            GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        String cutscene = "estest:scene_step_back_for_ever";
        if (!Sequences.defined().containsKey(cutscene)) {
            Sequences.define(
                    cutscene,
                    Sequence.builder()
                            .duration(0.5f)
                            .role(
                                    "hero",
                                    tracks -> tracks.transform(keys -> keys.at(0f, 0f, 0f, 0f)
                                            .at(0.5f, 0f, 0f, -1f)
                                            .fromStart()))
                            .build());
        }
        BlockPos base = helper.absolutePos(new BlockPos(0, 2, 0));
        ArmorStand hero = sceneObject(EntityType.ARMOR_STAND.create(level), base, 1.5, 1.5, 0f);
        ResourceLocation prefab = ResourceLocation.fromNamespaceAndPath("estest", "scene_step_back_for_ever_director");
        BuiltInPrefabs.register(prefab, () -> {
            ESObject root = new ESObject("Director");
            SequencePlayerComponent player = root.addComponent(new SequencePlayerComponent());
            player.setSequenceRef(cutscene);
            player.setRoleObject("hero", hero.getUUID());
            player.setLoops(0);
            player.setViewers(SequencePlayerComponent.Viewers.NOBODY);
            return root;
        });
        StudioEntity director = sceneObject(ESEntities.STUDIO_ENTITY.get().create(level), base, 0.5, 0.5, 0f);
        director.setPrefabRef(prefab);
        level.addFreshEntity(director);
        BoundingBox bounds = BoundingBox.fromCorners(base, base.offset(3, 1, 3));
        ListTag objects = new ListTag();
        for (Entity entity : List.<Entity>of(director, hero)) {
            objects.add(SceneObjects.save(entity));
        }
        director.discard();
        ResourceLocation scene = ResourceLocation.fromNamespaceAndPath(
                EntityStudio.MODID,
                "gametest/step_back_for_ever_" + UUID.randomUUID().toString().substring(0, 8));
        assertTrue(
                helper,
                "the scene written",
                SceneFile.write(
                        SceneLoader.fileFor(scene),
                        SceneFile.compose(
                                SceneSettings.DEFAULT.withBounds(bounds),
                                SceneTerrain.capture(level, bounds).write(level.registryAccess()),
                                objects)));
        ServerPlayer owner = helper.makeMockServerPlayerInLevel();
        SandboxLevel world = Sandboxes.create(server, SimulationStage.FLAT, SimulationMode.PLAY, owner);
        world.setChunkForced(0, 0, true);
        @SuppressWarnings("unchecked")
        CompletableFuture<ScenePlacement>[] placing = new CompletableFuture[1];
        ScenePlacement[] placed = new ScenePlacement[1];
        SequencePlayer[] rounds = new SequencePlayer[2];
        Vec3[] stood = new Vec3[1];
        Entity[] heroIn = new Entity[1];
        UUID heroRole = SequenceBinding.idOf("hero");
        helper.startSequence()
                .thenExecute(() -> placing[0] =
                        ScenePlacing.place(world, scene, new BlockPos(2, -60, 2), Rotation.NONE, Mirror.NONE))
                .thenWaitUntil(() -> assertTrue(helper, "all in", placing[0].isDone()))
                .thenExecute(() -> placed[0] = placing[0].join())
                .thenWaitUntil(() -> {
                    List<SequencePlayer> playing = Sequences.playing(world);
                    assertEq(helper, "the first round plays", 1, playing.size());
                    rounds[0] = playing.getFirst();
                    stood[0] = rounds[0].originOf(heroRole).position();
                    heroIn[0] = rounds[0].entity("hero");
                    assertTrue(helper, "the scene's hero plays the hero", heroIn[0] != null);
                })
                .thenWaitUntil(() -> {
                    List<SequencePlayer> playing = Sequences.playing(world);
                    assertTrue(
                            helper, "the second round plays", playing.size() == 1 && playing.getFirst() != rounds[0]);
                    rounds[1] = playing.getFirst();
                    Vec3 again = rounds[1].originOf(heroRole).position();
                    assertTrue(
                            helper,
                            "⭐ the second round measured from where the first began: " + again + " for " + stood[0],
                            again.distanceTo(stood[0]) < 1e-3);
                })
                .thenWaitUntil(() -> {
                    List<SequencePlayer> playing = Sequences.playing(world);
                    assertTrue(
                            helper,
                            "the third round plays",
                            playing.size() == 1 && playing.getFirst() != rounds[0] && playing.getFirst() != rounds[1]);
                    Vec3 again = playing.getFirst().originOf(heroRole).position();
                    assertTrue(
                            helper,
                            "⭐ and the third, not from a step further back: " + again + " for " + stood[0],
                            again.distanceTo(stood[0]) < 1e-3);
                    // a tick or two into the round: a fifth of its step back at most
                    assertTrue(
                            helper,
                            "⭐ the hero back where it first stood as the third round begins: " + heroIn[0].position()
                                    + " for " + stood[0],
                            heroIn[0].position().subtract(stood[0]).horizontalDistance() < 0.5);
                })
                .thenExecute(() -> {
                    playerOf(directorIn(world, placed[0], director.getUUID())).stop();
                    try {
                        Files.deleteIfExists(SceneLoader.fileFor(scene).toPath());
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                    Sandboxes.close(world);
                    server.getPlayerList().remove(owner);
                })
                .thenSucceed();
    }

    /** Counts the Begin Plays of the bodies it is on: one for each round that spawned one. */
    private static final class CountsItsBeginnings extends ESComponent {
        static final String TYPE = "estest_counts_its_beginnings";

        static final AtomicInteger BEGUN = new AtomicInteger();

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        public void onBeginPlay() {
            BEGUN.incrementAndGet();
        }
    }

    /**
     * A sequence with no length played round for ever goes round once a tick, no faster: each round begins on the tick
     * after the last ended, never two at once, nothing a round spawned is left behind, and stopped it stays stopped.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aSequenceWithNoLengthPlayedRoundForEverGoesRoundOnceATick(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        String blink = "estest:scene_blink";
        ResourceLocation flash = ResourceLocation.fromNamespaceAndPath("estest", "scene_blink_flash");
        ResourceLocation directorRef = ResourceLocation.fromNamespaceAndPath("estest", "scene_blink_director");
        ESComponents.register(CountsItsBeginnings.TYPE, CountsItsBeginnings::new);
        BuiltInPrefabs.register(flash, () -> {
            ESObject root = new ESObject("Flash");
            root.addComponent(new CountsItsBeginnings());
            return root;
        });
        if (!Sequences.defined().containsKey(blink)) {
            Sequences.define(
                    blink,
                    Sequence.builder()
                            .duration(0f)
                            .spawn("flash", flash.toString(), tracks -> {})
                            .build());
        }
        BuiltInPrefabs.register(directorRef, () -> {
            ESObject root = new ESObject("Director");
            SequencePlayerComponent player = root.addComponent(new SequencePlayerComponent());
            player.setSequenceRef(blink);
            player.setLoops(0);
            player.setViewers(SequencePlayerComponent.Viewers.NOBODY);
            return root;
        });
        ServerPlayer owner = helper.makeMockServerPlayerInLevel();
        SandboxLevel world = Sandboxes.create(server, SimulationStage.FLAT, SimulationMode.PLAY, owner);
        world.setChunkForced(0, 0, true);
        Vec3 at = new Vec3(2.5, -60, 2.5);
        StudioEntity[] director = new StudioEntity[1];
        int[] counted = new int[2];
        helper.startSequence()
                .thenWaitUntil(() ->
                        assertTrue(helper, "its chunk ticks", world.isPositionEntityTicking(new BlockPos(2, -60, 2))))
                .thenExecute(() -> {
                    counted[0] = CountsItsBeginnings.BEGUN.get();
                    director[0] = StudioEntities.spawn(
                            world, directorRef, at, new Quaternionf(), StudioEntities.Options.DEFAULT, null);
                    assertTrue(helper, "the director put in", director[0] != null);
                })
                .thenWaitUntil(
                        () -> assertTrue(helper, "it goes round", CountsItsBeginnings.BEGUN.get() - counted[0] >= 2))
                .thenExecute(() -> counted[1] = CountsItsBeginnings.BEGUN.get())
                .thenIdle(10)
                .thenExecute(() -> {
                    int rounds = CountsItsBeginnings.BEGUN.get() - counted[1];
                    assertTrue(
                            helper,
                            "⭐ round and round, once a tick at most: " + rounds + " rounds in 10 ticks",
                            rounds >= 3 && rounds <= 12);
                    assertTrue(
                            helper,
                            "⭐ never two at once: " + Sequences.playing(world).size(),
                            Sequences.playing(world).size() <= 1);
                    assertTrue(
                            helper,
                            "⭐ nothing a round spawned is left behind: "
                                    + flashes(world, flash, at).size(),
                            flashes(world, flash, at).size() <= 1);
                    playerOf(director[0]).stop();
                    counted[1] = CountsItsBeginnings.BEGUN.get();
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    assertEq(helper, "⭐ stopped, it stays stopped", counted[1], CountsItsBeginnings.BEGUN.get());
                    assertTrue(
                            helper,
                            "and nothing of it is left",
                            Sequences.playing(world).isEmpty()
                                    && flashes(world, flash, at).isEmpty());
                    Sandboxes.close(world);
                    server.getPlayerList().remove(owner);
                })
                .thenSucceed();
    }

    private static List<StudioEntity> flashes(ServerLevel world, ResourceLocation flash, Vec3 at) {
        return world.getEntitiesOfClass(
                StudioEntity.class, new AABB(at, at).inflate(2), body -> flash.equals(body.prefabRef()));
    }

    /**
     * Laid out at the scene's own origin by default (doc 69 §32): what the sequence keys in the scene's numbers lands
     * where the placement put that spot of the scene, turned as the scene was turned.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aScenesSequenceIsLaidOutAtTheScenesOriginWhereverTheSceneIsPutAndTurned(GameTestHelper helper) {
        laidOutInAPlacedScene(helper, "origin", null, 0f);
    }

    /**
     * Its origin moved in its editor's preview of the scene to a place of it (doc 69 §32): the game lays it out where
     * the placement put that place, turned as the scene was. A pig stood there in the scene says where that is.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aSequenceMovedInItsEditorIsLaidOutThereWhereverTheSceneIsPut(GameTestHelper helper) {
        laidOutInAPlacedScene(helper, "moved", new Vec3(2.5, -60, 3.5), 90f);
    }

    /**
     * @param movedTo where its editor laid it out in the scene, in the scene's numbers; null for the scene's origin
     */
    private static void laidOutInAPlacedScene(
            GameTestHelper helper, String name, @Nullable Vec3 movedTo, float movedYaw) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        String cutscene = "estest:scene_" + name + "_cutscene";
        ResourceLocation directorRef = ResourceLocation.fromNamespaceAndPath("estest", "scene_" + name + "_director");
        ResourceLocation scene = ResourceLocation.fromNamespaceAndPath(
                EntityStudio.MODID,
                "gametest/scene_" + name + "_" + UUID.randomUUID().toString().substring(0, 8));
        // in the scene's numbers, near its zero as a scene's editor has them
        Vec3 heroAt = new Vec3(1.5, -60, 1.5);
        Vec3 markAt = new Vec3(3.5, -60, 2.5);
        SequenceOrigin previewed =
                movedTo == null ? SequenceOrigin.at(Vec3.ZERO, 0f) : SequenceOrigin.at(movedTo, movedYaw);
        Vector3f keyed = previewed.fromLevel(markAt);
        Sequence built = Sequence.builder()
                .duration(1f)
                .role("hero", tracks -> tracks.transform(keys -> keys.at(0f, keyed.x, keyed.y, keyed.z)))
                .build();
        Sequences.define(
                cutscene,
                new Sequence(
                        built.duration(),
                        built.frameRate(),
                        built.bindings(),
                        built.tracks(),
                        built.director(),
                        movedTo == null
                                ? SequencePreviewScene.NONE
                                : SequencePreviewScene.of(scene.toString()).laidOutAt(movedTo, movedYaw)));
        ArmorStand hero = EntityType.ARMOR_STAND.create(level);
        hero.moveTo(heroAt.x, heroAt.y, heroAt.z, 0f, 0f);
        Pig mark = EntityType.PIG.create(level);
        mark.moveTo(markAt.x, markAt.y, markAt.z, 0f, 0f);
        mark.setNoAi(true);
        mark.setNoGravity(true);
        Pig spot = EntityType.PIG.create(level);
        if (movedTo != null) {
            spot.moveTo(movedTo.x, movedTo.y, movedTo.z, movedYaw, 0f);
            spot.setNoAi(true);
            spot.setNoGravity(true);
        }
        BuiltInPrefabs.register(directorRef, () -> {
            ESObject root = new ESObject("Director");
            SequencePlayerComponent player = root.addComponent(new SequencePlayerComponent());
            player.setSequenceRef(cutscene);
            player.setRoleObject("hero", hero.getUUID());
            player.setViewers(SequencePlayerComponent.Viewers.NOBODY);
            return root;
        });
        StudioEntity director = ESEntities.STUDIO_ENTITY.get().create(level);
        director.moveTo(0.5, -60, 0.5, 0f, 0f);
        director.setPrefabRef(directorRef);
        level.addFreshEntity(director);
        ListTag objects = new ListTag();
        for (Entity entity :
                movedTo == null ? List.<Entity>of(director, hero, mark) : List.of(director, hero, mark, spot)) {
            objects.add(SceneObjects.save(entity));
        }
        director.discard();
        assertTrue(
                helper,
                "the scene written",
                SceneFile.write(
                        SceneLoader.fileFor(scene),
                        SceneFile.compose(
                                SceneSettings.DEFAULT.withBounds(new BoundingBox(0, -61, 0, 4, -58, 4)),
                                SceneTerrain.EMPTY.write(level.registryAccess()),
                                objects)));
        ServerPlayer owner = helper.makeMockServerPlayerInLevel();
        SandboxLevel world = Sandboxes.create(server, SimulationStage.FLAT, SimulationMode.PLAY, owner);
        world.setChunkForced(0, 0, true);
        @SuppressWarnings("unchecked")
        CompletableFuture<ScenePlacement>[] placing = new CompletableFuture[1];
        ScenePlacement[] placed = new ScenePlacement[1];
        helper.startSequence()
                .thenExecute(() -> placing[0] =
                        ScenePlacing.place(world, scene, new BlockPos(6, -60, 2), Rotation.CLOCKWISE_90, Mirror.NONE))
                .thenWaitUntil(() -> assertTrue(helper, "all in", placing[0].isDone()))
                .thenExecute(() -> placed[0] = placing[0].join())
                .thenWaitUntil(() ->
                        assertEq(helper, "it plays", 1, Sequences.playing(world).size()))
                .thenIdle(3)
                .thenExecute(() -> {
                    SequencePlayer playing = Sequences.playing(world).getFirst();
                    if (movedTo == null) {
                        assertTrue(
                                helper,
                                "⭐ laid out at the scene's origin where it was put: "
                                        + playing.origin().position() + " for " + placed[0].sceneOrigin(),
                                playing.origin().position().distanceTo(placed[0].sceneOrigin()) < 1e-3
                                        && Math.abs(Mth.wrapDegrees(
                                                        playing.origin().yaw() - 90f))
                                                < 0.01f
                                        && Math.abs(Mth.wrapDegrees(placed[0].sceneOriginYaw() - 90f)) < 0.01f);
                    } else {
                        Entity spotIn = placed[0].entity(world, spot.getUUID()).orElseThrow();
                        assertTrue(
                                helper,
                                "⭐ laid out where the placement put the place its editor moved it to, facing as"
                                        + " turned: " + playing.origin().position() + " "
                                        + playing.origin().yaw()
                                        + " for " + spotIn.position() + " " + spotIn.getYRot(),
                                playing.origin().position().distanceTo(spotIn.position()) < 1e-3
                                        && Mth.degreesDifferenceAbs(
                                                        playing.origin().yaw(), spotIn.getYRot())
                                                < 0.5f);
                    }
                    Entity heroIn = placed[0].entity(world, hero.getUUID()).orElseThrow();
                    Entity markIn = placed[0].entity(world, mark.getUUID()).orElseThrow();
                    assertTrue(
                            helper,
                            "⭐ the hero keyed at the mark's place in the scene stands where the turned scene put the"
                                    + " mark: " + heroIn.position() + " for " + markIn.position(),
                            heroIn.position().distanceTo(markIn.position()) < 1e-3);
                    try {
                        Files.deleteIfExists(SceneLoader.fileFor(scene).toPath());
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                    Sandboxes.close(world);
                    server.getPlayerList().remove(owner);
                })
                .thenSucceed();
    }

    private static <T extends Entity> T sceneObject(T entity, BlockPos base, double x, double z, float yaw) {
        entity.moveTo(base.getX() + x, base.getY(), base.getZ() + z, yaw, 0f);
        return entity;
    }

    private static Entity directorIn(ServerLevel world, ScenePlacement placed, UUID object) {
        return placed.entity(world, object).orElseThrow(() -> new IllegalStateException("no director placed"));
    }

    private static SequencePlayerComponent playerOf(Entity body) {
        SequencePlayerComponent player = ESEntityRuntime.find(body, SequencePlayerComponent.class);
        if (player == null) {
            throw new IllegalStateException("no sequence player on " + body);
        }
        return player;
    }
}
