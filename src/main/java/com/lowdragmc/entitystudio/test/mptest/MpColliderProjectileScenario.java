package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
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
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Snowball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;

/**
 * A thrown snowball finds a collider, over a real connection, and both machines agree where that collider is. Two
 * claims, neither of which can be made anywhere else:
 *
 * <ol>
 *   <li>The two sides place the volume in the same spot. A collider is not replicated: each machine computes it, every
 *       tick, from its own copy of the body and its own idea of the pose. Nothing in a single process can tell whether
 *       those agree (a GameTest has one of them, the editor neither). If they drift, a player aims at a volume the
 *       server does not have there, and the swing goes nowhere with nothing to say why. Asked while the body is
 *       walking, because standing still is the case where two different placements still land on the same answer.</li>
 *   <li>A snowball a client actually threw hits the volume. {@code ProjectileColliderGameTest} proves the hook is in
 *       the projectile's path, not that a real click produces a real projectile that reaches it. Here the throw goes
 *       out as a use-item packet, the server spawns the snowball and decides the hit: the round trip the user asked
 *       for.</li>
 * </ol>
 *
 * <p>The volume is eight blocks above the body, as in {@code es_mp_collider_hit} and for the same reason: down at the
 * body, vanilla's own box answers and the scenario would be green with {@code ProjectileUtilMixin} deleted.
 */
@LDLRegister(
        name = "es_mp_collider_projectile",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpColliderProjectileScenario implements MPScenario {

    /** How far above the victim's feet the volume sits — well clear of the body's own box. */
    private static final double UP = 8.0;
    /** How far along +X the thrower hovers. Close, so the snowball arrives inside one tick. */
    private static final double ASIDE = 2.2;

    private static final String SERVER_UP = "es.mp.cp.server_up";
    private static final String SERVER_FLAT = "es.mp.cp.server_flat";
    private static final String SERVER_ABS_Y = "es.mp.cp.server_abs_y";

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

        s.server("stand them apart", sc -> EsMpStage.stand(sc, ASIDE, 0, -90f));
        s.server("the thrower in creative; the victim in survival so a hit shows", sc -> {
            EsMpStage.creative(sc);
            sc.player(EsMpStage.DRIVER).setGameMode(GameType.SURVIVAL);
        });
        s.serverSettle(20);

        // Two prefabs on the victim: the collider fixture carries no mover, and a body that cannot walk cannot answer
        // the first claim.
        s.server("give the victim something to walk with, and a volume high above it", sc -> {
            CollisionChannels.bootstrap();
            EsMpStage.mount(sc, EsMpFixtures.MOUNT, EsMpFixtures.STRAFE_FREE, "control");
            EsMpStage.mount(sc, "collider", EsMpFixtures.HIGH_COLLIDER, "control");
        });
        s.serverWaitUntil(
                "the server built them",
                sc -> colliderOn(sc.player(EsMpStage.DRIVER)) != null && EsMpStage.driverMover(sc) != null);
        s.client(EsMpStage.WATCHER, "this client has a copy of the volume", b -> b.timeoutMs(20_000)
                .waitUntil(
                        "the tree reached this copy",
                        ctx -> EsMpClient.colliderPosition(ctx, EsMpStage.DRIVER_NAME) != null));

        // ---- claim one: the two sides place it in the same spot, while the body is moving ----

        s.client(EsMpStage.DRIVER, "walk", b -> b.step("hold W", EsMpClient::holdForward));
        s.serverWaitUntil("the server has it moving", sc -> {
            var mover = EsMpStage.driverMover(sc);
            return mover != null && mover.horizontalSpeed() > 1.0f;
        });

        // Three quantities that do not change while the body walks on flat ground, rather than x, y and z: each fetch
        // is its own round trip, so x, y and z would be sampled ticks apart, three different places along the stride,
        // compared against one client-side reading. The volume's height above its body, its distance sideways from it
        // and its absolute height are constants of the walk, so each crosses intact however long the trip takes, and
        // between them they pin the placement down.
        s.fetch(
                SERVER_UP,
                "how far above its body the server puts the volume",
                Double.class,
                sc -> volumeAt(sc.player(EsMpStage.DRIVER)).y
                        - sc.player(EsMpStage.DRIVER).getY());
        s.fetch(SERVER_FLAT, "and how far sideways", Double.class, sc -> {
            Vec3 at = volumeAt(sc.player(EsMpStage.DRIVER));
            ServerPlayer victim = sc.player(EsMpStage.DRIVER);
            return Math.hypot(at.x - victim.getX(), at.z - victim.getZ());
        });
        s.fetch(SERVER_ABS_Y, "and at what height in the level", Double.class, sc -> volumeAt(
                        sc.player(EsMpStage.DRIVER))
                .y);

        s.client(EsMpStage.WATCHER, "this client puts the volume where the server does", b -> b.check(
                        "the height above the body agrees", ctx -> {
                            Vec3 here = EsMpClient.colliderPosition(ctx, EsMpStage.DRIVER_NAME);
                            var victim = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
                            if (here == null || victim == null) {
                                ctx.log("this client has no volume at all");
                                return false;
                            }
                            double there = ctx.get(SERVER_UP);
                            double mine = here.y - victim.getY();
                            ctx.log("server " + there + " above its body, here " + mine);
                            return Math.abs(mine - there) < 0.05;
                        })
                .check("and so does the distance sideways", ctx -> {
                    Vec3 here = EsMpClient.colliderPosition(ctx, EsMpStage.DRIVER_NAME);
                    var victim = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
                    if (here == null || victim == null) {
                        return false;
                    }
                    double there = ctx.get(SERVER_FLAT);
                    double mine = Math.hypot(here.x - victim.getX(), here.z - victim.getZ());
                    ctx.log("server " + there + " sideways, here " + mine);
                    return Math.abs(mine - there) < 0.05;
                })
                // And the absolute height: the two above are offsets and would still agree if one side measured the
                // whole level from somewhere else, the failure the collision world's origin makes possible.
                .check("and it is at the same height in the level", ctx -> {
                    Vec3 here = EsMpClient.colliderPosition(ctx, EsMpStage.DRIVER_NAME);
                    double there = ctx.get(SERVER_ABS_Y);
                    ctx.log("server has it at y=" + there + ", here y=" + (here == null ? null : here.y));
                    return here != null && Math.abs(here.y - there) < 0.05;
                })
                // ...and it is genuinely up there on this side too, not merely near the body
                .check("eight blocks up, which is the volume and not the body", ctx -> {
                    Vec3 here = EsMpClient.colliderPosition(ctx, EsMpStage.DRIVER_NAME);
                    var victim = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
                    return here != null && victim != null && here.y > victim.getY() + UP - 1.0;
                }));

        s.client(EsMpStage.DRIVER, "stop walking", b -> b.step("release", EsMpClient::release));
        s.serverWaitUntil("and comes to rest", sc -> {
            var mover = EsMpStage.driverMover(sc);
            return mover != null && mover.horizontalSpeed() < 0.2f;
        });

        // ---- claim two: a snowball the thrower really threw ----

        s.server("put the thrower beside the volume, with a snowball", sc -> {
            ServerPlayer thrower = sc.player(EsMpStage.WATCHER);
            ServerPlayer victim = sc.player(EsMpStage.DRIVER);
            thrower.connection.teleport(victim.getX() + ASIDE, victim.getY() + UP, victim.getZ(), -90f, 0f);
            // creative alone still falls, and a thrower drifting downwards aims at where the volume was
            thrower.getAbilities().flying = true;
            thrower.onUpdateAbilities();
            thrower.getInventory().items.clear();
            thrower.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.SNOWBALL, 16));
            listenForImpacts();
        });
        s.serverSettle(10);

        // Asked before the throw, so a failure downstream is not ambiguous between "the volume is not where we think"
        // and "the projectile hook did not fire".
        s.server("the volume really is between the thrower and nothing else", sc -> {
            Vec3 at = volumeAt(sc.player(EsMpStage.DRIVER));
            ServerPlayer thrower = sc.player(EsMpStage.WATCHER);
            ServerPlayer victim = sc.player(EsMpStage.DRIVER);
            sc.check(
                    "the thrower is within a couple of blocks of it (" + at + ")",
                    thrower.position().distanceTo(at) < ASIDE + 1.0);
            sc.check("and nowhere near the body itself", thrower.position().distanceTo(victim.position()) > 6.0);
        });

        s.client(EsMpStage.WATCHER, "aim at the volume and throw", b -> b.timeoutMs(20_000)
                .waitUntil(
                        "the victim is on this client",
                        ctx -> EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME) != null)
                // the settle is the idle after the step it precedes: 600 ms between the look and the throw
                .settleMs(600)
                .step("look at it", ctx -> {
                    Vec3 at = EsMpClient.colliderPosition(ctx, EsMpStage.DRIVER_NAME);
                    if (at != null) {
                        EsMpClient.lookAtPoint(ctx, at.x, at.y, at.z);
                    }
                })
                .step(
                        "throw",
                        ctx -> ctx.log("threw at "
                                + EsMpClient.colliderPosition(ctx, EsMpStage.DRIVER_NAME)
                                + " — " + EsMpClient.useHeldItem(ctx))));

        // Twenty ticks before asking, not one: the barrier releases when the client's step is done, and the use-item
        // packet still has to cross and be processed on a server tick. Asking one tick later raced, and lost,
        // reporting no projectile for a throw that had been made. This step also separates the two causes of "nothing
        // was hit", which look identical from the final check: the client never threw, or the projectile flew past.
        s.serverSettle(20);
        s.server("...thrown from where we think, at what we think", sc -> {
            ServerPlayer thrower = sc.player(EsMpStage.WATCHER);
            int used = thrower.getStats().getValue(Stats.ITEM_USED.get(Items.SNOWBALL));
            sc.check(
                    "the thrower is holding snowballs (" + thrower.getMainHandItem()
                            + ", facing " + thrower.getYRot() + "/" + thrower.getXRot()
                            + " from " + thrower.position() + ")",
                    thrower.getMainHandItem().getItem() == Items.SNOWBALL);
            sc.check(
                    "and the server ran the item's use (stat=" + used + ", live projectiles=" + snowballsNear(thrower)
                            + ")",
                    used > 0);
        });

        s.serverSettle(10);

        s.server("the server's snowball found the volume", sc -> {
            ServerPlayer victim = sc.player(EsMpStage.DRIVER);
            sc.check("the snowball's own hit result named the victim (" + lastImpact + ")", lastImpact == victim);
        });

        tidyUp(s);
    }

    /**
     * Puts the world back the way the next scenario expects to find it. Every scenario in the suite runs against the
     * same server, in one session, one after another, and this one leaves three things behind that nothing else
     * clears:
     *
     * <ul>
     *   <li>a second mount: the others all mount under {@code EsMpFixtures.MOUNT}, each replacing the last; this one
     *       adds {@code "collider"} as well, which stayed on the driver for the rest of the run;</li>
     *   <li>flight: {@code setGameMode} does not clear {@code abilities.flying}, so a player put into creative and set
     *       flying still flies back in survival, and the next scenario's driver hovers where it expected to walk;</li>
     *   <li>a stack of snowballs in the thrower's hand.</li>
     * </ul>
     *
     * <p>Without it {@code es_mp_montage} and {@code es_mp_script_rpc} timed out, and neither failure said anything
     * about colliders: a scenario's mess fails a different scenario, the hardest kind of red to read.
     */
    private static void tidyUp(MPScenarioBuilder s) {
        s.server("put the world back the way the next scenario expects it", sc -> {
            EsMpStage.unmount(sc, "collider");
            for (ServerPlayer player : sc.players()) {
                player.getAbilities().flying = false;
                player.getInventory().items.clear();
                player.onUpdateAbilities();
            }
            // survival, on the ground, facing +Z: the opening every scenario assumes
            EsMpStage.stand(sc, 0, -4, 0f);
        });
        s.serverWaitUntil("and the extra tree is gone", sc -> colliderOn(sc.player(EsMpStage.DRIVER)) == null);
    }

    /**
     * Whoever the last snowball on this server hit, or null.
     *
     * <p>Not the victim's health, damage source or invulnerability: all three are blind here, because a snowball
     * hitting a player leaves no trace. {@code Snowball.onHitEntity} calls {@code hurt} with zero damage (three only
     * for a blaze), and {@code Player.hurt} ends with
     * {@code return amount == 0.0F ? false : super.hurt(source, amount)}, returning before {@code LivingEntity.hurt}
     * runs: no {@code invulnerableTime}, no {@code lastDamageSource}, no knockback. From the victim's side a perfect
     * hit looks like a miss.
     *
     * <p>So the assertion is made where the answer is: the {@code HitResult} the projectile computed, the output of
     * {@code ProjectileUtil.getEntityHitResult} and therefore of {@code ProjectileUtilMixin}, which is true whether or
     * not the target is something a snowball can hurt.
     */
    private static volatile Entity lastImpact;

    private static boolean listening;

    /** Starts recording snowball impacts on this server; idempotent. */
    private static void listenForImpacts() {
        lastImpact = null;
        if (listening) {
            return;
        }
        listening = true;
        NeoForge.EVENT_BUS.addListener((ProjectileImpactEvent event) -> {
            if (event.getProjectile().level().isClientSide || !(event.getProjectile() instanceof Snowball)) {
                return;
            }
            if (event.getRayTraceResult() instanceof EntityHitResult hit) {
                lastImpact = hit.getEntity();
            }
        });
    }

    /** Every snowball in flight anywhere near the thrower. */
    private static List<Entity> snowballsNear(ServerPlayer thrower) {
        return thrower.serverLevel()
                .getEntities(thrower, thrower.getBoundingBox().inflate(40.0), e -> e instanceof Snowball);
    }

    /** Where the server has the victim's volume; {@code Vec3.ZERO} when it has none. */
    private static Vec3 volumeAt(ServerPlayer player) {
        ColliderComponent collider = colliderOn(player);
        return collider == null ? Vec3.ZERO : collider.worldPositionAbsolute();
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
