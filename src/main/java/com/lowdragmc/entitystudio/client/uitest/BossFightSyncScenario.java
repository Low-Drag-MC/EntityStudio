package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.input.ClientKeys;
import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.lowdragmc.entitystudio.client.runtime.MoverVisualOffset;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.gui.editor.example.AresWitherQueenBoss;
import com.lowdragmc.entitystudio.gui.editor.example.SnowSwordExample;
import com.lowdragmc.entitystudio.gui.editor.example.SnowSwordInput;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ProxyTimeline;
import com.lowdragmc.entitystudio.runtime.entity.StudioBodied;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.movement.MoveDebug;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.minecraft.client.CameraType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A real fight in single player, drawn as it happens</b> — the snow sword against the wither queen, with the player's
 * keys pressed as a person presses them: the light chain, the heavy chain, the war arts, a charge, a block, a strafe,
 * while she fights back. The report it answers (2026-10-25): "boss和我控制的角色互相攻击的过程中 老是来回瞬移 … boss还会
 * 攻击着攻击着就卡在天上 … 我自己控制的snow sword也在来回跳".
 *
 * <p>Two bodies, two questions:
 * <ul>
 *   <li><b>Her, as this client draws her</b>, against where the server had her at the frame drawn — every server tick's
 *       position is written down on the server thread as it happens. Drawn from the server's frames
 *       ({@code ProxyTimeline}, {@code MovementComponent.presentReplicated}) she is at those positions exactly, and
 *       moves between two frames no further than the server moved her between them. Before, this client guessed her
 *       forward and refused the server's positions while her moves ran: measured up to 5.1 blocks off, 66 jumps in
 *       ninety seconds, and hanging in the air.</li>
 *   <li><b>The player's own body, as drawn</b> — the lerp across the tick plus the correction offset, which is what
 *       {@code EntityRenderDispatcherMixin} draws — against where its own simulation went between the two frames, and
 *       each correction's size. What the server corrects is soaked up by that offset as long as no correction is past
 *       what it spends; before, the warps aimed at her guessed copy and the corrections reached 3.9 blocks. And how
 *       seldom it is corrected at all: both ends run one fight — the shoves on frames the client has not run (doc 54
 *       §9), the aim the client's alone (§10) — so what is left is a handful as she is brought up against it.</li>
 * </ul>
 *
 * <p>⚠️ A frame longer than {@link #HITCH_SECONDS} is not held to it: a client that stalled draws everything — vanilla's
 * own mobs too — where the ticks it missed put it, all at once.
 */
@LDLRegisterClient(
        name = "es_boss_fight_sync",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class BossFightSyncScenario implements UIScenario {

    private static final String BOSS_PREFAB = "es.fight.boss_prefab";
    private static final String SWORD_PREFAB = "es.fight.sword_prefab";
    private static final String BOSS = "es.fight.boss";
    private static final String DIFFICULTY = "es.fight.difficulty";
    private static final String HEALTH_BASE = "es.fight.health_base";
    private static final String FIGHT = "es.fight.fight";
    /**
     * ⚠️ The player kept alive through the fight, whatever lands: a dead player is a fight that stops — and a shard whose
     * next scenarios have nobody to play them (seen once: twelve of them red after it, when the deep health bar had not
     * held and the player fought on the sword's twenty). The blow still lands, its shove and its flinch with it; only what
     * would kill is held back.
     */
    private static final Consumer<LivingDamageEvent.Pre> KEEP_ALIVE = event -> {
        if (event.getEntity() instanceof ServerPlayer player) {
            event.setNewDamage(Math.min(event.getNewDamage(), Math.max(0f, player.getHealth() - 1f)));
        }
    };
    /** Forty-five seconds: five rounds of the keys below. */
    private static final int FIGHT_TICKS = 900;
    /** A drawn body moving this much further in one frame than its velocity carries it is a jump a person sees. */
    private static final double JUMP_BLOCKS = 0.5;
    /**
     * A frame longer than a tick is a client that stalled (see the class note) — and one that spends a correction's
     * offset for two ticks at once.
     */
    private static final double HITCH_SECONDS = 0.05;
    /**
     * The largest correction the fight may draw, blocks. ⚠️ Well inside what the offset soaks up
     * ({@code MovementComponent.MAX_OFFSET}): forty-five seconds of it measured 0.22 with the shoves on the client's
     * frames and the aim the client's (doc 54 §9, §10), 0.86 with each end aiming for itself, and 1.0 with both ends
     * shoving the player against two different bosses.
     */
    private static final double LARGEST_CORRECTION = 0.6;
    /**
     * How many corrections the fight may draw. Measured 4 — all four as she is brought up against the player, before
     * anybody swings — against 12 with each end aiming for itself and about 56 with both ends shoving.
     */
    private static final int MAX_CORRECTIONS = 8;
    /** Of them, blamed on the facing: measured 0, against 5 with each end aiming for itself and about 70 without the targets on the request. */
    private static final int MAX_FACING_CORRECTIONS = 3;

    private static final KeySpec LIGHT = KeySpec.raw(SnowSwordInput.LIGHT_KEY);
    private static final KeySpec HEAVY = KeySpec.raw(SnowSwordInput.HEAVY_KEY);
    private static final KeySpec SKILL = KeySpec.raw(SnowSwordInput.SKILL_KEY);
    private static final KeySpec BLOCK = KeySpec.raw(SnowSwordInput.BLOCK_KEY);

    /** Where the server had her, by game time — written on the server thread each tick of the fight. */
    public static final class ServerTrail {
        final ConcurrentHashMap<Long, Vec3> at = new ConcurrentHashMap<>();
        volatile int bossId = -1;
        volatile boolean on;

        @SubscribeEvent
        public void onLevelTick(LevelTickEvent.Post event) {
            if (!on || event.getLevel().isClientSide || bossId < 0) {
                return;
            }
            Entity boss = event.getLevel().getEntity(bossId);
            if (boss != null) {
                at.put(event.getLevel().getGameTime(), boss.position());
            }
        }
    }

    private static final ServerTrail TRAIL = new ServerTrail();

    @Override
    public void configure(ScenarioOptions options) {
        options.skipUnless(DevAssets.present(), DevAssets.MISSING);
        options.tags("entitystudio", "movement", "replication")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.restorePlayerOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(1500).step("build the boss and the sword", ctx -> {
            ctx.put(BOSS_PREFAB, AresWitherQueenBoss.install().prefabRef().toString());
            ctx.put(SWORD_PREFAB, SnowSwordExample.install().prefabRef().toString());
        });
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));
        EsUiTest.clearSubjects(s);

        s.teardown("the keys let go, the trail stopped", ctx -> {
            ClientKeys.clearOverrides();
            if (ctx.mc().player != null) {
                HeldKeys.hold(ctx.mc().player, 0f, 0f, false);
            }
            if (TRAIL.on) {
                TRAIL.on = false;
                NeoForge.EVENT_BUS.unregister(TRAIL);
            }
        });
        s.teardownServer("her away, the sword off, the world back", sc -> {
            // first: should anything below throw, a damage clamp left on every player would make the shard's later
            // scenarios about damage pass for nothing
            NeoForge.EVENT_BUS.unregister(KEEP_ALIVE);
            Entity boss = boss(sc);
            if (boss != null) {
                boss.discard();
            }
            command(sc, "es unmount @s body");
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
                .server("open ground, normal", sc -> {
                    ServerPlayer player = sc.player();
                    double x = player.getX() + 300, z = player.getZ() + 300;
                    int bx = Mth.floor(x), bz = Mth.floor(z);
                    sc.level().getChunk(bx >> 4, bz >> 4);
                    int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
                    player.connection.teleport(x, y, z, 0f, 0f);
                    sc.put(DIFFICULTY, sc.server().getWorldData().getDifficulty());
                    sc.server().setDifficulty(Difficulty.NORMAL, true);
                    sc.put(
                            HEALTH_BASE,
                            player.getAttribute(Attributes.MAX_HEALTH).getBaseValue());
                    NeoForge.EVENT_BUS.addListener(
                            EventPriority.LOWEST, false, LivingDamageEvent.Pre.class, KEEP_ALIVE);
                })
                .server(
                        "wear the sword",
                        sc -> command(sc, "es mount @s body " + sc.<String>get(SWORD_PREFAB) + " replace"))
                // ⚠️ after the sword, not before: its ability system starts the body at its sets' health — 20 — the
                // first
                // time it is worn ("有属性集就以属性集为准"), over whatever was set; set after, the sets take Minecraft's
                .timeoutMs(10_000)
                .waitUntilServer("a deep health bar, held", sc -> {
                    // set again until it holds: the sets start the body on the system's first tick, not at the mount
                    var health = sc.player().getAttribute(Attributes.MAX_HEALTH);
                    if (health.getBaseValue() < 1000 || sc.player().getHealth() < 1000) {
                        health.setBaseValue(1000);
                        sc.player().setHealth(1000);
                        return false;
                    }
                    return true;
                });
        s.step("behind the shoulder", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));
        s.timeoutMs(20_000)
                .waitUntil(
                        "the client steering its own body",
                        ctx -> EsUiTest.playerMover(ctx) != null
                                && EsUiTest.playerMover(ctx).role() == MovementRole.AUTONOMOUS);
        s.server("her set down thirty blocks ahead, asleep", sc -> {
            StudioBodied body = ESEntities.STUDIO_LIVING.get().create(sc.level());
            Entity self = body.esSelf();
            Vec3 at = sc.player().position().add(0, 0, 30);
            int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(at.x), Mth.floor(at.z));
            self.moveTo(at.x, y, at.z, 180f, 0f);
            ((LivingEntity) self).setYBodyRot(180f);
            self.setYHeadRot(180f);
            sc.level().addFreshEntity(self);
            body.setPrefabRef(ResourceLocation.parse(sc.get(BOSS_PREFAB)));
            sc.put(BOSS, self.getId());
        });
        s.timeoutMs(20_000).waitUntilServer("her entrance passed over, then she is brought up to the player", sc -> {
            Entity boss = boss(sc);
            AbilitySystemComponent system = boss == null ? null : AbilitySystems.of(boss);
            if (system == null) {
                return false;
            }
            system.addLooseTag(GameplayTag.of(AresWitherQueenBoss.ENTERED));
            // ⚠️ Clear of the player, who walks up to her: put down five blocks off, the player was corrected two
            // blocks
            // back, away from her, as she arrived — before this client had drawn her there — and that was counted
            // against the fight (measured twice)
            Vec3 near = sc.player().position().add(0, 0, 8);
            boss.teleportTo(near.x, near.y, near.z);
            return true;
        });
        // and a second for whatever arriving next to her settled, before anything is counted
        s.timeoutMs(20_000).settleMs(1000).waitUntil("her copy here, drawn from the server's frames", ctx -> {
            MovementComponent mover = mover(clientBoss(ctx));
            return mover != null && mover.isInterpolating();
        });
        s.step("the fight starts", ctx -> {
            MoveDebug.reset();
            TRAIL.at.clear();
            TRAIL.bossId = ctx.<Integer>get(BOSS);
            TRAIL.on = true;
            NeoForge.EVENT_BUS.register(TRAIL);
            ctx.put(FIGHT, new Fight(System.nanoTime(), EsUiTest.playerMover(ctx)));
        });
        s.timeoutMs(FIGHT_TICKS * 50L + 120_000).waitUntil("forty-five seconds of it", BossFightSyncScenario::fight);
        s.step("the keys let go", ctx -> {
            ClientKeys.clearOverrides();
            HeldKeys.hold(ctx.mc().player, 0f, 0f, false);
            ctx.<Fight>get(FIGHT).report(ctx, EsUiTest.playerMover(ctx));
        });
        s.check("she was drawn where the server had her, at every frame drawn", ctx -> {
            Fight fight = ctx.get(FIGHT);
            return fight.bossTicks > FIGHT_TICKS / 2
                    && fight.bossKnownFrames > FIGHT_TICKS / 2
                    && fight.bossOffFrame < 1e-3;
        });
        s.check(
                "and never moved further between two frames than the server moved her",
                ctx -> ctx.<Fight>get(FIGHT).bossStepBeyondServer < 1e-3);
        s.check("the player's own body never jumped", ctx -> ctx.<Fight>get(FIGHT).player.jumps == 0);
        // ⭐ What the shoves on the client's frames and the client's aim removed (doc 54 §9, §10): the two ends running
        // the same fight differently — pushed against two bosses, aimed at two things
        // a late shove replayed into place is held as a correction is: the offset hides it the same way (doc 54 §14)
        s.check("hardly corrected at all", ctx -> {
            Fight fight = ctx.get(FIGHT);
            return fight.corrections + fight.replays <= MAX_CORRECTIONS;
        });
        s.check("and never by much", ctx -> {
            Fight fight = ctx.get(FIGHT);
            return Math.max(fight.largestCorrection, fight.largestReplay) < LARGEST_CORRECTION;
        });
        // ⭐ What the warp targets on the request removed: the body turning toward her where the two ends had her in
        // different places. With each end resolving its own, ninety seconds of this fight drew 136 of them; with the
        // client's targets on its request, 13; with only the client aiming, none
        s.check("hardly a correction for facing her differently", ctx -> {
            int facing = MoveDebug.facingCorrections();
            ctx.log("corrections blamed on the facing: " + facing);
            return facing <= MAX_FACING_CORRECTIONS;
        });
    }

    // ---- the fight ----

    /** A body as drawn, frame by frame. */
    private static final class Drawn {
        final String name;
        long lastNanos;
        Vec3 lastDrawn;
        Vec3 lastLerped;
        int lastCorrections;
        int lastReplays;
        int lastFrame = Integer.MIN_VALUE;
        int frames;
        int jumps;
        double biggest;

        Drawn(String name) {
            this.name = name;
        }
    }

    private static final class Fight {
        final long started;
        final int correctionsBefore;
        final int replaysBefore;
        /** How many the fight drew, counted when it ends. */
        int corrections;
        /** How many late shoves were replayed into place, counted when it ends. */
        int replays;

        int lastReplays;
        double lastReplayDistance;
        double largestReplay;
        int lastCorrections;
        double lastCorrectionDistance;
        double largestCorrection;
        long lastTick = Long.MIN_VALUE;
        int ticks;
        final Drawn player = new Drawn("player");
        long bossLastFrame = Long.MIN_VALUE;
        Vec3 bossLastAt;
        int bossTicks;
        int bossKnownFrames;
        double bossOffFrame;
        double bossStepBeyondServer;

        Fight(long started, MovementComponent playerMover) {
            this.started = started;
            this.correctionsBefore = playerMover.correctionsApplied();
            this.replaysBefore = playerMover.scheduledReplays();
            this.lastCorrections = correctionsBefore;
            this.lastCorrectionDistance = playerMover.correctionDistance();
            this.lastReplays = replaysBefore;
            this.lastReplayDistance = playerMover.scheduledReplayDistance();
        }

        void report(TestContext ctx, MovementComponent playerMover) {
            corrections = playerMover.correctionsApplied() - correctionsBefore;
            replays = playerMover.scheduledReplays() - replaysBefore;
            ctx.log(String.format(
                    "%d ticks: player corrected %d times, the largest %.2f blocks; %d late shoves replayed, "
                            + "the largest %.2f",
                    ticks, corrections, largestCorrection, replays, largestReplay));
            ctx.log(String.format(
                    "%s as drawn: %d frames, %d moved more than %.2f beyond where it went itself, biggest "
                            + "%.2f (frames past %.0f ms, and frames a correction or a replay landed in, not held to it)",
                    player.name, player.frames, player.jumps, JUMP_BLOCKS, player.biggest, HITCH_SECONDS * 1000));
            ctx.log(String.format(
                    "boss: %d ticks drawn at a frame the server wrote down (%d), off it by at most %.4f; "
                            + "a drawn step beyond the server's own over the same frames at most %.4f",
                    bossTicks, bossKnownFrames, bossOffFrame, bossStepBeyondServer));
        }
    }

    private static boolean fight(TestContext ctx) {
        Fight fight = ctx.get(FIGHT);
        LocalPlayer player = ctx.mc().player;
        Entity clientBoss = clientBoss(ctx);
        if (player == null || clientBoss == null || ctx.mc().level == null) {
            return false;
        }
        steer(player, clientBoss, (System.nanoTime() - fight.started) / 1_000_000L);
        drawn(ctx, fight.player, player, EsUiTest.playerMover(ctx));
        long tick = ctx.mc().level.getGameTime();
        if (tick == fight.lastTick) {
            return false;
        }
        fight.lastTick = tick;
        fight.ticks++;
        MovementComponent playerMover = EsUiTest.playerMover(ctx);
        if (playerMover != null && playerMover.correctionsApplied() != fight.lastCorrections) {
            // the distance is a running total: what moved since the last look is this tick's correction (or
            // corrections, which is the larger reading and the safer one to hold to the limit)
            fight.largestCorrection =
                    Math.max(fight.largestCorrection, playerMover.correctionDistance() - fight.lastCorrectionDistance);
            fight.lastCorrections = playerMover.correctionsApplied();
        }
        if (playerMover != null) {
            fight.lastCorrectionDistance = playerMover.correctionDistance();
            if (playerMover.scheduledReplays() != fight.lastReplays) {
                fight.largestReplay =
                        Math.max(fight.largestReplay, playerMover.scheduledReplayDistance() - fight.lastReplayDistance);
                fight.lastReplays = playerMover.scheduledReplays();
            }
            fight.lastReplayDistance = playerMover.scheduledReplayDistance();
        }
        watched(ctx, fight, clientBoss);
        MinecraftServer server = ctx.mc().getSingleplayerServer();
        Integer id = ctx.get(BOSS);
        Entity serverBoss =
                server == null || id == null ? null : server.overworld().getEntity(id);
        ServerPlayer serverPlayer =
                server == null ? null : server.getPlayerList().getPlayer(player.getUUID());
        if (fight.ticks % 20 == 0 && server != null && serverBoss != null && serverPlayer != null) {
            // neither of them is the point: she is kept above the phase that sends her away, and the player alive
            server.execute(() -> {
                if (serverBoss instanceof LivingEntity living
                        && living.isAlive()
                        && living.getHealth() < living.getMaxHealth() * 0.7f) {
                    living.setHealth(living.getMaxHealth() * 0.95f);
                }
                serverPlayer.setHealth(serverPlayer.getMaxHealth());
            });
        }
        return fight.ticks >= FIGHT_TICKS;
    }

    /**
     * The player's hands: facing her, walking up while she is more than three blocks off, and an eight-second round of
     * keys — four seconds of the light chain, the heavy chain and the war arts, a second of charge, a block, and the light
     * chain again while strafing.
     */
    private static void steer(LocalPlayer player, Entity boss, long ms) {
        double dx = boss.getX() - player.getX();
        double dz = boss.getZ() - player.getZ();
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        player.setYRot(yaw);
        player.setYHeadRot(yaw);
        long t = ms % 8000;
        float strafe = t >= 6600 ? 1f : 0f;
        float forward = Math.sqrt(dx * dx + dz * dz) > 3.0 ? 1f : 0f;
        HeldKeys.hold(player, forward, strafe, false);
        boolean light = t < 2000 && t % 300 < 60 || t >= 5000 && t < 6000 || t >= 6600 && (t - 6600) % 300 < 60;
        boolean heavy = t >= 2000 && t < 3500 && (t - 2000) % 400 < 60;
        boolean skill = t >= 3500 && t < 5000 && (t - 3500) % 450 < 60;
        boolean block = t >= 6000 && t < 6600;
        ClientKeys.hold(LIGHT, light ? 1f : 0f);
        ClientKeys.hold(HEAVY, heavy ? 1f : 0f);
        ClientKeys.hold(SKILL, skill ? 1f : 0f);
        ClientKeys.hold(BLOCK, block ? 1f : 0f);
    }

    /**
     * This frame's drawn position against the last frame's carried on by what the simulation itself did between them —
     * vanilla's lerp across the tick. What is left over is the correction offset spending itself; a frame a correction
     * or a replayed late shove landed in is not read as a jump, since there the offset is what hides it (and its size is
     * held to {@link #LARGEST_CORRECTION}). One sample per drawn frame — a poll is not a frame.
     */
    private static void drawn(TestContext ctx, Drawn drawn, Entity entity, @Nullable MovementComponent mover) {
        int frame = ESFrameDriver.frame();
        if (frame == drawn.lastFrame) {
            return;
        }
        drawn.lastFrame = frame;
        float partial = ctx.mc().getTimer().getGameTimeDeltaPartialTick(true);
        Vec3 lerped = new Vec3(
                Mth.lerp(partial, entity.xo, entity.getX()),
                Mth.lerp(partial, entity.yo, entity.getY()),
                Mth.lerp(partial, entity.zo, entity.getZ()));
        Vec3 at = lerped.add(MoverVisualOffset.of(entity, partial));
        int corrections = mover == null ? 0 : mover.correctionsApplied();
        int replays = mover == null ? 0 : mover.scheduledReplays();
        long now = System.nanoTime();
        if (drawn.lastDrawn != null && corrections == drawn.lastCorrections && replays == drawn.lastReplays) {
            double dt = (now - drawn.lastNanos) / 1e9;
            double off = at.subtract(drawn.lastDrawn)
                    .subtract(lerped.subtract(drawn.lastLerped))
                    .length();
            drawn.frames++;
            if (dt <= HITCH_SECONDS) {
                if (off > JUMP_BLOCKS) {
                    drawn.jumps++;
                    ctx.log(String.format(
                            "frame %d: %s drawn %.2f off where it went itself (moved %.2f in %.0f ms)",
                            frame, drawn.name, off, at.distanceTo(drawn.lastDrawn), dt * 1000));
                }
                drawn.biggest = Math.max(drawn.biggest, off);
            }
        }
        drawn.lastDrawn = at;
        drawn.lastLerped = lerped;
        drawn.lastCorrections = corrections;
        drawn.lastReplays = replays;
        drawn.lastNanos = now;
    }

    /** Her, this tick: where she stands against where the server had her at the frame drawn, and how she got there. */
    private static void watched(TestContext ctx, Fight fight, Entity client) {
        ProxyTimeline timeline = ESLevelRuntime.timelineOf(ctx.mc().level);
        if (timeline == null || timeline.frame() == ProxyTimeline.NONE) {
            return;
        }
        long frame = timeline.frame();
        Vec3 at = client.position();
        Vec3 truth = TRAIL.at.get(frame);
        fight.bossTicks++;
        if (truth != null) {
            fight.bossKnownFrames++;
            double off = at.distanceTo(truth);
            if (off > fight.bossOffFrame + 0.01) {
                ctx.log(String.format(
                        "frame %d: she is drawn %s, the server had her at %s", frame, fmt(at), fmt(truth)));
            }
            fight.bossOffFrame = Math.max(fight.bossOffFrame, off);
            Vec3 from = TRAIL.at.get(fight.bossLastFrame);
            if (from != null && fight.bossLastAt != null) {
                double beyond = at.distanceTo(fight.bossLastAt) - truth.distanceTo(from);
                fight.bossStepBeyondServer = Math.max(fight.bossStepBeyondServer, beyond);
            }
        }
        fight.bossLastFrame = frame;
        fight.bossLastAt = at;
    }

    // ---- reading ----

    @Nullable
    private static Entity boss(ServerContext sc) {
        Integer id = sc.get(BOSS);
        return id == null ? null : sc.level().getEntity(id);
    }

    @Nullable
    private static Entity clientBoss(TestContext ctx) {
        Integer id = ctx.get(BOSS);
        return id == null || ctx.mc().level == null ? null : ctx.mc().level.getEntity(id);
    }

    @Nullable
    private static MovementComponent mover(@Nullable Entity entity) {
        return entity == null ? null : ESEntityRuntime.find(entity, MovementComponent.class);
    }

    private static String fmt(Vec3 at) {
        return String.format("(%.2f %.2f %.2f)", at.x, at.y, at.z);
    }

    private static void command(ServerContext sc, String command) {
        sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(), command);
    }
}
