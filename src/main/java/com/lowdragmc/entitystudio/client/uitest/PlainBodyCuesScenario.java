package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.fx.LivePhotonFx;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectCue;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectQuery;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.Executions;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.combat.BodyTags;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyCopies;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyEffects;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyTarget;
import com.lowdragmc.entitystudio.runtime.cue.CueParticle;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueManager;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotifyDef;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Cues and tags of a body with no ability system, on a real client (doc 87 §26): a vanilla pig. Its looping cue plays on
 * a tree made for it, goes where the pig goes, stays on until the last of two effects playing it comes off, and moves to
 * the prefab the pig is drawn as and back; an instant effect's cue plays out; and nothing is left once it is over — the
 * tree, the copy — nor on a pig that dies.
 */
@LDLRegisterClient(
        name = "es_plain_body_cues",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class PlainBodyCuesScenario implements UIScenario {

    private static final String PIG = "es.plain_body.pig";
    private static final String MADE = "es.plain_body.made";

    private static final GameplayTag LOOP = GameplayTag.of("gameplaycue.pbc.loop");
    private static final GameplayTag BURST = GameplayTag.of("gameplaycue.pbc.burst");
    private static final GameplayTag STATE = GameplayTag.of("state.pbc.cursed");
    private static final String FX = "photon:test";

    private static EffectDef curse(String id) {
        return GameplayEffects.register(EffectDef.builder(id)
                .lasting(600f)
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(STATE)))
                .cue(EffectCue.of(GameplayTagContainer.of(LOOP)))
                .build());
    }

    private static EffectDef strike() {
        Executions.register("estest:pbc_strike", (context, output) -> {});
        return GameplayEffects.register(EffectDef.builder("estest:pbc_strike")
                .execution("estest:pbc_strike")
                .requireModifierSuccessToTriggerCues(false)
                .cue(EffectCue.of(GameplayTagContainer.of(BURST)))
                .build());
    }

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "gameplay", "cue")
                .scenarioTimeoutMs(90_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.step("the cues' notifies", ctx -> {
            GameplayCueManager.register(
                    LOOP, GameplayCueNotifyDef.looping(LOOP, List.of(CueParticle.of(FX, "", true))));
            GameplayCueManager.register(
                    BURST, GameplayCueNotifyDef.burst(BURST, List.of(CueParticle.of(FX, "", false))));
        });
        EsUiTest.untilEntitiesTick(s, 8);
        spawn(s);
        s.check("nothing known of it", ctx -> PlainBodyCopies.count(ctx.mc().level) == 0 && stage(ctx) == null);

        apply(s, "cursed", "estest:pbc_one");
        s.timeoutMs(5_000).waitUntil("⭐ its loop plays here", ctx -> running(ctx) == 1 && live(ctx) == 1);
        s.check(
                "⭐ and the tag is held here",
                ctx -> BodyTags.has(pig(ctx), STATE) && BodyTags.of(pig(ctx)).hasTagExact(LOOP));
        s.check("on a tree made for it, on the pig", ctx -> {
            PrefabInstance tree = stage(ctx).tree();
            ctx.put(MADE, tree);
            return tree.host() == pig(ctx) && ESEntityRuntime.bodyTree(pig(ctx)) == null;
        });

        s.server("the pig three blocks up", sc -> {
            Pig pig = pig(sc);
            pig.setNoGravity(true);
            pig.teleportTo(pig.getX(), pig.getY() + 3, pig.getZ());
        });
        s.timeoutMs(5_000).waitUntil("⭐ the loop is where it is", ctx -> {
            Vector3f at = stage(ctx).levelMatrix(new Matrix4f(), 1f).getTranslation(new Vector3f());
            Entity pig = pig(ctx);
            return pig.getY() > ctx.mc().player.getY() + 2.5
                    && pig.position().distanceTo(new Vec3(at.x, at.y, at.z)) < 0.2;
        });

        apply(s, "cursed by a second effect", "estest:pbc_two");
        s.waitMs(300);
        s.check("one loop for both", ctx -> running(ctx) == 1 && live(ctx) == 1);
        cure(s, "estest:pbc_one");
        s.waitMs(300);
        s.check(
                "⭐ the first come off, it goes on: the same loop, the same tree",
                ctx -> running(ctx) == 1 && live(ctx) == 1 && stage(ctx).tree() == ctx.get(MADE));

        s.server(
                "drawn as a prefab with no ability system",
                sc -> mount(sc, "es mount %s body es:damage_numbers replace"));
        s.timeoutMs(5_000)
                .waitUntil(
                        "⭐ the loop moves to it",
                        ctx -> ESEntityRuntime.bodyTree(pig(ctx)) != null
                                && stage(ctx).tree() == ESEntityRuntime.bodyTree(pig(ctx))
                                && running(ctx) == 1
                                && live(ctx) == 1);
        s.timeoutMs(10_000).waitUntil("and what was made for it goes", ctx -> ctx.<PrefabInstance>get(MADE)
                .isDestroyed());
        s.server("drawn as itself again", sc -> mount(sc, "es unmount %s body"));
        s.timeoutMs(5_000)
                .waitUntil(
                        "⭐ and back",
                        ctx -> ESEntityRuntime.bodyTree(pig(ctx)) == null && running(ctx) == 1 && live(ctx) == 1);

        cure(s, "estest:pbc_two");
        s.timeoutMs(5_000).waitUntil("⭐ the last come off, it stops", ctx -> running(ctx) == 0);
        s.check("the tag gone", ctx -> BodyTags.of(pig(ctx)).isEmpty());
        s.timeoutMs(30_000).waitUntil("⭐ and nothing of it is kept", ctx -> PlainBodyCopies.count(ctx.mc().level) == 0);

        s.server("struck once", sc -> PlainBodyTarget.applyTo(pig(sc), null, EffectSpec.of(strike()), 0));
        s.timeoutMs(5_000).waitUntil("⭐ the burst plays", ctx -> live(ctx) == 1);
        s.check("nothing held", ctx -> BodyTags.of(pig(ctx)).isEmpty());

        apply(s, "cursed again", "estest:pbc_one");
        s.timeoutMs(5_000).waitUntil("on", ctx -> running(ctx) == 1);
        s.server("and killed", sc -> {
            pig(sc).kill();
            // a corpse goes after a second, which a client busy loading may not draw a frame of
            pig(sc).deathTime = -60;
        });
        s.timeoutMs(5_000)
                .waitUntil(
                        "⭐ dead, it lets go while the body lies there",
                        ctx -> pig(ctx) != null
                                && running(ctx) == 0
                                && BodyTags.of(pig(ctx)).isEmpty());

        spawn(s);
        apply(s, "another, cursed", "estest:pbc_one");
        s.timeoutMs(5_000).waitUntil("on", ctx -> running(ctx) == 1);
        s.step("its tree", ctx -> ctx.put(MADE, stage(ctx).tree()));
        s.server("and gone", sc -> pig(sc).discard());
        s.timeoutMs(5_000)
                .waitUntil(
                        "⭐ its copy and its tree go with it",
                        ctx -> PlainBodyCopies.count(ctx.mc().level) == 0
                                && ctx.<PrefabInstance>get(MADE).isDestroyed()
                                && LivePhotonFx.existing(ctx.get(MADE)) == null);

        s.teardown("the notifies off", ctx -> {
            GameplayCueManager.unregister(LOOP);
            GameplayCueManager.unregister(BURST);
        });
        s.teardownServer("the pig gone", sc -> {
            Integer id = sc.get(PIG);
            Entity pig = id == null ? null : sc.level().getEntity(id);
            if (pig != null) {
                pig.discard();
            }
        });
    }

    private static void spawn(ScenarioBuilder s) {
        s.server("a pig four blocks off", sc -> {
            Pig pig = EntityType.PIG.create(sc.level());
            Vec3 at = sc.player().position().add(0, 0, -4);
            pig.moveTo(at.x, at.y, at.z, 0f, 0f);
            pig.setNoAi(true);
            pig.setSilent(true);
            sc.level().addFreshEntity(pig);
            sc.put(PIG, pig.getId());
        });
        s.timeoutMs(10_000).waitUntil("the pig is here", ctx -> pig(ctx) != null);
    }

    private static void apply(ScenarioBuilder s, String what, String id) {
        s.server(what, sc -> {
            if (!PlainBodyTarget.applyTo(pig(sc), null, EffectSpec.of(curse(id)), 0)) {
                throw new IllegalStateException(id + " did not land");
            }
        });
    }

    private static void cure(ScenarioBuilder s, String id) {
        s.server("cured of " + id, sc -> PlainBodyEffects.of(pig(sc))
                .removeMatching(EffectQuery.ofDefinition(id), null));
    }

    private static void mount(ServerContext sc, String command) {
        var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
        sc.server().getCommands().performPrefixedCommand(source, command.formatted(pig(sc).getStringUUID()));
    }

    private static Pig pig(ServerContext sc) {
        return (Pig) sc.level().getEntity(sc.<Integer>get(PIG));
    }

    @Nullable
    private static Entity pig(TestContext ctx) {
        return ctx.mc().level.getEntity(ctx.<Integer>get(PIG));
    }

    @Nullable
    private static ESObject stage(TestContext ctx) {
        Entity pig = pig(ctx);
        return pig == null ? null : PlainBodyCopies.stageOf(pig);
    }

    /** Loops running on the pig. */
    private static int running(TestContext ctx) {
        return GameplayCueManager.runningOn(stage(ctx));
    }

    /** FX playing on the tree its cues play on. */
    private static int live(TestContext ctx) {
        ESObject stage = stage(ctx);
        LivePhotonFx fx = stage == null ? null : LivePhotonFx.existing(stage.tree());
        return fx == null ? 0 : fx.size();
    }
}
