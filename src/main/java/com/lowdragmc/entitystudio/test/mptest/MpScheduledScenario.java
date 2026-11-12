package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.movement.CommonBlackboard;
import com.lowdragmc.entitystudio.core.movement.ModeChangeRecord;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.instant.ApplyVelocityEffect;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A launch the server schedules as the authority runs on the same frame on both ends; one the
 * client asks for itself runs on the client only</b> — Unreal's
 * {@code Schedule Instant Movement Effect (Authority)} and its plain {@code QueueInstantMovementEffect}
 * / {@code ScheduleInstantMovementEffect}, across a real connection.
 *
 * <p>The first thing it exists to avoid is what {@code es_mp_knockback} shows happening: an effect the
 * server applies at once reaches the client that is predicting the body only as a <b>correction</b>,
 * because the client has already simulated past that moment. Scheduled a little ahead, the client
 * hears of it before its frame and applies it there, and nothing needs correcting. <b>"The same
 * frame" is checked directly</b>: the launch ends in a landing, which both ends record with the frame
 * it happened on ({@code LastModeChangeRecord}), and the two numbers have to be equal — which also
 * proves the server numbers the client's requests as the client does.
 *
 * <p>⭐⭐ The second is the other direction, and it is a rule rather than an optimisation: <b>each end
 * places its own</b>. A launch the client queues or schedules for itself is its own prediction; the
 * server never runs it, so the server's copy of the body stays on the ground and the client is
 * corrected back down to it. These used to ride the client's request up and be run by the server —
 * which is a client moving its own body on the server however it likes.
 *
 * <p>⚠️ What this cannot reach is an effect arriving <b>late</b>, for a frame the client has already
 * run: on a local connection the client is one frame ahead of the server, and the soonest a schedule
 * can be for is the next frame, so it is always in time. A late one is put in place by a replay —
 * {@code ScheduledMovementGameTest.aLateArrivalEndsWhereAnOnTimeOneWould} drives that on one machine,
 * through the same {@code receiveScheduled} this scenario's first half arrives through.
 */
@LDLRegister(
        name = "es_mp_scheduled",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpScheduledScenario implements MPScenario {

    private static final int WALK_MS = 1200;

    private static final String CORRECTIONS = "es.mp.sched.corrections";
    private static final String GROUND_Y = "es.mp.sched.ground_y";
    private static final String SERVER_BEFORE = "es.mp.sched.server_before";
    private static final String SERVER_LANDED = "es.mp.sched.server_landed";
    private static final String RISE_BEFORE = "es.mp.sched.rise_before";

    /** Straight up: a launch no amount of walking can be mistaken for. */
    private static ApplyVelocityEffect launch() {
        return ApplyVelocityEffect.of(0f, 9f, 0f).forcing(MovementModes.FALLING);
    }

    @Nullable
    private static ModeChangeRecord lastChange(@Nullable MovementComponent mover) {
        return mover == null
                ? null
                : mover.rollbackBlackboard().tryGet(CommonBlackboard.LAST_MODE_CHANGE_RECORD, ModeChangeRecord.class);
    }

    /** The frame of the last change, or -1 before there has been one. */
    private static int lastChangeFrame(@Nullable MovementComponent mover) {
        ModeChangeRecord record = lastChange(mover);
        return record == null ? -1 : record.tick();
    }

    /** Whether the last change was a landing after {@code after}: back on its feet from a fall. */
    private static boolean landedAfter(@Nullable MovementComponent mover, int after) {
        ModeChangeRecord record = lastChange(mover);
        return record != null
                && record.tick() > after
                && MovementModes.FALLING.equals(record.previousMode())
                && !MovementModes.FALLING.equals(record.mode());
    }

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "movement", "scheduling", "replication")
                .scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("author the fixture prefabs on the server", sc -> EsMpFixtures.install());
        s.allClients("author them on each client too", b -> b.step("write", ctx -> EsMpFixtures.install()));

        s.server("stand the driver, the watcher behind", sc -> EsMpStage.stand(sc, 0, -6, 0f));
        s.serverSettle(20);

        s.server(
                "give the driver a mover",
                sc -> EsMpStage.mount(sc, EsMpFixtures.MOUNT, EsMpFixtures.STRAFE_LOCKED, "control"));
        s.serverWaitUntil("the server has one", sc -> EsMpStage.driverMover(sc) != null);

        // walking, so a request goes up every tick: the server runs the body once per request, and
        // a frame the client never asks for is a frame the server never numbers
        s.client(EsMpStage.DRIVER, "the driver takes the controls and walks", b -> b.timeoutMs(20_000)
                .waitUntil("the mount arrives", ctx -> EsMpClient.ownMover(ctx) != null)
                .timeoutMs(15_000)
                .waitUntil("and this copy is the one predicting", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    return mover != null && mover.role() == MovementRole.AUTONOMOUS;
                })
                .settleMs(WALK_MS)
                .step("hold W", EsMpClient::holdForward)
                .settleMs(WALK_MS)
                .step("note the corrections so far", ctx -> {
                    ctx.put(CORRECTIONS, EsMpClient.ownMover(ctx).correctionsApplied());
                    ctx.put(GROUND_Y, ctx.mc().player.getY());
                }));

        aLaunchTheClientAsksForIsItsOwn(s, "schedules", true);
        // ⚠️ Straight after, while the client still keeps its own launch for a replay of its frame:
        // what the client schedules for itself and what the server sends it are numbered apart, and
        // an entry of one taken for the other's would drop the server's launch as heard already
        theServersLaunchRunsOnTheSameFrame(s);
        aLaunchTheClientAsksForIsItsOwn(s, "queues", false);
        aPlainServerScheduleIsTheServersOwn(s);

        s.teardownAllClients("give the keyboard back", b -> b.step("release", EsMpClient::release)
                .step("first person", EsMpClient::firstPerson));
        s.teardownServer("unmount", sc -> {
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.creative(sc);
        });
    }

    /**
     * One launch, scheduled by the server as the authority, and the two ends compared: both land on
     * the same frame, and the client is not corrected.
     */
    private static void theServersLaunchRunsOnTheSameFrame(MPScenarioBuilder s) {
        s.server(
                "note the server's last change of mode, before it schedules",
                sc -> sc.put(SERVER_BEFORE, lastChangeFrame(EsMpStage.driverMover(sc))));
        s.server(
                "schedule a launch as the authority, on the server only",
                sc -> sc.check("scheduled", EsMpStage.driverMover(sc).scheduleInstantEffectAsAuthority(launch())));

        s.client(EsMpStage.DRIVER, "the client is launched and lands", b -> b.timeoutMs(10_000)
                .waitUntil("it went up", ctx -> ctx.mc().player.getY() > ctx.<Double>get(GROUND_Y) + 1.0)
                .timeoutMs(10_000)
                .waitUntil("and came down", ctx -> {
                    var player = ctx.mc().player;
                    return player != null && player.onGround() && player.getY() < ctx.<Double>get(GROUND_Y) + 0.1;
                }));
        // latched on the record rather than read off the velocity: by the time this runs the
        // server's copy may well be down again, and "is in the air now" would miss it
        s.serverWaitUntil(
                "the server's copy was launched and has landed",
                sc -> landedAfter(EsMpStage.driverMover(sc), sc.<Integer>get(SERVER_BEFORE)));
        s.fetch(
                SERVER_LANDED,
                "the frame the server's copy landed on",
                Integer.class,
                sc -> lastChangeFrame(EsMpStage.driverMover(sc)));

        s.client(EsMpStage.DRIVER, "the two ends agree", b -> b.check(
                        "they landed on the same frame, so they launched on the same frame", ctx -> {
                            MovementComponent mover = EsMpClient.ownMover(ctx);
                            int server = ctx.get(SERVER_LANDED);
                            ctx.log("the server's launch: landed on frame " + lastChangeFrame(mover) + " here, "
                                    + server + " on the server");
                            return landedAfter(mover, -1) && lastChangeFrame(mover) == server;
                        })
                .check("and the client was not corrected", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    int before = ctx.get(CORRECTIONS);
                    ctx.log("corrections " + before + " -> " + mover.correctionsApplied());
                    return mover.correctionsApplied() == before;
                })
                .step(
                        "note the corrections again",
                        ctx -> ctx.put(CORRECTIONS, EsMpClient.ownMover(ctx).correctionsApplied())));
    }

    /**
     * ⭐⭐ One launch the client {@code how}s for itself: it runs on the client, and the server — which
     * runs only what its own code queued — keeps its copy on the ground and pulls the client back down
     * to it.
     *
     * <p>"It ran on the client" is read off the corrections rather than off the client's height: the
     * client is up for a tick or two before it is put back, and {@code correctionRise} — the signed sum
     * of how far corrections moved it — records the pull down however briefly it was up.
     */
    private static void aLaunchTheClientAsksForIsItsOwn(MPScenarioBuilder s, String how, boolean schedule) {
        s.server(
                "note the server's last change of mode, before the client " + how + " a launch",
                sc -> sc.put(SERVER_BEFORE, lastChangeFrame(EsMpStage.driverMover(sc))));
        s.client(EsMpStage.DRIVER, "the client " + how + " a launch for itself", b -> b.step(
                        "note how far corrections have pulled it so far",
                        ctx -> ctx.put(RISE_BEFORE, EsMpClient.ownMover(ctx).correctionRise()))
                .check(
                        how,
                        ctx -> schedule
                                ? EsMpClient.ownMover(ctx).scheduleInstantEffect(launch())
                                : EsMpClient.ownMover(ctx).queueInstantEffect(launch())));

        s.client(EsMpStage.DRIVER, "it ran it, and was put back down by the server", b -> b.timeoutMs(10_000)
                .waitUntil("corrected down from where its own launch took it, and on the ground", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    var player = ctx.mc().player;
                    double pulled = ctx.<Double>get(RISE_BEFORE) - mover.correctionRise();
                    ctx.log("corrections " + ctx.get(CORRECTIONS) + " -> " + mover.correctionsApplied()
                            + ", pulled down " + pulled + ", at " + player.getY());
                    return mover.correctionsApplied() > ctx.<Integer>get(CORRECTIONS)
                            && pulled > 0.2
                            && player.onGround()
                            && player.getY() < ctx.<Double>get(GROUND_Y) + 0.1;
                })
                .settleMs(1000)
                .step(
                        "note the corrections again",
                        ctx -> ctx.put(CORRECTIONS, EsMpClient.ownMover(ctx).correctionsApplied())));
        s.server(
                "the server's copy was never launched",
                sc -> sc.check(
                        "no launch and so no landing: its last change of mode is the one before",
                        lastChangeFrame(EsMpStage.driverMover(sc)) == sc.<Integer>get(SERVER_BEFORE)));
    }

    /**
     * One launch the server schedules <b>plainly</b> — Unreal's {@code ScheduleInstantMovementEffect},
     * which is that endpoint's own: it runs on the server, and the client, which was never told,
     * learns of it by being corrected. Telling it is what the authority's kind is for.
     */
    private static void aPlainServerScheduleIsTheServersOwn(MPScenarioBuilder s) {
        // ⚠️ Longer than the 128 frames the client keeps the launch it scheduled for itself: each end
        // numbers what it schedules for itself from -1, so a copy of this one that reached the client
        // by mistake would be dropped there as heard already — and the client, corrected for the
        // wrong reason, would hide the mistake this is here to catch
        s.serverSettle(150);
        s.server(
                "note the server's last change of mode, before its own schedule",
                sc -> sc.put(SERVER_BEFORE, lastChangeFrame(EsMpStage.driverMover(sc))));
        s.server(
                "schedule a launch plainly, on the server only",
                sc -> sc.check("scheduled", EsMpStage.driverMover(sc).scheduleInstantEffect(launch())));
        s.serverWaitUntil(
                "the server's copy was launched and has landed",
                sc -> landedAfter(EsMpStage.driverMover(sc), sc.<Integer>get(SERVER_BEFORE)));
        s.client(EsMpStage.DRIVER, "the client was not told, and was corrected into it", b -> b.timeoutMs(10_000)
                .waitUntil("corrected, and back on the ground", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    var player = ctx.mc().player;
                    ctx.log("corrections " + ctx.get(CORRECTIONS) + " -> " + mover.correctionsApplied() + ", at "
                            + player.getY());
                    return mover.correctionsApplied() > ctx.<Integer>get(CORRECTIONS)
                            && player.onGround()
                            && player.getY() < ctx.<Double>get(GROUND_Y) + 0.1;
                }));
    }
}
