package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.movement.base.MineBox3DBodyKind;
import com.lowdragmc.entitystudio.runtime.movement.base.MovementBaseKinds;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import com.lowdragmc.minebox3d.mc.LevelBodies;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.mc.entity.EntityAuthority;
import com.lowdragmc.minebox3d.mc.entity.EntityBases;
import com.lowdragmc.minebox3d.mc.sync.SyncedBodies;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.ShapeDef;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3d;

/**
 * A predicting player standing on a MineBox3D rigid deck the server moves (doc 58 §13): MineBox3D told the player is
 * the server's to move and EntityStudio's to carry ({@code EntityAuthority}, the carrier), the deck found through
 * MineBox3D's base, and the same two-ends behaviour as on a boat: the claim compared on the deck, so no correction; the
 * watcher drawing the rider on the deck's replica as it has the replica; a jump on the deck uncorrected.
 */
@LDLRegister(
        name = "es_mp_rigid_deck",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpRigidDeckScenario implements MPScenario {

    private static final String CORRECTIONS = "es.mp.rigid_deck.corrections";
    private static final String ON_DECK = "es.mp.rigid_deck.on_deck";
    private static final String DECK_ID = "es.mp.rigid_deck.deck";

    @Nullable
    private Body deck;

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

        s.server("a synced deck under the driver, and the driver on it", sc -> {
            ServerLevel level = sc.server().overworld();
            LevelPhysics physics = LevelPhysics.of(level);
            sc.check("MineBox3D runs on the server", physics != null);
            Body body = physics.createBody(new BodyDef()
                    .type(BodyType.KINEMATIC)
                    .position(EsMpStage.X, EsMpStage.Y + 0.25, EsMpStage.Z)
                    .name("es_deck"));
            body.createShape(new ShapeDef(), Geometry.Box.of(2.0f, 0.25f, 2.0f));
            LevelBodies.setSynced(body, true);
            deck = body;
            ServerPlayer driver = sc.player(EsMpStage.DRIVER);
            driver.teleportTo(level, EsMpStage.X, EsMpStage.Y + 0.6, EsMpStage.Z, 0f, 0f);
            driver.connection.teleport(EsMpStage.X, EsMpStage.Y + 0.6, EsMpStage.Z, 0f, 0f);
            EsMpStage.mount(sc, EsMpFixtures.MOUNT, EsMpFixtures.STRAFE_LOCKED, "replace");
        });
        s.serverWaitUntil("the server has the driver's mover on the deck", sc -> {
            MovementComponent mover = EsMpStage.driverMover(sc);
            return mover != null && onDeck(mover);
        });
        s.server("MineBox3D was told the driver is the server's, and EntityStudio's to carry", sc -> {
            ServerPlayer driver = sc.player(EsMpStage.DRIVER);
            sc.check("the server's word, not its client's", !EntityAuthority.clientMoves(driver));
            sc.check("carried by EntityStudio", EntityBases.carriesItself(driver));
            sc.check("and MineBox3D keeps its base all the same", EntityBases.baseOf(driver) == deck);
        });
        s.fetch(DECK_ID, "the deck's network number", Integer.class, sc -> SyncedBodies.networkId(deck));
        s.client(EsMpStage.DRIVER, "the driver predicts, standing on the deck", b -> b.step(
                        "hands off", EsMpClient::release)
                .timeoutMs(20_000)
                .waitUntil("its copy is the one predicting, on the deck", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    return mover != null
                            && mover.role() == MovementRole.AUTONOMOUS
                            && onDeck(mover)
                            && mover.state().movementBaseKey() == ctx.<Integer>get(DECK_ID);
                })
                .settleMs(500)
                .step(
                        "note its corrections",
                        ctx -> ctx.put(CORRECTIONS, EsMpClient.ownMover(ctx).correctionsApplied())));

        s.server("sail at three blocks a second", sc -> deck.setLinearVelocity(3, 0, 0));
        moving(s, "sailing straight");
        s.server("and turn, forty-five degrees a second", sc -> deck.setAngularVelocity(0, (float) (Math.PI / 4), 0));
        moving(s, "sailing and turning");

        s.server("slow, straight", sc -> {
            deck.setAngularVelocity(0, 0, 0);
            deck.setLinearVelocity(0.6f, 0, 0);
        });
        s.client(EsMpStage.DRIVER, "a jump on the moving deck", b -> b.settleMs(1000)
                .step(
                        "note the corrections",
                        ctx -> ctx.put(CORRECTIONS, EsMpClient.ownMover(ctx).correctionsApplied()))
                // each settle is the idle after the step it precedes: space down for 100 ms, and 300 ms on the deck
                // before the count is read
                .settleMs(100)
                .step("press space", EsMpClient::holdJump)
                .step("let go", EsMpClient::release)
                .timeoutMs(5_000)
                .settleMs(300)
                .waitUntil("down on the deck again", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    return mover instanceof CharacterMovementComponent character
                            && character.isGrounded()
                            && onDeck(mover);
                })
                .check("and the server never corrected the jump", ctx -> {
                    int cost = EsMpClient.ownMover(ctx).correctionsApplied() - ctx.<Integer>get(CORRECTIONS);
                    ctx.log("a jump on the moving deck cost " + cost + " correction(s)");
                    return cost == 0;
                }));

        s.server("stop", sc -> deck.setLinearVelocity(0, 0, 0));
        s.serverSettle(10);
        s.server("the server's driver is still on the deck, a long way on", sc -> {
            MovementComponent mover = EsMpStage.driverMover(sc);
            sc.check("on the deck", mover != null && onDeck(mover));
            double came = sc.player(EsMpStage.DRIVER).getX() - EsMpStage.X;
            sc.log("the deck carried the driver " + came + " blocks east");
            sc.check("carried by it, not left standing", came > 5.0);
        });

        s.teardownAllClients("give the keyboard back", b -> b.step("release", EsMpClient::release));
        s.teardownServer("take the deck away, unmount", sc -> {
            if (deck != null && deck.isValid()) {
                deck.destroy();
            }
            deck = null;
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.resetDriver(sc);
            EsMpStage.creative(sc);
        });
    }

    /** Three seconds of the deck going: not corrected, still on it, and drawn on it where the watcher has it. */
    private void moving(MPScenarioBuilder s, String what) {
        s.client(EsMpStage.WATCHER, what + ": where the driver stands on the deck", b -> b.timeoutMs(10_000)
                .waitUntil("the watcher has both", ctx -> deckOffset(ctx) != null)
                .settleMs(1000)
                .step("note it", ctx -> ctx.put(ON_DECK, deckOffset(ctx))));
        s.client(EsMpStage.WATCHER, what + ": the watcher's driver stays put on the deck", b -> {
            for (int i = 0; i < 4; i++) {
                b.settleMs(500).check("not sliding about, look " + i, ctx -> {
                    Vector3d was = ctx.get(ON_DECK);
                    Vector3d now = deckOffset(ctx);
                    ctx.log("on the deck at " + now + ", first seen at " + was);
                    return now != null && now.distance(was) < 0.1;
                });
            }
        });
        s.client(EsMpStage.DRIVER, what + ": the driver", b -> b.check("is still on the deck", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    return onDeck(mover) && mover.state().movementBaseKey() == ctx.<Integer>get(DECK_ID);
                })
                .check("and the server never corrected it", ctx -> {
                    int before = ctx.get(CORRECTIONS);
                    int now = EsMpClient.ownMover(ctx).correctionsApplied();
                    ctx.log("corrections " + before + " -> " + now);
                    return now == before;
                }));
    }

    private static boolean onDeck(MovementComponent mover) {
        return mover.state().isCarriedByBase()
                && mover.state().movementBaseKind() == MovementBaseKinds.indexOf(MineBox3DBodyKind.INSTANCE);
    }

    /** The driver's place on the deck's replica as this client draws them, in the deck's frame — null until it has both. */
    @Nullable
    private static Vector3d deckOffset(TestContext ctx) {
        Player driver = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
        Integer id = ctx.get(DECK_ID);
        LevelPhysics physics = driver == null ? null : LevelPhysics.existing(driver.level());
        Body replica = physics == null || id == null ? null : physics.sync().replica(id);
        if (replica == null) {
            return null;
        }
        Vector3d at = replica.position(new Vector3d());
        Quaternionf turn = replica.rotation(new Quaternionf());
        return turn.transformInverse(new Vector3d(driver.getX() - at.x, driver.getY() - at.y, driver.getZ() - at.z));
    }
}
