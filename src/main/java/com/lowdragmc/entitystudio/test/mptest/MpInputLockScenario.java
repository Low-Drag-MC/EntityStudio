package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;

/**
 * A lock the server takes on a player reaches the machine that makes their input.
 *
 * <p>A player's walk and view are made on their own client and only replayed on the server, so a lock taken on the
 * server's copy of their controller gates nothing, which is how {@code /es lock} once reported success and changed
 * nothing. Client Ignore Move / Look Input (doc 47) send it to that player instead. This is the whole trip: taken
 * from the server, it is held on the driver's own copy and not on the server's, so the driver's W goes nowhere; the
 * watcher's copy of the driver is not told; and Client Reset Ignore Input Flags lets the driver walk again.
 */
@LDLRegister(
        name = "es_mp_input_lock",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpInputLockScenario implements MPScenario {

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "input", "controller", "rpc")
                .scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("author the fixture prefabs on the server", sc -> EsMpFixtures.install());
        s.allClients("author them on each client too", b -> b.step("write", ctx -> EsMpFixtures.install()));

        s.server("stand the driver facing +Z, the watcher behind", sc -> EsMpStage.stand(sc, 0, -6, 0f));
        s.serverSettle(20);

        s.server(
                "give the driver a controller",
                sc -> EsMpStage.mount(sc, EsMpFixtures.MOUNT, EsMpFixtures.STRAFE_LOCKED, "control"));
        s.serverWaitUntil("the server has one", sc -> EsMpStage.driverController(sc) != null);

        // A settle is the idle after the step it precedes. Hung off the last step of a block it holds the next segment;
        // left trailing, it runs after the segment is announced, and the other processes do not wait for it.
        s.client(EsMpStage.DRIVER, "the driver takes the controls and stands still", b -> b.timeoutMs(20_000)
                .waitUntil("the mount arrives", ctx -> EsMpClient.ownController(ctx) != null)
                .timeoutMs(15_000)
                .settleMs(500)
                .waitUntil("and this copy is the one predicting", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    return mover != null && mover.role() == MovementRole.AUTONOMOUS;
                }));

        // one lock at a time, so each call is seen to send its own: the walk's alone first
        s.server("lock the driver's walk, from the server", sc -> {
            ControllerComponent controller = EsMpStage.driverController(sc);
            sc.check("the walk's lock was sent", controller.clientIgnoreMoveInput(true));
            // the server makes none of the driver's input: a lock held here is the one that gates nothing
            sc.check(
                    "the server's copy holds neither",
                    !controller.isMoveInputIgnored() && !controller.isLookInputIgnored());
        });

        // half a second after the walk's arrived, for a view's lock sent with it to have arrived too
        s.client(EsMpStage.DRIVER, "the driver's own copy holds the walk's, and only that", b -> b.timeoutMs(5_000)
                .settleMs(500)
                .waitUntil("the walk is locked on this machine", ctx -> {
                    ControllerComponent controller = EsMpClient.ownController(ctx);
                    return controller != null && controller.isMoveInputIgnored();
                })
                .check("the view is not", ctx -> !EsMpClient.ownController(ctx).isLookInputIgnored()));

        s.server("and the view's", sc -> {
            ControllerComponent controller = EsMpStage.driverController(sc);
            sc.check("the view's lock was sent", controller.clientIgnoreLookInput(true));
            sc.check(
                    "the server's copy still holds neither",
                    !controller.isMoveInputIgnored() && !controller.isLookInputIgnored());
        });

        s.client(EsMpStage.DRIVER, "the driver's own copy holds both, and W goes nowhere", b -> b.timeoutMs(5_000)
                .waitUntil("the walk and the view are locked on this machine", ctx -> {
                    ControllerComponent controller = EsMpClient.ownController(ctx);
                    return controller != null && controller.isMoveInputIgnored() && controller.isLookInputIgnored();
                })
                .settleMs(1_000)
                .step("hold W", EsMpClient::holdForward)
                // the stillness below is the lock's only if the walk was asked for
                .check("W is held, as the actions read it", EsMpClient::forwardHeld)
                .check("standing still", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    double speed = mover == null ? Double.NaN : mover.horizontalSpeed();
                    ctx.log("locked, holding W: " + speed);
                    return speed < 0.1;
                })
                .step("let go", EsMpClient::release));

        // a client call goes to the player it is for, not to everyone who can see them
        s.client(
                EsMpStage.WATCHER,
                "the watcher's copy of the driver was not told",
                b -> b.check("no lock on it", ctx -> {
                    ControllerComponent controller = EsMpClient.controllerOf(ctx, EsMpStage.DRIVER_NAME);
                    return controller != null && !controller.isMoveInputIgnored() && !controller.isLookInputIgnored();
                }));

        s.server(
                "free them, from the server",
                sc -> sc.check(
                        "the release was sent", EsMpStage.driverController(sc).clientResetIgnoreInputFlags()));

        s.client(EsMpStage.DRIVER, "and the driver walks again", b -> b.timeoutMs(5_000)
                .waitUntil("nothing is held on this machine", ctx -> {
                    ControllerComponent controller = EsMpClient.ownController(ctx);
                    return controller != null && !controller.isMoveInputIgnored() && !controller.isLookInputIgnored();
                })
                .settleMs(1_000)
                .step("hold W", EsMpClient::holdForward)
                .check("walking", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    double speed = mover == null ? Double.NaN : mover.horizontalSpeed();
                    ctx.log("free, holding W: " + speed);
                    return speed > 1.0;
                })
                .step("let go", EsMpClient::release));

        s.teardownAllClients("give the keyboard back", b -> b.step("release", EsMpClient::release)
                .step("first person", EsMpClient::firstPerson));
        s.teardownServer("unmount", sc -> {
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.creative(sc);
        });
    }
}
