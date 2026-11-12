package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTags;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A tag the server decides reaches every copy</b>: the driver's own client and a watcher both
 * see a replicated tag the server put on the driver's ability system, their scripts read it with
 * the tag nodes and hear it with {@code On Tag Changed}, and it goes away when the server lets go.
 *
 * <p>Two tags, on purpose: {@code state.dead} is declared by the framework on every side and so
 * travels as an <b>index</b> into the table the server sent at login; {@code boss.phase2} is
 * declared nowhere and travels <b>by name</b>. Both must arrive — the second is the path a mod's
 * late tag takes, the first is the path everything else takes.
 */
@LDLRegister(
        name = "es_mp_tags",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpTagsScenario implements MPScenario {

    private static final GameplayTag PHASE2 = GameplayTag.of("boss.phase2");

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "tags", "replication")
                .scenarioTimeoutMs(240_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("author the fixture prefab and its script on the server", sc -> {
            EsMpFixtures.install();
            sc.check("the server's library has the tags prefab", EsMpFixtures.has(EsMpFixtures.TAGS));
        });
        s.allClients("author the same fixture on each client, and hold the server's tag table", b -> b.step(
                        "write them", ctx -> {
                            EsMpFixtures.install();
                            ctx.check("this client's library has the tags prefab", EsMpFixtures.has(EsMpFixtures.TAGS));
                        })
                .check(
                        "the table arrived at login: the framework's tags have indices",
                        ctx -> EsGameplayTags.STATE_DEAD.netIndex() >= 0 && GameplayTags.netDigest() != 0)
                .check("and a tag nobody declared has none", ctx -> PHASE2.netIndex() < 0));
        s.server("stand the driver facing +Z, the watcher behind them", sc -> EsMpStage.stand(sc, 0, -6, 0f));
        s.serverSettle(20);

        s.server("mount the tagged prefab on the driver", sc -> {
            EsMpStage.resetDriver(sc);
            EsMpStage.mount(sc, EsMpFixtures.MOUNT, EsMpFixtures.TAGS, "control");
        });
        s.serverWaitUntil(
                "the server's copy of the script has ticked",
                sc -> variableOn(sc.player(EsMpStage.DRIVER), "dead") != null);
        s.server("the server holds two replicated tags on the driver", sc -> {
            AbilitySystemComponent system = AbilitySystems.of(sc.player(EsMpStage.DRIVER));
            sc.check("the driver's tree has an ability system", system != null);
            if (system != null) {
                sc.check("state.dead taken", system.addReplicatedTag(EsGameplayTags.STATE_DEAD));
                sc.check("boss.phase2 ×2 taken", system.addReplicatedTag(PHASE2, 2));
            }
        });
        s.serverWaitUntil(
                "the server's own script reads them",
                sc -> Boolean.TRUE.equals(variableOn(sc.player(EsMpStage.DRIVER), "dead"))
                        && Boolean.TRUE.equals(variableOn(sc.player(EsMpStage.DRIVER), "phase")));

        for (String role : new String[] {EsMpStage.DRIVER, EsMpStage.WATCHER}) {
            s.client(role, "the " + role + " copy sees both tags", b -> b.timeoutMs(25_000)
                    .waitUntil(
                            "the mount arrives and the script reads state.dead",
                            ctx -> Boolean.TRUE.equals(EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "dead")))
                    .check(
                            "and boss.phase2, which travelled by name",
                            ctx -> Boolean.TRUE.equals(EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "phase")))
                    .check("Get Tag Count(state) counts the replicated one", ctx -> Integer.valueOf(1)
                            .equals(EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "stateCount")))
                    .check("Get Tag Count(boss.phase2) is the count the server holds it with", ctx -> Integer.valueOf(2)
                            .equals(EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "phaseCount")))
                    .check("On Tag Changed heard something arrive", ctx -> {
                        Object last = EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "last");
                        ctx.log("the last tag heard here was " + last);
                        return last instanceof String name && !name.isEmpty();
                    })
                    .check("the copy holds them in its replicated layer, not as loose tags", ctx -> {
                        ScriptComponent script = EsMpClient.scriptOf(ctx, EsMpStage.DRIVER_NAME);
                        AbilitySystemComponent system = script == null ? null : AbilitySystems.of(script);
                        return system != null
                                && system.replicatedTags().hasTagExact(EsGameplayTags.STATE_DEAD)
                                && system.replicatedTags().hasTagExact(PHASE2)
                                && system.localTags().isEmpty();
                    }));
        }

        s.server("the server lets go of state.dead", sc -> {
            AbilitySystemComponent system = AbilitySystems.of(sc.player(EsMpStage.DRIVER));
            sc.check("removed", system != null && system.removeReplicatedTag(EsGameplayTags.STATE_DEAD));
        });
        for (String role : new String[] {EsMpStage.DRIVER, EsMpStage.WATCHER}) {
            s.client(role, "the " + role + " copy sees it go, and keeps the other", b -> b.timeoutMs(20_000)
                    .waitUntil(
                            "state.dead is gone",
                            ctx -> Boolean.FALSE.equals(EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "dead")))
                    .check(
                            "boss.phase2 is still held",
                            ctx -> Boolean.TRUE.equals(EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "phase")))
                    // ⚠️ `state`, not `state.dead`: letting go of state.dead moves state.dead's count
                    // and then its parent's, and an entry with no filter hears both, in that order —
                    // the child first, the ancestors after (GameplayTagCountContainer). The last thing
                    // heard is therefore the ROOT going to zero, which is the count boss.phase2 does
                    // not contribute to.
                    .check("and the last change heard was state going, after state.dead", ctx -> {
                        Object last = EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "last");
                        ctx.log("the last tag heard here was " + last);
                        return "state".equals(last)
                                && Boolean.FALSE.equals(
                                        EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "lastHeld"));
                    }));
        }

        s.teardownServer("unmount", sc -> EsMpStage.unmount(sc, EsMpFixtures.MOUNT));
    }

    @Nullable
    private static Object variableOn(ServerPlayer player, String name) {
        ScriptComponent script = ESEntityRuntime.find(player, ScriptComponent.class);
        var runner = script == null ? null : script.runner();
        return runner == null ? null : runner.variable(name);
    }
}
