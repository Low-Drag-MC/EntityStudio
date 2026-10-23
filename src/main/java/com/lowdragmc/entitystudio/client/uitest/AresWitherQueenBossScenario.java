package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.gui.editor.example.AresMoves;
import com.lowdragmc.entitystudio.gui.editor.example.AresWitherQueenBoss;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.combat.BossBarComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioBodied;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponent;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.client.CameraType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * <b>The Wither Queen as a boss, phase one</b> (doc 52 §4.18.2, 1e): built, set down asleep, woken by a player walking up,
 * her entrance, her moves, her blows landing, and her death — the tree stopped, the bar gone, the death played out and
 * the body let go.
 *
 * <p>What is read is the server's: her tree's active states, her ability system, her bar, the player's health. The player
 * has a thousand health for the length of it, so her blows are felt and none is the last.
 */
@LDLRegisterClient(name = "es_ares_wither_queen_boss", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class AresWitherQueenBossScenario implements UIScenario {

    private static final String BUILT = "es.boss.built";
    private static final String BOSS = "es.boss.entity";
    /** Her moves' abilities, ref to move — and the abilities her server started, in order. */
    private static final String MOVE_OF = "es.boss.move_of";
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
    private static final Set<String> PICKED = Set.of("Light1", "Heavy", "SkillA", "SkillB", "SkillC", "Dash", "Scythe",
            "BigLaser");
    /** Past Minecraft's twenty ticks, when a dead body nothing holds is gone: hers is held. */
    private static final int HELD_TICKS = 30;
    /** Her death clip, 2.83 s, and the half second after it: her body goes no sooner, ticks. */
    private static final int GONE_NO_SOONER = 60;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "ai", "abilities").guiScale(2).scenarioTimeoutMs(600_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.restorePlayerOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(1500).step("build the boss", ctx -> {
            AresWitherQueenBoss.Installed built = AresWitherQueenBoss.install();
            ctx.put(BUILT, built.prefabRef().toString());
            // by id, which is the ref lower-cased
            Map<String, String> moveOf = new HashMap<>();
            built.queen().abilities().forEach((move, ref) -> moveOf.put(ref.toLowerCase(Locale.ROOT), move));
            ctx.put(MOVE_OF, moveOf);
            ctx.log("prefab " + built.prefabRef() + ", tree " + built.treeRef() + ", nodes " + built.nodes().keySet());
        });
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));
        EsUiTest.clearSubjects(s);

        s.teardownServer("her body away, the player's health and the difficulty back", sc -> {
            Entity boss = boss(sc);
            if (boss != null) {
                boss.discard();
            }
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
                    // the body too, as vanilla's spawning does: her mover starts from the body's facing, and a body left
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
            return boss instanceof LivingEntity living && states(boss).contains(AresWitherQueenBoss.DORMANT)
                    && living.getMaxHealth() == AresWitherQueenBoss.MAX_HEALTH
                    && living.getHealth() == AresWitherQueenBoss.MAX_HEALTH
                    && bar != null && !bar.isVisible();
        });
        s.server("hear what she starts from now on", sc -> {
            List<String> started = new CopyOnWriteArrayList<>();
            sc.put(STARTED, started);
            AbilitySystems.of(boss(sc)).onAbilityActivated(run -> started.add(run.spec().def().id()));
        });
        s.timeoutMs(10_000).waitUntil("and on this client, where she was set down", ctx -> bar(clientBoss(ctx)) != null);
        s.waitMs(1_000).screenshot("10_asleep");

        s.server("walk up to her, " + (int) WAKES_AT + " blocks off and to one side",
                sc -> standOff(sc, WAKES_AT));
        s.timeoutMs(20_000).waitUntilServer("⭐ she wakes: the fight on, her bar on the player's screen", sc -> {
            Entity boss = boss(sc);
            BossBarComponent bar = bar(boss);
            return states(boss).contains(AresWitherQueenBoss.FIGHT) && bar != null && bar.isVisible()
                    && bar.getPlayers().contains(sc.player());
        });
        s.timeoutMs(10_000).waitUntilServer("⭐ her entrance plays", sc -> {
            AbilitySystemComponent system = AbilitySystems.of(boss(sc));
            return system != null && system.hasTag(GameplayTag.of(AresMoves.ACTING))
                    && states(boss(sc)).contains(AresWitherQueenBoss.INTRO_STATE);
        });
        // the bar is part of the HUD a screenshot leaves out — its darkened sky is what shows
        s.timeoutMs(10_000).waitUntil("and on this client: she is in sight, her bar drawn — the wither's darkened sky",
                ctx -> clientBoss(ctx) != null && ctx.mc().gui.getBossOverlay().shouldDarkenScreen());
        s.waitMs(1_500).screenshot("20_entrance");

        s.timeoutMs(90_000).waitUntilServer("⭐ into the fight: one of her moves picked, playing", sc -> {
            AbilitySystemComponent system = AbilitySystems.of(boss(sc));
            return states(boss(sc)).contains(AresWitherQueenBoss.COMBAT) && !picks(sc).isEmpty() && system != null
                    && system.hasTag(GameplayTag.of(AresMoves.ACTING));
        });
        s.screenshot("30_a_move");
        // a move that held her for ever, or never let the tree know it was over, picks no second one
        s.timeoutMs(120_000).waitUntilServer("⭐ and played out, the next one picked after it",
                sc -> picks(sc).size() >= 2);
        s.timeoutMs(90_000).waitUntilServer("⭐ and her blows land on the player",
                sc -> sc.player().getHealth() < PLAYER_HEALTH);
        // the worn queen hangs a health bar over whatever she strikes; the boss does not — the player has their hearts
        s.checkServer("⭐ and hang no bar over the player's head", sc -> ESEntityRuntime.instance(sc.player(),
                com.lowdragmc.entitystudio.gui.editor.example.TargetHealthBars.MOUNT) == null);
        s.server("what she did", sc -> sc.log("her moves: " + picks(sc) + "; the player at " + sc.player().getHealth()));

        // back off to one side first, so that she falls beside the player in the picture rather than behind them
        s.server("step back from her", sc -> standOff(sc, FALLS_AT));
        s.server("strike her down", sc -> {
            var player = sc.player();
            sc.put(STRUCK_DOWN_AT, sc.level().getGameTime());
            ((LivingEntity) boss(sc)).hurt(sc.level().damageSources().playerAttack(player), 100_000f);
        });
        s.timeoutMs(5_000).waitUntilServer("⭐ dead: her tree stopped, her bar off the screen, her death playing", sc -> {
            Entity boss = boss(sc);
            BossBarComponent bar = bar(boss);
            AbilitySystemComponent system = AbilitySystems.of(boss);
            return boss instanceof LivingEntity living && living.isDeadOrDying() && states(boss).isEmpty()
                    && bar != null && !bar.isVisible()
                    && system != null && system.hasTag(EsGameplayTags.STATE_DYING);
        });
        s.timeoutMs(5_000).waitUntil("and on this client: her bar gone, her body dying",
                ctx -> !ctx.mc().gui.getBossOverlay().shouldDarkenScreen()
                        && clientBoss(ctx) instanceof LivingEntity living && living.isDeadOrDying());
        s.waitMs(1_500).screenshot("40_death");
        // Minecraft takes a dead body twenty ticks on: hers is held while her death plays
        s.timeoutMs(5_000).waitUntilServer("⭐ " + HELD_TICKS + " ticks on, her body held, her death playing", sc -> {
            Entity boss = boss(sc);
            AbilitySystemComponent system = AbilitySystems.of(boss);
            return ticksSinceStruckDown(sc) >= HELD_TICKS && boss != null && system != null
                    && system.hasTag(EsGameplayTags.STATE_DYING) && playing(boss, AresWitherQueenBoss.PREFIX
                    + AresWitherQueenBoss.DEATH);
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
            String move = moveOf.get(id.toLowerCase(Locale.ROOT));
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
        return blueprint != null && blueprint.montages().instances().stream()
                .anyMatch(instance -> instance.isActive() && montage.equals(instance.montage().name()));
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
    private static Entity clientBoss(com.lowdragmc.lowdraglib2.uitest.TestContext ctx) {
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
