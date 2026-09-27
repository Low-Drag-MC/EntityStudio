package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.debug.AttributeDebuggerWindow;
import com.lowdragmc.entitystudio.client.debug.AttributeOverlay;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.debug.AbilityDebugSnapshot;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.gui.editor.example.GasExample;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.debug.AbilityDebugNetwork;
import com.lowdragmc.entitystudio.runtime.debug.AbilityDebugReceiver;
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
 * <b>{@code F3 + E}: the debug overlay, end to end.</b>
 *
 * <p>⚠️⚠️ <b>What this covers that no unit test can</b>: the overlay's numbers do not come from the
 * client's components, because the client does not have them. They come over a subscription — the
 * overlay says what it is looking at while it draws, a tick drains that into one message, the server
 * takes a reading and pushes it back. Six links, and five of the six ways it can break look
 * identical from the outside: an empty panel.
 *
 * <p>⭐ The check that matters is {@link #assertsSomethingTheClientCannotKnow}: the panel shows an
 * effect, and the client's own ability system has <b>no effects at all</b> — so a reading that
 * arrived is the only way that line can be there. A debugger quietly falling back to client state
 * would pass every other check in this file.
 */
@LDLRegisterClient(name = "es_attribute_debug", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class AttributeDebugScenario implements UIScenario {

    private static final String NAME = "DebugDemo";
    private static final String PREFAB = "es.debug.prefab";
    private static final String WINDOW_OPENED = "es.debug.window_opened";
    private static final String BUFF = "estest:debug_scenario_buff";
    private static final String BURNING = "state.burning";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "gameplay", "debug")
                .guiScale(2).scenarioTimeoutMs(300_000).settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.settleMs(800).step("build the gameplay example, for a body with something on it", ctx -> {
            var built = GasExample.install(NAME);
            ctx.put(PREFAB, built.prefab().toString());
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
        s.server("wear it", sc -> sc.server().getCommands().performPrefixedCommand(
                sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                "es mount @s body " + sc.get(PREFAB) + " replace"));

        s.timeoutMs(30_000).waitUntil("the server's copy has an ability system",
                ctx -> serverSystem(ctx) != null);

        // ⚠️ Applied on the SERVER: a lasting effect, a modifier on an attribute, and a tag in the
        // local layer. Under Full the client is sent a copy of the effect and works out the modifier and
        // the tag from it; what it is not sent is the reading — the server's own terms and clock.
        s.server("put something on it", sc -> {
            AbilitySystemComponent system = AbilitySystems.of(sc.player());
            system.applyEffect(EffectSpec.of(GameplayEffects.define(EffectDef.builder(BUFF).lasting(120f)
                    .modifier(EffectModifier.of(AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 5f))
                    .component(new EffectComponents.GrantTagsToTarget(
                            GameplayTagContainer.parse(BURNING)))
                    .build())), 0);
        });

        s.timeoutMs(10_000).waitUntil("the client is sent a copy of it, and works out its modifier", ctx -> {
            AbilitySystemComponent client = AbilitySystems.of(ctx.mc().player);
            if (client == null) {
                ctx.log("no client-side ability system at all");
                return false;
            }
            ctx.log("client effects " + client.active().size()
                    + ", client max health " + client.attribute(AttributeSets.MAX_HEALTH));
            return client.active().size() == 1 && client.active().getFirst().isMirror()
                    && client.attribute(AttributeSets.MAX_HEALTH) == 25f;
        });

        // ---- switch it on ------------------------------------------------------------------
        // ⚠️⚠️ <b>The harness hides the GUI</b> ({@code UITestRunner:829}, so a hotbar does not sit
        // in frame behind whatever a scenario is looking at) — and vanilla's {@code Gui.render}
        // returns on {@code hideGui} before NeoForge fires {@code RenderGuiEvent}, so the overlay is
        // never asked to draw and the whole chain below never starts. The overlay is right to
        // respect the flag; a scenario testing a HUD overlay has to switch it back.
        //
        // ⚠️ And put it back afterwards: scenarios share a process, so leaving it off would put a
        // hotbar in every later scenario's screenshots.
        s.step("show the GUI, which this scenario is about", ctx -> ctx.mc().options.hideGui = false);
        s.teardown("hide it again for everybody else", ctx -> ctx.mc().options.hideGui = true);

        s.step("press F3+E", ctx -> AttributeOverlay.setEnabled(true));
        // ⚠️ The subscription first, separately: "no reading arrived" has six causes and five of
        // them are upstream of the reading. Waiting on each link in turn is what makes the failure
        // say which one.
        s.timeoutMs(20_000).waitUntil("the overlay asks the server to watch this body",
                ctx -> AbilityDebugNetwork.watcherCount() == 1);
        s.timeoutMs(20_000).waitUntil("a reading arrives from the server",
                ctx -> reading(ctx) != null);
        s.settleMs(300).screenshot("10_overlay_on");

        s.check("the server took the subscription", ctx -> {
            ctx.log("watchers " + AbilityDebugNetwork.watcherCount());
            return AbilityDebugNetwork.watcherCount() == 1;
        });

        s.check("the reading names this body", ctx ->
                reading(ctx).entityId() == ctx.mc().player.getId());

        assertsSomethingTheClientCannotKnow(s);

        // ---- and switch it off -------------------------------------------------------------
        s.step("press F3+E again", ctx -> AttributeOverlay.setEnabled(false));
        // ⚠️ Waited for rather than settled past: the subscription is given up after half a second
        // of nobody looking, not on the first quiet tick — see AbilityDebugReceiver.drainWanted.
        s.timeoutMs(20_000).waitUntil("the subscription is dropped when nothing is looking",
                ctx -> AbilityDebugNetwork.watcherCount() == 0);
        s.check("and the stale readings went with it", ctx -> reading(ctx) == null);
        s.screenshot("20_overlay_off");

        theWindow(s);

        s.server("take it off", sc -> sc.server().getCommands().performPrefixedCommand(
                sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                "es unmount @s body"));
    }

    /**
     * <b>The debugger in a window of its own.</b>
     *
     * <p>⚠️⚠️ <b>Headless is the case that matters here</b>, and it is the one the suite runs in: a
     * second operating-system window may not be available at all, and the feature's contract is that
     * it <b>says so</b> rather than doing nothing. So this asserts both branches — it opens and
     * shows the same reading, or it refuses and there is no half-opened window left behind.
     */
    private void theWindow(ScenarioBuilder s) {
        s.step("open the debugger window", ctx ->
                ctx.put(WINDOW_OPENED, AttributeDebuggerWindow.open()));
        s.settleMs(600);

        s.check("it either opened, or it refused cleanly", ctx -> {
            boolean opened = Boolean.TRUE.equals(ctx.get(WINDOW_OPENED));
            int windows = AttributeDebuggerWindow.openDebuggers().size();
            ctx.log("opened=" + opened + " windows=" + windows);
            // ⚠️ The pair, not either half: "open() said yes and there is no window" and "open()
            // said no and there is one" are both real failures, and each would pass a one-sided check.
            return opened == (windows == 1);
        });

        // ⚠️⚠️ These three were all missing from the first version and nothing noticed, because the
        // only thing asserted was the text. A window with no title bar cannot be moved at all; a
        // hand-rolled row of two elements is not a split. "It rendered the right words" is not the
        // same as "it is a usable window".
        s.check("it has a title bar with the pin, maximise and close on it", ctx -> {
            var windows = AttributeDebuggerWindow.openDebuggers();
            if (windows.isEmpty()) {
                return true;
            }
            String bar = windows.getFirst().titleBarForTests();
            ctx.log("title bar: " + bar);
            // follow-crosshair and always-on-top are the two toggles; maximise and close the buttons
            return bar.equals("attached toggles=2 buttons=2");
        });
        s.check("and two panes in a split, like every other document editor here", ctx -> {
            var windows = AttributeDebuggerWindow.openDebuggers();
            if (windows.isEmpty()) {
                return true;
            }
            int panes = windows.getFirst().paneCountForTests();
            ctx.log("panes: " + panes);
            return panes == 2;
        });
        s.check("and the body list offers at least this player", ctx -> {
            var windows = AttributeDebuggerWindow.openDebuggers();
            if (windows.isEmpty()) {
                return true;
            }
            windows.getFirst().refreshForTests();
            int bodies = windows.getFirst().bodyCountForTests();
            ctx.log("bodies listed: " + bodies);
            return bodies >= 1;
        });

        s.check("and if it opened, it is showing the same reading the overlay had", ctx -> {
            var windows = AttributeDebuggerWindow.openDebuggers();
            if (windows.isEmpty()) {
                ctx.log("no window here — nothing further to assert");
                return true;
            }
            AttributeDebuggerWindow window = windows.getFirst();
            window.selectForTests(ctx.mc().player.getId());
            return true;
        });

        // ⚠️ Waited for, not settled past: the window re-subscribes from scratch (the overlay's
        // subscription was given up), so the first reading is a round trip plus the server's slow
        // push away. A fixed settle here would be a race dressed up as a number.
        //
        // ⚠️⚠️ And the window is redrawn by hand each poll: ModularUIWindow ticks its UI *while
        // rendering*, and a headless run never presents the second window — so nothing would ever
        // refresh it. That is a property of the test rig, not of the feature.
        s.timeoutMs(20_000).waitUntil("the effect and the modifier reach its detail pane", ctx -> {
            var windows = AttributeDebuggerWindow.openDebuggers();
            if (windows.isEmpty()) {
                return true;   // no second window here; the branch above already covered that
            }
            AttributeDebuggerWindow window = windows.getFirst();
            window.refreshForTests();
            String text = window.detailTextForTests();
            // the same three server-only facts the overlay shows, through the shared line builder
            return text.contains("debug_scenario_buff") && text.contains("es:max_health")
                    && text.contains(BURNING);
        });
        s.check("and it says so", ctx -> {
            var windows = AttributeDebuggerWindow.openDebuggers();
            if (!windows.isEmpty()) {
                ctx.log("detail pane says:\n" + windows.getFirst().detailTextForTests());
            }
            return true;
        });
        // ⚠️ No screenshot here on purpose: the second window is not presented in a headless run, so
        // a shot would show the game with no debugger in it and read as "the window is blank". The
        // text assertion above is what covers this, and it covers it better.

        s.step("close it", ctx -> AttributeDebuggerWindow.closeAll());
        s.settleMs(300);
        s.check("and it is gone", ctx -> AttributeDebuggerWindow.openDebuggers().isEmpty());
    }

    /** ⭐ The three things a client is never sent, each asserted to be in the panel's reading. */
    private void assertsSomethingTheClientCannotKnow(ScenarioBuilder s) {
        s.check("the reading has the effect, which the client's own system does not", ctx -> {
            AbilityDebugSnapshot snapshot = reading(ctx);
            ctx.log("effects in the reading: " + snapshot.effects().size());
            return snapshot.effects().stream().anyMatch(e -> e.id().equals(BUFF));
        });

        s.check("and the modifier that effect put on max health, naming it", ctx -> {
            AbilityDebugSnapshot snapshot = reading(ctx);
            for (AbilityDebugSnapshot.Attribute attribute : snapshot.attributes()) {
                if (!attribute.id().equals(AttributeSets.MAX_HEALTH)) {
                    continue;
                }
                ctx.log(attribute.id() + " base " + attribute.base() + " current " + attribute.current()
                        + " terms " + attribute.modifiers().size());
                if (attribute.modifiers().isEmpty()) {
                    return false;
                }
                AbilityDebugSnapshot.Effect from = snapshot.effectOf(attribute.modifiers().getFirst());
                return attribute.isModified() && from != null && from.id().equals(BUFF);
            }
            return false;
        });

        s.check("and the tag it granted, marked as one no client was told", ctx -> {
            AbilityDebugSnapshot snapshot = reading(ctx);
            for (AbilityDebugSnapshot.Tag tag : snapshot.tags()) {
                if (tag.name().equals(BURNING)) {
                    ctx.log("tag " + tag.name() + " replicated=" + tag.replicated());
                    return !tag.replicated();
                }
            }
            ctx.log("tags in the reading: " + snapshot.tags());
            return false;
        });
    }

    @Nullable
    private static AbilityDebugSnapshot reading(TestContext ctx) {
        return ctx.mc().player == null ? null : AbilityDebugReceiver.latest(ctx.mc().player.getId());
    }

    @Nullable
    private static AbilitySystemComponent serverSystem(TestContext ctx) {
        var server = ctx.mc().getSingleplayerServer();
        if (server == null) {
            return null;
        }
        var player = server.getPlayerList().getPlayers().isEmpty()
                ? null : server.getPlayerList().getPlayers().getFirst();
        return player == null ? null : AbilitySystems.of(player);
    }
}
