package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.fx.LivePhotonFx;
import com.lowdragmc.entitystudio.client.fx.PhotonFxInstance;
import com.lowdragmc.entitystudio.client.fx.surface.BodySurfaces;
import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.StandardEffects;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyCopies;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyTarget;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleEmitter;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.CameraType;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

/**
 * What the standard burning, poison and stun look like, played by the cues that ship: on Minecraft's own bodies of four
 * sizes, which have no ability system, and on the player's prefab, which has one. Each is there while its effect is on
 * the body and drained soon after; the stun's ring is over the top of each, larger over a wider one.
 */
@LDLRegisterClient(
        name = "es_status_cues",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class StatusCuesScenario implements UIScenario {

    private static final String BODIES = "es.status.bodies";
    private static final String IN_THE_AIR = "es.status.in_the_air";
    private static final String DIFFICULTY = "es.status.difficulty";
    private static final String TIME = "es.status.time";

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
            bodies.add(stand(sc, EntityType.HUSK, at.add(-1.7, 0, -0.9), 25));
            bodies.add(stand(sc, EntityType.SPIDER, at.add(2.1, 0, -0.9), -35));
            bodies.add(stand(sc, EntityType.IRON_GOLEM, at.add(0.3, 0, -3.4), 12));
            bodies.add(stand(sc, EntityType.GHAST, at.add(5, 0.5, -11), 20));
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

        look(s, StandardEffects.BURNING, EsGameplayTags.CUE_BURNING, "Flames");
        look(s, StandardEffects.POISON, EsGameplayTags.CUE_POISONED, "Mist");
        look(s, StandardEffects.STUN, EsGameplayTags.CUE_STUNNED, "Motes");
        s.check("no surface is kept", ctx -> BodySurfaces.count() == 0);
    }

    private static void look(ScenarioBuilder s, String effect, GameplayTag cue, String emitter) {
        s.server(effect + " on all of them", sc -> bodies(sc).forEach(body -> apply(body, effect)));
        s.timeoutMs(10_000)
                .waitUntil(
                        "⭐ " + cue.name() + " plays on each, given off by its " + emitter,
                        ctx -> bodies(ctx).stream().allMatch(body -> particles(body, cue, emitter) >= 3));
        s.waitMs(1_800);
        s.check("once on each", ctx -> bodies(ctx).stream()
                .allMatch(body -> playing(body, cue).size() == 1));
        if (cue == EsGameplayTags.CUE_STUNNED) {
            s.check("⭐ over the top of each, larger over a wider one", StatusCuesScenario::overEach);
        }
        s.screenshot(cue.name());
        if (cue == EsGameplayTags.CUE_STUNNED) {
            onlyOverWhatIsSeen(s);
        }
        s.step(
                "what is in the air",
                ctx -> ctx.put(
                        IN_THE_AIR,
                        bodies(ctx).stream()
                                .map(body -> emitter(body, cue, emitter))
                                .toList()));
        s.server("taken off", sc -> command(sc, "es effect remove @e \"" + effect + "\""));
        s.timeoutMs(5_000).waitUntil("⭐ off each", ctx -> bodies(ctx).stream()
                .allMatch(body -> playing(body, cue).isEmpty()));
        s.timeoutMs(5_000)
                .waitUntil(
                        "⭐ and what was in the air is gone", ctx -> ctx.<List<ParticleEmitter>>get(IN_THE_AIR).stream()
                                .allMatch(each -> each.getParticleAmount() == 0));
    }

    private static void onlyOverWhatIsSeen(ScenarioBuilder s) {
        s.server("one of them invisible", sc -> bodies(sc).getFirst().setInvisible(true));
        s.step("and out of the player's own eyes", ctx -> ctx.mc().options.setCameraType(CameraType.FIRST_PERSON));
        s.timeoutMs(5_000)
                .waitUntil(
                        "⭐ no ring over the invisible one nor over one's own, one over each other",
                        ctx -> bodies(ctx).stream()
                                .allMatch(body -> ringShows(body)
                                        == (body != bodies(ctx).getFirst() && body != ctx.mc().player)));
        s.server("seen again", sc -> bodies(sc).getFirst().setInvisible(false));
        s.step("from behind again", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));
        s.timeoutMs(5_000)
                .waitUntil("⭐ one over each", ctx -> bodies(ctx).stream().allMatch(StatusCuesScenario::ringShows));
    }

    private static boolean ringShows(Entity body) {
        return emitter(body, EsGameplayTags.CUE_STUNNED, "Motes").isVisible();
    }

    private static boolean overEach(TestContext ctx) {
        float smaller = 0f;
        List<Entity> bodies = new ArrayList<>(bodies(ctx));
        bodies.sort((a, b) -> Float.compare(a.getBbWidth(), b.getBbWidth()));
        for (Entity body : bodies) {
            ParticleEmitter ring = emitter(body, EsGameplayTags.CUE_STUNNED, "Motes");
            Vector3d at = ring.getWorldPosition(new Vector3d());
            float size = ring.transform().scale().x;
            double above = at.y - body.getBoundingBox().maxY;
            ctx.log(body.getType().getDescriptionId() + ", " + body.getBbWidth() + " wide: " + above + " above it, "
                    + size + " in size");
            // a bar stands half a block over a body's top
            boolean highEnough = above > 0.05 && seenFromTheGround(body, above, size);
            if (!highEnough || (body.getBbWidth() < 2f && above > 0.45) || above > 2 || size < smaller) {
                return false;
            }
            if (Math.abs(at.x - body.getX()) > 0.1) {
                return false;
            }
            smaller = size;
        }
        return smaller > 1.4f;
    }

    /** Whether an eye by the body's feet, eight blocks from its middle, sees the ring past the near edge of its top. */
    private static boolean seenFromTheGround(Entity body, double above, float size) {
        double top = body.getBbHeight() - 1.62;
        return (top + above) / (8 - 0.45 * size) > top / (8 - body.getBbWidth() / 2);
    }

    private static int particles(Entity body, GameplayTag cue, String emitter) {
        return playing(body, cue).isEmpty() ? 0 : emitter(body, cue, emitter).getParticleAmount();
    }

    private static ParticleEmitter emitter(Entity body, GameplayTag cue, String name) {
        return (ParticleEmitter) playing(body, cue).getFirst().object(name);
    }

    private static List<PhotonFxInstance> playing(Entity body, GameplayTag cue) {
        PrefabInstance tree = treeOf(body);
        LivePhotonFx live = tree == null ? null : LivePhotonFx.existing(tree);
        return live == null ? List.of() : live.ofTag(cue.name());
    }

    @Nullable
    private static PrefabInstance treeOf(Entity body) {
        PrefabInstance own = ESEntityRuntime.bodyTree(body);
        if (own != null) {
            return own;
        }
        ESObject stage = PlainBodyCopies.stageOf(body);
        return stage == null ? null : stage.tree();
    }

    /** For as long as it takes to look, and with no damage: a flash of red would hide it. */
    private static void apply(Entity body, String effect) {
        EffectDef def = GameplayEffects.def(effect);
        EffectSpec spec = new EffectSpec(def, 1, EffectContext.NONE, null)
                .setByCaller(EsGameplayTags.DATA_DURATION, 120f)
                .setByCaller(EsGameplayTags.DATA_DAMAGE, 0f);
        AbilitySystemComponent system = AbilitySystems.of(body);
        boolean landed =
                system == null ? PlainBodyTarget.applyTo(body, null, spec, 0) : system.applyEffect(spec, 0) > 0;
        if (!landed) {
            throw new IllegalStateException(effect + " did not land on " + body);
        }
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

    private static int stand(ServerContext sc, EntityType<? extends Mob> type, Vec3 at, float yaw) {
        Mob mob = type.create(sc.level());
        mob.moveTo(at.x, at.y, at.z, yaw, 0f);
        mob.setYBodyRot(yaw);
        mob.setYHeadRot(yaw);
        mob.setNoAi(true);
        mob.setSilent(true);
        mob.setPersistenceRequired();
        sc.level().addFreshEntity(mob);
        return mob.getId();
    }

    private static void command(ServerContext sc, String command) {
        var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
        sc.server().getCommands().performPrefixedCommand(source, command);
    }
}
