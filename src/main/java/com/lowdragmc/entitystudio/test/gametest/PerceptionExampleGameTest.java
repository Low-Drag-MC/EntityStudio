package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingResult;
import com.lowdragmc.entitystudio.gui.editor.example.PerceptionExample;
import com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent;
import com.lowdragmc.entitystudio.runtime.ai.perception.AIPerceptionComponent;
import com.lowdragmc.entitystudio.runtime.ai.perception.AISenses;
import com.lowdragmc.entitystudio.runtime.ai.perception.AIStimulus;
import com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionLibrary;
import com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionSystem;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.navigation.PathFollowingComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.AfterBatch;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>The watcher's script</b> ({@link PerceptionExample}, doc 50 §6) on a body with no model: a pig in plain sight in
 * front of it, and a noise the pig makes, are let be — it goes for players only; a noise from a player fourteen blocks
 * off to its side has it go and look; turned that way, it sees the player and goes to them — and tells its team, so a
 * second watcher that neither heard nor saw the player comes too. The player walking on in sight, it goes after them
 * again; a step of theirs heard off to the side does not take it there. A second player, out of sight behind it,
 * hitting it from fifteen blocks off has it go to that one.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PerceptionExampleGameTest {

    private static final String BATCH = "perception_example";
    private static final int DECK = 8;
    private static final String SCRIPT_REF = "estest:watcher";
    /** Near enough to the body it went to: a move to a body ends within about a block and a half. */
    private static final double NEAR = 3.0;
    /** The mock players still in the level — taken out after the batch, passed or failed. */
    private static final List<ServerPlayer> MOCK_PLAYERS = new ArrayList<>();

    private PerceptionExampleGameTest() {
    }

    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 900)
    @PrefixGameTestTemplate(false)
    public static void theWatcherGoesForPlayersItHearsSeesAndFeelsAndLetsAPigBe(GameTestHelper helper) {
        for (int x = 0; x <= 31; x++) {
            for (int z = 0; z <= 31; z++) {
                helper.setBlock(new BlockPos(x, DECK, z), Blocks.STONE.defaultBlockState());
            }
        }
        CompoundTag script = PerceptionExample.script();
        // facing south, then turned by where the noise sends it
        StudioLivingEntity watcher = watcher(helper, "Watcher", 4, 16, script);
        AIPerceptionComponent perception = ESEntityRuntime.find(watcher, AIPerceptionComponent.class);
        Vec3 start = watcher.position();
        // a teammate out of the player's earshot, looking away from them: only told
        StudioLivingEntity mate = watcher(helper, "Mate", 2, 28, script);
        Vec3 mateStart = mate.position();
        // straight ahead of the watcher, and behind the mate
        Pig pig = helper.spawn(EntityType.PIG, new BlockPos(4, DECK + 1, 24));
        pig.setNoAi(true);
        pig.setSilent(true);
        // east of the watcher: square to its side, out of its cone
        ServerPlayer seen = mockPlayer(helper, 18.5, 16.5);
        ServerPlayer[] hitter = new ServerPlayer[1];
        PathFollowingComponent following = ESEntityRuntime.find(watcher, PathFollowingComponent.class);
        long[] chase = new long[1];
        List<AIStimulus> told = new ArrayList<>();
        perception.onTargetPerceptionUpdated().add(update -> told.add(update.stimulus()));
        helper.startSequence()
                .thenWaitUntil(() -> {
                    PerceptionSystem system = PerceptionSystem.existing(watcher.level());
                    helper.assertTrue(system != null && system.listener(perception) != null, "listening");
                    helper.assertTrue(watcher.onGround(), "standing");
                })
                .thenWaitUntil(() -> helper.assertTrue(perception.getCurrentlyPerceivedActors(AISenses.SIGHT)
                        .contains(pig), "it sees the pig in front of it"))
                .thenExecute(() -> {
                    helper.assertFalse(perception.getCurrentlyPerceivedActors(AISenses.SIGHT).contains(seen),
                            "facing south, not the player to its side");
                    PerceptionLibrary.reportNoiseEvent(helper.getLevel(), pig.position(), 1f, pig, 0f, "oink");
                })
                .thenIdle(40)
                .thenExecute(() -> {
                    helper.assertTrue(watcher.position().distanceTo(start) < 0.5 && mate.position().distanceTo(
                            mateStart) < 0.5, "a pig seen and heard is let be: the watcher moved "
                            + watcher.position().distanceTo(start) + ", the mate " + mate.position().distanceTo(
                            mateStart));
                    PerceptionLibrary.reportNoiseEvent(helper.getLevel(), seen.position(), 1f, seen, 0f, "step");
                })
                .thenWaitUntil(() -> helper.assertTrue(perception.getCurrentlyPerceivedActors(AISenses.SIGHT)
                        .contains(seen), "gone to look, it sees the player: at " + watcher.position()))
                .thenWaitUntil(() -> helper.assertTrue(watcher.distanceTo(seen) < NEAR,
                        "gone to the player: " + watcher.distanceTo(seen)))
                .thenWaitUntil(() -> helper.assertTrue(mate.distanceTo(seen) < NEAR,
                        "and the mate, told by its team, after them: " + mate.distanceTo(seen)))
                // walked on ten blocks, still in sight — sight tells nothing new, its move is over: gone after again
                .thenExecute(() -> seen.moveTo(helper.absoluteVec(new Vec3(28.5, DECK + 1, 16.5))))
                .thenWaitUntil(() -> helper.assertTrue(watcher.distanceTo(seen) < 7.0,
                        "gone after the player again as they walked on: " + watcher.distanceTo(seen)))
                // on its way after them, a step of theirs heard eight blocks off to the side: it is after them already,
                // not after where the step was — the move under way is the same one, still to them. ⚠️ Asked of the
                // move, not of where it goes: turned to the step, it loses sight of them and goes back to them all the
                // same; and on its way, not stood beside them, where it goes after them again every half second
                .thenExecute(() -> {
                    chase[0] = following.currentRequestId();
                    PerceptionLibrary.reportNoiseEvent(helper.getLevel(), helper.absoluteVec(
                            new Vec3(28.5, DECK + 1, 8.5)), 1f, seen, 0f, "side step");
                })
                // heard the next tick
                .thenIdle(3)
                .thenExecute(() -> {
                    // heard, or the move being the same says nothing (review before the merge)
                    helper.assertTrue(told.stream().anyMatch(stimulus -> AISenses.HEARING.equals(stimulus.sense())
                            && "side step".equals(stimulus.tag())), "the step heard: " + told);
                    helper.assertTrue(following.currentRequestId() == chase[0] && following.goalActor() == seen,
                            "a step of the player it is after is no place to go and look: the move was " + chase[0]
                                    + ", now " + following.currentRequestId() + " to " + following.goalActor());
                })
                .thenWaitUntil(() -> helper.assertTrue(watcher.distanceTo(seen) < NEAR,
                        "and got to them: " + watcher.distanceTo(seen)))
                // the first player gone, or the two would go on telling each other where they are each time one sees
                // them again; the mate gone, as it sees two hundred blocks and would see the second player come
                .thenExecute(() -> {
                    removeMockPlayer(helper.getLevel(), seen);
                    mate.discard();
                    // straight behind it, fifteen blocks back: out of its cone whichever way it turned — on the deck
                    Vec3 look = watcher.getViewVector(1f).multiply(1.0, 0.0, 1.0).normalize();
                    Vec3 behind = watcher.position().subtract(look.scale(15.0));
                    BlockPos origin = helper.absolutePos(BlockPos.ZERO);
                    hitter[0] = mockPlayer(helper, Math.clamp(behind.x - origin.getX(), 1.5, 30.5),
                            Math.clamp(behind.z - origin.getZ(), 1.5, 30.5));
                    watcher.hurt(helper.getLevel().damageSources().playerAttack(hitter[0]), 1f);
                })
                .thenWaitUntil(() -> helper.assertTrue(watcher.distanceTo(hitter[0]) < NEAR,
                        "gone to the player that hit it: " + watcher.distanceTo(hitter[0])))
                .thenSucceed();
    }

    /**
     * A player in sight it cannot get to — in the air above the deck, eight blocks ahead — is gone after again two
     * seconds on, not half a second: a search every two seconds, not two a second (review before the merge M1).
     */
    @GameTest(template = "nav_area", batch = OUT_OF_REACH_BATCH, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aPlayerItSeesButCannotGetToIsAskedAfterEveryTwoSeconds(GameTestHelper helper) {
        for (int x = 0; x <= 15; x++) {
            for (int z = 0; z <= 31; z++) {
                helper.setBlock(new BlockPos(x, DECK, z), Blocks.STONE.defaultBlockState());
            }
        }
        StudioLivingEntity watcher = watcher(helper, "Watcher", 4, 8, PerceptionExample.script());
        AIPerceptionComponent perception = ESEntityRuntime.find(watcher, AIPerceptionComponent.class);
        AIControllerComponent controller = ESEntityRuntime.find(watcher, AIControllerComponent.class);
        // straight ahead, four blocks up: seen, never stood beside
        ServerPlayer up = mockPlayer(helper, 4.5, 16.5);
        up.moveTo(helper.absoluteVec(new Vec3(4.5, DECK + 5, 16.5)));
        List<PathFollowingResult> ended = new ArrayList<>();
        controller.addMoveCompletedListener((id, result) -> ended.add(result));
        int[] from = new int[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(perception.getCurrentlyPerceivedActors(AISenses.SIGHT)
                        .contains(up), "it sees the player in the air"))
                .thenWaitUntil(() -> helper.assertFalse(ended.isEmpty(), "a move after them ended"))
                .thenExecute(() -> from[0] = ended.size())
                .thenIdle(100)
                .thenExecute(() -> {
                    List<PathFollowingResult> since = List.copyOf(ended.subList(from[0], ended.size()));
                    EntityStudio.LOGGER.info("[es] watcher, a player out of reach: {} moves ended in five seconds: {}",
                            since.size(), since);
                    helper.assertTrue(!since.isEmpty() && since.size() <= 4, "asked after again, every two seconds: "
                            + since.size() + " moves ended in five seconds: " + since);
                })
                .thenSucceed();
    }

    private static final String OUT_OF_REACH_BATCH = "perception_example_out_of_reach";

    /** ⚠️ Its mock player out of the level, passed or failed — see {@link #removeMockPlayers}. */
    @AfterBatch(batch = OUT_OF_REACH_BATCH)
    public static void removeOutOfReachPlayers(ServerLevel level) {
        removeMockPlayers(level);
    }

    /** A watcher — the example's brain, its script — at ({@code x}, {@code z}), facing south. */
    private static StudioLivingEntity watcher(GameTestHelper helper, String name, int x, int z, CompoundTag script) {
        StudioLivingEntity body = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(x, DECK + 1, z));
        Vec3 at = helper.absoluteVec(new Vec3(x + 0.5, DECK + 1, z + 0.5));
        body.moveTo(at.x, at.y, at.z, 0f, 0f);
        var tree = MoverPrefabs.giveBody(body, ESMountFlags.CONTROL_ONLY,
                ESAssets.builder().source(AssetSource.of(ESAssetKinds.SCRIPT,
                        ref -> SCRIPT_REF.equals(ref) ? script : null)).build(),
                () -> {
                    ESObject root = new ESObject(name);
                    PerceptionExample.addBrain(root, SCRIPT_REF);
                    return root;
                });
        helper.assertTrue(tree != null, "the " + name + "'s tree built");
        return body;
    }

    /** A mock player standing on the deck at ({@code x}, {@code z}), relative to the test. */
    private static ServerPlayer mockPlayer(GameTestHelper helper, double x, double z) {
        @SuppressWarnings("removal")
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        MOCK_PLAYERS.add(player);
        player.moveTo(helper.absoluteVec(new Vec3(x, DECK + 1, z)));
        return player;
    }

    private static void removeMockPlayer(ServerLevel level, ServerPlayer player) {
        if (MOCK_PLAYERS.remove(player)) {
            level.getServer().getPlayerList().remove(player);
        }
    }

    /**
     * ⚠️ The mock players out of the level, passed or failed: a structure's clearing leaves players be, and one would
     * stand in the next batch's first test, a body to perceive (perception review M2).
     */
    @AfterBatch(batch = BATCH)
    public static void removeMockPlayers(ServerLevel level) {
        for (ServerPlayer player : List.copyOf(MOCK_PLAYERS)) {
            removeMockPlayer(level, player);
        }
    }
}
