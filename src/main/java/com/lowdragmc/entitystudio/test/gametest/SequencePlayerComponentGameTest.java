package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.BuiltInPrefabs;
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
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayer;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayerComponent;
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
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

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
