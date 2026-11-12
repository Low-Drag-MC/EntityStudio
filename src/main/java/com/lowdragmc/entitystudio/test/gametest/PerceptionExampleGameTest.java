package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.navigation.NavSection;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingResult;
import com.lowdragmc.entitystudio.core.statetree.StateTree;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCompiler;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCompilerLog;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.gui.editor.example.PerceptionExample;
import com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent;
import com.lowdragmc.entitystudio.runtime.ai.perception.AIPerceptionComponent;
import com.lowdragmc.entitystudio.runtime.ai.perception.AISenses;
import com.lowdragmc.entitystudio.runtime.ai.perception.AIStimulus;
import com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionLibrary;
import com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionSystem;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.navigation.NavMoverComponent;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationSystem;
import com.lowdragmc.entitystudio.runtime.navigation.PathFollowingComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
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

/**
 * <b>The watcher's script and state tree</b> ({@link PerceptionExample}, doc 50 §6, doc 52 §3.10) on a body with no model: a
 * pig in plain sight in front of it, and a noise the pig makes, are let be — it goes for players only; a noise from a player
 * fourteen blocks off to its side has it Look; turned that way, it sees the player and Hunts them — and tells its team, so a
 * second watcher that neither heard nor saw the player comes too. The player walking on in sight, it goes after them
 * again; a step of theirs heard off to the side does not take it there. A second player, out of sight behind it,
 * hitting it from fifteen blocks off has it go to that one.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PerceptionExampleGameTest {

    private static final String BATCH = "perception_example";
    private static final int DECK = 8;
    private static final String SCRIPT_REF = "estest:watcher";
    private static final String TREE_REF = "estest:watcher_tree";
    /** Near enough to the body it went to: a move to a body ends within about a block and a half. */
    private static final double NEAR = 3.0;
    /** The mock players still in the level — taken out after the batch, passed or failed. */
    private static final List<ServerPlayer> MOCK_PLAYERS = new ArrayList<>();

    private PerceptionExampleGameTest() {}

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
        List<List<String>> states = recordStates(helper, watcher);
        helper.startSequence()
                .thenWaitUntil(() -> {
                    PerceptionSystem system = PerceptionSystem.existing(watcher.level());
                    helper.assertTrue(system != null && system.listener(perception) != null, "listening");
                    ready(helper, watcher);
                    ready(helper, mate);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        perception.getCurrentlyPerceivedActors(AISenses.SIGHT).contains(pig),
                        "it sees the pig in front of it"))
                .thenExecute(() -> {
                    helper.assertFalse(
                            perception
                                    .getCurrentlyPerceivedActors(AISenses.SIGHT)
                                    .contains(seen),
                            "facing south, not the player to its side");
                    PerceptionLibrary.reportNoiseEvent(helper.getLevel(), pig.position(), 1f, pig, 0f, "oink");
                })
                .thenIdle(40)
                .thenExecute(() -> {
                    helper.assertTrue(
                            watcher.position().distanceTo(start) < 0.5
                                    && mate.position().distanceTo(mateStart) < 0.5,
                            "a pig seen and heard is let be: the watcher moved "
                                    + watcher.position().distanceTo(start) + ", the mate "
                                    + mate.position().distanceTo(mateStart));
                    helper.assertTrue(
                            states.stream()
                                    .allMatch(now ->
                                            now.isEmpty() || now.getLast().equals("Watch")),
                            "and its tree only ever Watched: " + states);
                    PerceptionLibrary.reportNoiseEvent(helper.getLevel(), seen.position(), 1f, seen, 0f, "step");
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        perception.getCurrentlyPerceivedActors(AISenses.SIGHT).contains(seen),
                        "gone to look, it sees the player: at " + watcher.position()))
                .thenWaitUntil(() -> helper.assertTrue(
                        watcher.distanceTo(seen) < NEAR, "gone to the player: " + watcher.distanceTo(seen)))
                .thenExecute(() -> helper.assertTrue(
                        wentThrough(states, "Watch", "Look", "Hunt"),
                        "the noise: Look; the player seen: Hunt — " + states))
                .thenWaitUntil(() -> helper.assertTrue(
                        mate.distanceTo(seen) < NEAR,
                        "and the mate, told by its team, after them: " + mate.distanceTo(seen)))
                // walked on ten blocks, still in sight — sight tells nothing new, its move is over: gone after again
                .thenExecute(() -> seen.moveTo(helper.absoluteVec(new Vec3(28.5, DECK + 1, 16.5))))
                .thenWaitUntil(() -> helper.assertTrue(
                        watcher.distanceTo(seen) < 7.0,
                        "gone after the player again as they walked on: " + watcher.distanceTo(seen)))
                // on its way after them, a step of theirs heard eight blocks off to the side: the move under way stays
                // the
                // same one, still to them. Asked of the move, not of where it goes — turned to the step, it would lose
                // sight of them and go back to them all the same; and on its way, not stood beside them, where it goes
                // after them again every half second
                .thenExecute(() -> {
                    chase[0] = following.currentRequestId();
                    PerceptionLibrary.reportNoiseEvent(
                            helper.getLevel(),
                            helper.absoluteVec(new Vec3(28.5, DECK + 1, 8.5)),
                            1f,
                            seen,
                            0f,
                            "side step");
                })
                // heard the next tick
                .thenIdle(3)
                .thenExecute(() -> {
                    // heard, or the move being the same says nothing
                    helper.assertTrue(
                            told.stream()
                                    .anyMatch(stimulus -> AISenses.HEARING.equals(stimulus.sense())
                                            && "side step".equals(stimulus.tag())),
                            "the step heard: " + told);
                    helper.assertTrue(
                            following.currentRequestId() == chase[0] && following.goalActor() == seen,
                            "a step of the player it is after is no place to go and look: the move was " + chase[0]
                                    + ", now " + following.currentRequestId() + " to " + following.goalActor());
                    helper.assertTrue(
                            states(watcher).contains("Hunt"), "Hunt has no way out on a noise: " + states(watcher));
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        watcher.distanceTo(seen) < NEAR, "and got to them: " + watcher.distanceTo(seen)))
                // the first player gone from the world — logged out: no lost sight is told of a body that went
                // (Unreal's
                // too), a hunt is one move and nobody is in sight to go after again: it Watches, and stays so; the mate
                // gone, as it sees two hundred blocks and would see the second player come
                .thenExecute(() -> {
                    removeMockPlayer(helper.getLevel(), seen);
                    mate.discard();
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        states(watcher).contains("Watch"), "the player gone: Watching again — " + states(watcher)))
                .thenIdle(60)
                .thenExecute(() -> helper.assertTrue(
                        states(watcher).contains("Watch"), "and still, not hunting somebody gone: " + states(watcher)))
                .thenExecute(() -> {
                    // straight behind it, fifteen blocks back: out of its cone whichever way it turned — on the deck
                    Vec3 look =
                            watcher.getViewVector(1f).multiply(1.0, 0.0, 1.0).normalize();
                    Vec3 behind = watcher.position().subtract(look.scale(15.0));
                    BlockPos origin = helper.absolutePos(BlockPos.ZERO);
                    hitter[0] = mockPlayer(
                            helper,
                            Math.clamp(behind.x - origin.getX(), 1.5, 30.5),
                            Math.clamp(behind.z - origin.getZ(), 1.5, 30.5));
                    helper.assertTrue(
                            watcher.distanceTo(hitter[0]) > NEAR * 2
                                    && !perception
                                            .getCurrentlyPerceivedActors(AISenses.SIGHT)
                                            .contains(hitter[0]),
                            "the hitter far behind it, unseen: " + watcher.distanceTo(hitter[0]));
                    watcher.hurt(helper.getLevel().damageSources().playerAttack(hitter[0]), 1f);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        watcher.distanceTo(hitter[0]) < NEAR,
                        "gone to the player that hit it: " + watcher.distanceTo(hitter[0])))
                .thenSucceed();
    }

    /**
     * A player in sight it cannot get to — in the air above the deck, eight blocks ahead — is asked after again by the
     * script's look round two seconds on, not half a second: a search every two seconds, not two a second.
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
        ServerPlayer up = hiddenPlayer(helper);
        List<PathFollowingResult> ended = new ArrayList<>();
        controller.addMoveCompletedListener((id, result) -> ended.add(result));
        int[] from = new int[1];
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, watcher))
                // straight ahead, four blocks up: seen, never stood beside
                .thenExecute(() -> up.moveTo(helper.absoluteVec(new Vec3(4.5, DECK + 5, 16.5))))
                .thenWaitUntil(() -> helper.assertTrue(
                        perception.getCurrentlyPerceivedActors(AISenses.SIGHT).contains(up),
                        "it sees the player in the air"))
                .thenWaitUntil(() -> helper.assertFalse(ended.isEmpty(), "a move after them ended"))
                .thenExecute(() -> from[0] = ended.size())
                .thenIdle(100)
                .thenExecute(() -> {
                    List<PathFollowingResult> since = List.copyOf(ended.subList(from[0], ended.size()));
                    EntityStudio.LOGGER.info(
                            "[es] watcher, a player out of reach: {} moves ended in five seconds: {}",
                            since.size(),
                            since);
                    helper.assertTrue(
                            since.size() >= 2 && since.size() <= 4,
                            "asked after again, every two seconds: " + since.size() + " moves ended in five seconds: "
                                    + since);
                })
                .thenSucceed();
    }

    private static final String OUT_OF_REACH_BATCH = "perception_example_out_of_reach";

    /**
     * A player it hunts going out of its sight — three hundred blocks up, past the 256 it keeps a body seen to — has it
     * Look where it saw them last (Unreal tells a lost sight with the stimulus it kept, marked no longer sensed:
     * {@code AIPerceptionComponent.cpp:540-565}), not where they are, and then Watch.
     */
    @GameTest(template = "nav_area", batch = LOST_BATCH, timeoutTicks = 500)
    @PrefixGameTestTemplate(false)
    public static void losingSightOfAPlayerItLooksWhereTheyWentThenWatches(GameTestHelper helper) {
        for (int x = 0; x <= 15; x++) {
            for (int z = 0; z <= 31; z++) {
                helper.setBlock(new BlockPos(x, DECK, z), Blocks.STONE.defaultBlockState());
            }
        }
        StudioLivingEntity watcher = watcher(helper, "Watcher", 7, 8, PerceptionExample.script());
        AIPerceptionComponent perception = ESEntityRuntime.find(watcher, AIPerceptionComponent.class);
        ServerPlayer player = hiddenPlayer(helper);
        List<List<String>> states = recordStates(helper, watcher);
        List<AIStimulus> lost = new ArrayList<>();
        perception.onTargetPerceptionUpdated().add(update -> {
            if (!update.stimulus().successfullySensed()) {
                lost.add(update.stimulus());
            }
        });
        Vec3[] lastSeen = new Vec3[1];
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, watcher))
                .thenExecute(() -> player.moveTo(helper.absoluteVec(new Vec3(7.5, DECK + 1, 20.5))))
                .thenWaitUntil(
                        () -> helper.assertTrue(states(watcher).contains("Hunt"), "it sees the player and Hunts"))
                // gone the moment it set off, twelve blocks off: close by it can lose them under its cone for a moment
                .thenExecute(() -> {
                    helper.assertTrue(
                            lost.isEmpty() && watcher.distanceTo(player) > NEAR * 2,
                            "not lost yet, still far off: " + lost + ", " + watcher.distanceTo(player));
                    lastSeen[0] = player.getBoundingBox().getCenter();
                    player.moveTo(player.getX(), player.getY() + 300, player.getZ());
                })
                .thenWaitUntil(() -> helper.assertFalse(
                        perception.getCurrentlyPerceivedActors(AISenses.SIGHT).contains(player), "out of its sight"))
                .thenWaitUntil(() -> helper.assertTrue(
                        wentThrough(states, "Hunt", "Look", "Watch"), "lost: Look, then Watch — " + states))
                .thenExecute(() -> {
                    helper.assertTrue(
                            !lost.isEmpty() && lost.getLast().stimulusLocation().distanceTo(lastSeen[0]) < 1.0,
                            "told where it saw them last: " + lost + " against " + lastSeen[0]);
                    helper.assertTrue(
                            watcher.position().distanceTo(lastSeen[0]) < NEAR,
                            "and went there: " + watcher.position().distanceTo(lastSeen[0]));
                })
                .thenSucceed();
    }

    private static final String LOST_BATCH = "perception_example_lost";

    /**
     * Hunting one player, it sees a second come into its cone: it goes after the second. The second gone out of sight once
     * it got there, it goes back after the first — still in plain view, never told of again by sight (it tells of changes
     * only): the script's look round after a move is what finds them.
     */
    @GameTest(template = "nav_area", batch = SWITCH_BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void huntingOnePlayerItGoesAfterASecondAndBackToTheFirst(GameTestHelper helper) {
        for (int x = 0; x <= 15; x++) {
            for (int z = 0; z <= 31; z++) {
                helper.setBlock(new BlockPos(x, DECK, z), Blocks.STONE.defaultBlockState());
            }
        }
        StudioLivingEntity watcher = watcher(helper, "Watcher", 7, 2, PerceptionExample.script());
        PathFollowingComponent following = ESEntityRuntime.find(watcher, PathFollowingComponent.class);
        // ahead and a little right, far down the deck — put there once all is ready
        ServerPlayer first = hiddenPlayer(helper);
        ServerPlayer[] second = new ServerPlayer[1];
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, watcher))
                .thenExecute(() -> first.moveTo(helper.absoluteVec(new Vec3(10.5, DECK + 1, 29.5))))
                .thenWaitUntil(() -> helper.assertTrue(
                        states(watcher).contains("Hunt") && following.goalActor() == first,
                        "it Hunts the first player: " + states(watcher)))
                // ahead and a little left, nearer: in its cone as it goes after the first
                .thenExecute(() -> second[0] = mockPlayer(helper, 4.5, 14.5))
                .thenWaitUntil(() -> helper.assertTrue(
                        following.goalActor() == second[0],
                        "seen, the second is the one it goes after: " + following.goalActor()))
                .thenWaitUntil(() -> helper.assertTrue(
                        watcher.distanceTo(second[0]) < NEAR, "and it gets to them: " + watcher.distanceTo(second[0])))
                .thenExecute(() -> second[0].moveTo(second[0].getX(), second[0].getY() + 300, second[0].getZ()))
                .thenWaitUntil(() -> helper.assertTrue(
                        following.goalActor() == first,
                        "the second gone: after the first again, found by looking round: " + following.goalActor()
                                + ", " + states(watcher)))
                .thenWaitUntil(() -> helper.assertTrue(
                        watcher.distanceTo(first) < NEAR, "and it gets to them: " + watcher.distanceTo(first)))
                .thenSucceed();
    }

    private static final String SWITCH_BATCH = "perception_example_switch";

    /**
     * Looking where it heard a player, it hears them again somewhere else: Look entered again — its Move To goes there
     * instead (the player out of every sight, three hundred blocks up: only heard, where their noises are made).
     */
    @GameTest(template = "nav_area", batch = NOISES_BATCH, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void lookingAtANoiseANewOneSendsItThereInstead(GameTestHelper helper) {
        for (int x = 0; x <= 15; x++) {
            for (int z = 0; z <= 31; z++) {
                helper.setBlock(new BlockPos(x, DECK, z), Blocks.STONE.defaultBlockState());
            }
        }
        StudioLivingEntity watcher = watcher(helper, "Watcher", 7, 8, PerceptionExample.script());
        PathFollowingComponent following = ESEntityRuntime.find(watcher, PathFollowingComponent.class);
        ServerPlayer player = hiddenPlayer(helper);
        Vec3 first = helper.absoluteVec(new Vec3(13.5, DECK + 1, 14.5));
        Vec3 second = helper.absoluteVec(new Vec3(1.5, DECK + 1, 2.5));
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, watcher))
                .thenExecute(
                        () -> PerceptionLibrary.reportNoiseEvent(helper.getLevel(), first, 1f, player, 0f, "first"))
                .thenWaitUntil(() -> helper.assertTrue(
                        states(watcher).contains("Look") && near(following, first),
                        "it Looks at the first noise: " + states(watcher) + ", " + following.goal()))
                .thenExecute(
                        () -> PerceptionLibrary.reportNoiseEvent(helper.getLevel(), second, 1f, player, 0f, "second"))
                .thenWaitUntil(() -> helper.assertTrue(
                        near(following, second),
                        "the second noise: Look entered again, its move to the second: " + following.goal()))
                .thenSucceed();
    }

    private static final String NOISES_BATCH = "perception_example_noises";

    /**
     * The tree's table, told by hand — no perception, no script: from each state each event goes where the class comment
     * of {@link PerceptionExample} says; a new one to the state that is on sends its Move To to the new place or body; a
     * noise while hunting is let be; each state's move over, it Watches — and Watching, nothing changes.
     */
    @GameTest(template = "nav_area", batch = "perception_example_events", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void theTreeGoesWhereEachEventSaysFromEachState(GameTestHelper helper) {
        for (int x = 0; x <= 15; x++) {
            for (int z = 0; z <= 31; z++) {
                helper.setBlock(new BlockPos(x, DECK, z), Blocks.STONE.defaultBlockState());
            }
        }
        StudioLivingEntity body = body(helper, "Told", 7, 2, new CompoundTag(), root -> {
            root.addComponent(new CharacterMovementComponent());
            root.addComponent(new AIControllerComponent());
            root.addComponent(new PathFollowingComponent());
            root.addComponent(new NavMoverComponent());
            StateTreeComponent tree = new StateTreeComponent();
            tree.setStateTree(TREE_REF);
            root.addComponent(tree);
        });
        StateTreeComponent tree = ESEntityRuntime.find(body, StateTreeComponent.class);
        PathFollowingComponent following = ESEntityRuntime.find(body, PathFollowingComponent.class);
        Pig far = standingPig(helper, 7, 28);
        Pig other = standingPig(helper, 12, 22);
        Vec3 one = helper.absoluteVec(new Vec3(3.5, DECK + 1, 9.5));
        Vec3 two = helper.absoluteVec(new Vec3(11.5, DECK + 1, 12.5));
        Vec3 three = helper.absoluteVec(new Vec3(4.5, DECK + 1, 16.5));
        long[] move = new long[1];
        int[] changes = new int[1];
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, body))
                .thenExecute(() -> send(tree, PerceptionExample.HEARD, stimulus(AISenses.HEARING, one, true)))
                .thenWaitUntil(() -> helper.assertTrue(
                        states(body).contains("Look") && near(following, one),
                        "Watch, heard: Look there — " + states(body) + ", " + following.goal()))
                .thenExecute(() -> send(tree, PerceptionExample.HEARD, stimulus(AISenses.HEARING, two, true)))
                .thenWaitUntil(() -> helper.assertTrue(
                        states(body).contains("Look") && near(following, two),
                        "Look, heard: Look there instead — " + states(body) + ", " + following.goal()))
                .thenExecute(() -> send(tree, PerceptionExample.LOST, stimulus(AISenses.SIGHT, three, false)))
                .thenWaitUntil(() -> helper.assertTrue(
                        states(body).contains("Look") && near(following, three),
                        "Look, lost: Look where they were last — " + states(body) + ", " + following.goal()))
                .thenExecute(() -> send(tree, PerceptionExample.SEEN, far))
                .thenWaitUntil(() -> helper.assertTrue(
                        states(body).contains("Hunt") && following.goalActor() == far,
                        "Look, seen: Hunt them — " + states(body) + ", " + following.goalActor()))
                .thenExecute(() -> {
                    move[0] = following.currentRequestId();
                    send(tree, PerceptionExample.HEARD, stimulus(AISenses.HEARING, one, true));
                })
                .thenIdle(5)
                .thenExecute(() -> helper.assertTrue(
                        states(body).contains("Hunt")
                                && following.currentRequestId() == move[0]
                                && following.goalActor() == far,
                        "Hunt, heard: let be — " + states(body) + ", the move " + move[0] + ", now "
                                + following.currentRequestId() + " to " + following.goalActor()))
                .thenExecute(() -> send(tree, PerceptionExample.SEEN, other))
                .thenWaitUntil(() -> helper.assertTrue(
                        states(body).contains("Hunt") && following.goalActor() == other,
                        "Hunt, seen another: Hunt that one — " + states(body) + ", " + following.goalActor()))
                .thenExecute(() -> send(tree, PerceptionExample.LOST, stimulus(AISenses.SIGHT, two, false)))
                .thenWaitUntil(() -> helper.assertTrue(
                        states(body).contains("Look") && near(following, two),
                        "Hunt, lost: Look where they were last — " + states(body) + ", " + following.goal()))
                .thenWaitUntil(() -> helper.assertTrue(
                        states(body).contains("Watch") && across(body, two) < NEAR,
                        "Look, got there: Watch — " + states(body) + ", " + across(body, two)))
                .thenExecute(() -> send(tree, PerceptionExample.SEEN, far))
                .thenWaitUntil(() -> helper.assertTrue(
                        states(body).contains("Hunt") && following.goalActor() == far,
                        "Watch, seen: Hunt them — " + states(body) + ", " + following.goalActor()))
                .thenWaitUntil(() -> helper.assertTrue(
                        states(body).contains("Watch") && body.distanceTo(far) < NEAR,
                        "Hunt, got to them: Watch — " + states(body) + ", " + body.distanceTo(far)))
                .thenExecute(() -> send(tree, PerceptionExample.LOST, stimulus(AISenses.SIGHT, three, false)))
                .thenWaitUntil(() -> helper.assertTrue(
                        states(body).contains("Look") && near(following, three),
                        "Watch, lost: Look where they were last — " + states(body) + ", " + following.goal()))
                .thenWaitUntil(() -> helper.assertTrue(
                        states(body).contains("Watch") && across(body, three) < NEAR,
                        "Look, got there: Watch — " + states(body) + ", " + across(body, three)))
                .thenExecute(
                        () -> changes[0] = tree.instanceData().executionState().stateChangeCount())
                .thenIdle(40)
                .thenExecute(() -> helper.assertTrue(
                        states(body).contains("Watch")
                                && tree.instanceData().executionState().stateChangeCount() == changes[0],
                        "Watching, nothing changes: " + states(body) + ", " + changes[0] + " state changes, now "
                                + tree.instanceData().executionState().stateChangeCount()))
                .thenSucceed();
    }

    private static void send(StateTreeComponent tree, String tag, Object payload) {
        tree.sendStateTreeEvent(GameplayTag.of(tag), payload, "");
    }

    /** What perception tells of a player at {@code at}: sensed, or no longer. */
    private static AIStimulus stimulus(String sense, Vec3 at, boolean sensed) {
        return new AIStimulus(
                sense,
                0f,
                AIStimulus.NEVER_HAPPENED,
                sensed ? 1f : -1f,
                at,
                at,
                "",
                sensed,
                false,
                AISenses.SIGHT.equals(sense));
    }

    private static Pig standingPig(GameTestHelper helper, int x, int z) {
        Pig pig = helper.spawn(EntityType.PIG, new BlockPos(x, DECK + 1, z));
        pig.setNoAi(true);
        pig.setSilent(true);
        return pig;
    }

    /** How far {@code body} stands from {@code to}, across the ground. */
    private static double across(StudioLivingEntity body, Vec3 to) {
        return Math.hypot(body.getX() - to.x, body.getZ() - to.z);
    }

    @AfterBatch(batch = NOISES_BATCH)
    public static void removeNoisePlayers(ServerLevel level) {
        removeMockPlayers(level);
    }

    /** Whether the move under way goes within two blocks of {@code to}, across the ground. */
    private static boolean near(PathFollowingComponent following, Vec3 to) {
        var goal = following.goal();
        return goal != null && Math.hypot(goal.x() - to.x, goal.z() - to.z) < 2.0;
    }

    @AfterBatch(batch = SWITCH_BATCH)
    public static void removeSwitchPlayers(ServerLevel level) {
        removeMockPlayers(level);
    }

    @AfterBatch(batch = LOST_BATCH)
    public static void removeLostPlayers(ServerLevel level) {
        removeMockPlayers(level);
    }

    /** The example's tree compiles with nothing said: its bindings resolve, its event transitions fit their states. */
    @GameTest(template = "empty", batch = "perception_example_tree", timeoutTicks = 20)
    @PrefixGameTestTemplate(false)
    public static void theWatchersTreeCompilesCleanly(GameTestHelper helper) {
        StateTreeCompilerLog log = new StateTreeCompilerLog();
        StateTree tree = new StateTreeCompiler(log).compile(StateTreeCodec.read(PerceptionExample.tree()));
        helper.assertTrue(tree != null && log.messages().isEmpty(), "compiled, nothing said: " + log.messages());
        List<String> names = new ArrayList<>();
        for (int i = 0; i < tree.numStates(); i++) {
            names.add(tree.state(i).name());
        }
        helper.assertTrue(names.equals(List.of("Root", "Watch", "Hunt", "Look")), "the states: " + names);
        helper.succeed();
    }

    /** Its mock player out of the level, passed or failed — see {@link #removeMockPlayers}. */
    @AfterBatch(batch = OUT_OF_REACH_BATCH)
    public static void removeOutOfReachPlayers(ServerLevel level) {
        removeMockPlayers(level);
    }

    /** A watcher — the example's brain, its script and state tree — at ({@code x}, {@code z}), facing south. */
    private static StudioLivingEntity watcher(GameTestHelper helper, String name, int x, int z, CompoundTag script) {
        return body(helper, name, x, z, script, root -> PerceptionExample.addBrain(root, SCRIPT_REF, TREE_REF));
    }

    /** A body at ({@code x}, {@code z}), facing south, given {@code brain} — the example's tree and {@code script} to hand. */
    private static StudioLivingEntity body(
            GameTestHelper helper, String name, int x, int z, CompoundTag script, Consumer<ESObject> brain) {
        StudioLivingEntity body = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(x, DECK + 1, z));
        Vec3 at = helper.absoluteVec(new Vec3(x + 0.5, DECK + 1, z + 0.5));
        body.moveTo(at.x, at.y, at.z, 0f, 0f);
        CompoundTag stateTree = PerceptionExample.tree();
        var tree = MoverPrefabs.giveBody(
                body,
                ESMountFlags.CONTROL_ONLY,
                ESAssets.builder()
                        .source(AssetSource.of(ESAssetKinds.SCRIPT, ref -> SCRIPT_REF.equals(ref) ? script : null))
                        .source(AssetSource.of(ESAssetKinds.STATE_TREE, ref -> TREE_REF.equals(ref) ? stateTree : null))
                        .build(),
                () -> {
                    ESObject root = new ESObject(name);
                    brain.accept(root);
                    return root;
                });
        helper.assertTrue(tree != null, "the " + name + "'s tree built");
        StateTreeLogWatch.watch(helper, body);
        return body;
    }

    /**
     * Navigation built round {@code body}, the body standing, and its tree Watching — before which a player put in sight
     * could be seen with nothing yet to go after them on, and never told of again (sight tells of changes only).
     */
    private static void ready(GameTestHelper helper, StudioLivingEntity body) {
        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        BlockPos at = body.blockPosition();
        helper.assertTrue(body.onGround(), "not standing yet");
        helper.assertTrue(system.isSettled(), "still building: " + system.stats());
        helper.assertTrue(
                system.section(NavSection.key(at.getX() >> 4, at.getY() >> 4, at.getZ() >> 4)) != null,
                "its own section not built");
        helper.assertTrue(states(body).contains("Watch"), "its tree not Watching yet: " + states(body));
    }

    /** The watcher's active states, root first. */
    private static List<String> states(StudioLivingEntity watcher) {
        StateTreeComponent tree = ESEntityRuntime.find(watcher, StateTreeComponent.class);
        return tree == null ? List.of() : tree.getActiveStateNames();
    }

    /** Every new set of active states the watcher goes through, recorded each tick from now. */
    private static List<List<String>> recordStates(GameTestHelper helper, StudioLivingEntity watcher) {
        List<List<String>> seen = new ArrayList<>();
        helper.onEachTick(() -> {
            List<String> now = states(watcher);
            if (seen.isEmpty() || !seen.getLast().equals(now)) {
                seen.add(List.copyOf(now));
            }
        });
        return seen;
    }

    /** Whether {@code states} went through each of {@code leaves} (as the deepest state), in that order. */
    private static boolean wentThrough(List<List<String>> states, String... leaves) {
        int next = 0;
        for (List<String> now : states) {
            if (next < leaves.length && !now.isEmpty() && now.getLast().equals(leaves[next])) {
                next++;
            }
        }
        return next == leaves.length;
    }

    /** A mock player standing on the deck at ({@code x}, {@code z}), relative to the test. */
    private static ServerPlayer mockPlayer(GameTestHelper helper, double x, double z) {
        @SuppressWarnings("removal")
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        MOCK_PLAYERS.add(player);
        player.moveTo(helper.absoluteVec(new Vec3(x, DECK + 1, z)));
        return player;
    }

    /** A mock player three hundred blocks above the test — out of every sight — till put somewhere. */
    private static ServerPlayer hiddenPlayer(GameTestHelper helper) {
        ServerPlayer player = mockPlayer(helper, 0.5, 0.5);
        player.moveTo(player.getX(), player.getY() + 300, player.getZ());
        return player;
    }

    private static void removeMockPlayer(ServerLevel level, ServerPlayer player) {
        if (MOCK_PLAYERS.remove(player)) {
            level.getServer().getPlayerList().remove(player);
        }
    }

    /**
     * ⚠️ The mock players out of the level, passed or failed: a structure's clearing leaves players be, and one would
     * stand in the next batch's first test, a body to perceive.
     */
    @AfterBatch(batch = BATCH)
    public static void removeMockPlayers(ServerLevel level) {
        for (ServerPlayer player : List.copyOf(MOCK_PLAYERS)) {
            removeMockPlayer(level, player);
        }
    }
}
