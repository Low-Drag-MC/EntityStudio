package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.Boat;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.joml.Vector3f;

/**
 * A predicting player standing on a boat the server sails and turns (doc 58 §9). The client sees the boat a vanilla
 * interpolation behind the server, so the same place on the deck is a different place in the world on the two ends:
 * the server compares the client's claim on the deck and does not correct it, and the watcher draws the rider on the
 * boat as the watcher sees the boat, not sliding about on it.
 *
 * <p>The boat is moved at the end of the server's level tick, after the entities: a base moving after its rider,
 * which the carry after the level's tick ({@code BasedRiders}) catches.
 */
@LDLRegister(
        name = "es_mp_based_boat",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpBasedBoatScenario implements MPScenario {

    private static final String CORRECTIONS = "es.mp.based_boat.corrections";
    private static final String ON_DECK = "es.mp.based_boat.on_deck";
    private static final String BOAT_ID = "es.mp.based_boat.boat";

    /** Blocks a tick along +X, and degrees a tick about up, the server sails the boat at. */
    private volatile double speed;

    private volatile float turnRate;
    /**
     * Speeding up and slowing down by turns: what tells a rider drawn on the boat as the watcher has it from one drawn
     * where the server had the boat. At a steady speed the two differ by a steady lag, and a steady offset looks
     * exactly like standing still on the deck.
     */
    private volatile boolean surging;

    private volatile int boatId = -1;
    private Consumer<LevelTickEvent.Post> sail;

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "movement", "prediction")
                .scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("author the fixture prefabs on the server", sc -> EsMpFixtures.install());
        s.allClients("author them on each client too", b -> b.step("write", ctx -> EsMpFixtures.install()));
        s.server("stand the driver, the watcher to the north", sc -> EsMpStage.stand(sc, 0, -7, 0f));
        s.serverSettle(20);

        s.server("a boat under the driver, and the driver on it", sc -> {
            ServerLevel level = sc.server().overworld();
            Boat boat = EntityType.BOAT.create(level);
            boat.moveTo(EsMpStage.X, EsMpStage.Y, EsMpStage.Z, 0f, 0f);
            boat.setNoGravity(true);
            level.addFreshEntity(boat);
            boatId = boat.getId();
            ServerPlayer driver = sc.player(EsMpStage.DRIVER);
            double top = boat.getBoundingBox().maxY;
            driver.teleportTo(level, EsMpStage.X, top, EsMpStage.Z, 0f, 0f);
            driver.connection.teleport(EsMpStage.X, top, EsMpStage.Z, 0f, 0f);
            sail = event -> {
                if (event.getLevel() == level && boatId >= 0 && level.getEntity(boatId) instanceof Boat sailing) {
                    double step = surging ? (level.getGameTime() / 10 % 2 == 0 ? 0.05 : 0.25) : speed;
                    sailing.setPos(sailing.getX() + step, sailing.getY(), sailing.getZ());
                    sailing.setYRot(sailing.getYRot() + turnRate);
                    sailing.setDeltaMovement(0, 0, 0);
                }
            };
            NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, false, LevelTickEvent.Post.class, sail);
            EsMpStage.mount(sc, EsMpFixtures.MOUNT, EsMpFixtures.STRAFE_LOCKED, "replace");
        });
        s.serverWaitUntil("the server has the driver's mover on the boat", sc -> {
            MovementComponent mover = EsMpStage.driverMover(sc);
            return mover != null
                    && mover.state().hasMovementBase()
                    && mover.state().movementBaseKey() == boatId;
        });
        s.fetch(BOAT_ID, "which boat", Integer.class, sc -> boatId);
        s.client(EsMpStage.DRIVER, "the driver predicts, standing on the boat", b -> b.step(
                        "hands off", EsMpClient::release)
                .timeoutMs(20_000)
                .waitUntil("its copy is the one predicting, on the boat", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    return mover != null
                            && mover.role() == MovementRole.AUTONOMOUS
                            && mover.state().hasMovementBase()
                            && mover.state().movementBaseKey() == ctx.<Integer>get(BOAT_ID);
                })
                .settleMs(500)
                .step(
                        "note its corrections",
                        ctx -> ctx.put(CORRECTIONS, EsMpClient.ownMover(ctx).correctionsApplied())));

        s.server("sail at two blocks a second", sc -> speed = 0.1);
        sailing(s, "sailing straight");
        s.server("and turn, sixty degrees a second", sc -> turnRate = 3f);
        sailing(s, "sailing and turning");
        s.server("surge: a twentieth and a quarter of a block a tick, by turns", sc -> {
            turnRate = 0;
            surging = true;
        });
        sailing(s, "surging");

        s.server("stop", sc -> {
            surging = false;
            speed = 0;
            turnRate = 0;
        });
        s.serverSettle(10);
        s.server("the server's driver is still on the boat, a long way on", sc -> {
            MovementComponent mover = EsMpStage.driverMover(sc);
            sc.check("on the boat", mover != null && mover.state().movementBaseKey() == boatId);
            double came = sc.player(EsMpStage.DRIVER).getX() - EsMpStage.X;
            sc.log("the boat carried the driver " + came + " blocks east");
            sc.check("carried by it, not left standing", came > 5.0);
        });

        // a jump on the deck: in the air the two ends compare on the deck the body left (doc 58 §11), so a jump that
        // comes down on it again is never corrected (compared in the world, it was corrected once a jump). Slow enough
        // that the air's braking, with no key held, does not leave the body behind the boat
        s.server("sail slowly", sc -> speed = 0.03);
        s.client(EsMpStage.DRIVER, "a jump on the moving boat", b -> b
                // long enough for this client's boat to be going at the new speed: a vanilla boat eases toward each
                // position the server sends, so a speed just changed is one this end has not caught up with yet, and
                // the jump would take off with a different one from the server's
                .settleMs(2500)
                .step(
                        "note the corrections",
                        ctx -> ctx.put(CORRECTIONS, EsMpClient.ownMover(ctx).correctionsApplied()))
                // each settle is the idle after the step it precedes: space down for 100 ms, and 300 ms on the deck
                // before the count is read
                .settleMs(100)
                .step("press space", EsMpClient::holdJump)
                .step("let go", EsMpClient::release)
                // waited for, not a fixed time after: under a full sweep's load a second is not twenty ticks
                .timeoutMs(5_000)
                .settleMs(300)
                .waitUntil("down on the boat again", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    boolean standing = mover instanceof CharacterMovementComponent character && character.isGrounded();
                    return standing
                            && mover.state().isCarriedByBase()
                            && mover.state().movementBaseKey() == ctx.<Integer>get(BOAT_ID);
                })
                .check("and the server never corrected the jump", ctx -> {
                    int cost = EsMpClient.ownMover(ctx).correctionsApplied() - ctx.<Integer>get(CORRECTIONS);
                    ctx.log("a jump on the moving boat cost " + cost + " correction(s)");
                    return cost == 0;
                }));
        s.server("stop again", sc -> speed = 0);

        s.teardownAllClients("give the keyboard back", b -> b.step("release", EsMpClient::release));
        s.teardownServer("sink the boat, unmount", sc -> {
            if (sail != null) {
                NeoForge.EVENT_BUS.unregister(sail);
                sail = null;
            }
            Entity boat = boatId < 0 ? null : sc.server().overworld().getEntity(boatId);
            if (boat != null) {
                boat.discard();
            }
            boatId = -1;
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.resetDriver(sc);
            EsMpStage.creative(sc);
        });
    }

    /** Three seconds of the boat going, then: not corrected, still on it, and drawn on it where the watcher has it. */
    private void sailing(MPScenarioBuilder s, String what) {
        s.client(EsMpStage.WATCHER, what + ": where the driver stands on the deck", b -> b.timeoutMs(10_000)
                .waitUntil("the watcher sees both", ctx -> deckOffset(ctx) != null)
                .settleMs(1000)
                .step("note it", ctx -> ctx.put(ON_DECK, deckOffset(ctx))));
        s.client(EsMpStage.WATCHER, what + ": the watcher's driver stays put on the deck", b -> {
            for (int i = 0; i < 4; i++) {
                b.settleMs(500).check("not sliding about, look " + i, ctx -> {
                    Vector3f was = ctx.get(ON_DECK);
                    Vector3f now = deckOffset(ctx);
                    ctx.log("on the deck at " + now + ", first seen at " + was);
                    return now != null && now.distance(was) < 0.1f;
                });
            }
        });
        s.client(EsMpStage.DRIVER, what + ": the driver", b -> b.check("is still on the boat", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    return mover.state().hasMovementBase()
                            && mover.state().movementBaseKey() == ctx.<Integer>get(BOAT_ID);
                })
                .check("and the server never corrected it", ctx -> {
                    int before = ctx.get(CORRECTIONS);
                    int now = EsMpClient.ownMover(ctx).correctionsApplied();
                    ctx.log("corrections " + before + " -> " + now);
                    return now == before;
                }));
    }

    /** The driver's place on the boat as this client draws them, in the boat's frame; null until it has both. */
    private static Vector3f deckOffset(TestContext ctx) {
        Player driver = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
        Integer id = ctx.get(BOAT_ID);
        Entity boat = driver == null || id == null ? null : driver.level().getEntity(id);
        if (boat == null) {
            return null;
        }
        Vector3f offset =
                new Vector3f((float) (driver.getX() - boat.getX()), (float) (driver.getY() - boat.getY()), (float)
                        (driver.getZ() - boat.getZ()));
        MovementUtils.rotateYaw(offset, -boat.getYRot());
        return offset;
    }
}
