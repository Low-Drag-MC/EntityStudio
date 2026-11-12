package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilityTrigger;
import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileReport;
import com.lowdragmc.entitystudio.core.attributes.AttributeSetDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.effects.ActiveEffect;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.graph.CompiledMoveGraph;
import com.lowdragmc.entitystudio.core.movement.graph.GraphLayeredMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.gui.editor.example.AresMoves;
import com.lowdragmc.entitystudio.gui.editor.example.AresWitherQueenBoss;
import com.lowdragmc.entitystudio.gui.editor.example.AresWitherQueenExample;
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
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponent;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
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
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>The Wither Queen boss's brain</b> ({@link AresWitherQueenBoss}, doc 52 §4.18.8, §4.19.10) as the example builds it —
 * her tree with its three phases, her graph-written nodes, her senses, her bar, her own set and her toughness — on a body
 * with no model. Her moves are stood in for by abilities carrying their tags and holding {@code state.ares.acting} a
 * quarter of a second (the first three light stages opening the next one's window a tenth in, her ultimate started by its
 * event as hers is); her entrance (a second and a half), her turn to phase two (half a second) and her break (a second) by
 * abilities on her own settings — what each holds, cuts, refuses and is started by — and her hit reaction by one a blow's
 * hit starts. She has no path following: walking up fails at once and she picks again where the test stood her, so the
 * distance she picks at is the test's.
 *
 * <p>The players are players in survival — Minecraft's mock player says it is in creative whatever it plays, and she
 * passes those over as Minecraft's mobs do — and each test is a batch of its own, so that no boss sees another's player.
 */
@GameTestHolder(EntityStudio.MODID)
public final class AresWitherQueenBossGameTest {

    private AresWitherQueenBossGameTest() {}

    /**
     * Where she stands on the deck, facing south (+z) down it: the players are stood straight ahead of her. ⚠️ Every test's
     * timing but {@link #aTargetBehindHerIsTurnedToBeforeAMoveIsPicked}'s rests on it: a player more than 30° off has her
     * go to turn before each pick — here, where she cannot turn ({@link #ROTATE_REF}), a second each.
     */
    private static final int X = 16;

    private static final int Z = 3;
    private static final int DECK = 8;
    private static final String TREE_REF = "estest:ares_boss/brain";
    private static final String NODE_REF = "estest:ares_boss/";
    /**
     * Her Rotate To Look movement graph, as her Rotate To Face names it. ⚠️ Queued by name from the side's own library
     * ({@code LayeredMoveClass.create}), which a test's library is not — so here she does not rotate: the rotation itself
     * is {@link #rotateToLookTurnsHerTowardWhereSheLooksNoFasterThanSheTurns}, and rotating in a world the boss
     * scenario's.
     */
    private static final String ROTATE_REF = "estest:ares_boss/rotate_to_look";
    /** Her own set — her health and her poise — her toughness script, and the effects it applies, as the example's. */
    private static final String VITALS_REF = "estest:ares_boss/vitals";

    private static final String TOUGHNESS_REF = "estest:ares_boss/toughness";
    private static final String UNFLINCHING_REF = "estest:ares_boss/unflinching";
    private static final String POISE_DAMAGE_REF = "estest:ares_boss/poise_damage";
    private static final String STAND_IN = "estest:ares_boss_";
    /**
     * How long a stand-in move's montage holds her, seconds; when a light stage's next window opens on it; how long her
     * entrance is. A stand-in marks no cancel point, so each move's is its end: a press in the window goes on there.
     */
    private static final float MOVE_SECONDS = 0.25f;

    private static final float WINDOW_OPENS = 0.1f;
    private static final float INTRO_SECONDS = 1.5f;
    private static final String INTRO = "Intro";
    /** Her turn to phase two, stood in for: as long as a second move. */
    private static final float TURN_SECONDS = 0.5f;

    private static final String TURN = AresWitherQueenBoss.TURN;
    /** Her break, stood in for: a second down. */
    private static final float BREAK_SECONDS = 1f;

    private static final String BREAK = AresWitherQueenBoss.BREAK;
    /** Her hit reaction, stood in for on its own settings — a blow's hit starts it, it cuts her moves — a second long. */
    private static final float HIT_SECONDS = 1f;

    private static final String HIT = "Hit";
    /** The light stages a next window opens on — the stand-ins of the ones a tap goes on from. */
    private static final Set<String> CHAINED = Set.copyOf(AresWitherQueenBoss.CHAIN_TAPPED);
    /** Where her stand-in montages and her two combo graphs are. */
    private static final String MONTAGE_REF = "estest:ares_boss/montage_";

    private static final String COMBO_REF = "estest:ares_boss/combo_";
    /** What a pick starts — the rest of a light chain is the chain's own doing. */
    private static final Set<String> PICKED = AresWitherQueenBoss.PICKED;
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
    public static void sheSleepsUntilSheSeesAPlayerNearThenWakesWithHerBarAndHerEyesOnThem(GameTestHelper helper) {
        Boss boss = boss(helper);
        ServerPlayer player = player(helper, 20);
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(boss.in(AresWitherQueenBoss.DORMANT), "asleep: " + boss.states()))
                .thenIdle(40)
                .thenExecute(() -> {
                    helper.assertTrue(
                            boss.in(AresWitherQueenBoss.DORMANT) && !boss.bar.isVisible(),
                            "twenty blocks ahead, past what she notices: asleep, her bar hidden — " + boss.states());
                    helper.assertTrue(
                            !boss.perception.getKnownPerceivedActors("").contains(player),
                            "and she knows of nobody: " + boss.perception.getKnownPerceivedActors(""));
                    helper.assertTrue(boss.started.isEmpty(), "nothing started: " + boss.started);
                    standAhead(helper, player, 10);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        boss.in(AresWitherQueenBoss.FIGHT), "⭐ ten blocks ahead: awake — " + boss.states()))
                .thenExecute(() -> helper.assertTrue(
                        boss.in(AresWitherQueenBoss.INTRO_STATE) && boss.started.equals(List.of(INTRO)),
                        "her entrance first: " + boss.states() + ", " + boss.started))
                // shown: whose screens it is on is the bar's audience (BossBarGameTest), and a mock player is sent a
                // body
                // only once it acknowledges its chunks, as a client does
                .thenWaitUntil(() -> helper.assertTrue(boss.bar.isVisible(), "⭐ her bar up"))
                .thenWaitUntil(() -> helper.assertTrue(
                        boss.controller.getFocusActor() == player,
                        "⭐ her eyes on the player: " + boss.controller.getFocusActor()))
                .thenSucceed();
    }

    @AfterBatch(batch = WAKES)
    public static void afterWakes(ServerLevel level) {
        leave(level);
    }

    private static final String STRUCK = "ares_boss_struck";

    /** ⭐ <b>A blow from far off wakes her</b>: a player twenty-five blocks ahead, unseen, strikes her — she wakes, on them. */
    @GameTest(template = "nav_area", batch = STRUCK, timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void aBlowFromFarOffWakesHer(GameTestHelper helper) {
        Boss boss = boss(helper);
        ServerPlayer player = player(helper, 25);
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(boss.in(AresWitherQueenBoss.DORMANT), "asleep: " + boss.states()))
                .thenIdle(20)
                .thenExecute(() -> {
                    helper.assertTrue(boss.in(AresWitherQueenBoss.DORMANT), "unseen, asleep: " + boss.states());
                    boss.body.hurt(helper.getLevel().damageSources().playerAttack(player), 1f);
                })
                .thenWaitUntil(() ->
                        helper.assertTrue(boss.in(AresWitherQueenBoss.FIGHT), "⭐ struck: awake — " + boss.states()))
                .thenWaitUntil(() -> helper.assertTrue(
                        boss.controller.getFocusActor() == player,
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
        // the big laser cooling for good: near it comes now and then too (bigLaserNowAndThenNear)
        boss.abilities.addLooseTag(GameplayTag.of("cooldown.ares.biglaser"));
        player(helper, 2);
        int[] cooled = new int[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(boss.picks().size() >= 20, "twenty picks: " + boss.picks()))
                .thenExecute(() -> {
                    List<String> picks = boss.picks();
                    helper.assertTrue(
                            picks.stream().noneMatch(FAR::contains), "⭐ two blocks off, never a far move: " + picks);
                    helper.assertTrue(!picks.contains(AresWitherQueenBoss.SKILL_B), "unhurt, never her heal: " + picks);
                    helper.assertTrue(
                            !picks.contains("SkillA") && !picks.contains("SkillC"),
                            "⭐ cooling down, never skill A or C: " + picks);
                    helper.assertTrue(
                            picks.stream().filter(NEAR::contains).distinct().count() >= 2,
                            "and her near moves, more than one of them: " + picks);
                    cooled[0] = picks.size();
                    boss.abilities.removeLooseTag(skillA);
                    boss.abilities.removeLooseTag(skillC);
                })
                .thenWaitUntil(() -> {
                    List<String> since =
                            boss.picks().subList(cooled[0], boss.picks().size());
                    helper.assertTrue(
                            since.contains("SkillA") || since.contains("SkillC"),
                            "⭐ cooled, skill A or C comes: " + since);
                })
                .thenExecute(() -> {
                    int chains = 0;
                    for (int i = 0; i < boss.started.size(); i++) {
                        if (!boss.started.get(i).equals("Light1") || i + 3 >= boss.started.size()) {
                            continue;
                        }
                        List<String> next = boss.started.subList(i, i + 4);
                        helper.assertTrue(
                                next.equals(List.of("Light1", "Light2", "Light3", "Light4B")),
                                "⭐ a light chain runs its stages in order: " + boss.started);
                        for (int stage = 1; stage < 4; stage++) {
                            long gap = boss.ticks.get(i + stage) - boss.ticks.get(i + stage - 1);
                            helper.assertTrue(
                                    gap >= 2,
                                    "⭐ each stage as the one before opens its window, not with it: " + next + " at "
                                            + boss.ticks.subList(i, i + 4));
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

    private static final String NEAR_LASER = "ares_boss_near_laser";

    /**
     * ⭐ <b>Near, her big laser now and then too</b> (the user, 10-27: 被近战几乎不会触发大激光，我希望也有概率触发): two blocks
     * off, skills A and C cooling, her picks — her light chain and her double slash much likelier — sooner or later
     * include it. Its score there is not nothing.
     */
    @GameTest(template = "nav_area", batch = NEAR_LASER, timeoutTicks = 1600)
    @PrefixGameTestTemplate(false)
    public static void nearHerBigLaserComesNowAndThen(GameTestHelper helper) {
        Boss boss = boss(helper);
        boss.abilities.addLooseTag(GameplayTag.of("cooldown.ares.skilla"));
        boss.abilities.addLooseTag(GameplayTag.of("cooldown.ares.skillc"));
        player(helper, 2);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        boss.picks().contains("BigLaser"),
                        "⭐ two blocks off, the big laser among her picks: " + boss.picks()))
                .thenSucceed();
    }

    @AfterBatch(batch = NEAR_LASER)
    public static void afterNearLaser(ServerLevel level) {
        leave(level);
    }

    private static final String TRACKS = "ares_boss_tracks";

    /**
     * ⭐ <b>Her big laser's Track is kept on whoever she is after</b>: twelve blocks off, the scythe cooling, she fires it
     * — and while its state is on, her warp target {@code Track} (what its window turns her after) follows the player;
     * moves on to a second, nearer one as her senses do; is taken away once she knows of nobody, the laser still firing;
     * and is gone once the laser is over. The turning itself is the boss scenario's, in a world.
     */
    @GameTest(template = "nav_area", batch = TRACKS, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void herBigLaserKeepsItsTrackOnWhoeverSheIsAfter(GameTestHelper helper) {
        Boss boss = boss(helper);
        boss.abilities.addLooseTag(GameplayTag.of("cooldown.ares.scythe"));
        ServerPlayer player = player(helper, 12);
        ServerPlayer[] nearer = new ServerPlayer[1];
        com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent warping =
                ESEntityRuntime.find(boss.body, com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent.class);
        if (warping == null) {
            helper.fail("no motion warping on her");
            return;
        }
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(boss.in("BigLaser"), "she fires the big laser: " + boss.states()))
                .thenExecute(() -> {
                    var track = warping.findWarpTarget(AresMoves.TRACK_TARGET);
                    helper.assertTrue(
                            track != null && track.follow() && track.entityId() == player.getId(),
                            "⭐ her Track warp target follows the player as it fires: " + track);
                    // cooling, so that the next pick is not another laser on the same tick this one ends
                    boss.abilities.addLooseTag(GameplayTag.of("cooldown.ares.biglaser"));
                    // off the beam's line, so that it is not burnt
                    nearer[0] = player(helper, 12);
                    standToward(helper, nearer[0], boss, 6, 60f);
                })
                .thenWaitUntil(() -> {
                    var track = warping.findWarpTarget(AresMoves.TRACK_TARGET);
                    helper.assertTrue(
                            track != null && track.entityId() == nearer[0].getId(),
                            "⭐ her Track moves on to the nearer player: " + track);
                })
                .thenExecute(() -> helper.assertTrue(boss.in("BigLaser"), "the laser still firing: " + boss.states()))
                .thenExecute(() -> {
                    player.setGameMode(GameType.CREATIVE);
                    nearer[0].setGameMode(GameType.CREATIVE);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        warping.findWarpTarget(AresMoves.TRACK_TARGET) == null,
                        "⭐ knowing of nobody, she takes her Track away"))
                .thenExecute(() -> {
                    helper.assertTrue(boss.in("BigLaser"), "the laser still firing: " + boss.states());
                    nearer[0].setGameMode(GameType.SURVIVAL);
                })
                .thenWaitUntil(() -> {
                    var track = warping.findWarpTarget(AresMoves.TRACK_TARGET);
                    helper.assertTrue(
                            track != null && track.entityId() == nearer[0].getId(),
                            "somebody again, her Track is put back on them: " + track);
                })
                .thenExecute(() -> helper.assertTrue(boss.in("BigLaser"), "the laser still firing: " + boss.states()))
                .thenWaitUntil(() -> helper.assertTrue(!boss.in("BigLaser"), "and it is over: " + boss.states()))
                .thenExecute(() -> helper.assertTrue(
                        warping.findWarpTarget(AresMoves.TRACK_TARGET) == null,
                        "⭐ and her Track warp target goes with it"))
                .thenSucceed();
    }

    @AfterBatch(batch = TRACKS)
    public static void afterTracks(ServerLevel level) {
        leave(level);
    }

    private static final String FAR_BATCH = "ares_boss_far";

    /**
     * ⭐ <b>Further off, her far moves — and her heal once she is hurt</b>: twelve of her blocks off — twelve at a
     * player's height, grown with her ({@link AresWitherQueenBoss#SIZE}) — picks are only the scythe and the big laser
     * (the dash's reach ends there); with those two cooling there is nothing for her to do, not even her heal, unhurt; at
     * half her health, her heal comes. Woken nearer first: that far is past her sight, which does not grow with her.
     */
    @GameTest(template = "nav_area", batch = FAR_BATCH, timeoutTicks = 900)
    @PrefixGameTestTemplate(false)
    public static void furtherOffSheUsesHerFarMovesAndHurtHerHeal(GameTestHelper helper) {
        Boss boss = boss(helper);
        ServerPlayer player = player(helper, 12);
        int[] from = new int[1];
        int[] idle = new int[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(!boss.picks().isEmpty(), "she wakes and picks: " + boss.picks()))
                .thenExecute(() -> standAhead(helper, player, 12 * AresWitherQueenBoss.SIZE))
                // what she picked nearer played out
                .thenIdle(10)
                .thenExecute(() -> from[0] = boss.picks().size())
                .thenWaitUntil(
                        () -> helper.assertTrue(boss.picks().size() - from[0] >= 12, "twelve picks: " + boss.picks()))
                .thenExecute(() -> {
                    List<String> picks =
                            boss.picks().subList(from[0], boss.picks().size());
                    helper.assertTrue(
                            picks.stream().allMatch(move -> move.equals("Scythe") || move.equals("BigLaser")),
                            "⭐ twelve of her blocks off, only the scythe and the big laser: " + picks);
                    helper.assertTrue(picks.contains("BigLaser"), "the big laser among them: " + picks);
                    boss.abilities.addLooseTag(GameplayTag.of("cooldown.ares.scythe"));
                    boss.abilities.addLooseTag(GameplayTag.of("cooldown.ares.biglaser"));
                })
                // the one under way played out
                .thenIdle(10)
                .thenExecute(() -> idle[0] = boss.picks().size())
                .thenIdle(40)
                .thenExecute(() -> {
                    helper.assertTrue(
                            boss.picks().size() == idle[0],
                            "⭐ both cooling, unhurt: nothing to do — "
                                    + boss.picks().subList(idle[0], boss.picks().size()));
                    boss.body.setHealth(boss.body.getMaxHealth() / 2f);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        boss.picks().subList(idle[0], boss.picks().size()).contains(AresWitherQueenBoss.SKILL_B),
                        "⭐ at half her health, her heal: "
                                + boss.picks().subList(idle[0], boss.picks().size())))
                .thenSucceed();
    }

    @AfterBatch(batch = FAR_BATCH)
    public static void afterFar(ServerLevel level) {
        leave(level);
    }

    private static final String FACES = "ares_boss_faces";

    /**
     * ⭐ <b>The target behind her is turned to before a move is picked</b> — she faces west, not south, so that her facing
     * read wrong, or not at all, answers differently (a mirrored way to the player is {@code ActorLibraryGameTest}'s).
     * Struck from 120° round and through her entrance, she picks nothing and goes to turn (Face; here she cannot turn —
     * see {@link #ROTATE_REF}). Stood 20° off, past the ten she stops turning at, she stays in Face — and a blow then
     * staggers her not: she holds what her moves hold. Stood 5° off, a move comes at once — not after the second she gives
     * a turn. Stood 20° off again, inside the 30° she picks at, the next ones come straight away, never turning.
     *
     * <p>⚠️ Three blocks off at 5°, ten million blocks out, where a position in a graph — a float — is a whole block: in a
     * graph's own vectors the way to the player could be some twenty degrees out, past the ten she stops turning at. Get
     * Horizontal Dot Product To works it out in doubles.
     */
    @GameTest(template = "nav_area", batch = FACES, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aTargetBehindHerIsTurnedToBeforeAMoveIsPicked(GameTestHelper helper) {
        float west = 90f;
        Boss boss = boss(helper, false, west);
        ServerPlayer player = player(helper, 3);
        standToward(helper, player, boss, 3, west - 120f);
        long[] ahead = new long[1];
        boolean[] faced = new boolean[1];
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(boss.in(AresWitherQueenBoss.DORMANT), "asleep: " + boss.states()))
                // behind her she sees nobody: a blow wakes her
                .thenExecute(() -> blow(helper, boss, player, 1f))
                .thenWaitUntil(() -> helper.assertTrue(
                        boss.in(AresWitherQueenBoss.FACE), "⭐ the player 120° round: turning first — " + boss.states()))
                .thenExecute(() -> {
                    helper.assertTrue(boss.picks().isEmpty(), "⭐ and no move picked: " + boss.picks());
                    standToward(helper, player, boss, 3, west + 20f);
                    blow(helper, boss, player, 1f);
                    hit(boss);
                })
                .thenIdle(8)
                .thenExecute(() -> {
                    helper.assertTrue(
                            boss.in(AresWitherQueenBoss.FACE) && boss.picks().isEmpty(),
                            "⭐ 20° off, past the ten she stops turning at: still turning — " + boss.states() + ", "
                                    + boss.picks());
                    helper.assertTrue(
                            !boss.started.contains(HIT),
                            "⭐ and a blow did not stagger her as she turns: " + boss.started);
                    ahead[0] = helper.getTick();
                    standToward(helper, player, boss, 3, west + 5f);
                })
                .thenWaitUntil(() -> helper.assertTrue(!boss.picks().isEmpty(), "5° off: a move — " + boss.states()))
                .thenExecute(() -> {
                    long after =
                            boss.ticks.get(boss.started.indexOf(boss.picks().getFirst())) - ahead[0];
                    // the second she gives a turn ends some ten ticks from here: this is the 10° exit, not it
                    helper.assertTrue(after < 4, "⭐ at once, not after the turn's second: " + after + " ticks");
                    standToward(helper, player, boss, 3, west - 20f);
                })
                .thenExecuteFor(40, () -> faced[0] |= boss.in(AresWitherQueenBoss.FACE))
                .thenExecute(() -> {
                    helper.assertTrue(boss.picks().size() >= 2, "⭐ and the next ones, 20° off: " + boss.picks());
                    helper.assertTrue(!faced[0], "⭐ picked straight away, never turning: " + boss.states());
                })
                .thenSucceed();
    }

    @AfterBatch(batch = FACES)
    public static void afterFaces(ServerLevel level) {
        leave(level);
    }

    private static final String RECOVERS = "ares_boss_recovers";

    /**
     * ⭐ <b>A stagger's committed part is waited out before anything is chosen</b> (Recover): fighting a player straight
     * ahead, a committed window held on her — a stagger's, as one that caught her walking up holds it — and from the end
     * of the move under way she picks nothing while it is held; let go of, she picks again.
     */
    @GameTest(template = "nav_area", batch = RECOVERS, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aStaggersCommittedPartIsWaitedOutBeforeAnythingIsChosen(GameTestHelper helper) {
        Boss boss = boss(helper);
        player(helper, 3);
        GameplayTag stagger = GameplayTag.of(AresMoves.HIT_STAGGER);
        int[] held = new int[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(!boss.picks().isEmpty(), "fighting: " + boss.states()))
                .thenExecute(() -> boss.abilities.addLooseTag(stagger))
                .thenWaitUntil(() -> helper.assertTrue(
                        boss.in(AresWitherQueenBoss.RECOVER), "⭐ staggered: waited out first — " + boss.states()))
                .thenExecute(() -> held[0] = boss.picks().size())
                .thenExecuteFor(
                        20,
                        () -> helper.assertTrue(
                                boss.picks().size() == held[0] && boss.in(AresWitherQueenBoss.RECOVER),
                                "⭐ nothing picked while it holds: " + boss.picks() + ", " + boss.states()))
                .thenExecute(() -> boss.abilities.removeLooseTag(stagger))
                .thenWaitUntil(() -> helper.assertTrue(
                        boss.picks().size() > held[0], "⭐ let go of: she picks again — " + boss.states()))
                .thenSucceed();
    }

    @AfterBatch(batch = RECOVERS)
    public static void afterRecovers(ServerLevel level) {
        leave(level);
    }

    private static final String TURNS = "ares_boss_turns";

    /**
     * ⭐ <b>Rotate To Look: toward where she looks, the short way, no faster than she turns, over within ten degrees</b> —
     * her movement graph ({@link AresWitherQueenBoss#rotateToLook}) run as her mover runs it. Looking 120° round either
     * way, she turns at her turning rate that way, moving nowhere, and is not done; looking across the ±180° seam, she
     * turns the short way through it; five degrees off, she closes it in the tick and is done.
     */
    @GameTest(template = "empty", batch = TURNS)
    @PrefixGameTestTemplate(false)
    public static void rotateToLookTurnsHerTowardWhereSheLooksNoFasterThanSheTurns(GameTestHelper helper) {
        CompileReport report = new CompileReport();
        CompiledMoveGraph graph = AresWitherQueenBoss.rotateToLook().compile(ROTATE_REF, report);
        helper.assertTrue(graph != null, "it compiled: " + report.errors());
        helper.assertTrue(
                graph.mixMode() == MoveMixMode.ADDITIVE_VELOCITY,
                "additive — a montage's root motion holds her through it: " + graph.mixMode());
        MoveEnv env = new MoveEnv();
        env.moveGraphs = ref -> graph;
        SharedSettings settings = SharedSettings.defaults();
        float rate = settings.characterMovement().turningRate;
        MoveInput input = new MoveInput();
        input.dt = 0.05f;
        MoveState state = new MoveState();

        // ⚠️ with nobody's look, where she faces now — not the facing the request held: no turn back to it
        state.yaw = 0f;
        input.controlYaw = 120f;
        ProposedMove still = new ProposedMove();
        GraphLayeredMove.of(graph).generateMove(state, input, env, settings, still);
        helper.assertTrue(
                Math.abs(still.angularYaw) < 1e-3f,
                "⭐ nobody's look: she stays as she faces, the request's old facing ignored — " + still.angularYaw);

        // her controller's look, as one looking at a focus says it
        input.flags |= com.lowdragmc.entitystudio.core.movement.MoveFlags.LOOK;
        GraphLayeredMove turning = GraphLayeredMove.of(graph);
        ProposedMove out = new ProposedMove();
        helper.assertTrue(turning.generateMove(state, input, env, settings, out), "it turns her");
        helper.assertTrue(
                Math.abs(out.angularYaw - rate) < 1e-3f,
                "⭐ toward the look, at her turning rate: " + out.angularYaw + " of " + rate);
        helper.assertTrue(out.velocity.lengthSquared() == 0f, "and moving her nowhere: " + out.velocity);
        helper.assertTrue(!turning.isFinished(state, input, env, settings), "120° off: not done");

        input.controlYaw = -120f;
        out = new ProposedMove();
        GraphLayeredMove left = GraphLayeredMove.of(graph);
        left.generateMove(state, input, env, settings, out);
        helper.assertTrue(
                Math.abs(out.angularYaw + rate) < 1e-3f,
                "⭐ and to her left, at her turning rate that way: " + out.angularYaw + " of " + -rate);
        helper.assertTrue(!left.isFinished(state, input, env, settings), "120° off to the left: not done");

        state.yaw = 170f;
        input.controlYaw = -170f;
        out = new ProposedMove();
        GraphLayeredMove seam = GraphLayeredMove.of(graph);
        seam.generateMove(state, input, env, settings, out);
        helper.assertTrue(
                Math.abs(out.angularYaw - 20f / input.dt) < 1e-2f,
                "⭐ across the seam the short way: twenty degrees on, not 340 back — " + out.angularYaw);

        state.yaw = 115f;
        input.controlYaw = 120f;
        out = new ProposedMove();
        GraphLayeredMove close = GraphLayeredMove.of(graph);
        close.generateMove(state, input, env, settings, out);
        helper.assertTrue(
                Math.abs(out.angularYaw - 5f / input.dt) < 1e-2f,
                "five degrees off: closed in the tick — " + out.angularYaw);
        helper.assertTrue(close.isFinished(state, input, env, settings), "⭐ within ten degrees: done");

        // a negative rate turns her at once — Unreal's Turning Rate convention — rather than edging her the wrong way
        settings.characterMovement().turningRate = -1f;
        state.yaw = 0f;
        input.controlYaw = 120f;
        out = new ProposedMove();
        GraphLayeredMove snap = GraphLayeredMove.of(graph);
        snap.generateMove(state, input, env, settings, out);
        helper.assertTrue(
                Math.abs(out.angularYaw - 120f / input.dt) < 1e-2f,
                "⭐ a negative turning rate: round to the look in the tick — " + out.angularYaw);
        helper.assertTrue(
                Math.abs(graph.defaultDuration() - AresWitherQueenBoss.ROTATES_FOR_AT_MOST) < 1e-6f,
                "and over after a second at most: " + graph.defaultDuration());
        helper.succeed();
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
                .thenWaitUntil(() -> helper.assertTrue(
                        boss.in(AresWitherQueenBoss.PHASE_ONE) && boss.picks().size() >= 6,
                        "phase one, six picks: " + boss.states() + " " + boss.picks()))
                .thenWaitUntil(() -> helper.assertTrue(
                        boss.in(AresWitherQueenBoss.PHASE_ONE)
                                && boss.abilities.hasTag(GameplayTag.of(AresMoves.ACTING))
                                && PICKED.contains(boss.started.getLast()),
                        "in the middle of a move: " + boss.started))
                .thenExecute(() -> {
                    helper.assertTrue(
                            !boss.started.contains(AresWitherQueenBoss.ULTIMATE) && !boss.started.contains(TURN),
                            "⭐ phase one: never her ultimate, not turned yet — " + boss.started);
                    mark[0] = boss.started.size();
                    mark[1] = boss.cut.size();
                    boss.body.setHealth(boss.body.getMaxHealth() * 0.55f);
                })
                .thenWaitUntil(
                        () -> helper.assertTrue(boss.in(AresWitherQueenBoss.TURN_STATE), "turning: " + boss.states()))
                .thenExecute(() -> {
                    helper.assertTrue(
                            boss.started.subList(mark[0], boss.started.size()).equals(List.of(TURN)),
                            "⭐ her turn the next thing started: " + boss.started.subList(mark[0], boss.started.size()));
                    helper.assertTrue(boss.cut.size() > mark[1], "⭐ and the move she was in, cut: " + boss.cut);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        boss.in(AresWitherQueenBoss.PHASE_TWO)
                                && boss.abilities.hasTag(GameplayTag.of(AresWitherQueenBoss.TURNED)),
                        "phase two, turned: " + boss.states()))
                .thenExecute(() -> mark[0] = boss.started.size())
                .thenWaitUntil(() -> helper.assertTrue(
                        boss.started.subList(mark[0], boss.started.size()).stream()
                                        .filter(PICKED::contains)
                                        .count()
                                >= 8,
                        "eight picks in phase two: " + boss.started))
                .thenExecute(() -> {
                    List<String> since = boss.started.subList(mark[0], boss.started.size());
                    helper.assertTrue(
                            !since.contains(AresWitherQueenBoss.ULTIMATE),
                            "⭐ phase two: never her ultimate — " + since);
                    helper.assertTrue(
                            boss.started.stream().filter(TURN::equals).count() == 1,
                            "⭐ her turn made once: " + boss.started);
                    mark[0] = boss.started.size();
                    boss.body.setHealth(boss.body.getMaxHealth() * 0.2f);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        boss.started.subList(mark[0], boss.started.size()).contains(AresWitherQueenBoss.ULTIMATE),
                        "⭐ berserk: her ultimate comes — " + boss.started.subList(mark[0], boss.started.size())))
                .thenExecute(() -> {
                    Vector3f at = boss.aimedAt.getLast();
                    // ⚠️ as her script reads a position — a float vector: a GameTest stands some twelve million blocks
                    // out, where a float is good to a block
                    Vector3f feet = new Vector3f((float) player.getX(), (float) player.getY(), (float) player.getZ());
                    helper.assertTrue(
                            at.distance(feet) < 0.1f, "⭐ sent to the player's feet: " + at + ", the player at " + feet);
                    helper.assertTrue(
                            boss.started.stream().filter(TURN::equals).count() == 1,
                            "and no second turn: " + boss.started);
                    // its cooldown, as her own ultimate commits it — the stand-in commits none, and cooled and in reach
                    // her ultimate is the next thing she does, every time
                    boss.abilities.addLooseTag(GameplayTag.of(AresMoves.COOLDOWN + ".ultimate"));
                })
                .thenWaitUntil(() -> {
                    List<String> after = boss.started.subList(
                            boss.started.lastIndexOf(AresWitherQueenBoss.ULTIMATE) + 1, boss.started.size());
                    helper.assertTrue(after.stream().anyMatch(PICKED::contains), "⭐ and fights on after it: " + after);
                })
                .thenSucceed();
    }

    @AfterBatch(batch = PHASES)
    public static void afterPhases(ServerLevel level) {
        leave(level);
    }

    /**
     * ⭐ <b>Her tag table declares every tag of hers</b>: each one her tree, her abilities and her team read — a row taken
     * out of it would not have failed anything before, a tag being made on the spot by whatever names it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void herTagTableDeclaresEveryTagOfHers(GameTestHelper helper) {
        java.util.Set<String> declared = new java.util.HashSet<>();
        AresWitherQueenBoss.tagTable().entries().forEach(entry -> declared.add(entry.name()));
        List<String> hers = List.of(
                AresWitherQueenBoss.INTRO_ABILITY,
                AresWitherQueenBoss.DEATH_ABILITY,
                AresWitherQueenBoss.ENTERED,
                AresWitherQueenBoss.ENTERING,
                AresWitherQueenBoss.TURN_ABILITY,
                AresWitherQueenBoss.TURNED,
                AresWitherQueenBoss.POISE_COST,
                AresWitherQueenBoss.BREAK_EVENT,
                AresWitherQueenBoss.BREAK_ABILITY,
                AresWitherQueenBoss.BROKEN,
                AresWitherQueenBoss.TEAM,
                AresWitherQueenBoss.ROTATING);
        List<String> missing =
                hers.stream().filter(tag -> !declared.contains(tag)).toList();
        helper.assertTrue(missing.isEmpty(), "⭐ every tag of hers declared; missing " + missing);
        helper.succeed();
    }

    private static final String THRESHOLDS = "ares_boss_thresholds";

    /**
     * ⭐ <b>The two thresholds are their own boundaries, and the two rulings hold</b> (doc 52 §4.19.12 decisions 1 and 3):
     * at exactly three fifths she turns (at or below); healed back over three fifths after turning she stays in phase two
     * and never turns again; at exactly a quarter she is berserk from her next move (at or below), the move she is in not
     * cut. And from her first pick to her last she never once falls back to sleep between moves — each move's state ends
     * into the fight, not the root.
     */
    @GameTest(template = "nav_area", batch = THRESHOLDS, timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void theThresholdsAreBoundariesAndTheRulingsHold(GameTestHelper helper) {
        Boss boss = boss(helper);
        for (String move : List.of("skilla", "skillc", "scythe", "skillb")) {
            boss.abilities.addLooseTag(GameplayTag.of(AresMoves.COOLDOWN + "." + move));
        }
        player(helper, 4);
        int[] mark = new int[2];
        boolean[] slept = new boolean[1];
        // ⚠️ exact shares: three fifths of four hundred is 240 to the float, where 0.6f × 400 is not
        float threeFifths = boss.body.getMaxHealth() * 3f / 5f;
        float quarter = boss.body.getMaxHealth() / 4f;
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        boss.in(AresWitherQueenBoss.PHASE_ONE) && boss.picks().size() >= 2,
                        "phase one, two picks: " + boss.picks()))
                .thenExecute(() -> boss.body.setHealth(threeFifths))
                .thenWaitUntil(() -> {
                    slept[0] |= boss.in(AresWitherQueenBoss.DORMANT);
                    helper.assertTrue(
                            boss.in(AresWitherQueenBoss.PHASE_TWO),
                            "⭐ at exactly three fifths she turned, " + "and is in phase two: " + boss.states() + " "
                                    + boss.started);
                })
                .thenExecute(() -> {
                    helper.assertTrue(boss.started.contains(TURN), "by her turn: " + boss.started);
                    boss.body.setHealth(boss.body.getMaxHealth() * 0.9f);
                    mark[0] = boss.started.size();
                })
                .thenWaitUntil(() -> {
                    slept[0] |= boss.in(AresWitherQueenBoss.DORMANT);
                    helper.assertTrue(
                            !boss.in(AresWitherQueenBoss.PHASE_ONE),
                            "⭐ healed over three fifths: never phase " + "one again — " + boss.states());
                    helper.assertTrue(
                            boss.started.subList(mark[0], boss.started.size()).stream()
                                            .filter(PICKED::contains)
                                            .count()
                                    >= 4,
                            "four picks since: " + boss.started);
                })
                .thenExecute(() -> helper.assertTrue(
                        boss.started.stream().filter(TURN::equals).count() == 1,
                        "⭐ and no second turn: " + boss.started))
                // ⚠️ the heavy: a light stage is cut by the next one it chains into, which is no turn's doing
                .thenWaitUntil(() -> helper.assertTrue(
                        boss.abilities.hasTag(GameplayTag.of(AresMoves.ACTING))
                                && "Heavy".equals(boss.started.getLast()),
                        "in the middle of her heavy: " + boss.started))
                .thenExecute(() -> {
                    mark[0] = boss.started.size();
                    mark[1] = boss.cut.size();
                    boss.body.setHealth(quarter);
                })
                .thenWaitUntil(() -> {
                    slept[0] |= boss.in(AresWitherQueenBoss.DORMANT);
                    helper.assertTrue(
                            boss.started.subList(mark[0], boss.started.size()).contains(AresWitherQueenBoss.ULTIMATE),
                            "⭐ at exactly a quarter: berserk, her ultimate " + "comes — "
                                    + boss.started.subList(mark[0], boss.started.size()));
                })
                .thenExecute(() -> {
                    helper.assertTrue(
                            !boss.cut.subList(mark[1], boss.cut.size()).contains("Heavy"),
                            "⭐ the move she was in played out, not cut: " + boss.cut);
                    helper.assertTrue(!slept[0], "⭐ and never once back to sleep between moves");
                })
                .thenSucceed();
    }

    @AfterBatch(batch = THRESHOLDS)
    public static void afterThresholds(ServerLevel level) {
        leave(level);
    }

    private static final String WAKES_LOW = "ares_boss_wakes_low";

    /**
     * ⭐ <b>Woken below three fifths before ever turning, she turns first</b>: entered, not turned, at half her health — struck
     * asleep by something she does not fight on — a player walking up wakes her into her turn, the first thing she starts,
     * nothing cut, and then phase two: her turn comes before phase two in the fight's order, and phase one is not hers
     * below three fifths.
     */
    @GameTest(template = "nav_area", batch = WAKES_LOW, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void wokenLowBeforeTurningSheTurnsFirst(GameTestHelper helper) {
        Boss boss = boss(helper);
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(boss.in(AresWitherQueenBoss.DORMANT), "asleep: " + boss.states()))
                .thenExecute(() -> {
                    boss.abilities.addLooseTag(GameplayTag.of(AresWitherQueenBoss.ENTERED));
                    boss.body.setHealth(boss.body.getMaxHealth() * 0.5f);
                    player(helper, 4);
                })
                .thenWaitUntil(() -> helper.assertTrue(!boss.started.isEmpty(), "awake: " + boss.states()))
                .thenExecute(() -> helper.assertTrue(
                        boss.started.getFirst().equals(TURN) && boss.cut.isEmpty(),
                        "⭐ her turn first, nothing cut: " + boss.started + ", cut " + boss.cut))
                .thenWaitUntil(() ->
                        helper.assertTrue(boss.in(AresWitherQueenBoss.PHASE_TWO), "then phase two: " + boss.states()))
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
     * at twenty blocks (past the sixteen it reaches); cooled and eight blocks off, it does — her very next move, not a pick
     * among others.
     */
    @GameTest(template = "nav_area", batch = ULTIMATE_GATES, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void berserkHerUltimateWaitsForItsCooldownAndItsReach(GameTestHelper helper) {
        Boss boss = boss(helper);
        GameplayTag cooling = GameplayTag.of(AresMoves.COOLDOWN + ".ultimate");
        ServerPlayer[] player = new ServerPlayer[1];
        int[] mark = new int[1];
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(boss.in(AresWitherQueenBoss.DORMANT), "asleep: " + boss.states()))
                .thenExecute(() -> {
                    boss.abilities.addLooseTag(GameplayTag.of(AresWitherQueenBoss.ENTERED));
                    boss.abilities.addLooseTag(GameplayTag.of(AresWitherQueenBoss.TURNED));
                    for (String move : List.of("skilla", "skillc", "scythe", "biglaser", "skillb")) {
                        boss.abilities.addLooseTag(GameplayTag.of(AresMoves.COOLDOWN + "." + move));
                    }
                    boss.abilities.addLooseTag(cooling);
                    boss.body.setHealth(boss.body.getMaxHealth() * 0.2f);
                    player[0] = player(helper, 10);
                })
                .thenWaitUntil(
                        () -> helper.assertTrue(boss.in(AresWitherQueenBoss.PHASE_THREE), "berserk: " + boss.states()))
                .thenIdle(20)
                .thenExecute(() -> {
                    helper.assertTrue(
                            !boss.started.contains(AresWitherQueenBoss.ULTIMATE),
                            "⭐ cooling: no ultimate — " + boss.started);
                    standAhead(helper, player[0], 20);
                    boss.abilities.removeLooseTag(cooling);
                    mark[0] = boss.started.size();
                })
                .thenIdle(40)
                .thenExecute(() -> {
                    helper.assertTrue(
                            !boss.started.subList(mark[0], boss.started.size()).contains(AresWitherQueenBoss.ULTIMATE),
                            "⭐ twenty blocks off, past its reach: no ultimate — "
                                    + boss.started.subList(mark[0], boss.started.size()));
                    standAhead(helper, player[0], 8);
                    mark[0] = boss.started.size();
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        boss.started.subList(mark[0], boss.started.size()).contains(AresWitherQueenBoss.ULTIMATE),
                        "⭐ cooled and eight blocks off: it comes"))
                // ⭐ and it is not one pick among others (the user, 10-27: 第三阶段cd有就放): whatever she picks next is it
                .thenExecute(() -> {
                    List<String> since = boss.started.subList(mark[0], boss.started.size());
                    String next = since.stream()
                            .filter(move -> PICKED.contains(move) || move.equals(AresWitherQueenBoss.ULTIMATE))
                            .findFirst()
                            .orElse("");
                    helper.assertTrue(
                            next.equals(AresWitherQueenBoss.ULTIMATE),
                            "⭐ cooled and within reach: her next move is her ultimate, no pick before it — " + since);
                })
                .thenSucceed();
    }

    @AfterBatch(batch = ULTIMATE_GATES)
    public static void afterUltimateGates(ServerLevel level) {
        leave(level);
    }

    private static final String WAKES_TURNED = "ares_boss_wakes_turned";

    /**
     * ⭐ <b>Woken in phase two, she does not turn again</b>: entered and turned before (their tags held), at half her health, a
     * player walking up wakes her straight into phase two — her entrance not made again, no turn, no summons.
     */
    @GameTest(template = "nav_area", batch = WAKES_TURNED, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void wokenInPhaseTwoSheDoesNotTurnAgain(GameTestHelper helper) {
        Boss boss = boss(helper);
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(boss.in(AresWitherQueenBoss.DORMANT), "asleep: " + boss.states()))
                .thenExecute(() -> {
                    boss.abilities.addLooseTag(GameplayTag.of(AresWitherQueenBoss.ENTERED));
                    boss.abilities.addLooseTag(GameplayTag.of(AresWitherQueenBoss.TURNED));
                    boss.body.setHealth(boss.body.getMaxHealth() * 0.5f);
                    player(helper, 4);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        boss.in(AresWitherQueenBoss.PHASE_TWO) && boss.picks().size() >= 4,
                        "awake in phase two, four picks: " + boss.states() + " " + boss.picks()))
                .thenExecute(() -> helper.assertTrue(
                        !boss.started.contains(TURN) && !boss.started.contains(INTRO),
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
                .thenWaitUntil(
                        () -> helper.assertTrue(boss.in(AresWitherQueenBoss.DORMANT), "asleep: " + boss.states()))
                .thenExecute(() -> {
                    boss.abilities.addLooseTag(GameplayTag.of(AresWitherQueenBoss.ENTERED));
                    boss.abilities.addLooseTag(GameplayTag.of(AresWitherQueenBoss.TURNED));
                    for (String move : List.of("scythe", "biglaser", "skillb")) {
                        boss.abilities.addLooseTag(GameplayTag.of(AresMoves.COOLDOWN + "." + move));
                    }
                    boss.body.setHealth(boss.body.getMaxHealth() * 0.5f);
                    player[0] = player(helper, 10);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        boss.in(AresWitherQueenBoss.PHASE_TWO), "awake in phase two: " + boss.states()))
                .thenExecute(() -> {
                    standAhead(helper, player[0], 24);
                    walkedFrom[0] = boss.body.position();
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        boss.in(AresWitherQueenBoss.APPROACH)
                                && boss.body.position().distanceTo(walkedFrom[0]) > 3.0,
                        "walking up, three blocks of it: " + boss.states() + " " + boss.body.position()))
                .thenExecute(() -> {
                    helper.assertTrue(
                            !boss.in(AresWitherQueenBoss.PHASE_THREE),
                            "not berserk before she is struck: " + boss.states());
                    struck[0] = helper.getTick();
                    boss.body.setHealth(boss.body.getMaxHealth() * 0.2f);
                })
                .thenWaitUntil(
                        () -> helper.assertTrue(boss.in(AresWitherQueenBoss.PHASE_THREE), "berserk: " + boss.states()))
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

    // ---- her entrance and her poise ----

    private static final String ENTERING_BATCH = "ares_boss_entering";

    /**
     * ⭐ <b>Nothing gets through to her while she makes her entrance</b>: a blow then takes none of her health and wears
     * none of her poise, her entrance playing on; fighting, the same blow lands — the entrance's tag gone with it.
     */
    @GameTest(template = "nav_area", batch = ENTERING_BATCH, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void nothingGetsThroughToHerWhileSheMakesHerEntrance(GameTestHelper helper) {
        Boss boss = boss(helper);
        ServerPlayer[] player = new ServerPlayer[1];
        float[] health = new float[1];
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(boss.in(AresWitherQueenBoss.DORMANT), "asleep: " + boss.states()))
                .thenExecute(() -> player[0] = player(helper, 4))
                .thenWaitUntil(() -> helper.assertTrue(
                        boss.in(AresWitherQueenBoss.INTRO_STATE) && boss.started.contains(INTRO),
                        "her entrance: " + boss.states() + " " + boss.started))
                .thenExecute(() -> {
                    health[0] = boss.body.getHealth();
                    blow(helper, boss, player[0], 50f);
                    helper.assertTrue(
                            boss.body.getHealth() == health[0],
                            "⭐ in her entrance, a blow takes none of " + "her health: " + health[0] + " -> "
                                    + boss.body.getHealth());
                    helper.assertTrue(
                            poise(boss) == AresWitherQueenBoss.MAX_POISE,
                            "⭐ and wears none of her poise: " + poise(boss));
                    helper.assertTrue(
                            boss.in(AresWitherQueenBoss.INTRO_STATE) && boss.cut.isEmpty(),
                            "her entrance playing on: " + boss.states() + ", cut " + boss.cut);
                })
                .thenWaitUntil(
                        () -> helper.assertTrue(boss.in(AresWitherQueenBoss.PHASE_ONE), "fighting: " + boss.states()))
                .thenExecute(() -> {
                    helper.assertTrue(
                            !boss.abilities.hasTag(GameplayTag.of(AresWitherQueenBoss.ENTERING)),
                            "her entrance's tag gone with it");
                    health[0] = boss.body.getHealth();
                    blow(helper, boss, player[0], 50f);
                    float took = health[0] - boss.body.getHealth();
                    helper.assertTrue(
                            took > 0f && poise(boss) < AresWitherQueenBoss.MAX_POISE,
                            "⭐ fighting, the same blow lands: " + took + " of her health, her poise " + poise(boss));
                })
                .thenSucceed();
    }

    @AfterBatch(batch = ENTERING_BATCH)
    public static void afterEntering(ServerLevel level) {
        leave(level);
    }

    private static final String UNFLINCHING_BATCH = "ares_boss_unflinching";

    /**
     * ⭐ <b>No blow staggers her while she moves — one does while she does not</b>: asleep, not moving, a blow's hit
     * starts her hit reaction; fighting, in the middle of a move, it does not, and the move goes on (her unflinching
     * effect, awake only while she acts, put on by her toughness script as she begins).
     */
    @GameTest(template = "nav_area", batch = UNFLINCHING_BATCH, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void noBlowStaggersHerWhileSheMovesButOneDoesWhileSheDoesNot(GameTestHelper helper) {
        Boss boss = boss(helper);
        int[] mark = new int[2];
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(boss.in(AresWitherQueenBoss.DORMANT), "asleep: " + boss.states()))
                .thenExecute(() -> hit(boss))
                .thenExecute(() -> {
                    helper.assertTrue(
                            boss.started.equals(List.of(HIT)), "⭐ asleep, not moving: staggered — " + boss.started);
                    boss.abilities.addLooseTag(GameplayTag.of(AresWitherQueenBoss.ENTERED));
                    player(helper, 4);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        boss.abilities.hasTag(GameplayTag.of(AresMoves.ACTING))
                                && PICKED.contains(boss.started.getLast()),
                        "in the middle of a move: " + boss.started))
                .thenExecute(() -> {
                    mark[0] = boss.started.size();
                    mark[1] = boss.cut.size();
                    hit(boss);
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    List<String> since = boss.started.subList(mark[0], boss.started.size());
                    helper.assertTrue(
                            !since.contains(HIT),
                            "⭐ moving: not staggered — " + since + " (effects "
                                    + boss.abilities.getActiveEffects(null) + ", refused "
                                    + boss.abilities.getBlockedAbilityTags()
                                    + ", acting " + boss.abilities.hasTag(GameplayTag.of(AresMoves.ACTING)) + ")");
                    helper.assertTrue(boss.cut.size() == mark[1], "and her move not cut: " + boss.cut);
                })
                .thenSucceed();
    }

    @AfterBatch(batch = UNFLINCHING_BATCH)
    public static void afterUnflinching(ServerLevel level) {
        leave(level);
    }

    private static final String BROKEN_BATCH = "ares_boss_broken";

    /**
     * ⭐ <b>Her poise worn to nothing breaks her: down, then fighting on</b>: in the middle of a move, a blow wears her
     * poise by what got through her armour — not by the blow — and with some left she is not broken; the next, past what
     * was left, breaks her — her break the next thing started, her move cut, her tree in Broken, her eyes on nobody, no
     * move of hers started while she is down, and a blow then neither wears her poise nor staggers her; her break over,
     * she fights on. Every blow small enough to leave her above three fifths: her turn would cut the break.
     */
    @GameTest(template = "nav_area", batch = BROKEN_BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void herPoiseWornToNothingBreaksHerDownThenSheFightsOn(GameTestHelper helper) {
        Boss boss = boss(helper);
        ServerPlayer[] player = new ServerPlayer[1];
        int[] mark = new int[2];
        float[] health = new float[1];
        long[] down = new long[1];
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(boss.in(AresWitherQueenBoss.DORMANT), "asleep: " + boss.states()))
                .thenExecute(() -> {
                    boss.abilities.addLooseTag(GameplayTag.of(AresWitherQueenBoss.ENTERED));
                    // armour of Minecraft's own: what a blow takes is less than the blow
                    boss.body.getAttribute(Attributes.ARMOR).setBaseValue(10.0);
                    player[0] = player(helper, 4);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        boss.in(AresWitherQueenBoss.PHASE_ONE)
                                && boss.abilities.hasTag(GameplayTag.of(AresMoves.ACTING))
                                && PICKED.contains(boss.started.getLast()),
                        "in the middle of a move: " + boss.started))
                .thenExecute(() -> {
                    mark[0] = boss.started.size();
                    health[0] = boss.body.getHealth();
                    blow(helper, boss, player[0], 50f);
                    float took = health[0] - boss.body.getHealth();
                    helper.assertTrue(took > 0f && took < 49f, "the blow landed, armour taking some: " + took);
                    helper.assertTrue(
                            Math.abs(poise(boss) - (AresWitherQueenBoss.MAX_POISE - took)) < 1e-3f,
                            "⭐ her poise worn by what got through, not by the blow: " + poise(boss) + " after " + took);
                    helper.assertTrue(
                            !boss.started.subList(mark[0], boss.started.size()).contains(BREAK),
                            "⭐ and, some left, not broken: " + boss.started.subList(mark[0], boss.started.size()));
                    // damage nobody dealt — a fall, a fire
                    float worn = poise(boss);
                    health[0] = boss.body.getHealth();
                    boss.body.invulnerableTime = 0;
                    boss.body.hurt(helper.getLevel().damageSources().generic(), 4f);
                    helper.assertTrue(boss.body.getHealth() < health[0], "damage nobody dealt landed too");
                    helper.assertTrue(
                            poise(boss) == worn,
                            "⭐ but wore no poise, nobody having struck it: " + poise(boss) + " from " + worn);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        boss.abilities.hasTag(GameplayTag.of(AresMoves.ACTING))
                                && PICKED.contains(boss.started.getLast()),
                        "in the middle of a move: " + boss.started))
                .thenExecute(() -> {
                    mark[0] = boss.started.size();
                    mark[1] = boss.cut.size();
                    blow(helper, boss, player[0], poise(boss) + 20f);
                })
                .thenWaitUntil(
                        () -> helper.assertTrue(boss.in(AresWitherQueenBoss.BROKEN_STATE), "down: " + boss.states()))
                .thenExecute(() -> {
                    down[0] = helper.getTick();
                    List<String> since = boss.started.subList(mark[0], boss.started.size());
                    helper.assertTrue(
                            since.equals(List.of(BREAK)), "⭐ broken: her break the next thing started — " + since);
                    helper.assertTrue(boss.cut.size() > mark[1], "⭐ and the move she was in, cut: " + boss.cut);
                    helper.assertTrue(
                            !boss.in(AresWitherQueenBoss.ENGAGED) && boss.controller.getFocusActor() == null,
                            "⭐ her eyes on nobody: " + boss.states() + ", " + boss.controller.getFocusActor());
                    // whatever her poise is now — her break's to say, which the stand-in does not — a blow costs none
                    boss.abilities.attributes().setBase(AresWitherQueenBoss.POISE, 30f);
                    mark[0] = boss.started.size();
                    health[0] = boss.body.getHealth();
                    blow(helper, boss, player[0], 20f);
                    hit(boss);
                    helper.assertTrue(boss.body.getHealth() < health[0], "a blow while she is down landed");
                    helper.assertTrue(poise(boss) == 30f, "⭐ and cost her poise nothing: " + poise(boss));
                    helper.assertTrue(
                            boss.started.size() == mark[0],
                            "⭐ nor staggered her: " + boss.started.subList(mark[0], boss.started.size()));
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        boss.in(AresWitherQueenBoss.ENGAGED)
                                && boss.started.subList(mark[0], boss.started.size()).stream()
                                        .anyMatch(PICKED::contains),
                        "up again, fighting on: " + boss.states() + " " + boss.started))
                .thenExecute(() -> {
                    int first = mark[0];
                    while (!PICKED.contains(boss.started.get(first))) {
                        first++;
                    }
                    long after = boss.ticks.get(first) - down[0];
                    helper.assertTrue(
                            after >= BREAK_SECONDS * 20 - 2,
                            "⭐ no move of hers while she was down: the " + "first " + after + " ticks after");
                    helper.assertTrue(
                            !boss.started.contains(TURN),
                            "above three fifths throughout: no turn — " + boss.body.getHealth());
                })
                .thenSucceed();
    }

    @AfterBatch(batch = BROKEN_BATCH)
    public static void afterBroken(ServerLevel level) {
        leave(level);
    }

    private static final String BROKEN_WALKING = "ares_boss_broken_walking";

    /**
     * ⭐ <b>A walk up is given up for her break</b>: her path following on, a player twenty-four blocks off and the moves
     * that reach that far cooling, she walks up; broken on the way — which cuts no move, she is in none — she stops where
     * she is for the whole of her break, her eyes on nobody, and walks on after.
     */
    @GameTest(template = "nav_area", batch = BROKEN_WALKING, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aWalkUpIsGivenUpForHerBreak(GameTestHelper helper) {
        Boss boss = boss(helper, true);
        ServerPlayer[] player = new ServerPlayer[1];
        Vec3[] at = new Vec3[2];
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(boss.in(AresWitherQueenBoss.DORMANT), "asleep: " + boss.states()))
                .thenExecute(() -> {
                    boss.abilities.addLooseTag(GameplayTag.of(AresWitherQueenBoss.ENTERED));
                    for (String move : List.of("scythe", "biglaser", "skillb")) {
                        boss.abilities.addLooseTag(GameplayTag.of(AresMoves.COOLDOWN + "." + move));
                    }
                    player[0] = player(helper, 10);
                })
                .thenWaitUntil(
                        () -> helper.assertTrue(boss.in(AresWitherQueenBoss.PHASE_ONE), "fighting: " + boss.states()))
                .thenExecute(() -> {
                    standAhead(helper, player[0], 24);
                    at[0] = boss.body.position();
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        boss.in(AresWitherQueenBoss.APPROACH)
                                && boss.body.position().distanceTo(at[0]) > 3.0,
                        "walking up, three blocks of it: " + boss.states() + " " + boss.body.position()))
                .thenExecute(() -> send(boss, AresWitherQueenBoss.BREAK_EVENT))
                .thenWaitUntil(() -> helper.assertTrue(
                        boss.in(AresWitherQueenBoss.BROKEN_STATE), "⭐ broken on the way: down — " + boss.states()))
                // what a stop leaves of her speed, spent
                .thenIdle(3)
                .thenExecute(() -> at[1] = boss.body.position())
                .thenIdle(12)
                .thenExecute(() -> {
                    double moved = boss.body.position().distanceTo(at[1]);
                    helper.assertTrue(
                            boss.in(AresWitherQueenBoss.BROKEN_STATE) && moved < 0.2,
                            "⭐ down: not walking — " + moved + " blocks, " + boss.states());
                    helper.assertTrue(
                            boss.controller.getFocusActor() == null,
                            "her eyes on nobody: " + boss.controller.getFocusActor());
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        boss.in(AresWitherQueenBoss.APPROACH)
                                && boss.body.position().distanceTo(at[1]) > 1.0,
                        "⭐ up again: walking on — " + boss.states() + " " + boss.body.position()))
                .thenSucceed();
    }

    @AfterBatch(batch = BROKEN_WALKING)
    public static void afterBrokenWalking(ServerLevel level) {
        leave(level);
    }

    private static final String UNBROKEN = "ares_boss_unbroken";

    /**
     * ⭐ <b>Neither her entrance nor her turn is broken off</b>: her break's event during her entrance — which no blow gets
     * into, but anything may send it — and again during her turn to phase two, her break is refused; each plays out, and
     * phase two after; there, it comes.
     */
    @GameTest(template = "nav_area", batch = UNBROKEN, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void neitherHerEntranceNorHerTurnIsBrokenOff(GameTestHelper helper) {
        Boss boss = boss(helper);
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(boss.in(AresWitherQueenBoss.DORMANT), "asleep: " + boss.states()))
                .thenExecute(() -> player(helper, 4))
                .thenWaitUntil(() -> helper.assertTrue(
                        boss.in(AresWitherQueenBoss.INTRO_STATE) && boss.started.contains(INTRO),
                        "her entrance: " + boss.states() + " " + boss.started))
                .thenExecute(() -> send(boss, AresWitherQueenBoss.BREAK_EVENT))
                // ⚠️ ticks after, not the same one: her tree has not ticked yet the moment the event is sent, so being
                // in her entrance then says nothing
                .thenExecuteFor(
                        5,
                        () -> helper.assertTrue(
                                !boss.started.contains(BREAK) && boss.in(AresWitherQueenBoss.INTRO_STATE),
                                "⭐ her entrance not broken off: " + boss.states() + " " + boss.started))
                .thenWaitUntil(
                        () -> helper.assertTrue(boss.in(AresWitherQueenBoss.PHASE_ONE), "phase one: " + boss.states()))
                .thenExecute(() -> boss.body.setHealth(boss.body.getMaxHealth() * 0.55f))
                .thenWaitUntil(() -> helper.assertTrue(
                        boss.in(AresWitherQueenBoss.TURN_STATE)
                                && boss.started.getLast().equals(TURN),
                        "her turn: " + boss.states() + " " + boss.started))
                .thenExecute(() -> send(boss, AresWitherQueenBoss.BREAK_EVENT))
                .thenExecuteFor(
                        5,
                        () -> helper.assertTrue(
                                !boss.started.contains(BREAK) && boss.in(AresWitherQueenBoss.TURN_STATE),
                                "⭐ her turn not broken off: " + boss.states() + " " + boss.started))
                .thenWaitUntil(
                        () -> helper.assertTrue(boss.in(AresWitherQueenBoss.PHASE_TWO), "phase two: " + boss.states()))
                .thenExecute(() -> send(boss, AresWitherQueenBoss.BREAK_EVENT))
                .thenWaitUntil(() -> helper.assertTrue(
                        boss.started.contains(BREAK) && boss.in(AresWitherQueenBoss.BROKEN_STATE),
                        "⭐ in phase two, it comes: " + boss.states()))
                .thenSucceed();
    }

    @AfterBatch(batch = UNBROKEN)
    public static void afterUnbroken(ServerLevel level) {
        leave(level);
    }

    private static final String TURN_REFUSES = "ares_boss_turn_refuses";

    /**
     * ⭐ <b>Her turn cuts a stagger and refuses one, of itself</b> — its own Cancel and Block Abilities With Tag, not her
     * unflinching (which her turn's acting wakes too, and which is taken off here): a stagger running as her turn starts
     * is cut, and a blow's hit during it starts none.
     */
    @GameTest(template = "nav_area", batch = TURN_REFUSES, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void herTurnCutsAStaggerAndRefusesOne(GameTestHelper helper) {
        Boss boss = boss(helper);
        int[] mark = new int[1];
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(boss.in(AresWitherQueenBoss.DORMANT), "asleep: " + boss.states()))
                .thenExecute(() -> {
                    hit(boss);
                    helper.assertTrue(
                            boss.started.equals(List.of(HIT)), "asleep, not moving: staggered — " + boss.started);
                    for (ActiveEffect effect : List.copyOf(boss.abilities.active())) {
                        if (effect.def().id().equals(UNFLINCHING_REF)) {
                            boss.abilities.removeEffect(effect.handle());
                        }
                    }
                    helper.assertTrue(
                            boss.abilities.tryActivateAbilitiesByTag(
                                    GameplayTagContainer.ofNames(List.of(AresWitherQueenBoss.TURN_ABILITY)), true),
                            "her turn");
                    helper.assertTrue(
                            boss.cut.contains(HIT), "⭐ the stagger running as her turn starts, cut: " + boss.cut);
                    mark[0] = boss.started.size();
                    hit(boss);
                    List<String> since = boss.started.subList(mark[0], boss.started.size());
                    helper.assertTrue(
                            !since.contains(HIT),
                            "⭐ and a blow's hit during it starts none — her turn's own "
                                    + "refusal, her unflinching off: " + since);
                })
                .thenSucceed();
    }

    @AfterBatch(batch = TURN_REFUSES)
    public static void afterTurnRefuses(ServerLevel level) {
        leave(level);
    }

    private static final String BROKEN_INTO_TURN = "ares_boss_broken_into_turn";

    /**
     * ⭐ <b>One blow that breaks her and takes her to three fifths turns her</b>: in the middle of a move, a blow past her
     * poise and past two fifths of her health — her break the next thing started, her turn the one after it, cutting
     * it; she is never in Broken, and not down once her turn has her.
     */
    @GameTest(template = "nav_area", batch = BROKEN_INTO_TURN, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void oneBlowThatBreaksHerAndTakesHerToThreeFifthsTurnsHer(GameTestHelper helper) {
        Boss boss = boss(helper);
        ServerPlayer[] player = new ServerPlayer[1];
        int[] mark = new int[1];
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(boss.in(AresWitherQueenBoss.DORMANT), "asleep: " + boss.states()))
                .thenExecute(() -> {
                    boss.abilities.addLooseTag(GameplayTag.of(AresWitherQueenBoss.ENTERED));
                    player[0] = player(helper, 4);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        boss.in(AresWitherQueenBoss.PHASE_ONE)
                                && boss.abilities.hasTag(GameplayTag.of(AresMoves.ACTING))
                                && PICKED.contains(boss.started.getLast()),
                        "in the middle of a move: " + boss.started))
                .thenExecute(() -> {
                    mark[0] = boss.started.size();
                    blow(helper, boss, player[0], boss.body.getMaxHealth() / 2f);
                })
                .thenExecuteFor(
                        10,
                        () -> helper.assertTrue(
                                !boss.in(AresWitherQueenBoss.BROKEN_STATE), "⭐ never in Broken: " + boss.states()))
                .thenExecute(() -> {
                    List<String> since = boss.started.subList(mark[0], boss.started.size());
                    helper.assertTrue(since.equals(List.of(BREAK, TURN)), "⭐ broken, then her turn: " + since);
                    helper.assertTrue(boss.cut.contains(BREAK), "⭐ her break cut by it: " + boss.cut);
                    helper.assertTrue(
                            boss.in(AresWitherQueenBoss.TURN_STATE)
                                    && !boss.abilities.hasTag(GameplayTag.of(AresWitherQueenBoss.BROKEN)),
                            "turning, not down: " + boss.states());
                })
                .thenSucceed();
    }

    @AfterBatch(batch = BROKEN_INTO_TURN)
    public static void afterBrokenIntoTurn(ServerLevel level) {
        leave(level);
    }

    private static final String DOWN_INTO_TURN = "ares_boss_down_into_turn";

    /**
     * ⭐ <b>Down when her turn comes, she turns</b> — at three fifths her turn breaks off whatever she is doing, her break
     * too: broken above three fifths, then struck to just under while she is down, she is up for her turn, her break cut.
     */
    @GameTest(template = "nav_area", batch = DOWN_INTO_TURN, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void downWhenHerTurnComesSheTurns(GameTestHelper helper) {
        Boss boss = boss(helper);
        ServerPlayer[] player = new ServerPlayer[1];
        int[] mark = new int[1];
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(boss.in(AresWitherQueenBoss.DORMANT), "asleep: " + boss.states()))
                .thenExecute(() -> {
                    boss.abilities.addLooseTag(GameplayTag.of(AresWitherQueenBoss.ENTERED));
                    player[0] = player(helper, 4);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        boss.in(AresWitherQueenBoss.PHASE_ONE)
                                && boss.abilities.hasTag(GameplayTag.of(AresMoves.ACTING))
                                && PICKED.contains(boss.started.getLast()),
                        "in the middle of a move: " + boss.started))
                .thenExecute(() -> blow(helper, boss, player[0], AresWitherQueenBoss.MAX_POISE + 20f))
                .thenWaitUntil(
                        () -> helper.assertTrue(boss.in(AresWitherQueenBoss.BROKEN_STATE), "down: " + boss.states()))
                .thenExecute(() -> {
                    helper.assertTrue(
                            boss.body.getHealth() > boss.body.getMaxHealth() * AresWitherQueenBoss.PHASE_TWO_AT,
                            "broken above three fifths: " + boss.body.getHealth());
                    mark[0] = boss.started.size();
                    boss.body.setHealth(boss.body.getMaxHealth() * 0.55f);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        boss.in(AresWitherQueenBoss.TURN_STATE), "⭐ up for her turn: " + boss.states()))
                .thenExecute(() -> {
                    helper.assertTrue(
                            boss.started
                                    .subList(mark[0], boss.started.size())
                                    .getFirst()
                                    .equals(TURN),
                            "her turn the next thing started: " + boss.started.subList(mark[0], boss.started.size()));
                    helper.assertTrue(
                            boss.cut.contains(BREAK)
                                    && !boss.abilities.hasTag(GameplayTag.of(AresWitherQueenBoss.BROKEN)),
                            "⭐ her break cut by it: " + boss.cut);
                })
                .thenSucceed();
    }

    @AfterBatch(batch = DOWN_INTO_TURN)
    public static void afterDownIntoTurn(ServerLevel level) {
        leave(level);
    }

    // ---- back to sleep ----

    private static final String PLAYED_OUT = "ares_boss_played_out";

    /**
     * ⭐ <b>Her entrance is played out, and then, nobody left, she sleeps again — and makes it once</b>: the player gone to
     * creative as she makes it, she makes it all the same — the whole of it — then goes back to sleep, her bar hidden and
     * her eyes off them; the player back in survival, she wakes straight into the fight.
     */
    @GameTest(template = "nav_area", batch = PLAYED_OUT, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void herEntranceIsPlayedOutOnceAndWithNobodyLeftSheSleeps(GameTestHelper helper) {
        Boss boss = boss(helper);
        ServerPlayer player = player(helper, 8);
        long[] began = new long[1];
        helper.startSequence()
                .thenWaitUntil(() ->
                        helper.assertTrue(boss.in(AresWitherQueenBoss.INTRO_STATE), "her entrance: " + boss.states()))
                .thenExecute(() -> {
                    began[0] = boss.ticks.get(boss.started.indexOf(INTRO));
                    player.setGameMode(GameType.CREATIVE);
                })
                .thenIdle(10)
                .thenExecute(() -> helper.assertTrue(
                        boss.in(AresWitherQueenBoss.INTRO_STATE) && boss.bar.isVisible(),
                        "⭐ nobody left, her entrance still on: " + boss.states()))
                .thenWaitUntil(() ->
                        helper.assertTrue(boss.in(AresWitherQueenBoss.DORMANT), "then asleep again: " + boss.states()))
                .thenExecute(() -> {
                    long made = helper.getTick() - began[0];
                    helper.assertTrue(
                            made >= INTRO_SECONDS * 20 - 2, "⭐ after the whole of her entrance: " + made + " ticks");
                    helper.assertTrue(!boss.bar.isVisible(), "⭐ her bar hidden");
                    helper.assertTrue(
                            boss.controller.getFocusActor() == null,
                            "her eyes off them: " + boss.controller.getFocusActor());
                    helper.assertTrue(boss.picks().isEmpty(), "and never a move: " + boss.picks());
                    player.setGameMode(GameType.SURVIVAL);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        boss.in(AresWitherQueenBoss.PHASE_ONE), "the player back: fighting — " + boss.states()))
                .thenExecute(() -> helper.assertTrue(
                        boss.started.stream().filter(INTRO::equals).count() == 1,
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
                .thenWaitUntil(
                        () -> helper.assertTrue(boss.in(AresWitherQueenBoss.PHASE_ONE), "fighting: " + boss.states()))
                .thenExecute(() -> {
                    player.teleportTo(helper.getLevel(), player.getX(), player.getY() + 300, player.getZ(), 0f, 0f);
                    helper.getLevel().getChunkSource().move(player);
                    gone[0] = helper.getTick();
                })
                .thenIdle(100)
                .thenExecute(() -> helper.assertTrue(
                        boss.in(AresWitherQueenBoss.FIGHT),
                        "five seconds on, still fighting on what she remembers: " + boss.states()))
                .thenWaitUntil(
                        () -> helper.assertTrue(boss.in(AresWitherQueenBoss.DORMANT), "asleep: " + boss.states()))
                .thenExecute(() -> {
                    long after = helper.getTick() - gone[0];
                    helper.assertTrue(
                            after >= AresWitherQueenBoss.FORGETS_AFTER * 20 - 10,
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
                .thenWaitUntil(
                        () -> helper.assertTrue(boss.in(AresWitherQueenBoss.DORMANT), "asleep: " + boss.states()))
                .thenExecute(
                        () -> boss.body.hurt(helper.getLevel().damageSources().generic(), 1000f))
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

    private static final String DIES_DOWN = "ares_boss_dies_down";

    /**
     * ⭐ <b>Dying down, her break is cut</b>: her death cuts every move of hers, her break among them — besides her turn the
     * one thing that does. Her death on its own settings, stood in for; nothing else of the framework's cuts it, dying
     * clearing nothing by default ({@code es:clear_on_death}).
     */
    @GameTest(template = "nav_area", batch = DIES_DOWN, timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void dyingDownHerBreakIsCut(GameTestHelper helper) {
        Boss boss = boss(helper);
        boss.abilities.grantAbility(standIn(AresWitherQueenBoss.DEATH, AresWitherQueenBoss.deathSettings(), 2f), 1);
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(boss.in(AresWitherQueenBoss.DORMANT), "asleep: " + boss.states()))
                .thenExecute(() -> send(boss, AresWitherQueenBoss.BREAK_EVENT))
                .thenWaitUntil(() -> helper.assertTrue(
                        boss.abilities.hasTag(GameplayTag.of(AresWitherQueenBoss.BROKEN)), "down: " + boss.started))
                .thenExecute(
                        () -> boss.body.hurt(helper.getLevel().damageSources().generic(), 1000f))
                .thenWaitUntil(() -> helper.assertTrue(
                        boss.cut.contains(BREAK), "⭐ her break cut: cut " + boss.cut + ", started " + boss.started))
                .thenExecute(() -> helper.assertTrue(
                        boss.started.getLast().equals(AresWitherQueenBoss.DEATH), "by her death: " + boss.started))
                .thenSucceed();
    }

    @AfterBatch(batch = DIES_DOWN)
    public static void afterDiesDown(ServerLevel level) {
        leave(level);
    }

    // ---- her ----

    /**
     * The boss under test; every move she started — in order, with the tick each started on: a move of her combos by its
     * name, anything else by its ability's; every one cut short, the same way; and where each ultimate of hers was sent
     * to, its event's end point.
     */
    private record Boss(
            StudioLivingEntity body,
            AbilitySystemComponent abilities,
            StateTreeComponent tree,
            BossBarComponent bar,
            AIControllerComponent controller,
            AIPerceptionComponent perception,
            List<String> started,
            List<Long> ticks,
            List<String> cut,
            List<Vector3f> aimedAt,
            java.util.function.LongSupplier clock) {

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
        return boss(helper, walks, 0f);
    }

    /** The same, facing {@code yaw} — Minecraft's degrees — rather than south. */
    private static Boss boss(GameTestHelper helper, boolean walks, float yaw) {
        for (int x = 0; x < 32; x++) {
            for (int z = 0; z < 32; z++) {
                helper.setBlock(new BlockPos(x, DECK, z), Blocks.STONE.defaultBlockState());
            }
        }
        StudioLivingEntity body = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(X, DECK + 1, Z));
        Vec3 at = helper.absoluteVec(new Vec3(X + 0.5, DECK + 1, Z + 0.5));
        body.moveTo(at.x, at.y, at.z, yaw, 0f);
        body.setYBodyRot(yaw);
        body.setYHeadRot(yaw);
        StateTreeLogWatch.watch(helper, body);
        PrefabInstance instance = MoverPrefabs.giveBody(body, ESMountFlags.CONTROL_ONLY, library(), () -> {
            ESObject root = new ESObject("Boss");
            AbilitySystemComponent system = new AbilitySystemComponent();
            system.setAttributeSets(
                    List.of(VITALS_REF, AttributeSets.VITALS, AttributeSets.COMBAT, AttributeSets.VANILLA));
            root.addComponent(system);
            root.addComponent(new CharacterMovementComponent());
            // what plays her combos' stand-in montages
            root.addComponent(new AnimationBlueprintComponent());
            // where her big laser's warp target goes, as on her body (AresWitherQueenExample.body)
            root.addComponent(new com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent());
            AresWitherQueenBoss.addBrain(root, TREE_REF);
            AresWitherQueenBoss.addToughness(root, TOUGHNESS_REF);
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
        helper.assertTrue(
                abilities != null && tree != null && bar != null && controller != null && perception != null,
                "her ability system, tree, bar, controller and senses");
        // defined as each test starts: other tests clear the Java abilities between batches (resetForTests)
        standIns().forEach(def -> abilities.grantAbility(def, 1));
        List<String> started = new ArrayList<>();
        List<Long> ticks = new ArrayList<>();
        List<String> cut = new ArrayList<>();
        List<Vector3f> aimedAt = new ArrayList<>();
        // a combo's moves are told by its stand-in (ComboStandIn), not its ability's start and end
        abilities.onAbilityActivated(run -> {
            if (isCombo(run.spec().def().id())) {
                return;
            }
            started.add(nameOf(run.spec().def().id()));
            ticks.add(helper.getTick());
            if (run.event() != null
                    && AbilitySystemLibrary.targetDataHasEndPoint(run.event().targetData(), 0)) {
                aimedAt.add(
                        AbilitySystemLibrary.getTargetDataEndPoint(run.event().targetData(), 0));
            }
        });
        abilities.onAbilityEndedWithData(ended -> {
            if (ended.wasCancelled()
                    && !isCombo(ended.abilityThatEnded().spec().def().id())) {
                cut.add(nameOf(ended.abilityThatEnded().spec().def().id()));
            }
        });
        Boss boss = new Boss(
                body, abilities, tree, bar, controller, perception, started, ticks, cut, aimedAt, helper::getTick);
        BOSSES.put(abilities, boss);
        return boss;
    }

    /** Each boss by her ability system — what a combo's stand-in, which hears her moves, tells them to. */
    private static final Map<AbilitySystemComponent, Boss> BOSSES =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    /**
     * <b>Her combos' own code, stood in for</b>: every move she starts, and every one cut short — by something else, not
     * by the next move of its own combo — told to the boss whose ability system it runs on.
     */
    private static final class ComboStandIn implements com.lowdragmc.entitystudio.runtime.ability.GameplayAbility {

        @Override
        public void onActivate(com.lowdragmc.entitystudio.runtime.ability.AbilityActivation run) {}

        @Override
        public void onComboMoveStarted(
                com.lowdragmc.entitystudio.runtime.ability.AbilityActivation run, String move, String from) {
            Boss boss = BOSSES.get(run.system());
            if (boss != null) {
                boss.started().add(move);
                boss.ticks().add(boss.clock().getAsLong());
            }
        }

        @Override
        public void onComboMoveEnded(
                com.lowdragmc.entitystudio.runtime.ability.AbilityActivation run, String move, boolean interrupted) {
            Boss boss = BOSSES.get(run.system());
            if (boss != null && interrupted) {
                boss.cut().add(move);
            }
        }
    }

    /**
     * Her tree and her nodes, her own set, her toughness script and the effects it applies, as the example builds them,
     * in a library of the test's.
     */
    private static ESAssets library() {
        Map<String, CompoundTag> graphs = AresWitherQueenBoss.nodeGraphs(ROTATE_REF);
        Map<String, String> refs = new LinkedHashMap<>();
        Map<String, CompoundTag> byRef = new HashMap<>();
        graphs.forEach((name, graph) -> {
            String ref = NODE_REF + name.toLowerCase(Locale.ROOT);
            refs.put(name, ref);
            byRef.put(ref, graph);
        });
        CompoundTag tree = StateTreeCodec.write(AresWitherQueenBoss.tree(refs, graphs));
        CompoundTag toughness = AresWitherQueenBoss.toughnessScript(UNFLINCHING_REF, POISE_DAMAGE_REF);
        Map<String, EffectDef> effects = Map.of(
                UNFLINCHING_REF, AresWitherQueenBoss.unflinching().toDef(UNFLINCHING_REF),
                POISE_DAMAGE_REF, AresWitherQueenBoss.poiseDamage().toDef(POISE_DAMAGE_REF));
        AttributeSetDef vitals = AresWitherQueenBoss.vitals().toDef(VITALS_REF);
        // her two combo graphs as the example writes them — every box and arrow hers — over stand-in montages
        Map<String, String> montageRefs = new LinkedHashMap<>();
        Map<String, com.lowdragmc.entitystudio.core.montage.Montage> montages = new HashMap<>();
        for (AresMoves.Move move : AresMoves.MOVES) {
            String ref = MONTAGE_REF + move.name().toLowerCase(Locale.ROOT);
            montageRefs.put(move.name(), ref);
            montages.put(ref, standInMontage(move.name()));
        }
        Map<String, com.lowdragmc.entitystudio.core.combo.ComboGraph> combos = new HashMap<>();
        for (AresMoves.Kind kind : AresMoves.Kind.values()) {
            combos.put(comboRef(kind), AresWitherQueenExample.comboGraph(kind, montageRefs, Map.of(), ""));
        }
        return ESAssets.builder()
                .source(AssetSource.of(ESAssetKinds.STATE_TREE, ref -> TREE_REF.equals(ref) ? tree : null))
                .source(AssetSource.of(ESAssetKinds.STATE_TREE_NODE, byRef::get))
                .source(AssetSource.of(ESAssetKinds.SCRIPT, ref -> TOUGHNESS_REF.equals(ref) ? toughness : null))
                .source(AssetSource.of(ESAssetKinds.EFFECT, effects::get))
                .source(AssetSource.of(ESAssetKinds.ATTRIBUTE_SET, ref -> VITALS_REF.equals(ref) ? vitals : null))
                .source(AssetSource.of(ESAssetKinds.MONTAGE, montages::get))
                .source(AssetSource.of(
                        ESAssetKinds.CLIP,
                        ref -> STAND_IN_CLIP.equals(ref)
                                ? ESGameTestHelpers.constX(STAND_IN_CLIP, "spine", 0f, MOVE_SECONDS, false)
                                : null))
                .source(AssetSource.of(ESAssetKinds.SKELETON, ref -> ESGameTestHelpers.skeleton3()))
                .source(AssetSource.of(ESAssetKinds.COMBO_GRAPH, combos::get))
                .build();
    }

    /** The clip every stand-in montage plays — nothing moves. */
    private static final String STAND_IN_CLIP = "ares_boss_still";

    /** {@code move}'s montage, stood in for: {@link #MOVE_SECONDS} long — a light stage's next window open from {@link #WINDOW_OPENS}. */
    private static com.lowdragmc.entitystudio.core.montage.Montage standInMontage(String move) {
        List<com.lowdragmc.entitystudio.core.notify.NotifyEvent> windows = new ArrayList<>();
        if (CHAINED.contains(move)) {
            windows.add(com.lowdragmc.entitystudio.core.notify.NotifyEvent.state(
                    1,
                    WINDOW_OPENS,
                    MOVE_SECONDS - WINDOW_OPENS,
                    0,
                    com.lowdragmc.entitystudio.runtime.notify.ComboWindowNotify.named(AresMoves.NEXT)));
        }
        return ESGameTestHelpers.montageOf(
                "ares_boss_" + move,
                STAND_IN_CLIP,
                MOVE_SECONDS,
                com.lowdragmc.entitystudio.core.montage.Montage.defaultSections(),
                ESGameTestHelpers.noBlend(),
                true,
                windows.toArray(com.lowdragmc.entitystudio.core.notify.NotifyEvent[]::new));
    }

    private static String comboRef(AresMoves.Kind kind) {
        return COMBO_REF + AresWitherQueenExample.comboName(kind).toLowerCase(Locale.ROOT);
    }

    /**
     * Her entrance, her turn to phase two and her break — on her own settings, what each cuts and refuses as hers do —
     * her two combos on their own settings and graphs, over stand-in montages, her ultimate, started by its event, and
     * her hit reaction, by a blow's hit, stood in for.
     */
    private static List<AbilityDef> standIns() {
        List<AbilityDef> defs = new ArrayList<>();
        defs.add(standIn(INTRO, AresWitherQueenBoss.introSettings(), INTRO_SECONDS));
        defs.add(standIn(TURN, AresWitherQueenBoss.turnSettings(), TURN_SECONDS));
        defs.add(standIn(BREAK, AresWitherQueenBoss.breakSettings(), BREAK_SECONDS));
        for (AresMoves.Kind kind : AresMoves.Kind.values()) {
            defs.add(GameplayAbilities.define(
                    comboId(kind), AresWitherQueenExample.comboSettings(kind, comboRef(kind)), ComboStandIn::new));
        }
        defs.add(standIn(
                AresWitherQueenBoss.ULTIMATE,
                AresMoves.ULTIMATE_ABILITY,
                MOVE_SECONDS,
                null,
                List.of(AbilityTrigger.onEvent(AresMoves.ULTIMATE_AT))));
        defs.add(standIn(HIT, AresWitherQueenExample.hitSettings(), HIT_SECONDS));
        return defs;
    }

    private static String comboId(AresMoves.Kind kind) {
        return STAND_IN + AresWitherQueenExample.comboName(kind).toLowerCase(Locale.ROOT);
    }

    private static boolean isCombo(String id) {
        for (AresMoves.Kind kind : AresMoves.Kind.values()) {
            if (comboId(kind).equals(id)) {
                return true;
            }
        }
        return false;
    }

    /** One of hers on {@code settings} — what it carries, holds, cuts, refuses and is started by — {@code seconds} long. */
    private static AbilityDef standIn(String name, AbilitySettings settings, float seconds) {
        return GameplayAbilities.define(STAND_IN + name.toLowerCase(Locale.ROOT), settings, () -> run -> {
            WaitDelayTask over = WaitDelayTask.waitDelay(run, seconds);
            over.onFinish.add(nothing -> run.endAbility());
            run.beginTask(over);
        });
    }

    /**
     * An ability carrying {@code tag}, holding {@code state.ares.acting} for {@code seconds} — with {@code window}, that
     * window open from {@link #WINDOW_OPENS} in until it ends; started by {@code triggers} too.
     */
    private static AbilityDef standIn(
            String name, String tag, float seconds, @Nullable String window, @Nullable List<AbilityTrigger> triggers) {
        return GameplayAbilities.define(
                STAND_IN + name.toLowerCase(Locale.ROOT),
                new AbilitySettings(
                        GameplayTagContainer.ofNames(List.of(tag)),
                        null,
                        GameplayTagContainer.ofNames(List.of(AresMoves.ACTING)),
                        null,
                        null,
                        "",
                        "",
                        null,
                        triggers),
                () -> run -> {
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

    /** Her entrance, her turn, … — what a stand-in's id stands in for. */
    private static String nameOf(String id) {
        for (String move : List.of(INTRO, TURN, BREAK, HIT, AresWitherQueenBoss.DEATH, AresWitherQueenBoss.ULTIMATE)) {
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
        ServerPlayer player =
                new ServerPlayer(level.getServer(), level, cookie.gameProfile(), cookie.clientInformation());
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

    /**
     * {@code player} put {@code distance} blocks off where she stands now, the way Minecraft's yaw {@code way} points from
     * her, facing her. ⚠️ Where she stands now: a blow knocks her back a block.
     */
    private static void standToward(GameTestHelper helper, ServerPlayer player, Boss boss, double distance, float way) {
        double radians = Math.toRadians(way);
        Vec3 her = boss.body.position();
        player.teleportTo(
                helper.getLevel(),
                her.x - Math.sin(radians) * distance,
                her.y,
                her.z + Math.cos(radians) * distance,
                way + 180f,
                0f);
        helper.getLevel().getChunkSource().move(player);
    }

    /**
     * A blow from {@code player}, as their next swing would be: past the last blow's invulnerability, inside which
     * Minecraft swallows a blow no bigger than the last — and nothing would hear it.
     */
    private static void blow(GameTestHelper helper, Boss boss, ServerPlayer player, float amount) {
        boss.body.invulnerableTime = 0;
        boss.body.hurt(helper.getLevel().damageSources().playerAttack(player), amount);
    }

    /** {@code event} sent to her, as her guard's script or her toughness's sends it. */
    private static void send(Boss boss, String event) {
        boss.abilities.handleGameplayEvent(GameplayEventData.of(GameplayTag.of(event)));
    }

    /** A blow's hit, as her guard's script tells her of one that landed: what starts her hit reaction. */
    private static void hit(Boss boss) {
        send(boss, AresMoves.HIT_EVENT);
    }

    /** What is left of her poise. */
    private static float poise(Boss boss) {
        return boss.abilities.attributes().current(AresWitherQueenBoss.POISE);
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
