package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.runtime.input.InputContextDef;
import com.lowdragmc.entitystudio.runtime.input.InputContexts;
import com.lowdragmc.entitystudio.runtime.input.MappingContexts;
import com.lowdragmc.entitystudio.runtime.input.VanillaInteraction;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.client.ClientHooks;

/**
 * A context suppressing {@link VanillaInteraction#SCROLL_HOTBAR}: the game's scroll event, posted the way
 * {@code MouseHandler.onScroll} posts it right before it moves the slot, is cancelled while the context is live, left
 * alone for a spectator, and left alone again once the context goes.
 *
 * <p>Not tested: the wheel itself. An unattended run drops whatever the operating system delivers (LDLib2's
 * {@code RawInputGate}), so the slot cannot be moved by a real wheel here either way. The Game view's wheel, which
 * posts the same event, is {@code es_simulation}'s.
 */
@LDLRegisterClient(
        name = "es_hotbar_wheel",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class HotbarWheelScenario implements UIScenario {

    private static final String CONTEXT = "estest:hotbar_wheel";
    private static final String MODE = "es.hotbar_wheel.mode";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "input")
                .scenarioTimeoutMs(60_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.server("note the game mode", sc -> sc.put(MODE, sc.player().gameMode.getGameModeForPlayer()));
        s.server("playing, not spectating", sc -> sc.player().setGameMode(GameType.CREATIVE));
        s.step("no screen up, and a context that keeps the hotbar still", ctx -> {
            ctx.mc().setScreen(null);
            InputContexts.register(CONTEXT, new InputContextDef().suppressing(VanillaInteraction.SCROLL_HOTBAR));
        });
        s.timeoutMs(5_000)
                .waitUntil("playing on the client too", ctx -> !ctx.mc().player.isSpectator());
        s.check("nothing asks for it yet: the wheel is the game's", ctx -> !wheelStopped(ctx));

        s.step("ask for the context", ctx -> MappingContexts.add(CONTEXT));
        s.timeoutMs(5_000).waitUntil("⭐ the wheel is stopped before the slot moves", ctx -> wheelStopped(ctx));

        s.server("spectate", sc -> sc.player().setGameMode(GameType.SPECTATOR));
        s.timeoutMs(5_000)
                .waitUntil("a spectator on the client", ctx -> ctx.mc().player.isSpectator());
        s.check("⭐ a spectator's wheel is its flying speed, and left alone", ctx -> !wheelStopped(ctx));
        s.server("play again", sc -> sc.player().setGameMode(GameType.CREATIVE));
        s.timeoutMs(5_000)
                .waitUntil(
                        "and stopped again once playing",
                        ctx -> !ctx.mc().player.isSpectator() && wheelStopped(ctx));

        s.step("give the context back", ctx -> MappingContexts.remove(CONTEXT));
        s.timeoutMs(5_000).waitUntil("⭐ the wheel is the game's again", ctx -> !wheelStopped(ctx));

        s.teardown("no context left asked for or registered", ctx -> {
            while (MappingContexts.isAdded(CONTEXT)) {
                MappingContexts.remove(CONTEXT);
            }
            InputContexts.unregister(CONTEXT);
        });
        s.teardownServer("the game mode it had", sc -> {
            GameType mode = sc.get(MODE);
            sc.player().setGameMode(mode != null ? mode : GameType.CREATIVE);
        });
    }

    /** Whether the scroll event vanilla posts before it moves the slot came back cancelled. */
    private static boolean wheelStopped(TestContext ctx) {
        return ClientHooks.onMouseScroll(ctx.mc().mouseHandler, 0, -1);
    }
}
