package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import net.minecraft.util.Mth;
import org.joml.Vector3f;

/**
 * <b>What a client that does not have the prefab actually does — measured, not assumed.</b>
 *
 * <p>{@code ESAssets.forServer} says, in as many words, that "a dedicated server needs those files
 * shipped to it; an id it cannot read degrades to an entity with no tree, which is what a client
 * without the asset does too." That sentence has been in the source for a while and <b>nobody had
 * ever seen it happen</b>:
 * in single player there is one game directory, so a side that is missing an asset is not a state
 * the game can be in.
 *
 * <p>So this scenario puts one client in exactly that state on purpose. Everyone authors the
 * fixtures; then the watcher <b>deletes the prefab from its own library</b> and nothing else changes.
 * The driver mounts it and strafes as usual.
 *
 * <h2>This is not a test of a bug</h2>
 *
 * <p>It pins the contract and prices it. Three things must hold no matter what — the game does not
 * crash, the entity is still there, and the mount attachment still <i>arrives</i> (so the failure is
 * asset resolution and not replication, which are two very different fixes) — and those are the
 * checks. The fourth thing is a <b>number</b>: how wrong the body angle drawn by an asset-less client
 * is, which is the cost of not shipping prefabs, expressed in degrees rather than in prose.
 *
 * <p>It is also the test that will have to change when {@code assets/} versus {@code data/} is
 * finally decided (docs/design/README §3.1). The day the server ships prefabs to clients, the
 * watcher below will build a tree and this scenario will go red — deliberately, saying so, with the
 * old number next to the new one.
 */
@LDLRegister(
        name = "es_mp_missing_prefab",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpMissingPrefabScenario implements MPScenario {

    private static final int STRAFE_MS = 1500;

    private static final String SERVER_YAW = "es.mp.absent.server_yaw";
    private static final String SERVER_TRAVEL_YAW = "es.mp.absent.server_travel_yaw";

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "movement", "replication", "assets")
                .scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("author the fixture prefabs on the server", sc -> EsMpFixtures.install());
        s.allClients("author them on each client too", b -> b.step("write", ctx -> EsMpFixtures.install()));

        // ...and then take it away from exactly one of them. Deleting rather than never writing it,
        // because the run directory survives between runs and "never written" would silently become
        // "left over from last time" the first time this scenario is reordered.
        s.client(
                EsMpStage.WATCHER,
                "the watcher loses the prefab from its library",
                b -> b.step("delete it", ctx -> {
                    boolean had = EsMpFixtures.uninstall(EsMpFixtures.STRAFE_LOCKED);
                    ctx.check("it was there to delete, so this really is the missing-asset case", had);
                    ctx.check("and now it is not", !EsMpFixtures.has(EsMpFixtures.STRAFE_LOCKED));
                }));

        s.server("stand them on the ground", sc -> EsMpStage.stand(sc, 0, -6, 0f));
        s.serverSettle(20);

        s.server("mount the prefab on the driver", sc -> {
            EsMpStage.resetDriver(sc);
            EsMpStage.mount(sc, EsMpFixtures.MOUNT, EsMpFixtures.STRAFE_LOCKED, "control");
        });
        s.serverWaitUntil(
                "the server, which does have the asset, builds its tree", sc -> EsMpStage.driverMover(sc) != null);

        s.client(EsMpStage.DRIVER, "the driver, which also has it, takes the controls", b -> b.timeoutMs(20_000)
                .waitUntil("the tree builds here", ctx -> EsMpClient.ownMover(ctx) != null)
                .settleMs(STRAFE_MS)
                .step("hold A", EsMpClient::holdLeft));

        s.fetch(
                SERVER_YAW,
                "the body angle the server holds",
                Double.class,
                sc -> EsMpStage.driverDouble(sc, MovementComponent::yaw));
        s.fetch(
                SERVER_TRAVEL_YAW,
                "which way the server has the driver travelling",
                Double.class,
                MpMissingPrefabScenario::serverTravelYaw);

        s.client(EsMpStage.WATCHER, "the watcher, which does not have it, copes", b -> {
            // The separation that makes this diagnosable. The mount is entity data and replicates
            // whether or not this side can resolve it; only the TREE needs the file. If this check
            // ever fails the fault is in replication and has nothing to do with assets, and the two
            // would otherwise present identically as "the watcher sees nothing".
            b.timeoutMs(20_000)
                    .waitUntil(
                            "the mount attachment still arrives",
                            ctx -> EsMpClient.mountCount(ctx, EsMpStage.DRIVER_NAME) > 0);

            b.check("but no tree is built from it", ctx -> {
                boolean built = EsMpClient.hasInstance(ctx, EsMpStage.DRIVER_NAME, EsMpFixtures.MOUNT);
                ctx.log("the watcher's tree for the driver: " + (built ? "built" : "absent"));
                return !built;
            });
            b.check("and therefore no mover", ctx -> EsMpClient.moverOf(ctx, EsMpStage.DRIVER_NAME) == null);

            // The three things that must hold whatever the asset situation is.
            b.check("the driver is still there and still moving on this screen", ctx -> {
                double speed = EsMpClient.observedSpeed(ctx, EsMpStage.DRIVER_NAME);
                ctx.log("the watcher sees the driver moving at about " + speed + " b/s");
                return speed > 0.5;
            });

            // The price, in degrees. Not an assertion about a right answer — there is no right
            // answer available to a client with no prefab — but a recorded measurement of how far
            // out the drawn body is, which is what makes "ship prefabs to clients" a decision with a
            // number attached rather than a matter of taste.
            b.step("price the missing asset", ctx -> {
                double server = ctx.get(SERVER_YAW);
                double travel = ctx.get(SERVER_TRAVEL_YAW);
                float drawn = EsMpClient.drawnBodyYaw(ctx, EsMpStage.DRIVER_NAME);
                float off = Mth.wrapDegrees((float) (server - drawn));
                ctx.log("the server has the body at " + server + " and the travel at " + travel
                        + "; with no prefab this client draws it at " + drawn
                        + " -> " + Math.abs(off) + " degrees wrong, and nothing said so");
                ctx.attach("bodyAngleErrorDegrees", String.valueOf(Math.abs(off)));
            });

            b.step("look at the driver", ctx -> EsMpClient.lookAt(ctx, EsMpStage.DRIVER_NAME));
            b.settleMs(300).screenshot("30_watcher_without_the_prefab");
        });

        s.client(EsMpStage.DRIVER, "the driver lets go", b -> b.step("release", EsMpClient::release));

        s.server("unmount", sc -> EsMpStage.unmount(sc, EsMpFixtures.MOUNT));

        // Put the library back, so this scenario cannot decide what the next one is testing.
        s.teardownAllClients("restore the library", b -> b.step("rewrite the fixtures", ctx -> EsMpFixtures.install()));
        s.teardownServer("hand the players back to vanilla", sc -> {
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.creative(sc);
        });
    }

    private static double serverTravelYaw(ServerContext sc) {
        MovementComponent mover = EsMpStage.driverMover(sc);
        if (mover == null) {
            return Double.NaN;
        }
        Vector3f velocity = mover.velocity(new Vector3f());
        return Orientation.yawOf(velocity.x, velocity.z);
    }
}
