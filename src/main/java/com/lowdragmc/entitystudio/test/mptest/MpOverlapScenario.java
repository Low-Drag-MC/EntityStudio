package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.combat.Attacks;
import com.lowdragmc.entitystudio.runtime.combat.Hit;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.phys.Vec3;

/**
 * <b>Every copy of a lit blade sees the same overlaps</b>, and a client's own hits are not the ones
 * that count (doc 41 §17.6).
 *
 * <p>Collision is not replicated — as in Unreal, whose primitive components have no replicated
 * collision state at all (doc 41 §1.10). Each machine places the volumes of every body it has and
 * works its overlaps out on its own. So the promise worth testing across the wire is that they agree:
 * a pig walking into the driver's blade and out again is one begin and one end on the server, on the
 * driver's own client and on the watcher's — not two begins where an interpolated body jittered on
 * the edge, and not nothing on the copy that is only drawing the driver.
 *
 * <p>And the other half of "both sides compute": a client's attack finds what the server's finds,
 * marked {@code authority = false}, so nothing it does decides anybody's health.
 */
@LDLRegister(
        name = "es_mp_overlap",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpOverlapScenario implements MPScenario {

    /** What this process's copy of the blade was told about the pig, in order. Per process: one list each. */
    private static final List<String> SEEN = new CopyOnWriteArrayList<>();

    private static final List<Subscription> LISTENING = new CopyOnWriteArrayList<>();
    /** Server only — every server segment runs in one process, so a field crosses between them. */
    private static volatile int pigId = -1;

    private static volatile Vec3 bladeAt = Vec3.ZERO;
    /** How far to either side the pig waits: well clear of a blade 0.9 in radius. */
    private static final double ASIDE = 4.0;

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
        s.serverSettle(20);

        s.server("light a blade over the driver's head", sc -> {
            CollisionChannels.bootstrap();
            EsMpStage.mount(sc, EsMpFixtures.MOUNT, EsMpFixtures.LIT_BLADE, "control");
        });
        s.serverWaitUntil("the server's blade is in the world", sc -> {
            ColliderComponent blade = bladeOn(sc.player(EsMpStage.DRIVER));
            return blade != null && blade.isInWorld();
        });

        s.server("a still pig beside it, and the server listening", sc -> {
            ColliderComponent blade = bladeOn(sc.player(EsMpStage.DRIVER));
            bladeAt = blade.worldPositionAbsolute();
            ServerLevel level = sc.server().overworld();
            Pig pig = EntityType.PIG.create(level);
            sc.check("a pig could be made", pig != null);
            // ⚠️ Still in every way: an AI would walk it into the blade on its own, and gravity would
            // take it below a blade a block above the ground
            pig.setNoAi(true);
            pig.setNoGravity(true);
            pig.setSilent(true);
            pig.setInvulnerable(true);
            pig.moveTo(bladeAt.x + ASIDE, bladeAt.y - pig.getBbHeight() / 2.0, bladeAt.z, 0f, 0f);
            level.addFreshEntity(pig);
            pigId = pig.getId();
            listen(blade);
        });

        s.allClients("each client listens on its own copy of the blade", b -> b.timeoutMs(20_000)
                .waitUntil("the blade is in this client's world, and the pig is here", ctx -> {
                    Entity driver = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
                    ColliderComponent blade = driver == null ? null : bladeOn(driver);
                    return blade != null && blade.isInWorld() && pigNear(driver) != null;
                })
                .step("listen", ctx -> listen(bladeOn(EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME)))));

        s.server("the pig moves into the blade", sc -> moveTo(sc, bladeAt.x));
        s.serverSettle(20);
        s.server("and out the other side", sc -> moveTo(sc, bladeAt.x - ASIDE));
        s.serverSettle(20);

        s.allClients(
                "every client's copy saw one begin and one end",
                b -> b.check("this copy's overlaps", ctx -> {
                    ctx.log("seen " + SEEN);
                    return SEEN.equals(List.of("begin", "end"));
                }));
        s.server(
                "and so did the server's",
                sc -> sc.check("the server's copy saw " + SEEN, SEEN.equals(List.of("begin", "end"))));

        s.server("the pig back in the blade", sc -> moveTo(sc, bladeAt.x));
        s.serverSettle(20);
        s.allClients(
                "a client's own attack finds the pig, and does not decide",
                b -> b.check("this client's hits are not the authority's", ctx -> {
                    Entity driver = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
                    List<Hit> hits = Attacks.by(driver).volume(bladeOn(driver)).overlap();
                    ctx.log("hits " + hits);
                    return !hits.isEmpty() && hits.stream().noneMatch(Hit::authority);
                }));
        s.server("the server's attack does", sc -> {
            Entity driver = sc.player(EsMpStage.DRIVER);
            List<Hit> hits = Attacks.by(driver).volume(bladeOn(driver)).overlap();
            sc.check(
                    "the server's hits decide (" + hits + ")",
                    !hits.isEmpty() && hits.stream().allMatch(Hit::authority));
        });

        s.allClients("stop listening", b -> b.step("close", ctx -> stopListening()));
        s.server("tidy up", sc -> {
            stopListening();
            Entity pig = sc.server().overworld().getEntity(pigId);
            if (pig != null) {
                pig.discard();
            }
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
        });
    }

    /**
     * The blade on a body as this process has it, or null.
     *
     * <p>⚠️ The attack volume, not the first collider: a scenario before this one may have left its own prefab on
     * the same mount, and in the tick before the mount is rebuilt that prefab's collider is the body's only one —
     * taken for the blade, the pig went to its place eight blocks up and every reading came back empty.
     */
    private static ColliderComponent bladeOn(Entity body) {
        ESEntityRuntime runtime = ESEntityRuntime.of(body);
        if (runtime == null) {
            return null;
        }
        List<ColliderComponent> found = new ArrayList<>();
        for (PrefabInstance tree : runtime.all()) {
            tree.root().getComponentsInChildren(ColliderComponent.class, found);
        }
        for (ColliderComponent collider : found) {
            if (CollisionChannels.ATTACK_ID.equals(collider.objectType())) {
                return collider;
            }
        }
        return null;
    }

    private static Pig pigNear(Entity driver) {
        List<Pig> pigs = driver.level()
                .getEntitiesOfClass(Pig.class, driver.getBoundingBox().inflate(8.0));
        return pigs.isEmpty() ? null : pigs.get(0);
    }

    private static void moveTo(ServerContext sc, double x) {
        Entity pig = sc.server().overworld().getEntity(pigId);
        sc.check("the pig is still there", pig != null);
        pig.teleportTo(x, bladeAt.y - pig.getBbHeight() / 2.0, bladeAt.z);
    }

    private static void listen(ColliderComponent blade) {
        stopListening();
        SEEN.clear();
        LISTENING.add(blade.onBeginOverlap(overlap -> {
            if (overlap.other() instanceof Pig) {
                SEEN.add("begin");
            }
        }));
        LISTENING.add(blade.onEndOverlap(overlap -> {
            if (overlap.other() instanceof Pig) {
                SEEN.add("end");
            }
        }));
    }

    private static void stopListening() {
        LISTENING.forEach(Subscription::close);
        LISTENING.clear();
    }
}
