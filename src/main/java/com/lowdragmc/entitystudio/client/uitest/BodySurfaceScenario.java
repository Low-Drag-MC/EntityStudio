package com.lowdragmc.entitystudio.client.uitest;

import static com.lowdragmc.entitystudio.client.uitest.StatusCuesScenario.tiles;

import com.lowdragmc.entitystudio.client.fx.FxAnchor;
import com.lowdragmc.entitystudio.client.fx.PhotonFxExecutor;
import com.lowdragmc.entitystudio.client.fx.PhotonFxInstance;
import com.lowdragmc.entitystudio.client.fx.PhotonFxSource;
import com.lowdragmc.entitystudio.client.fx.surface.AroundBodyShape;
import com.lowdragmc.entitystudio.client.fx.surface.BodySurfaceShape;
import com.lowdragmc.entitystudio.client.fx.surface.BodySurfaceShape.Timing;
import com.lowdragmc.entitystudio.client.fx.surface.BodySurfaces;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.HealthBarPrefab;
import com.lowdragmc.entitystudio.runtime.prefab.PhysBodyOp;
import com.lowdragmc.entitystudio.runtime.prefab.PoseBoneLocator;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.photon.client.fx.FX;
import com.lowdragmc.photon.client.fx.FXHelper;
import com.lowdragmc.photon.client.gameobject.emitter.data.EmissionSetting;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.NumberFunction;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.curve.Curve;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.curve.ECBCurves;
import com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleConfig;
import com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleEmitter;
import com.lowdragmc.photon.client.gameobject.particle.TileParticle;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * Particles born on the surface of a body, whatever draws it: a pig Minecraft draws, from the first tick on; a prefab's
 * skinned mesh in its pose, whose renderer may go at any time; an end crystal without the beam it throws; a villager with
 * a panel drawn through it. As many as the body is large, none while it is out of view, and nothing kept once it is over.
 * Those kept on a line round a body that goes on, and those that show or go from its feet to its top.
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
    private static final String RINGS = "es.surface.rings";
    private static final String TURNING = "es.surface.turning";
    private static final String FAST = "es.surface.fast";
    private static final String AT_ONCE = "es.surface.at_once";
    private static final String WHOLE = "es.surface.whole";
    private static final String BONES = "es.surface.bones";

    /** @param times how many times its own size an effect is drawn there, now */
    private record On(Entity entity, float[] times) implements FxAnchor {
        On(Entity entity) {
            this(entity, new float[] {1f});
        }

        @Override
        public float size() {
            return times[0];
        }

        @Override
        public boolean world(Matrix4f dest, float partialTicks) {
            Vec3 at = entity.getPosition(partialTicks);
            dest.translation((float) at.x, (float) at.y, (float) at.z);
            if (entity instanceof LivingEntity living) {
                dest.rotateY(-Mth.rotLerp(partialTicks, living.yBodyRotO, living.yBodyRot) * Mth.DEG_TO_RAD);
            }
            return true;
        }

        @Override
        public boolean alive() {
            return !entity.isRemoved();
        }
    }

    /** The pig turned in the client's own ticks, and how far round it from where it faces each of the rings' goes. */
    private static final class Turning {
        private static final float A_TICK = 30f;

        final Map<TileParticle, Double> angles = new IdentityHashMap<>();
        int looks;
        double turned;
        double off;
        private int tick = -1;
        private float faced;

        void look(TestContext ctx) {
            LivingEntity pig = (LivingEntity) on(ctx, PIG);
            if (pig.tickCount == tick) {
                return;
            }
            if (tick >= 0) {
                turned += Math.abs(Mth.wrapDegrees(pig.yBodyRot - faced));
                looks++;
            }
            tick = pig.tickCount;
            faced = pig.yBodyRot;
            for (PhotonFxExecutor ring : ctx.<List<PhotonFxExecutor>>get(RINGS)) {
                ParticleEmitter emitter = (ParticleEmitter) ring.getRuntime().objects.values().stream()
                        .filter(ParticleEmitter.class::isInstance)
                        .findFirst()
                        .orElseThrow();
                boolean stays = emitter.config.getSimulationSpace() == ParticleConfig.Space.Local;
                for (TileParticle particle : tiles(emitter)) {
                    Vector3f in = particle.getRawSimPosWithoutNoise(1f);
                    Vector3d at = stays
                            ? new Vector3d(in)
                            : particle.getWorldPosition(1f, new Vector3d()).sub(pig.getX(), pig.getY(), pig.getZ());
                    double angle = Math.toDegrees(Math.atan2(at.x, at.z)) + (stays ? 0 : pig.yBodyRot);
                    Double before = angles.put(particle, angle);
                    off = before == null ? off : Math.max(off, Math.abs(Mth.wrapDegrees(angle - before)));
                }
                ctx.log(emitter.config.getSimulationSpace() + ", facing " + faced + ": at most " + off);
            }
            // its body turns only as it goes, and its outline is another with its head to the side
            pig.lerpTo(pig.getX() + 0.01, pig.getY(), pig.getZ(), pig.getYRot() + A_TICK, 0f, 1);
            pig.lerpHeadTo(pig.getYRot() + A_TICK, 1);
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

    /** A ring that goes from the feet of a body to its top in 60 ticks. */
    private static FX ring(ParticleConfig.Space space, ParticleConfig.ScalingMode mode) {
        FX fx = effect(0f, 40);
        ParticleEmitter emitter = (ParticleEmitter) fx.getFxData().objects().getFirst();
        emitter.transform().localScale(new Vector3f(1.5f));
        ParticleConfig config = emitter.config;
        config.setLooping(false);
        config.setDuration(4);
        config.setStartLifetime(NumberFunction.constant(60));
        config.setSimulationSpace(space);
        config.setScalingMode(mode);
        config.shape.setShape(new AroundBodyShape(upTo(1f), NumberFunction.constant(0f), NumberFunction.constant(0.4f))
                .spacing(0.4f)
                .overLifetime());
        return fx;
    }

    private static FX timed(Timing timing) {
        FX fx = effect(0f, 300);
        ParticleEmitter emitter = (ParticleEmitter) fx.getFxData().objects().getFirst();
        emitter.config.setLooping(false);
        emitter.config.setDuration(4);
        emitter.config.shape.setShape(
                new BodySurfaceShape(BodySurfaceShape.Faces.ALL, BodySurfaceShape.Direction.OUTWARD, 0f)
                        .timed(timing, upTo(20f)));
        return fx;
    }

    private static NumberFunction upTo(float most) {
        return new Curve(0f, most, 0f, most, "", "", new ECBCurves(0f, 0f, 1f / 3f, 1f / 3f, 2f / 3f, 2f / 3f, 1f, 1f));
    }

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "fx")
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardown("nothing plays", ctx -> {
            stop(ctx);
            stopRings(ctx);
        });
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
            // what an earlier scenario had it pick up would give some off beside a hidden hand
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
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
        s.step("half as many, played four times as fast", ctx -> {
            play(ctx, on(ctx, GIANT), effect(2.5f, 0));
            new PhotonFxInstance(playing(ctx), new PhotonFxSource.Script(PLAYING)).setPlayRate(4f);
        });
        s.waitMs(2_500);
        s.step("how many of those", ctx -> ctx.put(FAST, places(ctx).size()));
        stops(s);
        s.step("and at its own speed", ctx -> play(ctx, on(ctx, GIANT), effect(2.5f, 0)));
        s.waitMs(2_500);
        s.check("⭐ as many: one played fast is not taken for several", ctx -> {
            int fast = ctx.<Integer>get(FAST);
            int own = places(ctx).size();
            ctx.log(fast + " played fast, " + own + " at its own speed");
            // four times as many would be over what all the bodies may have together, and thinned out
            return own > 600 && own < 1_900 && fast > own * 0.8;
        });
        stops(s);

        // ---- run on at once to where it would be by now, as a sequence begun in its middle does
        s.step("on a body not looked at so far, a second of it at once", ctx -> {
            ctx.require("nothing is known of it", BodySurfaces.count() == 0);
            play(ctx, on(ctx, VILLAGER), effect(20f, 0));
            new PhotonFxInstance(playing(ctx), new PhotonFxSource.Script(PLAYING)).advance(20, null);
            ctx.put(AT_ONCE, places(ctx).size());
        });
        s.check("⭐ it is as far as that, in the same moment", ctx -> {
            ctx.log(ctx.<Integer>get(AT_ONCE) + " there");
            return ctx.<Integer>get(AT_ONCE) > 20;
        });
        s.waitMs(1_500);
        s.check("⭐ and goes on, on the body as it is drawn", ctx -> {
            List<Vec3> at = places(ctx);
            return at.size() > 20 && onItsBox(ctx, VILLAGER, at) < at.size() / 10;
        });
        stops(s);

        // ---- a body found to be larger only when it is drawn, which an effect waits for
        s.step("one begun before that is known", ctx -> {
            ctx.require("nothing is known of it", BodySurfaces.count() == 0);
            On anchor = new On(on(ctx, PIG));
            PhotonFxExecutor executor = new PhotonFxExecutor(effect(2f, 50), ctx.mc().level, anchor, true);
            ctx.put(PLAYING, executor);
            executor.start();
            anchor.times[0] = 2f;
        });
        s.waitMs(1_000);
        s.check("⭐ what it gave off first is as large as what it did later", ctx -> {
            List<Float> sizes = tiles((ParticleEmitter) playing(ctx).getRuntime().objects.values().stream()
                            .filter(ParticleEmitter.class::isInstance)
                            .findFirst()
                            .orElseThrow())
                    .stream()
                    .map(particle -> particle.getRealSize(1f).x)
                    .toList();
            ctx.log(sizes.size() + " there, " + sizes.stream().distinct().toList() + " large");
            return sizes.size() > 60 && sizes.stream().distinct().count() == 1;
        });
        stops(s);

        s.step("chains on it, a second of them at once", ctx -> {
            play(ctx, on(ctx, VILLAGER), FXHelper.getFX(ResourceLocation.parse("es:status/rooted")));
            ctx.put(AT_ONCE, places(ctx).size());
            new PhotonFxInstance(playing(ctx), new PhotonFxSource.Script(PLAYING)).advance(20, null);
            ctx.log(ctx.<Integer>get(AT_ONCE) + " before, " + places(ctx).size() + " after");
            ctx.put(AT_ONCE, places(ctx).size());
        });
        s.check("⭐ they have grown to their full length", ctx -> ctx.<Integer>get(AT_ONCE) > 30);
        stops(s);

        // ---- kept on the line round a body that goes on, whatever an emitter measures its particles in
        s.step("rings going up the pig", ctx -> {
            List<PhotonFxExecutor> rings = new ArrayList<>();
            for (ParticleConfig.Space space : ParticleConfig.Space.values()) {
                for (ParticleConfig.ScalingMode mode : ParticleConfig.ScalingMode.values()) {
                    PhotonFxExecutor executor =
                            new PhotonFxExecutor(ring(space, mode), ctx.mc().level, new On(on(ctx, PIG)), true);
                    executor.setScale(new Vector3f(2f));
                    rings.add(executor);
                    executor.start();
                }
            }
            ctx.put(RINGS, rings);
            ctx.put(TURNING, new Turning());
        });
        s.ticks(3);
        s.timeoutMs(5_000).waitUntil("the pig turns fast, there", ctx -> {
            Turning turning = ctx.get(TURNING);
            turning.look(ctx);
            return turning.looks > 6 && turning.turned > 150;
        });
        s.check("⭐ all turn with it, in step", ctx -> {
            Turning turning = ctx.get(TURNING);
            ctx.log("the pig turned by " + turning.turned + " in " + turning.looks + " looks, " + turning.angles.size()
                    + " particles at most " + turning.off + " otherwise");
            return turning.angles.size() > 72 && turning.off < 6;
        });
        s.server("the pig goes on and turns", sc -> {
            Entity pig = sc.level().getEntity(sc.<Integer>get(PIG));
            pig.setPos(pig.position().add(0.7, 0, 0.4));
            pig.setYRot(70f);
            pig.setYBodyRot(70f);
            pig.setYHeadRot(70f);
        });
        s.ticks(8);
        // its body goes on turning to where its head is for a while
        s.timeoutMs(5_000).waitUntil("it stands still", ctx -> {
            LivingEntity pig = (LivingEntity) on(ctx, PIG);
            return pig.yBodyRot == pig.yBodyRotO && pig.getX() == pig.xo && pig.getZ() == pig.zo;
        });
        s.ticks(2);
        s.check("⭐ all are round it where it is now, as high as each other", ctx -> {
            Entity pig = on(ctx, PIG);
            List<List<Vec3>> rings = ctx.<List<PhotonFxExecutor>>get(RINGS).stream()
                    .map(BodySurfaceScenario::places)
                    .toList();
            List<Vec3> first = rings.getFirst();
            boolean all = first.size() > 8;
            for (List<Vec3> ring : rings) {
                double apart = ring.size() == first.size() ? 0 : 99;
                double low = 99;
                double high = -99;
                double x = 0;
                double z = 0;
                for (int i = 0; i < ring.size(); i++) {
                    Vec3 at = ring.get(i);
                    apart = Math.max(apart, i < first.size() ? at.distanceTo(first.get(i)) : 99);
                    low = Math.min(low, (at.y - pig.getY()) / pig.getBbHeight());
                    high = Math.max(high, (at.y - pig.getY()) / pig.getBbHeight());
                    x += (at.x - pig.getX()) / ring.size();
                    z += (at.z - pig.getZ()) / ring.size();
                }
                ctx.log(ring.size() + " at most " + apart + " from the first ring's, " + low + " to " + high
                        + " up it, their middle " + x + ", " + z + " from its own");
                all &= apart < 0.02 && high - low < 0.02 && low > 0.3 && high < 0.9 && Math.hypot(x, z) < 0.25;
            }
            return all;
        });
        s.step("no more rings", ctx -> stopRings(ctx));

        // ---- one end of a body after the other
        s.step(
                "particles that show one after another up the pig",
                ctx -> play(ctx, on(ctx, PIG), timed(Timing.APPEAR)));
        s.ticks(10);
        s.check("⭐ those that show are the lower ones", ctx -> isSplit(ctx, true));
        stops(s);
        s.step("and some that go like that", ctx -> play(ctx, on(ctx, PIG), timed(Timing.DISAPPEAR)));
        s.ticks(10);
        s.check("⭐ those left are the upper ones", ctx -> isSplit(ctx, false));
        s.timeoutMs(5_000).waitUntil("⭐ and in the end none", ctx -> places(ctx).isEmpty());
        stops(s);

        // ---- scaled to nothing
        for (ParticleConfig.Space space : ParticleConfig.Space.values()) {
            s.step("one scaled to nothing, in " + space, ctx -> {
                FX fx = effect(5f, 200);
                ((ParticleEmitter) fx.getFxData().objects().getFirst()).config.setSimulationSpace(space);
                PhotonFxExecutor executor = new PhotonFxExecutor(fx, ctx.mc().level, new On(on(ctx, PIG)), true);
                executor.setScale(new Vector3f());
                ctx.put(PLAYING, executor);
                executor.start();
            });
            s.waitMs(1_000);
            s.check(
                    "⭐ no particle of it is nowhere",
                    ctx -> playing(ctx).isRunning()
                            && places(ctx).stream()
                                    .allMatch(at ->
                                            Double.isFinite(at.x) && Double.isFinite(at.y) && Double.isFinite(at.z)));
            stops(s);
        }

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
        s.step("one that goes on", ctx -> play(ctx, ctx.mc().player, effect(80f, 0)));
        s.timeoutMs(5_000).waitUntil("it goes on", ctx -> places(ctx).size() >= 10);
        s.waitMs(1_500);
        s.check("by both of its hands too", ctx -> by(ctx, "hand_l", 0.25) > 0 && by(ctx, "hand_r", 0.25) > 0);
        for (String side : List.of("l", "r")) {
            String arm = "upper_arm_" + side;
            s.step(arm + " hidden", ctx -> {
                ctx.put(WHOLE, places(ctx).size());
                meshes(ctx).forEach(mesh -> mesh.hideBoneByName(arm, PhysBodyOp.NONE));
                ctx.require("a mesh of it hides that", meshes(ctx).stream().anyMatch(m -> m.isBoneHiddenByName(arm)));
            });
            s.waitMs(1_500);
            // the section both arms are in is as large as what is left of it, whichever of them its first corner is on
            s.check("⭐ none by that hand nor at the point the arm is drawn to, as before by the other", ctx -> {
                int whole = ctx.<Integer>get(WHOLE);
                int left = places(ctx).size();
                int gone = by(ctx, "hand_" + side, 0.25);
                int other = by(ctx, side.equals("l") ? "hand_r" : "hand_l", 0.25);
                int at = by(ctx, arm, 0.005);
                ctx.log(whole + " with it, " + left + " without; " + gone + " by its hand, " + other + " by the other, "
                        + at + " at its point");
                // a hand hangs by a thigh, which gives off one there now and then
                return left > whole * 0.6 && left < whole && gone < other / 4 && at == 0;
            });
            s.step("shown again", ctx -> meshes(ctx).forEach(mesh -> mesh.unHideBoneByName(arm)));
            s.waitMs(1_500);
        }
        // several times, for it to come at any time since they were last looked at
        for (int i = 0; i < 4; i++) {
            s.step("its meshes in no pose, as those just given another mesh", ctx -> {
                Map<SkinnedMeshRendererComponent, ESObject[]> bones = new IdentityHashMap<>();
                meshes(ctx).forEach(mesh -> {
                    bones.put(
                            mesh,
                            Arrays.stream(mesh.bones())
                                    .map(bone -> bone.resolve(mesh.owner().root()))
                                    .toArray(ESObject[]::new));
                    mesh.setBones(new ESObject[0]);
                });
                ctx.put(BONES, bones);
            });
            s.waitMs(300);
            s.step("and in one again", ctx -> ctx.<Map<SkinnedMeshRendererComponent, ESObject[]>>get(BONES)
                    .forEach(SkinnedMeshRendererComponent::setBones));
            s.waitMs(150);
            s.check("⭐ none was given off by its box meanwhile", ctx -> {
                int onBox = onItsBox(ctx.mc().player, places(ctx));
                ctx.log(places(ctx).size() + " there, " + onBox + " on its box");
                return places(ctx).size() > 50 && onBox < places(ctx).size() / 10;
            });
            s.waitMs(400 + i * 110);
        }
        s.step("⭐ its meshes taken off it", ctx -> {
            List<SkinnedMeshRendererComponent> meshes = meshes(ctx);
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

    private static void stopRings(TestContext ctx) {
        if (ctx.state().remove(RINGS) instanceof List<?> rings) {
            rings.forEach(each -> ((PhotonFxExecutor) each).stop(true));
        }
    }

    /** Whether those there are to be seen half way up {@link #timed} are below its middle and all others above it. */
    private static boolean isSplit(TestContext ctx, boolean below) {
        Entity pig = on(ctx, PIG);
        ParticleEmitter emitter = (ParticleEmitter) playing(ctx).getRuntime().objects.values().stream()
                .filter(ParticleEmitter.class::isInstance)
                .findFirst()
                .orElseThrow();
        int shown = 0;
        double low = 99;
        double high = -99;
        for (TileParticle particle : tiles(emitter)) {
            if (particle.isAlive() && particle.getDelay() <= 0f) {
                double up = (particle.getWorldPosition(1f, new Vector3d()).y - pig.getY()) / pig.getBbHeight();
                shown++;
                low = Math.min(low, up);
                high = Math.max(high, up);
            }
        }
        ctx.log(shown + " to be seen, from " + low + " to " + high + " up it");
        return shown > 30 && shown < 270 && (below ? low < 0.1 && high < 0.75 : low > 0.3 && high > 0.9);
    }

    private static List<Vec3> places(TestContext ctx) {
        return places(playing(ctx));
    }

    private static List<Vec3> places(PhotonFxExecutor playing) {
        List<Vec3> places = new ArrayList<>();
        try {
            Field field = ParticleEmitter.class.getDeclaredField("particles");
            field.setAccessible(true);
            for (var object : playing.getRuntime().objects.values()) {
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

    private static List<SkinnedMeshRendererComponent> meshes(TestContext ctx) {
        return ESEntityRuntime.bodyTree(ctx.mc().player)
                .root()
                .getComponentsInChildren(SkinnedMeshRendererComponent.class, new ArrayList<>());
    }

    /** How many are within {@code around} of the player's {@code bone}. */
    private static int by(TestContext ctx, String bone, double around) {
        PoseSourceComponent pose = ESEntityRuntime.bodyTree(ctx.mc().player)
                .root()
                .getComponentsInChildren(PoseSourceComponent.class, new ArrayList<>())
                .getFirst();
        Matrix4f at = new Matrix4f();
        ctx.require("it has a " + bone, new PoseBoneLocator(pose).boneWorld(bone, at));
        Vec3 joint = new Vec3(at.m30(), at.m31(), at.m32());
        return (int) places(ctx).stream()
                .filter(each -> each.distanceTo(joint) < around)
                .count();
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
