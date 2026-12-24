package com.lowdragmc.entitystudio.client.uitest;

import static com.lowdragmc.entitystudio.client.uitest.StatusCuesScenario.apply;
import static com.lowdragmc.entitystudio.client.uitest.StatusCuesScenario.command;
import static com.lowdragmc.entitystudio.client.uitest.StatusCuesScenario.emitter;
import static com.lowdragmc.entitystudio.client.uitest.StatusCuesScenario.playing;
import static com.lowdragmc.entitystudio.client.uitest.StatusCuesScenario.stand;
import static com.lowdragmc.entitystudio.client.uitest.StatusCuesScenario.tiles;

import com.lowdragmc.entitystudio.client.fx.FxAnchor;
import com.lowdragmc.entitystudio.client.fx.PhotonFxExecutor;
import com.lowdragmc.entitystudio.client.fx.PhotonFxInstance;
import com.lowdragmc.entitystudio.client.fx.PhotonFxSource;
import com.lowdragmc.entitystudio.client.fx.surface.BodySurfaces;
import com.lowdragmc.entitystudio.runtime.ability.StandardEffects;
import com.lowdragmc.entitystudio.runtime.entity.DefaultMounts;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.photon.client.fx.FX;
import com.lowdragmc.photon.client.fx.FXHelper;
import com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleConfig;
import com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleEmitter;
import com.lowdragmc.photon.client.gameobject.particle.TileParticle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * When the chains of a rooted body hold and when they snap: dragged a little and too far, turned under them, teleported,
 * lain down, out of view for a while, winged, very far from the level's origin. And that they are the same ones in
 * whatever space and at whatever rate their effect plays.
 */
@LDLRegisterClient(
        name = "es_chains_hold",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ChainsHoldScenario implements UIScenario {

    private static final String AT = "es.chains.at";
    private static final String DIFFICULTY = "es.chains.difficulty";
    private static final String DRAGGED = "es.chains.dragged";
    private static final String TURNED = "es.chains.turned";
    private static final String THROWN = "es.chains.thrown";
    private static final String LIES = "es.chains.lies";
    private static final String DRAGON = "es.chains.dragon";
    private static final String FAR = "es.chains.far";
    private static final String WERE = "es.chains.were";
    private static final String MOST = "es.chains.most";
    private static final String PLAYING = "es.chains.playing";
    private static final String LINKS = "es.chains.links";
    private static final String HERE = "es.chains.here";

    private static final double AWAY = 3_000_000;
    private static final float[] RATES = {0.5f, 1f, 2f};
    /** How far a stake may be from the ground it is in. */
    private static final double OFF = 0.08;
    /** How far one of these may be dragged before its chains snap, and a bit. */
    private static final double SLACK = 0.75;

    /** At the entity's feet and turned by {@code yaw}, in radians. */
    private record Turned(Entity entity, float yaw) implements FxAnchor {
        @Override
        public boolean world(Matrix4f dest, float partialTicks) {
            Vec3 at = entity.getPosition(partialTicks);
            dest.translation((float) at.x, (float) at.y, (float) at.z).rotateY(yaw);
            return true;
        }

        @Override
        public boolean alive() {
            return !entity.isRemoved();
        }
    }

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "gameplay", "cue", "fx")
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardownServer("the bodies gone", sc -> {
            for (String each : List.of(DRAGGED, TURNED, THROWN, LIES, DRAGON, FAR)) {
                if (sc.get(each) instanceof Integer id && sc.level().getEntity(id) instanceof Entity entity) {
                    entity.discard();
                }
            }
            if (sc.get(DIFFICULTY) instanceof Difficulty was) {
                sc.server().setDifficulty(was, true);
            }
        });
        s.teardown("nothing plays", ChainsHoldScenario::stop);
        EsUiTest.restorePlayerOnTeardown(s);
        EsUiTest.untilEntitiesTick(s, 12);
        s.server("bodies in front", sc -> {
            var player = sc.player();
            Vec3 at = player.position();
            sc.put(AT, at);
            // an enderman is gone at once from a peaceful level
            sc.put(DIFFICULTY, sc.level().getDifficulty());
            sc.server().setDifficulty(Difficulty.NORMAL, true);
            player.connection.teleport(at.x, at.y, at.z, 180f, 12f);
            sc.put(DRAGGED, stand(sc, EntityType.VILLAGER, at.add(-4, 0, -5), 20));
            sc.put(TURNED, stand(sc, EntityType.HORSE, at.add(0, 0, -7), 0));
            sc.put(THROWN, stand(sc, EntityType.VILLAGER, at.add(4, 0, -5), 20));
            sc.put(LIES, stand(sc, EntityType.ENDERMAN, at.add(7, 0, -9), 20));
        });
        s.timeoutMs(20_000).waitUntil("they are here", ctx -> List.of(DRAGGED, TURNED, THROWN, LIES).stream()
                .allMatch(each -> entity(ctx, each) != null));
        s.settleMs(1_000);
        root(s, DRAGGED, TURNED, LIES);
        s.waitMs(1_000);
        s.step("how the links lie on one here", ctx -> ctx.put(HERE, linksOn(ctx, DRAGGED)));

        dragged(s);
        turnedUnderThem(s);
        lainDown(s);
        lookedAwayFrom(s);
        thrown(s);
        inAnySpaceAndAtAnyRate(s);

        s.server("those gone, and a dragon", sc -> {
            for (String each : List.of(DRAGGED, TURNED, THROWN, LIES)) {
                sc.level().getEntity(sc.<Integer>get(each)).discard();
            }
            sc.put(DRAGON, stand(sc, EntityType.ENDER_DRAGON, sc.<Vec3>get(AT).add(0, 0, -17), 35));
            // one no root is refused by
            IESEntity.of(sc.level().getEntity(sc.<Integer>get(DRAGON))).removeESMount(DefaultMounts.DEFAULT_ID);
        });
        winged(s);
        farAway(s);
    }

    private static void dragged(ScenarioBuilder s) {
        s.step("where its stakes are", ctx -> ctx.put(WERE, stakes(ctx, DRAGGED)));
        drag(s, 0, 4);
        s.waitMs(700);
        s.check("⭐ dragged a little, it is held by the same", ctx -> areWhereTheyWere(ctx, DRAGGED));
        s.step("how many links there are", ctx -> {
            ctx.put(LINKS, links(ctx, DRAGGED).size());
            ctx.put(MOST, 0);
        });
        drag(s, 4, 14);
        s.timeoutMs(5_000).waitUntil("⭐ too far, by others round it", ctx -> {
            ctx.put(MOST, Math.max(ctx.<Integer>get(MOST), links(ctx, DRAGGED).size()));
            return !areWhereTheyWere(ctx, DRAGGED) && isHeldRound(ctx, DRAGGED, 4);
        });
        s.check("⭐ what snapped falls, and is not left to gather", ctx -> {
            int whole = ctx.<Integer>get(LINKS);
            ctx.log(whole + " links before, " + ctx.<Integer>get(MOST) + " at most, "
                    + links(ctx, DRAGGED).size() + " now");
            return ctx.<Integer>get(MOST) > whole && ctx.<Integer>get(MOST) < 4 * whole;
        });
        s.timeoutMs(5_000).waitUntil("and is gone", ctx -> links(ctx, DRAGGED).size() < 1.3 * ctx.<Integer>get(LINKS));
    }

    private static void drag(ScenarioBuilder s, int from, int to) {
        for (int i = from + 1; i <= to; i++) {
            double far = i * 0.1;
            s.server("dragged " + i, sc -> sc.level()
                    .getEntity(sc.<Integer>get(DRAGGED))
                    .setPos(sc.<Vec3>get(AT).add(-4 + far, 0, -5)));
            s.waitMs(50);
        }
    }

    private static void turnedUnderThem(ScenarioBuilder s) {
        s.step("where its stakes are", ctx -> ctx.put(WERE, stakes(ctx, TURNED)));
        s.server("the long one looks aside", sc -> {
            Entity horse = sc.level().getEntity(sc.<Integer>get(TURNED));
            horse.setYRot(100f);
            horse.setYHeadRot(100f);
            horse.setYBodyRot(100f);
        });
        s.timeoutMs(10_000)
                .waitUntil("its body follows", ctx -> Math.abs(Mth.wrapDegrees(bodyYaw(ctx, TURNED) - 100f)) < 10f);
        s.timeoutMs(5_000).waitUntil("⭐ held by others, on both of its sides", ctx -> {
            boolean both = !areWhereTheyWere(ctx, TURNED) && isHeldRound(ctx, TURNED, 4);
            int right = 0;
            for (Vector3d stake : stakes(ctx, TURNED)) {
                right += aside(ctx, TURNED, stake) > 0 ? 1 : -1;
            }
            return both && right == 0;
        });
    }

    private static void lainDown(ScenarioBuilder s) {
        s.check("one that stands is held by four", ctx -> stakes(ctx, LIES).size() == 4);
        s.server(
                "it lies down",
                sc -> sc.level().getEntity(sc.<Integer>get(LIES)).setPose(Pose.SLEEPING));
        s.timeoutMs(8_000).waitUntil("⭐ then by straps over it", ctx -> {
            List<Vector3d> stakes = stakes(ctx, LIES);
            double apart = 0;
            for (Vector3d stake : stakes) {
                apart = Math.max(apart, stake.distance(stakes.getFirst()));
            }
            ctx.log(stakes.size() + " stakes, the furthest " + apart + " apart");
            return stakes.size() >= 4 && stakes.size() % 2 == 0 && apart > 1.8 && inTheGround(ctx, stakes);
        });
        s.screenshot("lain_down");
    }

    private static void lookedAwayFrom(ScenarioBuilder s) {
        s.step("where the stakes are", ctx -> {
            ctx.put(WERE, stakes(ctx, DRAGGED));
            ctx.mc().player.setYRot(0f);
        });
        s.timeoutMs(5_000).waitUntil("out of view none are drawn", ctx -> links(ctx, DRAGGED)
                .isEmpty());
        s.waitMs(1_500);
        s.step("looked at again", ctx -> ctx.mc().player.setYRot(180f));
        s.timeoutMs(5_000).waitUntil("⭐ held by the same", ctx -> areWhereTheyWere(ctx, DRAGGED));
        s.waitMs(700);
        s.check("⭐ and still is", ctx -> areWhereTheyWere(ctx, DRAGGED));
    }

    private static void thrown(ScenarioBuilder s) {
        s.server("one rooted", sc -> apply(sc.level().getEntity(sc.<Integer>get(THROWN)), StandardEffects.ROOT));
        s.timeoutMs(5_000).waitUntil("it is chained", ctx -> stakes(ctx, THROWN).size() == 4);
        s.server("and gone from there at once", sc -> sc.level()
                .getEntity(sc.<Integer>get(THROWN))
                .setPos(sc.<Vec3>get(AT).add(4, 0, -17)));
        s.timeoutMs(1_500).waitUntil("⭐ held where it is, in no time", ctx -> {
            Vec3 at = entity(ctx, THROWN).position();
            List<Vector3d> stakes = stakes(ctx, THROWN);
            long there = stakes.stream().filter(each -> near(each, at) < 1.5).count();
            ctx.log(there + " of " + stakes.size() + " stakes at " + at);
            return near(new Vector3d(at.x, 0, at.z), ctx.<Vec3>get(AT).add(4, 0, -17)) < 0.1 && there == 4;
        });
        s.check("⭐ by no more links than ever", ctx -> {
            Vec3 at = entity(ctx, THROWN).position();
            long there = links(ctx, THROWN).stream()
                    .filter(each -> near(each, at) < 2)
                    .count();
            ctx.log(there + " links on it of " + links(ctx, THROWN).size());
            return links(ctx, THROWN).size() < 4 * ctx.<Integer>get(LINKS);
        });
        s.timeoutMs(5_000).waitUntil("⭐ and nothing between", ctx -> isHeldRound(ctx, THROWN, 4));
    }

    private static void inAnySpaceAndAtAnyRate(ScenarioBuilder s) {
        s.server("no effect on", sc -> command(sc, "es looks off"));
        s.timeoutMs(5_000).waitUntil("none is kept", ctx -> BodySurfaces.count() == 0);
        s.step("the same chains in the level and in the effect's own space, turned", ctx -> {
            List<PhotonFxExecutor> playing = new ArrayList<>();
            ctx.put(PLAYING, playing);
            for (ParticleConfig.Space space : List.of(ParticleConfig.Space.World, ParticleConfig.Space.Local)) {
                playing.add(play(ctx, THROWN, space, 1f));
            }
        });
        s.waitMs(2_000);
        s.check("⭐ they lie the same, turned the same", ctx -> {
            for (String part : List.of("Links", "Stakes")) {
                List<TileParticle> level = tiles(part(ctx, 0, part));
                List<TileParticle> own = tiles(part(ctx, 1, part));
                double apart = 0;
                double turned = 0;
                for (int i = 0; i < Math.min(level.size(), own.size()); i++) {
                    apart = Math.max(
                            apart,
                            level.get(i)
                                    .getWorldPosition(1f, new Vector3d())
                                    .distance(own.get(i).getWorldPosition(1f, new Vector3d())));
                    turned = Math.max(
                            turned, 1 - Math.abs(inTheLevel(level.get(i)).dot(inTheLevel(own.get(i)))));
                }
                ctx.log(level.size() + " and " + own.size() + " " + part + ", at most " + apart + " apart and " + turned
                        + " turned");
                if (level.size() < 4 || level.size() != own.size() || apart > 0.02 || turned > 1e-3) {
                    return false;
                }
            }
            return true;
        });
        s.step("at a half, its own and twice its speed", ctx -> {
            stop(ctx);
            List<PhotonFxExecutor> playing = new ArrayList<>();
            ctx.put(PLAYING, playing);
            for (float rate : RATES) {
                playing.add(play(ctx, THROWN, ParticleConfig.Space.World, rate));
            }
        });
        s.waitMs(1_500);
        s.step("their links by now", ctx -> {
            List<Set<TileParticle>> links = new ArrayList<>();
            for (int i = 0; i < RATES.length; i++) {
                Set<TileParticle> of = Collections.newSetFromMap(new IdentityHashMap<>());
                of.addAll(tiles(part(ctx, i, "Links")));
                links.add(of);
            }
            ctx.put(WERE, links);
        });
        s.waitMs(1_500);
        s.check("⭐ all of them, and still the same", ctx -> {
            List<Set<TileParticle>> were = ctx.get(WERE);
            boolean same = were.get(1).size() > 20;
            for (int i = 0; i < RATES.length; i++) {
                List<TileParticle> now = tiles(part(ctx, i, "Links"));
                ctx.log(RATES[i] + ": " + were.get(i).size() + ", then " + now.size());
                same &= now.size() == were.get(1).size() && were.get(i).containsAll(now);
            }
            return same;
        });
        s.step("stopped", ChainsHoldScenario::stop);
        s.timeoutMs(5_000).waitUntil("⭐ no surface is kept", ctx -> BodySurfaces.count() == 0);
    }

    private static void winged(ScenarioBuilder s) {
        s.timeoutMs(20_000).waitUntil("it is here", ctx -> entity(ctx, DRAGON) != null);
        s.waitMs(1_000);
        root(s, DRAGON);
        s.timeoutMs(10_000).waitUntil("⭐ each of its wings is held down too", ctx -> {
            List<Vector3d> stakes = stakes(ctx, DRAGON);
            double left = 0;
            double right = 0;
            for (Vector3d stake : stakes) {
                left = Math.min(left, aside(ctx, DRAGON, stake));
                right = Math.max(right, aside(ctx, DRAGON, stake));
            }
            ctx.log(stakes.size() + " stakes, " + left + " to " + right + " aside");
            return left < -4 && right > 4 && stakes.size() >= 8 && inTheGround(ctx, stakes);
        });
        s.waitMs(1_000);
        s.screenshot("winged");
        s.server("gone", sc -> sc.level().getEntity(sc.<Integer>get(DRAGON)).discard());
        s.timeoutMs(5_000).waitUntil("⭐ no surface is kept", ctx -> BodySurfaces.count() == 0);
    }

    private static void farAway(ScenarioBuilder s) {
        s.server("three million blocks from here", sc -> {
            var player = sc.player();
            Vec3 at = sc.get(AT);
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
            player.connection.teleport(at.x + AWAY, at.y + 1, at.z, 180f, 20f);
        });
        EsUiTest.untilEntitiesTick(s, 6);
        s.server(
                "a body",
                sc -> sc.put(
                        FAR, stand(sc, EntityType.VILLAGER, sc.<Vec3>get(AT).add(AWAY + 0.3, 0, -4), 20)));
        s.timeoutMs(20_000).waitUntil("it is here", ctx -> entity(ctx, FAR) != null);
        s.waitMs(1_000);
        root(s, FAR);
        s.waitMs(1_000);
        s.check("⭐ it is chained there as anywhere", ctx -> isHeldRound(ctx, FAR, 4));
        s.check("⭐ each link where it is on one like it here", ctx -> {
            List<Vector3d> here = ctx.get(HERE);
            List<Vector3d> links = linksOn(ctx, FAR);
            double most = 0;
            for (Vector3d link : links) {
                most = Math.max(
                        most, here.stream().mapToDouble(link::distance).min().orElse(99));
            }
            ctx.log(here.size() + " links here, " + links.size() + " there, at most " + most + " off");
            // a body strains at its chains now and then
            return links.size() == here.size() && most < 0.03;
        });
        s.screenshot("far_away");
    }

    private static void root(ScenarioBuilder s, String... bodies) {
        s.server("rooted", sc -> {
            for (String each : bodies) {
                apply(sc.level().getEntity(sc.<Integer>get(each)), StandardEffects.ROOT);
            }
        });
        s.timeoutMs(10_000).waitUntil("chained", ctx -> {
            for (String each : bodies) {
                if (stakes(ctx, each).size() < 4) {
                    return false;
                }
            }
            return true;
        });
    }

    // ---- played without a cue, for its space and rate to be chosen

    private static PhotonFxExecutor play(TestContext ctx, String on, ParticleConfig.Space space, float rate) {
        // not the cached one, which is every other's too
        FX fx = FXHelper.getFX(ResourceLocation.parse("es:status/rooted"), false);
        fx.getFxData().objects().stream()
                .filter(ParticleEmitter.class::isInstance)
                .forEach(each -> ((ParticleEmitter) each).config.setSimulationSpace(space));
        PhotonFxExecutor executor = new PhotonFxExecutor(fx, ctx.mc().level, new Turned(entity(ctx, on), 1f), true);
        executor.start();
        new PhotonFxInstance(executor, new PhotonFxSource.Script(PLAYING)).setPlayRate(rate);
        return executor;
    }

    private static void stop(TestContext ctx) {
        if (ctx.state().remove(PLAYING) instanceof List<?> playing) {
            playing.forEach(each -> ((PhotonFxExecutor) each).stop(true));
        }
    }

    private static ParticleEmitter part(TestContext ctx, int which, String name) {
        return (ParticleEmitter)
                ctx.<List<PhotonFxExecutor>>get(PLAYING).get(which).getRuntime().objects.values().stream()
                        .filter(each -> name.equals(each.getName()))
                        .findFirst()
                        .orElseThrow();
    }

    private static Quaternionf inTheLevel(TileParticle particle) {
        Vector3f angles = particle.getRealRotation(1f);
        return new Quaternionf(particle.getSpaceRotation()).rotateYXZ(angles.y, angles.x, angles.z);
    }

    // ---- where they are

    private static List<Vector3d> stakes(TestContext ctx, String body) {
        return places(ctx, body, "Stakes");
    }

    private static List<Vector3d> links(TestContext ctx, String body) {
        return places(ctx, body, "Links");
    }

    /** Measured from the body. */
    private static List<Vector3d> linksOn(TestContext ctx, String body) {
        Vec3 at = entity(ctx, body).position();
        return links(ctx, body).stream().map(each -> each.sub(at.x, at.y, at.z)).toList();
    }

    private static List<Vector3d> places(TestContext ctx, String body, String part) {
        List<Vector3d> places = new ArrayList<>();
        if (!playing(entity(ctx, body), EsGameplayTags.CUE_ROOTED).isEmpty()) {
            for (TileParticle each : tiles(emitter(entity(ctx, body), EsGameplayTags.CUE_ROOTED, part))) {
                places.add(each.getWorldPosition(1f, new Vector3d()));
            }
        }
        return places;
    }

    private static boolean areWhereTheyWere(TestContext ctx, String body) {
        List<Vector3d> were = ctx.get(WERE);
        List<Vector3d> are = stakes(ctx, body);
        ctx.log("from " + were + " to " + are);
        return !are.isEmpty()
                && are.size() == were.size()
                && were.stream().allMatch(was -> are.stream().anyMatch(is -> is.distance(was) < 0.01));
    }

    /** By at least that many stakes and no others, in the ground on all sides of it. */
    private static boolean isHeldRound(TestContext ctx, String body, int least) {
        List<Vector3d> stakes = stakes(ctx, body);
        Vec3 at = entity(ctx, body).position();
        Vector3d middle = new Vector3d();
        double most = 0;
        for (Vector3d stake : stakes) {
            middle.add(stake);
            most = Math.max(most, near(stake, at));
        }
        middle.div(Math.max(1, stakes.size()));
        ctx.log(stakes.size() + " stakes, their middle " + near(middle, at) + " from the body's and none over " + most);
        return stakes.size() >= least && near(middle, at) < SLACK && most < 2.5 && inTheGround(ctx, stakes);
    }

    private static boolean inTheGround(TestContext ctx, List<Vector3d> stakes) {
        double ground = ctx.<Vec3>get(AT).y;
        return stakes.stream().allMatch(each -> Math.abs(each.y - ground) < OFF);
    }

    private static double near(Vector3d place, Vec3 at) {
        return Math.hypot(place.x - at.x, place.z - at.z);
    }

    /** How far to the right of where its body faces {@code place} is. */
    private static double aside(TestContext ctx, String body, Vector3d place) {
        Vec3 at = entity(ctx, body).position();
        float yaw = bodyYaw(ctx, body) * Mth.DEG_TO_RAD;
        return -(place.x - at.x) * Mth.cos(yaw) - (place.z - at.z) * Mth.sin(yaw);
    }

    private static float bodyYaw(TestContext ctx, String body) {
        return ((LivingEntity) entity(ctx, body)).yBodyRot;
    }

    private static Entity entity(TestContext ctx, String key) {
        return ctx.get(key) instanceof Integer id ? ctx.mc().level.getEntity(id) : null;
    }
}
