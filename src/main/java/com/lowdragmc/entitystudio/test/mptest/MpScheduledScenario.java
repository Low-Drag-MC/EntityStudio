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
 * <b>A launch scheduled on one end, run on the same frame on both</b> — Unreal's
 * {@code ScheduleInstantMovementEffect}, across a real connection.
 *
 * <p>The thing it exists to avoid is what {@code es_mp_knockback} shows happening: an effect the
 * server applies at once reaches the client that is predicting the body only as a <b>correction</b>,
 * because the client has already simulated past that moment. Scheduled a little ahead, the client
 * hears of it before its frame and applies it there, and nothing needs correcting.
 *
 * <p>From each end. The server schedules one for the body the client drives, and the client has to
 * hear of it and run it on the same frame. Then the client schedules one itself, and it has to ride
 * the request up and be run by the server on the same frame too. <b>"The same frame" is checked
 * directly</b>: each launch ends in a landing, which both ends record with the frame it happened on
 * ({@code LastModeChangeRecord}), and the two numbers have to be equal — which also proves the server
 * numbers the client's requests as the client does. And neither launch may cost a correction.
 *
 * <p>⚠️ What this cannot reach is an effect arriving <b>late</b>, for a frame the client has already
 * run: on a local connection the client is one frame ahead of the server, and the soonest a schedule
 * can be for is the next frame, so it is always in time. A late one is put in place by a replay —
 * {@code ScheduledMovementGameTest.aLateArrivalEndsWhereAnOnTimeOneWould} drives that on one machine,
 * through the same {@code receiveScheduled} this scenario's first half arrives through.
 */
@LDLRegister(name = "es_mp_scheduled", group = "entitystudio", registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpScheduledScenario implements MPScenario {

    private static final int WALK_MS = 1200;

    private static final String CORRECTIONS = "es.mp.sched.corrections";
    private static final String GROUND_Y = "es.mp.sched.ground_y";
    private static final String SERVER_BEFORE = "es.mp.sched.server_before";
    private static final String SERVER_LANDED = "es.mp.sched.server_landed";

    /** Straight up: a launch no amount of walking can be mistaken for. */
    private static ApplyVelocityEffect launch() {
        return ApplyVelocityEffect.of(0f, 9f, 0f).forcing(MovementModes.FALLING);
    }

    @Nullable
    private static ModeChangeRecord lastChange(@Nullable MovementComponent mover) {
        return mover == null ? null : mover.rollbackBlackboard().tryGet(
                CommonBlackboard.LAST_MODE_CHANGE_RECORD, ModeChangeRecord.class);
    }

    /** The frame of the last change, or -1 before there has been one. */
    private static int lastChangeFrame(@Nullable MovementComponent mover) {
        ModeChangeRecord record = lastChange(mover);
        return record == null ? -1 : record.tick();
    }

    /** Whether the last change was a landing after {@code after}: back on its feet from a fall. */
    private static boolean landedAfter(@Nullable MovementComponent mover, int after) {
        ModeChangeRecord record = lastChange(mover);
        return record != null && record.tick() > after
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
        s.allClients("author them on each client too", b -> b
                .step("write", ctx -> EsMpFixtures.install()));

        s.server("stand the driver, the watcher behind", sc -> EsMpStage.stand(sc, 0, -6, 0f));
        s.serverSettle(20);

        s.server("give the driver a mover",
                sc -> EsMpStage.mount(sc, EsMpFixtures.MOUNT, EsMpFixtures.STRAFE_LOCKED, "control"));
        s.serverWaitUntil("the server has one", sc -> EsMpStage.driverMover(sc) != null);

        // walking, so a request goes up every tick: the server runs the body once per request, and
        // a frame the client never asks for is a frame the server never numbers
        s.client(EsMpStage.DRIVER, "the driver takes the controls and walks", b -> b
                .timeoutMs(20_000)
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

        launchAndCompare(s, "the server", true);
        launchAndCompare(s, "the client", false);

        s.teardownAllClients("give the keyboard back", b -> b
                .step("release", EsMpClient::release)
                .step("first person", EsMpClient::firstPerson));
        s.teardownServer("unmount", sc -> {
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.creative(sc);
        });
    }

    /**
     * One launch, scheduled by {@code who}, and the two ends compared: both land on the same frame,
     * and the client is not corrected.
     */
    private static void launchAndCompare(MPScenarioBuilder s, String who, boolean byServer) {
        s.server("note the server's last change of mode, before " + who + " schedules",
                sc -> sc.put(SERVER_BEFORE, lastChangeFrame(EsMpStage.driverMover(sc))));
        if (byServer) {
            s.server("schedule a launch, on the server only", sc ->
                    sc.check("scheduled", EsMpStage.driverMover(sc).scheduleInstantEffect(launch())));
        } else {
            s.client(EsMpStage.DRIVER, "schedule a launch, on the client only", b -> b
                    .check("scheduled", ctx -> EsMpClient.ownMover(ctx).scheduleInstantEffect(launch())));
        }

        s.client(EsMpStage.DRIVER, "the client is launched and lands", b -> b
                .timeoutMs(10_000)
                .waitUntil("it went up", ctx -> ctx.mc().player.getY() > ctx.<Double>get(GROUND_Y) + 1.0)
                .timeoutMs(10_000)
                .waitUntil("and came down", ctx -> {
                    var player = ctx.mc().player;
                    return player != null && player.onGround()
                            && player.getY() < ctx.<Double>get(GROUND_Y) + 0.1;
                }));
        // latched on the record rather than read off the velocity: by the time this runs the
        // server's copy may well be down again, and "is in the air now" would miss it
        s.serverWaitUntil("the server's copy was launched by " + who + " and has landed", sc ->
                landedAfter(EsMpStage.driverMover(sc), sc.<Integer>get(SERVER_BEFORE)));
        s.fetch(SERVER_LANDED, "the frame the server's copy landed on", Integer.class,
                sc -> lastChangeFrame(EsMpStage.driverMover(sc)));

        s.client(EsMpStage.DRIVER, "the two ends agree", b -> b
                .check("they landed on the same frame, so they launched on the same frame", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    int server = ctx.get(SERVER_LANDED);
                    ctx.log(who + "'s launch: landed on frame " + lastChangeFrame(mover)
                            + " here, " + server + " on the server");
                    return landedAfter(mover, -1) && lastChangeFrame(mover) == server;
                })
                .check("and the client was not corrected", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    int before = ctx.get(CORRECTIONS);
                    ctx.log("corrections " + before + " -> " + mover.correctionsApplied());
                    return mover.correctionsApplied() == before;
                })
                .step("note the corrections again", ctx -> ctx.put(CORRECTIONS,
                        EsMpClient.ownMover(ctx).correctionsApplied())));
    }
}
