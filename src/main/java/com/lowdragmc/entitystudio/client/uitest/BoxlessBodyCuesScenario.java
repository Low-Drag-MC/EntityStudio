package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.ESClientConfig;
import com.lowdragmc.entitystudio.client.bars.WorldBars;
import com.lowdragmc.entitystudio.client.fx.LivePhotonFx;
import com.lowdragmc.entitystudio.client.fx.PhotonFxInstance;
import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.StandardEffects;
import com.lowdragmc.entitystudio.runtime.combat.WorldBarsComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent;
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
import com.lowdragmc.photon.client.gameobject.particle.TileParticle;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * A body nothing moves has no hit box: a turret, a crystal. Burning, a stun's ring and its bars are on what it draws, a
 * block three wide and two high here, and not in a point at its feet.
 */
@LDLRegisterClient(
        name = "es_boxless_body_cues",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class BoxlessBodyCuesScenario implements UIScenario {

    private static final String BODY = "es.boxless.body";
    private static final String PREFAB = "es.boxless.prefab";
    private static final String BARS = "es.boxless.bars";
    private static final String HIDDEN = "es.boxless.gui_hidden";

    private static final float WIDE = 3f;
    private static final float HIGH = 2f;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "gameplay", "cue", "fx")
                .guiScale(2)
                .scenarioTimeoutMs(90_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardown("the prefab gone, the bars as they were", ctx -> {
            EsFixtures.deletePrefab(ctx, ctx.get(PREFAB));
            if (ctx.get(BARS) instanceof ESClientConfig.WorldBarsMode was) {
                ESClientConfig.setWorldBars(was);
                ctx.mc().options.hideGui = ctx.get(HIDDEN);
            }
        });
        s.teardownServer("the body gone", sc -> {
            if (body(sc) != null) {
                body(sc).discard();
            }
        });
        EsUiTest.restorePlayerOnTeardown(s);
        EsUiTest.untilEntitiesTick(s, 8);
        s.step("a prefab that is one large block, with an ability system and bars", ctx -> {
            ESObject root = new ESObject("Boxless");
            root.addComponent(new AbilitySystemComponent());
            root.addComponent(new WorldBarsComponent());
            ESObject block = new ESObject("Block");
            block.transform().localPosition(0f, HIGH / 2f, 0f);
            block.transform().localScale(WIDE, HIGH, WIDE);
            block.addComponent(new BlockRendererComponent()).setBlockState(Blocks.STONE.defaultBlockState());
            root.addChild(block);
            ctx.put(PREFAB, EsFixtures.writePrefab("BoxlessBody", root));
            ctx.put(BARS, ESClientConfig.worldBars());
            ctx.put(HIDDEN, ctx.mc().options.hideGui);
            ESClientConfig.setWorldBars(ESClientConfig.WorldBarsMode.ALWAYS);
            ctx.mc().options.hideGui = false;
        });
        s.server("a body of it", sc -> {
            var player = sc.player();
            player.connection.teleport(player.getX(), player.getY(), player.getZ(), 180f, 5f);
            StudioEntity body = new StudioEntity(ESEntities.STUDIO_ENTITY.get(), sc.level());
            body.moveTo(player.getX(), player.getY(), player.getZ() - 7, 30f, 0f);
            body.setNoGravity(true);
            sc.level().addFreshEntity(body);
            sc.put(BODY, body.getId());
            command(
                    sc,
                    "es mount " + body.getStringUUID() + " " + ESMount.BODY + " " + sc.<ResourceLocation>get(PREFAB));
        });
        s.timeoutMs(20_000).waitUntil("it is here", ctx -> body(ctx) != null && AbilitySystems.of(body(ctx)) != null);
        s.check("it has no box", ctx -> !body(ctx).hasBox());
        s.server("burning and stunned", sc -> {
            for (String effect : List.of(StandardEffects.BURNING, StandardEffects.STUN)) {
                EffectSpec spec = new EffectSpec(GameplayEffects.def(effect), 1, EffectContext.NONE, null)
                        .setByCaller(EsGameplayTags.DATA_DURATION, 120f)
                        .setByCaller(EsGameplayTags.DATA_DAMAGE, 0f);
                sc.check(effect + " lands", AbilitySystems.of(body(sc)).applyEffect(spec, 0) > 0);
            }
        });
        s.timeoutMs(10_000)
                .waitUntil(
                        "⭐ it is in flames, a ring with it",
                        ctx -> emitter(ctx, EsGameplayTags.CUE_BURNING.name(), "Flames") != null
                                && emitter(ctx, EsGameplayTags.CUE_BURNING.name(), "Flames")
                                                .getParticleAmount()
                                        > 10
                                && emitter(ctx, EsGameplayTags.CUE_STUNNED.name(), "Motes") != null);
        s.waitMs(500);
        s.check("⭐ the flames all over it", ctx -> {
            // turned with it: the box round it as it stands reaches a block further out at its corners
            Vec3 at = body(ctx).position();
            Matrix4f toBody = ESEntityRuntime.bodyTree(body(ctx))
                    .hostToWorld(new Matrix4f(), 1f, at.x, at.y, at.z)
                    .invert();
            List<Vector3f> flames =
                    emitter(ctx, EsGameplayTags.CUE_BURNING.name(), "Flames").getParticles().values().stream()
                            .flatMap(queue -> queue.stream())
                            .filter(TileParticle.class::isInstance)
                            .map(each -> ((TileParticle) each)
                                    .getWorldPosition(1f, new Vector3d())
                                    .sub(at.x, at.y, at.z))
                            .map(each -> toBody.transformPosition(each.get(new Vector3f())))
                            .toList();
            long low = flames.stream().filter(each -> each.y < HIGH / 2).count();
            double furthest = flames.stream()
                    .mapToDouble(each -> Math.max(Math.abs(each.x), Math.abs(each.z)))
                    .max()
                    .orElse(0);
            long inside = flames.stream()
                    .filter(each -> Math.max(Math.abs(each.x), Math.abs(each.z)) < 1 && each.y < HIGH - 0.2f)
                    .count();
            ctx.log(flames.size() + " flames, " + low + " on its lower half, " + inside + " inside it, " + furthest
                    + " from its middle at most");
            return low > 0 && low < flames.size() && inside == 0 && furthest < WIDE / 2 + 0.4;
        });
        s.check("⭐ the ring over its top, larger than over a player", ctx -> {
            ParticleEmitter ring = emitter(ctx, EsGameplayTags.CUE_STUNNED.name(), "Motes");
            double above = ring.getWorldPosition(new Vector3d()).y - body(ctx).getY() - HIGH;
            float size = ring.transform().scale().x;
            ctx.log(above + " above it, " + size + " in size");
            return above > 0.05 && above < 1.5 && size > 1.5f;
        });
        s.check("⭐ its bars as wide as it is", ctx -> {
            float width = WorldBars.drawnWidth(body(ctx));
            ctx.log(width + " wide");
            return width > 70f;
        });
        s.screenshot("boxless_body");
    }

    @Nullable
    private static ParticleEmitter emitter(TestContext ctx, String cue, String name) {
        PrefabInstance tree = ESEntityRuntime.bodyTree(body(ctx));
        LivePhotonFx live = tree == null ? null : LivePhotonFx.existing(tree);
        List<PhotonFxInstance> playing = live == null ? List.of() : live.ofTag(cue);
        return playing.isEmpty() ? null : (ParticleEmitter) playing.getFirst().object(name);
    }

    @Nullable
    private static StudioEntity body(TestContext ctx) {
        return (StudioEntity) ctx.mc().level.getEntity(ctx.<Integer>get(BODY));
    }

    @Nullable
    private static StudioEntity body(ServerContext sc) {
        Integer id = sc.get(BODY);
        return id == null ? null : (StudioEntity) sc.level().getEntity(id);
    }

    private static void command(ServerContext sc, String command) {
        var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
        sc.server().getCommands().performPrefixedCommand(source, command);
    }
}
