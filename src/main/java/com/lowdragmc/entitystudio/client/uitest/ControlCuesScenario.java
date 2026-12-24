package com.lowdragmc.entitystudio.client.uitest;

import static com.lowdragmc.entitystudio.client.uitest.StatusCuesScenario.apply;
import static com.lowdragmc.entitystudio.client.uitest.StatusCuesScenario.command;
import static com.lowdragmc.entitystudio.client.uitest.StatusCuesScenario.emitter;
import static com.lowdragmc.entitystudio.client.uitest.StatusCuesScenario.particles;
import static com.lowdragmc.entitystudio.client.uitest.StatusCuesScenario.playing;
import static com.lowdragmc.entitystudio.client.uitest.StatusCuesScenario.stand;
import static com.lowdragmc.entitystudio.client.uitest.StatusCuesScenario.tiles;

import com.lowdragmc.entitystudio.client.fx.surface.BodySurfaces;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.StandardEffects;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleEmitter;
import com.lowdragmc.photon.client.gameobject.particle.TileParticle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.CameraType;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

/**
 * What the standard root, silence, disarm, broken guard, healing and cleanse look like, played by the cues that ship: on
 * Minecraft's own bodies of four sizes and on the player's prefab. All but the last two are there once for as long as their
 * effect is on the body and gone soon after, those go by themselves. None shows on what is invisible, nor on the body
 * looked out of.
 */
@LDLRegisterClient(
        name = "es_control_cues",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ControlCuesScenario implements UIScenario {

    private static final String BODIES = "es.control.bodies";
    private static final String IN_THE_AIR = "es.control.in_the_air";
    private static final String HIGHEST = "es.control.highest";
    private static final String LOWEST = "es.control.lowest";
    private static final String ABOVE = "es.control.above";
    private static final String DIFFICULTY = "es.control.difficulty";
    private static final String TIME = "es.control.time";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "gameplay", "cue", "fx")
                .scenarioTimeoutMs(150_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardownServer("the bodies gone", sc -> {
            command(sc, "es unmount @s " + ESMount.BODY);
            for (Entity body : bodies(sc)) {
                if (body != sc.player()) {
                    body.discard();
                }
            }
            if (sc.get(DIFFICULTY) instanceof Difficulty was) {
                sc.server().setDifficulty(was, true);
                sc.level().setDayTime(sc.<Long>get(TIME));
            }
        });
        EsUiTest.restorePlayerOnTeardown(s);
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.untilEntitiesTick(s, 8);
        s.server("bodies of four sizes and the player's", sc -> {
            sc.put(DIFFICULTY, sc.level().getDifficulty());
            sc.put(TIME, sc.level().getDayTime());
            sc.server().setDifficulty(Difficulty.NORMAL, true);
            sc.level().setDayTime(5000);
            var player = sc.player();
            player.connection.teleport(player.getX(), player.getY(), player.getZ(), 180f, 10f);
            command(sc, "es mount @s " + ESMount.BODY + " " + PlayerPrefab.ID_STRING);
            Vec3 at = player.position();
            List<Integer> bodies = new ArrayList<>();
            bodies.add(stand(sc, EntityType.HUSK, at.add(-2.2, 0, -1.2), 25));
            bodies.add(stand(sc, EntityType.SPIDER, at.add(2.8, 0, -1.2), -35));
            bodies.add(stand(sc, EntityType.RAVAGER, at.add(-0.4, 0, -5), 60));
            bodies.add(stand(sc, EntityType.GHAST, at.add(6, 3, -11), 20));
            bodies.add(player.getId());
            sc.put(BODIES, bodies);
        });
        s.timeoutMs(20_000)
                .waitUntil(
                        "they are here",
                        ctx -> bodies(ctx).stream().noneMatch(body -> body == null)
                                && AbilitySystems.of(ctx.mc().player) != null);
        s.step("seen from behind", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));
        s.settleMs(1_500);

        on(s, StandardEffects.ROOT, EsGameplayTags.CUE_ROOTED, "Links", 20);
        s.waitMs(1_000);
        s.server("given again", sc -> bodies(sc).forEach(body -> apply(body, StandardEffects.ROOT)));
        s.waitMs(500);
        onceOnEach(s, EsGameplayTags.CUE_ROOTED);
        s.check("⭐ chained to the ground, by links on the body and up to each stake", ctx -> bodies(ctx).stream()
                .allMatch(body -> isChained(ctx, body)));
        s.check(
                "⭐ stakes and links as large as each body has them",
                ctx -> isSized(ctx, EsGameplayTags.CUE_ROOTED, "Stakes")
                        && isSized(ctx, EsGameplayTags.CUE_ROOTED, "Links"));
        s.screenshot("rooted");
        s.step("looked away from", ctx -> ctx.mc().player.setYRot(0f));
        s.timeoutMs(5_000)
                .waitUntil(
                        "⭐ out of view there are none, and none fall",
                        ctx -> particles(inTheAir(ctx), EsGameplayTags.CUE_ROOTED, "Links") == 0
                                && particles(inTheAir(ctx), EsGameplayTags.CUE_ROOTED, "Stakes") == 0);
        // long enough for what was drawn of it to be out of date
        s.waitMs(1_500);
        s.step("and looked at again", ctx -> ctx.mc().player.setYRot(180f));
        s.timeoutMs(5_000).waitUntil("⭐ chained as before", ctx -> isChained(ctx, inTheAir(ctx)));
        s.waitMs(500);
        s.check("⭐ as large as before", ctx -> isSized(ctx, EsGameplayTags.CUE_ROOTED, "Stakes"));
        onlyOnWhatIsSeen(s, EsGameplayTags.CUE_ROOTED, "Links");
        off(s, StandardEffects.ROOT, EsGameplayTags.CUE_ROOTED, "Links");
        noneIsKept(s);

        on(s, StandardEffects.SILENCE, EsGameplayTags.CUE_SILENCED, "Runes", 5);
        s.waitMs(400);
        onceOnEach(s, EsGameplayTags.CUE_SILENCED);
        s.check("⭐ runes all round each, off it, and at its middle", ctx -> bodies(ctx).stream()
                .allMatch(body -> isRinged(ctx, body, EsGameplayTags.CUE_SILENCED, "Runes", 0.45, 0.75)));
        s.screenshot("silenced");
        onlyOnWhatIsSeen(s, EsGameplayTags.CUE_SILENCED, "Runes");
        off(s, StandardEffects.SILENCE, EsGameplayTags.CUE_SILENCED, "Runes");

        on(s, StandardEffects.DISARM, EsGameplayTags.CUE_DISARMED, "Hilt", 4);
        onceOnEach(s, EsGameplayTags.CUE_DISARMED);
        s.timeoutMs(5_000).waitUntil("⭐ whole swords all round each, off it", ctx -> bodies(ctx).stream()
                .allMatch(body ->
                        areWhole(ctx, body) && isRinged(ctx, body, EsGameplayTags.CUE_DISARMED, "Hilt", 0.1, 0.55)));
        s.screenshot("disarmed");
        s.step("nothing seen yet", ctx -> {
            ctx.put(HIGHEST, new HashMap<Integer, Double>());
            ctx.put(LOWEST, new HashMap<Integer, Double>());
        });
        s.timeoutMs(5_000).waitUntil("⭐ then cut in two, and fallen to its feet", ctx -> bodies(ctx).stream()
                .allMatch(body -> haveFallen(ctx, body)));
        onlyOnWhatIsSeen(s, EsGameplayTags.CUE_DISARMED, "Hilt");
        off(s, StandardEffects.DISARM, EsGameplayTags.CUE_DISARMED, "Hilt");

        on(s, StandardEffects.GUARD_BROKEN, EsGameplayTags.CUE_GUARD_BROKEN, "Shards", 4);
        s.screenshot("guard_shattering");
        s.timeoutMs(5_000).waitUntil("⭐ then the halves of a shield over each", ctx -> bodies(ctx).stream()
                .allMatch(body -> isUnderShield(ctx, body)));
        s.server("stunned as well", sc -> bodies(sc).forEach(body -> apply(body, StandardEffects.STUN)));
        s.waitMs(1_200);
        s.screenshot("guard_broken_and_stunned");
        s.server("not stunned", sc -> command(sc, "es effect remove @e \"" + StandardEffects.STUN + "\""));
        off(s, StandardEffects.GUARD_BROKEN, EsGameplayTags.CUE_GUARD_BROKEN, "Left");
        on(s, StandardEffects.POISE_BROKEN, EsGameplayTags.CUE_POISE_BROKEN, "Shards", 4);
        off(s, StandardEffects.POISE_BROKEN, EsGameplayTags.CUE_POISE_BROKEN, null);

        s.step("nothing seen yet", ctx -> ctx.put(HIGHEST, new HashMap<Integer, Double>()));
        on(s, StandardEffects.HEALING, EsGameplayTags.CUE_HEALED, "Strands", 6);
        s.timeoutMs(5_000).waitUntil("⭐ light winds up each to its top", ctx -> bodies(ctx).stream()
                .allMatch(body -> hasReachedTheTop(ctx, body)));
        s.screenshot("healed");
        s.timeoutMs(5_000).waitUntil("⭐ and is gone by itself", ctx -> bodies(ctx).stream()
                .allMatch(body -> playing(body, EsGameplayTags.CUE_HEALED).isEmpty()));
        noneIsKept(s);

        s.step("nothing seen yet", ctx -> {
            ctx.put(HIGHEST, new HashMap<Integer, Double>());
            ctx.put(LOWEST, new HashMap<Integer, Double>());
            ctx.put(ABOVE, new HashMap<Integer, Double>());
        });
        on(s, StandardEffects.CLEANSE, EsGameplayTags.CUE_CLEANSED, "Water", 8);
        // all of them looked at each time, which allMatch would not do
        s.timeoutMs(5_000).waitUntil("⭐ water goes down each from its top to its feet", ctx -> !bodies(ctx).stream()
                .map(body -> isWashed(ctx, body))
                .toList()
                .contains(false));
        s.check("⭐ and leaves no dirt above it", ctx -> {
            Map<Integer, Double> above = ctx.get(ABOVE);
            ctx.log("dirt over the water, by body: " + above);
            // dirt was seen on each, right under the water
            return above.size() == bodies(ctx).size()
                    && above.values().stream().allMatch(over -> over > -0.3 && over < 0.15);
        });
        s.timeoutMs(5_000).waitUntil("⭐ and is gone by itself", ctx -> bodies(ctx).stream()
                .allMatch(body -> playing(body, EsGameplayTags.CUE_CLEANSED).isEmpty()));
        noneIsKept(s);
    }

    private static void noneIsKept(ScenarioBuilder s) {
        s.timeoutMs(5_000).waitUntil("no surface is kept", ctx -> {
            ctx.log(BodySurfaces.count() + " kept");
            return BodySurfaces.count() == 0;
        });
    }

    private static Entity inTheAir(TestContext ctx) {
        return bodies(ctx).get(3);
    }

    /** Whether what stays in the level round each is as many times as large as on the first as that body has it. */
    private static boolean isSized(TestContext ctx, GameplayTag cue, String name) {
        double own = 0;
        double largest = 0;
        boolean all = true;
        for (Entity body : bodies(ctx)) {
            ParticleEmitter emitter = emitter(body, cue, name);
            double times = emitter.getEffectiveEmitterScale().x;
            List<Double> sizes = tiles(emitter).stream()
                    .map(particle -> particle.getRealSize(1f).x / times)
                    .distinct()
                    .toList();
            for (double size : sizes) {
                own = own == 0 ? size : own;
                all &= Math.abs(size - own) < 0.06 * own;
            }
            largest = Math.max(largest, times);
            ctx.log(name(body) + ": " + tiles(emitter).size() + " " + name + ", " + times + " times " + sizes);
        }
        return all && own > 0 && largest > 1.5;
    }

    private static void on(ScenarioBuilder s, String effect, GameplayTag cue, String emitter, int least) {
        s.server(effect + " on all of them", sc -> bodies(sc).forEach(body -> apply(body, effect)));
        s.timeoutMs(10_000).waitUntil("⭐ " + cue.name() + " plays on each", ctx -> bodies(ctx).stream()
                .allMatch(body -> particles(body, cue, emitter) >= least));
    }

    private static void onceOnEach(ScenarioBuilder s, GameplayTag cue) {
        s.check("once on each", ctx -> bodies(ctx).stream()
                .allMatch(body -> playing(body, cue).size() == 1));
    }

    private static void onlyOnWhatIsSeen(ScenarioBuilder s, GameplayTag cue, String emitter) {
        s.server("one of them invisible", sc -> bodies(sc).getFirst().setInvisible(true));
        s.step("and out of the player's own eyes", ctx -> ctx.mc().options.setCameraType(CameraType.FIRST_PERSON));
        s.timeoutMs(5_000).waitUntil("⭐ not on the invisible one nor on one's own", ctx -> bodies(ctx).stream()
                .allMatch(body -> emitter(body, cue, emitter).isVisible()
                        == (body != bodies(ctx).getFirst() && body != ctx.mc().player)));
        s.server("seen again", sc -> bodies(sc).getFirst().setInvisible(false));
        s.step("from behind again", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));
        s.timeoutMs(5_000).waitUntil("⭐ on each", ctx -> bodies(ctx).stream()
                .allMatch(body -> emitter(body, cue, emitter).isVisible() && particles(body, cue, emitter) > 0));
    }

    private static void off(ScenarioBuilder s, String effect, GameplayTag cue, String emitter) {
        if (emitter != null) {
            s.step(
                    "what is in the air",
                    ctx -> ctx.put(
                            IN_THE_AIR,
                            bodies(ctx).stream()
                                    .map(body -> emitter(body, cue, emitter))
                                    .toList()));
        }
        s.server("taken off", sc -> command(sc, "es effect remove @e \"" + effect + "\""));
        s.timeoutMs(5_000).waitUntil("⭐ off each", ctx -> bodies(ctx).stream()
                .allMatch(body -> playing(body, cue).isEmpty()));
        if (emitter != null) {
            s.timeoutMs(5_000)
                    .waitUntil(
                            "⭐ and what was in the air is gone",
                            ctx -> ctx.<List<ParticleEmitter>>get(IN_THE_AIR).stream()
                                    .allMatch(each -> each.getParticleAmount() == 0));
        }
    }

    private static List<Vector3d> places(Entity body, GameplayTag cue, String emitter) {
        List<Vector3d> places = new ArrayList<>();
        for (TileParticle particle : tiles(emitter(body, cue, emitter))) {
            places.add(particle.getWorldPosition(1f, new Vector3d()));
        }
        return places;
    }

    private static boolean isChained(TestContext ctx, Entity body) {
        List<Vector3d> links = places(body, EsGameplayTags.CUE_ROOTED, "Links");
        List<Vector3d> stakes = places(body, EsGameplayTags.CUE_ROOTED, "Stakes");
        double ground = ctx.mc().player.getY();
        double off = stakes.stream()
                .mapToDouble(stake -> Math.abs(stake.y - ground))
                .max()
                .orElse(99);
        double apart = stakes.stream()
                .mapToDouble(stake ->
                        links.stream().mapToDouble(stake::distance).min().orElse(99))
                .max()
                .orElse(99);
        // a ghast's tentacles go further down than its box
        AABB box = body.getBoundingBox().inflate(0.4 + body.getBbWidth() * 0.1).expandTowards(0, -2, 0);
        long on = links.stream()
                .filter(link -> box.contains(link.x, link.y, link.z) && link.y > ground + 0.2)
                .count();
        ctx.log(name(body) + ": " + stakes.size() + " stakes, at most " + off + " off the ground and " + apart
                + " from a link; " + links.size() + " links, " + on + " on it");
        return stakes.size() >= 4 && off < 0.06 && apart < 0.35 && on >= 8;
    }

    /** @param from how high up a body all of them are, at the least; {@code to} at the most */
    private static boolean isRinged(
            TestContext ctx, Entity body, GameplayTag cue, String emitter, double from, double to) {
        List<Vector3d> runes = places(body, cue, emitter);
        boolean[] sides = new boolean[4];
        double nearest = 99;
        double low = 99;
        double high = -99;
        for (Vector3d rune : runes) {
            double x = rune.x - body.getX();
            double z = rune.z - body.getZ();
            sides[(x > 0 ? 1 : 0) + (z > 0 ? 2 : 0)] = true;
            nearest = Math.min(nearest, Math.sqrt(x * x + z * z));
            low = Math.min(low, (rune.y - body.getY()) / body.getBbHeight());
            high = Math.max(high, (rune.y - body.getY()) / body.getBbHeight());
        }
        ctx.log(name(body) + ": " + runes.size() + " " + emitter + ", the nearest " + nearest + " from its middle, "
                + low + " to " + high + " up it");
        // a ghast's middle is lower than its box's, by its tentacles
        boolean middle = high < to && low > (body == inTheAir(ctx) ? from - 0.35 : from);
        return sides[0] && sides[1] && sides[2] && sides[3] && nearest > 0.35 && middle;
    }

    /** Whether each blade is where its hilt is. */
    private static boolean areWhole(TestContext ctx, Entity body) {
        List<Vector3d> blades = places(body, EsGameplayTags.CUE_DISARMED, "Blade");
        List<Vector3d> hilts = places(body, EsGameplayTags.CUE_DISARMED, "Hilt");
        double apart = hilts.stream()
                .mapToDouble(hilt ->
                        blades.stream().mapToDouble(hilt::distance).min().orElse(99))
                .max()
                .orElse(99);
        ctx.log(name(body) + ": " + hilts.size() + " hilts, " + blades.size() + " blades, at most " + apart + " apart");
        return hilts.size() == blades.size() && apart < 0.01;
    }

    private static boolean haveFallen(TestContext ctx, Entity body) {
        Map<Integer, Double> whole = ctx.get(HIGHEST);
        Map<Integer, Double> cut = ctx.get(LOWEST);
        List<Vector3d> blades = places(body, EsGameplayTags.CUE_DISARMED, "Blade");
        for (Vector3d hilt : places(body, EsGameplayTags.CUE_DISARMED, "Hilt")) {
            double up = (hilt.y - body.getY()) / body.getBbHeight();
            if (blades.stream().mapToDouble(hilt::distance).min().orElse(0) > 0.03) {
                cut.merge(body.getId(), up, Math::min);
            } else {
                whole.merge(body.getId(), up, Math::max);
            }
        }
        Double from = whole.get(body.getId());
        Double to = cut.get(body.getId());
        ctx.log(name(body) + ": hilts from " + from + " up it, to " + to + " cut off");
        return from != null && to != null && from - to > 0.2;
    }

    private static boolean isWashed(TestContext ctx, Entity body) {
        Map<Integer, Double> highest = ctx.get(HIGHEST);
        Map<Integer, Double> lowest = ctx.get(LOWEST);
        if (!playing(body, EsGameplayTags.CUE_CLEANSED).isEmpty()) {
            List<Vector3d> ring = places(body, EsGameplayTags.CUE_CLEANSED, "Water");
            if (!ring.isEmpty()) {
                double water = (ring.stream().mapToDouble(each -> each.y).min().orElseThrow() - body.getY())
                        / body.getBbHeight();
                if (highest.merge(body.getId(), water, Math::max) > 0.8) {
                    lowest.merge(body.getId(), water, Math::min);
                }
                for (Vector3d dirt : places(body, EsGameplayTags.CUE_CLEANSED, "Dirt")) {
                    double over = (dirt.y - body.getY()) / body.getBbHeight() - water;
                    ctx.<Map<Integer, Double>>get(ABOVE).merge(body.getId(), over, Math::max);
                }
            }
        }
        double top = highest.getOrDefault(body.getId(), 0.0);
        double feet = lowest.getOrDefault(body.getId(), 1.0);
        ctx.log(name(body) + ": water from " + top + " to " + feet + " up it so far");
        return top > 0.8 && feet < 0.15;
    }

    private static boolean isUnderShield(TestContext ctx, Entity body) {
        for (String half : List.of("Left", "Right")) {
            if (particles(body, EsGameplayTags.CUE_GUARD_BROKEN, half) != 1) {
                return false;
            }
        }
        double above = emitter(body, EsGameplayTags.CUE_GUARD_BROKEN, "Left").getWorldPosition(new Vector3d()).y
                - body.getBoundingBox().maxY;
        ctx.log(name(body) + ": a shield " + above + " over it");
        return above > 0 && above < 2.5;
    }

    private static boolean hasReachedTheTop(TestContext ctx, Entity body) {
        Map<Integer, Double> highest = ctx.get(HIGHEST);
        if (!playing(body, EsGameplayTags.CUE_HEALED).isEmpty()) {
            for (Vector3d light : places(body, EsGameplayTags.CUE_HEALED, "Strands")) {
                highest.merge(body.getId(), (light.y - body.getY()) / body.getBbHeight(), Math::max);
            }
        }
        double up = highest.getOrDefault(body.getId(), 0.0);
        ctx.log(name(body) + ": light " + up + " up it so far");
        return up > 0.8;
    }

    private static String name(Entity body) {
        return body.getType().getDescriptionId();
    }

    private static List<Entity> bodies(TestContext ctx) {
        List<Entity> bodies = new ArrayList<>();
        ctx.<List<Integer>>get(BODIES).forEach(id -> bodies.add(ctx.mc().level.getEntity(id)));
        return bodies;
    }

    private static List<Entity> bodies(ServerContext sc) {
        List<Entity> bodies = new ArrayList<>();
        List<Integer> ids = sc.get(BODIES);
        if (ids != null) {
            ids.stream().map(sc.level()::getEntity).filter(body -> body != null).forEach(bodies::add);
        }
        return bodies;
    }
}
