package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.fx.FxAnchor;
import com.lowdragmc.entitystudio.client.fx.PhotonFxExecutor;
import com.lowdragmc.entitystudio.client.fx.surface.BodySurfaceShape;
import com.lowdragmc.entitystudio.client.fx.surface.BodySurfaces;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.HealthBarPrefab;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.photon.client.fx.FX;
import com.lowdragmc.photon.client.gameobject.emitter.data.EmissionSetting;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.NumberFunction;
import com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleConfig;
import com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleEmitter;
import com.lowdragmc.photon.client.gameobject.particle.TileParticle;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3d;

/**
 * Particles born on the surface of a body, whatever draws it: a pig Minecraft draws, from the first tick on; a prefab's
 * skinned mesh in its pose, whose renderer may go at any time; an end crystal without the beam it throws; a villager with
 * a panel drawn through it. As many as the body is large, none while it is out of view, and nothing kept once it is over.
 */
@LDLRegisterClient(
        name = "es_body_surface",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class BodySurfaceScenario implements UIScenario {

    private static final String PIG = "es.surface.pig";
    private static final String CRYSTAL = "es.surface.crystal";
    private static final String VILLAGER = "es.surface.villager";
    private static final String GIANT = "es.surface.giant";
    private static final String PLAYING = "es.surface.playing";

    private record On(Entity entity) implements FxAnchor {
        @Override
        public boolean world(Matrix4f dest, float partialTicks) {
            Vec3 at = entity.getPosition(partialTicks);
            dest.translation((float) at.x, (float) at.y, (float) at.z);
            return true;
        }

        @Override
        public boolean alive() {
            return !entity.isRemoved();
        }
    }

    /** One emitter on a surface, whose particles stay where they are born. */
    private static FX effect(float perTick, int atOnce) {
        ParticleEmitter emitter = new ParticleEmitter();
        ParticleConfig config = emitter.config;
        config.setLooping(true);
        config.setDuration(10_000);
        config.setStartLifetime(NumberFunction.constant(atOnce > 0 ? 10_000 : 10));
        config.setStartSpeed(NumberFunction.constant(0f));
        config.setMaxParticles(2_000);
        config.setSimulationSpace(ParticleConfig.Space.World);
        config.physics.setEnable(false);
        config.emission.setEmissionRate(NumberFunction.constant(perTick));
        if (atOnce > 0) {
            EmissionSetting.Burst burst = new EmissionSetting.Burst();
            burst.setCount(NumberFunction.constant(atOnce));
            config.emission.getBursts().add(burst);
        }
        config.shape.setShape(new BodySurfaceShape(BodySurfaceShape.Faces.ALL, BodySurfaceShape.Direction.OUTWARD, 0f));
        FX fx = new FX();
        fx.getFxData().objects().add(emitter);
        return fx;
    }

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "fx")
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardown("nothing plays", BodySurfaceScenario::stop);
        s.teardownServer("nothing frozen, the bodies gone", sc -> {
            sc.server().tickRateManager().setFrozen(false);
            command(sc, "es unmount @s " + ESMount.BODY);
            for (String key : List.of(PIG, CRYSTAL, VILLAGER, GIANT)) {
                Integer id = sc.get(key);
                Entity entity = id == null ? null : sc.level().getEntity(id);
                if (entity != null) {
                    entity.discard();
                }
            }
        });
        EsUiTest.restorePlayerOnTeardown(s);
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.untilEntitiesTick(s, 8);
        s.server("bodies in front", sc -> {
            var player = sc.player();
            player.connection.teleport(player.getX(), player.getY(), player.getZ(), 180f, 0f);
            command(sc, "es mount @s " + ESMount.BODY + " " + PlayerPrefab.ID_STRING);
            Vec3 at = player.position();
            sc.put(PIG, stand(sc, EntityType.PIG, at.add(-2, 0, -5)));
            sc.put(VILLAGER, stand(sc, EntityType.VILLAGER, at.add(2, 0, -5)));
            sc.put(GIANT, stand(sc, EntityType.PIG, at.add(0, 3, -16)));
            ((Mob) sc.level().getEntity(sc.<Integer>get(GIANT)))
                    .getAttribute(Attributes.SCALE)
                    .setBaseValue(5);
            EndCrystal crystal = new EndCrystal(sc.level(), at.x, at.y, at.z - 8);
            crystal.setBeamTarget(BlockPos.containing(at.add(12, 6, -8)));
            crystal.setInvulnerable(true);
            sc.level().addFreshEntity(crystal);
            sc.put(CRYSTAL, crystal.getId());
        });
        s.timeoutMs(20_000)
                .waitUntil(
                        "they are here",
                        ctx -> on(ctx, PIG) != null
                                && on(ctx, VILLAGER) != null
                                && on(ctx, CRYSTAL) != null
                                && ESEntityRuntime.bodyTree(ctx.mc().player) != null);
        s.step("seen from behind", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));
        s.waitMs(500);
        s.check("nothing is kept of a body no effect asks about", ctx -> BodySurfaces.count() == 0);

        // ---- a body Minecraft draws
        s.step("an effect all given off at once, on the pig, several ticks before the next frame", ctx -> {
            play(ctx, on(ctx, PIG), effect(0f, 200));
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(300));
        });
        s.timeoutMs(5_000).waitUntil("it is given off", ctx -> !places(ctx).isEmpty());
        s.check("⭐ the effect's owner is the pig", ctx -> playing(ctx).owner() == on(ctx, PIG));
        s.check("⭐ all of it, and on the pig as it is drawn, not on its box", ctx -> {
            List<Vec3> at = places(ctx);
            ctx.log(at.size() + " given off, " + onItsBox(ctx, PIG, at) + " on its box");
            return at.size() > 190 && onItsBox(ctx, PIG, at) < at.size() / 10 && allWithin(at, on(ctx, PIG), 0.8);
        });
        stops(s);

        s.server("frozen", sc -> sc.server().tickRateManager().setFrozen(true));
        s.timeoutMs(5_000)
                .waitUntil(
                        "frozen here too",
                        ctx -> ctx.mc().level.tickRateManager().isFrozen());
        s.step("one begun meanwhile", ctx -> play(ctx, on(ctx, PIG), effect(0f, 200)));
        s.waitMs(1_500);
        s.check("it waits", ctx -> places(ctx).isEmpty());
        s.server("thawed", sc -> sc.server().tickRateManager().setFrozen(false));
        s.timeoutMs(5_000).waitUntil("it is given off", ctx -> !places(ctx).isEmpty());
        s.check("⭐ on the pig too", ctx -> onItsBox(ctx, PIG, places(ctx)) < 20);
        stops(s);

        s.step("one that goes on, on the pig", ctx -> play(ctx, on(ctx, PIG), effect(5f, 0)));
        s.timeoutMs(5_000).waitUntil("it goes on", ctx -> places(ctx).size() >= 10);
        s.waitMs(1_000);
        s.step("how many on a pig", ctx -> ctx.put("pig", places(ctx).size()));
        stops(s);
        s.step("the same on one five times its size", ctx -> play(ctx, on(ctx, GIANT), effect(5f, 0)));
        s.waitMs(2_000);
        s.check("⭐ many more on that", ctx -> {
            int pig = ctx.<Integer>get("pig");
            ctx.log(pig + " on a pig, " + places(ctx).size() + " on the large one");
            return places(ctx).size() > pig * 4;
        });
        s.server("the player turned away", sc -> turn(sc, 0f));
        s.timeoutMs(5_000)
                .waitUntil("⭐ out of view, no more", ctx -> places(ctx).isEmpty());
        s.server("and back", sc -> turn(sc, 180f));
        s.timeoutMs(5_000).waitUntil("⭐ and again", ctx -> places(ctx).size() > 20);
        stops(s);

        // ---- with a beam
        s.step("on the crystal, its beam out", ctx -> play(ctx, on(ctx, CRYSTAL), effect(0f, 200)));
        s.timeoutMs(5_000).waitUntil("it is given off", ctx -> !places(ctx).isEmpty());
        s.check("⭐ on the crystal, none on the beam", ctx -> allWithin(places(ctx), on(ctx, CRYSTAL), 1.5));
        stops(s);

        // ---- with a panel drawn through it
        s.server(
                "a health bar over the villager",
                sc -> command(
                        sc,
                        "es mount "
                                + sc.level()
                                        .getEntity(sc.<Integer>get(VILLAGER))
                                        .getStringUUID() + " hud " + HealthBarPrefab.PREFAB + " additive"));
        s.timeoutMs(20_000).waitUntil("it is there", ctx -> !ESEntityRuntime.of(on(ctx, VILLAGER))
                .isEmpty());
        s.waitMs(800);
        s.step("an effect on the villager", ctx -> play(ctx, on(ctx, VILLAGER), effect(0f, 200)));
        s.timeoutMs(5_000).waitUntil("⭐ both are drawn", ctx -> places(ctx).size() > 190);
        s.check("on the villager", ctx -> {
            List<Vec3> at = places(ctx);
            return onItsBox(ctx, VILLAGER, at) < at.size() / 10 && allWithin(at, on(ctx, VILLAGER), 0.8);
        });
        s.waitMs(500);
        stops(s);

        // ---- a body drawn as a prefab
        s.step("on the player's own prefab", ctx -> play(ctx, ctx.mc().player, effect(0f, 300)));
        s.timeoutMs(5_000).waitUntil("it is given off", ctx -> !places(ctx).isEmpty());
        s.check("⭐ on its mesh as it is posed, not on its box", ctx -> {
            List<Vec3> at = places(ctx);
            int onBox = onItsBox(ctx.mc().player, at);
            AABB box = ctx.mc().player.getBoundingBox();
            long outside = at.stream()
                    .filter(each -> !box.inflate(0.02).contains(each))
                    .count();
            ctx.log(at.size() + " given off, " + onBox + " on its box, " + outside + " outside it");
            // its arms hang beside the box
            return at.size() > 290 && onBox < at.size() / 10 && outside > 10 && allWithin(at, ctx.mc().player, 0.8);
        });
        stops(s);
        s.step("one that goes on", ctx -> play(ctx, ctx.mc().player, effect(5f, 0)));
        s.timeoutMs(5_000).waitUntil("it goes on", ctx -> places(ctx).size() >= 10);
        s.step("⭐ its meshes taken off it", ctx -> {
            List<SkinnedMeshRendererComponent> meshes = new ArrayList<>();
            meshesOf(ESEntityRuntime.bodyTree(ctx.mc().player).root(), meshes);
            ctx.require("it has some", !meshes.isEmpty());
            meshes.forEach(each -> each.owner().removeComponent(each));
        });
        s.waitMs(1_500);
        s.check("it goes on", ctx -> playing(ctx).isRunning());
        stops(s);

        // ---- and nothing after it
        s.step("on a pig that goes", ctx -> play(ctx, on(ctx, PIG), effect(5f, 0)));
        s.timeoutMs(5_000).waitUntil("it goes on", ctx -> places(ctx).size() >= 10);
        s.check("its surface is kept", ctx -> BodySurfaces.count() == 1);
        s.server(
                "the pig gone", sc -> sc.level().getEntity(sc.<Integer>get(PIG)).discard());
        s.timeoutMs(5_000).waitUntil("⭐ and so is what was kept of it", ctx -> BodySurfaces.count() == 0);
    }

    private static void stops(ScenarioBuilder s) {
        s.step("stopped", BodySurfaceScenario::stop);
        s.timeoutMs(5_000).waitUntil("⭐ nothing is kept", ctx -> BodySurfaces.count() == 0);
    }

    private static void stop(TestContext ctx) {
        if (ctx.state().remove(PLAYING) instanceof PhotonFxExecutor playing) {
            playing.stop(true);
        }
    }

    private static void play(TestContext ctx, Entity entity, FX fx) {
        // with no tree, as a sequence plays one on a body with no prefab
        PhotonFxExecutor executor = new PhotonFxExecutor(fx, ctx.mc().level, new On(entity), true);
        ctx.put(PLAYING, executor);
        executor.start();
    }

    private static PhotonFxExecutor playing(TestContext ctx) {
        return ctx.get(PLAYING);
    }

    private static List<Vec3> places(TestContext ctx) {
        List<Vec3> places = new ArrayList<>();
        try {
            Field field = ParticleEmitter.class.getDeclaredField("particles");
            field.setAccessible(true);
            for (var object : playing(ctx).getRuntime().objects.values()) {
                if (object instanceof ParticleEmitter emitter) {
                    for (Object queue : ((Map<?, ?>) field.get(emitter)).values()) {
                        for (Object each : (Collection<?>) queue) {
                            if (each instanceof TileParticle particle && !particle.isRemoved()) {
                                Vector3d at = particle.getWorldPosition(1f, new Vector3d());
                                places.add(new Vec3(at.x, at.y, at.z));
                            }
                        }
                    }
                }
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        return places;
    }

    private static int onItsBox(TestContext ctx, String key, List<Vec3> places) {
        return onItsBox(on(ctx, key), places);
    }

    private static int onItsBox(Entity entity, List<Vec3> places) {
        AABB box = entity.getBoundingBox();
        int on = 0;
        for (Vec3 at : places) {
            boolean within = box.inflate(0.003).contains(at);
            if (within && !box.deflate(0.003).contains(at)) {
                on++;
            }
        }
        return on;
    }

    private static boolean allWithin(List<Vec3> places, Entity entity, double around) {
        AABB box = entity.getBoundingBox().inflate(around);
        return !places.isEmpty() && places.stream().allMatch(box::contains);
    }

    private static void meshesOf(ESObject object, List<SkinnedMeshRendererComponent> into) {
        object.components().forEach(each -> {
            if (each instanceof SkinnedMeshRendererComponent mesh) {
                into.add(mesh);
            }
        });
        object.childObjects().forEach(child -> meshesOf(child, into));
    }

    private static Entity on(TestContext ctx, String key) {
        return ctx.mc().level.getEntity(ctx.<Integer>get(key));
    }

    private static int stand(ServerContext sc, EntityType<? extends Mob> type, Vec3 at) {
        Mob mob = type.create(sc.level());
        mob.moveTo(at.x, at.y, at.z, 0f, 0f);
        mob.setNoAi(true);
        mob.setNoGravity(true);
        mob.setSilent(true);
        mob.setPersistenceRequired();
        sc.level().addFreshEntity(mob);
        return mob.getId();
    }

    private static void turn(ServerContext sc, float yaw) {
        var player = sc.player();
        player.connection.teleport(player.getX(), player.getY(), player.getZ(), yaw, 0f);
    }

    private static void command(ServerContext sc, String command) {
        var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
        sc.server().getCommands().performPrefixedCommand(source, command);
    }
}
