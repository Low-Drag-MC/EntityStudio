package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontageListener;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.warp.OffsetDirection;
import com.lowdragmc.entitystudio.core.warp.WarpTarget;
import com.lowdragmc.entitystudio.gui.editor.example.AresMoves;
import com.lowdragmc.entitystudio.gui.editor.example.AresWitherQueenBoss;
import com.lowdragmc.entitystudio.gui.editor.example.AresWitherQueenExample;
import com.lowdragmc.entitystudio.gui.editor.example.TargetHealthBars;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.MontageResource;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataHandle;
import com.lowdragmc.entitystudio.runtime.ability.TargetingLocation;
import com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent;
import com.lowdragmc.entitystudio.runtime.ai.perception.Teams;
import com.lowdragmc.entitystudio.runtime.combat.BossBarComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioBodied;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.RadialForceComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponent;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>The Wither Queen as a boss</b> (doc 52 §4.18.2, §4.19.10, §4.19.15–§4.19.17): built, set down asleep, woken by a
 * player walking up, her entrance — no blow getting through — her moves, her blows landing; the player stood behind her
 * between two moves, and she turns to them before the next — her feet stepping round on this client; her ultimate handed
 * to her at a point by its event (her brain's way to it), and started by its tag instead — aiming, which nobody puts
 * down; her phases — struck to 55% she breaks off and turns, two wither skeletons standing up beside her, then phase two,
 * and struck to a fifth her brain casts her ultimate at the player; her poise — a blow in the middle of a move staggers
 * her not, the next past what is left of it breaks her, down five seconds and fighting on after; and her death — the
 * tree stopped, the bar gone, the death played out and the body let go.
 *
 * <p>What is read is the server's: her tree's active states, her ability system, her bar, the player's health. The player
 * has a thousand health for the length of it, so her blows are felt and none is the last.
 */
@LDLRegisterClient(
        name = "es_ares_wither_queen_boss",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class AresWitherQueenBossScenario implements UIScenario {

    private static final String BUILT = "es.boss.built";
    private static final String BOSS = "es.boss.entity";
    /** Her moves' abilities, ref to move — and the abilities her server started, in order. */
    private static final String MOVE_OF = "es.boss.move_of";
    /** Her combos' moves by the name of the montage each plays; and how one is written among what she started. */
    private static final String COMBO_MOVE_OF = "es.boss.combo_move_of";

    private static final String COMBO_MOVE = "move:";
    private static final String STARTED = "es.boss.started";
    private static final String STRUCK_DOWN_AT = "es.boss.struck_down_at";
    private static final String DIFFICULTY = "es.boss.difficulty";
    private static final String HEALTH_BASE = "es.boss.health_base";
    /** The player's health while she fights: deep enough that no blow of hers is the last. */
    private static final float PLAYER_HEALTH = 1000f;
    /** Where she is set down, ahead of the player: past what wakes her. */
    private static final double ASLEEP_AT = 30;
    /** Where the player walks up to: within what wakes her. */
    private static final double WAKES_AT = 8;
    /** Where the player steps back to as she is struck down. */
    private static final double FALLS_AT = 6;
    /** How far past her the player looks, in degrees: what she does is beside them on screen, not behind their head. */
    private static final float LOOK_PAST = 20f;
    /** What a pick of hers starts — the rest of a light chain is the chain's own doing. */
    private static final Set<String> PICKED = AresWitherQueenBoss.PICKED;
    /** Past Minecraft's twenty ticks, when a dead body nothing holds is gone: hers is held. */
    private static final int HELD_TICKS = 30;
    /** Her death clip, 2.83 s, and the half second after it: her body goes no sooner, ticks. */
    private static final int GONE_NO_SOONER = 60;
    /**
     * Where her ultimate is handed to her by its event: this far off her, blocks, and this far off where she faces,
     * degrees — so its turn toward the point has something to turn.
     */
    // six of her blocks: she lunges some four as she turns, grown with her (AresWitherQueenBoss.SIZE) as her moves are
    private static final double ULTIMATE_AHEAD = 6 * AresWitherQueenBoss.SIZE;

    private static final double ULTIMATE_ASIDE = 60;
    private static final String SPOT = "es.boss.ultimate_spot";
    private static final String TURNED_OFF = "es.boss.ultimate_turned_off";
    /** The wither skeletons her turn to phase two stood up — taken away once seen, and as the scenario ends. */
    private static final String SUMMONED = "es.boss.summoned";
    /**
     * How far into her turn they stood up, and where she stood and faced then — together, as the first stands up: her
     * turn goes on moving her, and where she is a tick later puts both a block behind her.
     */
    private static final String SUMMONED_AT = "es.boss.summoned_at";

    private static final String SUMMONED_FACING = "es.boss.summoned_facing";
    private static final String SUMMONED_FROM = "es.boss.summoned_from";
    /**
     * How many abilities she had started as the last blow ({@link #blow}) landed; her health and poise before it, and
     * what it took.
     */
    private static final String STRUCK_AT = "es.boss.struck_at";

    private static final String BEFORE_BLOW = "es.boss.before_blow";
    /** How many moves she had picked as her ultimate ended, and as she was broken; the game time she went down. */
    private static final String PICKS_AFTER_ULTIMATE = "es.boss.picks_after_ultimate";

    private static final String PICKS_BEFORE_BREAK = "es.boss.picks_before_break";
    private static final String DOWN_AT = "es.boss.down_at";
    /** Where the player stood as her brain's ultimate began. */
    private static final String CAST_AT = "es.boss.cast_at";
    /**
     * How far off her, and how far round from where she faces, the player is stood for her to turn to; how many moves
     * she had picked then; the game time she was first and last seen turning; how far off the player she faced as her
     * next one started.
     */
    private static final double BEHIND = 3;

    private static final float BEHIND_ROUND = 130f;
    private static final String PICKS_BEFORE_TURN = "es.boss.picks_before_turn";
    private static final String FACE_AT = "es.boss.face_at";
    private static final String FACED_TILL = "es.boss.faced_till";
    private static final String OFF_AT_PICK = "es.boss.off_at_pick";
    /**
     * Her big laser; how far off her the player stands for it, and how far round they step once its beam is on; where
     * she faced then, the game time they stepped, and how far she had turned half a second and a second later.
     */
    private static final AresMoves.Move LASER = AresMoves.MOVES.stream()
            .filter(move -> "BigLaser".equals(move.name()))
            .findFirst()
            .orElseThrow();

    private static final double LASER_AT = 8;
    /** How far round the player steps under her beam — one she comes round to at her laser's rate before it ends. */
    private static final float LASER_ASIDE = 45f;

    private static final String LASER_FROM = "es.boss.laser_from";
    private static final String LASER_STEP_AT = "es.boss.laser_step_at";
    private static final String LASER_TURNED_HALF = "es.boss.laser_turned_half";
    private static final String LASER_TURNED = "es.boss.laser_turned";
    /**
     * The states her locomotion machine went through on this client, in order, a client tick at a time, while her turn
     * is watched — each with whether a move of hers was playing over it.
     */
    private static final List<String> FEET = new CopyOnWriteArrayList<>();

    private static final String UNDER_A_MOVE = " under a move";
    private static volatile int feetOf = -1;
    private static final Consumer<ClientTickEvent.Post> WATCH_FEET = event -> {
        var level = Minecraft.getInstance().level;
        Entity boss = level == null || feetOf < 0 ? null : level.getEntity(feetOf);
        AnimationBlueprintComponent blueprint =
                boss == null ? null : ESEntityRuntime.find(boss, AnimationBlueprintComponent.class);
        var instance = blueprint == null ? null : blueprint.instance();
        if (instance != null) {
            String now = instance.activeStateName()
                    + (blueprint.montages().instances().isEmpty() ? "" : UNDER_A_MOVE);
            if (FEET.isEmpty() || !FEET.getLast().equals(now)) {
                FEET.add(now);
            }
        }
    };
    private static final AresMoves.Move ULTIMATE = AresMoves.MOVES.stream()
            .filter(move -> "Ultimate".equals(move.name()))
            .findFirst()
            .orElseThrow();
    /** Where her ultimate's turn toward its point ends, seconds into it: its first warp window, the one that turns. */
    private static final float TURN_ENDS = ULTIMATE.aimed().warps().stream()
            .filter(AresMoves.Warp::turns)
            .findFirst()
            .orElseThrow()
            .to();

    @Override
    public void configure(ScenarioOptions options) {
        options.skipUnless(DevAssets.present(), DevAssets.MISSING);
        options.tags("entitystudio", "world", "ai", "abilities")
                .guiScale(2)
                .scenarioTimeoutMs(600_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.restorePlayerOnTeardown(s);
        s.teardown("stop watching her feet", ctx -> NeoForge.EVENT_BUS.unregister(WATCH_FEET));
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(1500).step("build the boss", ctx -> {
            AresWitherQueenBoss.Installed built = AresWitherQueenBoss.install();
            ctx.put(BUILT, built.prefabRef().toString());
            // by id, which is the ref lower-cased
            Map<String, String> moveOf = new HashMap<>();
            built.queen().abilities().forEach((move, ref) -> moveOf.put(ref.toLowerCase(Locale.ROOT), move));
            ctx.put(MOVE_OF, moveOf);
            // her combos' moves are no abilities: each is known by the montage it plays
            Map<String, String> comboMoveOf = new HashMap<>();
            for (AresMoves.Kind kind : AresMoves.Kind.values()) {
                for (AresMoves.Move move : AresMoves.comboMoves(kind)) {
                    Montage montage = AssetLookup.findByRef(
                            MontageResource.INSTANCE, built.queen().montages().get(move.name()));
                    if (montage != null) {
                        comboMoveOf.put(montage.name(), move.name());
                    }
                }
            }
            ctx.put(COMBO_MOVE_OF, comboMoveOf);
            ctx.log("prefab " + built.prefabRef() + ", tree " + built.treeRef() + ", nodes "
                    + built.nodes().keySet());
        });
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));
        EsUiTest.clearSubjects(s);

        s.teardownServer("her body and her summons away, the player's health and the difficulty back", sc -> {
            Entity boss = boss(sc);
            if (boss != null) {
                boss.discard();
            }
            discardSummoned(sc);
            Double base = sc.get(HEALTH_BASE);
            if (base != null) {
                sc.player().getAttribute(Attributes.MAX_HEALTH).setBaseValue(base);
                sc.player().setHealth(sc.player().getMaxHealth());
            }
            Difficulty was = sc.get(DIFFICULTY);
            if (was != null) {
                sc.server().setDifficulty(was, true);
            }
        });
        s.setGameMode(GameType.SURVIVAL)
                .server("open ground, a difficulty her blows count in, a deep health bar", sc -> {
                    var player = sc.player();
                    double x = player.getX() + 300, z = player.getZ() + 300;
                    int bx = Mth.floor(x), bz = Mth.floor(z);
                    sc.level().getChunk(bx >> 4, bz >> 4);
                    int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
                    player.connection.teleport(x, y, z, LOOK_PAST / 2, 0f);
                    sc.put(DIFFICULTY, sc.server().getWorldData().getDifficulty());
                    sc.server().setDifficulty(Difficulty.NORMAL, true);
                    var health = player.getAttribute(Attributes.MAX_HEALTH);
                    sc.put(HEALTH_BASE, health.getBaseValue());
                    health.setBaseValue(PLAYER_HEALTH);
                    player.setHealth(PLAYER_HEALTH);
                })
                .server("set her down " + (int) ASLEEP_AT + " blocks ahead, facing the player", sc -> {
                    var player = sc.player();
                    StudioBodied body = ESEntities.STUDIO_LIVING.get().create(sc.level());
                    if (body == null) {
                        throw new IllegalStateException("no studio_living");
                    }
                    Entity self = body.esSelf();
                    Vec3 at = player.position().add(0, 0, ASLEEP_AT);
                    // her ground loaded first: the height of a chunk not loaded yet is the bottom of the world, and she
                    // stood in the bedrock — unseen, and seeing nobody
                    sc.level().getChunk(Mth.floor(at.x) >> 4, Mth.floor(at.z) >> 4);
                    int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(at.x), Mth.floor(at.z));
                    self.moveTo(at.x, y, at.z, 180f, 0f);
                    // the body too, as vanilla's spawning does: her mover starts from the body's facing, and a body
                    // left
                    // facing elsewhere is pulled by vanilla to fifty degrees off where she looks — away from the player
                    ((LivingEntity) self).setYBodyRot(180f);
                    self.setYHeadRot(180f);
                    sc.level().addFreshEntity(self);
                    body.setPrefabRef(ResourceLocation.parse(sc.get(BUILT)));
                    sc.put(BOSS, self.getId());
                });
        s.step("behind the shoulder", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));

        s.timeoutMs(30_000).waitUntilServer("asleep: her tree Dormant, four hundred health, her bar on nobody", sc -> {
            Entity boss = boss(sc);
            BossBarComponent bar = bar(boss);
            return boss instanceof LivingEntity living
                    && states(boss).contains(AresWitherQueenBoss.DORMANT)
                    && living.getMaxHealth() == AresWitherQueenBoss.MAX_HEALTH
                    && living.getHealth() == AresWitherQueenBoss.MAX_HEALTH
                    && bar != null
                    && !bar.isVisible();
        });
        s.server("hear what she starts from now on", sc -> {
            List<String> started = new CopyOnWriteArrayList<>();
            sc.put(STARTED, started);
            AbilitySystems.of(boss(sc))
                    .onAbilityActivated(run -> started.add(run.spec().def().id()));
            // and every move of her combos, as its montage starts
            Map<String, String> comboMoveOf = sc.get(COMBO_MOVE_OF);
            ESEntityRuntime.find(boss(sc), AnimationBlueprintComponent.class)
                    .montages()
                    .addListener(new MontageListener() {
                        @Override
                        public void onMontageStarted(MontageInstance instance) {
                            String move = comboMoveOf.get(instance.montage().name());
                            if (move != null) {
                                started.add(COMBO_MOVE + move);
                            }
                        }
                    });
        });
        s.timeoutMs(10_000)
                .waitUntil("and on this client, where she was set down", ctx -> bar(clientBoss(ctx)) != null);
        s.waitMs(1_000).screenshot("10_asleep");

        s.server("walk up to her, " + (int) WAKES_AT + " blocks off and to one side", sc -> standOff(sc, WAKES_AT));
        s.timeoutMs(20_000).waitUntilServer("⭐ she wakes: the fight on, her bar on the player's screen", sc -> {
            Entity boss = boss(sc);
            BossBarComponent bar = bar(boss);
            return states(boss).contains(AresWitherQueenBoss.FIGHT)
                    && bar != null
                    && bar.isVisible()
                    && bar.getPlayers().contains(sc.player());
        });
        s.timeoutMs(10_000).waitUntilServer("⭐ her entrance plays", sc -> {
            AbilitySystemComponent system = AbilitySystems.of(boss(sc));
            return system != null
                    && system.hasTag(GameplayTag.of(AresMoves.ACTING))
                    && states(boss(sc)).contains(AresWitherQueenBoss.INTRO_STATE);
        });
        // the bar is part of the HUD a screenshot leaves out — its darkened sky is what shows
        s.timeoutMs(10_000)
                .waitUntil(
                        "and on this client: she is in sight, her bar drawn — the wither's darkened sky",
                        ctx -> clientBoss(ctx) != null
                                && ctx.mc().gui.getBossOverlay().shouldDarkenScreen());
        s.waitMs(1_500).screenshot("20_entrance");
        // nothing gets through to her while she makes her entrance — an Unreal boss's SetCanBeDamaged(false): not cut
        // into, not worn down, not staggered out of it before she has fought
        s.server("⭐ a blow in her entrance", sc -> blow(sc, 40f));
        s.waitMs(250)
                .checkServer(
                        "⭐ nothing got through: no health lost, her poise whole, no hit reaction, her "
                                + "entrance playing on",
                        sc -> {
                            sc.log("her health down " + took(sc) + ", her poise " + poise(sc)
                                    + ", started since the blow: " + sinceBlow(sc));
                            return took(sc) == 0f
                                    && poise(sc) == AresWitherQueenBoss.MAX_POISE
                                    && sinceBlow(sc).isEmpty()
                                    && states(boss(sc)).contains(AresWitherQueenBoss.INTRO_STATE);
                        });

        s.timeoutMs(90_000).waitUntilServer("⭐ into the fight: one of her moves picked, playing", sc -> {
            AbilitySystemComponent system = AbilitySystems.of(boss(sc));
            return states(boss(sc)).contains(AresWitherQueenBoss.PHASE_ONE)
                    && !picks(sc).isEmpty()
                    && system != null
                    && system.hasTag(GameplayTag.of(AresMoves.ACTING));
        });
        s.screenshot("30_a_move");
        // a move that held her for ever, or never let the tree know it was over, picks no second one
        s.timeoutMs(120_000)
                .waitUntilServer(
                        "⭐ and played out, the next one picked after it",
                        sc -> picks(sc).size() >= 2);
        s.timeoutMs(90_000)
                .waitUntilServer(
                        "⭐ and her blows land on the player", sc -> sc.player().getHealth() < PLAYER_HEALTH);
        // the worn queen hangs a health bar over whatever she strikes; the boss does not — the player has their hearts
        s.checkServer(
                "⭐ and hang no bar over the player's head",
                sc -> ESEntityRuntime.instance(sc.player(), TargetHealthBars.MOUNT) == null);
        s.server(
                "what she did",
                sc -> sc.log("her moves: " + picks(sc) + "; the player at "
                        + sc.player().getHealth()));

        // ⭐ turned to the player before a move (the user's report: one picked straight after the last, the player
        // behind
        // her, went off at nobody) — her brain stopped between moves, the player stood behind her and to one side (so
        // that
        // her turn has one way to go, the short way round to her right), started again
        s.server("her brain stopped, to stand the player behind her", sc -> tree(boss(sc))
                .stopLogic("the test"));
        s.timeoutMs(30_000).waitUntilServer("whatever she was doing over", sc -> !acting(sc));
        s.step("watch her feet on this client", ctx -> {
            FEET.clear();
            Entity boss = clientBoss(ctx);
            feetOf = boss == null ? -1 : boss.getId();
            NeoForge.EVENT_BUS.addListener(WATCH_FEET);
        });
        s.server(
                "the player " + (int) BEHIND + " blocks off her, " + (int) BEHIND_ROUND + "° round, her brain started "
                        + "again",
                sc -> {
                    Entity boss = boss(sc);
                    double way = Math.toRadians(facing(boss) + BEHIND_ROUND);
                    Vec3 there =
                            ground(sc, boss.position().add(new Vec3(-Math.sin(way), 0, Math.cos(way)).scale(BEHIND)));
                    sc.player().connection.teleport(there.x, there.y, there.z, facing(boss) + BEHIND_ROUND + 180f, 10f);
                    sc.log("she faces " + facing(boss) + "°, the player "
                            + offFrom(sc, sc.player().position()) + "° off it");
                    sc.put(PICKS_BEFORE_TURN, picks(sc).size());
                    tree(boss).startLogic();
                });
        s.timeoutMs(10_000).waitUntilServer("⭐ she turns to them first", sc -> {
            if (!states(boss(sc)).contains(AresWitherQueenBoss.FACE)) {
                return false;
            }
            sc.put(FACE_AT, sc.level().getGameTime());
            sc.put(FACED_TILL, sc.level().getGameTime());
            return true;
        });
        s.timeoutMs(10_000).waitUntilServer("then a move, as it starts", sc -> {
            if (states(boss(sc)).contains(AresWitherQueenBoss.FACE)) {
                sc.put(FACED_TILL, sc.level().getGameTime());
            }
            if (picks(sc).size() <= sc.<Integer>get(PICKS_BEFORE_TURN)) {
                return false;
            }
            float off = offFrom(sc, sc.player().position());
            sc.put(OFF_AT_PICK, off);
            sc.log("her " + picks(sc).getLast() + " started " + off + "° off the player, after turning "
                    + (sc.<Long>get(FACED_TILL) - sc.<Long>get(FACE_AT) + 1) + " ticks");
            return true;
        });
        s.checkServer("⭐ facing them as it starts", sc -> sc.<Float>get(OFF_AT_PICK) < 15f);
        // ⚠️ and turned there by her turn, not by giving up on it: the second she gives a turn ends facing them too
        s.checkServer(
                "⭐ by turning — well inside the second she gives it",
                sc -> sc.<Long>get(FACED_TILL) - sc.<Long>get(FACE_AT) + 1 < 12);
        // the model has no turn on the spot: the sideways walk stands in, the way she turns — round to her right, to a
        // player 130° to that side — on the copy this client draws. ⚠️ Which draws her two to five ticks behind the
        // server: watched until the move after the turn reaches it too, not until the server picked it
        s.timeoutMs(5_000).waitUntil("her move after the turn reaches this client", ctx -> {
            for (int i = 1; i < FEET.size(); i++) {
                if (FEET.get(i).endsWith(UNDER_A_MOVE) && !FEET.get(i - 1).endsWith(UNDER_A_MOVE)) {
                    return true;
                }
            }
            return false;
        });
        s.step("stop watching her feet", ctx -> NeoForge.EVENT_BUS.unregister(WATCH_FEET));
        s.check("⭐ her feet stepped round to the right as she turned, on this client", ctx -> {
            ctx.log("her locomotion on this client: " + FEET);
            return FEET.contains(AresWitherQueenExample.TURN_RIGHT) && !FEET.contains(AresWitherQueenExample.TURN_LEFT);
        });

        // ⭐ her big laser turns after the player as it fires, at no more than its rate (the user, 10-26: 实时更新朝向着
        // 玩家…以一定速率移动过去) — her brain stopped, the laser started by its name with her Track warp target on the
        // player as her brain's Track Target puts it, and the player stepped 90° round to her right once the beam is on
        s.server("her brain stopped, for her big laser by hand", sc -> tree(boss(sc))
                .stopLogic("the test"));
        s.timeoutMs(30_000).waitUntilServer("whatever she was doing over", sc -> !acting(sc));
        s.server("the player " + (int) LASER_AT + " blocks ahead of her; the laser started, its Track on them", sc -> {
            Entity boss = boss(sc);
            double way = Math.toRadians(facing(boss));
            Vec3 there = ground(sc, boss.position().add(new Vec3(-Math.sin(way), 0, Math.cos(way)).scale(LASER_AT)));
            sc.player().connection.teleport(there.x, there.y, there.z, facing(boss) + 180f, 0f);
            AbilitySystems.of(boss)
                    .removeActiveEffectsWithGrantedTags(GameplayTagContainer.ofNames(List.of(LASER.cooldownTag())));
            warping(sc)
                    .addOrUpdateWarpTargetFromEntity(
                            AresMoves.TRACK_TARGET, sc.player(), "", true, OffsetDirection.WORLD, new Vector3f(), 0f);
            AbilitySystems.of(boss).tryActivateComboAt(null, LASER.name());
        });
        s.timeoutMs(10_000)
                .waitUntilServer(
                        "its beam on",
                        sc -> into(sc, LASER.name()) >= LASER.beam().from());
        s.server("the player stepped " + (int) LASER_ASIDE + "° round to her right", sc -> {
            Entity boss = boss(sc);
            sc.put(LASER_FROM, facing(boss));
            sc.put(LASER_STEP_AT, sc.level().getGameTime());
            double way = Math.toRadians(facing(boss) + LASER_ASIDE);
            Vec3 there = ground(sc, boss.position().add(new Vec3(-Math.sin(way), 0, Math.cos(way)).scale(LASER_AT)));
            sc.player().connection.teleport(there.x, there.y, there.z, facing(boss) + LASER_ASIDE + 180f, 0f);
        });
        s.timeoutMs(5_000).waitUntilServer("half a second on", sc -> laserTurned(sc, 10, LASER_TURNED_HALF));
        s.timeoutMs(5_000).waitUntilServer("a second on", sc -> laserTurned(sc, 20, LASER_TURNED));
        // ⚠️ twice, and to a few degrees: an eased turn (the warp's default) spread over what is left of the window
        // would also be partway round a second on — about 36° — and also round by the beam's end
        s.checkServer("⭐ turning after them at its rate, steadily — not round to them at once, nor eased", sc -> {
            float[] half = sc.get(LASER_TURNED_HALF);
            float[] whole = sc.get(LASER_TURNED);
            sc.log("after the step she has turned " + half[0] + "° in " + (int) half[1] + " ticks and " + whole[0]
                    + "° in " + (int) whole[1] + " of " + LASER_ASIDE + " (rate " + AresMoves.LASER_TRACK_RATE
                    + "°/s)");
            return steady(half) && steady(whole);
        });
        s.timeoutMs(10_000).waitUntilServer("the beam about over", sc -> {
            float at = into(sc, LASER.name());
            return at < 0f || at >= LASER.beam().to() - 0.1f;
        });
        s.checkServer("⭐ and come round to them before the beam is over", sc -> {
            float off = offFrom(sc, sc.player().position());
            sc.log("as the beam ends she faces " + off + "° off the player");
            return off < 10f;
        });
        s.server("her Track taken off", sc -> warping(sc).removeWarpTarget(AresMoves.TRACK_TARGET));

        // ⭐ her brain's way to the ultimate (doc 52 §4.19.10, 2d-1): the event whose target data ends where it goes
        s.server("her brain stopped, to hand her the ultimate by hand", sc -> tree(boss(sc))
                .stopLogic("the test"));
        s.timeoutMs(30_000).waitUntilServer("whatever she was doing over", sc -> !acting(sc));
        // started by its tag — no event, no point — it aims as a key held does: a circle nobody puts down on her
        s.server("the ultimate started by its tag, with no event", sc -> AbilitySystems.of(boss(sc))
                .tryActivateAbilitiesByTag(GameplayTagContainer.ofNames(List.of(AresMoves.ULTIMATE_ABILITY)), true));
        s.timeoutMs(5_000)
                .waitUntilServer(
                        "⭐ it aims: a targeting actor out for a circle nobody puts down, nothing " + "played",
                        sc -> AbilitySystems.of(boss(sc)).spawnedTargetActors().size() == 1
                                && acting(sc)
                                && ultimate(sc) < 0f);
        s.server("its aim taken away", sc -> AbilitySystems.of(boss(sc)).targetCancel());
        s.timeoutMs(5_000).waitUntilServer("cancelled: nothing running, nothing cooling, no warp target", sc -> {
            AbilitySystemComponent system = AbilitySystems.of(boss(sc));
            return !acting(sc)
                    && !system.hasTag(GameplayTag.of(ULTIMATE.cooldownTag()))
                    && system.spawnedTargetActors().isEmpty()
                    && warping(sc).findWarpTarget(AresMoves.WARP_TARGET) == null;
        });
        s.server(
                "⭐ the ultimate at a spot " + (int) ULTIMATE_AHEAD + " blocks off her, " + (int) ULTIMATE_ASIDE
                        + "° off her facing, by its event",
                sc -> {
                    Entity boss = boss(sc);
                    double way = Math.toRadians(facing(boss) + ULTIMATE_ASIDE);
                    Vec3 spot = ground(
                            sc, boss.position().add(new Vec3(-Math.sin(way), 0, Math.cos(way)).scale(ULTIMATE_AHEAD)));
                    sc.put(SPOT, spot);
                    TargetDataHandle there =
                            TargetDataHandle.fromLocations(TargetingLocation.of(boss), TargetingLocation.literal(spot));
                    AbilitySystems.of(boss)
                            .handleGameplayEvent(new GameplayEventData(
                                    GameplayTag.of(AresMoves.ULTIMATE_AT),
                                    boss,
                                    boss,
                                    0f,
                                    null,
                                    null,
                                    null,
                                    there,
                                    null,
                                    null));
                });
        s.timeoutMs(5_000)
                .waitUntilServer(
                        "⭐ it plays — with no circle, nobody aiming it",
                        sc -> ultimate(sc) >= 0f
                                && AbilitySystems.of(boss(sc))
                                        .spawnedTargetActors()
                                        .isEmpty());
        s.checkServer("⭐ her warp targets: Aim at the spot, Aim Above straight over it", sc -> {
            WarpTarget aim = warping(sc).findWarpTarget(AresMoves.WARP_TARGET);
            WarpTarget above = warping(sc).findWarpTarget(AresMoves.WARP_TARGET_ABOVE);
            Vec3 spot = sc.get(SPOT);
            sc.log("Aim " + aim + ", Aim Above " + above + ", the spot " + spot);
            return aim != null
                    && above != null
                    && Math.abs(aim.x() - spot.x) < 1e-3
                    && Math.abs(aim.y() - spot.y) < 1e-3
                    && Math.abs(aim.z() - spot.z) < 1e-3
                    && Math.abs(above.x() - aim.x()) < 1e-3
                    && Math.abs(above.z() - aim.z()) < 1e-3
                    && above.y() - aim.y() > 3.0;
        });
        // Unreal's Facing: the target as seen from where she is (RootMotionModifier.cpp GetTargetRotation) — she lunges
        // some four blocks as she turns, so not as seen from where she stood. Read on the tick the window ends: after
        // it
        // she is carried on, not turned, and the point swings to her side
        s.timeoutMs(5_000).waitUntilServer("her turn toward it over", sc -> {
            if (ultimate(sc) < TURN_ENDS - 0.02f) {
                return false;
            }
            sc.put(TURNED_OFF, offFrom(sc, sc.get(SPOT)));
            sc.log("at " + ultimate(sc) + " s she faces " + offFrom(sc, sc.get(SPOT))
                    + "° off the spot, as seen from her");
            return true;
        });
        s.checkServer("⭐ turned to it: facing the spot", sc -> sc.<Float>get(TURNED_OFF) < 10f);
        s.timeoutMs(10_000).waitUntilServer("into the hover", sc -> ultimate(sc) > 2.6f);
        s.checkServer("⭐ carried there: above the spot, high", sc -> {
            Vec3 spot = sc.get(SPOT);
            Vec3 at = boss(sc).position();
            sc.log("she is at " + at + ", the spot " + spot + ": " + horizontal(at, spot) + " off it, "
                    + (at.y - spot.y) + " above");
            return horizontal(at, spot) < 1.0 && at.y - spot.y > 3.0;
        });
        s.checkServer("⭐ and the vortex rose at the spot", sc -> {
            Entity vortex = vortex(sc);
            sc.log("the vortex at " + (vortex == null ? null : vortex.position()));
            return vortex != null && horizontal(vortex.position(), sc.get(SPOT)) < 0.5;
        });
        s.screenshot("35_ultimate_by_event");
        // ⚠️ across the ground too: the clip drifts 2.4 back as it falls, which the last warp window takes out
        s.timeoutMs(10_000).waitUntilServer("past the slam", sc -> ultimate(sc) > 8.6f);
        s.checkServer("⭐ and the slam brought her down onto it", sc -> {
            Vec3 spot = sc.get(SPOT);
            Vec3 at = boss(sc).position();
            sc.log("she is at " + at + ": " + (at.y - spot.y) + " over the spot, " + horizontal(at, spot) + " off it");
            return Math.abs(at.y - spot.y) < 0.5 && horizontal(at, spot) < 1.0;
        });
        s.timeoutMs(20_000).waitUntilServer("the ultimate played out", sc -> !acting(sc) && ultimate(sc) < 0f);
        s.server("her brain started again, her ultimate's cooldown taken off for it", sc -> {
            AbilitySystems.of(boss(sc))
                    .removeActiveEffectsWithGrantedTags(GameplayTagContainer.ofNames(List.of(ULTIMATE.cooldownTag())));
            tree(boss(sc)).startLogic();
        });

        // ⭐ her phases (doc 52 §4.19.10, 2d-2): her own brain, from here on — the player back where she is in the
        // picture
        // (the vortex drew them off to one side)
        s.server("back " + (int) WAKES_AT + " blocks off her, looking past her", sc -> standOff(sc, WAKES_AT));
        s.timeoutMs(30_000)
                .waitUntilServer(
                        "fighting again, in phase one, in the middle of a move",
                        sc -> states(boss(sc)).contains(AresWitherQueenBoss.PHASE_ONE) && acting(sc));
        // a blow, as a player's would be — moving, she is not staggered; it empties her poise too, and breaks her
        s.server(
                "⭐ a blow takes her to 55% in the middle of it",
                sc -> {
                    LivingEntity boss = (LivingEntity) boss(sc);
                    blow(sc, Math.max(1f, boss.getHealth() - boss.getMaxHealth() * 0.55f));
                });
        s.timeoutMs(5_000)
                .waitUntilServer(
                        "⭐ she breaks off and turns: her turn playing",
                        sc -> playing(boss(sc), AresWitherQueenBoss.PREFIX + AresWitherQueenBoss.TURN));
        s.checkServer("⭐ her break, which the blow started, cut by her turn: not down, her poise whole", sc -> {
            AbilitySystemComponent system = AbilitySystems.of(boss(sc));
            sc.log("started since the blow: " + sinceBlow(sc) + ", her poise " + poise(sc));
            return !system.hasTag(GameplayTag.of(AresWitherQueenBoss.BROKEN))
                    && poise(sc) == AresWitherQueenBoss.MAX_POISE
                    && !playing(boss(sc), AresWitherQueenBoss.PREFIX + AresWitherQueenBoss.BREAK);
        });
        // ⚠️ before its summons: a blow then must not stagger her out of it — her turn, once begun, is not begun again.
        // Refused here by her unflinching too, her turn holding acting as her moves do: its own refusal is the
        // GameTest's
        // (herTurnCutsAStaggerAndRefusesOne). A player's next swing, past the first blow's invulnerability: inside it
        // Minecraft swallows a blow no bigger than the last, and a blow nothing hears staggers nobody
        s.server("another blow, before the summons", sc -> blow(sc, 4f));
        s.waitMs(250)
                .checkServer(
                        "⭐ the blow landed, and did not stagger her out of her turn: no hit reaction, "
                                + "still turning",
                        sc -> {
                            float took = took(sc);
                            sc.log("her health down " + took + ", started since the blow: " + sinceBlow(sc));
                            return took > 0f
                                    && !staggeredSinceBlow(sc)
                                    && playing(boss(sc), AresWitherQueenBoss.PREFIX + AresWitherQueenBoss.TURN);
                        });
        s.timeoutMs(5_000).waitUntilServer("⭐ two wither skeletons stand up beside her", sc -> {
            List<Entity> two = summoned(sc);
            // kept, to be taken away; and, as the first stands up, how far into her turn that was and where she faced
            sc.put(SUMMONED, two.stream().map(Entity::getUUID).toList());
            if (!two.isEmpty() && !sc.state().containsKey(SUMMONED_AT)) {
                sc.put(SUMMONED_AT, position(boss(sc), AresWitherQueenBoss.PREFIX + AresWitherQueenBoss.TURN));
                sc.put(SUMMONED_FACING, facing(boss(sc)));
                sc.put(SUMMONED_FROM, boss(sc).position());
            }
            return two.size() >= 2;
        });
        // ⚠️ to the block each stands on: a spawn takes a block, so up to half a block off the exact spot either way
        s.checkServer(
                "⭐ two, one either side of her — to her left and right, two and a half blocks out — at the swipe",
                sc -> {
                    List<Entity> two = summoned(sc);
                    Vec3 her = sc.get(SUMMONED_FROM);
                    double way = Math.toRadians(sc.<Float>get(SUMMONED_FACING));
                    Vec3 ahead = new Vec3(-Math.sin(way), 0, Math.cos(way));
                    float at = sc.get(SUMMONED_AT);
                    sc.log("at " + at + " s into her turn, she at " + her + " facing " + sc.<Float>get(SUMMONED_FACING)
                            + ", the skeletons at "
                            + two.stream().map(Entity::position).toList());
                    return two.size() == 2
                            && at >= AresWitherQueenBoss.SUMMON_AT - 0.1f
                            && two.stream().allMatch(one -> {
                                Vec3 off = one.position().subtract(her);
                                double along = off.x * ahead.x + off.z * ahead.z;
                                double aside = Math.sqrt(Math.max(0, off.x * off.x + off.z * off.z - along * along));
                                return Math.abs(along) < 1.0
                                        && Math.abs(aside - AresWitherQueenBoss.SUMMON_ASIDE) < 0.8;
                            })
                            && horizontal(two.get(0).position(), two.get(1).position()) > 3.5;
                });
        // ⭐ on her side (doc 52 §4.19.20): her blows leave them out and they leave her alone — by the turn's own graph,
        // Set Team to hers as each stands up
        s.checkServer("⭐ on her side: her team, and allies to vanilla both ways", sc -> {
            List<Entity> two = summoned(sc);
            Entity boss = boss(sc);
            GameplayTag hers = GameplayTag.of(AresWitherQueenBoss.TEAM);
            sc.log("her team " + Teams.teamOf(boss) + ", theirs "
                    + two.stream().map(Teams::teamOf).toList());
            return two.size() == 2
                    && Teams.teamOf(boss) == hers
                    && two.stream()
                            .allMatch(one -> Teams.teamOf(one) == hers && one.isAlliedTo(boss) && boss.isAlliedTo(one));
        });
        s.waitMs(1_000).screenshot("36_her_turn");
        // ⚠️ and taken away: what follows is hers and the player's — two more blades on the player would make the
        // timings below theirs
        s.server("her summons taken away", AresWitherQueenBossScenario::discardSummoned);
        s.timeoutMs(20_000)
                .waitUntilServer("then phase two", sc -> states(boss(sc)).contains(AresWitherQueenBoss.PHASE_TWO));
        s.server("struck to a fifth", sc -> {
            LivingEntity boss = (LivingEntity) boss(sc);
            boss.setHealth(boss.getMaxHealth() * 0.2f);
        });
        s.timeoutMs(120_000).waitUntilServer("⭐ berserk: her ultimate, her brain's own pick", sc -> {
            // where the player stood as she cast it: what she casts at — they are knocked about after
            sc.put(CAST_AT, sc.player().position());
            return states(boss(sc)).contains(AresWitherQueenBoss.PHASE_THREE) && ultimate(sc) >= 0f;
        });
        s.timeoutMs(10_000).waitUntilServer("into its hover", sc -> ultimate(sc) > 2.6f);
        s.checkServer("⭐ at the player: the vortex where they stood as she cast it", sc -> {
            Vec3 castAt = sc.get(CAST_AT);
            List<Entity> there = vortices(sc).stream()
                    .filter(vortex -> horizontal(vortex.position(), castAt) < 1.0)
                    .toList();
            sc.log("vortices at " + vortices(sc).stream().map(Entity::position).toList() + ", the player at " + castAt
                    + " as she cast it");
            return there.size() == 1;
        });
        s.screenshot("37_berserk");
        s.timeoutMs(20_000).waitUntilServer("her ultimate played out", sc -> {
            sc.put(PICKS_AFTER_ULTIMATE, picks(sc).size());
            return ultimate(sc) < 0f;
        });
        s.timeoutMs(60_000)
                .waitUntilServer(
                        "⭐ and she fights on after it: a move of hers picked",
                        sc -> picks(sc).size() > sc.<Integer>get(PICKS_AFTER_ULTIMATE));

        // ⭐ her poise (doc 52 §4.19.10, 2d-3): no blow staggers her while she moves; worn to nothing she is down five
        // seconds, and fights on after — three quarters of her health back first, for the blows to wear her poise and
        // not end her
        s.server("three quarters of her health back", sc -> {
            LivingEntity boss = (LivingEntity) boss(sc);
            boss.setHealth(boss.getMaxHealth() * 0.75f);
        });
        s.timeoutMs(30_000).waitUntilServer("in the middle of a move of hers", AresWitherQueenBossScenario::acting);
        s.server("⭐ a blow in the middle of it", sc -> blow(sc, 45f));
        s.waitMs(250).checkServer("⭐ it landed and wore her poise by what got through — and staggered her not", sc -> {
            float took = took(sc);
            float poiseBefore = sc.<float[]>get(BEFORE_BLOW)[1];
            sc.log("her health down " + took + ", her poise " + poiseBefore + " -> " + poise(sc)
                    + ", started since the blow: " + sinceBlow(sc));
            return took > 0f && Math.abs(poise(sc) - (poiseBefore - took)) < 1e-3f && !staggeredSinceBlow(sc);
        });
        s.server("⭐ another, past what is left of it", sc -> {
            sc.put(PICKS_BEFORE_BREAK, picks(sc).size());
            blow(sc, poise(sc) + 30f);
        });
        s.timeoutMs(2_000)
                .waitUntilServer(
                        "⭐ broken: her break playing, her tree down",
                        sc -> playing(boss(sc), AresWitherQueenBoss.PREFIX + AresWitherQueenBoss.BREAK)
                                && states(boss(sc)).contains(AresWitherQueenBoss.BROKEN_STATE));
        s.checkServer("⭐ the move she was in cut, her eyes on nobody, her poise whole again", sc -> {
            sc.put(DOWN_AT, sc.level().getGameTime());
            AIControllerComponent controller = ESEntityRuntime.find(boss(sc), AIControllerComponent.class);
            Entity focus = controller == null ? null : controller.getFocusActor();
            sc.log("acting " + acting(sc) + ", her focus " + focus + ", her poise " + poise(sc));
            return !acting(sc) && controller != null && focus == null && poise(sc) == AresWitherQueenBoss.MAX_POISE;
        });
        // she stays where she went down: the player stood where she is in the picture
        s.server("off to one side of her, looking past her", sc -> standOff(sc, FALLS_AT));
        s.server("a blow while she is down", sc -> blow(sc, 10f));
        s.waitMs(250)
                .checkServer("⭐ down: it landed, cost her poise nothing, staggered her not, started nothing", sc -> {
                    float took = took(sc);
                    sc.log("her health down " + took + ", her poise " + poise(sc) + ", started since the blow: "
                            + sinceBlow(sc));
                    return took > 0f
                            && poise(sc) == sc.<float[]>get(BEFORE_BLOW)[1]
                            && sinceBlow(sc).isEmpty()
                            && picks(sc).size() == sc.<Integer>get(PICKS_BEFORE_BREAK)
                            && playing(boss(sc), AresWitherQueenBoss.PREFIX + AresWitherQueenBoss.BREAK);
                });
        s.waitMs(1_000).screenshot("38_broken");
        // ⚠️ her model is drawn floating — read where she is, not the picture: a flying move her break cut lands her
        s.checkServer("⭐ down on the ground, walking — not left in the air", sc -> {
            Entity boss = boss(sc);
            MovementComponent mover = ESEntityRuntime.find(boss, MovementComponent.class);
            double over = boss.getY() - ground(sc, boss.position()).y;
            String mode = mover == null ? null : mover.getMovementModeName();
            sc.log("down at " + boss.position() + ", " + over + " over the ground, moving " + mode);
            return Math.abs(over) < 0.1 && MovementModes.WALKING.equals(mode);
        });
        s.timeoutMs(10_000)
                .waitUntilServer(
                        "up again: her break over",
                        sc -> !playing(boss(sc), AresWitherQueenBoss.PREFIX + AresWitherQueenBoss.BREAK));
        s.checkServer("⭐ down about five seconds", sc -> {
            long down = sc.level().getGameTime() - sc.<Long>get(DOWN_AT);
            sc.log(down + " ticks down");
            return down >= 90;
        });
        s.timeoutMs(30_000)
                .waitUntilServer(
                        "⭐ and she fights on: a move of hers picked",
                        sc -> picks(sc).size() > sc.<Integer>get(PICKS_BEFORE_BREAK));

        // back off to one side first, so that she falls beside the player in the picture rather than behind them
        s.server("step back from her", sc -> standOff(sc, FALLS_AT));
        s.server("strike her down", sc -> {
            var player = sc.player();
            sc.put(STRUCK_DOWN_AT, sc.level().getGameTime());
            ((LivingEntity) boss(sc)).hurt(sc.level().damageSources().playerAttack(player), 100_000f);
        });
        s.timeoutMs(5_000)
                .waitUntilServer("⭐ dead: her tree stopped, her bar off the screen, her death playing", sc -> {
                    Entity boss = boss(sc);
                    BossBarComponent bar = bar(boss);
                    AbilitySystemComponent system = AbilitySystems.of(boss);
                    return boss instanceof LivingEntity living
                            && living.isDeadOrDying()
                            && states(boss).isEmpty()
                            && bar != null
                            && !bar.isVisible()
                            && system != null
                            && system.hasTag(EsGameplayTags.STATE_DYING);
                });
        s.timeoutMs(5_000)
                .waitUntil(
                        "and on this client: her bar gone, her body dying",
                        ctx -> !ctx.mc().gui.getBossOverlay().shouldDarkenScreen()
                                && clientBoss(ctx) instanceof LivingEntity living
                                && living.isDeadOrDying());
        s.waitMs(1_500).screenshot("40_death");
        // Minecraft takes a dead body twenty ticks on: hers is held while her death plays
        s.timeoutMs(5_000).waitUntilServer("⭐ " + HELD_TICKS + " ticks on, her body held, her death playing", sc -> {
            Entity boss = boss(sc);
            AbilitySystemComponent system = AbilitySystems.of(boss);
            return ticksSinceStruckDown(sc) >= HELD_TICKS
                    && boss != null
                    && system != null
                    && system.hasTag(EsGameplayTags.STATE_DYING)
                    && playing(boss, AresWitherQueenBoss.PREFIX + AresWitherQueenBoss.DEATH);
        });
        s.timeoutMs(15_000).waitUntilServer("⭐ and her body goes once her death has played", sc -> boss(sc) == null);
        s.checkServer("not before: her death clip and the beat after it", sc -> {
            sc.log(ticksSinceStruckDown(sc) + " ticks after she was struck down");
            return ticksSinceStruckDown(sc) >= GONE_NO_SOONER;
        });
    }

    /**
     * Her moves the server has started since she was set down, in order — the ones a pick starts: her entrance and
     * the rest of a light chain left out.
     */
    private static List<String> picks(ServerContext sc) {
        List<String> started = sc.get(STARTED);
        Map<String, String> moveOf = sc.get(MOVE_OF);
        List<String> picks = new ArrayList<>();
        for (String id : started) {
            String move = id.startsWith(COMBO_MOVE)
                    ? id.substring(COMBO_MOVE.length())
                    : moveOf.get(id.toLowerCase(Locale.ROOT));
            if (move != null && PICKED.contains(move)) {
                picks.add(move);
            }
        }
        return picks;
    }

    private static long ticksSinceStruckDown(ServerContext sc) {
        Long at = sc.get(STRUCK_DOWN_AT);
        return at == null ? 0L : sc.level().getGameTime() - at;
    }

    /** Whether {@code montage} is playing on {@code boss}, on the server. */
    private static boolean playing(Entity boss, String montage) {
        AnimationBlueprintComponent blueprint = ESEntityRuntime.find(boss, AnimationBlueprintComponent.class);
        return blueprint != null
                && blueprint.montages().instances().stream()
                        .anyMatch(instance -> instance.isActive()
                                && montage.equals(instance.montage().name()));
    }

    /** How far into the montage named {@code montage} she is, seconds — or -1 when it is not playing. */
    private static float position(Entity boss, String montage) {
        AnimationBlueprintComponent blueprint = ESEntityRuntime.find(boss, AnimationBlueprintComponent.class);
        return blueprint == null
                ? -1f
                : blueprint.montages().instances().stream()
                        .filter(instance -> instance.isActive()
                                && montage.equals(instance.montage().name()))
                        .map(instance -> instance.position())
                        .findFirst()
                        .orElse(-1f);
    }

    /** How far into her ultimate's montage she is on the server, seconds — or -1 when it is not playing. */
    private static float ultimate(ServerContext sc) {
        return into(sc, "Ultimate");
    }

    /**
     * Once {@code ticks} have gone since the player stepped aside of her laser: how far she has turned since, and the
     * ticks it took, put under {@code key}.
     */
    private static boolean laserTurned(ServerContext sc, int ticks, String key) {
        long gone = sc.level().getGameTime() - sc.<Long>get(LASER_STEP_AT);
        if (gone < ticks) {
            return false;
        }
        sc.put(key, new float[] {Mth.wrapDegrees(facing(boss(sc)) - sc.<Float>get(LASER_FROM)), gone});
        return true;
    }

    /** Whether a turn {@link #laserTurned} measured is the laser's rate over its ticks, to a few degrees. */
    private static boolean steady(float[] turned) {
        return Math.abs(turned[0] - AresMoves.LASER_TRACK_RATE * turned[1] / 20f) < 5f;
    }

    /** How far into the montage of her move {@code move} she is on the server, seconds — or -1 when it is not playing. */
    private static float into(ServerContext sc, String move) {
        AnimationBlueprintComponent blueprint = ESEntityRuntime.find(boss(sc), AnimationBlueprintComponent.class);
        // her moves are the queen's built at her size, named from that build
        String name = AresWitherQueenBoss.BODY_PREFIX + move;
        return blueprint == null
                ? -1f
                : blueprint.montages().instances().stream()
                        .filter(instance -> instance.isActive()
                                && name.equals(instance.montage().name()))
                        .map(instance -> instance.position())
                        .findFirst()
                        .orElse(-1f);
    }

    /** Whether a move of hers is running on the server. */
    private static boolean acting(ServerContext sc) {
        AbilitySystemComponent system = AbilitySystems.of(boss(sc));
        return system != null && system.hasTag(GameplayTag.of(AresMoves.ACTING));
    }

    /** The vortex her ultimate raised, on the server — the body carrying a Radial Force — or null. */
    @Nullable
    private static Entity vortex(ServerContext sc) {
        List<Entity> all = vortices(sc);
        return all.isEmpty() ? null : all.getFirst();
    }

    /** Every vortex standing, on the server. */
    private static List<Entity> vortices(ServerContext sc) {
        List<Entity> found = new ArrayList<>();
        for (Entity entity : sc.level().getAllEntities()) {
            if (entity instanceof StudioBodied body
                    && !entity.isRemoved()
                    && ESEntityRuntime.find(body.esSelf(), RadialForceComponent.class) != null) {
                found.add(entity);
            }
        }
        return found;
    }

    /**
     * A blow from the player, as their next swing would be: past the last blow's invulnerability, inside which Minecraft
     * swallows a blow no bigger than the last and nothing hears it. What she had started, her poise before it, and her
     * health before and just after it — not when it is read: a heal of hers can land in between — kept for what follows
     * to be read against.
     */
    private static void blow(ServerContext sc, float amount) {
        LivingEntity boss = (LivingEntity) boss(sc);
        sc.put(STRUCK_AT, sc.<List<String>>get(STARTED).size());
        float health = boss.getHealth();
        float poise = poise(sc);
        boss.invulnerableTime = 0;
        boss.hurt(sc.level().damageSources().playerAttack(sc.player()), amount);
        sc.put(BEFORE_BLOW, new float[] {health, poise, health - boss.getHealth()});
    }

    /** How much of her health the last blow took, as it landed. */
    private static float took(ServerContext sc) {
        return sc.<float[]>get(BEFORE_BLOW)[2];
    }

    /** What she has started since the last blow. */
    private static List<String> sinceBlow(ServerContext sc) {
        List<String> started = sc.get(STARTED);
        return List.copyOf(started.subList(sc.<Integer>get(STRUCK_AT), started.size()));
    }

    /** Whether her hit reaction is among what she has started since the last blow. */
    private static boolean staggeredSinceBlow(ServerContext sc) {
        Map<String, String> moveOf = sc.get(MOVE_OF);
        return sinceBlow(sc).stream()
                .anyMatch(id -> AresWitherQueenExample.HIT_REACT.equals(moveOf.get(id.toLowerCase(Locale.ROOT))));
    }

    /** What is left of her poise, on the server. */
    private static float poise(ServerContext sc) {
        return AbilitySystems.of(boss(sc)).attributes().current(AresWitherQueenBoss.POISE);
    }

    /** The wither skeletons her turn stood up ({@link #SUMMONED}), taken away. */
    private static void discardSummoned(ServerContext sc) {
        List<UUID> summoned = sc.get(SUMMONED);
        if (summoned != null) {
            for (UUID id : summoned) {
                Entity one = sc.level().getEntity(id);
                if (one != null) {
                    one.discard();
                }
            }
        }
    }

    /** Minecraft's wither skeletons standing within six blocks of her, on the server. */
    private static List<Entity> summoned(ServerContext sc) {
        Entity boss = boss(sc);
        return boss == null
                ? List.of()
                : List.copyOf(sc.level()
                        .getEntities(
                                EntityType.WITHER_SKELETON,
                                boss.getBoundingBox().inflate(6),
                                Entity::isAlive));
    }

    /** {@code at} put down on the ground there — the world here is not flat. */
    private static Vec3 ground(ServerContext sc, Vec3 at) {
        int bx = Mth.floor(at.x), bz = Mth.floor(at.z);
        sc.level().getChunk(bx >> 4, bz >> 4);
        return new Vec3(at.x, sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz), at.z);
    }

    private static double horizontal(Vec3 a, Vec3 b) {
        return Math.hypot(a.x - b.x, a.z - b.z);
    }

    private static MotionWarpingComponent warping(ServerContext sc) {
        MotionWarpingComponent warping = ESEntityRuntime.find(boss(sc), MotionWarpingComponent.class);
        if (warping == null) {
            throw new IllegalStateException("no motion warping on her");
        }
        return warping;
    }

    /** How far, degrees, she faces off {@code point} — the spot her ultimate was handed, the player — as seen from her. */
    private static float offFrom(ServerContext sc, Vec3 point) {
        Vec3 at = boss(sc).position();
        float wanted = (float) Math.toDegrees(Math.atan2(-(point.x - at.x), point.z - at.z));
        return Math.abs(Mth.wrapDegrees(facing(boss(sc)) - wanted));
    }

    /** Where she faces, degrees — her mover's yaw, which her moves' root motion turns. */
    private static float facing(Entity boss) {
        MovementComponent mover = ESEntityRuntime.drivingMover(boss);
        return mover == null ? ((LivingEntity) boss).yBodyRot : mover.yaw();
    }

    private static StateTreeComponent tree(Entity boss) {
        StateTreeComponent tree = ESEntityRuntime.find(boss, StateTreeComponent.class);
        if (tree == null) {
            throw new IllegalStateException("her brain is not on her");
        }
        return tree;
    }

    /**
     * The player {@code distance} off her on the ground to one side, looking {@link #LOOK_PAST} past her — beside them
     * on screen rather than behind their head.
     */
    private static void standOff(ServerContext sc, double distance) {
        Entity boss = boss(sc);
        double side = distance / Math.sqrt(2);
        double x = boss.getX() - side, z = boss.getZ() - side;
        sc.level().getChunk(Mth.floor(x) >> 4, Mth.floor(z) >> 4);
        int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(x), Mth.floor(z));
        float yaw = (float) Math.toDegrees(Math.atan2(-(boss.getX() - x), boss.getZ() - z));
        sc.player().connection.teleport(x, y, z, yaw + LOOK_PAST, 10f);
    }

    @Nullable
    private static Entity boss(ServerContext sc) {
        Integer id = sc.get(BOSS);
        return id == null ? null : sc.level().getEntity(id);
    }

    /** This client's copy of her. */
    @Nullable
    private static Entity clientBoss(TestContext ctx) {
        Integer id = ctx.get(BOSS);
        return id == null || ctx.mc().level == null ? null : ctx.mc().level.getEntity(id);
    }

    @Nullable
    private static BossBarComponent bar(@Nullable Entity boss) {
        return boss == null ? null : ESEntityRuntime.find(boss, BossBarComponent.class);
    }

    private static List<String> states(@Nullable Entity boss) {
        StateTreeComponent tree = boss == null ? null : ESEntityRuntime.find(boss, StateTreeComponent.class);
        return tree == null ? List.of() : tree.getActiveStateNames();
    }
}
