package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.gui.editor.example.GasExample;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Press the key three times and it is dead</b> — the whole of M1 (doc 33 §6.1b), in the world.
 *
 * <p>Every layer under this is unit-tested and every one of them can be green while this fails,
 * because what this is about is the <b>chain</b>: a key bound to an action, an action a script
 * hears, a request that crosses to the server, an ability the server was granted and agrees to run,
 * a body that applies an effect, an attribute that moves, and a number that comes back to the client
 * to be read. Seven links, and six of the seven ways it can break look identical from here —
 * nothing happens.
 *
 * <p>⚠️⚠️ <b>The readings are taken on the server's copy.</b> The client's own ability system is
 * told the number afterwards, so asserting there would pass for a client that had wrongly applied
 * the effect locally as well as for one that heard it from the server. The last check is the
 * exception, and it is there on purpose: it asserts that the number did arrive on the client, which
 * is the one thing the server-side readings cannot say.
 */
@LDLRegisterClient(name = "es_gas", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class GasScenario implements UIScenario {

    private static final String NAME = "GasDemo";
    private static final String BUILT = "es.gas.built";
    /** What one press takes, and what every reading below is a multiple of. */
    private static final float DAMAGE = GasExample.DAMAGE;
    private static final float START = 20f;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "gameplay")
                .guiScale(2).scenarioTimeoutMs(300_000).settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        // ⚠️ No reimportSources: this example has no model. That it needs none is the point — the
        // gameplay layer does not know what a mesh is.
        s.settleMs(800).step("build the gameplay example", ctx -> {
            var built = GasExample.install(NAME);
            ctx.put(BUILT, built);
            ctx.log("prefab " + built.prefab() + ", effect " + built.effectRef()
                    + ", ability " + built.abilityRef());
        });
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));

        s.server("stand the player on open ground", sc -> {
            var player = sc.player();
            int bx = (int) Math.floor(player.getX()), bz = (int) Math.floor(player.getZ());
            sc.level().getChunk(bx >> 4, bz >> 4);
            int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
            player.connection.teleport(bx + 0.5, y, bz + 0.5, 180f, 0f);
            player.setDeltaMovement(0, 0, 0);
        });
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.CREATIVE);
        // ⚠️ The prefab id is read on the client side and closed over: a ServerContext has no
        // handle on what the build step put in the scenario's bag.
        s.step("remember what to wear", ctx -> ctx.put("es.gas.prefab", built(ctx).prefab().toString()));
        s.server("wear it", sc -> sc.server().getCommands().performPrefixedCommand(
                sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                "es mount @s body " + sc.get("es.gas.prefab") + " replace"));

        s.timeoutMs(30_000).waitUntil("the server's copy has the ability system and the grant", ctx -> {
            AbilitySystemComponent system = serverSystem(ctx);
            var built = built(ctx);
            return system != null && built != null && system.abilityNamed(built.abilityRef()) != null;
        });
        s.check("full health to begin with", ctx -> {
            AbilitySystemComponent system = serverSystem(ctx);
            ctx.log("the server says health " + health(ctx) + ", abilities " + system.abilities());
            return Math.abs(health(ctx) - START) < 1e-3f;
        });
        s.settleMs(400).screenshot("10_wearing_it");

        press(s, 1);
        press(s, 2);
        press(s, 3);

        s.screenshot("20_after_three_presses");

        // ⚠️ The one reading taken on the CLIENT: the whole point of replicating a base value is
        // that a health bar can be drawn from it, and the server-side checks above cannot tell a
        // number that arrived from one that never left.
        s.check("and the client was told the new number", ctx -> {
            AbilitySystemComponent system = AbilitySystems.of(ctx.mc().player);
            if (system == null) {
                ctx.log("the client's copy has no ability system");
                return false;
            }
            float health = system.attribute(AttributeSets.HEALTH);
            ctx.log("the client says " + health);
            return Math.abs(health - (START - 3 * DAMAGE)) < 1e-3f;
        });

        s.server("take it off", sc -> sc.server().getCommands().performPrefixedCommand(
                sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                "es unmount @s body"));
    }

    /**
     * One press of the key, and the reading that must follow it.
     *
     * <p>⚠️ The assertion is {@code == start − n × damage}, not {@code < start}: an ability that ran
     * twice per press, or a graph that applied the effect on both sides, both take more than one —
     * and "less than it was" would pass for either.
     */
    private static void press(ScenarioBuilder s, int number) {
        s.step("press G (" + number + ")", ctx -> HeldKeys.raw(GasExample.SWING_KEY))
                .settleMs(120)
                .step("let go (" + number + ")", ctx -> HeldKeys.release(ctx.mc().player))
                .settleMs(400);
        // ⚠️ Before the health: which link broke is the question this scenario has to be able to
        // answer, and "the key never arrived" and "the server refused" both read as no damage.
        s.check("the client heard the key (" + number + ")", ctx -> {
            Object heard = clientPressed(ctx);
            ctx.log("the client's script says " + GasExample.PRESSED_VAR + " = " + heard);
            return heard instanceof Number;
        });
        float expected = START - number * DAMAGE;
        s.timeoutMs(10_000).waitUntil("press " + number + " took exactly one health",
                ctx -> Math.abs(health(ctx) - expected) < 1e-3f);
        s.check("and left it there", ctx -> {
            ctx.log("after press " + number + " the server says " + health(ctx));
            return Math.abs(health(ctx) - expected) < 1e-3f;
        });
        s.check("with the ability ready again, not stuck running", ctx -> {
            AbilitySystemComponent system = serverSystem(ctx);
            var built = built(ctx);
            var spec = system == null || built == null ? null : system.abilityNamed(built.abilityRef());
            return spec != null && !spec.isActive();
        });
    }

    /**
     * The <b>server's</b> ability system for the player — reached from a client-side check through
     * the integrated server, which is how every other scenario here reads authoritative state.
     */
    @Nullable
    private static AbilitySystemComponent serverSystem(TestContext ctx) {
        var server = ctx.mc().getSingleplayerServer();
        var player = ctx.mc().player;
        if (server == null || player == null) {
            return null;
        }
        var mirror = server.getPlayerList().getPlayer(player.getUUID());
        return mirror == null ? null : AbilitySystems.of(mirror);
    }

    /** What the client's own script recorded when the key fired, or null if it never did. */
    @Nullable
    private static Object clientPressed(TestContext ctx) {
        var player = ctx.mc().player;
        var runtime = player == null ? null
                : com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.of(player);
        var script = runtime == null ? null
                : runtime.find(com.lowdragmc.entitystudio.runtime.script.ScriptComponent.class);
        var runner = script == null ? null : script.runner();
        return runner == null ? null : runner.variable(GasExample.PRESSED_VAR);
    }

    /** ⚠️ NaN when there is nothing to read, so that every comparison on it is false. */
    private static float health(TestContext ctx) {
        AbilitySystemComponent system = serverSystem(ctx);
        return system == null ? Float.NaN : system.attribute(AttributeSets.HEALTH);
    }

    @Nullable
    private static GasExample.Built built(TestContext ctx) {
        return ctx.get(BUILT) instanceof GasExample.Built found ? found : null;
    }
}
