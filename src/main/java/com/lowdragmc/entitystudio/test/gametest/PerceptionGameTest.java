package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.ESServerConfig;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent;
import com.lowdragmc.entitystudio.runtime.ai.perception.AIPerceptionComponent;
import com.lowdragmc.entitystudio.runtime.ai.perception.AISenseConfig;
import com.lowdragmc.entitystudio.runtime.ai.perception.AISenses;
import com.lowdragmc.entitystudio.runtime.ai.perception.AIStimulus;
import com.lowdragmc.entitystudio.runtime.ai.perception.ActorPerception;
import com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionLibrary;
import com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionReading;
import com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionStimuliSourceComponent;
import com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionSystem;
import com.lowdragmc.entitystudio.runtime.ai.perception.SenseName;
import com.lowdragmc.entitystudio.runtime.ai.perception.TeamAgent;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.DamageSenseConfig;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.HearingSenseConfig;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.PredictionEvent;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.PredictionSenseConfig;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.SightSenseConfig;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.TeamSenseConfig;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.TeamStimulusEvent;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.TouchEvent;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.TouchSenseConfig;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.AfterBatch;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * <b>AI perception</b> (doc 50 §6): sight's cone, wall, lose-sight radius, switches and vanilla's visibility; hearing's
 * range times loudness and vanilla's game events by vanilla's vibration rules; damage felt from whoever did it; a
 * stimulus past its max age; a body that is not a living one made a source; a team changed; the configs kept across
 * a prefab's copy — and the second part's senses: a touch reported, a team's news within its range, a prediction from
 * the body's own velocity or its rider's. Each in its own batch — a perceiver's radius reaches past its
 * own structure, and a neighbouring test's pig would be seen. Senses written as graphs are {@link ScriptSenseGameTest}.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PerceptionGameTest {

    /** The deck's blocks; a body on it stands at {@code DECK + 1}. */
    private static final int DECK = 8;

    private static final BlockState STONE = Blocks.STONE.defaultBlockState();
    /** Facing +x: Minecraft's yaw of −90. */
    private static final float EAST = -90f;

    private PerceptionGameTest() {}

    // ---- sight ----

    /** A pig ten blocks ahead is seen and told once; one five behind, out of a 60° half-angle, is not. */
    @GameTest(template = "nav_area", batch = "perception_sight_cone", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void seesABodyAheadAndNotOneBehind(GameTestHelper helper) {
        deck(helper);
        Perceiver eyes = Perceiver.at(helper, 8, 16, EAST, TeamAgent.NO_TEAM, sight(20, 25, 60, true));
        Pig ahead = pig(helper, 18, 16);
        Pig behind = pig(helper, 3, 16);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(eyes.sees(ahead), "sees the pig ahead"))
                .thenIdle(10)
                .thenExecute(() -> {
                    helper.assertFalse(eyes.sees(behind), "the pig behind is out of the cone");
                    List<AIStimulus> told = eyes.told(ahead, AISenses.SIGHT);
                    helper.assertTrue(
                            told.size() == 1 && told.getFirst().successfullySensed(),
                            "told once that it is seen, not every look: " + told);
                    helper.assertTrue(eyes.told(behind, AISenses.SIGHT).isEmpty(), "nothing told of the one behind");
                    AIStimulus stimulus = told.getFirst();
                    helper.assertTrue(
                            stimulus.strength() == 1f
                                    && stimulus.stimulusLocation()
                                                    .distanceTo(ahead.getBoundingBox()
                                                            .getCenter())
                                            < 0.01,
                            "seen at its middle, strength 1: " + stimulus);
                })
                .thenSucceed();
    }

    /**
     * A pig heard somewhere else while it is seen: a second on, where it was last perceived is where it is seen — sight
     * sees it again and again, the youngest — until hearing is made the dominant sense, whose place is taken while it
     * still senses the pig (doc 50 §6.13, Unreal's {@code GetLastStimulusLocation}). A body never perceived is not
     * known.
     */
    @GameTest(template = "nav_area", batch = "perception_dominant_sense", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void takesTheDominantSensesPlaceOfABodyWhileItSensesIt(GameTestHelper helper) {
        deck(helper);
        Perceiver both =
                Perceiver.at(helper, 8, 16, EAST, TeamAgent.NO_TEAM, sight(20, 25, 60, true), hearing(30, true));
        Pig ahead = pig(helper, 18, 16);
        Pig behind = pig(helper, 3, 16);
        Vec3 noise = both.body.getEyePosition().add(4, 0, 6);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(both.sees(ahead) && both.listening(), "sees the pig, listening"))
                .thenExecute(() -> PerceptionLibrary.reportNoiseEvent(helper.getLevel(), noise, 1f, ahead, 0f, "step"))
                .thenWaitUntil(() ->
                        helper.assertTrue(both.told(ahead, AISenses.HEARING).size() == 1, "heard"))
                .thenIdle(20)
                .thenExecute(() -> {
                    // ⚠️ a script's vector is float: millions of blocks out, as GameTest places its tests, a block or
                    // so is all it tells apart — and the noise and the pig are ten apart
                    AIPerceptionComponent.PerceivedLocation youngest = both.perception.getPerceivedActorLocation(ahead);
                    helper.assertTrue(
                            youngest.known()
                                    && distance(youngest, ahead.getBoundingBox().getCenter()) < 1,
                            "no dominant sense: where it is seen, seen again and again since the noise: " + youngest);
                    both.perception.setDominantSense(AISenses.HEARING);
                    AIPerceptionComponent.PerceivedLocation heard = both.perception.getPerceivedActorLocation(ahead);
                    helper.assertTrue(
                            heard.known() && distance(heard, noise) < 1,
                            "hearing dominant, the noise still sensed: where it was heard: " + heard);
                    helper.assertFalse(
                            both.perception.getPerceivedActorLocation(behind).known(),
                            "a body never perceived is not known");
                })
                .thenSucceed();
    }

    private static double distance(AIPerceptionComponent.PerceivedLocation perceived, Vec3 to) {
        return Math.sqrt(to.distanceToSqr(
                perceived.location().x(),
                perceived.location().y(),
                perceived.location().z()));
    }

    /**
     * A pig out of reach — 22 blocks off, the radii 10 and 12 — is not looked at; put 6 blocks ahead, it is seen within
     * the quarter of a second sight takes to gather the bodies round a listener again. Three pigs spawned ahead on three
     * ticks running are each seen the tick after — a new source is paired at once, not at the next gathering.
     */
    @GameTest(template = "nav_area", batch = "perception_sight_reach", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void seesABodyThatComesWithinReach(GameTestHelper helper) {
        deck(helper);
        Perceiver eyes = Perceiver.at(helper, 2, 16, EAST, TeamAgent.NO_TEAM, sight(10, 12, 60, true));
        Pig pig = pig(helper, 24, 16);
        long[] movedAt = new long[1];
        List<Pig> spawned = new ArrayList<>();
        List<long[]> spawnedAndSeen = new ArrayList<>();
        helper.onEachTick(() -> {
            for (int i = 0; i < spawned.size(); i++) {
                if (spawnedAndSeen.get(i)[1] < 0 && eyes.sees(spawned.get(i))) {
                    spawnedAndSeen.get(i)[1] = helper.getTick();
                }
            }
        });
        GameTestSequence sequence = helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(eyes.listening(), "listening"))
                .thenIdle(10)
                .thenExecute(() -> {
                    helper.assertFalse(eyes.sees(pig), "out of reach, not seen");
                    moveTo(helper, pig, 8, 16);
                    movedAt[0] = helper.getTick();
                })
                .thenWaitUntil(() -> helper.assertTrue(eyes.sees(pig), "sees the pig come within reach"))
                .thenExecute(() -> helper.assertTrue(
                        helper.getTick() - movedAt[0] <= 7,
                        "within a gathering and a look: " + (helper.getTick() - movedAt[0]) + " ticks"));
        for (int i = 0; i < 3; i++) {
            int z = 13 + i * 3;
            sequence.thenExecute(() -> {
                spawned.add(pig(helper, 7, z));
                spawnedAndSeen.add(new long[] {helper.getTick(), -1});
            });
        }
        sequence.thenWaitUntil(() -> helper.assertTrue(
                        spawnedAndSeen.stream().allMatch(each -> each[1] >= 0), "sees the three new pigs"))
                .thenExecute(() -> {
                    for (long[] each : spawnedAndSeen) {
                        helper.assertTrue(
                                each[1] - each[0] <= 1,
                                "each seen the tick after it came: "
                                        + spawnedAndSeen.stream()
                                                .map(at -> (at[1] - at[0]) + " ticks")
                                                .toList());
                    }
                })
                .thenSucceed();
    }

    /** A wall raised between them loses it — told as no longer sensed, still known — and taken down, sees it again. */
    @GameTest(template = "nav_area", batch = "perception_sight_wall", timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void losesABodyBehindAWallAndSeesItAgain(GameTestHelper helper) {
        deck(helper);
        Perceiver eyes = Perceiver.at(helper, 8, 16, EAST, TeamAgent.NO_TEAM, sight(20, 25, 60, true));
        Pig pig = pig(helper, 18, 16);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(eyes.sees(pig), "sees the pig"))
                .thenExecute(() -> fill(helper, 13, DECK + 1, 12, 13, DECK + 4, 20, STONE))
                .thenWaitUntil(() -> helper.assertFalse(eyes.sees(pig), "the wall hides it"))
                .thenExecute(() -> {
                    List<AIStimulus> told = eyes.told(pig, AISenses.SIGHT);
                    helper.assertTrue(
                            told.size() == 2 && !told.get(1).successfullySensed(), "told it is lost: " + told);
                    helper.assertTrue(
                            eyes.perception
                                    .getKnownPerceivedActors(AISenses.SIGHT)
                                    .contains(pig),
                            "and still known — a max age of 0 never expires");
                })
                .thenExecute(() -> fill(helper, 13, DECK + 1, 12, 13, DECK + 4, 20, Blocks.AIR.defaultBlockState()))
                .thenWaitUntil(() -> helper.assertTrue(eyes.sees(pig), "seen again"))
                .thenExecute(() -> helper.assertTrue(
                        eyes.told(pig, AISenses.SIGHT).size() == 3, "told again: " + eyes.told(pig, AISenses.SIGHT)))
                .thenSucceed();
    }

    /**
     * Seen at 8 of a sight radius of 10, it stays seen at 13 — within the lose-sight radius of 15 — and is lost at 17;
     * a second pig put at 13 straight away is never seen.
     */
    @GameTest(template = "nav_area", batch = "perception_sight_lose_radius", timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void keepsSeeingOutToTheLoseSightRadius(GameTestHelper helper) {
        deck(helper);
        Perceiver eyes = Perceiver.at(helper, 4, 16, EAST, TeamAgent.NO_TEAM, sight(10, 15, 60, true));
        Pig pig = pig(helper, 12, 16);
        Pig[] far = new Pig[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(eyes.sees(pig), "sees the pig at 8"))
                .thenExecute(() -> {
                    moveTo(helper, pig, 17, 16);
                    far[0] = pig(helper, 17, 20);
                })
                .thenIdle(10)
                .thenExecute(() -> {
                    helper.assertTrue(eyes.sees(pig), "still seen at 13: within the lose-sight radius");
                    helper.assertFalse(eyes.sees(far[0]), "a body first met at 13 is past the sight radius");
                })
                .thenExecute(() -> moveTo(helper, pig, 21, 16))
                .thenWaitUntil(() -> helper.assertFalse(eyes.sees(pig), "lost at 17"))
                .thenSucceed();
    }

    /**
     * Team 1 seeing enemies only: another AI on team 2 is seen; one on team 1 and a pig on no team are not. The friend
     * moved to team 3 is still not seen — what sight checks whom against is decided when the two meet — until the
     * one looking asks to refresh. A friend that perceives too, moved to team 2, is seen at once: its own change is
     * taken on again by whoever has met it, as Unreal's sight registers it as a target again.
     */
    @GameTest(template = "nav_area", batch = "perception_sight_affiliation", timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void seesOnlyWhatItsSwitchesTakeIn(GameTestHelper helper) {
        deck(helper);
        Perceiver eyes = Perceiver.at(helper, 4, 16, EAST, 1, sight(20, 25, 80, false));
        Perceiver enemy = Perceiver.at(helper, 14, 12, EAST, 2);
        Perceiver friend = Perceiver.at(helper, 14, 20, EAST, 1);
        Perceiver watchingFriend = Perceiver.at(helper, 16, 9, -EAST, 1, sight(20, 25, 60, false));
        Pig pig = pig(helper, 14, 16);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(eyes.sees(enemy.body), "sees the enemy"))
                .thenIdle(10)
                .thenExecute(() -> {
                    helper.assertFalse(eyes.sees(friend.body), "a friend is not an enemy");
                    helper.assertFalse(eyes.sees(watchingFriend.body), "nor one that perceives");
                    helper.assertFalse(eyes.sees(pig), "a pig on no team is neutral");
                    friend.controller.setTeam(Perceiver.team(3));
                    watchingFriend.controller.setTeam(Perceiver.team(2));
                })
                .thenIdle(10)
                .thenExecute(() -> {
                    helper.assertFalse(eyes.sees(friend.body), "decided when they met, as Unreal's");
                    helper.assertTrue(
                            eyes.sees(watchingFriend.body), "a listener's own change is taken on by whoever met it");
                    eyes.perception.requestStimuliListenerUpdate();
                })
                .thenWaitUntil(() -> helper.assertTrue(eyes.sees(friend.body), "seen once the looker refreshes"))
                .thenExecute(() -> {
                    ActorPerception known = eyes.perception.getActorsPerception(friend.body);
                    helper.assertTrue(known.target() == friend.body && known.hostile(), "known as hostile: " + known);
                })
                .thenSucceed();
    }

    /**
     * An invisible pig — vanilla's visibility, 0.07 of the radius, two blocks at least — is not seen at six blocks and is
     * at one and a half.
     */
    @GameTest(template = "nav_area", batch = "perception_sight_invisible", timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void seesAnInvisibleBodyOnlyUpClose(GameTestHelper helper) {
        deck(helper);
        Perceiver eyes = Perceiver.at(helper, 8, 16, EAST, TeamAgent.NO_TEAM, sight(20, 25, 60, true));
        Pig pig = pig(helper, 14, 16);
        pig.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, 6000, 0, false, false));
        helper.startSequence()
                .thenIdle(20)
                .thenExecute(() -> {
                    helper.assertFalse(eyes.sees(pig), "invisible at six blocks");
                    moveTo(helper, pig, 9.5, 16);
                })
                .thenWaitUntil(() -> helper.assertTrue(eyes.sees(pig), "seen at a block and a half"))
                .thenSucceed();
    }

    /**
     * A body that is not a living one is seen only once a stimuli source makes it one of sight's — registered with the
     * level, or not yet and told to register for sight (Unreal's {@code RegisterForSense}). A living one is a source by
     * being one, until its stimuli source takes it out of sight, and again once it registers for it.
     */
    @GameTest(template = "nav_area", batch = "perception_sight_source", timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void aBodyMadeASourceIsSeen(GameTestHelper helper) {
        deck(helper);
        Perceiver eyes = Perceiver.at(helper, 8, 16, EAST, TeamAgent.NO_TEAM, sight(20, 25, 80, true));
        StudioEntity plain = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(16, DECK + 1, 14));
        StudioEntity lure = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(16, DECK + 1, 18));
        MoverPrefabs.giveBody(lure, () -> source(true, AISenses.SIGHT));
        StudioEntity shy = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(18, DECK + 1, 12));
        MoverPrefabs.giveBody(shy, () -> source(false));
        StudioLivingEntity living = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(18, DECK + 1, 20));
        MoverPrefabs.giveBody(living, () -> source(false));
        helper.startSequence()
                .thenWaitUntil(() -> {
                    helper.assertTrue(eyes.sees(lure), "the lure is a source of sight");
                    helper.assertTrue(eyes.sees(living), "and a living body, of itself");
                })
                .thenIdle(10)
                .thenExecute(() -> {
                    helper.assertFalse(eyes.sees(plain), "the plain one is not");
                    helper.assertFalse(eyes.sees(shy), "nor one whose source is not registered");
                    sourceOf(helper, lure).unregisterFromSense(AISenses.SIGHT);
                    sourceOf(helper, living).unregisterFromSense(AISenses.SIGHT);
                    sourceOf(helper, shy).registerForSense(AISenses.SIGHT);
                })
                .thenWaitUntil(() -> {
                    helper.assertFalse(eyes.sees(lure), "the lure lost once it is a source no more");
                    helper.assertFalse(eyes.sees(living), "and the living body, taken out of sight");
                    helper.assertTrue(eyes.sees(shy), "the one told to register for sight is seen");
                })
                .thenExecute(() -> sourceOf(helper, living).registerForSense(AISenses.SIGHT))
                .thenWaitUntil(() -> helper.assertTrue(eyes.sees(living), "the living body seen once put back"))
                .thenSucceed();
    }

    private static ESObject source(boolean autoRegister, String... senses) {
        ESObject root = new ESObject("Source");
        PerceptionStimuliSourceComponent source = new PerceptionStimuliSourceComponent();
        source.setAutoRegisterAsSource(autoRegister);
        for (String sense : senses) {
            source.senses().add(SenseName.of(sense));
        }
        root.addComponent(source);
        return root;
    }

    private static PerceptionStimuliSourceComponent sourceOf(GameTestHelper helper, Entity body) {
        PerceptionStimuliSourceComponent source = ESEntityRuntime.find(body, PerceptionStimuliSourceComponent.class);
        helper.assertTrue(source != null, "the body's stimuli source");
        return source;
    }

    // ---- hearing ----

    /**
     * With a hearing range of 10: a noise of loudness 1 is heard at 8 and not at 15; of loudness 2 at 15; of loudness
     * 2 with a max range of 5, not at 12. Heard at the noise, its tag kept, its strength the loudness.
     */
    @GameTest(template = "nav_area", batch = "perception_hearing_range", timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void hearsANoiseWithinItsRangeTimesTheLoudness(GameTestHelper helper) {
        deck(helper);
        Perceiver ears = Perceiver.at(helper, 4, 16, EAST, TeamAgent.NO_TEAM, hearing(10, true));
        Pig maker = pig(helper, 4, 4);
        ServerLevel level = helper.getLevel();
        Vec3 eyes = ears.body.getEyePosition();
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(ears.listening(), "listening"))
                .thenExecute(() -> PerceptionLibrary.reportNoiseEvent(level, eyes.add(8, 0, 0), 1f, maker, 0f, "near"))
                .thenWaitUntil(() ->
                        helper.assertTrue(ears.told(maker, AISenses.HEARING).size() == 1, "heard at 8"))
                .thenExecute(() -> {
                    AIStimulus heard = ears.told(maker, AISenses.HEARING).getFirst();
                    helper.assertTrue(
                            "near".equals(heard.tag())
                                    && heard.strength() == 1f
                                    && heard.stimulusLocation().distanceTo(eyes.add(8, 0, 0)) < 1e-6,
                            "at the noise, its tag, loudness 1: " + heard);
                    PerceptionLibrary.reportNoiseEvent(level, eyes.add(15, 0, 0), 1f, maker, 0f, "far");
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    helper.assertTrue(ears.told(maker, AISenses.HEARING).size() == 1, "not heard at 15");
                    PerceptionLibrary.reportNoiseEvent(level, eyes.add(15, 0, 0), 2f, maker, 0f, "loud");
                })
                .thenWaitUntil(() ->
                        helper.assertTrue(ears.told(maker, AISenses.HEARING).size() == 2, "loudness 2 is heard at 15"))
                .thenExecute(
                        () -> PerceptionLibrary.reportNoiseEvent(level, eyes.add(12, 0, 0), 2f, maker, 5f, "capped"))
                .thenIdle(5)
                .thenExecute(() -> helper.assertTrue(
                        ears.told(maker, AISenses.HEARING).size() == 2,
                        "not past the max range times the loudness: " + ears.told(maker, AISenses.HEARING)))
                .thenSucceed();
    }

    /**
     * A vanilla game event with a body behind it is heard, tagged with its id; a sneaking player's step is not, an
     * upright one's is; one behind a wall of wool is not; another body's step is, the listener's own is not. A body gone
     * from the world is let go of at the next aging.
     */
    @GameTest(template = "nav_area", batch = GAME_EVENTS_BATCH, timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void hearsVanillaGameEventsByVanillasRules(GameTestHelper helper) {
        deck(helper);
        // friendlies too: its own body is a friend to it, and has to be one it would hear
        HearingSenseConfig everybody = hearing(30, true);
        everybody.detectFriendlies = true;
        Perceiver ears = Perceiver.at(helper, 4, 16, EAST, TeamAgent.NO_TEAM, everybody);
        Perceiver other = Perceiver.at(helper, 4, 22, EAST, TeamAgent.NO_TEAM);
        Pig pig = pig(helper, 10, 16);
        @SuppressWarnings("removal")
        var player = helper.makeMockServerPlayerInLevel();
        mockPlayer = player;
        player.moveTo(helper.absoluteVec(new Vec3(10.5, DECK + 1, 12.5)));
        ServerLevel level = helper.getLevel();
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(ears.listening(), "listening"))
                .thenExecute(() -> level.gameEvent(pig, GameEvent.BLOCK_PLACE, pig.blockPosition()))
                .thenWaitUntil(() ->
                        helper.assertTrue(ears.told(pig, AISenses.HEARING).size() == 1, "a block placed is heard"))
                .thenExecute(() -> {
                    AIStimulus heard = ears.told(pig, AISenses.HEARING).getFirst();
                    helper.assertTrue("minecraft:block_place".equals(heard.tag()), "tagged with the event: " + heard);
                    player.setShiftKeyDown(true);
                    level.gameEvent(player, GameEvent.STEP, player.position());
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    helper.assertTrue(ears.told(player, AISenses.HEARING).isEmpty(), "a sneaking step is not heard");
                    player.setShiftKeyDown(false);
                    level.gameEvent(player, GameEvent.STEP, player.position());
                })
                .thenWaitUntil(() ->
                        helper.assertTrue(ears.told(player, AISenses.HEARING).size() == 1, "an upright step is"))
                .thenExecute(() -> {
                    fill(helper, 7, DECK + 1, 10, 7, DECK + 6, 22, Blocks.WHITE_WOOL.defaultBlockState());
                    level.gameEvent(pig, GameEvent.BLOCK_PLACE, pig.blockPosition());
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    helper.assertTrue(
                            ears.told(pig, AISenses.HEARING).size() == 1,
                            "muffled by the wool: " + ears.told(pig, AISenses.HEARING));
                    level.gameEvent(ears.body, GameEvent.STEP, ears.body.position());
                    level.gameEvent(other.body, GameEvent.STEP, other.body.position());
                })
                // delivered the next tick: past it, both are in or neither is
                .thenIdle(3)
                .thenExecute(() -> {
                    helper.assertFalse(ears.told(other.body, AISenses.HEARING).isEmpty(), "another's step is heard");
                    helper.assertTrue(ears.told(ears.body, AISenses.HEARING).isEmpty(), "its own is not");
                    pig.discard();
                })
                // the next aging, 0.3 s on at most
                .thenIdle(8)
                .thenExecute(() -> helper.assertFalse(
                        ears.perception.perceptualData().containsKey(pig), "a body gone from the world is let go of"))
                .thenSucceed();
    }

    private static final String GAME_EVENTS_BATCH = "perception_hearing_game_events";

    @Nullable
    private static ServerPlayer mockPlayer;

    /**
     * ⚠️ The mock player out of the level, passed or failed: a structure's clearing leaves players be, and it would
     * stand in the next batch's first test, a body to perceive (perception review M2).
     */
    @AfterBatch(batch = GAME_EVENTS_BATCH)
    public static void removeMockPlayer(ServerLevel level) {
        if (mockPlayer != null) {
            level.getServer().getPlayerList().remove(mockPlayer);
            mockPlayer = null;
        }
    }

    // ---- damage ----

    /** Hurt by a pig, it perceives the pig — however far, on whatever team — as strongly as the damage. */
    @GameTest(template = "nav_area", batch = "perception_damage", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void feelsWhoHurtIt(GameTestHelper helper) {
        deck(helper);
        Perceiver body = Perceiver.at(helper, 8, 16, EAST, TeamAgent.NO_TEAM, new DamageSenseConfig());
        Pig pig = pig(helper, 20, 16);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(body.listening(), "listening"))
                .thenExecute(
                        () -> body.body.hurt(helper.getLevel().damageSources().mobAttack(pig), 3f))
                .thenWaitUntil(
                        () -> helper.assertTrue(body.told(pig, AISenses.DAMAGE).size() == 1, "felt the hit"))
                .thenExecute(() -> {
                    AIStimulus felt = body.told(pig, AISenses.DAMAGE).getFirst();
                    helper.assertTrue(
                            felt.strength() == 3f && felt.successfullySensed(), "as strong as the hurt: " + felt);
                    helper.assertTrue(
                            felt.stimulusLocation().distanceTo(pig.position()) < 0.01,
                            "from where the pig was: " + felt.stimulusLocation());
                    helper.assertTrue(
                            "minecraft:mob_attack".equals(felt.tag()), "tagged with the damage type: " + felt.tag());
                })
                .thenSucceed();
    }

    // ---- touch, team, prediction ----

    /**
     * Touched by a pig, it perceives the pig where the touch was, at strength 1; touched by a friend, with friendlies
     * switched off, it does not. Its reading lists the level's senses, Unreal's PerceptionSystem debugger category.
     */
    @GameTest(template = "nav_area", batch = "perception_touch", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void feelsWhoTouchedIt(GameTestHelper helper) {
        deck(helper);
        TouchSenseConfig touch = new TouchSenseConfig();
        touch.detectFriendlies = false;
        Perceiver body = Perceiver.at(helper, 8, 16, EAST, 1, touch);
        Perceiver friend = Perceiver.at(helper, 10, 16, EAST, 1);
        Pig pig = pig(helper, 8, 18);
        Vec3 where = helper.absoluteVec(new Vec3(8.5, DECK + 1.5, 17.0));
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(body.listening(), "listening"))
                .thenExecute(() -> {
                    PerceptionLibrary.reportTouchEvent(helper.getLevel(), new TouchEvent(body.body, pig, where));
                    PerceptionLibrary.reportTouchEvent(
                            helper.getLevel(), new TouchEvent(body.body, friend.body, where));
                })
                .thenWaitUntil(
                        () -> helper.assertTrue(body.told(pig, AISenses.TOUCH).size() == 1, "felt the pig"))
                .thenExecute(() -> {
                    AIStimulus felt = body.told(pig, AISenses.TOUCH).getFirst();
                    helper.assertTrue(
                            felt.strength() == 1f
                                    && felt.stimulusLocation().equals(where)
                                    && felt.receiverLocation().equals(where),
                            "where the touch was, at 1: " + felt);
                    helper.assertTrue(body.told(friend.body, AISenses.TOUCH).isEmpty(), "not the friend");
                    var reading = PerceptionReading.INSTANCE.read(body.perception);
                    helper.assertTrue(
                            reading != null
                                    && reading.levelSenses().stream().anyMatch(line -> line.startsWith(AISenses.TOUCH)),
                            "the level's senses in its reading: " + (reading == null ? null : reading.levelSenses()));
                })
                .thenSucceed();
    }

    /**
     * Team 1's broadcaster tells about a pig, 20 blocks round, the news two seconds old: a teammate 10 blocks off
     * perceives the pig where it was told, that old, as strong as told, from where the broadcaster stood; one 25 blocks
     * off does not, nor one on team 2 standing next to the broadcaster.
     */
    @GameTest(template = "nav_area", batch = "perception_team", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void hearsItsTeamAboutAnEnemy(GameTestHelper helper) {
        deck(helper);
        Perceiver broadcaster = Perceiver.at(helper, 4, 4, EAST, 1);
        Perceiver mate = Perceiver.at(helper, 14, 4, EAST, 1, new TeamSenseConfig());
        Perceiver farMate = Perceiver.at(helper, 29, 4, EAST, 1, new TeamSenseConfig());
        Perceiver rival = Perceiver.at(helper, 4, 9, EAST, 2, new TeamSenseConfig());
        Pig pig = pig(helper, 20, 28);
        Vec3 lastKnown = helper.absoluteVec(new Vec3(18.5, DECK + 1, 26.5));
        helper.startSequence()
                .thenWaitUntil(() -> {
                    helper.assertTrue(mate.listening() && farMate.listening() && rival.listening(), "listening");
                })
                .thenExecute(() -> PerceptionLibrary.reportTeamEvent(
                        helper.getLevel(), TeamStimulusEvent.of(broadcaster.body, pig, lastKnown, 20f, 2f, 0.5f)))
                .thenWaitUntil(
                        () -> helper.assertTrue(mate.told(pig, AISenses.TEAM).size() == 1, "the mate is told"))
                .thenExecute(() -> {
                    AIStimulus told = mate.told(pig, AISenses.TEAM).getFirst();
                    helper.assertTrue(
                            told.stimulusLocation().equals(lastKnown)
                                    && told.strength() == 0.5f
                                    && told.age() >= 2f
                                    && told.age() < 2.4f,
                            "where, as strong and as old as told: " + told);
                    helper.assertTrue(
                            told.receiverLocation()
                                            .distanceTo(broadcaster
                                                    .body
                                                    .getBoundingBox()
                                                    .getCenter())
                                    < 0.01,
                            "from where the broadcaster stood: " + told.receiverLocation());
                    helper.assertTrue(farMate.told(pig, AISenses.TEAM).isEmpty(), "not past the range");
                    helper.assertTrue(rival.told(pig, AISenses.TEAM).isEmpty(), "not another team");
                })
                .thenSucceed();
    }

    /**
     * Asked where a pig standing will be, it is told a place level with it — not sunk by the gravity in a mob's
     * movement; asked through its controller where a pig walking east will be in two seconds, a place well east of it.
     */
    @GameTest(template = "nav_area", batch = "perception_prediction", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void foreseesWhereABodyWillBe(GameTestHelper helper) {
        deck(helper);
        Perceiver body = Perceiver.at(helper, 4, 16, EAST, TeamAgent.NO_TEAM, new PredictionSenseConfig());
        // pigs with their own physics, as a mob has: one standing, one pushed east every tick
        Pig still = helper.spawn(EntityType.PIG, new BlockPos(10, DECK + 1, 10));
        still.setSilent(true);
        Pig moving = helper.spawn(EntityType.PIG, new BlockPos(6, DECK + 1, 24));
        moving.setSilent(true);
        boolean[] pushing = {false};
        helper.onEachTick(() -> {
            if (pushing[0]) {
                moving.setDeltaMovement(0.3, moving.getDeltaMovement().y, 0);
            }
        });
        Vec3[] at = new Vec3[2];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        body.listening() && still.onGround() && moving.onGround(), "listening, the pigs standing"))
                .thenExecute(() -> pushing[0] = true)
                .thenIdle(5)
                .thenExecute(() -> {
                    PerceptionLibrary.requestPawnPredictionEvent(
                            helper.getLevel(), new PredictionEvent(body.body, still, 3f));
                    body.controller.requestControllerPredictionEvent(moving, 2f);
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(body.told(still, AISenses.PREDICTION).size() == 1, "told of the still pig");
                    helper.assertTrue(body.told(moving, AISenses.PREDICTION).size() == 1, "and of the moving one");
                    at[0] = still.getBoundingBox().getCenter();
                    at[1] = moving.getBoundingBox().getCenter();
                })
                .thenExecute(() -> {
                    AIStimulus foreseen = body.told(still, AISenses.PREDICTION).getFirst();
                    // ⚠️ the height above all: a mob's deltaMovement has next tick's gravity in it, and read as its
                    // velocity foresees a pig on the ground three seconds from now under it
                    helper.assertTrue(
                            Math.abs(foreseen.stimulusLocation().y - at[0].y) < 0.01 && foreseen.strength() == 1f,
                            "level with the still pig: " + foreseen + " vs " + at[0]);
                    AIStimulus ahead = body.told(moving, AISenses.PREDICTION).getFirst();
                    double lead = ahead.stimulusLocation().x - at[1].x;
                    helper.assertTrue(
                            lead > 4.0 && Math.abs(ahead.stimulusLocation().y - at[1].y) < 0.01,
                            "two seconds ahead of the moving pig, east, level: " + lead + " blocks, " + ahead);
                    pushing[0] = false;
                })
                .thenSucceed();
    }

    /**
     * A boat a player steers is moved between ticks by what the client sends, never in its own tick: asked where it
     * will be in two seconds, it is told a place ahead by the rider's last reported movement — not where it is.
     */
    @GameTest(template = "nav_area", batch = RIDDEN_BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void foreseesAMountWhereItsRiderSteersIt(GameTestHelper helper) {
        deck(helper);
        Perceiver body = Perceiver.at(helper, 4, 16, EAST, TeamAgent.NO_TEAM, new PredictionSenseConfig());
        Boat boat = helper.spawn(EntityType.BOAT, new BlockPos(10, DECK + 1, 16));
        @SuppressWarnings("removal")
        var rider = helper.makeMockServerPlayerInLevel();
        riddenPlayer = rider;
        Vec3[] at = new Vec3[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(body.listening(), "listening"))
                .thenExecute(() -> {
                    helper.assertTrue(
                            rider.startRiding(boat, true) && boat.getControllingPassenger() == rider,
                            "the player steers the boat");
                    rider.setKnownMovement(new Vec3(0.25, 0, 0));
                    body.controller.requestControllerPredictionEvent(boat, 2f);
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(body.told(boat, AISenses.PREDICTION).size() == 1, "told of the boat");
                    at[0] = boat.getBoundingBox().getCenter();
                })
                .thenExecute(() -> {
                    AIStimulus ahead = body.told(boat, AISenses.PREDICTION).getFirst();
                    double lead = ahead.stimulusLocation().x - at[0].x;
                    helper.assertTrue(
                            Math.abs(lead - 10.0) < 0.01, "ten blocks ahead — 0.25 a tick for two seconds: " + lead);
                })
                .thenSucceed();
    }

    private static final String RIDDEN_BATCH = "perception_prediction_ridden";

    @Nullable
    private static ServerPlayer riddenPlayer;

    /** ⚠️ The mock player out of the level, passed or failed — see {@link #removeMockPlayer}. */
    @AfterBatch(batch = RIDDEN_BATCH)
    public static void removeRider(ServerLevel level) {
        if (riddenPlayer != null) {
            riddenPlayer.stopRiding();
            level.getServer().getPlayerList().remove(riddenPlayer);
            riddenPlayer = null;
        }
    }

    // ---- memory ----

    /**
     * A noise remembered for half a second: told heard, then — the perception system aging every 0.3 s — told as no
     * longer sensed, expired, and not known any more; with forgetting on, forgotten.
     */
    @GameTest(template = "nav_area", batch = "perception_max_age", timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void aStimulusPastItsMaxAgeIsToldLostAndForgotten(GameTestHelper helper) {
        deck(helper);
        HearingSenseConfig brief = hearing(30, true);
        brief.maxAge = 0.5f;
        Perceiver ears = Perceiver.at(helper, 4, 16, EAST, TeamAgent.NO_TEAM, brief);
        Pig maker = pig(helper, 10, 16);
        forgetStale().set(true);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(ears.listening(), "listening"))
                .thenExecute(() ->
                        PerceptionLibrary.reportNoiseEvent(helper.getLevel(), maker.position(), 1f, maker, 0f, ""))
                .thenWaitUntil(() ->
                        helper.assertTrue(ears.told(maker, AISenses.HEARING).size() == 1, "heard"))
                .thenWaitUntil(() ->
                        helper.assertTrue(ears.told(maker, AISenses.HEARING).size() == 2, "told again once it expired"))
                .thenExecute(() -> {
                    AIStimulus expired = ears.told(maker, AISenses.HEARING).get(1);
                    helper.assertTrue(
                            expired.expired() && !expired.successfullySensed(),
                            "expired, no longer sensed: " + expired);
                    helper.assertFalse(
                            ears.perception
                                    .getKnownPerceivedActors(AISenses.HEARING)
                                    .contains(maker),
                            "not known any more");
                    helper.assertTrue(ears.forgotten.contains(maker), "and forgotten");
                })
                .thenSucceed();
    }

    @AfterBatch(batch = "perception_max_age")
    public static void restoreForgetting(ServerLevel level) {
        forgetStale().set(false);
    }

    @SuppressWarnings("unchecked")
    private static ModConfigSpec.BooleanValue forgetStale() {
        return (ModConfigSpec.BooleanValue) ESServerConfig.SPEC.getValues().get("perception.forgetStaleActors");
    }

    // ---- the prefab's copy ----

    /** The configs on a prefab reach the body's copy of it: their kinds and their dials, and the team. */
    @GameTest(template = "nav_area", batch = "perception_configs_kept", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void theConfigsReachTheBodysCopy(GameTestHelper helper) {
        deck(helper);
        SightSenseConfig sight = sight(12, 14, 33, true);
        sight.maxAge = 4f;
        Perceiver body = Perceiver.at(helper, 8, 16, EAST, 7, sight, hearing(9, false));
        helper.startSequence()
                .thenExecute(() -> {
                    helper.assertTrue(body.perception.senseConfigs().size() == 2, "two configs");
                    SightSenseConfig kept = (SightSenseConfig) body.perception.senseConfig(AISenses.SIGHT);
                    helper.assertTrue(
                            kept != null
                                    && kept.sightRadius == 12f
                                    && kept.loseSightRadius == 14f
                                    && kept.peripheralVisionAngleDegrees == 33f
                                    && kept.maxAge == 4f
                                    && kept.detectNeutrals,
                            "the sight config's dials");
                    HearingSenseConfig hearing = (HearingSenseConfig) body.perception.senseConfig(AISenses.HEARING);
                    helper.assertTrue(
                            hearing != null && hearing.hearingRange == 9f && !hearing.detectNeutrals,
                            "the hearing config's");
                    helper.assertTrue(
                            body.controller.getTeam() == Perceiver.team(7)
                                    && body.perception.team() == Perceiver.team(7),
                            "team 7");
                    helper.assertTrue(
                            body.perception.isSenseEnabled(AISenses.SIGHT)
                                    && !body.perception.isSenseEnabled(AISenses.DAMAGE),
                            "sight on, no damage config");
                })
                .thenSucceed();
    }

    // ---- helpers ----

    private static SightSenseConfig sight(float radius, float lose, float halfAngle, boolean neutrals) {
        SightSenseConfig config = new SightSenseConfig();
        config.sightRadius = radius;
        config.loseSightRadius = lose;
        config.peripheralVisionAngleDegrees = halfAngle;
        config.detectNeutrals = neutrals;
        return config;
    }

    private static HearingSenseConfig hearing(float range, boolean neutrals) {
        HearingSenseConfig config = new HearingSenseConfig();
        config.hearingRange = range;
        config.detectNeutrals = neutrals;
        return config;
    }

    private static void deck(GameTestHelper helper) {
        fill(helper, 0, DECK, 0, 31, DECK, 31, STONE);
    }

    private static Pig pig(GameTestHelper helper, double x, double z) {
        Pig pig = helper.spawn(EntityType.PIG, new BlockPos((int) Math.floor(x), DECK + 1, (int) Math.floor(z)));
        pig.setNoAi(true);
        pig.setSilent(true);
        moveTo(helper, pig, x, z);
        return pig;
    }

    private static void moveTo(GameTestHelper helper, Entity entity, double x, double z) {
        Vec3 at = helper.absoluteVec(new Vec3(x + 0.5, DECK + 1, z + 0.5));
        entity.moveTo(at.x, at.y, at.z, entity.getYRot(), entity.getXRot());
    }

    private static void fill(GameTestHelper helper, int x0, int y0, int z0, int x1, int y1, int z1, BlockState state) {
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    helper.setBlock(new BlockPos(x, y, z), state);
                }
            }
        }
    }

    /** A body with an AI controller on {@code team} and an AI perception of {@code senses}, looking {@code yaw}. */
    private static final class Perceiver {

        /** Test team {@code n}: {@code team.test.<n>} — teams are tags, and these tests only tell them apart. */
        static com.lowdragmc.entitystudio.core.tags.GameplayTag team(int n) {
            return com.lowdragmc.entitystudio.core.tags.GameplayTag.of("team.test." + n);
        }

        final StudioLivingEntity body;
        final AIControllerComponent controller;
        final AIPerceptionComponent perception;
        final List<AIPerceptionComponent.TargetPerceptionUpdated> updates = new ArrayList<>();
        final List<Entity> forgotten = new ArrayList<>();

        private Perceiver(StudioLivingEntity body, AIControllerComponent controller, AIPerceptionComponent perception) {
            this.body = body;
            this.controller = controller;
            this.perception = perception;
            perception.onTargetPerceptionUpdated().add(updates::add);
            perception.onTargetPerceptionForgotten().add(gone -> forgotten.add(gone.actor()));
        }

        /** On test team {@code team} ({@link #team}). */
        static Perceiver at(GameTestHelper helper, double x, double z, float yaw, int team, AISenseConfig... senses) {
            return at(helper, x, z, yaw, team(team), senses);
        }

        static Perceiver at(
                GameTestHelper helper,
                double x,
                double z,
                float yaw,
                com.lowdragmc.entitystudio.core.tags.GameplayTag team,
                AISenseConfig... senses) {
            StudioLivingEntity body = helper.spawn(
                    ESEntities.STUDIO_LIVING.get(), new BlockPos((int) Math.floor(x), DECK + 1, (int) Math.floor(z)));
            Vec3 at = helper.absoluteVec(new Vec3(x + 0.5, DECK + 1, z + 0.5));
            body.moveTo(at.x, at.y, at.z, yaw, 0f);
            body.setYHeadRot(yaw);
            body.yHeadRotO = yaw;
            MoverPrefabs.giveBody(body, () -> {
                ESObject root = new ESObject("Perceiver");
                AIControllerComponent controller = new AIControllerComponent();
                controller.setTeam(team);
                root.addComponent(controller);
                AIPerceptionComponent perception = new AIPerceptionComponent();
                for (AISenseConfig sense : senses) {
                    perception.configureSense(sense);
                }
                root.addComponent(perception);
                return root;
            });
            AIControllerComponent controller = ESEntityRuntime.find(body, AIControllerComponent.class);
            AIPerceptionComponent perception = ESEntityRuntime.find(body, AIPerceptionComponent.class);
            helper.assertTrue(controller != null && perception != null, "the perceiver's tree built");
            return new Perceiver(body, controller, perception);
        }

        boolean sees(@Nullable Entity target) {
            return target != null
                    && perception.getCurrentlyPerceivedActors(AISenses.SIGHT).contains(target);
        }

        /** Whether its level's perception has it as a listener — a noise reported before is heard by nobody. */
        boolean listening() {
            var system = PerceptionSystem.existing(body.level());
            return system != null && system.listener(perception) != null;
        }

        /** What it was told of {@code target} by {@code sense}, in order. */
        List<AIStimulus> told(Entity target, String sense) {
            List<AIStimulus> of = new ArrayList<>();
            for (AIPerceptionComponent.TargetPerceptionUpdated update : updates) {
                if (update.actor() == target && update.stimulus().sense().equals(sense)) {
                    of.add(update.stimulus());
                }
            }
            return of;
        }
    }
}
