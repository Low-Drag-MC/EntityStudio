package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.input.ClientKeys;
import com.lowdragmc.entitystudio.client.sequence.SequenceEye;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.warp.WarpTarget;
import com.lowdragmc.entitystudio.gui.editor.example.SnowSwordExecution;
import com.lowdragmc.entitystudio.gui.editor.example.SnowSwordInput;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayer;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePreviews;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpings;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.Map;
import net.minecraft.client.CameraType;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * ⭐ The snow sword's execution as a player meets it ({@link SnowSwordExecution}): the blade worn, a villager struck,
 * the prompt over it once it is weak enough and not before, {@code G} — the lunge carries the body to it, the camera
 * cuts in, the blow kills it, the view comes back — and {@code G} with nothing weak near doing nothing.
 */
@LDLRegisterClient(
        name = "es_snow_sword_execution",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class SnowSwordExecutionScenario implements UIScenario {

    private static final String MOUNT = "body";
    private static final String BUILT = "es.execution.built";
    private static final String VICTIM = "es.execution.victim";
    private static final String VICTIM_AT = "es.execution.victim_at";
    private static final String PRESSED = "es.execution.pressed";
    private static final String SAW = "es.execution.saw";
    private static final String WATCHED_FROM = "es.execution.watched_from";
    private static final String VICTIM_BODY = "es.execution.victim_body";
    private static final String PLAYER_AT = "es.execution.player_at";

    /** Where the villager is put for the execution: a lunge away, inside {@link SnowSwordExecution#RANGE}. */
    private static final double FAR = 4.5;

    private static final KeySpec LIGHT = KeySpec.raw(SnowSwordInput.LIGHT_KEY);
    private static final KeySpec EXECUTE = KeySpec.raw(SnowSwordExecution.EXECUTE_KEY);

    /** The snow sword's six, and the execution. */
    private static final int ABILITIES = 6 + 1;

    /** Where the villager stands, ahead of the body: in the light swing's reach, and well inside the execution's. */
    private static final double AHEAD = 1.8;

    @Override
    public void configure(ScenarioOptions options) {
        options.skipUnless(DevAssets.present(), DevAssets.MISSING);
        options.tags("entitystudio", "world", "runtime", "sequence", "abilities")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(1500).step("build the blade with its execution", ctx -> {
            SnowSwordExecution.Installed built = SnowSwordExecution.install();
            ctx.put(BUILT, built);
            ctx.log("prefab " + built.prefabRef() + ", ability " + built.abilityRef());
        });
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));
        EsUiTest.clearSubjects(s);

        s.setGameMode(GameType.SURVIVAL)
                .server("walk out to open ground, facing +Z", sc -> {
                    var player = sc.player();
                    double x = player.getX() + 340, z = player.getZ() - 260;
                    int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
                    sc.level().getChunk(bx >> 4, bz >> 4);
                    int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
                    player.connection.teleport(x, y, z, 0f, 0f);
                    player.setDeltaMovement(0, 0, 0);
                })
                .server(
                        "wear it",
                        sc -> command(
                                sc, "es mount @s " + MOUNT + " " + built(sc).prefabRef() + " replace"));
        s.step("behind the shoulder", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));
        s.group("it is worn, with its execution", g -> {
            g.timeoutMs(20_000)
                    .waitUntil(
                            "the client is steering its own body",
                            ctx -> EsUiTest.playerMover(ctx) != null
                                    && EsUiTest.playerMover(ctx).role() == MovementRole.AUTONOMOUS);
            g.timeoutMs(20_000).waitUntil("the server's grants reach its own client, the execution's too", ctx -> {
                AbilitySystemComponent system = clientSystem(ctx);
                return system != null && system.abilities().size() == ABILITIES;
            });
            g.check(
                    "⭐ the execution is the one on its key's input",
                    ctx -> clientSystem(ctx)
                                    .findAllAbilitySpecsFromInputID(SnowSwordExecution.EXECUTE_INPUT)
                                    .size()
                            == 1);
        });

        weakEnough(s);
        executed(s);
        nothingWeak(s);
        previewed(s);

        s.teardown("give the keyboard back", ctx -> {
            ClientKeys.hold(LIGHT, 0f);
            ClientKeys.hold(EXECUTE, 0f);
        });
        s.teardown("back to first person", ctx -> ctx.mc().options.setCameraType(CameraType.FIRST_PERSON));
        s.teardownServer("the villager away", SnowSwordExecutionScenario::victimAway);
        s.teardownServer("take it off", sc -> command(sc, "es unmount @s " + MOUNT));
    }

    /** Struck, it wears the prompt; the prompt shows nothing while the villager is strong, and shows once it is not. */
    private static void weakEnough(ScenarioBuilder s) {
        s.group("a villager struck wears the prompt, shown once it is weak enough", g -> {
            g.server("a villager where the blade comes down", sc -> standVillager(sc, 1f));
            g.timeoutMs(10_000).waitUntil("the villager reaches this client", ctx -> victim(ctx) != null);
            press(g, "tap the light swing", LIGHT);
            g.timeoutMs(10_000).waitUntil("struck, it wears the prompt here", ctx -> {
                LivingEntity villager = victim(ctx);
                return villager != null && villager.getHealth() < villager.getMaxHealth() && prompt(ctx) != null;
            });
            g.settleMs(500).check("⭐ but shows nothing: it is still strong", ctx -> {
                ESObject shown = prompt(ctx);
                ctx.log("health " + victim(ctx).getHealth() + " of "
                        + victim(ctx).getMaxHealth());
                return shown != null && !shown.isEnabled();
            });
            g.server("bring it down to a sixth of its health", sc -> {
                LivingEntity villager = serverVictim(sc);
                villager.setHealth(villager.getMaxHealth() / 6f);
            });
            g.timeoutMs(5_000).waitUntil("⭐ weak enough, near enough: the prompt shows", ctx -> {
                ESObject shown = prompt(ctx);
                return shown != null && shown.isEnabled();
            });
            g.check("⭐ over its head", ctx -> {
                PrefabInstance tree = promptTree(ctx);
                LivingEntity villager = victim(ctx);
                Vec3 at = tree == null ? null : tree.root().levelPosition(1f);
                ctx.log("prompt at " + at + ", villager at " + villager.position());
                return at != null && at.y > villager.getY() + villager.getBbHeight();
            });
        });
    }

    /** G: the lunge carries the body to the villager, the camera cuts in, the blow kills it, and the view comes back. */
    private static void executed(ScenarioBuilder s) {
        s.group("G executes it: the lunge, the shot, the blow that kills, the view back", g -> {
            // further than a step: the lunge has to carry the body there for the stand below to be reached
            g.server("put it further off, still within reach of the execution, and note where both stand", sc -> {
                ServerPlayer player = sc.player();
                LivingEntity villager = serverVictim(sc);
                Vec3 ahead = villager.position().subtract(player.position()).normalize();
                villager.teleportTo(player.getX() + ahead.x * FAR, villager.getY(), player.getZ() + ahead.z * FAR);
                sc.put(VICTIM_AT, villager.position());
                sc.put(PLAYER_AT, player.position());
            });
            g.timeoutMs(5_000)
                    .waitUntil(
                            "there on this client, the prompt still shown",
                            ctx -> victim(ctx) != null
                                    && victim(ctx).distanceTo(ctx.mc().player) > FAR - 0.5
                                    && prompt(ctx) != null
                                    && prompt(ctx).isEnabled());
            g.step("watch from now", ctx -> ctx.put(SAW, Boolean.FALSE));
            press(g, "press G", EXECUTE);
            g.timeoutMs(3_000).waitUntil("⭐ the view is the sequence's", ctx -> {
                watch(ctx);
                return SequenceEye.isHeld();
            });
            g.server("⭐ the villager is held turned to the blade", sc -> {
                LivingEntity villager = serverVictim(sc);
                ServerPlayer player = sc.player();
                double dx = player.getX() - villager.getX();
                double dz = player.getZ() - villager.getZ();
                float toward = (float) Math.toDegrees(Math.atan2(-dx, dz));
                float off = Math.abs(Mth.wrapDegrees(toward - villager.yBodyRot));
                sc.log("the villager's body is " + off + "° off the player");
                if (off > 30f) {
                    throw new AssertionError("the villager is turned " + off + "° away from the player");
                }
            });
            // what is drawn: a client is sent the look and the head, and turns a body with no AI only as far as a neck
            // twists — the sequence's own turn has to reach the body here too
            g.timeoutMs(2_000).waitUntil("⭐ and drawn so here, its whole body turned to the blade", ctx -> {
                LivingEntity villager = victim(ctx);
                if (villager == null || villager.isDeadOrDying()) {
                    return false;
                }
                var player = ctx.mc().player;
                float toward = (float)
                        Math.toDegrees(Math.atan2(-(player.getX() - villager.getX()), player.getZ() - villager.getZ()));
                float off = Math.abs(Mth.wrapDegrees(toward - villager.yBodyRot));
                ctx.log("its body here is " + off + "° off the player");
                return off < 30f;
            });
            g.timeoutMs(4_000).waitUntil("the blow has landed here", ctx -> {
                watch(ctx);
                LivingEntity villager = victim(ctx);
                return villager == null || villager.isDeadOrDying();
            });
            g.server("⭐ and killed it, on the server", sc -> {
                LivingEntity villager = sc.get(VICTIM_BODY);
                if (!villager.isDeadOrDying() && villager.getRemovalReason() != Entity.RemovalReason.KILLED) {
                    throw new AssertionError("the villager lives on, at " + villager.getHealth());
                }
            });
            g.check("⭐ it was the execution that played, holding its tag", ctx -> Boolean.TRUE.equals(ctx.get(SAW)));
            g.server("⭐ the lunge carried the body to it, facing it", sc -> {
                ServerPlayer player = sc.player();
                Vec3 was = sc.get(VICTIM_AT);
                MovementComponent mover = ESEntityRuntime.drivingMover(player);
                float yaw = mover == null ? player.getYRot() : mover.yaw();
                double dx = was.x - player.getX();
                double dz = was.z - player.getZ();
                double apart = Math.sqrt(dx * dx + dz * dz);
                double came = player.position().distanceTo(sc.get(PLAYER_AT));
                float toward = (float) Math.toDegrees(Math.atan2(-dx, dz));
                float off = Math.abs(Mth.wrapDegrees(toward - yaw));
                sc.log("came " + came + ", stands " + apart + " from where it stood, facing " + off + "° off it");
                if (came < FAR - 2.0 || apart > 2.0 || off > 30f) {
                    throw new AssertionError(
                            "not carried to the villager: came " + came + ", " + apart + " off, " + off + "°");
                }
            });
            g.timeoutMs(6_000).waitUntil("⭐ the view is the player's again", ctx -> !SequenceEye.isHeld());
            g.timeoutMs(6_000).waitUntil("and the execution is over", ctx -> !executing(ctx));
        });
    }

    /** G with nobody weak in reach: no shot, no lunge, nothing hurt. */
    private static void nothingWeak(ScenarioBuilder s) {
        s.group("G with nothing weak enough near does nothing", g -> {
            g.server("a villager in reach, unhurt", sc -> {
                victimAway(sc);
                standVillager(sc, 1f);
            });
            g.timeoutMs(10_000).waitUntil("the villager reaches this client", ctx -> victim(ctx) != null);
            g.step("watch from now", ctx -> {
                ctx.put(SAW, Boolean.FALSE);
                ctx.put(WATCHED_FROM, System.nanoTime());
            });
            press(g, "press G", EXECUTE);
            g.timeoutMs(5_000).waitUntil("a second and a half", ctx -> {
                watch(ctx);
                return System.nanoTime() - ctx.<Long>get(WATCHED_FROM) > 1_500_000_000L;
            });
        });
        s.group(
                "…and nothing came of it",
                g -> g.check("⭐ nothing came of it", ctx -> {
                    LivingEntity villager = victim(ctx);
                    ctx.log("saw it run: " + ctx.get(SAW) + ", view held: " + SequenceEye.isHeld());
                    return !Boolean.TRUE.equals(ctx.get(SAW))
                            && !SequenceEye.isHeld()
                            && villager != null
                            && villager.getHealth() == villager.getMaxHealth();
                }));
    }

    private static final String PREVIEW = "es.execution.preview";
    private static final String PREVIEW_FROM = "es.execution.preview_from";

    /**
     * The sequence by itself, as its editor previews it — no key, no ability: the attacker's stand-in lunges and is bent
     * onto the victim's, which stands where its role says; the blow is not for the preview, so the victim's stand-in
     * lives on.
     */
    private static void previewed(ScenarioBuilder s) {
        s.group("previewed by itself, the stand-in lunges onto the other and the blow kills nobody", g -> {
            g.server("preview the sequence in front of the player, playing", sc -> {
                victimAway(sc);
                Sequence sequence = Sequences.find(built(sc).sequenceRef(), false);
                if (sequence == null) {
                    throw new AssertionError("no sequence at " + built(sc).sequenceRef());
                }
                SequencePlayer shown = SequencePreviews.show(sc.player(), sequence, 0f, true, Map.of());
                Entity attacker = shown == null ? null : shown.entity(SnowSwordExecution.ATTACKER);
                Entity victim = shown == null ? null : shown.entity(SnowSwordExecution.VICTIM);
                if (attacker == null || victim == null) {
                    throw new AssertionError("not stood in for: " + attacker + ", " + victim);
                }
                sc.log("stand-ins " + attacker.position() + " and " + victim.position() + ", "
                        + attacker.position().distanceTo(victim.position()) + " apart");
                sc.put(PREVIEW, shown);
                sc.put(PREVIEW_FROM, attacker.position());
            });
            g.timeoutMs(6_000).waitUntil("into the lunge", ctx -> {
                SequencePlayer shown = ctx.get(PREVIEW);
                return shown.isFinished() || shown.time() > 0.2f;
            });
            g.server("⭐ the lunge's warp target is on the stand-in, following the victim's", sc -> {
                SequencePlayer shown = sc.get(PREVIEW);
                Entity attacker = shown.entity(SnowSwordExecution.ATTACKER);
                Entity victim = shown.entity(SnowSwordExecution.VICTIM);
                MotionWarpingComponent warping = attacker == null ? null : MotionWarpings.of(attacker);
                WarpTarget target = warping == null ? null : warping.findWarpTarget(SnowSwordExecution.WARP_TARGET);
                if (target == null || victim == null || target.entityId() != victim.getId()) {
                    throw new AssertionError("no warp target at the victim's stand-in: " + target);
                }
            });
            g.timeoutMs(6_000).waitUntil("past the blow", ctx -> {
                SequencePlayer shown = ctx.get(PREVIEW);
                return shown.isFinished() || shown.time() > SnowSwordExecution.BLOW + 0.4f;
            });
            g.server("⭐ the stand-in lunged onto the victim's, and the victim's lives on", sc -> {
                SequencePlayer shown = sc.get(PREVIEW);
                Entity attacker = shown.entity(SnowSwordExecution.ATTACKER);
                Entity victim = shown.entity(SnowSwordExecution.VICTIM);
                if (attacker == null || victim == null) {
                    throw new AssertionError("a stand-in is gone: " + attacker + ", " + victim);
                }
                Vec3 from = sc.get(PREVIEW_FROM);
                double came = attacker.position().distanceTo(from);
                double apart = attacker.position().subtract(victim.position()).horizontalDistance();
                sc.log("came " + came + ", " + apart + " from the victim's stand-in");
                boolean alive = victim.isAlive() && !(victim instanceof LivingEntity living && living.isDeadOrDying());
                SequencePreviews.close(sc.player());
                if (came < 2.0 || apart > 1.8 || !alive) {
                    throw new AssertionError(
                            "not bent onto it, or killed: came " + came + ", " + apart + " apart, alive " + alive);
                }
            });
        });
    }

    /** Whether the execution has been seen running on this client since the group began watching. */
    private static void watch(TestContext ctx) {
        if (executing(ctx)) {
            ctx.put(SAW, Boolean.TRUE);
        }
    }

    private static boolean executing(TestContext ctx) {
        AbilitySystemComponent system = clientSystem(ctx);
        return system != null && system.hasTag(GameplayTag.of(SnowSwordExecution.EXECUTING));
    }

    /** Down two frames, then up. */
    private static void press(ScenarioBuilder g, String label, KeySpec key) {
        g.step(label, ctx -> {
            ClientKeys.hold(key, 1f);
            ctx.put(PRESSED, 0);
        });
        g.timeoutMs(5_000).waitUntil(label + " :held", ctx -> {
            watch(ctx);
            int frames = ctx.<Integer>get(PRESSED) + 1;
            ctx.put(PRESSED, frames);
            return frames >= 3;
        });
        g.step(label + " :let go", ctx -> ClientKeys.hold(key, 0f));
    }

    private static void standVillager(ServerContext sc, float health) {
        ServerPlayer player = sc.player();
        MovementComponent mover = ESEntityRuntime.drivingMover(player);
        float yaw = mover == null ? player.getYRot() : mover.yaw();
        double radians = Math.toRadians(yaw);
        Villager villager = EntityType.VILLAGER.create(sc.level());
        if (villager == null) {
            throw new IllegalStateException("no villager");
        }
        villager.setNoAi(true);
        villager.moveTo(
                player.getX() - Math.sin(radians) * AHEAD,
                player.getY(),
                player.getZ() + Math.cos(radians) * AHEAD,
                yaw,
                0f);
        // its back to the player, body and head as well as its look: the execution has to turn it round
        villager.setYBodyRot(yaw);
        villager.setYHeadRot(yaw);
        villager.setHealth(villager.getMaxHealth() * health);
        sc.level().addFreshEntity(villager);
        sc.put(VICTIM, villager.getId());
        sc.put(VICTIM_BODY, villager);
    }

    private static void victimAway(ServerContext sc) {
        Integer id = sc.get(VICTIM);
        Entity villager = id == null ? null : sc.level().getEntity(id);
        if (villager != null) {
            villager.discard();
        }
    }

    private static LivingEntity serverVictim(ServerContext sc) {
        return (LivingEntity) sc.level().getEntity(sc.<Integer>get(VICTIM));
    }

    @Nullable
    private static LivingEntity victim(TestContext ctx) {
        Integer id = ctx.get(VICTIM);
        return id == null || ctx.mc().level == null
                ? null
                : ctx.mc().level.getEntity(id) instanceof LivingEntity living ? living : null;
    }

    @Nullable
    private static PrefabInstance promptTree(TestContext ctx) {
        LivingEntity villager = victim(ctx);
        ESEntityRuntime runtime = villager == null ? null : ESEntityRuntime.of(villager);
        return runtime == null ? null : runtime.instance(SnowSwordExecution.PROMPT_MOUNT);
    }

    /** The prompt's own object on this client, the one its script switches; null while the villager wears none. */
    @Nullable
    private static ESObject prompt(TestContext ctx) {
        PrefabInstance tree = promptTree(ctx);
        return tree == null ? null : tree.root().findByPath("Prompt");
    }

    @Nullable
    private static AbilitySystemComponent clientSystem(TestContext ctx) {
        return ctx.mc().player == null ? null : AbilitySystems.of(ctx.mc().player);
    }

    private static SnowSwordExecution.Installed built(ServerContext sc) {
        return sc.get(BUILT);
    }

    private static void command(ServerContext sc, String command) {
        sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(), command);
    }
}
