package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.movement.instant.SetGravityEffect;
import com.lowdragmc.entitystudio.core.movement.instant.SetUpDirectionEffect;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.movement.MovementView;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>A gravity flip, scheduled by the server, across a real connection</b> (doc 43, R9.7).
 *
 * <p>A body's gravity and up are simulation state (doc 43 §2.1): they are replayed, saved and sent,
 * which is what lets a flip be <i>scheduled</i> — {@code SetGravityEffect} and
 * {@code SetUpDirectionEffect} through {@code scheduleInstantEffectAsAuthority}, which the client
 * predicting the body hears of ahead of time and runs on the same frame as the server. So the flip must cost that
 * client <b>no correction</b>: the state it predicts and the state the server confirms both hold the
 * override from the same frame on, or they would differ and be corrected.
 *
 * <p>And a third party must see it: the watcher's copy of the driver is a proxy told its state over
 * the wire, and it has to publish the frame on the entity (so the body is drawn standing on the wall)
 * and take it back when the flip is undone.
 *
 * <p>⚠️ Weightless and only turned, for the reason {@code es_gravity} gives: a body stood on a wall
 * is still swept by vanilla's world-up collision until doc 43 §4 is decided.
 */
@LDLRegister(
        name = "es_mp_gravity",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpGravityScenario implements MPScenario {

    private static final String CORRECTIONS = "es.mp.gravity.corrections";
    private static final Vector3f WALL = new Vector3f(1f, 0f, 0f);

    @Nullable
    private static Vector3f upOf(@Nullable MovementView mover) {
        return mover == null ? null : mover.upDirection(new Vector3f());
    }

    private static boolean onTheWall(@Nullable MovementView mover) {
        Vector3f up = upOf(mover);
        return up != null && up.dot(WALL) > 0.999f;
    }

    private static boolean upright(@Nullable MovementView mover) {
        Vector3f up = upOf(mover);
        return up != null && up.y > 0.999f;
    }

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "movement", "gravity", "replication")
                .scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("author the fixture prefabs on the server", sc -> EsMpFixtures.install());
        s.allClients("author them on each client too", b -> b.step("write", ctx -> EsMpFixtures.install()));

        // ⚠️ Off to the side of +x, the way the driver's up will point: looking along it, a body lying
        // along +x is seen end-on and reads as a small figure standing up — the first screenshot of
        // this was exactly that, and proved nothing
        s.server("stand the driver, the watcher six blocks south", sc -> EsMpStage.stand(sc, 0, 6, 180f));
        s.serverSettle(20);

        s.server(
                "give the driver a mover",
                sc -> EsMpStage.mount(sc, EsMpFixtures.MOUNT, EsMpFixtures.STRAFE_LOCKED, "control"));
        s.serverWaitUntil("the server has one", sc -> EsMpStage.driverMover(sc) != null);

        s.client(EsMpStage.DRIVER, "the driver takes the controls", b -> b.timeoutMs(20_000)
                .waitUntil("the mount arrives", ctx -> EsMpClient.ownMover(ctx) != null)
                .timeoutMs(15_000)
                .waitUntil("and this copy is the one predicting", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    return mover != null && mover.role() == MovementRole.AUTONOMOUS;
                })
                .settleMs(1000)
                .step(
                        "note the corrections so far",
                        ctx -> ctx.put(CORRECTIONS, EsMpClient.ownMover(ctx).correctionsApplied())));

        s.server("schedule the flip, on the server only: weightless, and up is +x", sc -> {
            MovementComponent mover = EsMpStage.driverMover(sc);
            sc.check("gravity scheduled", mover.scheduleInstantEffectAsAuthority(SetGravityEffect.of(0f, 0f, 0f)));
            sc.check(
                    "up scheduled",
                    mover.scheduleInstantEffectAsAuthority(SetUpDirectionEffect.of(WALL.x, WALL.y, WALL.z)));
        });
        s.serverWaitUntil("the server's copy is on the wall", sc -> onTheWall(EsMpStage.driverMover(sc)));

        s.client(EsMpStage.DRIVER, "the driver flipped with it", b -> b.timeoutMs(10_000)
                .waitUntil("its own copy is on the wall", ctx -> onTheWall(EsMpClient.ownMover(ctx)))
                .settleMs(1000)
                .check("on the same frame as the server — nothing was corrected", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    int before = ctx.get(CORRECTIONS);
                    ctx.log("corrections " + before + " -> " + mover.correctionsApplied());
                    return mover.correctionsApplied() == before;
                }));

        s.client(EsMpStage.WATCHER, "the watcher sees the driver on the wall", b -> {
            b.timeoutMs(10_000)
                    .waitUntil(
                            "its copy of the driver is on the wall",
                            ctx -> onTheWall(EsMpClient.moverOf(ctx, EsMpStage.DRIVER_NAME)));
            b.timeoutMs(5_000).waitUntil("and the driver's body says so, for the drawing", ctx -> {
                Player driver = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
                MovementView frame =
                        driver == null ? null : IESEntity.of(driver).esBodyFrame();
                return frame != null && onTheWall(frame);
            });
            b.step("look at the driver", ctx -> EsMpClient.lookAt(ctx, EsMpStage.DRIVER_NAME));
            b.settleMs(600).screenshot("50_gravity_the_watcher_sees_the_driver_on_the_wall");
        });

        s.server("schedule the way back, on the server only", sc -> {
            MovementComponent mover = EsMpStage.driverMover(sc);
            sc.check("up scheduled", mover.scheduleInstantEffectAsAuthority(SetUpDirectionEffect.cleared()));
            sc.check("gravity scheduled", mover.scheduleInstantEffectAsAuthority(SetGravityEffect.cleared()));
        });
        s.serverWaitUntil("the server's copy is upright", sc -> upright(EsMpStage.driverMover(sc)));

        s.client(EsMpStage.DRIVER, "the driver came back with it", b -> b.timeoutMs(10_000)
                .waitUntil("its own copy is upright", ctx -> upright(EsMpClient.ownMover(ctx)))
                .settleMs(1000)
                .check("and still nothing was corrected", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    int before = ctx.get(CORRECTIONS);
                    ctx.log("corrections " + before + " -> " + mover.correctionsApplied());
                    return mover.correctionsApplied() == before;
                }));

        s.client(EsMpStage.WATCHER, "the watcher sees the driver upright again", b -> b.timeoutMs(10_000)
                .waitUntil("the driver's body has let go of its frame", ctx -> {
                    Player driver = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
                    return driver != null && IESEntity.of(driver).esBodyFrame() == null;
                }));

        s.teardownAllClients("give the keyboard back", b -> b.step("release", EsMpClient::release)
                .step("first person", EsMpClient::firstPerson));
        s.teardownServer("unmount", sc -> {
            MovementComponent mover = EsMpStage.driverMover(sc);
            if (mover != null) {
                mover.setUpDirectionOverride(false, new Vector3f());
                mover.setGravityOverride(false, new Vector3f());
            }
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.creative(sc);
        });
    }
}
