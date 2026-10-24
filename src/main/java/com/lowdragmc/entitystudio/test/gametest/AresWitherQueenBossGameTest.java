package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilityTrigger;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.gui.editor.example.AresMoves;
import com.lowdragmc.entitystudio.gui.editor.example.AresWitherQueenBoss;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemLibrary;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitDelayTask;
import com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent;
import com.lowdragmc.entitystudio.runtime.ai.perception.AIPerceptionComponent;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.entitystudio.runtime.combat.BossBarComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.navigation.PathFollowingComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponent;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.AfterBatch;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * <b>The Wither Queen boss's brain</b> ({@link AresWitherQueenBoss}, doc 52 §4.18.8, §4.19.10) as the example builds it —
 * her tree with its three phases, her graph-written nodes, her senses and her bar — on a body with no model. Her moves are
 * stood in for by abilities carrying their tags and holding {@code state.ares.acting} a quarter of a second (the first
 * three light stages opening the next one's window a tenth in, her entrance a second and a half, her turn to phase two
 * half a second and cutting her moves as hers does, her ultimate started by its event as hers is), and she has no path
 * following: walking up fails at once and she picks again where the test stood her, so the distance she picks at is the
 * test's.
 *
 * <p>The players are players in survival — Minecraft's mock player says it is in creative whatever it plays, and she
 * passes those over as Minecraft's mobs do — and each test is a batch of its own, so that no boss sees another's player.
 */
@GameTestHolder(EntityStudio.MODID)
public final class AresWitherQueenBossGameTest {

    private AresWitherQueenBossGameTest() {
    }

    /** Where she stands on the deck, facing south (+z) down it: the players are stood straight ahead of her. */
    private static final int X = 16;
    private static final int Z = 3;
    private static final int DECK = 8;
    private static final String TREE_REF = "estest:ares_boss/brain";
    private static final String NODE_REF = "estest:ares_boss/";
    private static final String STAND_IN = "estest:ares_boss_";
    /** How long a stand-in move holds her, seconds; when a light stage's window opens; how long her entrance is. */
    private static final float MOVE_SECONDS = 0.25f;
    private static final float WINDOW_OPENS = 0.1f;
    private static final float INTRO_SECONDS = 1.5f;
    private static final String INTRO = "Intro";
    /** Her turn to phase two, stood in for: as long as a second move. */
    private static final float RISE_SECONDS = 0.5f;
    private static final String RISE = AresWitherQueenBoss.RISE;
    /** The window each of the first three light stages opens on the next. */
    private static final Map<String, String> WINDOWS = Map.of("Light1", AresMoves.CHAIN_1, "Light2", AresMoves.CHAIN_2,
            "Light3", AresMoves.CHAIN_3);
    private static final List<String> MOVES = List.of("Light1", "Light2", "Light3", "Light4B", "Heavy", "SkillA",
            AresWitherQueenBoss.SKILL_B, "SkillC", "Dash", "Scythe", "BigLaser");
    /** What a pick starts — the rest of a light chain is the chain's own doing. */
    private static final Set<String> PICKED = Set.of("Light1", "Heavy", "SkillA", AresWitherQueenBoss.SKILL_B, "SkillC",
            "Dash", "Scythe", "BigLaser");
    /** Her moves for near, and for further off. */
    private static final Set<String> NEAR = Set.of("Light1", "Heavy", "SkillA", "SkillC");
    private static final Set<String> FAR = Set.of("Dash", "Scythe", "BigLaser");

    /** The players this class put in the level — out again after their batch, passed or failed. */
    private static final List<ServerPlayer> PLAYERS = new ArrayList<>();

    // ---- waking ----

    private static final String WAKES = "ares_boss_wakes";

    /**
     * ⭐ <b>Asleep until she sees a player near, then up with her bar and her eyes on them</b>: twenty blocks straight ahead
     * — in her cone, past what she notices — she sleeps on, knows of nobody, her bar hidden, nothing started; ten blocks
     * ahead she wakes, her entrance first, her bar up, her focus on them.
     */
    @GameTest(template = "nav_area", batch = WAKES, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void sheSleepsUntilSheSeesAPlayerNearThenRisesWithHerBarAndHerEyesOnThem(GameTestHelper helper) {
        Boss boss = boss(helper);
        ServerPlayer player = player(helper, 20);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(boss.in(AresWitherQueenBoss.DORMANT), "asleep: " + boss.states()))
                .thenIdle(40)
                .thenExecute(() -> {
                    helper.assertTrue(boss.in(AresWitherQueenBoss.DORMANT) && !boss.bar.isVisible(),
                            "twenty blocks ahead, past what she notices: asleep, her bar hidden — " + boss.states());
                    helper.assertTrue(!boss.perception.getKnownPerceivedActors("").contains(player),
                            "and she knows of nobody: " + boss.perception.getKnownPerceivedActors(""));
                    helper.assertTrue(boss.started.isEmpty(), "nothing started: " + boss.started);
                    standAhead(helper, player, 10);
                })
                .thenWaitUntil(() -> helper.assertTrue(boss.in(AresWitherQueenBoss.FIGHT),
                        "⭐ ten blocks ahead: awake — " + boss.states()))
                .thenExecute(() -> helper.assertTrue(boss.in(AresWitherQueenBoss.INTRO_STATE)
                        && boss.started.equals(List.of(INTRO)), "her entrance first: " + boss.states() + ", "
                        + boss.started))
                // shown: whose screens it is on is the bar's audience (BossBarGameTest), and a mock player is sent a body
                // only once it acknowledges its chunks, as a client does
                .thenWaitUntil(() -> helper.assertTrue(boss.bar.isVisible(), "⭐ her bar up"))
                .thenWaitUntil(() -> helper.assertTrue(boss.controller.getFocusActor() == player,
                        "⭐ her eyes on the player: " + boss.controller.getFocusActor()))
                .thenSucceed();
    }

    @AfterBatch(batch = WAKES)
    public static void afterWakes(ServerLevel level) {
        leave(level);
    }

    private static final String STRUCK = "ares_boss_struck";

    /** ⭐ <b>A blow from far off wakes her</b>: a player twenty-five blocks ahead, unseen, strikes her — she rises, on them. */
    @GameTest(template = "nav_area", batch = STRUCK, timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void aBlowFromFarOffWakesHer(GameTestHelper helper) {
        Boss boss = boss(helper);
        ServerPlayer player = player(helper, 25);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(boss.in(AresWitherQueenBoss.DORMANT), "asleep: " + boss.states()))
                .thenIdle(20)
                .thenExecute(() -> {
                    helper.assertTrue(boss.in(AresWitherQueenBoss.DORMANT), "unseen, asleep: " + boss.states());
                    boss.body.hurt(helper.getLevel().damageSources().playerAttack(player), 1f);
                })
                .thenWaitUntil(() -> helper.assertTrue(boss.in(AresWitherQueenBoss.FIGHT),
                        "⭐ struck: awake — " + boss.states()))
                .thenWaitUntil(() -> helper.assertTrue(boss.controller.getFocusActor() == player,
                        "and on the one that struck her: " + boss.controller.getFocusActor()))
                .thenSucceed();
    }

    @AfterBatch(batch = STRUCK)
    public static void afterStruck(ServerLevel level) {
        leave(level);
    }

    // ---- picking ----

    private static final String NEAR_BATCH = "ares_boss_near";

    /**
     * ⭐ <b>Near, her near moves — and a move cooling down is passed over until it cools</b>: two blocks off, twenty picks
     * with skills A and C cooling are never a far move, never skill B's heal (she is unhurt), never A or C; cooled, A or C
     * comes. And every light chain runs its four stages in order, each as the one before opens its window.
     */
    @GameTest(template = "nav_area", batch = NEAR_BATCH, timeoutTicks = 900)
    @PrefixGameTestTemplate(false)
    public static void nearSheUsesHerNearMovesPassingOverOnesCoolingDown(GameTestHelper helper) {
        Boss boss = boss(helper);
        GameplayTag skillA = GameplayTag.of("cooldown.ares.skilla");
        GameplayTag skillC = GameplayTag.of("cooldown.ares.skillc");
        boss.abilities.addLooseTag(skillA);
        boss.abilities.addLooseTag(skillC);
        player(helper, 2);
        int[] cooled = new int[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(boss.picks().size() >= 20, "twenty picks: " + boss.picks()))
                .thenExecute(() -> {
                    List<String> picks = boss.picks();
                    helper.assertTrue(picks.stream().noneMatch(FAR::contains),
                            "⭐ two blocks off, never a far move: " + picks);
                    helper.assertTrue(!picks.contains(AresWitherQueenBoss.SKILL_B), "unhurt, never her heal: " + picks);
                    helper.assertTrue(!picks.contains("SkillA") && !picks.contains("SkillC"),
                            "⭐ cooling down, never skill A or C: " + picks);
                    helper.assertTrue(picks.stream().filter(NEAR::contains).distinct().count() >= 2,
                            "and her near moves, more than one of them: " + picks);
                    cooled[0] = picks.size();
                    boss.abilities.removeLooseTag(skillA);
                    boss.abilities.removeLooseTag(skillC);
                })
                .thenWaitUntil(() -> {
                    List<String> since = boss.picks().subList(cooled[0], boss.picks().size());
                    helper.assertTrue(since.contains("SkillA") || since.contains("SkillC"),
                            "⭐ cooled, skill A or C comes: " + since);
                })
                .thenExecute(() -> {
                    int chains = 0;
                    for (int i = 0; i < boss.started.size(); i++) {
                        if (!boss.started.get(i).equals("Light1") || i + 3 >= boss.started.size()) {
                            continue;
                        }
                        List<String> next = boss.started.subList(i, i + 4);
                        helper.assertTrue(next.equals(List.of("Light1", "Light2", "Light3", "Light4B")),
                                "⭐ a light chain runs its stages in order: " + boss.started);
                        for (int stage = 1; stage < 4; stage++) {
                            long gap = boss.ticks.get(i + stage) - boss.ticks.get(i + stage - 1);
                            helper.assertTrue(gap >= 2, "⭐ each stage as the one before opens its window, not with it: "
                                    + next + " at " + boss.ticks.subList(i, i + 4));
                        }
                        chains++;
                    }
                    helper.assertTrue(chains > 0, "a light chain among her picks: " + boss.started);
                })
                .thenSucceed();
    }

    @AfterBatch(batch = NEAR_BATCH)
    public static void afterNear(ServerLevel level) {
        leave(level);
    }

    private static final String FAR_BATCH = "ares_boss_far";

    /**
     * ⭐ <b>Further off, her far moves — and her heal once she is hurt</b>: twelve blocks off, picks are only the scythe and
     * the big laser (the dash's reach ends at twelve); with those two cooling there is nothing for her to do, not even her
     * heal, unhurt; at half her health, her heal comes.
     */
    @GameTest(template = "nav_area", batch = FAR_BATCH, timeoutTicks = 900)
    @PrefixGameTestTemplate(false)
    public static void furtherOffSheUsesHerFarMovesAndHurtHerHeal(GameTestHelper helper) {
        Boss boss = boss(helper);
        player(helper, 12);
        int[] idle = new int[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(boss.picks().size() >= 12, "twelve picks: " + boss.picks()))
                .thenExecute(() -> {
                    List<String> picks = boss.picks();
                    helper.assertTrue(picks.stream().allMatch(move -> move.equals("Scythe") || move.equals("BigLaser")),
                            "⭐ twelve blocks off, only the scythe and the big laser: " + picks);
                    helper.assertTrue(picks.contains("BigLaser"), "the big laser among them: " + picks);
                    boss.abilities.addLooseTag(GameplayTag.of("cooldown.ares.scythe"));
                    boss.abilities.addLooseTag(GameplayTag.of("cooldown.ares.biglaser"));
                })
                // the one under way played out
                .thenIdle(10)
                .thenExecute(() -> idle[0] = boss.picks().size())
                .thenIdle(40)
                .thenExecute(() -> {
                    helper.assertTrue(boss.picks().size() == idle[0], "⭐ both cooling, unhurt: nothing to do — "
                            + boss.picks().subList(idle[0], boss.picks().size()));
                    boss.body.setHealth(boss.body.getMaxHealth() / 2f);
                })
                .thenWaitUntil(() -> helper.assertTrue(boss.picks().subList(idle[0], boss.picks().size())
                        .contains(AresWitherQueenBoss.SKILL_B), "⭐ at half her health, her heal: "
                        + boss.picks().subList(idle[0], boss.picks().size())))
                .thenSucceed();
    }

    @AfterBatch(batch = FAR_BATCH)
    public static void afterFar(ServerLevel level) {
        leave(level);
    }

    // ---- the phases ----

    private static final String PHASES = "ares_boss_phases";

    /**
     * ⭐ <b>At three fifths of her health she breaks off and turns to phase two, once; below a quarter she is berserk, her
     * ultimate at the target</b> (doc 52 §4.19.10): four blocks off, the moves that would crowd it out cooling, phase one's
     * picks are never her ultimate; struck to 55% in the middle of a move, she turns at once — the move cut, her turn the
     * next thing started — and is then in phase two, her turn made once however long she fights there, its picks never her
     * ultimate either; struck to a fifth, from her next move she is berserk, and her ultimate comes, sent to the player's
     * feet — and a move of hers after it: she fights on.
     */
    @GameTest(template = "nav_area", batch = PHASES, timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void sheTurnsOnceBreakingOffAndBelowAQuarterHerUltimateComesAtTheTarget(GameTestHelper helper) {
        Boss boss = boss(helper);
        // what would crowd her ultimate out at four blocks, cooling: a berserk phase one or two would show it at once
        for (String move : List.of("skilla", "skillc", "scythe", "skillb")) {
            boss.abilities.addLooseTag(GameplayTag.of(AresMoves.COOLDOWN + "." + move));
        }
        ServerPlayer player = player(helper, 4);
        int[] mark = new int[2];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(boss.in(AresWitherQueenBoss.PHASE_ONE) && boss.picks().size() >= 6,
                        "phase one, six picks: " + boss.states() + " " + boss.picks()))
                .thenWaitUntil(() -> helper.assertTrue(boss.in(AresWitherQueenBoss.PHASE_ONE)
                        && boss.abilities.hasTag(GameplayTag.of(AresMoves.ACTING))
                        && PICKED.contains(boss.started.getLast()), "in the middle of a move: " + boss.started))
                .thenExecute(() -> {
                    helper.assertTrue(!boss.started.contains(AresWitherQueenBoss.ULTIMATE) && !boss.started.contains(RISE),
                            "⭐ phase one: never her ultimate, not turned yet — " + boss.started);
                    mark[0] = boss.started.size();
                    mark[1] = boss.cut.size();
                    boss.body.setHealth(boss.body.getMaxHealth() * 0.55f);
                })
                .thenWaitUntil(() -> helper.assertTrue(boss.in(AresWitherQueenBoss.RISE_STATE), "turning: " + boss.states()))
                .thenExecute(() -> {
                    helper.assertTrue(boss.started.subList(mark[0], boss.started.size()).equals(List.of(RISE)),
                            "⭐ her turn the next thing started: " + boss.started.subList(mark[0], boss.started.size()));
                    helper.assertTrue(boss.cut.size() > mark[1], "⭐ and the move she was in, cut: " + boss.cut);
                })
                .thenWaitUntil(() -> helper.assertTrue(boss.in(AresWitherQueenBoss.PHASE_TWO)
                                && boss.abilities.hasTag(GameplayTag.of(AresWitherQueenBoss.PHASE_TWO_TAG)),
                        "phase two, turned: " + boss.states()))
                .thenExecute(() -> mark[0] = boss.started.size())
                .thenWaitUntil(() -> helper.assertTrue(boss.started.subList(mark[0], boss.started.size()).stream()
                        .filter(PICKED::contains).count() >= 8, "eight picks in phase two: " + boss.started))
                .thenExecute(() -> {
                    List<String> since = boss.started.subList(mark[0], boss.started.size());
                    helper.assertTrue(!since.contains(AresWitherQueenBoss.ULTIMATE), "⭐ phase two: never her ultimate — "
                            + since);
                    helper.assertTrue(boss.started.stream().filter(RISE::equals).count() == 1,
                            "⭐ her turn made once: " + boss.started);
                    mark[0] = boss.started.size();
                    boss.body.setHealth(boss.body.getMaxHealth() * 0.2f);
                })
                .thenWaitUntil(() -> helper.assertTrue(boss.started.subList(mark[0], boss.started.size())
                        .contains(AresWitherQueenBoss.ULTIMATE), "⭐ berserk: her ultimate comes — "
                        + boss.started.subList(mark[0], boss.started.size())))
                .thenExecute(() -> {
                    Vector3f at = boss.aimedAt.getLast();
                    // ⚠️ as her script reads a position — a float vector: a GameTest stands some twelve million blocks
                    // out, where a float is good to a block
                    Vector3f feet = new Vector3f((float) player.getX(), (float) player.getY(), (float) player.getZ());
                    helper.assertTrue(at.distance(feet) < 0.1f, "⭐ sent to the player's feet: " + at + ", the player at "
                            + feet);
                    helper.assertTrue(boss.started.stream().filter(RISE::equals).count() == 1,
                            "and no second turn: " + boss.started);
                })
                .thenWaitUntil(() -> {
                    List<String> after = boss.started.subList(boss.started.lastIndexOf(AresWitherQueenBoss.ULTIMATE) + 1,
                            boss.started.size());
                    helper.assertTrue(after.stream().anyMatch(PICKED::contains), "⭐ and fights on after it: " + after);
                })
                .thenSucceed();
    }

    @AfterBatch(batch = PHASES)
    public static void afterPhases(ServerLevel level) {
        leave(level);
    }

    private static final String WAKES_LOW = "ares_boss_wakes_low";

    /**
     * ⭐ <b>Woken below three fifths before ever turning, she turns first</b>: risen, not turned, at half her health — struck
     * asleep by something she does not fight on — a player walking up wakes her into her turn, the first thing she starts,
     * nothing cut, and then phase two: her turn comes before phase two in the fight's order, and phase one is not hers
     * below three fifths.
     */
    @GameTest(template = "nav_area", batch = WAKES_LOW, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void wokenLowBeforeTurningSheTurnsFirst(GameTestHelper helper) {
        Boss boss = boss(helper);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(boss.in(AresWitherQueenBoss.DORMANT), "asleep: " + boss.states()))
                .thenExecute(() -> {
                    boss.abilities.addLooseTag(GameplayTag.of(AresWitherQueenBoss.RISEN));
                    boss.body.setHealth(boss.body.getMaxHealth() * 0.5f);
                    player(helper, 4);
                })
                .thenWaitUntil(() -> helper.assertTrue(!boss.started.isEmpty(), "awake: " + boss.states()))
                .thenExecute(() -> helper.assertTrue(boss.started.getFirst().equals(RISE) && boss.cut.isEmpty(),
                        "⭐ her turn first, nothing cut: " + boss.started + ", cut " + boss.cut))
                .thenWaitUntil(() -> helper.assertTrue(boss.in(AresWitherQueenBoss.PHASE_TWO), "then phase two: "
                        + boss.states()))
                .thenSucceed();
    }

    @AfterBatch(batch = WAKES_LOW)
    public static void afterWakesLow(ServerLevel level) {
        leave(level);
    }

    private static final String ULTIMATE_GATES = "ares_boss_ultimate_gates";

    /**
     * ⭐ <b>Berserk, her ultimate waits for its cooldown and its reach</b>: in phase three with her other cooling moves
     * cooling — walking up failing at once, so she picks again every tick — her ultimate does not come while it cools, nor
     * at twenty blocks (past the sixteen it reaches); cooled and eight blocks off, it does.
     */
    @GameTest(template = "nav_area", batch = ULTIMATE_GATES, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void berserkHerUltimateWaitsForItsCooldownAndItsReach(GameTestHelper helper) {
        Boss boss = boss(helper);
        GameplayTag cooling = GameplayTag.of(AresMoves.COOLDOWN + ".ultimate");
        ServerPlayer[] player = new ServerPlayer[1];
        int[] mark = new int[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(boss.in(AresWitherQueenBoss.DORMANT), "asleep: " + boss.states()))
                .thenExecute(() -> {
                    boss.abilities.addLooseTag(GameplayTag.of(AresWitherQueenBoss.RISEN));
                    boss.abilities.addLooseTag(GameplayTag.of(AresWitherQueenBoss.PHASE_TWO_TAG));
                    for (String move : List.of("skilla", "skillc", "scythe", "biglaser", "skillb")) {
                        boss.abilities.addLooseTag(GameplayTag.of(AresMoves.COOLDOWN + "." + move));
                    }
                    boss.abilities.addLooseTag(cooling);
                    boss.body.setHealth(boss.body.getMaxHealth() * 0.2f);
                    player[0] = player(helper, 10);
                })
                .thenWaitUntil(() -> helper.assertTrue(boss.in(AresWitherQueenBoss.PHASE_THREE), "berserk: "
                        + boss.states()))
                .thenIdle(20)
                .thenExecute(() -> {
                    helper.assertTrue(!boss.started.contains(AresWitherQueenBoss.ULTIMATE),
                            "⭐ cooling: no ultimate — " + boss.started);
                    standAhead(helper, player[0], 20);
                    boss.abilities.removeLooseTag(cooling);
                    mark[0] = boss.started.size();
                })
                .thenIdle(40)
                .thenExecute(() -> {
                    helper.assertTrue(!boss.started.subList(mark[0], boss.started.size())
                            .contains(AresWitherQueenBoss.ULTIMATE), "⭐ twenty blocks off, past its reach: no ultimate — "
                            + boss.started.subList(mark[0], boss.started.size()));
                    standAhead(helper, player[0], 8);
                })
                .thenWaitUntil(() -> helper.assertTrue(boss.started.subList(mark[0], boss.started.size())
                        .contains(AresWitherQueenBoss.ULTIMATE), "⭐ cooled and eight blocks off: it comes"))
                .thenSucceed();
    }

    @AfterBatch(batch = ULTIMATE_GATES)
    public static void afterUltimateGates(ServerLevel level) {
        leave(level);
    }

    private static final String WAKES_TURNED = "ares_boss_wakes_turned";

    /**
     * ⭐ <b>Woken in phase two, she does not turn again</b>: risen and turned before (their tags held), at half her health, a
     * player walking up wakes her straight into phase two — her entrance not made again, no turn, no summons.
     */
    @GameTest(template = "nav_area", batch = WAKES_TURNED, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void wokenInPhaseTwoSheDoesNotTurnAgain(GameTestHelper helper) {
        Boss boss = boss(helper);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(boss.in(AresWitherQueenBoss.DORMANT), "asleep: " + boss.states()))
                .thenExecute(() -> {
                    boss.abilities.addLooseTag(GameplayTag.of(AresWitherQueenBoss.RISEN));
                    boss.abilities.addLooseTag(GameplayTag.of(AresWitherQueenBoss.PHASE_TWO_TAG));
                    boss.body.setHealth(boss.body.getMaxHealth() * 0.5f);
                    player(helper, 4);
                })
                .thenWaitUntil(() -> helper.assertTrue(boss.in(AresWitherQueenBoss.PHASE_TWO) && boss.picks().size() >= 4,
                        "awake in phase two, four picks: " + boss.states() + " " + boss.picks()))
                .thenExecute(() -> helper.assertTrue(!boss.started.contains(RISE) && !boss.started.contains(INTRO),
                        "⭐ no entrance, no turn: " + boss.started))
                .thenSucceed();
    }

    @AfterBatch(batch = WAKES_TURNED)
    public static void afterWakesTurned(ServerLevel level) {
        leave(level);
    }

    private static final String WALKS = "ares_boss_walks";

    /**
     * ⭐ <b>A long walk up is given up for berserk</b>: in phase two, her path following on, a player twenty-four blocks off
     * and every move that reaches that far cooling, she walks up; struck to a fifth on the way, she is berserk at once,
     * long before she gets there — her turn, which waits for her next move, not waiting for the walk.
     */
    @GameTest(template = "nav_area", batch = WALKS, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aLongWalkUpIsGivenUpForBerserk(GameTestHelper helper) {
        Boss boss = boss(helper, true);
        ServerPlayer[] player = new ServerPlayer[1];
        Vec3[] walkedFrom = new Vec3[1];
        long[] struck = new long[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(boss.in(AresWitherQueenBoss.DORMANT), "asleep: " + boss.states()))
                .thenExecute(() -> {
                    boss.abilities.addLooseTag(GameplayTag.of(AresWitherQueenBoss.RISEN));
                    boss.abilities.addLooseTag(GameplayTag.of(AresWitherQueenBoss.PHASE_TWO_TAG));
                    for (String move : List.of("scythe", "biglaser", "skillb")) {
                        boss.abilities.addLooseTag(GameplayTag.of(AresMoves.COOLDOWN + "." + move));
                    }
                    boss.body.setHealth(boss.body.getMaxHealth() * 0.5f);
                    player[0] = player(helper, 10);
                })
                .thenWaitUntil(() -> helper.assertTrue(boss.in(AresWitherQueenBoss.PHASE_TWO), "awake in phase two: "
                        + boss.states()))
                .thenExecute(() -> {
                    standAhead(helper, player[0], 24);
                    walkedFrom[0] = boss.body.position();
                })
                .thenWaitUntil(() -> helper.assertTrue(boss.in(AresWitherQueenBoss.APPROACH)
                                && boss.body.position().distanceTo(walkedFrom[0]) > 3.0,
                        "walking up, three blocks of it: " + boss.states() + " " + boss.body.position()))
                .thenExecute(() -> {
                    struck[0] = helper.getTick();
                    boss.body.setHealth(boss.body.getMaxHealth() * 0.2f);
                })
                .thenWaitUntil(() -> helper.assertTrue(boss.in(AresWitherQueenBoss.PHASE_THREE),
                        "berserk: " + boss.states()))
                .thenExecute(() -> {
                    long after = helper.getTick() - struck[0];
                    double apart = boss.body.distanceTo(player[0]);
                    helper.assertTrue(after <= 10, "⭐ berserk at once: " + after + " ticks");
                    helper.assertTrue(apart > 6.0, "⭐ and long before she got there: " + apart + " blocks apart");
                })
                .thenSucceed();
    }

    @AfterBatch(batch = WALKS)
    public static void afterWalks(ServerLevel level) {
        leave(level);
    }

    // ---- back to sleep ----

    private static final String PLAYED_OUT = "ares_boss_played_out";

    /**
     * ⭐ <b>Her entrance is played out, and then, nobody left, she sleeps again — and makes it once</b>: the player gone to
     * creative as she rises, she rises all the same — the whole of it — then goes back to sleep, her bar hidden and her
     * eyes off them; the player back in survival, she wakes straight into the fight.
     */
    @GameTest(template = "nav_area", batch = PLAYED_OUT, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void herEntranceIsPlayedOutOnceAndWithNobodyLeftSheSleeps(GameTestHelper helper) {
        Boss boss = boss(helper);
        ServerPlayer player = player(helper, 8);
        long[] rose = new long[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(boss.in(AresWitherQueenBoss.INTRO_STATE),
                        "rising: " + boss.states()))
                .thenExecute(() -> {
                    rose[0] = boss.ticks.get(boss.started.indexOf(INTRO));
                    player.setGameMode(GameType.CREATIVE);
                })
                .thenIdle(10)
                .thenExecute(() -> helper.assertTrue(boss.in(AresWitherQueenBoss.INTRO_STATE) && boss.bar.isVisible(),
                        "⭐ nobody left, still rising: " + boss.states()))
                .thenWaitUntil(() -> helper.assertTrue(boss.in(AresWitherQueenBoss.DORMANT),
                        "then asleep again: " + boss.states()))
                .thenExecute(() -> {
                    long risen = helper.getTick() - rose[0];
                    helper.assertTrue(risen >= INTRO_SECONDS * 20 - 2, "⭐ after the whole of her entrance: "
                            + risen + " ticks");
                    helper.assertTrue(!boss.bar.isVisible(), "⭐ her bar hidden");
                    helper.assertTrue(boss.controller.getFocusActor() == null,
                            "her eyes off them: " + boss.controller.getFocusActor());
                    helper.assertTrue(boss.picks().isEmpty(), "and never a move: " + boss.picks());
                    player.setGameMode(GameType.SURVIVAL);
                })
                .thenWaitUntil(() -> helper.assertTrue(boss.in(AresWitherQueenBoss.PHASE_ONE),
                        "the player back: fighting — " + boss.states()))
                .thenExecute(() -> helper.assertTrue(boss.started.stream().filter(INTRO::equals).count() == 1,
                        "⭐ straight into the fight, her entrance made once: " + boss.started))
                .thenSucceed();
    }

    @AfterBatch(batch = PLAYED_OUT)
    public static void afterPlayedOut(ServerLevel level) {
        leave(level);
    }

    private static final String FORGETS = "ares_boss_forgets";

    /**
     * ⭐ <b>She forgets a player she no longer senses, and sleeps</b>: fighting, the player gone far out of her sight and
     * hearing, she fights on what she remembers for a while — and {@link AresWitherQueenBoss#FORGETS_AFTER} seconds on,
     * knowing of nobody, sleeps.
     */
    @GameTest(template = "nav_area", batch = FORGETS, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void sheForgetsAPlayerSheNoLongerSensesAndSleeps(GameTestHelper helper) {
        Boss boss = boss(helper);
        ServerPlayer player = player(helper, 8);
        long[] gone = new long[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(boss.in(AresWitherQueenBoss.PHASE_ONE), "fighting: " + boss.states()))
                .thenExecute(() -> {
                    player.teleportTo(helper.getLevel(), player.getX(), player.getY() + 300, player.getZ(), 0f, 0f);
                    helper.getLevel().getChunkSource().move(player);
                    gone[0] = helper.getTick();
                })
                .thenIdle(100)
                .thenExecute(() -> helper.assertTrue(boss.in(AresWitherQueenBoss.FIGHT),
                        "five seconds on, still fighting on what she remembers: " + boss.states()))
                .thenWaitUntil(() -> helper.assertTrue(boss.in(AresWitherQueenBoss.DORMANT), "asleep: " + boss.states()))
                .thenExecute(() -> {
                    long after = helper.getTick() - gone[0];
                    helper.assertTrue(after >= AresWitherQueenBoss.FORGETS_AFTER * 20 - 10,
                            "⭐ asleep once she has forgotten them: " + after + " ticks");
                    helper.assertTrue(!boss.bar.isVisible(), "her bar hidden");
                })
                .thenSucceed();
    }

    @AfterBatch(batch = FORGETS)
    public static void afterForgets(ServerLevel level) {
        leave(level);
    }

    private static final String DIES_ASLEEP = "ares_boss_dies_asleep";

    /**
     * ⭐ <b>Dying asleep, her bar stays hidden</b>: her tree stops with her and its states end — sleep's too, which must not
     * bring the bar up as it goes.
     */
    @GameTest(template = "nav_area", batch = DIES_ASLEEP, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void dyingAsleepHerBarStaysHidden(GameTestHelper helper) {
        Boss boss = boss(helper);
        boolean[] stopped = new boolean[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(boss.in(AresWitherQueenBoss.DORMANT), "asleep: " + boss.states()))
                .thenExecute(() -> boss.body.hurt(helper.getLevel().damageSources().generic(), 1000f))
                .thenExecuteFor(15, () -> {
                    helper.assertTrue(!boss.bar.isVisible(), "⭐ dead, her bar still hidden: " + boss.states());
                    stopped[0] |= boss.states().isEmpty();
                })
                .thenExecute(() -> helper.assertTrue(stopped[0], "her tree stopped with her"))
                .thenSucceed();
    }

    @AfterBatch(batch = DIES_ASLEEP)
    public static void afterDiesAsleep(ServerLevel level) {
        leave(level);
    }

    // ---- her ----

    /**
     * The boss under test; every move she started — in order, with the tick each started on; every one cut short, by name;
     * and where each ultimate of hers was sent to, its event's end point.
     */
    private record Boss(StudioLivingEntity body, AbilitySystemComponent abilities, StateTreeComponent tree,
                        BossBarComponent bar, AIControllerComponent controller, AIPerceptionComponent perception,
                        List<String> started, List<Long> ticks, List<String> cut, List<Vector3f> aimedAt) {

        List<String> states() {
            return tree.getActiveStateNames();
        }

        boolean in(String state) {
            return states().contains(state);
        }

        /** The moves a pick started, in order — her entrance and the rest of a light chain left out. */
        List<String> picks() {
            return started.stream().filter(PICKED::contains).toList();
        }
    }

    /**
     * Her, on a deck, at ({@link #X}, {@link #Z}) facing south: the example's brain on an ability system with her moves
     * stood in for, and a mover — but no path following, so that walking up fails and she picks again where she stands.
     */
    private static Boss boss(GameTestHelper helper) {
        return boss(helper, false);
    }

    /** The same — and with {@code walks}, her path following kept: walking up takes her somewhere. */
    private static Boss boss(GameTestHelper helper, boolean walks) {
        for (int x = 0; x < 32; x++) {
            for (int z = 0; z < 32; z++) {
                helper.setBlock(new BlockPos(x, DECK, z), Blocks.STONE.defaultBlockState());
            }
        }
        StudioLivingEntity body = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(X, DECK + 1, Z));
        Vec3 at = helper.absoluteVec(new Vec3(X + 0.5, DECK + 1, Z + 0.5));
        body.moveTo(at.x, at.y, at.z, 0f, 0f);
        body.setYBodyRot(0f);
        body.setYHeadRot(0f);
        StateTreeLogWatch.watch(helper, body);
        PrefabInstance instance = MoverPrefabs.giveBody(body, ESMountFlags.CONTROL_ONLY, library(), () -> {
            ESObject root = new ESObject("Boss");
            root.addComponent(new AbilitySystemComponent());
            root.addComponent(new CharacterMovementComponent());
            AresWitherQueenBoss.addBrain(root, TREE_REF);
            if (!walks) {
                root.removeComponent(root.getComponent(PathFollowingComponent.class));
            }
            return root;
        });
        helper.assertTrue(instance != null, "her prefab built");
        AbilitySystemComponent abilities = ESEntityRuntime.find(body, AbilitySystemComponent.class);
        StateTreeComponent tree = ESEntityRuntime.find(body, StateTreeComponent.class);
        BossBarComponent bar = ESEntityRuntime.find(body, BossBarComponent.class);
        AIControllerComponent controller = ESEntityRuntime.find(body, AIControllerComponent.class);
        AIPerceptionComponent perception = ESEntityRuntime.find(body, AIPerceptionComponent.class);
        helper.assertTrue(abilities != null && tree != null && bar != null && controller != null && perception != null,
                "her ability system, tree, bar, controller and senses");
        // defined as each test starts: other tests clear the Java abilities between batches (resetForTests)
        standIns().forEach(def -> abilities.grantAbility(def, 1));
        List<String> started = new ArrayList<>();
        List<Long> ticks = new ArrayList<>();
        List<String> cut = new ArrayList<>();
        List<Vector3f> aimedAt = new ArrayList<>();
        abilities.onAbilityActivated(run -> {
            started.add(nameOf(run.spec().def().id()));
            ticks.add(helper.getTick());
            if (run.event() != null && AbilitySystemLibrary.targetDataHasEndPoint(run.event().targetData(), 0)) {
                aimedAt.add(AbilitySystemLibrary.getTargetDataEndPoint(run.event().targetData(), 0));
            }
        });
        abilities.onAbilityEndedWithData(ended -> {
            if (ended.wasCancelled()) {
                cut.add(nameOf(ended.abilityThatEnded().spec().def().id()));
            }
        });
        return new Boss(body, abilities, tree, bar, controller, perception, started, ticks, cut, aimedAt);
    }

    /** Her tree and her nodes, as the example builds them, in a library of the test's. */
    private static ESAssets library() {
        Map<String, CompoundTag> graphs = AresWitherQueenBoss.nodeGraphs();
        Map<String, String> refs = new LinkedHashMap<>();
        Map<String, CompoundTag> byRef = new HashMap<>();
        graphs.forEach((name, graph) -> {
            String ref = NODE_REF + name.toLowerCase(Locale.ROOT);
            refs.put(name, ref);
            byRef.put(ref, graph);
        });
        CompoundTag tree = StateTreeCodec.write(AresWitherQueenBoss.tree(refs, graphs));
        return ESAssets.builder()
                .source(AssetSource.of(ESAssetKinds.STATE_TREE, ref -> TREE_REF.equals(ref) ? tree : null))
                .source(AssetSource.of(ESAssetKinds.STATE_TREE_NODE, byRef::get))
                .build();
    }

    /**
     * Her entrance, her turn to phase two — cutting her moves, as hers does — every move she starts, and her ultimate,
     * started by its event, stood in for.
     */
    private static List<AbilityDef> standIns() {
        List<AbilityDef> defs = new ArrayList<>();
        defs.add(standIn(INTRO, AresWitherQueenBoss.INTRO_ABILITY, INTRO_SECONDS, null, null, null));
        defs.add(standIn(RISE, AresWitherQueenBoss.RISE_ABILITY, RISE_SECONDS, null,
                GameplayTagContainer.ofNames(List.of(AresMoves.ATTACK_ABILITY, AresMoves.SKILL_ABILITY)), null));
        for (String move : MOVES) {
            defs.add(standIn(move, abilityTagOf(move), MOVE_SECONDS, WINDOWS.get(move), null, null));
        }
        defs.add(standIn(AresWitherQueenBoss.ULTIMATE, abilityTagOf(AresWitherQueenBoss.ULTIMATE), MOVE_SECONDS, null,
                null, List.of(AbilityTrigger.onEvent(AresMoves.ULTIMATE_AT))));
        return defs;
    }

    private static String abilityTagOf(String move) {
        return AresMoves.MOVES.stream().filter(candidate -> candidate.name().equals(move)).findFirst().orElseThrow()
                .abilityTag();
    }

    /**
     * An ability carrying {@code tag}, holding {@code state.ares.acting} for {@code seconds} — with {@code window}, that
     * window open from {@link #WINDOW_OPENS} in until it ends; cutting what carries {@code cuts}; started by
     * {@code triggers} too.
     */
    private static AbilityDef standIn(String name, String tag, float seconds, @Nullable String window,
                                      @Nullable GameplayTagContainer cuts, @Nullable List<AbilityTrigger> triggers) {
        return GameplayAbilities.define(STAND_IN + name.toLowerCase(Locale.ROOT), new AbilitySettings(
                GameplayTagContainer.ofNames(List.of(tag)), null,
                GameplayTagContainer.ofNames(List.of(AresMoves.ACTING)), cuts, null, "", "", null, triggers), () -> run -> {
            if (window != null) {
                WaitDelayTask open = WaitDelayTask.waitDelay(run, WINDOW_OPENS);
                open.onFinish.add(nothing -> run.system().addLooseTag(GameplayTag.of(window)));
                run.beginTask(open);
            }
            WaitDelayTask over = WaitDelayTask.waitDelay(run, seconds);
            over.onFinish.add(nothing -> {
                if (window != null) {
                    run.system().removeLooseTag(GameplayTag.of(window));
                }
                run.endAbility();
            });
            run.beginTask(over);
        });
    }

    /** The move — or her entrance, her turn — a stand-in's id stands in for. */
    private static String nameOf(String id) {
        for (String move : List.of(INTRO, RISE, AresWitherQueenBoss.ULTIMATE)) {
            if ((STAND_IN + move.toLowerCase(Locale.ROOT)).equals(id)) {
                return move;
            }
        }
        for (String move : MOVES) {
            if ((STAND_IN + move.toLowerCase(Locale.ROOT)).equals(id)) {
                return move;
            }
        }
        return id;
    }

    // ---- the players ----

    /**
     * A player {@code ahead} blocks straight ahead of her, facing her, in survival: Minecraft's mock player says it is in
     * creative whatever it plays — {@code makeMockServerPlayerInLevel} — and she passes those over.
     */
    private static ServerPlayer player(GameTestHelper helper, double ahead) {
        ServerLevel level = helper.getLevel();
        CommonListenerCookie cookie = CommonListenerCookie.createInitial(
                new GameProfile(UUID.randomUUID(), "esboss" + PLAYERS.size()), false);
        ServerPlayer player = new ServerPlayer(level.getServer(), level, cookie.gameProfile(), cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        PLAYERS.add(player);
        player.setGameMode(GameType.SURVIVAL);
        standAhead(helper, player, ahead);
        return player;
    }

    /** {@code player} put {@code ahead} blocks straight ahead of where she stands, facing her — as its client's move would. */
    private static void standAhead(GameTestHelper helper, ServerPlayer player, double ahead) {
        Vec3 at = helper.absoluteVec(new Vec3(X + 0.5, DECK + 1, Z + 0.5 + ahead));
        player.teleportTo(helper.getLevel(), at.x, at.y, at.z, 180f, 0f);
        helper.getLevel().getChunkSource().move(player);
    }

    /** Out of the level — every player this class put there that still is. */
    private static void leave(ServerLevel level) {
        for (ServerPlayer player : PLAYERS) {
            ServerPlayer now = level.getServer().getPlayerList().getPlayer(player.getUUID());
            if (now != null) {
                level.getServer().getPlayerList().remove(now);
            }
        }
        PLAYERS.clear();
    }
}
