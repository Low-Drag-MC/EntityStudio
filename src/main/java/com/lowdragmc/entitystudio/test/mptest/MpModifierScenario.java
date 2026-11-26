package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.movement.MoverTags;
import com.lowdragmc.entitystudio.core.movement.instant.ApplyVelocityEffect;
import com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifier;
import com.lowdragmc.entitystudio.core.movement.modifier.ScaledSpeedModifier;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.movement.TemporaryMovers;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import org.joml.Vector3f;

/**
 * A slow the server put on a standing player reaches the client predicting it.
 *
 * <p>The driver is {@code AUTONOMOUS}: it refuses the ordinary broadcast, so a correction is the only way anything the
 * server decided reaches it. When the server corrected only a client that was somewhere else, a slow on a body
 * standing still moved it nowhere, the claim of where it stood always agreed, and the client never heard of the slow:
 * it walked off at full speed and was corrected back every few ticks for as long as the slow lasted.
 *
 * <p>What makes it reach the client is Unreal's {@code ShouldReconcile}: the claim says which modifiers the body is
 * under, and a difference is a disagreement like a position is. Beyond "it arrived", this checks the other half of
 * that bargain: once it has, the two ends agree about it, rather than correcting each other for ever over a number they
 * compute differently.
 */
@LDLRegister(
        name = "es_mp_modifier",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpModifierScenario implements MPScenario {

    private static final GameplayTag TAG = GameplayTag.of("es_mp_slow");
    private static final GameplayTag CLIENT_TAG = GameplayTag.of("es_mp_client_slow");
    private static final String CORRECTIONS = "es.mp.modifier.corrections";
    private static final String SERVER_SPEED = "es.mp.modifier.server_speed";

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "movement", "modifier", "replication")
                .scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("author the fixture prefabs on the server", sc -> EsMpFixtures.install());
        s.allClients("author them on each client too", b -> b.step("write", ctx -> EsMpFixtures.install()));

        s.server("stand the driver facing +Z, the watcher behind", sc -> EsMpStage.stand(sc, 0, -6, 0f));
        s.serverSettle(20);

        s.server(
                "give the driver a mover",
                sc -> EsMpStage.mount(sc, EsMpFixtures.MOUNT, EsMpFixtures.STRAFE_LOCKED, "control"));
        s.serverWaitUntil("the server has one", sc -> EsMpStage.driverMover(sc) != null);

        s.client(EsMpStage.DRIVER, "the driver takes the controls and stands still", b -> b.timeoutMs(20_000)
                .waitUntil("the mount arrives", ctx -> EsMpClient.ownMover(ctx) != null)
                .timeoutMs(15_000)
                // a settle is the idle after the step it precedes: hung off the block's last step, it holds the next
                // segment, where trailing it would run after the block was announced and the server would not wait
                .settleMs(500)
                .waitUntil("and this copy is the one predicting", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    return mover != null && mover.role() == MovementRole.AUTONOMOUS;
                }));

        // A client's own, between its ticks, is a guess the server never made: refused, and said once — from Java as
        // from a script's run, which a client-only entry (an Input Action's) is
        s.client(
                EsMpStage.DRIVER,
                "the client's own queue, cancel and schedule are refused, and said",
                b -> b.step("try them on the predicting copy", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    ctx.check("there is a copy to try them on", mover != null);
                    ctx.check(
                            "a modifier from Java",
                            mover.queueModifier(
                                            ScaledSpeedModifier.of(0.5f, -1f).tagged(CLIENT_TAG))
                                    == MovementModifier.NO_HANDLE);
                    LinearVelocityMove push =
                            LinearVelocityMove.push(new Vector3f(0f, 0f, 3f), 1f, MoveMixMode.ADDITIVE_VELOCITY);
                    ctx.check("a layered move from Java", !mover.queueLayeredMove(push));
                    ctx.check(
                            "through the lent-mover door too, as its doc says",
                            !TemporaryMovers.start(mover.hostEntity(), push));
                    ctx.check(
                            "and said once each",
                            WarnOnce.said("movement-java-client:queueModifier")
                                    && WarnOnce.said("movement-java-client:queueLayeredMove"));
                    ctx.check(
                            "the layered moves' cancels from Java",
                            !mover.cancelLayeredMoves(LinearVelocityMove.TYPE)
                                    && !mover.cancelLayeredMove(push)
                                    && !mover.clearLayeredMoves()
                                    && mover.cancelMovementEffects() == 0);
                    ctx.check(
                            "said once each too",
                            WarnOnce.said("movement-java-client:cancelLayeredMoves")
                                    && WarnOnce.said("movement-java-client:cancelLayeredMove")
                                    && WarnOnce.said("movement-java-client:clearLayeredMoves")
                                    && WarnOnce.said("movement-java-client:cancelMovementEffects"));
                    ScriptContext run = ScriptContext.of(mover.owner(), mover, 0.05f, null);
                    ctx.check("a script's run here is a client's", !run.isServer());
                    mover.cancelModifierFromHandle(1, run);
                    mover.cancelMovementEffectsFrom(run);
                    mover.scheduleInstantMovementEffectAsAuthority(run, ApplyVelocityEffect.of(0f, 5f, 0f));
                    ctx.check(
                            "the three nodes that skipped without a word say so",
                            WarnOnce.said("movement-node-client-run:Cancel Modifier From Handle")
                                    && WarnOnce.said("movement-node-client-run:Cancel Movement Effects")
                                    && WarnOnce.said(
                                            "movement-node-client-run:Schedule Instant Movement Effect (Authority)"));
                    ctx.check(
                            "and nothing of it is on the body",
                            mover.state().modifiers.isEmpty() && !mover.hasLayeredMoves());
                }));

        // On the server and nowhere else, and on a body standing still: the client cannot guess it, and no position
        // will ever disagree about it
        s.server("slow the driver, on the server only", sc -> {
            MovementComponent mover = EsMpStage.driverMover(sc);
            mover.queueModifier(ScaledSpeedModifier.of(0.5f, -1f).tagged(TAG));
            sc.check("the server queued it", mover.state().modifiers.queuedCount() == 1);
        });

        s.client(EsMpStage.DRIVER, "the predicting client is told", b -> b.timeoutMs(5_000)
                .waitUntil("its own copy is running the slow", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    return mover != null && mover.state().modifiers.activeCount() == 1;
                })
                // the server's slow, which this copy may not end on its own: the next correction would put it back
                .step("its own cancels of it are refused", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    int handle = mover.state().modifiers.activeAt(0).handle();
                    ctx.check("by its handle", !mover.cancelModifier(handle));
                    ctx.check("by its kind", !mover.cancelModifiers(ScaledSpeedModifier.TYPE));
                    ctx.check(
                            "said once each",
                            WarnOnce.said("movement-java-client:cancelModifier")
                                    && WarnOnce.said("movement-java-client:cancelModifiers"));
                    ctx.check("and still running it", mover.state().modifiers.activeCount() == 1);
                })
                .settleMs(500)
                .step("count the corrections so far", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    ctx.put(CORRECTIONS, mover == null ? -1 : mover.correctionsApplied());
                })
                .settleMs(1_500)
                .step("hold W", EsMpClient::holdForward));

        // A watcher's copy of the driver holds the slow's tag. Nothing sends tags: they are worked out on each copy
        // from the state that travels, so this is the modifier's tags crossing the wire inside it, and the mode's
        // arriving as the mode
        s.client(EsMpStage.WATCHER, "the watcher's copy of the driver holds the slow's tag", b -> b.timeoutMs(5_000)
                .waitUntil("under the slow, so holding its tag", ctx -> {
                    MovementComponent mover = EsMpClient.moverOf(ctx, EsMpStage.DRIVER_NAME);
                    return mover != null && mover.hasGameplayTag(TAG, true);
                })
                .check("and standing, as its mode says", ctx -> {
                    MovementComponent mover = EsMpClient.moverOf(ctx, EsMpStage.DRIVER_NAME);
                    ctx.log("the watcher's copy holds "
                            + (mover == null
                                    ? "<none>"
                                    : mover.getGameplayTags().write()));
                    return mover != null && mover.hasGameplayTag(MoverTags.IS_ON_GROUND, true);
                }));

        s.fetch(
                SERVER_SPEED,
                "how fast the server has the slowed driver walking",
                Double.class,
                sc -> EsMpStage.driverDouble(sc, MovementComponent::horizontalSpeed));

        s.client(EsMpStage.DRIVER, "and walks as slowly as the server has it walking", b -> {
            b.check("at the server's speed", ctx -> {
                MovementComponent mover = EsMpClient.ownMover(ctx);
                double server = ctx.get(SERVER_SPEED);
                double here = mover == null ? Double.NaN : mover.horizontalSpeed();
                ctx.log("walking: server " + server + ", here " + here);
                return Math.abs(here - server) < 0.3;
            });
            // The claim is a number both ends work out for themselves. If they worked it out differently (a kind
            // numbered differently on each side), every request would disagree and the body would be corrected on
            // every cooldown for as long as the slow lasted
            b.check("without being corrected while it walks", ctx -> {
                MovementComponent mover = EsMpClient.ownMover(ctx);
                int before = ctx.get(CORRECTIONS);
                int now = mover == null ? Integer.MAX_VALUE : mover.correctionsApplied();
                ctx.log("corrections: " + before + " once told, " + now + " after walking");
                return now - before <= 1;
            });
            b.step("let go", EsMpClient::release);
        });

        s.server(
                "lift the slow, on the server only",
                sc -> sc.check("it was there to lift", EsMpStage.driverMover(sc).cancelFeaturesWithTag(TAG, true)));

        s.client(EsMpStage.DRIVER, "and the client is told that too", b -> b.timeoutMs(5_000)
                .waitUntil("its own copy has stopped running it", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    return mover != null && mover.state().modifiers.isEmpty();
                }));

        s.client(EsMpStage.WATCHER, "and the watcher's copy lets go of the tag", b -> b.timeoutMs(5_000)
                .waitUntil("no longer holding it", ctx -> {
                    MovementComponent mover = EsMpClient.moverOf(ctx, EsMpStage.DRIVER_NAME);
                    return mover != null && !mover.hasGameplayTag(TAG, true);
                }));

        s.teardownAllClients("give the keyboard back", b -> b.step("release", EsMpClient::release)
                .step("first person", EsMpClient::firstPerson));
        s.teardownServer("unmount", sc -> {
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.creative(sc);
        });
    }
}
