package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.render.RoofSplashes;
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
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.particle.WaterDropParticle;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.sounds.SoundEventListener;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A model's roof to the rain, on the client (doc 83 §13): a player on a glass floor in the sky under a roof about seven
 * blocks square whose top is four blocks over the glass, in the rain. The client knows the roof; under it is dry; the rain's
 * columns end at its top (the drawing itself is for the screenshots); splashes land on the glass beside it and on its
 * top, the drops thrown up off its top come down on it, and none falls under it. Drops made on its top one by one are
 * ticked through each way off their face: into the open, an eave's column, another face's column, a steep face. The
 * rain heard from its top is muffled. Once it is gone, the rain is vanilla's, seen and heard.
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
        s.screenshot("10_under_the_roof");

        s.check("past its east edge, a column its box stands over but no roof is at the middle of", ctx -> {
            ClientLevel level = ctx.mc().level;
            return WeatherRoofs.edgeAt(level, x(ctx) + 4, z(ctx))
                    && !WeatherRoofs.edgeAt(level, x(ctx) + 3, z(ctx))
                    && !WeatherRoofs.edgeAt(level, x(ctx) - 4, z(ctx));
        });
        s.check("a drop handed its face comes down on it and no further", ctx -> {
            double top = top(ctx);
            int landed = 0;
            for (int i = 0; i < 12; i++) {
                Particle drop = drop(ctx, 0.3, 0.3, UP, 0, 0.15, 0, 0);
                for (int t = 0; t < 8 && drop.isAlive(); t++) {
                    drop.tick();
                    double y = drop.getBoundingBox().minY;
                    if (y < top - ON) {
                        return false;
                    }
                    landed += drop.isAlive() && y <= top + ON && t > 0 ? 1 : 0;
                }
                drop.remove();
            }
            return landed > 0;
        });
        s.check("one made with no face handed falls through the roof, as vanilla's", ctx -> {
            Particle drop = drop(ctx, 0.5, 0.5, UP, 0, -0.1, 0, 0.25);
            ticks(drop, 3);
            boolean fell = drop.isAlive() && drop.getBoundingBox().minY < top(ctx) - 0.3;
            drop.remove();
            return fell;
        });
        s.check("one carried off the west edge into the open falls as vanilla's", ctx -> {
            Particle drop = drop(ctx, -2.9, 0.5, UP, -0.3, 0, 0, 0);
            ticks(drop, 4);
            boolean fell = drop.isAlive() && drop.getBoundingBox().minY < top(ctx) - 0.2;
            drop.remove();
            return fell;
        });
        s.check("one carried off the east edge into the eave's column is gone", ctx -> {
            Particle drop = drop(ctx, 3.9, 0.5, UP, 0.3, 0.2, 0, 0);
            ticks(drop, 1);
            return !drop.isAlive();
        });
        s.check("one carried into a column whose roof is off its face is gone; on its face, kept", ctx -> {
            Particle off = drop(ctx, 0.9, 0.5, new Vector3f(0.3f, 0.954f, 0f).normalize(), 0.3, 0.2, 0, 0);
            Particle on = drop(ctx, 0.9, 0.5, UP, 0.3, 0.2, 0, 0);
            ticks(off, 1);
            ticks(on, 1);
            boolean kept = on.isAlive();
            on.remove();
            return !off.isAlive() && kept;
        });
        s.check("one back down on a steep face is gone, not landed", ctx -> {
            Particle drop = drop(ctx, 0.5, 0.5, new Vector3f(0.94f, 0.34f, 0f).normalize(), 0, -0.1, 0, 0);
            ticks(drop, 1);
            return !drop.isAlive() && drop.getBoundingBox().minY < top(ctx) - 0.1;
        });
        s.check("the rain heard from its top is muffled, as under a block's", ctx -> {
            int[] heard = rainHeard(ctx);
            return heard[1] > 0 && heard[2] == heard[1];
        });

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
        s.check("and heard as in the open, never muffled", ctx -> {
            int[] heard = rainHeard(ctx);
            return heard[0] > 0 && heard[1] == 0;
        });
        s.screenshot("20_the_roof_gone");
    }

    /**
     * One block high, its top four blocks over where it stands; from the site's -3 to 4.4 east-west, -3 to 4 north-south:
     * its east edge partway over column 4, an eave's column, the rest on whole numbers.
     */
    private static ESObject roof() {
        ESObject root = new ESObject("WeatherRoof");
        ColliderComponent collider = new ColliderComponent();
        collider.shape().kind = EsShape.Kind.BOX;
        collider.shape().halfExtents.set(3.7f, 0.5f, 3.5f);
        collider.offset().set(0.2f, 3.5f, 0f);
        collider.setProfile(CollisionProfiles.BLOCK_ALL);
        root.addComponent(collider);
        return root;
    }

    private static void floor(ServerLevel level, BlockPos site, Block block) {
        for (BlockPos at : BlockPos.betweenClosed(site.offset(-FLOOR, 0, -FLOOR), site.offset(FLOOR, 0, FLOOR))) {
            level.setBlockAndUpdate(at, block.defaultBlockState());
        }
    }

    /**
     * Adds the rain's drops seen now: beside the roof to {@code watched[1]}, in the air under it to {@code watched[2]},
     * on its top to {@code watched[3]}, and to {@code watched[4]} those back on its top once seen over it. Under it is a
     * block in from its edges, as a drop splashed beside it may slide under along the glass.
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
                if (x < -3 || x > 4.4 || z < -3 || z > 4) {
                    watched[1]++;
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

    /**
     * The rain's sounds over 200 of vanilla's ticks of it, each its own draw of columns: as in the open to {@code [0]},
     * muffled to {@code [1]}, and to {@code [2]} those of them from the roof's top. A tick's sound comes from the last
     * column it splashed; muffled when that is over the camera and so is the camera's column's top.
     */
    private static int[] rainHeard(TestContext ctx) {
        Minecraft mc = ctx.mc();
        int top = ctx.<BlockPos>get(SITE).getY() + 4;
        int[] heard = new int[3];
        SoundEventListener listener = (sound, events, range) -> {
            if (sound.getLocation().equals(SoundEvents.WEATHER_RAIN.getLocation())) {
                heard[0]++;
            } else if (sound.getLocation().equals(SoundEvents.WEATHER_RAIN_ABOVE.getLocation())) {
                heard[1]++;
                heard[2] += Mth.floor(sound.getY()) == top ? 1 : 0;
            }
        };
        try {
            Field ticks = LevelRenderer.class.getDeclaredField("ticks");
            ticks.setAccessible(true);
            int was = ticks.getInt(mc.levelRenderer);
            mc.getSoundManager().addListener(listener);
            try {
                for (int i = 1; i <= 200; i++) {
                    ticks.setInt(mc.levelRenderer, was + i);
                    mc.levelRenderer.tickRain(mc.gameRenderer.getMainCamera());
                }
            } finally {
                ticks.setInt(mc.levelRenderer, was);
                mc.getSoundManager().removeListener(listener);
                // a burst of them all at once, not to be heard
                mc.getSoundManager().stop(SoundEvents.WEATHER_RAIN.getLocation(), SoundSource.WEATHER);
                mc.getSoundManager().stop(SoundEvents.WEATHER_RAIN_ABOVE.getLocation(), SoundSource.WEATHER);
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        return heard;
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

    private static final Vector3f UP = new Vector3f(0f, 1f, 0f);

    /** The roof's top. */
    private static double top(TestContext ctx) {
        return ctx.<BlockPos>get(SITE).getY() + 5.0;
    }

    /**
     * A rain drop made on the roof's top at {@code x, z} from the site, as a splash there makes it, handed {@code face}
     * there or ({@code handedOff} along x) somewhere else, and set off at {@code xd, yd, zd}.
     */
    private static Particle drop(
            TestContext ctx, double x, double z, Vector3f face, double xd, double yd, double zd, double handedOff) {
        BlockPos site = ctx.get(SITE);
        double at = site.getX() + x, top = top(ctx), along = site.getZ() + z;
        RoofSplashes.handing(at + handedOff, top, along, face);
        Particle drop;
        try {
            drop = ctx.mc().particleEngine.createParticle(ParticleTypes.RAIN, at, top, along, 0, 0, 0);
        } finally {
            RoofSplashes.handed();
        }
        if (drop == null) {
            throw new IllegalStateException("no rain drop made");
        }
        drop.setParticleSpeed(xd, yd, zd);
        return drop;
    }

    private static void ticks(Particle drop, int count) {
        for (int t = 0; t < count && drop.isAlive(); t++) {
            drop.tick();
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
