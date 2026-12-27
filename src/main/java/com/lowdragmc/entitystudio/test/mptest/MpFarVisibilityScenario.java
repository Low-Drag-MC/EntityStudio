package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.FarWatch;
import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.far.FarVisibilityComponent;
import com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * A body seen from afar, over a real connection (doc 99 §2.3): the driver stands before a tower, the watcher 250 blocks
 * off. What each has of it, that a change reaches both, and that no frame of the watcher is without it, or has it
 * twice, as they walk up to it and away. The same once nobody is near and it is unloaded, after another dimension, and
 * for a player who wears it.
 */
@LDLRegister(
        name = "es_mp_far_visibility",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpFarVisibilityScenario implements MPScenario {

    private static final ResourceLocation TOWER = ResourceLocation.fromNamespaceAndPath("estest", "mp_far_tower");

    /** Over any hill, and away from what the other scenarios stand on. */
    private static final Vec3 AT = new Vec3(608.5, 200, 608.5);

    private static final double AFAR = 250;
    private static final double NEAR = 30;
    private static final double UP = 4;
    private static final float DISTANCE = 512f;
    private static final float FURTHER = 600f;

    private static final String BODY = "es.mp.far.body";
    private static final String DRIVER = "es.mp.far.driver";
    private static final String WORN = "seen";

    static {
        Prefabs.register(TOWER, () -> {
            ESObject root = new ESObject("tower");
            FarVisibilityComponent far = new FarVisibilityComponent();
            far.setDistance(DISTANCE);
            root.addComponent(far);
            ESObject block = new ESObject("block");
            block.transform().localPosition(-8f, 0f, -8f);
            block.transform().localScale(16f, 16f, 16f);
            BlockRendererComponent look = new BlockRendererComponent();
            look.setBlockState(Blocks.GOLD_BLOCK.defaultBlockState());
            block.addComponent(look);
            root.addChild(block);
            return root;
        });
    }

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "replication", "render")
                .scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("the driver before it, the watcher far off", sc -> {
            for (ServerPlayer player : sc.players()) {
                player.setGameMode(GameType.CREATIVE);
                player.getAbilities().flying = true; // who stays up where they are put
                player.onUpdateAbilities();
            }
            level(sc).setDayTime(6000);
            stand(sc, EsMpStage.DRIVER, NEAR);
            stand(sc, EsMpStage.WATCHER, AFAR);
        });
        s.serverWaitUntil(
                "where it will stand ticks", sc -> level(sc).isPositionEntityTicking(BlockPos.containing(AT)));
        s.server("the tower", sc -> {
            StudioEntity body = ESEntities.STUDIO_ENTITY.get().create(level(sc));
            body.setPos(AT);
            body.setPrefabRef(TOWER);
            level(sc).addFreshEntity(body);
            sc.put(BODY, body.getUUID());
        });
        s.fetch(BODY, "who that is", String.class, sc -> sc.<UUID>get(BODY).toString());
        s.fetch(DRIVER, "and the driver", String.class, sc -> sc.player(EsMpStage.DRIVER)
                .getUUID()
                .toString());

        s.client(EsMpStage.WATCHER, "far off", b -> b.timeoutMs(20_000)
                .waitUntil("⭐ something stands for it", ctx -> FarWatch.standIn(id(ctx, BODY)) != null)
                .check("Minecraft does not send it", ctx -> FarWatch.itself(id(ctx, BODY)) == null)
                .step("look there", MpFarVisibilityScenario::look));
        s.client(EsMpStage.DRIVER, "before it", b -> b.timeoutMs(20_000)
                .waitUntil("it itself is here", ctx -> FarWatch.itself(id(ctx, BODY)) != null)
                .check("⭐ and nothing stands for it", ctx -> FarWatch.standIn(id(ctx, BODY)) == null));

        s.server("seen from further, and moved up", sc -> {
            Entity body = body(sc);
            ESEntityRuntime.find(body, FarVisibilityComponent.class).setDistance(FURTHER);
            body.setPos(AT.add(0, UP, 0));
        });
        s.client(EsMpStage.WATCHER, "⭐ told of both", b -> changed(b, ctx -> FarWatch.standIn(id(ctx, BODY))));
        s.client(EsMpStage.DRIVER, "as the driver is", b -> changed(b, ctx -> FarWatch.itself(id(ctx, BODY))));

        for (int round = 1; round <= 2; round++) {
            watch(s, "up to it, " + round, BODY, sc -> stand(sc, EsMpStage.WATCHER, NEAR), false);
            watch(s, "and away, " + round, BODY, sc -> stand(sc, EsMpStage.WATCHER, AFAR), true);
        }

        watch(s, "nobody near it any more", BODY, sc -> stand(sc, EsMpStage.DRIVER, AFAR), true);
        s.timeoutMs(60_000).serverWaitUntil("it is unloaded", sc -> body(sc) == null);
        s.serverSettle(20);
        s.client(
                EsMpStage.WATCHER,
                "through its chunk going",
                b -> b.check("⭐ every frame drew it, once", ctx -> FarWatch.onceInEach(ctx)));
        s.client(EsMpStage.DRIVER, "who left it", b -> {
            b.timeoutMs(20_000)
                    .waitUntil("⭐ something stands for it here too", ctx -> FarWatch.standIn(id(ctx, BODY)) != null);
            changed(b, ctx -> FarWatch.standIn(id(ctx, BODY)));
        });

        s.server("the driver to the nether", sc -> sc.player(EsMpStage.DRIVER)
                .teleportTo(sc.server().getLevel(Level.NETHER), EsMpStage.X, 128, EsMpStage.Z, 0f, 0f));
        s.client(EsMpStage.DRIVER, "there", b -> b.timeoutMs(30_000)
                .waitUntil("arrived", ctx -> EsMpClient.isIn(ctx, Level.NETHER))
                .check("⭐ nothing stands for it", ctx -> FarWatch.standIn(id(ctx, BODY)) == null));
        s.server("and back", sc -> {
            Vec3 at = AT.subtract(0, 0, AFAR);
            sc.player(EsMpStage.DRIVER).teleportTo(level(sc), at.x, at.y, at.z, 0f, 0f);
        });
        s.client(EsMpStage.DRIVER, "back", b -> {
            b.timeoutMs(30_000)
                    .waitUntil("arrived", ctx -> EsMpClient.isIn(ctx, Level.OVERWORLD))
                    .waitUntil("⭐ something stands for it again", ctx -> FarWatch.standIn(id(ctx, BODY)) != null);
            changed(b, ctx -> FarWatch.standIn(id(ctx, BODY)));
        });

        s.server("its chunk loaded", sc -> force(sc, true));
        s.serverWaitUntil("it is back", sc -> body(sc) != null);
        s.server("and ended", sc -> body(sc).discard());
        s.allClients("no more", b -> b.timeoutMs(10_000)
                .waitUntil("⭐ gone here too", ctx -> FarWatch.standIn(id(ctx, BODY)) == null));

        s.server("the driver wears it there", sc -> {
            stand(sc, EsMpStage.DRIVER, 0);
            EsMpStage.mount(sc, WORN, TOWER, "additive");
        });
        s.client(EsMpStage.WATCHER, "a player who wears it", b -> b.timeoutMs(20_000)
                .waitUntil("⭐ something stands for them", ctx -> FarWatch.standIn(id(ctx, DRIVER)) != null)
                .check("Minecraft does not send them", ctx -> FarWatch.itself(id(ctx, DRIVER)) == null)
                .step("look there", MpFarVisibilityScenario::look));
        watch(s, "up to them", DRIVER, sc -> stand(sc, EsMpStage.WATCHER, NEAR), false);
        watch(s, "and away from them", DRIVER, sc -> stand(sc, EsMpStage.WATCHER, AFAR), true);
        s.server("the driver takes it off", sc -> EsMpStage.unmount(sc, WORN));
        s.client(EsMpStage.WATCHER, "a player who wore it", b -> b.timeoutMs(10_000)
                .waitUntil("⭐ is seen no longer", ctx -> FarWatch.standIn(id(ctx, DRIVER)) == null));

        s.teardownAllClients("watch no longer", b -> b.step("stop", ctx -> FarWatch.stop()));
        s.teardownServer("the tower gone, everybody back", sc -> {
            Entity body = sc.get(BODY) == null ? null : body(sc);
            if (body != null) {
                body.discard();
            }
            force(sc, false);
            EsMpStage.unmount(sc, WORN);
            EsMpStage.stand(sc, 0, -6, 0f);
            EsMpStage.creative(sc);
        });
    }

    /** What the server does, watched by the watcher frame by frame, until what stands for the body is there or gone. */
    private static void watch(
            MPScenarioBuilder s, String what, String who, Consumer<ServerContext> does, boolean standsAfter) {
        s.client(EsMpStage.WATCHER, "watch each frame", b -> b.step("watch", ctx -> FarWatch.start(id(ctx, who))));
        s.server(what, does);
        s.client(EsMpStage.WATCHER, what, b -> b.timeoutMs(20_000)
                .waitUntil(
                        standsAfter ? "something stands for it" : "it itself is here, and nothing stands for it",
                        ctx -> (FarWatch.standIn(id(ctx, who)) != null) == standsAfter
                                && (FarWatch.itself(id(ctx, who)) == null) == standsAfter)
                .step("from here on", ctx -> ctx.put(BODY + ".frames", FarWatch.frames()))
                .waitUntil("sixty frames on", ctx -> FarWatch.frames() > ctx.<Integer>get(BODY + ".frames") + 60)
                .check("⭐ every frame drew it, once", ctx -> FarWatch.onceInEach(ctx)));
    }

    private static void changed(ScenarioBuilder b, Function<TestContext, Entity> has) {
        b.timeoutMs(10_000).waitUntil("seen from further, and higher up", ctx -> {
            Entity body = has.apply(ctx);
            return body != null && FarWatch.distance(body) == FURTHER && body.getY() == AT.y + UP;
        });
    }

    private static void look(TestContext ctx) {
        EsMpClient.lookAtPoint(ctx, AT.x, AT.y + 8, AT.z);
    }

    private static UUID id(TestContext ctx, String who) {
        return UUID.fromString(ctx.get(who));
    }

    private static ServerLevel level(ServerContext sc) {
        return sc.server().overworld();
    }

    private static Entity body(ServerContext sc) {
        return level(sc).getEntity(sc.<UUID>get(BODY));
    }

    /** So far before it, and looking at it. */
    private static void stand(ServerContext sc, String role, double away) {
        ServerPlayer player = sc.player(role);
        player.connection.teleport(AT.x, AT.y, AT.z - away, 0f, 0f);
        player.setDeltaMovement(0, 0, 0);
    }

    private static void force(ServerContext sc, boolean on) {
        BlockPos pos = BlockPos.containing(AT);
        level(sc).setChunkForced(pos.getX() >> 4, pos.getZ() >> 4, on);
    }
}
