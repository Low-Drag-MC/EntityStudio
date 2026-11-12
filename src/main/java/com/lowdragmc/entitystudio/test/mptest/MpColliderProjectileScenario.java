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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * <b>A thrown snowball finds a collider, over a real connection</b> — and both machines agree where
 * that collider is.
 *
 * <h2>Two claims, and neither can be made anywhere else</h2>
 *
 * <ol>
 *   <li><b>The two sides place the volume in the same spot.</b> A collider is not replicated: each
 *       machine computes it, every tick, from its own copy of the body and its own idea of the
 *       pose. Nothing in a single process can tell whether those two computations agree — a
 *       GameTest has one of them and the editor has neither. If they drift, a player aims at a
 *       volume the server does not have there, and the swing goes nowhere with nothing to say why.
 *       This is asked <b>while the body is walking</b>, because standing still is exactly the case
 *       where two different placements still land on the same answer.</li>
 *   <li><b>A snowball a client actually threw hits the volume.</b> {@code ProjectileColliderGameTest}
 *       proves the hook is in the projectile's path; it cannot prove that a real click produces a
 *       real projectile that reaches it. The throw here goes out as a use-item packet, the server
 *       spawns the snowball, and the server decides the hit — which is the whole of the round trip
 *       the user asked for.</li>
 * </ol>
 *
 * <p>⚠️ <b>The volume is eight blocks above the body</b>, as in {@code es_mp_collider_hit} and for
 * the same reason: down at the body, vanilla's own box answers and the scenario would be green with
 * {@code ProjectileUtilMixin} deleted.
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
            sc.player(EsMpStage.DRIVER).setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        });
        s.serverSettle(20);

        // ⚠️ Two prefabs on the victim, not one. The collider fixture carries no mover, so on its
        // own the body cannot walk — and a body that cannot walk cannot answer the first claim.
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

        // ⚠️⚠️ Three fetches of three quantities that <b>do not change while the body walks on flat
        // ground</b>, rather than one fetch of x, one of y and one of z. Each fetch is its own round
        // trip, so those three would be sampled ticks apart and describe three different places
        // along the stride; comparing that against one client-side reading is the "two samples of a
        // moving thing" mistake this project has already paid for twice. The volume's height above
        // its body, its distance sideways from it, and its absolute height are all constants of the
        // walk, so each one crosses intact however long the trip takes — and between them they pin
        // the placement down completely.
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
                // ⚠️ And the absolute height, which is what a shared frame of reference actually
                // means. The two above are offsets and would still agree if one side measured the
                // whole level from somewhere else entirely — which is exactly the failure the
                // collision world's origin introduces the possibility of.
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
            // creative alone still falls, and a thrower drifting downwards aims at where the volume
            // was rather than where it is
            thrower.getAbilities().flying = true;
            thrower.onUpdateAbilities();
            thrower.getInventory().items.clear();
            thrower.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.SNOWBALL, 16));
            listenForImpacts();
        });
        s.serverSettle(10);

        // ⚠️ Asked one step before the throw, so a failure downstream is not ambiguous between "the
        // volume is not where we think" and "the projectile hook did not fire".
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
                .step("look at it", ctx -> {
                    Vec3 at = EsMpClient.colliderPosition(ctx, EsMpStage.DRIVER_NAME);
                    if (at != null) {
                        EsMpClient.lookAtPoint(ctx, at.x, at.y, at.z);
                    }
                })
                .settleMs(600)
                .step(
                        "throw",
                        ctx -> ctx.log("threw at "
                                + EsMpClient.colliderPosition(ctx, EsMpStage.DRIVER_NAME)
                                + " — " + EsMpClient.useHeldItem(ctx))));

        // ⚠️ Waited for, not sampled: the barrier releases when the CLIENT's step is done, and the
        // use-item packet still has to cross and be processed on a server tick. Asking once, one
        // tick later, is a race — and it lost, reporting no projectile for a throw that had been
        // made. This also separates the two causes of "nothing was hurt", which look identical from
        // the final check: the client never threw, and the projectile flew past the volume.
        s.serverSettle(20);
        s.server("...thrown from where we think, at what we think", sc -> {
            ServerPlayer thrower = sc.player(EsMpStage.WATCHER);
            int used = thrower.getStats().getValue(net.minecraft.stats.Stats.ITEM_USED.get(Items.SNOWBALL));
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
     * <b>Puts the world back the way the next scenario expects to find it.</b>
     *
     * <h2>⚠️ Written after this scenario broke two others</h2>
     *
     * <p>Every scenario in this suite runs against the same server, in one session, one after
     * another — and this one is the first to leave three things behind that nothing else clears:
     *
     * <ul>
     *   <li><b>A second mount.</b> The others all mount under {@code EsMpFixtures.MOUNT}, so each
     *       replaces the last; this one adds {@code "collider"} as well, and that tree stayed on the
     *       driver for the rest of the run.</li>
     *   <li><b>Flight.</b> {@code setGameMode} does not clear {@code abilities.flying} — a player put
     *       into creative and set flying is still flying after being put back into survival, so the
     *       next scenario's driver hovers where it expected to walk.</li>
     *   <li><b>A stack of snowballs</b> in the thrower's hand.</li>
     * </ul>
     *
     * <p>{@code es_mp_montage} and {@code es_mp_script_rpc} both timed out because of it, in a suite
     * that had been green — and neither failure said anything about colliders. So this is not tidying
     * for its own sake: leaving a scenario's mess behind fails a <i>different</i> scenario, which is
     * the hardest kind of red to read.
     */
    private static void tidyUp(MPScenarioBuilder s) {
        s.server("put the world back the way the next scenario expects it", sc -> {
            EsMpStage.unmount(sc, "collider");
            for (ServerPlayer player : sc.players()) {
                player.getAbilities().flying = false;
                player.getInventory().items.clear();
                player.onUpdateAbilities();
            }
            // survival, on the ground, facing +Z — the opening every scenario assumes
            EsMpStage.stand(sc, 0, -4, 0f);
        });
        s.serverWaitUntil("and the extra tree is gone", sc -> colliderOn(sc.player(EsMpStage.DRIVER)) == null);
    }

    /**
     * Whoever the last snowball on this server hit, or null.
     *
     * <h2>⚠️ Why not the victim's health, or its damage source, or its invulnerability</h2>
     *
     * <p>All three were tried and all three are <b>blind here</b>, because a snowball hitting a
     * player leaves no trace whatsoever. {@code Snowball.onHitEntity} calls {@code hurt} with
     * <b>zero</b> damage — three only for a blaze — and {@code Player.hurt} ends with
     * {@code return amount == 0.0F ? false : super.hurt(source, amount)}. It returns before
     * {@code LivingEntity.hurt} runs, so nothing sets {@code invulnerableTime}, nothing sets
     * {@code lastDamageSource}, and no knockback is applied. A snowball that hits a player
     * perfectly is indistinguishable, from the victim's side, from one that missed.
     *
     * <p>So the assertion is made where the answer actually is: the {@code HitResult} the projectile
     * computed, which is the output of {@code ProjectileUtil.getEntityHitResult} and therefore of
     * {@code ProjectileUtilMixin}. That is the thing this scenario is about, and it is true whether
     * or not the target happens to be something a snowball can hurt.
     */
    private static volatile net.minecraft.world.entity.Entity lastImpact;

    private static boolean listening;

    /** Starts recording snowball impacts on this server; idempotent. */
    private static void listenForImpacts() {
        lastImpact = null;
        if (listening) {
            return;
        }
        listening = true;
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                (net.neoforged.neoforge.event.entity.ProjectileImpactEvent event) -> {
                    if (event.getProjectile().level().isClientSide
                            || !(event.getProjectile() instanceof net.minecraft.world.entity.projectile.Snowball)) {
                        return;
                    }
                    if (event.getRayTraceResult() instanceof net.minecraft.world.phys.EntityHitResult hit) {
                        lastImpact = hit.getEntity();
                    }
                });
    }

    /** Every snowball in flight anywhere near the thrower. */
    private static List<net.minecraft.world.entity.Entity> snowballsNear(ServerPlayer thrower) {
        return thrower.serverLevel()
                .getEntities(
                        thrower,
                        thrower.getBoundingBox().inflate(40.0),
                        e -> e instanceof net.minecraft.world.entity.projectile.Snowball);
    }

    /** Where the server has the victim's volume — {@code Vec3.ZERO} when it has none. */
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
