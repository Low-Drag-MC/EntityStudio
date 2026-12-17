package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.WeatherRoofs;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntities;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.particle.WaterDropParticle;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/**
 * A model's roof to the rain, on the client (doc 83 §13): a player on a glass floor in the sky under a roof seven blocks
 * square whose top is four blocks over the glass, in the rain. The client knows the roof; under it is dry; the rain's
 * columns end at its top (the drawing itself is for the screenshots); splashes land on the glass beside it and on its
 * top, the drops thrown up off its top come down on it, and none falls under it or into the step on it; drops thrown
 * at the step's side stop at its foot, ones thrown in under the roof's edge are left there; once it is gone, the rain
 * is vanilla's.
 *
 * <pre>
 *   ./gradlew runClient -PldTest=es_weather_roof -PldTestHeadless
 * </pre>
 */
@LDLRegisterClient(
        name = "es_weather_roof",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class WeatherRoofScenario implements UIScenario {

    private static final String ROOF = "es.weather_roof.roof";
    private static final String SITE = "es.weather_roof.site";
    private static final String SPLASHES = "es.weather_roof.splashes";
    private static final String RISEN = "es.weather_roof.risen";
    private static final String AT_THE_STEP = "es.weather_roof.at_the_step";
    private static final String UNDER_THE_EDGE = "es.weather_roof.under_the_edge";
    private static final String THROWN = "es.weather_roof.thrown";

    /** A drop this near a roof's top is on it: the top is a ray's answer, not a whole number. */
    private static final double ON = 1.0E-6;

    /** How far above where the player stands the glass is: sky, the terrain well under the rain drawn round it. */
    private static final int HEIGHT = 24;

    /** Half the glass floor's side: vanilla splashes within ten blocks of the camera, so some on the glass beside. */
    private static final int FLOOR = 8;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "collision").guiScale(2).scenarioTimeoutMs(120_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardownServer("discard the roof", EsUiTest::discardAllSubjects);
        s.teardownServer("take the glass away, and the rain", sc -> {
            BlockPos site = sc.get(SITE);
            if (site != null) {
                floor(sc.level(), site, Blocks.AIR);
            }
            sc.level().setWeatherParameters(6000, 0, false, false);
        });
        EsUiTest.restorePlayerOnTeardown(s);
        s.teardown("and the prefab", ctx -> EsFixtures.deletePrefab(ctx, ctx.get(ROOF)));

        s.step("write the roof", ctx -> ctx.put(ROOF, EsFixtures.writePrefab("WeatherRoof", roof())));
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.CREATIVE);

        s.server("stand the player on glass in the sky under the roof, and make it rain", sc -> {
            BlockPos site = sc.player().blockPosition().above(HEIGHT);
            sc.put(SITE, site);
            floor(sc.level(), site, Blocks.GLASS);
            var player = sc.player();
            player.getAbilities().flying = false;
            player.onUpdateAbilities();
            player.connection.teleport(site.getX() + 0.5, site.getY() + 1.0, site.getZ() + 0.5, 0f, -10f);
            ResourceLocation id = sc.get(ROOF);
            StudioEntities.spawn(
                    sc.level(),
                    id,
                    new Vec3(site.getX() + 0.5, site.getY() + 1.0, site.getZ() + 0.5),
                    new Quaternionf(),
                    StudioEntities.Options.DEFAULT,
                    null);
            sc.level().setWeatherParameters(0, 12000, true, false);
        });
        s.timeoutMs(20_000).waitUntil("this client has the roof over the player, and full rain", ctx -> {
            ClientLevel level = ctx.mc().level;
            return level != null && WeatherRoofs.covers(level, eyes(ctx)) && level.getRainLevel(1f) > 0.99f;
        });
        s.check(
                "the roof's top is the cell over it",
                ctx -> WeatherRoofs.above(ctx.mc().level, x(ctx), z(ctx))
                        == ctx.<BlockPos>get(SITE).getY() + 5);
        s.check("the rain's columns end at its top", ctx -> {
            ClientLevel level = ctx.mc().level;
            int vanilla = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x(ctx), z(ctx));
            return WeatherRoofs.drawnTo(level, x(ctx), z(ctx), vanilla)
                    == ctx.<BlockPos>get(SITE).getY() + 5;
        });
        s.check("under it is dry; beside it, as vanilla has it", ctx -> {
            ClientLevel level = ctx.mc().level;
            BlockPos beside = eyes(ctx).east(6);
            boolean rains = level.getBiome(beside).value().getPrecipitationAt(beside) == Biome.Precipitation.RAIN;
            return !level.isRainingAt(eyes(ctx)) && level.isRainingAt(beside) == rains;
        });
        s.step("watch the splashes from here", ctx -> {
            ctx.put(SPLASHES, new long[] {ctx.mc().level.getGameTime(), 0, 0, 0, 0});
            ctx.put(RISEN, Collections.newSetFromMap(new IdentityHashMap<>()));
        });
        s.timeoutMs(10_000).waitUntil("two seconds of splashes watched", ctx -> {
            long[] watched = ctx.get(SPLASHES);
            countSplashes(ctx, watched);
            return ctx.mc().level.getGameTime() >= watched[0] + 40;
        });
        s.check("splashes on the glass beside it and on its top, none falling under it", ctx -> {
            long[] watched = ctx.get(SPLASHES);
            return watched[1] > 0 && watched[3] > 0 && watched[2] == 0;
        });
        s.check("drops splashed up off its top come down on it", ctx -> ctx.<long[]>get(SPLASHES)[4] > 0);

        s.step("throw drops at the step's west side, and in under the roof's west edge", ctx -> {
            BlockPos site = ctx.get(SITE);
            List<Particle> atTheStep = new ArrayList<>();
            List<Particle> underTheEdge = new ArrayList<>();
            for (int i = 0; i < 30; i++) {
                double z = site.getZ() + 1.6 + i * 0.06;
                // one rising into its side off the roof's top, one coming down at it
                atTheStep.add(thrown(ctx, site.getX() + 1.36, site.getY() + 5.0, z, 0.1, 0.15));
                atTheStep.add(thrown(ctx, site.getX() + 1.36, site.getY() + 5.3, z, 0.1, -0.02));
                underTheEdge.add(
                        thrown(ctx, site.getX() - 3.05, site.getY() + 1.05, site.getZ() - 1 + i * 0.1, 0.1, 0.1));
            }
            ctx.put(AT_THE_STEP, atTheStep);
            ctx.put(UNDER_THE_EDGE, underTheEdge);
            // in the step or under the roof, stopped at the step's foot; lifted onto the roof, seen under it
            ctx.put(THROWN, new long[] {ctx.mc().level.getGameTime(), 0, 0, 0, 0});
        });
        s.timeoutMs(10_000).waitUntil("a second of them watched", ctx -> {
            long[] seen = ctx.get(THROWN);
            BlockPos site = ctx.get(SITE);
            for (Particle drop : ctx.<List<Particle>>get(AT_THE_STEP)) {
                if (!drop.isAlive()) {
                    continue;
                }
                AABB box = drop.getBoundingBox();
                double x = (box.minX + box.maxX) / 2 - site.getX();
                double y = box.minY - site.getY();
                double z = (box.minZ + box.maxZ) / 2 - site.getZ();
                if (inTheStep(x, y, z) || y < 5 - ON) {
                    seen[1]++;
                } else if (x > 1.37 && x <= 1.5 && Math.abs(y - 5) <= ON) {
                    // thrown from 1.36: moved on east and stopped at the foot
                    seen[2]++;
                }
            }
            for (Particle drop : ctx.<List<Particle>>get(UNDER_THE_EDGE)) {
                if (!drop.isAlive()) {
                    continue;
                }
                AABB box = drop.getBoundingBox();
                double x = (box.minX + box.maxX) / 2 - site.getX();
                if (box.minY - site.getY() >= 4.9) {
                    seen[3]++;
                } else if (x > -3) {
                    seen[4]++;
                }
            }
            return ctx.mc().level.getGameTime() >= seen[0] + 20;
        });
        s.check("thrown at the step's side: none in it or through the roof, some stopped at its foot", ctx -> {
            long[] seen = ctx.get(THROWN);
            return seen[1] == 0 && seen[2] > 0;
        });
        s.check("thrown in under the roof's edge: none lifted onto it", ctx -> {
            long[] seen = ctx.get(THROWN);
            return seen[3] == 0 && seen[4] > 0;
        });
        s.screenshot("10_under_the_roof");

        s.server("take the roof away", EsUiTest::discardAllSubjects);
        s.timeoutMs(10_000)
                .waitUntil(
                        "this client has no roof over the player",
                        ctx -> !WeatherRoofs.covers(ctx.mc().level, eyes(ctx)));
        s.check("the rain is drawn as vanilla has it", ctx -> {
            ClientLevel level = ctx.mc().level;
            int vanilla = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x(ctx), z(ctx));
            return WeatherRoofs.drawnTo(level, x(ctx), z(ctx), vanilla) == vanilla;
        });
        s.screenshot("20_the_roof_gone");
    }

    /**
     * Seven blocks square and one high, its top four blocks over where it stands; on it, a step two blocks square and
     * one high, over 1.5 to 3.5 of the site both ways.
     */
    private static ESObject roof() {
        ESObject root = new ESObject("WeatherRoof");
        root.addComponent(box(3.5f, 0.5f, 3.5f, 0f, 3.5f, 0f));
        ESObject step = new ESObject("Step");
        step.addComponent(box(1f, 0.5f, 1f, 2f, 4.5f, 2f));
        root.addChild(step);
        return root;
    }

    private static ColliderComponent box(float hx, float hy, float hz, float x, float y, float z) {
        ColliderComponent collider = new ColliderComponent();
        collider.shape().kind = EsShape.Kind.BOX;
        collider.shape().halfExtents.set(hx, hy, hz);
        collider.offset().set(x, y, z);
        collider.setProfile(CollisionProfiles.BLOCK_ALL);
        return collider;
    }

    /** A rain drop at {@code x, y, z} thrown east at {@code east} a tick, {@code up} up. */
    private static Particle thrown(TestContext ctx, double x, double y, double z, double east, double up) {
        Particle drop = ctx.mc().particleEngine.createParticle(ParticleTypes.RAIN, x, y, z, 0, 0, 0);
        if (drop == null) {
            throw new IllegalStateException("no rain particle");
        }
        drop.setParticleSpeed(east, up, 0);
        drop.setLifetime(40);
        return drop;
    }

    private static boolean inTheStep(double x, double y, double z) {
        return x > 1.5 && x < 3.5 && z > 1.5 && z < 3.5 && y > 5 + ON && y < 6 - ON;
    }

    private static void floor(ServerLevel level, BlockPos site, Block block) {
        for (BlockPos at : BlockPos.betweenClosed(site.offset(-FLOOR, 0, -FLOOR), site.offset(FLOOR, 0, FLOOR))) {
            level.setBlockAndUpdate(at, block.defaultBlockState());
        }
    }

    /**
     * Adds the rain's drops seen now: beside the roof to {@code watched[1]}, in the air under it or in the step to
     * {@code watched[2]}, on its top to {@code watched[3]}, and to {@code watched[4]} those back on its top once seen
     * over it. Under it is a block in from its edges, as a drop splashed beside it may slide under along the glass.
     */
    private static void countSplashes(TestContext ctx, long[] watched) {
        BlockPos site = ctx.get(SITE);
        Set<Particle> risen = ctx.get(RISEN);
        for (Queue<Particle> each : particles(ctx.mc().particleEngine).values()) {
            for (Particle particle : each) {
                if (!(particle instanceof WaterDropParticle)) {
                    continue;
                }
                AABB box = particle.getBoundingBox();
                double x = (box.minX + box.maxX) / 2 - site.getX();
                double y = box.minY - site.getY();
                double z = (box.minZ + box.maxZ) / 2 - site.getZ();
                // the roof stands over -3 to 4 of the site both ways, its top 5 over it
                if (x < -3 || x > 4 || z < -3 || z > 4) {
                    watched[1]++;
                } else if (inTheStep(x, y, z)) {
                    watched[2]++;
                } else if (y >= 5 - ON) {
                    watched[3]++;
                    if (y > 5 + ON) {
                        risen.add(particle);
                    } else if (risen.contains(particle)) {
                        watched[4]++;
                    }
                } else if (x > -2 && x < 3 && z > -2 && z < 3 && y > 1.5) {
                    watched[2]++;
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<?, Queue<Particle>> particles(ParticleEngine engine) {
        try {
            Field field = ParticleEngine.class.getDeclaredField("particles");
            field.setAccessible(true);
            return (Map<?, Queue<Particle>>) field.get(engine);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static BlockPos eyes(TestContext ctx) {
        BlockPos site = ctx.get(SITE);
        return site.above(2);
    }

    private static int x(TestContext ctx) {
        return ctx.<BlockPos>get(SITE).getX();
    }

    private static int z(TestContext ctx) {
        return ctx.<BlockPos>get(SITE).getZ();
    }
}
