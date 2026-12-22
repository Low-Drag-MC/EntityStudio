package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.fx.LivePhotonFx;
import com.lowdragmc.entitystudio.client.runtime.LeavingWorldEvent;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectCue;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyCopies;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyTarget;
import com.lowdragmc.entitystudio.runtime.cue.CueParticle;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueManager;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotifyDef;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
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
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import net.minecraft.client.gui.screens.multiplayer.ServerReconfigScreen;
import net.minecraft.network.Connection;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.jetbrains.annotations.Nullable;

/**
 * The ways out of a world no other scenario takes: the server has the client configured again (what
 * {@code /debugconfig config} and a proxy's server switch do), with the editor open and with a cue playing on a body; and
 * another dimension while the game is frozen. Nothing of ours keeps the level left, and in the one come back to
 * everything plays again.
 */
@LDLRegisterClient(
        name = "es_leaving_world",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class LeavingWorldScenario implements UIScenario {

    private static final String PIG = "es.leaving.pig";
    private static final String LEFT = "es.leaving.level";
    private static final String STAGE = "es.leaving.stage";
    private static final String LEVELS = "es.leaving.levels";
    private static final String WATCHING = "es.leaving.watching";
    private static final String LEAVINGS = "es.leaving.leavings";
    private static final String UNLOADS = "es.leaving.unloads";
    private static final String HOME = "es.leaving.home";

    private static final GameplayTag LOOP = GameplayTag.of("gameplaycue.leaving.loop");

    private static EffectDef curse() {
        return GameplayEffects.register(EffectDef.builder("estest:leaving_curse")
                .lasting(6000f)
                .component(new EffectComponents.GrantTagsToTarget(
                        GameplayTagContainer.of(GameplayTag.of("state.leaving.cursed"))))
                .cue(EffectCue.of(GameplayTagContainer.of(LOOP)))
                .build());
    }

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "lifecycle")
                .guiScale(2)
                .scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.step("the cue, and an ear for the ways out", ctx -> {
            GameplayCueManager.register(
                    LOOP, GameplayCueNotifyDef.looping(LOOP, List.of(CueParticle.of("photon:test", "", true))));
            var leavings = new AtomicInteger();
            var unloads = new AtomicInteger();
            Consumer<LeavingWorldEvent> onLeaving = event -> leavings.incrementAndGet();
            Consumer<LevelEvent.Unload> onUnload = event -> {
                if (event.getLevel().isClientSide()) {
                    unloads.incrementAndGet();
                }
            };
            NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, LeavingWorldEvent.class, onLeaving);
            NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, LevelEvent.Unload.class, onUnload);
            ctx.put(LEAVINGS, leavings);
            ctx.put(UNLOADS, unloads);
            ctx.put(WATCHING, (Runnable) () -> {
                NeoForge.EVENT_BUS.unregister(onLeaving);
                NeoForge.EVENT_BUS.unregister(onUnload);
            });
        });
        s.teardown("the cue and the ear off", ctx -> {
            GameplayCueManager.unregister(LOOP);
            if (ctx.state().remove(WATCHING) instanceof Runnable watching) {
                watching.run();
            }
        });
        s.teardownServer("nothing frozen, the player home, the pig gone", sc -> {
            sc.server().tickRateManager().setFrozen(false);
            home(sc);
            Integer id = sc.get(PIG);
            Entity pig = id == null ? null : sc.server().overworld().getEntity(id);
            if (pig != null) {
                pig.discard();
            }
        });
        EsUiTest.untilEntitiesTick(s, 8);
        s.server("a cursed pig four blocks off", sc -> {
            sc.put(HOME, sc.player().position());
            Pig pig = EntityType.PIG.create(sc.level());
            Vec3 at = sc.player().position().add(0, 0, -4);
            pig.moveTo(at.x, at.y, at.z, 0f, 0f);
            pig.setNoAi(true);
            pig.setSilent(true);
            sc.level().addFreshEntity(pig);
            sc.put(PIG, pig.getId());
            if (!PlainBodyTarget.applyTo(pig, null, EffectSpec.of(curse()), 0)) {
                throw new IllegalStateException("the curse did not land");
            }
        });
        s.timeoutMs(10_000).waitUntil("its loop plays here", LeavingWorldScenario::plays);

        // ---- configured again, with the editor on screen
        EsUiTest.openEditorWithProject(s);
        remember(s);
        s.server(
                "the server has the client configured again",
                sc -> sc.player().connection.switchToConfig());
        s.timeoutMs(20_000)
                .waitUntil(
                        "⭐ out of the world",
                        ctx -> ctx.mc().level == null && ctx.mc().screen instanceof ServerReconfigScreen);
        s.check("⭐ told of once", ctx -> count(ctx, LEAVINGS) == 1);
        s.check("⭐ and its level unloaded once", ctx -> count(ctx, UNLOADS) == 1);
        letGo(s);
        s.check("the editor is off the screen", ctx -> ESEditor.current() == null);
        // from the start: NeoForge asks again who it speaks with
        s.timeoutMs(20_000)
                .waitUntilServer("it is being configured", sc -> configuring(sc.server()) != null)
                .server("and let back in", sc -> configuring(sc.server()).startConfiguration());
        backIn(s);

        // ---- another dimension, frozen
        remember(s);
        s.server("frozen, and off to the Nether", sc -> {
            sc.server().tickRateManager().setFrozen(true);
            ServerLevel nether = sc.server().getLevel(Level.NETHER);
            Vec3 at = sc.player().position();
            sc.player().teleportTo(nether, at.x, 128.0, at.z, 0f, 0f);
        });
        s.timeoutMs(30_000)
                .waitUntil(
                        "in the Nether, frozen here too",
                        ctx -> ctx.mc().level != null
                                && ctx.mc().level.dimension() == Level.NETHER
                                && ctx.mc().level.tickRateManager().isFrozen()
                                && ctx.mc().player != null);
        s.waitMs(500);
        s.check("not a way out of the world", ctx -> count(ctx, LEAVINGS) == 0);
        s.check("⭐ but of its level, once", ctx -> count(ctx, UNLOADS) == 1);
        letGo(s);
        remember(s);
        s.server("and home, still frozen", LeavingWorldScenario::home);
        s.timeoutMs(30_000)
                .waitUntil(
                        "home",
                        ctx -> ctx.mc().level != null
                                && ctx.mc().level.dimension() == Level.OVERWORLD
                                && ctx.mc().player != null);
        s.waitMs(500);
        s.check("⭐ nor is the Nether kept", ctx -> ESLevelRuntime.existing(ctx.<Level>get(LEFT)) == null);
        s.server("thawed", sc -> sc.server().tickRateManager().setFrozen(false));
        s.timeoutMs(20_000).waitUntil("⭐ the loop plays again", LeavingWorldScenario::plays);
        s.check("and only it is held", ctx -> PlainBodyCopies.count(ctx.mc().level) == 1);
    }

    private static void remember(ScenarioBuilder s) {
        s.step("the level about to be left", ctx -> {
            ctx.put(LEFT, ctx.mc().level);
            ctx.put(LEVELS, ESLevelRuntime.activeLevelCount());
            ESObject stage = stage(ctx);
            if (stage == null) {
                ctx.state().remove(STAGE);
            } else {
                ctx.put(STAGE, stage.tree());
            }
            ctx.<AtomicInteger>get(LEAVINGS).set(0);
            ctx.<AtomicInteger>get(UNLOADS).set(0);
        });
    }

    private static void letGo(ScenarioBuilder s) {
        s.check(
                "⭐ our runtime does not keep the level left",
                ctx -> ESLevelRuntime.existing(ctx.<Level>get(LEFT)) == null);
        s.check("⭐ nor the copy of its body", ctx -> PlainBodyCopies.count(ctx.get(LEFT)) == 0);
        s.check("⭐ the cue's tree and what it played are gone", ctx -> {
            PrefabInstance tree = ctx.get(STAGE);
            return tree != null && tree.isDestroyed() && LivePhotonFx.existing(tree) == null;
        });
    }

    private static void backIn(ScenarioBuilder s) {
        s.timeoutMs(30_000)
                .waitUntil(
                        "back in",
                        ctx -> ctx.mc().level != null && ctx.mc().player != null && ctx.mc().level != ctx.get(LEFT));
        s.timeoutMs(20_000).waitUntil("⭐ the loop plays again", LeavingWorldScenario::plays);
        s.check("⭐ as many levels run as before", ctx -> ESLevelRuntime.activeLevelCount() == ctx.<Integer>get(LEVELS));
        s.check(
                "the player may be moved",
                ctx -> ctx.mc().player.input != null && ctx.mc().player.isAlive());
    }

    private static void home(ServerContext sc) {
        Vec3 home = sc.get(HOME);
        if (home != null) {
            sc.player().teleportTo(sc.server().overworld(), home.x, home.y, home.z, 0f, 0f);
        }
    }

    @Nullable
    private static ServerConfigurationPacketListenerImpl configuring(MinecraftServer server) {
        for (Connection connection : server.getConnection().getConnections()) {
            if (connection.getPacketListener() instanceof ServerConfigurationPacketListenerImpl configuring) {
                return configuring;
            }
        }
        return null;
    }

    private static int count(TestContext ctx, String key) {
        return ctx.<AtomicInteger>get(key).get();
    }

    @Nullable
    private static ESObject stage(TestContext ctx) {
        Entity pig = ctx.mc().level == null ? null : ctx.mc().level.getEntity(ctx.<Integer>get(PIG));
        return pig == null ? null : PlainBodyCopies.stageOf(pig);
    }

    private static boolean plays(TestContext ctx) {
        ESObject stage = stage(ctx);
        LivePhotonFx fx = stage == null ? null : LivePhotonFx.existing(stage.tree());
        return GameplayCueManager.runningOn(stage) == 1 && fx != null && fx.size() == 1;
    }
}
