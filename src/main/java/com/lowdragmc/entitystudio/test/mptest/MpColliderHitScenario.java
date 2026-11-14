package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.collision.VanillaHits;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;

/**
 * One player hits another's collider, over a real connection.
 *
 * <p>Not a GameTest: a melee hit is two decisions on two machines, and a GameTest sees one. The client picks a target
 * with its own crosshair and sends the target's id; the server then re-checks that the player could reach that
 * entity, against {@code entity.getBoundingBox()}, the body's box, the only one it has.
 *
 * <ol>
 *   <li>The client half: the attacker aims at the volume and its crosshair resolves to the victim, which is
 *       {@code GameRenderer.pick} going through {@code ProjectileUtilMixin} and answering with the host rather than
 *       with nothing.</li>
 *   <li>The server half: the click is sent and the victim is hurt, which is the interact packet surviving a reach
 *       check the body's box would have failed.</li>
 * </ol>
 *
 * <p>The volume is eight blocks above the body on purpose. Anywhere near the body, vanilla's own reach check passes on
 * its own and this scenario would go green with {@code ServerInteractReachMixin} deleted. Out here the body is far out
 * of reach and the collider is not, so the server accepting the hit is only possible through the collider.
 */
@LDLRegister(
        name = "es_mp_collider_hit",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpColliderHitScenario implements MPScenario {

    /** How far above the victim's feet the volume sits: well past a player's reach. */
    private static final double UP = 8.0;
    /** How far to the side the attacker hovers: inside reach of the volume, nowhere near the body. */
    private static final double ASIDE = 1.4;

    /**
     * The victim's health before the swing. A field, not {@code fetch}: that pushes a value from the server to the
     * clients, and the server cannot read it back out of its own context (asking returns null, a NullPointerException
     * in whichever check unboxes it). Every server segment runs in one process, so a field crosses between them.
     */
    private static volatile float healthBefore = Float.NaN;

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "collision")
                .scenarioTimeoutMs(120_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("author the fixture prefabs on the server", sc -> EsMpFixtures.install());
        s.allClients("author them on each client too", b -> b.step("write", ctx -> EsMpFixtures.install()));

        s.server("stand them apart", sc -> EsMpStage.stand(sc, 0, -4, 0f));
        s.server("the attacker in creative so it can hover; the victim NOT", sc -> {
            EsMpStage.creative(sc);
            // Survival for the victim: a creative player is invulnerable, so every swing would land, be accepted and
            // hurt nothing, which reads exactly like the reach check refusing the hit.
            sc.player(EsMpStage.DRIVER).setGameMode(GameType.SURVIVAL);
        });
        s.serverSettle(20);

        s.server("give the victim a body with one volume high above it", sc -> {
            CollisionChannels.bootstrap();
            EsMpStage.mount(sc, EsMpFixtures.MOUNT, EsMpFixtures.HIGH_COLLIDER, "control");
        });
        s.serverWaitUntil("the server built it", sc -> colliderOn(sc.player(EsMpStage.DRIVER)) != null);

        s.server("and it is in the collision world, that far up", sc -> {
            ColliderComponent collider = colliderOn(sc.player(EsMpStage.DRIVER));
            ServerPlayer victim = sc.player(EsMpStage.DRIVER);
            var at = collider.worldPositionAbsolute();
            sc.check("collision queries are available at all on this machine", CollisionWorld.isAvailable());
            sc.check(
                    "the volume is " + UP + " above the victim (" + at + ")",
                    collider.isInWorld() && at.y > victim.getY() + UP - 1.0);
            // The premise the scenario rests on, asserted rather than assumed: from where the attacker will hover,
            // vanilla's own reach to the body must fail.
            sc.check(
                    "and the body itself is out of reach from up there",
                    !victim.position().closerThan(victim.position().add(ASIDE, UP, 0), 4.0));
        });

        s.server("hover the attacker beside the volume", sc -> {
            ServerPlayer attacker = sc.player(EsMpStage.WATCHER);
            ServerPlayer victim = sc.player(EsMpStage.DRIVER);
            attacker.connection.teleport(victim.getX() + ASIDE, victim.getY() + UP, victim.getZ(), -90f, 0f);
            // Flying, not merely creative: creative alone still falls, and the attacker would be out of reach of the
            // volume again within the second this scenario spends aiming, which would read as the reach hook failing.
            attacker.getAbilities().flying = true;
            attacker.onUpdateAbilities();
        });
        s.serverSettle(10);

        // Asked directly before the swing: "the hit did not land" has two causes, the reach logic answering no and the
        // mixin not being consulted at all, which look identical from the outside without this check.
        s.server("the collider is within the attacker's reach, and the body is not", sc -> {
            ServerPlayer attacker = sc.player(EsMpStage.WATCHER);
            ServerPlayer victim = sc.player(EsMpStage.DRIVER);
            sc.check(
                    "vanilla's own check refuses the body from up here",
                    !attacker.canInteractWithEntity(victim.getBoundingBox(), 1.0));
            sc.check(
                    "but a collider of that body is in reach",
                    VanillaHits.anyColliderWithinReach(attacker, victim, 1.0));
        });

        s.server(
                "note the victim's health before the swing",
                sc -> healthBefore = sc.player(EsMpStage.DRIVER).getHealth());

        // ---- the client half ----
        //
        // Every client-only verb goes through EsMpClient: see MpDodgeScenario.body for what a scenario class that
        // hands a LocalPlayer to an Entity-typed method does on the dedicated server.
        s.client(EsMpStage.WATCHER, "the attacker aims at the volume and swings", b -> b.timeoutMs(20_000)
                .waitUntil(
                        "the victim is on this client",
                        ctx -> EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME) != null)
                // the settle is the idle after the step it precedes: 600 ms between the look and the check
                .settleMs(600)
                .step("look at it", ctx -> {
                    var victim = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
                    EsMpClient.lookAtPoint(ctx, victim.getX(), victim.getY() + UP, victim.getZ());
                })
                // The client-side assertion: without ProjectileUtilMixin the crosshair finds nothing out here, the
                // victim's own box being eight blocks below.
                .check("the crosshair resolves to the victim, through the volume", ctx -> {
                    Entity picked = EsMpClient.crosshairEntity(ctx);
                    ctx.log("crosshair -> " + picked);
                    return picked != null && picked == EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
                })
                .step("swing", ctx -> ctx.log("swung at " + EsMpClient.attackCrosshairTarget(ctx))));

        s.serverSettle(10);

        // ---- the server half ----
        s.server("the server took the hit, through a reach the body could not have passed", sc -> {
            ServerPlayer victim = sc.player(EsMpStage.DRIVER);
            ServerPlayer attacker = sc.player(EsMpStage.WATCHER);
            // The damage source, not the health: this server runs on peaceful, where a player regenerates about a
            // heart a second, so health compared a few ticks after the swing read 20 both times for a hit that had
            // landed. `invulnerableTime` is set by hurt() and nothing else, so the two together say "hurt, just now, by
            // the attacker" and no healing takes that back.
            var last = victim.getLastDamageSource();
            sc.check(
                    "the victim was hurt just now (invulnerable for " + victim.invulnerableTime + " more ticks, health "
                            + victim.getHealth() + "/" + healthBefore + ")",
                    victim.invulnerableTime > 0);
            sc.check("and the attacker is who hurt it (" + last + ")", last != null && last.getEntity() == attacker);
        });

        // Flight is not cleared by a game mode change, so an attacker left hovering here still hovers in the next
        // scenario (MpColliderProjectileScenario.tidyUp has the story).
        s.server("stop hovering, so the next scenario starts from the ground", sc -> {
            for (ServerPlayer player : sc.players()) {
                player.getAbilities().flying = false;
                player.onUpdateAbilities();
            }
            EsMpStage.stand(sc, 0, -4, 0f);
        });
        // And take the prefab off, as every sibling does: left on the mount, its high volume was the next scenario's
        // body's only collider for the tick before that scenario's own prefab replaced it
        s.server("tidy up", sc -> EsMpStage.unmount(sc, EsMpFixtures.MOUNT));
    }

    /** The one collider on a server player's trees, or null. */
    private static ColliderComponent colliderOn(ServerPlayer player) {
        ESEntityRuntime runtime = ESEntityRuntime.of(player);
        if (runtime == null) {
            return null;
        }
        List<ColliderComponent> found = new ArrayList<>();
        for (PrefabInstance tree : runtime.all()) {
            tree.root().getComponentsInChildren(ColliderComponent.class, found);
        }
        return found.isEmpty() ? null : found.get(0);
    }
}
